package app.ramblepodcast.ui.player;

/** Pixel geometry for a horizontal half-open folding feature, in player-local coordinates. */
final class FlexPlayerLayout {
    private FlexPlayerLayout() {}

    /** A zero-height crease is valid. An out-of-window/non-spanning feature is not. */
    static boolean intersects(
            float left,
            float top,
            float right,
            float bottom,
            float windowX,
            float windowY,
            float width,
            float height) {
        return Float.isFinite(left)
                && Float.isFinite(top)
                && Float.isFinite(right)
                && Float.isFinite(bottom)
                && Float.isFinite(windowX)
                && Float.isFinite(windowY)
                && Float.isFinite(width)
                && Float.isFinite(height)
                && width > 0
                && height > 0
                && right > left
                && bottom >= top
                && left <= windowX + 1
                && right >= windowX + width - 1
                && top > windowY
                && bottom < windowY + height;
    }

    static int animatedLowerStart(int height, float lower, float progress) {
        return Math.round(clamp(lower, 0, height) * clamp(progress, 0, 1));
    }

    /** The normal player is bottom-packed. Tabletop centers the same content in the lower pane. */
    static Plan plan(
            int height, int contentsHeight, int gap, float upper, float lower, float progress) {
        int content = Math.max(0, Math.min(height, contentsHeight));
        float t = clamp(progress, 0, 1);
        float bottom = clamp(lower, 0, height);
        float top = clamp(upper, 0, bottom);
        float flatY = height - content;
        float foldedY = Math.max(bottom, bottom + (height - bottom - content) / 2f);
        // During a transition content can be taller than the eventual lower pane. The
        // caller constrains measurement progressively; clamp to the currently visible region.
        int detailsY =
                Math.round(
                        clamp(
                                flatY + (foldedY - flatY) * t,
                                Math.min(animatedLowerStart(height, lower, t), height - content),
                                height - content));
        float flatArt = Math.max(0, flatY - gap);
        float foldedArt = Math.min(top, Math.max(0, foldedY - gap));
        int coverHeight =
                Math.round(
                        clamp(flatArt + (foldedArt - flatArt) * t, 0, Math.max(0, detailsY - gap)));
        return new Plan(coverHeight, detailsY);
    }

    /** Wide flat dual-pane geometry is exactly preserved at t=0, including swap. */
    static Regions regions(
            int width,
            int height,
            int spacing,
            int peekOffset,
            int openOffset,
            int notesOffset,
            boolean swapped,
            float progress) {
        final int flatPlayer = Math.max(0, width - spacing) / 2;
        final int flatNotes = Math.max(0, width - flatPlayer - spacing);
        final float t = clamp(progress, 0, 1);
        // Move the existing notes pane down before widening it across the player.
        // The inverse path slides it back to the side before raising it.
        float vertical = clamp(t / .35f, 0, 1);
        float horizontal = wideProgress(t);
        return new Regions(
                mix(swapped ? flatNotes + spacing : 0, 0, horizontal),
                mix(flatPlayer, width, horizontal),
                mix(height, peekOffset, horizontal),
                mix(swapped ? 0 : flatPlayer + spacing, 0, horizontal),
                mix(0, notesOffset, vertical),
                mix(flatNotes, width, horizontal),
                mix(height, Math.max(0, height - openOffset), horizontal));
    }

    /** Upper art/info and lower transport positions, using each measured child's size. */
    static WideContent wideContent(
            int width,
            int height,
            int metaWidth,
            int metaHeight,
            int controlWidth,
            int controlHeight,
            int gap,
            float upper,
            float lower,
            float progress) {
        float t = clamp(progress, 0, 1);
        int up = Math.round(clamp(upper, 0, height));
        int lo = Math.round(clamp(lower, up, height));
        int flatMetaY = Math.max(0, height - metaHeight - controlHeight);
        int flatArtH = Math.max(0, flatMetaY - gap);
        float horizontal = wideHorizontal(t);
        float vertical = clamp((t - .45f) / .55f, 0, 1);
        float transport = clamp((t - .70f) / .30f, 0, 1);
        int coverW = mix(width, Math.round(width * .44f), horizontal);
        int coverH = mix(flatArtH, up, t);
        int metaX = mix((width - metaWidth) / 2, width - metaWidth, horizontal);
        int metaY = mix(flatMetaY, Math.max(0, (up - metaHeight) / 2), vertical);
        // Long titles can change natural height as the region widens; protect both
        // groups while their horizontal bounds still intersect mid-transition.
        if (coverW > metaX) coverH = Math.min(coverH, Math.max(0, metaY - gap));
        int foldedControlY = lo + Math.max(0, (height - lo - controlHeight) / 2);
        int controlY = mix(Math.max(0, height - controlHeight), foldedControlY, transport);
        int controlX = (width - controlWidth) / 2;
        if (metaX < controlX + controlWidth && metaX + metaWidth > controlX) {
            controlY =
                    Math.min(
                            Math.max(0, height - controlHeight),
                            Math.max(controlY, metaY + metaHeight));
        }
        return new WideContent(coverW, coverH, metaX, metaY, controlX, controlY);
    }

    static float wideProgress(float progress) {
        return clamp((progress - .35f) / .65f, 0, 1);
    }

    static float wideHorizontal(float progress) {
        return clamp(progress / .45f, 0, 1);
    }

    private static int mix(int a, int b, float t) {
        return Math.round(a + (b - a) * t);
    }

    static final class Regions {
        final int playerX, playerWidth, playerHeight, notesX, notesY, notesWidth, notesHeight;

        Regions(
                int playerX,
                int playerWidth,
                int playerHeight,
                int notesX,
                int notesY,
                int notesWidth,
                int notesHeight) {
            this.playerX = playerX;
            this.playerWidth = playerWidth;
            this.playerHeight = playerHeight;
            this.notesX = notesX;
            this.notesY = notesY;
            this.notesWidth = notesWidth;
            this.notesHeight = notesHeight;
        }
    }

    static final class WideContent {
        final int coverWidth, coverHeight, metaX, metaY, controlX, controlY;

        WideContent(
                int coverWidth, int coverHeight, int metaX, int metaY, int controlX, int controlY) {
            this.coverWidth = coverWidth;
            this.coverHeight = coverHeight;
            this.metaX = metaX;
            this.metaY = metaY;
            this.controlX = controlX;
            this.controlY = controlY;
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    static final class Plan {
        final int coverHeight;
        final int detailsY;

        Plan(int coverHeight, int detailsY) {
            this.coverHeight = coverHeight;
            this.detailsY = detailsY;
        }
    }
}
