package com.sevtinge.hyperceiler.about.widget;

/** Pixel-based scroll calculations shared by the version card and the background. */
final class AboutHeaderMotion {
    private AboutHeaderMotion() {}

    static int scroll(int contentY, int springY) {
        return Math.max(0, contentY) + Math.max(0, springY);
    }

    static int logoFadeStart(int logoBottom, int buttonMargin, int lift, boolean hasUpdate) {
        return Math.max(0, logoBottom - buttonMargin - (hasUpdate ? 0 : lift));
    }

    static float logoOpacity(int scroll, int inset, int start, int height) {
        return scroll == 0 ? 1f : opacity(scroll + inset - start, height);
    }

    static float versionOpacity(int scroll, int inset, int start) {
        return opacity(scroll, start - inset);
    }

    static float opacity(int distance, int range) {
        return 1f - clamp(distance / (float) Math.max(1, range));
    }

    static float overlap(int contentTop, int buttonBottom, int fadeDistance) {
        return clamp((contentTop - buttonBottom) / (float) Math.max(1, fadeDistance));
    }

    static float buttonOpacity(float entrance, float overlap) {
        return 0.99f * clamp(entrance) * clamp(overlap);
    }

    static boolean buttonInteractive(float opacity) {
        return opacity > 0.05f;
    }

    static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
