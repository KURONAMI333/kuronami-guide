package com.kuronami.guide.client;

/**
 * Pure colour derivations for inline page decorations (badges, highlights, underlines), item cards and full-screen
 * scene chrome. Game-independent so every contrast guarantee can be verified in JUnit across paper, dark,
 * high-contrast, glass and custom palettes without booting Minecraft.
 */
final class GuideDecorStyle {

    private GuideDecorStyle() {
    }

    /** Surface, border, text ink and bold flag for an inline or header badge. */
    record BadgeColors(int bg, int border, int text, boolean bold) {
    }

    /** Lower-half highlighter strip colour and guaranteed-contrast text ink. */
    record MarkColors(int band, int text) {
    }

    /** Surface, border, left accent stripe, header ink and divider colour for a {@code :::card} block. */
    record CardColors(int bg, int border, int bar, int headerText, int divider) {
    }

    /** Scrim-safe chrome colours for the full-screen 3D scene viewer. */
    record SceneChromeColors(int bright, int muted, int dim,
                             int chipIdle, int chipHover, int chipActive, int chipBorder,
                             boolean lightOnDark) {
    }

    /** Scales {@code argb}'s alpha channel by {@code alpha} (0..1); an RGB value with 0 alpha is treated as opaque. */
    static int withAlpha(int argb, float alpha) {
        int baseAlpha = (argb >>> 24) == 0 ? 255 : (argb >>> 24);
        int outAlpha = (int) (Math.max(0f, Math.min(1f, alpha)) * baseAlpha);
        return (outAlpha << 24) | (argb & 0xFFFFFF);
    }

    /** Composites a possibly translucent foreground over an opaque background for WCAG contrast checks. */
    static int compositeOver(int fgArgb, int bgArgb) {
        int alpha = (fgArgb >>> 24) & 0xFF;
        if (alpha == 0) {
            return 0xFF000000 | (bgArgb & 0xFFFFFF);
        }
        if (alpha == 255) {
            return fgArgb;
        }
        return TextContrast.blendRgb(0xFF000000 | (bgArgb & 0xFFFFFF), fgArgb, alpha / 255f);
    }

    /** Badge palette for {@code neutral}, {@code accent}, {@code warn} or {@code ok}, with WCAG contrast enforced. */
    static BadgeColors badgeColors(String tone, int panel, int pageHeader, int hairline, int text,
                                   int accent, int pageHeading, int pageCalloutWarn, int calloutWarn,
                                   int doneGreen, int doneText) {
        String key = FtbText.normalizeBadgeTone(tone);
        if ("accent".equals(key)) {
            int bg = withAlpha(accent, 0.11f);
            int border = withAlpha(accent, 0.34f);
            int effBg = compositeOver(bg, panel);
            int ink = TextContrast.readableAgainst(effBg, pageHeading);
            return new BadgeColors(bg, border, ink, true);
        }
        if ("warn".equals(key)) {
            int bg = pageCalloutWarn;
            int border = withAlpha(calloutWarn, 0.45f);
            int effBg = compositeOver(bg, panel);
            int ink = TextContrast.readableAgainst(effBg, calloutWarn);
            return new BadgeColors(bg, border, ink, false);
        }
        if ("ok".equals(key)) {
            int bg = withAlpha(doneGreen, 0.11f);
            int border = withAlpha(doneGreen, 0.36f);
            int effBg = compositeOver(bg, panel);
            int ink = TextContrast.readableAgainst(effBg, doneText);
            return new BadgeColors(bg, border, ink, false);
        }
        int bg = withAlpha(pageHeader, 0.85f);
        int effBg = compositeOver(bg, panel);
        int ink = TextContrast.readableAgainst(effBg, text);
        return new BadgeColors(bg, withAlpha(hairline, 0.78f), ink, false);
    }

    /** Highlighter palette for {@code accent} or {@code warn}, keeping body text legible over the translucent band. */
    static MarkColors markColors(String tone, int panel, int accent, int calloutWarn, int baseText) {
        String key = FtbText.normalizeMarkTone(tone);
        int source = "warn".equals(key) ? calloutWarn : accent;
        int band = withAlpha(source, 0.24f);
        int effBg = compositeOver(band, panel);
        int ink = TextContrast.readableAgainst(effBg, baseText);
        return new MarkColors(band, ink);
    }

    /** Subtle underline colour: heading ink at 65% opacity so it reads distinctly from accent links. */
    static int underlineColor(int pageHeading) {
        return withAlpha(pageHeading, 0.65f);
    }

    /** Text ink for a quiet typographic {@code :::card} tag attribute (no pill box), with WCAG contrast enforced. */
    static int cardTagColor(String tone, int effBg, int textMuted, int pageHeading, int calloutWarn) {
        String t = PageDoc.normalizeCardTone(tone);
        int preferred = "warn".equals(t) ? calloutWarn : "accent".equals(t) ? pageHeading : textMuted;
        return TextContrast.readableAgainst(effBg, preferred);
    }

    /** Surface, border, left bar and header ink for a {@code :::card} block in {@code box}/{@code frame}/{@code section}/{@code bar}/{@code callout} style. */
    static CardColors cardColors(String tone, String style, boolean light, boolean glassSheet,
                                 int panel, int text, int hairline, int divider,
                                 int accent, int pageHeading, int pageCalloutWarn, int calloutWarn,
                                 int overlay0, int glassCalloutWarn) {
        String t = PageDoc.normalizeCardTone(tone);
        String s = PageDoc.normalizeCardStyle(style);
        boolean framed = PageDoc.isCardFramed(s);
        int bar;
        int bg = 0;
        int border = 0;
        int rule = divider;
        if ("warn".equals(t)) {
            bar = calloutWarn;
            if (framed) {
                bg = glassSheet ? glassCalloutWarn : pageCalloutWarn;
                border = withAlpha(calloutWarn, 0.42f);
            }
            rule = withAlpha(calloutWarn, 0.25f);
        } else if ("accent".equals(t)) {
            bar = accent;
            if (framed) {
                if (glassSheet) {
                    bg = withAlpha(accent, 0.09f);
                } else if (light) {
                    int base = TextContrast.blendRgb(0xFF000000 | (panel & 0xFFFFFF), text, 0.03f);
                    bg = 0xE8000000 | (TextContrast.blendRgb(base, accent, 0.055f) & 0xFFFFFF);
                } else {
                    bg = 0xE8000000 | (TextContrast.blendRgb(0xFF000000 | (panel & 0xFFFFFF), accent, 0.075f) & 0xFFFFFF);
                }
                border = withAlpha(accent, 0.34f);
            }
            rule = withAlpha(accent, 0.24f);
        } else {
            bar = withAlpha(pageHeading, 0.55f);
            if (framed) {
                if (glassSheet) {
                    bg = overlay0;
                } else if (light) {
                    // Subtle warm ecru over paper washi so book frames separate cleanly without UI-card heaviness.
                    bg = 0xE8000000 | (TextContrast.blendRgb(0xFF000000 | (panel & 0xFFFFFF), text, 0.035f) & 0xFFFFFF);
                } else {
                    bg = 0xE8000000 | (TextContrast.blendRgb(0xFF000000 | (panel & 0xFFFFFF), 0xFFFFFFFF, 0.045f) & 0xFFFFFF);
                }
                border = withAlpha(hairline, 0.85f);
            }
        }
        int effBg = framed ? compositeOver(bg, panel) : (0xFF000000 | (panel & 0xFFFFFF));
        int desiredHeader = "warn".equals(t) ? calloutWarn : pageHeading;
        int headerText = TextContrast.readableAgainst(effBg, desiredHeader);
        return new CardColors(bg, border, bar, headerText, rule);
    }

    /**
     * Header/footer chrome colours over {@link Ui#GROUND_SCRIM} in {@code GuideSceneScreen}. Light themes (such as
     * {@code paper}) pair dark ink with a dark translucent scrim, sinking the title and controls; when the scrim is
     * dark and the palette's own ink cannot meet WCAG 4.5:1 on it, switch to warm high-contrast light ink and light
     * translucent chip frames.
     */
    static SceneChromeColors sceneChrome(int groundScrim, int bright, int muted, int dim,
                                         int overlay0, int overlay1, int overlay2, int hairline) {
        int scrimBg = 0xFF000000 | (groundScrim & 0xFFFFFF);
        boolean darkScrim = TextContrast.luminance(scrimBg) < TextContrast.LIGHT_BACKGROUND;
        boolean lowContrast = TextContrast.contrast(bright, scrimBg) < TextContrast.MIN_CONTRAST
                || TextContrast.contrast(muted, scrimBg) < TextContrast.MIN_CONTRAST;
        if (darkScrim && lowContrast) {
            int lightBright = TextContrast.readableAgainst(scrimBg, 0xFFF5EFE2);
            int lightMuted = TextContrast.readableAgainst(scrimBg, 0xFFD6CEBE);
            int lightDim = TextContrast.readableAgainst(scrimBg, 0xFF9E9484);
            return new SceneChromeColors(lightBright, lightMuted, lightDim,
                    0x26F5EFE2, 0x3DF5EFE2, 0x55F5EFE2, 0x4CF5EFE2, true);
        }
        return new SceneChromeColors(bright, muted, dim, overlay0, overlay1, overlay2, hairline, false);
    }

    /**
     * Trims {@code text} with a trailing {@code "…"} so the styled string (prefixed with {@code "§l"} when
     * {@code bold} and not already bold-prefixed) never exceeds {@code maxW} pixels according to {@code widthOf}.
     * {@code widthOf} receives the exact styled candidate string, allowing callers to include both {@code §l} bold
     * expansion and any render {@code scale} factor.
     */
    static String trimToWidth(String text, int maxW, boolean bold, java.util.function.ToIntFunction<String> widthOf) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String prefix = bold && !text.startsWith("§l") && !text.startsWith("§L") ? "§l" : "";
        String full = prefix + text;
        if (maxW <= 0) {
            return prefix;
        }
        if (widthOf.applyAsInt(full) <= maxW) {
            return full;
        }
        String ellipsis = "…";
        if (widthOf.applyAsInt(prefix + ellipsis) > maxW) {
            int lo = 0;
            int hi = text.length();
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                int cut = safeCutIndex(text, mid);
                if (widthOf.applyAsInt(prefix + text.substring(0, cut)) <= maxW) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            return prefix + text.substring(0, safeCutIndex(text, lo));
        }
        int lo = 0;
        int hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            int cut = safeCutIndex(text, mid);
            if (widthOf.applyAsInt(prefix + text.substring(0, cut) + ellipsis) <= maxW) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return prefix + text.substring(0, safeCutIndex(text, lo)) + ellipsis;
    }

    private static int safeCutIndex(String text, int cut) {
        if (cut > 0 && cut < text.length() && Character.isHighSurrogate(text.charAt(cut - 1))) {
            cut--;
        }
        if (cut > 0 && text.charAt(cut - 1) == '§') {
            cut--;
        }
        return cut;
    }

    /**
     * Fallback caption drawn under an {@code {entity_view:...}} when {@code name=} is omitted: {@code style=silhouette}
     * hides the real mob display name behind {@code "???"}, while {@code normal} and {@code ink} keep {@code displayName}.
     */
    static String defaultEntityCaption(String style, String displayName) {
        if ("silhouette".equals(style)) {
            return "???";
        }
        return displayName == null ? "" : displayName;
    }
}
