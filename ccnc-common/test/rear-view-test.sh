#!/bin/bash
# Off-car test of the start-up profile screen's reverse check, with a stand-in for the car's parking service. Temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
J="javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8"
mkdir -p "$T/c" "$T/s/android/os" "$T/s/android/util" "$T/s/android/content" "$T/s/com/hkmc/pgs" "$T/run"
$J -bootclasspath "$P" -d "$T/c" $(find java -name '*.java')
# android.jar's own classes only throw: the ones the check needs
echo 'package android.os; public class SystemClock { public static long now; public static long uptimeMillis() { return now; } public static long elapsedRealtime() { return now; } }' > "$T/s/android/os/SystemClock.java"
echo 'package android.util; public class Log { public static int w(String t, String m) { return 0; } public static int w(String t, String m, Throwable e) { return 0; } public static int i(String t, String m) { return 0; } }' > "$T/s/android/util/Log.java"
echo 'package android.content; public class ContextWrapper extends Context { public ContextWrapper(Context c) { } public Context getApplicationContext() { return this; } }' > "$T/s/android/content/ContextWrapper.java"
echo 'package android.content; public class Context { public Context getApplicationContext() { return this; } }' > "$T/s/android/content/Context.java"
echo 'package android.os; public class Looper { public static Looper getMainLooper() { return null; } }' > "$T/s/android/os/Looper.java"
echo 'package android.os; public class Handler { public Handler() { } public Handler(Looper l) { } }' > "$T/s/android/os/Handler.java"
# As the car's: one made before the service was up says "off" for good, and so does any while the service is down.
cat > "$T/s/com/hkmc/pgs/PgsManager.java" <<'J'
package com.hkmc.pgs;
import android.os.IBinder; import android.os.IInterface; import java.lang.reflect.*;
public class PgsManager {
    public static boolean up, reverse;
    private final boolean found = up;
    public PgsManager(android.content.Context c) { }
    public boolean requestReverseStatus() { return found && up && reverse; }
    private static IInterface getService() {
        if (!up) return null;
        final IBinder b = (IBinder) Proxy.newProxyInstance(PgsManager.class.getClassLoader(), new Class<?>[] { IBinder.class }, new InvocationHandler() {
            public Object invoke(Object p, Method m, Object[] a) { return m.getName().equals("pingBinder") ? (Object) up : null; } });
        return new IInterface() { public IBinder asBinder() { return b; } };
    }
}
J
$J -classpath "$P" -d "$T/run" $(find "$T/s" -name '*.java') test/RearViewTest.java
java -cp "$T/run:$T/c:$P" RearViewTest
