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
 *  - ev.condition_off: ConditioningService stops it;
 *  - ev.condition_status (ccNC Home's Quick Control widget, every few seconds while it shows): no sentence, only the
 *    extras: "state" 0 off / 1 sent, waiting for the car / 2 conditioning (the car's indicator, whoever started it),
 *    "celsius" the pack temperature when known (EvConditioning.Temp, kept listening while asked; "temp" false: not
 *    asked for), and with "check" set, "offered": whether this car has the Battery Conditioning tab and can start it
 *    from here (left out until the stock EV app has answered for the switch).
 * ev.condition_on / _off also put "why" in the extras, for the widget's own short notices: started, stopped,
 * running, not_running, unsupported, mode_off, not_ready.
 * ccNC Automation's auto.list / auto.set go to AutoSettings, which answers on its own.
 * Answers with the sentence to say (result data), a card (result extras) and a code: 1 done, 0 failed, 2 not now.
 * The sentences are ready-made in ccNC Voice's bank (ccnc-voice/tts/phrases.py): keep them in step.
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    static final String TAG = "ccncSetup";
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2;

    @Override public void onReceive(Context c, final Intent i) {
        if (!COMMAND.equals(i.getAction())) return;
        String auto = null;
        try { auto = i.getStringExtra("cmd"); } catch (Throwable t) { Log.w(TAG, "command unreadable", t); return; }
        if (AutoSettings.mine(String.valueOf(auto))) { AutoSettings.handle(c, i); return; }
        final PendingResult r = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            int code = FAILED;
            String lang = dev.ccnc.common.VoiceText.lang(i);   // the replies in the language Voice heard
            String say = T(lang, "That didn't work.", "Ça n'a pas marché.", "No funcionó."), big = "", why = "";
            android.os.Bundle card = new android.os.Bundle();
            try {
                String cmd = String.valueOf(i.getStringExtra("cmd"));
                boolean creta = dev.ccnc.common.Creta.is();
                if (cmd.equals("ev.condition_status")) {
                    boolean check = i.getBooleanExtra("check", false), temp = i.getBooleanExtra("temp", true);
                    if (creta) CretaEv.status(card, check, temp);
                    else status(app, card, check, temp);
                    try { r.setResult(DONE, null, card); } finally { r.finish(); }
                    return;
                }
                Log.i(TAG, "voice: " + cmd);
                if (creta) {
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
                } else {
                    VehicleSectionUsm u;
                    boolean running = ConditioningService.indicator(app) == 1 || ConditioningService.state() != ConditioningService.OFF;
                    if (cmd.equals("ev.condition_off")) {
                        if (running) { ConditioningService.stop(app); code = DONE; why = "stopped"; say = T(lang, "I've stopped battery preconditioning.", "J'ai arrêté le préconditionnement de la batterie.", "Detuve el preacondicionamiento de la batería."); big = T(lang, "Off", "Arrêt", "Apagado"); }
                        else { code = UNAVAILABLE; why = "not_running"; say = T(lang, "Battery preconditioning isn't on.", "Le préconditionnement de la batterie n'est pas activé.", "El preacondicionamiento de la batería no está activado."); big = T(lang, "Off", "Arrêt", "Apagado"); }
                    } else if (cmd.equals("ev.condition_on")) {
                        if (running) { code = UNAVAILABLE; why = "running"; say = T(lang, "Battery preconditioning is already on.", "Le préconditionnement de la batterie est déjà activé.", "El preacondicionamiento de la batería ya está activado."); big = T(lang, "On", "Activé", "Encendido"); }
                        else if (EvConditioning.unsupported(app, u = usm(app), EvConditioning.KEY)) { code = UNAVAILABLE; why = "unsupported"; say = T(lang, "That didn't work.", "Ça n'a pas marché.", "No funcionó."); big = T(lang, "Off", "Arrêt", "Apagado"); }
                        else if (EvConditioning.modeOff(app, u, EvConditioning.KEY)) { code = UNAVAILABLE; why = "mode_off"; say = T(lang, "Battery conditioning mode is off in Setup.",
                                "Le mode de conditionnement de la batterie est désactivé dans la configuration.", "El modo de acondicionamiento de la batería está desactivado en Setup."); big = T(lang, "Off", "Arrêt", "Apagado"); }
                        else if (EvConditioning.notReady(app)) { code = UNAVAILABLE; why = "not_ready"; say = T(lang, "Turn the car on first.", "Allumez d'abord la voiture.", "Primero enciende el auto."); big = T(lang, "Off", "Arrêt", "Apagado"); }
                        else {
                            ConditioningService.start(app);
                            code = DONE; why = "started";
                            say = T(lang, "I've requested the vehicle to enable preconditioning. It may take about 2 minutes to activate.",
                                    "J'ai demandé le préconditionnement à la voiture. Il peut falloir environ 2 minutes.", "Le pedí al vehículo que active el preacondicionamiento. Puede tardar unos 2 minutos en activarse.");
                            big = T(lang, "Requested", "Demandé", "Solicitado");
                        }
                    } else {
                        code = UNAVAILABLE; say = T(lang, "I can't do that with Setup yet.", "Je ne sais pas encore faire ça avec la configuration.", "Todavía no puedo hacer eso con Setup.");
                    }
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

    /** ev.condition_status: the state, the pack temperature and (check) whether the widget can be offered. */
    private static void status(Context app, android.os.Bundle out, boolean check, boolean temp) {
        int ind = ConditioningService.indicator(app), svc = ConditioningService.state();
        out.putInt("state", ind == 1 ? ConditioningService.ACTIVE : svc == ConditioningService.ACTIVE ? ConditioningService.WAITING : svc);
        if (temp) EvConditioning.Temp.keep(app);   // not for the Add Widgets check alone
        int c = EvConditioning.Temp.celsius();
        if (c != EvConditioning.UNKNOWN) out.putInt("celsius", c);
        if (!check) return;
        VehicleSectionUsm u = usm(app);
        // Only once the stock EV app has answered for the switch: a slow (or cold) answer leaves Home's last value.
        if (u.known(EvConditioning.KEY) != -2) out.putBoolean("offered", EvConditioning.offered(app, u));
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

    /** The stock EV app's table, given up to 1.5 s to answer for the Mode checkmark (it never does on a car without it). */
    private static VehicleSectionUsm usm(Context c) {
        VehicleSectionUsm u = VehicleSectionUsm.ev(c);
        u.menus();   // a fresh process: the table first, or the stock app's answer for the switch isn't taken (no key type yet)
        long end = System.currentTimeMillis() + 1500;
        while (u.value(EvConditioning.KEY) < 0 && System.currentTimeMillis() < end) {
            try { Thread.sleep(300); } catch (InterruptedException e) { break; }
        }
        return u;
    }

}
