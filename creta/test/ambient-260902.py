"""Compare all 64 colours and stock setter against HKMC_VehicleSetting smali and Creta HMG-API."""
import json
import re
import sys
from pathlib import Path

stock = next(Path(sys.argv[1]).rglob("vehiclesettings/util/ac.smali")).parent.parent
hmg = Path(sys.argv[2])
root = Path(__file__).resolve().parents[2]
source = root / "ccnc-settings/src"
picker = (source / "main/java/dev/ccnc/settings/sections/AmbientPalette.java").read_text()
util = (stock / "util/ac.smali").read_text()
activity = (stock / "lights/CustomColorActivity.smali").read_text()
assert "->setSMLRGB([B[B[B)V" in (stock / "lights/LightsBaseActivity.smali").read_text()
row = (stock / "provider/VehicleSettingsDB$SSQUERY_DATA.smali").read_text().split('"CustomColor"')[1].split("invoke-direct/range")[0]
assert "0x2f9" in row and "0x2a01" in row
channels = []
for key, getter in zip("RGB", ("HM", "HN", "HO")):
    assert "->" + getter + "()[I" in activity
    method = util.split(".method public static " + getter + "()[I")[1].split(".end method")[0]
    field = re.search(r"->isHMC\(\)Z.*?->(\w+):\[I", method, re.S)[1]
    label = re.search(r"fill-array-data v0, (:\w+)\s+sput-object v0, [^\n]*->" + field + r":\[I", util)[1]
    data = util.split("    " + label + "\n    .array-data 4")[1].split(".end array-data")[0]
    channel = [int(v, 16) for v in data.split()]
    assert len(channel) == 64
    assert channel == list(map(int, re.findall(r"\d+", picker.split("int[] " + key + " = {")[1].split("}")[0])))
    channels.append(channel)
commands = (hmg / "core/runtime/java/hmgapi/vehicle/Commands.java").read_text()
palette = re.findall(r"0x[0-9a-f]{6}", commands.split("int[] SU2IEV_PALETTE = {")[1].split("};")[0])
assert palette == ["0x%02x%02x%02x" % rgb for rgb in zip(*channels)]
mapping = json.loads((hmg / "out/sdk/maps/hyundai/su2iev/ind/260902/framework.json").read_text())
for suffix, method in (("Color", "setSMLRGB"), ("Status", "requestSMLStatus")):
    assert mapping["framework.SystemService.ambientLight" + suffix]["method"] == method
assert '"ambient_light"' in (root / "creta/mod/mod.json.in").read_text()
print("PASS 260902 custom colour group, 64 stock RGB entries, API palette and SML mappings")
