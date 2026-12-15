package com.kuronami.guide.api.client;

/**
 * A host screen that can open a scene full-screen and expects to come back to the very page (and scene) it
 * left. {@link GuideSceneWidget} marks such a host before the hop, so the host's {@code removed()} keeps its
 * scenes, part data and book look intact for the return instead of treating the hop as a close.
 */
public interface ExpandedSceneParent {

    /** The next full-screen scene hop is a visit, not a close: keep this screen's state for the return. */
    void markOpeningExpandedScene();
}
