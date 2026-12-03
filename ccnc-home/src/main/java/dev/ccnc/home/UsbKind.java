package dev.ccnc.home;

/** What ccNC says about a USB stick, from the names on it. Plain Java, tested off the car (ccnc-home/test). */
final class UsbKind {
    private UsbKind() {}

    private static final String[] MEDIA = {".mp3", ".m4a", ".aac", ".wma", ".wav", ".flac", ".ogg", ".ape",
            ".mp4", ".m4v", ".avi", ".mkv", ".mov", ".wmv", ".mpg", ".mpeg", ".ts", ".divx", ".asf", ".3gp"};

    static boolean media(String name) {
        String n = name.toLowerCase(java.util.Locale.US);
        if (n.startsWith(".")) return false;
        for (String e : MEDIA) if (n.endsWith(e)) return true;
        return false;
    }

    /** A NEMESIS stick or package, or ccNC's own folder, at the stick's top. */
    static boolean nemesis(String name) {
        return name.equals("NEMESIS.data") || name.equals(dev.ccnc.common.FontFiles.FOLDER) || name.endsWith("-nemesis-package.zip");
    }

    /** Null: the stock app plays it, nothing to say. */
    static String message(boolean nemesis, boolean media) {
        return media ? null : nemesis ? "USB Connected" : "No Supported Files";
    }
}
