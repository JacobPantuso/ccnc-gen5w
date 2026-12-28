package dev.ccnc.settings.sections;

import android.app.Activity;
import dev.ccnc.common.Notice;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;
import hmgapi.client.HmgApi;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** A temporary HMG-API light request. The factory menu remains the persistent owner. */
final class CretaAmbient {
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final String LIGHT = "ambient_light";

    static void add(Page p) {
        p.drill("Custom ambient colour", () -> "Temporary", q -> {
            q.note("Choose a colour in Park. Changing the factory colour ends this override.");
            q.button("Release to vehicle", h -> request(h, -1));
            // The command acknowledges dispatch only. Never mark a cached swatch as active.
            q.palette(AmbientPalette.colours(), () -> -1, index -> {
                if (index >= 0) request(q.host(), index);
            });
        });
    }

    private static void request(Host host, int index) {
        Activity a = host.activity();
        int[] colours = AmbientPalette.colours();
        if (index >= colours.length || !busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            String result;
            try {
                HmgApi api = HmgApi.connect();
                if (index < 0) {
                    check(api.command(LIGHT, "release"), "ok ");
                    result = "Ambient colour control released.";
                } else {
                    if (!"1".equals(api.vehicle("gear.park").get("gear.park"))) throw new IOException("Select P first.");
                    check(api.command(LIGHT, "owner_change", "release"), "ok owner_change release");
                    if (a.isFinishing() || a.isDestroyed()) return;
                    String hex = String.format(Locale.US, "%06x", colours[index] & 0xffffff);
                    check(api.command(LIGHT, "color", hex), "ok color " + hex);
                    result = "Colour requested. Check the ambient lights.";
                }
            } catch (Exception e) {
                result = e.getMessage() == null ? "Use the vehicle settings for this light." : e.getMessage();
            } finally {
                busy.set(false);
            }
            final String message = result;
            a.runOnUiThread(() -> {
                if (!a.isFinishing() && !a.isDestroyed()) Notice.show(a, message);
            });
        }, "ccncAmbient").start();
    }

    private static void check(String reply, String prefix) throws IOException {
        if (reply == null || !reply.startsWith(prefix)) throw new IOException(reply);
    }
}
