package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.client.editor.ContentSchema;
import com.kuronami.guide.client.editor.TableReferences;
import com.kuronami.guide.client.editor.EditorDoc;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * One reward table (2026-10-21, phase 3): rolls, the empty weight, and entries that open the same per-type form a
 * reward uses. A table is written whole with {@code update_table}; its revision is separate from any chapter's.
 */
final class TableEditScreen extends EditorScreen {

    private final String tableId;
    private final boolean create;
    private final JsonObject before;
    private final JsonObject root;
    /** The table revision this screen's copy came from; the save is refused if another operator moved it. */
    private final long revision;

    TableEditScreen(Screen parent, String tableId, boolean create) {
        super(parent, Component.translatable(PREFIX + "table.title"));
        this.tableId = tableId;
        this.create = create;
        JsonObject raw = ClientProgress.rawTables().has(tableId)
                && ClientProgress.rawTables().get(tableId).isJsonObject()
                ? ClientProgress.rawTables().getAsJsonObject(tableId) : null;
        this.before = raw == null ? ContentSchema.newTable() : raw.deepCopy();
        this.root = this.before.deepCopy();
        this.revision = create ? 0 : EditorSession.tableRevision(tableId);
    }

    @Override
    protected void build() {
        List<EditForm.Line> lines = new ArrayList<>();
        lines.add(new EditForm.HeadLine(Component.literal(tableId)));
        lines.addAll(fieldRows(ContentSchema.tableFields(), root));

        lines.add(new EditForm.HeadLine(Component.translatable(PREFIX + "table.used_in")));
        List<String> usedIn = TableReferences.usedIn(ClientProgress.rawChapters(), tableId);
        if (usedIn.isEmpty()) {
            lines.add(new EditForm.CardLine(Component.translatable(PREFIX + "table.used_in.none"), null, List.of()));
        } else {
            for (String key : usedIn) {
                lines.add(new EditForm.CardLine(Component.literal(key), () -> openNode(key), List.of()));
            }
        }

        lines.add(new EditForm.HeadLine(Component.translatable(PREFIX + "table.entries")));
        JsonArray entries = EditorDoc.array(root, "entries", false);
        int count = entries == null ? 0 : entries.size();
        for (int i = 0; i < count; i++) {
            int index = i;
            JsonObject entry = objectAt(entries, i);
            lines.add(new EditForm.CardLine(entryName(i, entry), () -> openEntry(entry),
                    List.of(
                            new EditForm.Action(null, "^", () -> move(entries, index, -1), index > 0),
                            new EditForm.Action(null, "v", () -> move(entries, index, 1), index < count - 1),
                            new EditForm.Action("cross", null, () -> remove(entries, index), true)),
                    "entries[" + index + "]"));
        }
        lines.add(new EditForm.AddLine(Component.translatable(PREFIX + "add.entry"),
                () -> addEntry(entriesOrCreate())));
        if (!create) {
            lines.add(new EditForm.CardLine(Component.translatable(PREFIX + "table.undo"), this::undo, List.of()));
            lines.add(new EditForm.CardLine(Component.translatable(PREFIX + "table.redo"), this::redo, List.of()));
            lines.add(new EditForm.CardLine(Component.translatable(PREFIX + "table.delete"), null,
                    List.of(new EditForm.Action("cross", null, this::confirmDelete, true))));
        }
        form.set(lines);
    }

    private void openNode(String key) {
        int slash = key.indexOf('/');
        if (slash <= 0 || minecraft == null) {
            return;
        }
        GuiCompat.setScreen(minecraft, new NodeEditScreen(this, key.substring(0, slash), key.substring(slash + 1)));
    }

    private JsonArray entriesOrCreate() {
        return EditorDoc.array(root, "entries", true);
    }

    private JsonObject objectAt(JsonArray array, int index) {
        JsonElement e = array.get(index);
        if (e != null && e.isJsonObject()) {
            return e.getAsJsonObject();
        }
        JsonObject made = new JsonObject();
        array.set(index, made);
        return made;
    }

    private static Component entryName(int index, JsonObject entry) {
        JsonElement reward = entry.get("reward");
        String type = reward != null && reward.isJsonObject()
                ? ContentSchema.rewardType(reward.getAsJsonObject()) : "item";
        String weight = EditorDoc.text(entry, "weight");
        String name = Component.translatableWithFallback(PREFIX + "reward." + type, type).getString();
        String label = "· " + name;
        return Component.literal((index + 1) + " " + label + (weight.isBlank() ? "" : " · " + weight));
    }

    private void move(JsonArray array, int index, int delta) {
        if (EditorDoc.move(array, index, delta)) {
            build();
        }
    }

    private void remove(JsonArray array, int index) {
        if (index >= 0 && index < array.size()) {
            array.remove(index);
            build();
        }
    }

    private void openEntry(JsonObject entry) {
        if (minecraft != null) {
            GuiCompat.setScreen(minecraft, new ContentEditScreen(this, Component.translatable(PREFIX + "entry.title"), entry,
                    ContentEditScreen.Kind.ENTRY));
        }
    }

    private void addEntry(JsonArray entries) {
        JsonObject entry = ContentSchema.newEntry();
        entries.add(entry);
        build();
        form.scrollToEnd();
        openEntry(entry);
    }

    private void confirmDelete() {
        if (minecraft == null) {
            return;
        }
        GuiCompat.setScreen(minecraft, new ConfirmScreen(confirmed -> {
            GuiCompat.setScreen(minecraft, this);
            if (confirmed) {
                delete();
            }
        }, Component.translatable(PREFIX + "table.delete"), Component.literal(tableId),
                Component.translatable(PREFIX + "delete"), Component.translatable(PREFIX + "cancel")));
    }

    private void delete() {
        if (sending) {
            return;
        }
        sending = true;
        JsonObject args = new JsonObject();
        args.addProperty("id", tableId);
        EditorSession.sendTable(tableId, "delete_table", args, revision, reply -> {
            if (reply.ok()) {
                closeNow();
            } else {
                sending = false;
                showReply(reply, tableId, null);
            }
        });
    }

    private void undo() {
        history("undo");
    }

    private void redo() {
        history("redo");
    }

    /** The table's own history, not the chapter's: the server keeps the two apart. */
    private void history(String op) {
        if (create || sending) {
            return;
        }
        sending = true;
        EditorSession.sendTable(tableId, op, new JsonObject(), reply -> {
            if (reply.ok()) {
                closeNow();
            } else {
                sending = false;
                showReply(reply, tableId, null);
            }
        });
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((mods & InputConstants.MOD_CONTROL) != 0) {
            if (key == InputConstants.KEY_Z
                    && (mods & InputConstants.MOD_SHIFT) == 0) {
                undo();
                return true;
            }
            if (key == InputConstants.KEY_Z || key == InputConstants.KEY_Y) {
                redo();
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    protected JsonObject content() {
        return root;
    }

    @Override
    protected void requestClose() {
        if (sending) {
            return;
        }
        if (!create && EditorDoc.patch(before, root).isEmpty()) {
            closeNow();
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("id", tableId);
        args.addProperty("create", create);
        args.add("table", root.deepCopy());
        sending = true;
        EditorSession.sendTable(tableId, "update_table", args, revision, reply -> {
            if (reply.ok()) {
                closeNow();
            } else {
                sending = false;
                showReply(reply, tableId, null);
            }
        });
    }
}
