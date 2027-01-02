package app.ramblepodcast.ui.player;

/** Two usable panes require room for both controls and readable notes. */
final class PlayerWindowLayout {
    private PlayerWindowLayout() {}

    // A short, narrow window cannot fit the stacked player plus the notes peek.
    // Wide landscape windows still have room to put the artwork beside the controls.
    static boolean useCompactPlayer(float widthDp, float heightDp) {
        return heightDp < 270f || (widthDp < 480f && heightDp < 400f);
    }

    // A nearly square cover display can keep a substantial square cover beside
    // the seek/transport area; do not activate for the Fold's tall cover display.
    static boolean useCoverSplit(float widthDp, float heightDp) {
        return useCompactPlayer(widthDp, heightDp)
                && widthDp >= 320f
                && heightDp >= 280f
                && widthDp >= heightDp * .90f;
    }

    /** The square cover is never cropped or enlarged to the cost of the controls. */
    static float coverArtSize(float paneWidthDp, float upperHeightDp) {
        if (!Float.isFinite(paneWidthDp) || !Float.isFinite(upperHeightDp)) return 0f;
        return Math.max(0f, Math.min(160f, Math.min(paneWidthDp * .36f, upperHeightDp)));
    }

    static boolean useDualPane(float widthDp, float heightDp) {
        return widthDp >= 600f && heightDp >= 400f;
    }
}
