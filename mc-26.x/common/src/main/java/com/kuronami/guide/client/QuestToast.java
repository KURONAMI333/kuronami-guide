package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** "Quest complete" in the vanilla advancement toast frame, with the quest's state tile and the mod's own toast sounds. */
final class QuestToast extends ToastCompat implements OwnSoundToast {

    private static final long SHOW = 3000;

    private final ClientModel.Node node;
    private final ProgressRules.State state;
    private final Component top;

    /** Quest toasts asked for while the progress screen was open, shown when it closes. */
    private static final List<Pending> PENDING = new ArrayList<>();

    private record Pending(ClientModel.Node node, ProgressRules.State state, Component top) {
    }

    private QuestToast(ClientModel.Node node, ProgressRules.State state, Component top) {
        this.node = node;
        this.state = state;
        this.top = top;
    }

    static void show(ClientModel.Node node, ProgressRules.State state, Component top) {
        if (PendingToasts.suppressed()) {
            PENDING.add(new Pending(node, state, top));
            return;
        }
        GuiCompat.toastManager(Minecraft.getInstance()).addToast(new QuestToast(node, state, top));
    }

    /** Shows the quest toasts queued while the progress screen was open (called as it closes). */
    static void flushPending() {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Pending> queued = new ArrayList<>(PENDING);
        PENDING.clear();
        for (Pending p : queued) {
            show(p.node(), p.state(), p.top());
        }
    }

    @Override
    protected Visibility renderCompat(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, long time) {
        Ui.toastFrame(g, width(), height());
        Tiles.tile(g, node.shape, 6, 6, 20, Tiles.look(state), 1, ClientProgress.glyphFor(node), 1, false, node.key);
        g.text(font, top, 32, 7, Ui.onLight(Ui.TOAST_LEVEL), false);
        Ui.toastText(g, font, font.plainSubstrByWidth(node.title.getString(), width() - 38), 32, 18,
                Ui.onLight(Ui.TOAST_TITLE));
        return time >= SHOW * displayMultiplier() ? Visibility.HIDE : Visibility.SHOW;
    }
}
