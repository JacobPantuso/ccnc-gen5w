package dev.ccnc.home;

/**
 * When ccNC's bar may cover part of the stock navigation's map ({@link MapOverlay}): only on the plain map, with no route
 * being searched, chosen or guided. Plain Java, tested off the car by ccnc-home/test/MapLogicTest.java.
 *
 * Seen on the car (250818): draw view 1 = map (also the route choice screen and guidance), 2 = search; route state
 * -1 = no route, 0 = guiding. The choice screen looks like the plain map to both, so a route search latches the bar off
 * until the engine says there is no route again (Route_Guide_Status 0), or the navigation was left without a route.
 */
final class MapLogic {
    static final int VIEW_MAP = 1, ROUTE_NONE = -1, GUIDE_NONE = 0;
    /** The map must look plain this long before the bar shows. */
    static final long SETTLE_MS = 700;

    private boolean routing;
    private long since = -1;

    /** VIT_START_ROUTESEARCH. */
    void searchStarted() { routing = true; since = -1; }

    /** A fresh (not sticky) Route_Guide_Status. */
    void guide(int state) { routing = state != GUIDE_NONE; since = -1; }

    /**
     * @param inFront  the stock navigation's map activity is the one in front
     * @param camera   the rear camera is on, or can't be read
     * @param view     the engine's draw view state; screen: the same from its sticky Navi_Screen_Changed. Both must say map
     * @param sticky   the sticky Route_Guide_Status, or null when there is none
     */
    boolean show(boolean enabled, boolean inFront, boolean camera, Integer view, Integer screen, Integer route, Integer sticky, long now) {
        if (!inFront && route != null && route == ROUTE_NONE && sticky != null && sticky == GUIDE_NONE) routing = false;
        boolean plain = enabled && inFront && !camera && !routing && view != null && view == VIEW_MAP
                && screen != null && screen == VIEW_MAP
                && route != null && route == ROUTE_NONE && sticky != null && sticky == GUIDE_NONE;
        if (!plain) { since = -1; return false; }
        if (since < 0) since = now;
        return now - since >= SETTLE_MS;
    }
}
