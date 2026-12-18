package dev.ccnc.voice;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.Locale;

import dev.ccnc.common.VoiceText;

/**
 * The power windows, through the car's body control module service (com.hkmc.micom.bcm, IBCMService), as the stock
 * BCMManager calls it: requestWindowAndIMSCmd(driver, passenger, seat memory, rear left, rear right) takes a
 * BCMConstants.WindowCmdType per window (0 nothing, 3 open 25 %, 4 open 50 %, 5 all the way down, 6 all the way up,
 * which keeps the car's own anti-pinch), and get*WdwOpenState reads each window (0 closed, 1 open). Tested on the car
 * 2026-12-15: the driver's window opened and closed. Windows move only with the car on.
 */
final class Windows {
    private static final String SERVICE = "com.hkmc.micom.bcm", DESCRIPTOR = "com.hkmc.bcm.IBCMService";
    private static final int T_IGN = 0x11, T_COMMAND = 0x33;
    private static final int OPEN_QUARTER = 3, OPEN_HALF = 4, DOWN = 5, UP = 6;
    static final int DRIVER = 1, PASSENGER = 2, REAR_LEFT = 4, REAR_RIGHT = 8, ALL = 15;

    private Windows() {}

    static Act.Answer run(Context c, String intent, Brain.Meaning m) {
        String lang = m.lang;
        boolean fr = VoiceFiles.FR.equals(lang), es = VoiceFiles.ES.equals(lang);
        try {
            IBinder b = service();
            if (intent.equals("query.windows")) { watch(b); return status(lang); }
            if (!ignition(b)) return new Act.Answer(VoiceText.t(lang, "The car needs to be on to move the windows.",
                    "La voiture doit être allumée pour bouger les vitres.", "El auto tiene que estar encendido para mover las ventanas."));
            String t = " " + (fr ? BrainFr.clean(m.text) : es ? BrainEs.clean(m.text) : Brain.clean(m.text)) + " ";
            int which = m.windows != 0 ? m.windows : which(c, t);   // a follow-up's ("close it"): the last command's
            boolean open = intent.equals("window.open");
            // the rear windows don't take the command from the head unit (tested 2026-12-15: auto, 25 % and a
            // manual step all did nothing, lock off), so only the front ones move
            if ((which & (DRIVER | PASSENGER)) == 0)
                return new Act.Answer(VoiceText.t(lang, "The back windows can only be moved with their switches.",
                        "Les vitres arrière ne bougent qu'avec leurs boutons.", "Las ventanas de atrás solo se mueven con sus botones.")).card("vehicle", VoiceText.t(lang, "Windows", "Vitres", "Ventanas"), caption(which, lang), "");
            which &= DRIVER | PASSENGER;
            int cmd = open && m.windowCmd != 0 && m.windowCmd != UP ? m.windowCmd : amount(t, open);
            watch(b);
            int before = openMask();
            command(b, which, cmd);
            Log.i(Brain.TAG, "windows: " + which + " command " + cmd + ", open before " + before);
            if (open) {
                // the car doesn't answer the command: see whether the windows opened (a closed one reads open in well
                // under a second once it starts down); a window that stays closed didn't take it (window lock, or no
                // power-window motor control from the head unit for that seat)
                int now = before;
                for (int i = 0; i < 10 && (now & which) != which; i++) { Thread.sleep(250); now = openMask(); }
                Log.i(Brain.TAG, "windows: open after " + now);
                if ((now & which) != which) return new Act.Answer(VoiceText.t(lang, "I couldn't open " + name(which) + ".",
                        "Je n'ai pas pu ouvrir " + nom(which) + ".", "No pude abrir " + nombre(which) + "."))
                        .card("vehicle", VoiceText.t(lang, "Windows", "Vitres", "Ventanas"), caption(which, lang), VoiceText.t(lang, "Closed", accord("Fermée", which), accord("Cerrada", which)));
            }
            String big = cmd == OPEN_HALF ? "50%" : cmd == OPEN_QUARTER ? "25%" : open ? VoiceText.t(lang, "Open", accord("Ouverte", which), accord("Abierta", which)) : VoiceText.t(lang, "Closed", accord("Fermée", which), accord("Cerrada", which));
            if (fr) {
                String said = !open ? "Je ferme " + nom(which) : cmd == OPEN_QUARTER ? "J'entrouvre " + nom(which)
                        : "J'ouvre " + nom(which) + (cmd == OPEN_HALF ? " à moitié" : "");
                return new Act.Answer(said + ".").card("vehicle", "Vitres", caption(which, lang), big);
            }
            if (es) {
                String como = cmd == OPEN_HALF ? " a la mitad" : cmd == OPEN_QUARTER ? " un poco" : "";
                return new Act.Answer((open ? "Abriendo " : "Cerrando ") + nombre(which) + como + ".").card("vehicle", "Ventanas", caption(which, lang), big);
            }
            String how = cmd == OPEN_HALF ? " halfway" : cmd == OPEN_QUARTER ? " a little" : "";
            return new Act.Answer((open ? "Opening " : "Closing ") + name(which) + how + ".")
                    .card("vehicle", "Windows", caption(which), big);
        } catch (Throwable e) {
            Log.w(Brain.TAG, "windows", e);
            return new Act.Answer(VoiceText.t(lang, "I can't reach the windows.", "Je ne peux pas commander les vitres.", "No puedo controlar las ventanas."));
        }
    }

    private static boolean half(String t) { return has(t, "half", "halfway", "half way", "moitie", "mi hauteur", "mitad", "medio", "a medias"); }

    private static boolean little(String t) {
        return has(t, "bit", "little", "crack", "slightly", "some", "quarter", "touch", "peu", "entrouverte", "entrouvert",
                "entrouvertes", "legerement", "quart", "poco", "poquito", "poquitito", "rendija");
    }

    /** The window command for the words: up to close; half, a little or all the way down to open. */
    static int amount(String t, boolean open) { return !open ? UP : half(t) ? OPEN_HALF : little(t) ? OPEN_QUARTER : DOWN; }

    /** How far is said ("halfway", "a crack"). */
    static boolean amountSaid(String t) { return half(t) || little(t); }

    /** A window opened further: a crack to half, half to all the way. */
    static int further(int cmd) { return cmd == OPEN_QUARTER ? OPEN_HALF : DOWN; }

    /** The words name a window or a side ("the passenger", "front", "all", "mine"), so which() isn't its default. */
    /** The words without "all the way" (how far, not all the windows) and "back up" / "put it back" (again, not the
     *  back windows). */
    private static String plain(String t) {
        return t.replace(" all the way ", " ").replace(" back up ", " up ").replace(" back down ", " down ")
                .replace(" it back ", " it ").replace(" them back ", " them ").replace(" back on ", " on ");
    }

    static boolean names(String t) {
        t = plain(t);
        return has(t, "left", "right", "back", "rear", "behind", "front", "all", "every", "everyone", "both", "passenger",
                "passengers", "driver", "drivers", "my window", "my side", "mine", "me", "windows", "gauche", "droite", "droit",
                "arriere", "derriere", "avant", "toutes", "tous", "passager", "passagere", "conducteur", "ma vitre", "ma fenetre",
                "mon cote", "moi", "fenetres", "vitres", "izquierda", "izquierdo", "derecha", "derecho", "atras", "detras",
                "trasera", "traseras", "delantera", "delanteras", "todas", "todos", "pasajero", "pasajera", "copiloto",
                "conductor", "mi ventana", "mi lado", "yo", "ventanas", "ventanillas", "vidrios");
    }

    /** Which windows the words name: one, a pair, or all of them; the driver's by default. */
    /** (French as BrainFr.clean writes it: "arriere", "fenetres"; Spanish as BrainEs.clean: "atras", "detras".) */
    static int which(Context c, String t) {
        t = plain(t);
        boolean rhd = dev.ccnc.common.Drive.rhd(c);
        boolean left = has(t, "left", "gauche", "izquierda", "izquierdo"), right = has(t, "right", "droite", "droit", "derecha", "derecho");
        if (has(t, "back", "rear", "behind", "arriere", "derriere", "atras", "detras", "trasera", "traseras", "trasero", "traseros")) {
            // "driver('s) side rear", "behind me": the driver's side; "passenger rear", "behind the passenger": the other
            boolean driverSide = has(t, "driver", "drivers", "behind me", "my side", "conducteur", "derriere moi", "mon cote",
                    "conductor", "detras de mi", "mi lado") || (left && !rhd) || (right && rhd);
            boolean passengerSide = has(t, "passenger", "passengers", "passager", "passagere", "pasajero", "pasajera", "copiloto")
                    || (right && !rhd) || (left && rhd);
            if (driverSide == passengerSide) return REAR_LEFT | REAR_RIGHT;
            return driverSide != rhd ? REAR_LEFT : REAR_RIGHT;
        }
        if (has(t, "front", "avant", "delantera", "delanteras", "delantero", "delanteros", "adelante")) return left || right ? ((left ^ rhd) ? DRIVER : PASSENGER) : DRIVER | PASSENGER;
        if (has(t, "all", "every", "everyone", "toutes", "tous", "tout le monde", "todas", "todos")) return ALL;
        if (has(t, "passenger", "passengers", "passager", "passagere", "pasajero", "pasajera", "copiloto")) return PASSENGER;
        if (has(t, "driver", "drivers", "my window", "my side", "conducteur", "ma vitre", "ma fenetre", "mon cote", "conductor",
                "mi ventana", "mi vidrio", "mi ventanilla", "mi lado")) return DRIVER;
        if (left || right) return (left ^ rhd) ? DRIVER : PASSENGER;
        if (has(t, "windows", "fenetres", "vitres", "ventanas", "vidrios", "ventanillas")) return ALL;
        return DRIVER;
    }

    /** name() in French. */
    static String nom(int which) {
        switch (which) {
            case DRIVER: return "votre vitre";
            case PASSENGER: return "la vitre du passager";
            case DRIVER | PASSENGER: return "les vitres avant";
            case REAR_LEFT | REAR_RIGHT: return "les vitres arrière";
            case REAR_LEFT: return "la vitre arrière gauche";
            case REAR_RIGHT: return "la vitre arrière droite";
            default: return "toutes les vitres";
        }
    }

    /** name() in Spanish (tts/phrases_es.py VENTANAS). */
    static String nombre(int which) {
        switch (which) {
            case DRIVER: return "tu ventana";
            case PASSENGER: return "la ventana del pasajero";
            case DRIVER | PASSENGER: return "las ventanas delanteras";
            case REAR_LEFT | REAR_RIGHT: return "las ventanas de atrás";
            case REAR_LEFT: return "la ventana trasera izquierda";
            case REAR_RIGHT: return "la ventana trasera derecha";
            default: return "todas las ventanas";
        }
    }

    static String caption(int which, String lang) {
        if (VoiceFiles.ES.equals(lang)) {
            switch (which) {
                case DRIVER: return "Conductor";
                case PASSENGER: return "Pasajero";
                case DRIVER | PASSENGER: return "Delanteras";
                case REAR_LEFT | REAR_RIGHT: return "Traseras";
                case REAR_LEFT: return "Trasera izquierda";
                case REAR_RIGHT: return "Trasera derecha";
                default: return "Todas las ventanas";
            }
        }
        if (!VoiceFiles.FR.equals(lang)) return caption(which);
        switch (which) {
            case DRIVER: return "Conducteur";
            case PASSENGER: return "Passager";
            case DRIVER | PASSENGER: return "Avant";
            case REAR_LEFT | REAR_RIGHT: return "Arrière";
            case REAR_LEFT: return "Arrière gauche";
            case REAR_RIGHT: return "Arrière droite";
            default: return "Toutes les vitres";
        }
    }

    static String name(int which) {
        switch (which) {
            case DRIVER: return "your window";
            case PASSENGER: return "the passenger window";
            case DRIVER | PASSENGER: return "the front windows";
            case REAR_LEFT | REAR_RIGHT: return "the back windows";
            case REAR_LEFT: return "the back left window";
            case REAR_RIGHT: return "the back right window";
            default: return "all the windows";
        }
    }

    /** The card's caption: which windows, as the car's own screens name them. */
    static String caption(int which) {
        switch (which) {
            case DRIVER: return "Driver";
            case PASSENGER: return "Passenger";
            case DRIVER | PASSENGER: return "Front";
            case REAR_LEFT | REAR_RIGHT: return "Rear";
            case REAR_LEFT: return "Rear Left";
            case REAR_RIGHT: return "Rear Right";
            default: return "All Windows";
        }
    }

    private static Act.Answer status(String lang) {
        if (VoiceFiles.FR.equals(lang)) return statusFr();
        if (VoiceFiles.ES.equals(lang)) return statusEs();
        int open = 0;
        StringBuilder sub = new StringBuilder();
        String[] names = {"Driver", "Passenger", "Rear Left", "Rear Right"};
        for (int w = 0; w < 4; w++) {
            if (position[w] > 0) { open |= 1 << w; sub.append(sub.length() > 0 ? " · " : "").append(names[w]); }
        }
        Log.i(Brain.TAG, "windows open: " + open);
        String reply;
        if (open == 0) reply = "All the windows are closed.";
        else if (open == ALL) reply = "All the windows are open.";
        else if (open == DRIVER || open == PASSENGER || open == REAR_LEFT || open == REAR_RIGHT) reply = title(name(open)) + " is open.";
        else if (open == (DRIVER | PASSENGER) || open == (REAR_LEFT | REAR_RIGHT)) reply = title(name(open)) + " are open.";
        else reply = "Some windows are open.";
        return new Act.Answer(reply).card("vehicle", "Windows", open == 0 ? "" : reply.startsWith("Some") ? sub.toString() : caption(open), open == 0 ? "Closed" : "Open");
    }

    private static Act.Answer statusFr() {
        int open = 0;
        StringBuilder sub = new StringBuilder();
        String[] names = {"Conducteur", "Passager", "Arrière gauche", "Arrière droite"};
        for (int w = 0; w < 4; w++) {
            if (position[w] > 0) { open |= 1 << w; sub.append(sub.length() > 0 ? " · " : "").append(names[w]); }
        }
        String reply;
        if (open == 0) reply = "Toutes les vitres sont fermées.";
        else if (open == ALL) reply = "Toutes les vitres sont ouvertes.";
        else if (open == DRIVER || open == PASSENGER || open == REAR_LEFT || open == REAR_RIGHT) reply = title(nom(open)) + " est ouverte.";
        else if (open == (DRIVER | PASSENGER) || open == (REAR_LEFT | REAR_RIGHT)) reply = title(nom(open)) + " sont ouvertes.";
        else reply = "Certaines vitres sont ouvertes.";
        return new Act.Answer(reply).card("vehicle", "Vitres", open == 0 ? "" : reply.startsWith("Certaines") ? sub.toString() : caption(open, VoiceFiles.FR),
                open == 0 ? "Fermées" : accord("Ouverte", open));
    }

    private static Act.Answer statusEs() {
        int open = 0;
        StringBuilder sub = new StringBuilder();
        String[] names = {"Conductor", "Pasajero", "Trasera izquierda", "Trasera derecha"};
        for (int w = 0; w < 4; w++) {
            if (position[w] > 0) { open |= 1 << w; sub.append(sub.length() > 0 ? " · " : "").append(names[w]); }
        }
        String reply;
        if (open == 0) reply = "Todas las ventanas están cerradas.";
        else if (open == ALL) reply = "Todas las ventanas están abiertas.";
        else if (open == DRIVER || open == PASSENGER || open == REAR_LEFT || open == REAR_RIGHT) reply = title(nombre(open)) + " está abierta.";
        else if (open == (DRIVER | PASSENGER) || open == (REAR_LEFT | REAR_RIGHT)) reply = title(nombre(open)) + " están abiertas.";
        else reply = "Hay ventanas abiertas.";
        return new Act.Answer(reply).card("vehicle", "Ventanas", open == 0 ? "" : reply.startsWith("Hay") ? sub.toString() : caption(open, VoiceFiles.ES),
                open == 0 ? "Cerradas" : accord("Abierta", open));
    }

    /** "Ouverte" / "Ouvertes", "Abierta" / "Abiertas": agrees with one window or several (une vitre, des vitres). */
    private static String accord(String word, int which) { return Integer.bitCount(which) > 1 ? word + "s" : word; }

    private static IBinder service() throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
        if (b == null) throw new IllegalStateException("no " + SERVICE);
        return b;
    }

    /** Which windows read open now (bits as DRIVER..REAR_RIGHT). */
    /** Which windows are open, from the positions the car last reported (bits as DRIVER..REAR_RIGHT). */
    private static int openMask() {
        int mask = 0;
        for (int w = 0; w < 4; w++) if (position[w] > 0) mask |= 1 << w;
        return mask;
    }

    // ---- the windows' positions ----
    // get*WdwOpenState stays 0 on this car: the service fills it from a message the car doesn't send. The position
    // comes as RES_C_*WdwDetailOpenState (0 closed, rising as the window goes down), passed on to listeners only:
    // IBCMListener.onWindowDetailOpenStateChanged(driver, passenger, rear left, rear right), sent on a change. So Voice
    // listens from its start (KeepWarm, at boot); a window that hasn't moved since then reads closed, as the car's own
    // value starts.

    // The listener answers every IBCMListener call (1-0x37) the way the stock Stub does: a plain writeNoException,
    // except onDigitalKeyDataChanged (0x25) and onModemInfoChanged (0x27), whose byte[] is an out parameter. Their
    // reply must carry an array of the length sent, or system_server's proxy throws "bad array lengths" and the unit
    // reboots (2026-12-16: the modem info arrives about 12 s after Voice starts). Nothing here may throw back into
    // system_server: a RuntimeException in onTransact is sent back as the reply and rethrown there.
    private static final int T_REGISTER = 0x1, L_DETAIL = 0x1a, L_DIGITAL_KEY = 0x25, L_MODEM_INFO = 0x27, L_LAST = 0x37;
    private static final String LISTENER = "com.hkmc.bcm.IBCMListener";
    private static final int[] position = new int[4];
    private static Binder listener;

    /** Starts following the windows' positions (once; again if the car's service restarted). */
    static void watch(Context c) {
        try { watch(service()); } catch (Throwable t) { Log.w(Brain.TAG, "windows: can't follow", t); }
    }

    private static synchronized void watch(IBinder b) throws Exception {
        if (listener != null && b.isBinderAlive()) return;
        Binder l = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code == INTERFACE_TRANSACTION) {
                    if (reply != null) reply.writeString(LISTENER);
                    return true;
                }
                if (code < FIRST_CALL_TRANSACTION || code > L_LAST) return false;
                boolean array = code == L_DIGITAL_KEY || code == L_MODEM_INFO;
                byte[] back = null;
                try {
                    data.enforceInterface(LISTENER);
                    if (array) {
                        int n = data.readInt();
                        back = n < 0 ? null : new byte[n];
                    } else if (code == L_DETAIL) {
                        int[] p = new int[4];
                        for (int w = 0; w < 4; w++) p[w] = data.readInt();
                        synchronized (Windows.class) { System.arraycopy(p, 0, position, 0, 4); }
                        Log.i(Brain.TAG, "windows: positions " + p[0] + " " + p[1] + " " + p[2] + " " + p[3]);
                    }
                } catch (Throwable t) {
                    // a call we can't read: answer it all the same
                }
                if (reply != null && (flags & FLAG_ONEWAY) == 0) {
                    reply.writeNoException();
                    if (array) reply.writeByteArray(back);
                }
                return true;
            }
        };
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeStrongBinder(l);
            data.writeStrongBinder(new Binder());
            b.transact(T_REGISTER, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
        listener = l;
        Log.i(Brain.TAG, "windows: following");
    }

    private static boolean ignition(IBinder b) throws Exception { return read(b, T_IGN) != 0; }

    private static int read(IBinder b, int code) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            b.transact(code, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally { data.recycle(); reply.recycle(); }
    }

    private static void command(IBinder b, int which, int cmd) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt((which & DRIVER) != 0 ? cmd : 0);
            data.writeInt((which & PASSENGER) != 0 ? cmd : 0);
            data.writeInt(0);   // seat memory: nothing
            data.writeInt((which & REAR_LEFT) != 0 ? cmd : 0);
            data.writeInt((which & REAR_RIGHT) != 0 ? cmd : 0);
            b.transact(T_COMMAND, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(" " + w + " ")) return true;
        return false;
    }

    private static String title(String s) { return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1); }
}
