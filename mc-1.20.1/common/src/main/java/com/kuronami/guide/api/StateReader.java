package com.kuronami.guide.api;

/**
 * A way to read one number out of the running game for a condition, registered with
 * {@link GuideApi#registerStateReader}:
 * <pre>{@code
 * GuideApi.registerStateReader(id, new ReaderSpec(List.of(
 *         GuideField.text("machine", "example.field.machine"))),
 *         context -> machineLevel(context.player(), context.args()));
 * }</pre>
 * A pack then writes the number's bounds next to the type and Guide does the comparing, in one place:
 * <pre>{@code
 * {"type": "example:tank_level", "args": {"machine": "example:press"}, "min": 1000}
 * }</pre>
 * Return {@link Double#NaN} when the number cannot be read right now (its chunk is unloaded, the block is gone):
 * the condition is then false. A reader that throws is treated the same way for that check, and the failure is
 * logged once per type. The same {@code (player, type, args)} is read at most once per server tick.
 * <p>
 * A boolean {@link GuideConditionType} is this shape with 0/1 answers living in the same registry; registering one
 * under an id a reader holds replaces it, and the other way round.
 */
public interface StateReader {

    /** The number this reader reports for the context, or {@link Double#NaN} when it cannot be read now. */
    double read(StateContext context);
}
