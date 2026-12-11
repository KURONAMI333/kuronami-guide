package com.kuronami.guide.state;

import com.kuronami.guide.data.Condition;

/**
 * Evaluation port for condition types the pure layer does not know. The server installs an implementation that can
 * read the game (v1 item, advancement and score conditions); JUnit installs none, so an unknown type never matches.
 * The answer is three-valued: {@code null} means this environment cannot answer the type at all (a typo, or the
 * addon that owns it is not installed), and the caller keeps the condition unknown instead of reading it as false,
 * so a {@code not} around it cannot open the gate on the server while the client keeps it closed.
 */
public interface GameConditions {

    /** Whether the game-side condition holds for this actor at this time, or null when it cannot be answered here. */
    Boolean evaluate(Condition.Leaf leaf, GuideState state, GuideState.Actor actor, GuideState.Time now);
}
