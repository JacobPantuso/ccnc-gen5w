package dev.ccnc.home;

/** Off-car test of the USB message (notices-test.sh). */
public final class NoticesTest {
    static int ok, bad;
    static void is(String w, Object g, Object x) { if (String.valueOf(g).equals(String.valueOf(x))) ok++; else { bad++; System.out.println("FAIL " + w + ": " + g); } }
    public static void main(String[] a) {
        is("music", UsbKind.media("Song.MP3"), true);
        is("hidden", UsbKind.media("._Song.mp3"), false);
        is("stick", UsbKind.nemesis("NEMESIS.data"), true);
        is("nemesis only", UsbKind.message(true, false), "USB Connected");
        is("both", UsbKind.message(true, true), "null");
        is("nothing", UsbKind.message(false, false), "No Supported Files");
        System.out.println("notices: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
