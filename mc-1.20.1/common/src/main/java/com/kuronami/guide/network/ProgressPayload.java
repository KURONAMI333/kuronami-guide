package com.kuronami.guide.network;

/**
 * Wave 1 (1.20.1) placeholder for the progress payload seam. The real {@code ProgressPayload} is a 1.21 packet
 * record ({@code CustomPacketPayload} with a stream codec) and lands with the loader port in Wave 2; Wave 1
 * keeps only its size bound, at the real value, which is what the pure fit tests measure against.
 */
public final class ProgressPayload {

    /** The largest progress blob one packet may carry. */
    public static final int MAX = 1000 * 1024;

    private ProgressPayload() {
    }
}
