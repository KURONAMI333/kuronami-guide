package com.kuronami.guide.server;

/**
 * Wave 1 (1.20.1) placeholder for the condition gauge seam. The real {@code ConditionGauge} judges one condition
 * against a live player ({@code ServerPlayer}) through the reader registry and lands with the loader port in
 * Wave 2; Wave 1 keeps only its pure bound check, verbatim, which is what the gauge tests exercise.
 */
public final class ConditionGauge {

    private ConditionGauge() {
    }

    /** Whether {@code value} lies inside the bounds; an unreadable (NaN) value is never within, and with no bounds any nonzero value counts. */
    public static boolean within(double value, Double min, Double max) {
        if (Double.isNaN(value)) {
            return false;
        }
        if (min == null && max == null) {
            return value != 0;
        }
        return (min == null || value >= min) && (max == null || value <= max);
    }
}
