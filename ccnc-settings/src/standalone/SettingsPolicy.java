package dev.ccnc.settings.api;

/** The standalone build keeps its stock Smart Control paths. */
final class SettingsPolicy {
    static boolean allowed(String pkg, int type, int key) { return true; }
}
