package com.kuronami.guide.network;

/**
 * Wave 1 (1.20.1) placeholder for the editor-change wire record. The real payload carries an accepted edit over
 * the loader packet API and lands with the network port in Wave 2; the changelog reads only these values.
 *
 * @param op        the op name the server applied
 * @param chapterId the chapter (or table or locale) it names
 * @param node      the node it is about, or "" for a chapter, table or locale change
 * @param count     how many nodes a batch op touched, 1 for a single change
 * @param undoOp    the op undo would take back next, or "" when there is nothing to undo
 * @param redoOp    the op redo would apply next, or "" when there is nothing to redo
 */
public record EditorChangePayload(String op, String chapterId, String node, int count, String undoOp, String redoOp) {
}
