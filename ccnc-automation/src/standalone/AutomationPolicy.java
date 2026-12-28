package dev.ccnc.automation;

import android.content.Context;

/** Preserve the original action set on standalone builds. */
final class AutomationPolicy {
    private AutomationPolicy() {}
    static boolean reverseTrigger() { return true; }
    static boolean supports(String type) { return true; }
    static boolean canRun(Context c) { return true; }
}
