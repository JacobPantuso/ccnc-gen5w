package dev.ccnc.home;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.List;

/**
 * What the connected iPhone tells the unit over CarPlay (CarPlayFeed), for the other ccNC apps. Reading needs
 * dev.ccnc.permission.PHONE_DATA, a signature permission: only apps signed like ccNC Home get calls and the route.
 * {@code content://dev.ccnc.home.carplay/...}, one row each unless said:
 * <ul>
 * <li>{@code route}: state, maneuver_state, road, destination, source, eta (ms since 1970, 0 none), time_left (s),
 *     distance_left (m), distance_left_text, distance_left_units, to_next (m), to_next_text, to_next_units,
 *     next (index of the next maneuver, -1 none), maneuver_count, lanes ("0,1,2": per lane, 2 preferred), lane_text,
 *     updated (ms). -1 or null where the phone sent nothing.</li>
 * <li>{@code maneuvers}: a row per maneuver kept: idx, description, type, after_road, distance (m), distance_text,
 *     units, driving_side, junction, current (1 for the ones shown now).</li>
 * <li>{@code calls}: a row per call that isn't over: id, number, name, status, direction, start.</li>
 * <li>{@code phone}: connected, name, operator, signal (0-5), battery (%), charging, utc_offset (min, null unknown),
 *     voicemail, call_count, muted.</li>
 * </ul>
 * Distance units: 0 km, 1 mi, 2 m, 3 yd, 4 ft. The values mean what CarPlayFeed says they do. Register a
 * ContentObserver on content://dev.ccnc.home.carplay (with descendants) to hear about changes.
 * The permission is defined by ccNC Home: on Android 4.4 an app that uses it must be installed after Home.
 */
public final class CarPlayProvider extends ContentProvider {

    @Override public boolean onCreate() {
        // the provider comes up with Home's process: so does the feed, even before Home's screen does
        CarPlayFeed.get(getContext()).start();
        return true;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        CarPlayFeed f = CarPlayFeed.get(getContext());
        String what = uri.getLastPathSegment();
        Cursor c = null;
        if ("route".equals(what)) c = route(f.route());
        else if ("maneuvers".equals(what)) c = maneuvers(f.route());
        else if ("calls".equals(what)) c = calls(f.calls());
        else if ("phone".equals(what)) c = phone(f.phone());
        // CarPlayFeed calls notifyChange on content://dev.ccnc.home.carplay whenever the phone says something new
        if (c != null) c.setNotificationUri(getContext().getContentResolver(), CarPlayFeed.URI);
        return c;
    }

    private static Cursor route(CarPlayFeed.Route r) {
        MatrixCursor m = new MatrixCursor(new String[]{"state", "maneuver_state", "road", "destination", "source", "eta",
                "time_left", "distance_left", "distance_left_text", "distance_left_units", "to_next", "to_next_text",
                "to_next_units", "next", "maneuver_count", "lanes", "lane_text", "updated"});
        String lanes = null, laneText = null;
        if (r.lanes != null) {
            StringBuilder b = new StringBuilder();
            for (int s : r.lanes.status) b.append(b.length() > 0 ? "," : "").append(s);
            lanes = b.toString();
            laneText = r.lanes.instruction;
        }
        m.addRow(new Object[]{r.state, r.maneuverState, r.road, r.destination, r.source, r.eta, r.timeLeft, r.distanceLeft,
                r.distanceLeftText, r.distanceLeftUnits, r.toNext, r.toNextText, r.toNextUnits,
                r.current.length > 0 ? r.current[0] : -1, r.maneuverCount, lanes, laneText, r.updated});
        return m;
    }

    private static Cursor maneuvers(CarPlayFeed.Route r) {
        MatrixCursor m = new MatrixCursor(new String[]{"idx", "description", "type", "after_road", "distance",
                "distance_text", "units", "driving_side", "junction", "current"});
        for (CarPlayFeed.Maneuver x : r.maneuvers.values()) {
            boolean cur = false;
            for (int c : r.current) if (c == x.index) cur = true;
            m.addRow(new Object[]{x.index, x.description, x.type, x.afterRoad, x.distance, x.distanceText, x.units,
                    x.drivingSide, x.junction, cur ? 1 : 0});
        }
        return m;
    }

    private static Cursor calls(List<CarPlayFeed.Call> calls) {
        MatrixCursor m = new MatrixCursor(new String[]{"id", "number", "name", "status", "direction", "start"});
        for (CarPlayFeed.Call c : calls) m.addRow(new Object[]{c.id, c.number, c.name, c.status, c.direction, c.start});
        return m;
    }

    private static Cursor phone(CarPlayFeed.Phone p) {
        MatrixCursor m = new MatrixCursor(new String[]{"connected", "name", "operator", "signal", "battery", "charging",
                "utc_offset", "voicemail", "call_count", "muted"});
        m.addRow(new Object[]{p.connected ? 1 : 0, p.name, p.operator, p.signal, p.battery, p.charging,
                p.utcOffset == Integer.MIN_VALUE ? null : p.utcOffset, p.voicemail, p.callCount, p.muted ? 1 : 0});
        return m;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
