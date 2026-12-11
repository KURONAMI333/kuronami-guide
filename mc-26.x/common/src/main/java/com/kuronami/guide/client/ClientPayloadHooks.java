package com.kuronami.guide.client;

import com.kuronami.guide.network.CrateLootPayload;
import com.kuronami.guide.network.CuePayload;
import com.kuronami.guide.network.EditorChangePayload;
import com.kuronami.guide.network.EditorReplyPayload;
import com.kuronami.guide.network.EditorStatePayload;
import com.kuronami.guide.network.OpenPayload;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.ScreenBindOpenPayload;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.network.TeamPayload;

import java.util.function.Consumer;

/**
 * The client-side receivers for the play payloads, held here so the loader entrypoints can delegate to them
 * without referencing client classes from code that also loads on a dedicated server. The client's own setup
 * (the loader's client initializer) points each field at the real handler; until then they drop the payload.
 */
public final class ClientPayloadHooks {

    private ClientPayloadHooks() {
    }

    public static Consumer<SyncPayload> onSync = payload -> { };
    public static Consumer<ProgressPayload> onProgress = payload -> { };
    public static Consumer<OpenPayload> onOpen = payload -> { };
    public static Consumer<CrateLootPayload> onCrateLoot = payload -> { };
    public static Consumer<TeamPayload> onTeam = payload -> { };
    public static Consumer<CuePayload> onCue = payload -> { };
    public static Consumer<EditorReplyPayload> onEditorReply = payload -> { };
    public static Consumer<EditorStatePayload> onEditorState = payload -> { };
    public static Consumer<EditorChangePayload> onEditorChange = payload -> { };
    public static Consumer<ScreenBindOpenPayload> onScreenBindOpen = payload -> { };
    public static Consumer<PartDataPayload> onPartData = payload -> { };
}
