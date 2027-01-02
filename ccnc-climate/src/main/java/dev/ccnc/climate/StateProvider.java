package dev.ccnc.climate;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;

import dev.ccnc.common.QuickCar;

/**
 * The climate as the car reports it, for ccNC Automation's triggers and conditions: call("state") answers at once with
 * what is known by then, as ints (a switch is 1 or 0; a part the car hasn't reported yet is left out), and "lacks", the
 * controls this car doesn't have. Read only: changes go through {@link VoiceReceiver}. Only ccNC-signed callers.
 *
 * <p>It has a source of its own, so a command waiting for the car never holds it up: started by the first question and
 * stopped {@link #KEEP_MS} after the last, so nothing listens to the car when no routine needs it.
 */
public final class StateProvider extends ContentProvider {
    private static final long KEEP_MS = 30000;
    private static final Climate.Source.Listener IGNORE = new Climate.Source.Listener() { @Override public void onClimate(Climate.State s) { } };

    private final Handler main = new Handler(Looper.getMainLooper());
    private DatcSource source;
    private final Runnable stop = new Runnable() { @Override public void run() {
        synchronized (StateProvider.this) { if (source != null) source.stop(); source = null; }
    } };

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null || !"state".equals(method)) return null;
        if (c.checkCallingOrSelfPermission("dev.ccnc.permission.VOICE") != PackageManager.PERMISSION_GRANTED) return null;
        if (!QuickCar.onCar(c)) return bundle(c, VoiceReceiver.demoReading(), false, true, true, true);
        DatcSource s;
        synchronized (this) {
            main.removeCallbacks(stop);
            main.postDelayed(stop, KEEP_MS);
            if (source == null) source = new DatcSource();
            if (!source.running()) source.start(IGNORE);
            s = source;
        }
        boolean status = s.hasStatus(), temps = s.hasTemps(), seats = s.hasSeats();   // before the copy: it has at least these
        Climate.State now = s.running() ? s.snapshot() : null;
        return now == null ? new Bundle() : bundle(c, now, true, status, temps, seats);
    }

    private static Bundle bundle(Context c, Climate.State s, boolean car, boolean status, boolean temps, boolean seats) {
        Bundle b = new Bundle();
        if (status) {
            put(b, "power", s.power);
            put(b, "auto", s.auto);
            put(b, "ac", s.ac);
            put(b, "recirc", s.recirculated);
            put(b, "defrost", s.frontDefrost || DatcSource.isDefrost(s.ccMode));
            put(b, "sync", !s.dual);
            put(b, "driver_only", s.driverOnly);
            put(b, "heat", s.heat);
            b.putInt("fan", s.blower);
            if (s.ccMode >= 1 && s.ccMode <= 4) b.putInt("flow", s.ccMode);
        }
        if (status && temps) {
            b.putInt("temp_driver", tenths(s, s.driverTemp));
            b.putInt("temp_passenger", tenths(s, s.dual ? s.passengerTemp : s.driverTemp));
        }
        if (seats) {
            if (!car || RearDefog.known()) put(b, "rear_defog", s.rearDefrost);
            if ((s.seatsRead & 8) != 0) put(b, "wheel", s.wheelHeat);
            if ((s.seatsRead & 1) != 0) b.putInt("seat_heat_driver", s.driverSeatHeat);
            if ((s.seatsRead & 2) != 0) b.putInt("seat_heat_passenger", s.passengerSeatHeat);
            if ((s.seatsRead & 4) != 0) b.putInt("seat_heat_rear", Math.max(s.rearLeftHeat, s.rearRightHeat));
            if ((s.seatsRead & 1) != 0) b.putInt("seat_vent_driver", s.driverSeatVent);
            if ((s.seatsRead & 2) != 0) b.putInt("seat_vent_passenger", s.passengerSeatVent);
            if ((s.seatsRead & 4) != 0) b.putInt("seat_vent_rear", Math.max(s.rearLeftVent, s.rearRightVent));
        }
        if (status && seats) {   // the equipment is read with the seats
            Equipment e = Equipment.of(c, s);
            ArrayList<String> lacks = new ArrayList<String>();
            if (!e.auto) lacks.add("auto");
            if (!e.dual) lacks.add("sync");
            if (!s.driverOnlyAvail) lacks.add("driver_only");
            if (!s.heatAvail) lacks.add("heat");
            boolean seatOpt = e.override != null || s.drvOpt >= 0 || s.astOpt >= 0;   // not answered isn't "none"
            if (!e.wheel && seatOpt) lacks.add("wheel");
            if (seatOpt && !(e.drvHeat || e.astHeat || e.rlHeat || e.rrHeat)) lacks.add("seat_heat");
            if (seatOpt && !(e.drvVent || e.astVent || e.rlVent || e.rrVent)) lacks.add("seat_vent");
            if (!s.rearAvail) lacks.add("rear_defog");
            b.putStringArrayList("lacks", lacks);
        }
        return b;
    }

    private static void put(Bundle b, String k, boolean on) { b.putInt(k, on ? 1 : 0); }

    /** Tenths of a degree C, any LO (or HI) the same number. */
    private static int tenths(Climate.State s, float celsius) { return Math.round(s.range.normalize(celsius, s.celsius) * 10); }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
