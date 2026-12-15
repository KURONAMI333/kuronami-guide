package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuideHoldHudTest {
    @Test
    void crosshairCenterHandlesEvenAndOddSizes() {
        assertEquals(319.5f, GuideHoldHud.crosshairCenter(640), 0.0f);
        assertEquals(320.5f, GuideHoldHud.crosshairCenter(641), 0.0f);
    }
}
