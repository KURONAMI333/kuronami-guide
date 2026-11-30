package com.kuronami.guide.state;

import com.kuronami.guide.data.Condition;

/**
 * Evaluation port for condition types the pure layer does not know. The server installs an implementation that can
 * read the game (v1 item, advancement and score conditions); JUnit installs none, so an unknown type never matches.
 */
public interface GameConditions {

    /** Whether the game-side condition holds for this actor at this time. */
    boolean evaluate(Condition.Leaf leaf, GuideState state, GuideState.Actor actor, GuideState.Time now);
}
