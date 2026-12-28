package dev.ccnc.settings.sections;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Only HMG-API handles conditioning in this source set, including Quick Control requests. */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    static final String TAG = "ccncSetup";
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2;

    @Override public void onReceive(Context c, final Intent i) {
        if (!isOrderedBroadcast() || !COMMAND.equals(i.getAction())) return;
        final PendingResult r = goAsync();
        new Thread(new Runnable() { @Override public void run() {
            int code = FAILED;
            String lang = dev.ccnc.common.VoiceText.lang(i);   // the replies in the language Voice heard
            String say = T(lang, "That didn't work.", "Ça n'a pas marché.", "No funcionó."), big = "", why = "";
            android.os.Bundle card = new android.os.Bundle();
            try {
                String cmd = String.valueOf(i.getStringExtra("cmd"));
                if (cmd.equals("ev.condition_status")) {
                    boolean check = i.getBooleanExtra("check", false), temp = i.getBooleanExtra("temp", true);
                    CretaEv.status(card, check, temp);
                    try { r.setResult(DONE, null, card); } finally { r.finish(); }
                    return;
                }
                Log.i(TAG, "voice: " + cmd);
                String[] reason = new String[1];
                String response = CretaEv.voice(reason, cmd);
                code = response == null ? UNAVAILABLE : DONE;
                why = reason[0];
                say = response == null ? explanation(why) : response;
                if (response == null) { big = "Unavailable"; card.putString("reply", say); }
                if (response != null) {
                    boolean start = "ev.condition_on".equals(cmd);
                    why = start ? "started" : "stopped";
                    big = start ? "Requested" : "Cancellation requested";
                }
            } catch (Throwable t) {
                Log.w(TAG, "voice command failed", t);
            }
            card.putString("why", why);
            card.putString("icon", "ev");
            card.putString("title", T(lang, "Battery Conditioning", "Conditionnement de la batterie", "Acondicionamiento de la batería"));
            card.putString("sub", "");
            card.putString("big", big);
            try { r.setResult(code, say, big.isEmpty() ? null : card); } finally { r.finish(); }
        } }, "ccncSetupVoice").start();
    }

    private static String explanation(String why) {
        if ("mode_off".equals(why)) return "Turn on Battery Conditioning Mode in Setup first.";
        if ("not_ready".equals(why)) return "Turn the car on first.";
        if ("other_owner".equals(why)) return "Only requests started by ccNC can be controlled here.";
        if ("approval_needed".equals(why)) return "Check conditioning permission in HMG-API.";
        if ("running".equals(why)) return "Conditioning is already on.";
        if ("not_running".equals(why)) return "Conditioning is already off.";
        if ("busy".equals(why)) return "Wait for the current request to finish.";
        if ("warm".equals(why)) return "The battery is already warm.";
        if ("unsupported".equals(why)) return "This command is unavailable.";
        return "Check battery conditioning status in HMG-API.";
    }

    private static String T(String lang, String en, String fr, String es) { return dev.ccnc.common.VoiceText.t(lang, en, fr, es); }
}
