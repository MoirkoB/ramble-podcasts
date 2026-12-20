package app.singleshow.podcast;

import java.util.List;

final class PodcastThemeArtwork {
    private PodcastThemeArtwork() {}

    /** Use the chosen active show, or the sole active show. A combined list has no cover. */
    static String choose(List<Store.Subscription> subscriptions, String selectedKey) {
        Store.Subscription only = null;
        int activeCount = 0;
        for (Store.Subscription subscription : subscriptions) {
            if (!subscription.active) continue;
            if (subscription.key.equals(selectedKey)) return subscription.artwork;
            only = subscription;
            activeCount++;
        }
        return activeCount == 1 ? only.artwork : "";
    }
}
