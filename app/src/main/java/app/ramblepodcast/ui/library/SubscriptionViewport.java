package app.ramblepodcast.ui.library;

import java.util.List;

/** A null feed key denotes All episodes. Visible and committed keys can differ during a drag. */
final class SubscriptionViewport {
    final String heading;
    final String queue;

    private SubscriptionViewport(String heading, String queue) {
        this.heading = heading;
        this.queue = queue;
    }

    static SubscriptionViewport resolve(
            List<String> keys,
            String selected,
            int currentPage,
            boolean moving,
            boolean selecting) {
        String committed = keys.contains(selected) ? selected : null;
        if (selecting || currentPage < 0 || currentPage >= keys.size()) {
            return new SubscriptionViewport(committed, committed);
        }
        String visible = keys.get(currentPage);
        return new SubscriptionViewport(visible, moving ? committed : visible);
    }

    static boolean shortSidebar(float heightDp) {
        return heightDp < 480f;
    }
}
