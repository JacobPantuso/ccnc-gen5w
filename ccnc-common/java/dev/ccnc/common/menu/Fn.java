package dev.ccnc.common.menu;

/**
 * Small callback interfaces for menu rows (java.util.function needs API 24; the car runs API 19). Implement them
 * as anonymous classes: the build compiles against the SDK's android.jar, which has no LambdaMetafactory, so
 * lambdas and method references don't compile.
 */
public final class Fn {
    private Fn() {}
    public interface Bool { boolean get(); }
    public interface SetBool { void set(boolean v); }
    public interface Int { int get(); }
    public interface SetInt { void set(int v); }
    public interface Str { String get(); }
    /** A tap action. Gets the menu screen so it can drill into a page, refresh, go back or start an activity. */
    public interface Act { void run(MenuActivity m); }
    /** Fills a page with rows. Runs every time the page is shown, so getters are always re-read. */
    public interface Build { void build(Page p); }
}
