package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Theme contrast verification for inline badges, marks, cards and GuideSceneScreen dark-scrim chrome. */
class GuideDecorStyleTest {

    private record Palette(String name, boolean light, int panel, int pageHeader, int hairline, int divider,
                           int text, int accent, int pageHeading, int pageCalloutWarn, int calloutWarn,
                           int doneGreen, int doneText, int overlay0, int glassCalloutWarn) {
    }

    private static final List<Palette> PALETTES = List.of(
            // paper
            new Palette("paper", true, 0xFFF2E9D2, 0xFFFAF3E1, 0x333A2E22, 0x1A3A2E22,
                    0xFF3A2E22, 0xFF245B8A, 0xFF1C4A7A, 0xFFF2DFCC, 0xFFC4431A,
                    0xFF5A7A48, 0xFF46603A, 0x143A2E22, 0x40D4682A),
            // dark (default)
            new Palette("dark", false, 0xF21C1C1C, 0xFF252830, 0x24FFFFFF, 0x18FFFFFF,
                    0xFFDCDCDC, 0xFF5AB4E8, 0xFF7CC4FF, 0xFF301F18, 0xFFFFA042,
                    0xFF52B55A, 0xFF76D67C, 0x14FFFFFF, 0x4DA84222),
            // high contrast
            new Palette("high_contrast", false, 0xFF17181C, 0xFF22242B, 0x66FFFFFF, 0x33FFFFFF,
                    0xFFFFFFFF, 0xFFFFC400, 0xFFFFE066, 0xFF331B12, 0xFFFFC400,
                    0xFF52B55A, 0xFF76D67C, 0x14FFFFFF, 0x59BA441C),
            // custom light warm gold accent
            new Palette("custom_light", true, 0xFFF7F1E3, 0xFFFFFBF0, 0x333A2E22, 0x1A3A2E22,
                    0xFF2C2218, 0xFFE6B84C, 0xFFD4A024, 0xFFF5E3CF, 0xFFD96B27,
                    0xFF6B9E59, 0xFF5C8D4B, 0x143A2E22, 0x40D4682A)
    );

    @Test
    void everyBadgeToneMeetsWcagContrastAcrossAllThemes() {
        for (Palette p : PALETTES) {
            for (String tone : List.of("neutral", "accent", "warn", "ok")) {
                GuideDecorStyle.BadgeColors bc = GuideDecorStyle.badgeColors(tone, p.panel(), p.pageHeader(),
                        p.hairline(), p.text(), p.accent(), p.pageHeading(), p.pageCalloutWarn(), p.calloutWarn(),
                        p.doneGreen(), p.doneText());
                int effBg = GuideDecorStyle.compositeOver(bc.bg(), p.panel());
                double ratio = TextContrast.contrast(bc.text(), effBg);
                assertTrue(ratio >= TextContrast.MIN_CONTRAST - 0.05,
                        p.name() + "/" + tone + " contrast too low: " + ratio);
                assertEquals("accent".equals(tone), bc.bold());
            }
        }
    }

    @Test
    void markAndCardHeadersKeepContrastAcrossThemes() {
        for (Palette p : PALETTES) {
            for (String tone : List.of("accent", "warn")) {
                GuideDecorStyle.MarkColors mc = GuideDecorStyle.markColors(tone, p.panel(), p.accent(),
                        p.calloutWarn(), p.text());
                int effBg = GuideDecorStyle.compositeOver(mc.band(), p.panel());
                assertTrue(TextContrast.contrast(mc.text(), effBg) >= TextContrast.MIN_CONTRAST - 0.05,
                        p.name() + "/mark/" + tone);
            }
            for (String style : List.of("box", "bar")) {
                for (String tone : List.of("default", "accent", "warn")) {
                    GuideDecorStyle.CardColors cc = GuideDecorStyle.cardColors(tone, style, p.light(), false,
                            p.panel(), p.text(), p.hairline(), p.divider(), p.accent(), p.pageHeading(),
                            p.pageCalloutWarn(), p.calloutWarn(), p.overlay0(), p.glassCalloutWarn());
                    int effBg = "box".equals(style) ? GuideDecorStyle.compositeOver(cc.bg(), p.panel()) : p.panel();
                    assertTrue(TextContrast.contrast(cc.headerText(), effBg) >= TextContrast.MIN_CONTRAST - 0.05,
                            p.name() + "/card/" + style + "/" + tone);
                    if ("bar".equals(style)) {
                        assertEquals(0, cc.bg());
                        assertEquals(0, cc.border());
                    }
                }
            }
        }
    }

    @Test
    void sceneScreenSwitchesToLightChromeOnDarkScrimUnderPaperTheme() {
        // Paper theme: dark GROUND_SCRIM (#66181410) with dark paper inks (#FF241B12 / #FF6B5B47)
        GuideDecorStyle.SceneChromeColors paper = GuideDecorStyle.sceneChrome(
                0x66181410, 0xFF241B12, 0xFF6B5B47, 0xFF8A7A64,
                0x143A2E22, 0x1F3A2E22, 0x4D3A2E22, 0x333A2E22);
        assertTrue(paper.lightOnDark(), "paper on dark scrim must lift inks to bright readable colours");
        int scrimBg = 0xFF181410;
        assertTrue(TextContrast.contrast(paper.bright(), scrimBg) >= TextContrast.MIN_CONTRAST);
        assertTrue(TextContrast.contrast(paper.muted(), scrimBg) >= TextContrast.MIN_CONTRAST);
        assertTrue(TextContrast.contrast(paper.dim(), scrimBg) >= TextContrast.MIN_CONTRAST);

        // Dark theme already has high-contrast bright ink on dark scrim -> untouched
        GuideDecorStyle.SceneChromeColors dark = GuideDecorStyle.sceneChrome(
                0xA6101010, 0xFFF4F4F4, 0xFF969696, 0xFF6C6C6C,
                0x14FFFFFF, 0x22FFFFFF, 0x38FFFFFF, 0x24FFFFFF);
        assertFalse(dark.lightOnDark(), "dark theme keeps its own chrome untouched");
        assertEquals(0xFFF4F4F4, dark.bright());
    }

    @Test
    void trimToWidthRespectsBoldExpansionAndHeadingScale() {
        // Simulate Minecraft font width: 6px per char plain, 7px per char when bold (§l), scaled by 1.25f.
        java.util.function.ToIntFunction<String> scaledBoldWidth = s -> {
            boolean bold = s.startsWith("§l");
            String body = bold ? s.substring(2) : s;
            int px = body.length() * (bold ? 7 : 6);
            return Math.round(px * 1.25f);
        };
        int maxW = 60;
        String trimmed = GuideDecorStyle.trimToWidth("LongAccentBadgeLabel", maxW, true, scaledBoldWidth);
        assertTrue(trimmed.startsWith("§l"), "bold badge keeps §l prefix");
        assertTrue(trimmed.endsWith("…"), "overflowing badge appends ellipsis");
        assertTrue(scaledBoldWidth.applyAsInt(trimmed) <= maxW,
                "trimmed bold scaled badge must fit inside maxW: " + scaledBoldWidth.applyAsInt(trimmed));

        String fits = GuideDecorStyle.trimToWidth("OK", maxW, true, scaledBoldWidth);
        assertEquals("§lOK", fits);
        assertEquals("Plain", GuideDecorStyle.trimToWidth("Plain", maxW, false, scaledBoldWidth));
    }

    @Test
    void defaultEntityCaptionHidesSilhouetteNameAndKeepsNormalAndInk() {
        assertEquals("???", GuideDecorStyle.defaultEntityCaption("silhouette", "Warden"));
        assertEquals("Warden", GuideDecorStyle.defaultEntityCaption("normal", "Warden"));
        assertEquals("Warden", GuideDecorStyle.defaultEntityCaption("ink", "Warden"));
        assertEquals("", GuideDecorStyle.defaultEntityCaption("normal", null));
    }

    @Test
    void tagReferenceHelperIdentifiesTagsSafely() {
        assertTrue(GuideItems.isTagRef("#minecraft:planks"));
        assertFalse(GuideItems.isTagRef("#"));
        assertFalse(GuideItems.isTagRef("minecraft:oak_planks"));
        assertFalse(GuideItems.isTagRef(""));
        assertFalse(GuideItems.isTagRef(null));
        assertEquals(0, GuideItems.tagIndex(5000L, 0));
        assertEquals(2, GuideItems.tagIndex(2500L, 4));
    }
}
