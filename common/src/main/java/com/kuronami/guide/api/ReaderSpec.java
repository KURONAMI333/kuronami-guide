package com.kuronami.guide.api;

import java.util.Arrays;
import java.util.List;

/**
 * The editor declaration a {@link StateReader} is registered with: the fields its {@code args} object takes.
 * Written exactly like a task type's fields:
 * <pre>{@code
 * new ReaderSpec(List.of(GuideField.text("machine", "example.field.machine")))
 * }</pre>
 * <p>
 * The editor uses this to draw one row per field in a later version; for now it is stored with the registration
 * and read back through {@link GuideApi#stateReaderFields}, and the editor does not draw a reader's fields yet.
 *
 * @param fields the {@code args} members the reader reads; empty when the reader takes no arguments
 */
public record ReaderSpec(List<GuideField> fields) {

    public ReaderSpec {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    /** A reader that takes no arguments. */
    public static ReaderSpec empty() {
        return new ReaderSpec(List.of());
    }

    /** A reader taking the given argument fields. */
    public static ReaderSpec of(GuideField... fields) {
        return new ReaderSpec(fields == null ? List.of() : Arrays.asList(fields));
    }
}
