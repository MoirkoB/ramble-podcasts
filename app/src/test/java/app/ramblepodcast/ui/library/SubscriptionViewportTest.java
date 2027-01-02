package app.ramblepodcast.ui.library;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public final class SubscriptionViewportTest {
    private static final List<String> KEYS = Arrays.asList(null, "Pine", "WAN", "Books");

    private static void check(SubscriptionViewport state, String title, String queue) {
        if (!Objects.equals(state.heading, title) || !Objects.equals(state.queue, queue))
            throw new AssertionError(
                    "Unexpected heading or queue: " + state.heading + " / " + state.queue);
    }

    @Test
    public void followsSwipeAndReversalWithoutChangingQueue() {
        check(SubscriptionViewport.resolve(KEYS, "Pine", 2, true, false), "WAN", "Pine");
        check(SubscriptionViewport.resolve(KEYS, "Pine", 1, true, false), "Pine", "Pine");
        check(SubscriptionViewport.resolve(KEYS, "Pine", 1, false, false), "Pine", "Pine");
    }

    @Test
    public void rapidChangesAndReturnToAll() {
        check(SubscriptionViewport.resolve(KEYS, "Pine", 2, false, false), "WAN", "WAN");
        check(SubscriptionViewport.resolve(KEYS, "WAN", 3, true, false), "Books", "WAN");
        check(SubscriptionViewport.resolve(KEYS, "WAN", 3, false, false), "Books", "Books");
        check(SubscriptionViewport.resolve(KEYS, "Pine", 0, true, false), null, "Pine");
        check(SubscriptionViewport.resolve(KEYS, "Pine", 0, false, false), null, null);
        check(SubscriptionViewport.resolve(KEYS, null, 1, true, false), "Pine", null);
    }

    @Test
    public void selectionResizeAndRemovedFeed() {
        check(SubscriptionViewport.resolve(KEYS, "Books", 1, false, true), "Books", "Books");
        check(SubscriptionViewport.resolve(KEYS, "Books", -1, false, false), "Books", "Books");
        check(SubscriptionViewport.resolve(KEYS, "Removed", 4, false, false), null, null);
        if (!SubscriptionViewport.shortSidebar(360) || SubscriptionViewport.shortSidebar(720))
            throw new AssertionError("Short and unfolded headers must differ");
    }
}
