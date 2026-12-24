package app.ramblepodcast.artwork;

import app.ramblepodcast.data.Store;

import java.util.List;

public final class PodcastThemeArtwork {
    private PodcastThemeArtwork() {}

    /** Use the chosen active show, or the sole active show. A combined list has no cover. */
    public static String choose(List<Store.Subscription> subscriptions, String selectedKey) {
        Store.Subscription only = null;
        int activeCount = 0;
        for (Store.Subscription subscription : subscriptions) {
            if (!subscription.visibility.phone) continue;
            if (subscription.key.equals(selectedKey)) return subscription.artwork;
            only = subscription;
            activeCount++;
        }
        return activeCount == 1 ? only.artwork : "";
    }
}
