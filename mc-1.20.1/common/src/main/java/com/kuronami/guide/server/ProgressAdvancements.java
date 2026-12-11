package com.kuronami.guide.server;

import com.google.gson.JsonElement;
import com.kuronami.guide.api.ProgressEvent;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.datapack.ItemStageTrigger;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.team.TeamResolver;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import com.kuronami.guide.platform.ResourceIds;

/**
 * The server side of the data-pack progress口: judging a {@code kuronami_guide:progress} loot condition's
 * {@code check} with the one condition evaluator, and firing the {@code kuronami_guide:item_stage} advancement
 * trigger. Firing hangs off the one place stage advances are announced
 * ({@link ProgressNotifier#fireProgress} calls {@link #onStageAdvanced}), and {@link #catchUp} runs from the
 * existing login handling, so a stage completed while a teammate was offline still grants their criterion when
 * they join. This class is Guide's own wiring, not part of the public API.
 */
public final class ProgressAdvancements {

    private ProgressAdvancements() {
    }

    /**
     * Whether one guide condition holds for this player right now. {@code check} is the guide condition JSON as
     * written ({@code item_stage}/{@code value}/{@code all}/{@code any}/{@code not} and registered types); it
     * goes through {@link GuideRules#evaluate}, the same evaluator the book's own gates use. Anything that is
     * not a condition object is false.
     */
    public static boolean checkMet(@Nullable ServerPlayer player, @Nullable JsonElement check) {
        if (player == null || check == null || !check.isJsonObject()) {
            return false;
        }
        Condition condition = Condition.of(check.deepCopy());
        if (condition == null) {
            return false;
        }
        return ProgressData.guideRules().evaluate(condition, ProgressService.guideState(player),
                ProgressService.guideActor(player), ProgressService.guideNow(player));
    }

    /**
     * Fires {@code kuronami_guide:item_stage} for one stage advance: every online player the item is shared
     * with (a personal item reaches only the player who advanced it). Each recipient is judged on their own
     * done stages, so a shared item fires for teammates whose stage count already includes this advance.
     */
    static void onStageAdvanced(@Nullable ProgressEvent event) {
        if (event == null || event.kind() != ProgressEvent.Kind.STAGE_ADVANCED
                || event.player() == null || event.itemId() == null) {
            return;
        }
        ServerPlayer actor = event.player();
        if (ServerPlayers.isFake(actor)) {
            return;
        }
        GuideRules rules = ProgressData.guideRules();
        Item item = rules.data().item(event.itemId().toString());
        if (item == null) {
            return;
        }
        List<ServerPlayer> recipients = rules.itemScope(item) == GuideState.Scope.TEAM
                ? List.copyOf(TeamResolver.onlineMembers(actor.server, actor.getUUID()))
                : List.of(actor);
        // the stage that just completed counts even where the completion was recorded on the v1 side only
        int atLeast = event.stage() + 1;
        for (ServerPlayer recipient : recipients) {
            if (ServerPlayers.isFake(recipient)) {
                continue;
            }
            int done = Math.max(atLeast, doneStages(rules, recipient, item));
            ItemStageTrigger.INSTANCE.fire(recipient, event.itemId(), done);
        }
    }

    /**
     * Login catch-up: fires {@code kuronami_guide:item_stage} for every item this player has already advanced,
     * so criteria granted while they were offline arrive now. Vanilla grants a criterion once, so catch-up
     * after a live firing changes nothing.
     */
    static void catchUp(@Nullable ServerPlayer player) {
        if (player == null || ServerPlayers.isFake(player)) {
            return;
        }
        GuideRules rules = ProgressData.guideRules();
        GuideState state = ProgressService.guideState(player);
        GuideState.Actor actor = ProgressService.guideActor(player);
        GuideState.Time now = ProgressService.guideNow(player);
        for (Item item : rules.data().items().values()) {
            int done = rules.doneStages(item, state, actor, now);
            ResourceLocation itemId = done <= 0 ? null : ResourceIds.tryParse(item.key());
            if (itemId != null) {
                ItemStageTrigger.INSTANCE.fire(player, itemId, done);
            }
        }
    }

    /** The stages of one item this player has done, read in their own bucket. */
    private static int doneStages(GuideRules rules, ServerPlayer player, Item item) {
        return rules.doneStages(item, ProgressService.guideState(player), ProgressService.guideActor(player),
                ProgressService.guideNow(player));
    }
}
