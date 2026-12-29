package dev.ccnc.home;

import java.util.HashSet;
import java.util.Set;

/**
 * What in the Theme Store the owner hasn't been told about or seen yet. Remembered per theme ("id") and per update
 * ("id@version"), so installing or removing one theme doesn't announce the others again. Plain Java, tested off the car.
 */
final class StoreNews {
    /** Themes and updates to mention. */
    int themes, updates;
    /** What to remember afterwards: everything known before plus everything in the store now. */
    final Set<String> seen;

    StoreNews(Set<String> before) { seen = new HashSet<String>(before); }

    /** One store theme; installed = its version on this car or null, newer = the store has a later one. */
    void add(String id, String version, String installed, boolean newer) {
        boolean known = !seen.add(id);
        if (installed == null) { if (!known) themes++; }
        else if (newer && seen.add(id + "@" + version)) updates++;
    }

    /** Null when there is nothing to say. */
    String message() {
        if (themes + updates == 0) return null;
        return dev.ccnc.common.Lang.f("ccNC Theme Store: {}.", (themes > 0 ? dev.ccnc.common.Lang.f(themes == 1 ? "{} new theme" : "{} new themes", themes) : "")
                + (themes > 0 && updates > 0 ? ", " : "") + (updates > 0 ? dev.ccnc.common.Lang.f(updates == 1 ? "{} update" : "{} updates", updates) : ""));
    }
}
