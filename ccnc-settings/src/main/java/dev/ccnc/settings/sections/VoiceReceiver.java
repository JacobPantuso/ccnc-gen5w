package dev.ccnc.settings.sections;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import dev.ccnc.settings.ConditioningService;

/**
 * ccNC Voice's battery conditioning commands (dev.ccnc.action.VOICE_COMMAND, only from ccNC apps:
 * dev.ccnc.permission.VOICE), carried out exactly as Battery Conditioning's Activate / Deactivate (EvConditioning):
 *  - ev.condition_on: refused on a car that can't condition its battery from here, while the Battery Conditioning Mode
 *    checkmark is off or while the car isn't on; otherwise
 *    ConditioningService starts it, as the car's navigation does when it routes to a fast charger;
 *  - ev.condition_off: ConditioningService stops it.
 * Answers with the sentence to say (result data), a card (result extras) and a code: 1 done, 0 failed, 2 not now.
 * The sentences are ready-made in ccNC Voice's bank (ccnc-voice/tts/phrases.py): keep them in step.
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    static final String TAG = "ccncSetup";
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2;

    @Override public void onReceive(Context c, final Intent i) {
        if (!COMMAND.equals(i.getAction())) return;
        final PendingResult r = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            int code = FAILED;
            String say = "That didn't work.", big = "";
            try {
                String cmd = String.valueOf(i.getStringExtra("cmd"));
                Log.i(TAG, "voice: " + cmd);
                VehicleSectionUsm u;
                boolean running = ConditioningService.indicator(app) == 1 || ConditioningService.state() != ConditioningService.OFF;
                if (cmd.equals("ev.condition_off")) {
                    if (running) { ConditioningService.stop(app); code = DONE; say = "I've stopped battery preconditioning."; big = "Off"; }
                    else { code = UNAVAILABLE; say = "Battery preconditioning isn't on."; big = "Off"; }
                } else if (cmd.equals("ev.condition_on")) {
                    if (running) { code = UNAVAILABLE; say = "Battery preconditioning is already on."; big = "On"; }
                    else if (EvConditioning.unsupported(app, u = usm(app), EvConditioning.KEY)) { code = UNAVAILABLE; say = "That didn't work."; big = "Off"; }
                    else if (EvConditioning.modeOff(app, u, EvConditioning.KEY)) { code = UNAVAILABLE; say = "Battery conditioning mode is off in Setup."; big = "Off"; }
                    else if (EvConditioning.notReady(app)) { code = UNAVAILABLE; say = "Turn the car on first."; big = "Off"; }
                    else {
                        ConditioningService.start(app);
                        code = DONE;
                        say = "I've requested the vehicle to enable preconditioning. It may take about 2 minutes to activate.";
                        big = "Requested";
                    }
                } else {
                    code = UNAVAILABLE; say = "I can't do that with Setup yet.";
                }
            } catch (Throwable t) {
                Log.w(TAG, "voice command failed", t);
            }
            android.os.Bundle card = new android.os.Bundle();
            card.putString("icon", "ev");
            card.putString("title", "Battery Conditioning");
            card.putString("sub", "");
            card.putString("big", big);
            try { r.setResult(code, say, big.isEmpty() ? null : card); } finally { r.finish(); }
        } }, "ccncSetupVoice").start();
    }

    /** The stock EV app's table, given up to 1.5 s to answer for the Mode checkmark (it never does on a car without it). */
    private static VehicleSectionUsm usm(Context c) {
        VehicleSectionUsm u = VehicleSectionUsm.ev(c);
        long end = System.currentTimeMillis() + 1500;
        while (u.value(EvConditioning.KEY) < 0 && System.currentTimeMillis() < end) {
            try { Thread.sleep(300); } catch (InterruptedException e) { break; }
        }
        return u;
    }

}
