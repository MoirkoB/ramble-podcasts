package app.ramblepodcast.ui.player;

/** Two usable panes require room for both controls and readable notes. */
final class PlayerWindowLayout {
    private PlayerWindowLayout() {}

    // A short, narrow window cannot fit the stacked player plus the notes peek.
    // Wide landscape windows still have room to put the artwork beside the controls.
    static boolean useCompactPlayer(float widthDp, float heightDp) {
        return heightDp < 270f || (widthDp < 480f && heightDp < 400f);
    }

    static boolean useDualPane(float widthDp, float heightDp) {
        return widthDp >= 600f && heightDp >= 400f;
    }
}
