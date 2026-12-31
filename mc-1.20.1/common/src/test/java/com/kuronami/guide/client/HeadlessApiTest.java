package com.kuronami.guide.client;

import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.GuideDataView;
import com.kuronami.guide.api.client.GuidePageWidget;
import com.kuronami.guide.api.client.GuideRecipeWidget;
import com.kuronami.guide.api.client.GuideSceneWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The headless surface of the client API: a book screen registers, is called with its context, falls back after a
 * failure once, and the data view answers safely before anything is synced.
 */
class HeadlessApiTest {

    private static final BookScreenFactory.Context CONTEXT =
            new BookScreenFactory.Context(null, "test:book", "test:chapter", "test:chapter/node");

    /**
     * Touching an item stack (the widgets hold one) initialises the item registry, which needs the vanilla
     * bootstrap. The 1.21.1 copy of this test ran in the loader's test source set, where the loader does it.
     */
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Screen screen(String title) {
        return new Screen(Component.literal(title)) {
        };
    }

    @Test
    void aBookScreenRegistersIsCalledAndUnregisters() {
        ResourceLocation id = new ResourceLocation("test", "holo_screen");
        List<BookScreenFactory.Context> seen = new ArrayList<>();
        GuideClientApi.registerBookScreen(id, context -> {
            seen.add(context);
            return screen("holo");
        });
        assertTrue(GuideClientApi.hasBookScreen("test:holo_screen"));
        Optional<Screen> made = GuideClientApi.createBookScreen("test:holo_screen", CONTEXT);
        assertTrue(made.isPresent());
        assertEquals(1, seen.size());
        assertEquals("test:book", seen.get(0).bookId());
        assertEquals("test:chapter", seen.get(0).chapterId());
        assertEquals("test:chapter/node", seen.get(0).nodeKey());
        assertTrue(GuideClientApi.unregisterBookScreen(id));
        assertFalse(GuideClientApi.hasBookScreen("test:holo_screen"));
        assertTrue(GuideClientApi.createBookScreen("test:holo_screen", CONTEXT).isEmpty());
        assertFalse(GuideClientApi.unregisterBookScreen(id));
    }

    @Test
    void aNullScreenKeepsTheStandardOne() {
        ResourceLocation id = new ResourceLocation("test", "null_screen");
        GuideClientApi.registerBookScreen(id, context -> null);
        assertTrue(GuideClientApi.createBookScreen("test:null_screen", CONTEXT).isEmpty());
        // returning null is not a failure: the id stays registered and is asked again
        assertTrue(GuideClientApi.hasBookScreen("test:null_screen"));
        GuideClientApi.unregisterBookScreen(id);
    }

    @Test
    void aThrowingFactoryFallsBackOnceAndRegisteringAgainRetries() {
        ResourceLocation id = new ResourceLocation("test", "boom_screen");
        AtomicInteger calls = new AtomicInteger();
        GuideClientApi.registerBookScreen(id, context -> {
            calls.incrementAndGet();
            throw new IllegalStateException("boom");
        });
        assertTrue(GuideClientApi.createBookScreen("test:boom_screen", CONTEXT).isEmpty());
        assertEquals(1, calls.get());
        assertFalse(GuideClientApi.hasBookScreen("test:boom_screen"));
        assertTrue(GuideClientApi.createBookScreen("test:boom_screen", CONTEXT).isEmpty());
        assertEquals(1, calls.get(), "a failed id is dropped for the session");
        GuideClientApi.registerBookScreen(id, context -> screen("fixed"));
        assertTrue(GuideClientApi.hasBookScreen("test:boom_screen"));
        assertTrue(GuideClientApi.createBookScreen("test:boom_screen", CONTEXT).isPresent());
        GuideClientApi.unregisterBookScreen(id);
    }

    @Test
    void aFactoryThatReentersGetsTheStandardScreenInsteadOfRecursing() {
        ResourceLocation id = new ResourceLocation("test", "reenter_screen");
        AtomicReference<Optional<Screen>> inner = new AtomicReference<>();
        GuideClientApi.registerBookScreen(id, context -> {
            inner.set(GuideClientApi.createBookScreen("test:reenter_screen", context));
            return null;
        });
        assertTrue(GuideClientApi.createBookScreen("test:reenter_screen", CONTEXT).isEmpty());
        assertNotNull(inner.get());
        assertTrue(inner.get().isEmpty(), "the second dispatch is refused while the first runs");
        GuideClientApi.unregisterBookScreen(id);
    }

    @Test
    void aFactoryCanOpenAnotherBookButNotItself() {
        ResourceLocation outer = new ResourceLocation("test", "nested_outer");
        ResourceLocation inner = new ResourceLocation("test", "nested_inner");
        AtomicReference<Optional<Screen>> other = new AtomicReference<>();
        AtomicReference<Optional<Screen>> self = new AtomicReference<>();
        GuideClientApi.registerBookScreen(inner, context -> screen("inner"));
        GuideClientApi.registerBookScreen(outer, context -> {
            other.set(GuideClientApi.createBookScreen("test:nested_inner", context));
            self.set(GuideClientApi.createBookScreen("test:nested_outer", context));
            return screen("outer");
        });
        assertTrue(GuideClientApi.createBookScreen("test:nested_outer", CONTEXT).isPresent());
        assertNotNull(other.get());
        assertTrue(other.get().isPresent(), "another registered book opens from inside a factory");
        assertNotNull(self.get());
        assertTrue(self.get().isEmpty(), "the same book does not re-enter while its factory runs");
        GuideClientApi.unregisterBookScreen(outer);
        GuideClientApi.unregisterBookScreen(inner);
    }

    @Test
    void theWidgetsStartEmptyAndSafe() {
        GuideSceneWidget scene = GuideSceneWidget.forTarget(null);
        assertFalse(scene.isAvailable());
        GuideRecipeWidget recipe = GuideRecipeWidget.forSpec(null);
        assertFalse(recipe.isAvailable());
        assertEquals(0, recipe.count());
        assertEquals(0, recipe.index());
        recipe.next();
        recipe.prev();
        GuidePageWidget page = GuidePageWidget.forEntry(null);
        assertFalse(page.isAvailable());
    }

    @Test
    void theDataViewAnswersSafelyWithNothingSynced() {
        List<GuideDataView.BookView> books = GuideClientApi.books();
        assertNotNull(books);
        assertTrue(books.isEmpty(), "a headless test has no guide data synced");
        assertTrue(GuideClientApi.book(null).isEmpty());
        assertTrue(GuideClientApi.book("").isEmpty());
        assertTrue(GuideClientApi.entry(null).isEmpty());
        assertTrue(GuideClientApi.search(null, "").isEmpty());
        assertTrue(GuideClientApi.search(null, null).isEmpty());
        assertTrue(GuideClientApi.search("test:book", "   ").isEmpty());
    }

    @Test
    void guideDataViewV4MethodsReturnSafeDefaultsWhenUnsynced() {
        assertFalse(GuideDataView.isReached(null));
        assertFalse(GuideDataView.isReached(""));
        assertFalse(GuideDataView.isReached("test:ch/entry"));

        assertFalse(GuideDataView.isAdvancementDone(null));
        assertFalse(GuideDataView.isAdvancementDone(""));
        assertFalse(GuideDataView.isAdvancementDone("minecraft:story/root"));

        assertFalse(GuideDataView.evalCondition(null, "test:ch/entry"));
        assertFalse(GuideDataView.evalCondition("   ", "test:ch/entry"));
        assertFalse(GuideDataView.evalCondition("advancement:minecraft:story/root", "test:ch/entry"));
        assertFalse(GuideDataView.evalCondition("reached:self", null));

        assertTrue(GuideDataView.softGuideCurrent(null).isEmpty());
        assertTrue(GuideDataView.softGuideCurrent("test:main").isEmpty());

        assertFalse(GuideDataView.isUnknownActive(null));
        assertFalse(GuideDataView.isUnknownActive(""));
        assertFalse(GuideDataView.isUnknownActive("test:ch/entry"));

        assertTrue(GuideDataView.activeStampTexture(null).isEmpty());
        assertTrue(GuideDataView.activeStampTexture("").isEmpty());
        assertTrue(GuideDataView.activeStampTexture("test:ch/entry").isEmpty());

        assertEquals("", GuideDataView.chapterSubtitle(null));
        assertEquals("", GuideDataView.chapterSubtitle(""));
        assertEquals("", GuideDataView.chapterSubtitle("test:ch"));
    }
}
