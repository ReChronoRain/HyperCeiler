package com.sevtinge.hyperceiler.about.widget;

/** Interprets the version recorded by Xiaomi's updater without comparing display labels. */
final class AboutHeaderUpdate {
    private AboutHeaderUpdate() {}

    static boolean isAvailable(String candidate, String installed) {
        if (candidate == null) {
            return false;
        }
        String version = candidate.trim();
        return !version.isEmpty() && !"null".equalsIgnoreCase(version)
                && !"{null}".equalsIgnoreCase(version) && !version.equals(installed);
    }
}
