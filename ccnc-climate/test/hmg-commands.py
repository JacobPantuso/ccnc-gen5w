"""Verify compiled HMG climate write boundaries and exercise the real adapter with a fake client."""
from pathlib import Path
from tempfile import TemporaryDirectory
import re
import subprocess
import sys

project = Path(__file__).resolve().parents[1]
classes = Path(sys.argv[1]) if len(sys.argv) > 1 else project/'build/classes'
for name, methods in {
    'DatcSource': ['control', 'frontAllowed'],
    'VoiceReceiver$Front': ['control'],
    'Usm': ['set', 'pressWheel', 'vrWheelSet'],
}.items():
    code = subprocess.check_output(['javap', '-c', '-p', '-classpath', str(classes),
                                    'dev.ccnc.climate.' + name], text=True)
    for method in methods:
        assert re.search(r'boolean ' + method + r'\([^)]*\);\s+Code:\s+0: iconst_0\s+1: ireturn', code), (name, method)
    if name == 'Usm':
        assert 'VoiceVehicle.seat:' in code and 'VoiceVehicle.wheel:' in code

with TemporaryDirectory() as tmp:
    src = Path(tmp)/'HmgApi.java'
    src.write_text('''
package hmgapi.client;
import dev.ccnc.common.VoiceVehicle;
import java.util.Map;

public class HmgApi {
    static String sent = "", reply;
    static boolean disconnected;
    public static HmgApi connect() throws Exception {
        if (disconnected) throw new Exception();
        return new HmgApi();
    }
    public Map<String, String> vehicle(String... keys) { throw new AssertionError(); }
    public String command(String name, String... args) {
        sent = name + " " + String.join(" ", args);
        return reply;
    }
    public static void main(String[] args) {
        assert VoiceVehicle.HMG_API;
        assert !VoiceVehicle.seat("driver", 8, -1);
        assert !VoiceVehicle.seat("driver", 7, 1);
        assert !VoiceVehicle.seat("rear_left", 4, 6);
        assert !VoiceVehicle.seat("passenger", 9, 6);
        assert !VoiceVehicle.seat("passenger", 6, 4);
        assert sent.isEmpty();
        reply = "ok driver seat ventilation high";
        assert VoiceVehicle.seat("driver", 5, 6) && sent.equals("seat_vent driver high");
        reply = "ok passenger seat ventilation off";
        assert VoiceVehicle.seat("passenger", 2, 4) && sent.equals("seat_vent passenger off");
        reply = "ok rear_right seat heat low";
        assert VoiceVehicle.seat("rear_right", 6, 1) && sent.equals("seat_heat rear_right low");
        assert !VoiceVehicle.seat("driver", 6, 1); // reply for a different seat
        reply = "ok wheel heat on";
        assert VoiceVehicle.wheel(true) && sent.equals("wheel_heat on");
        reply = "refused";
        assert !VoiceVehicle.wheel(false);
        assert !VoiceVehicle.seat("driver", 8, 6);
        disconnected = true;
        assert !VoiceVehicle.seat("driver", 8, 6);
        assert !VoiceVehicle.wheel(true);
    }
}
''')
    subprocess.run(['javac', '--release', '8', '-d', tmp, str(src),
                    str(project.parent/'ccnc-common/voice/hmgapi/VoiceVehicle.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'hmgapi.client.HmgApi'], check=True)
print('PASS HMG climate command adapter and compiled direct-write barriers')
