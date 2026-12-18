package dev.ccnc.common;

/** USB identity and root scripts shared by the two hosts. No UI or Android dependencies. */
final class LogExport {
    final String path, id, device;

    private LogExport(String[] fields) {
        id = fields[0];
        device = fields[2];
        path = fields[4];
    }

    // Prefer the public mount. A directory left behind after unmount is never a destination.
    static LogExport find(String mounts) {
        if (mounts == null) return null;
        LogExport best = null;
        for (String line : mounts.split("\n")) {
            String[] f = line.split(" +");
            if (f.length < 9 || !f[0].matches("[0-9]+") || !f[2].matches("[0-9]+:[0-9]+")
                    || !f[4].matches("/(storage|mnt/media_rw)/usb[0-9]+")
                    || !("," + f[5] + ",").contains(",rw,")) continue;
            if (best == null || best.path.startsWith("/mnt/") && f[4].startsWith("/storage/"))
                best = new LogExport(f);
        }
        return best;
    }

    boolean current(String mounts) {
        LogExport found = find(mounts);
        return found != null && id.equals(found.id) && device.equals(found.device) && path.equals(found.path);
    }

    // The root service can have different mount IDs. Check device number and path after
    // entering the mount. Use relative destinations so unplug cannot redirect writes to /data.
    static final String COPY =
            "cd \"$1\" || exit 1\n"
          + "mounted() {\n"
          + "  while read -r id parent dev base path flags rest; do\n"
          + "    [ \"$dev\" = \"$1\" ] && [ \"$path\" = \"$PWD\" ] || continue\n"
          + "    case ,$flags, in *,rw,*) return 0 ;; esac\n"
          + "  done < /proc/self/mountinfo\n"
          + "  return 1\n"
          + "}\n"
          + "mounted \"$5\" || exit 1\n"
          + "[ ! -L 'ccNC logs' ] && mkdir -p 'ccNC logs' || exit 1\n"
          + "D=\"ccNC logs/$2\"\n"
          + "mkdir \"$D\" || exit 1\n"
          + "cp \"$3\"/* \"$D/\" || exit 1\n"
          + "sync && mounted \"$5\" || exit 1\n"
          + "echo \"DIR $1/$D\"\n";

    static String collect(boolean hmg, String owner) {
        return "umask 077\nR=\"$1\"\n"
             + "rm -rf \"$R\" && mkdir \"$R\" || exit 1\n"
             + "S=\"$R/SOURCES.txt\"\n"
             + "take() {\n"
             + "  name=$1; shift; out=\"$R/$name.txt\"\n"
             + "  \"$@\" > \"$out\" 2>/dev/null; rc=$?\n"
             + "  if [ \"$rc\" != 0 ]; then state=\"failed ($rc)\"; rm -f \"$out\"\n"
             + "  elif [ ! -s \"$out\" ]; then state=empty; rm -f \"$out\"\n"
             + "  else state=ok; fi\n"
             + "  echo \"$state $name\" >> \"$S\" || exit 1\n"
             + "}\n"
             + "take logcat logcat -d -v threadtime -b main -b system\n"
             + "take events logcat -d -v threadtime -b events\n"
             + "take dmesg dmesg\ntake getprop getprop\ntake ps ps\ntake mounts cat /proc/mounts\ntake df df\n"
             + "take activities dumpsys activity activities\ntake broadcasts dumpsys activity broadcasts\n"
             + "take meminfo dumpsys meminfo\ntake packages pm list packages -f -i\n"
             + (hmg ? HMG : NEMESIS)
             + "take ccnc-files ls -lR /data/ccnc\n"
             + "take startup-diary cat /data/data/dev.ccnc.home/files/startup.log\n"
             + "if [ -f /data/anr/traces.txt ]; then take anr-traces cat /data/anr/traces.txt; fi\n"
             + "take tombstones ls -l /data/tombstones\n"
             + "chown " + owner + " \"$R\" && chmod 700 \"$R\" || exit 1\n"
             + "for f in \"$R\"/*; do chown " + owner + " \"$f\" && chmod 600 \"$f\" || exit 1; done\n"
             + "echo collected\n";
    }

    private static final String HMG =
            "hooks() {\n"
          + "  for f in /data/hmgapi/logs/hmgapi/log.log.1 /data/hmgapi/logs/hmgapi/log.log; do\n"
          + "    [ -f \"$f\" ] || continue\n"
          + "    while IFS= read -r line; do\n"
          + "      case \"$line\" in *'[ccnc-gen5w]'*|*'[ccnc-creta]'*) printf '%s\\n' \"$line\" ;; esac\n"
          + "    done < \"$f\"\n"
          + "  done\n"
          + "  return 0\n"
          + "}\n"
          + "take hmgapi-hooks hooks\n"
          + "services() {\n"
          + "  for f in /data/hmgapi/logs/ccnc-gen5w/*.log /data/hmgapi/logs/ccnc-creta/*.log; do\n"
          + "    if [ -f \"$f\" ]; then cat \"$f\" || return 1; fi\n"
          + "  done\n"
          + "}\n"
          + "take hmgapi-mod services\n";

    private static final String NEMESIS =
            "take livepatch nemesis livepatch status\n"
          + "for f in /data/ccnc/livepatch/*; do [ -f \"$f\" ] && echo \"$f: $(cat \"$f\")\"; done >> \"$R/livepatch.txt\" 2>/dev/null\n";

    static boolean partial(String report) {
        return report == null || !report.startsWith("ok logcat\n") || report.contains("\nfailed ")
                || report.contains("\nempty ");
    }
}
