package app.ramblepodcast.ui.player;

/** A fresh down gesture at the top of the notes may close the panel. */
final class NotesPullRule {
    static final int WAIT = 0, SCROLL = 1, PULL = 2;

    private NotesPullRule() {}

    static boolean canStart(int firstVisibleIndex, int offset, boolean panelOpen) {
        return panelOpen && firstVisibleIndex == 0 && offset == 0;
    }

    static int classify(float x, float y, float slop) {
        if (Math.max(Math.abs(x), Math.abs(y)) <= slop) return WAIT;
        return y > slop && y > 1.15f * Math.abs(x) ? PULL : SCROLL;
    }

    static boolean shouldClose(float down, float density) {
        return density > 0 && down >= 34f * density;
    }
}
