package com.kuronami.guide.api.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One piece of a guide page that another mod draws itself: a machine's slots, a tank's remaining amount, a button
 * that fires an event when pressed. A pack puts the piece on a page with one whole line
 * (<pre>{@code
 * {part:example:machine_slots machine=example:press}
 * }</pre>
 * and this interface says how tall it is, how it draws, and how it answers a press. Register it once on the client
 * with {@link GuideClientApi#registerPart}:
 * <pre>{@code
 * Identifier id = Identifier.fromNamespaceAndPath("example", "machine_slots");
 * GuideClientApi.registerPart(id, new PagePart() {
 *     @Override public int measure(PartContext context, int maxWidth) { return 40; }
 *     @Override public void render(PartContext context, GuiGraphicsExtractor graphics, int x, int y, int width,
 *                                  int mouseX, int mouseY) { ... }
 * });
 * }</pre>
 * <p>
 * Everything arrives in the {@link PartContext}: the page that holds the piece, the arguments the pack wrote on the
 * line, and the piece's server data snapshot (an empty tag until the server answers, which is not a failure). A
 * piece that needs fresher data asks for it with {@link GuideClientApi#requestPartData(PartContext)}; a piece that
 * must change the book fires a named event with {@link GuideClientApi#sendEvent} and the server decides whether
 * that event may come from a client at all (see {@code EventSpec}).
 * <p>
 * A page row whose id has no registered piece is not drawn at all. A piece that throws is caught for that call
 * only: the row keeps its measured height and draws as an empty frame, the first failure of that type is logged
 * once, and the piece is asked again on the next frame — a broken piece never stops the page, and never stops
 * itself for good.
 */
public interface PagePart {

    /**
     * How tall this piece is at {@code maxWidth} (the page's text column), in GUI pixels. Returning 0 or less
     * draws no row for this occurrence. Called during layout, before every frame, with the data snapshot in the
     * context (empty until the server has answered).
     */
    int measure(PartContext context, int maxWidth);

    /**
     * Draws the piece with its top-left corner at {@code x}/{@code y}, {@code width} wide, inside the page's
     * scissor. {@code mouseX}/{@code mouseY} are screen coordinates. The height available is the one
     * {@link #measure} returned for this width.
     */
    void render(PartContext context, GuiGraphicsExtractor graphics, int x, int y, int width, int mouseX, int mouseY);

    /**
     * A press (or other button) landed on the piece at {@code x}/{@code y} relative to its top-left corner.
     * Return true when the piece took the press. The default takes nothing.
     */
    default boolean mouseClicked(PartContext context, double x, double y, int button) {
        return false;
    }
}
