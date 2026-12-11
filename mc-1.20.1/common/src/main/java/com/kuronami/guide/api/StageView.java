package com.kuronami.guide.api;

/**
 * Where one item stands for one player: its tile state, the stage being worked on, and how many stages are done.
 * Returned by {@code GuideProgress.item}.
 *
 * @param state      the item's state for this player
 * @param stage      the index of the stage being worked on (the first not-done stage); on a finished item the last
 *                   stage's index, and -1 when the item id names no item in the loaded book
 * @param doneStages how many leading stages are completed
 */
public record StageView(GuideApi.State state, int stage, int doneStages) {
}
