#!/usr/bin/env python3
"""Adds the three ccNC HDA hooks to a copy of the stock HKMC_Navi_ExSL smali tree (in place).

    hooks.py <patched HKMC_Navi_ExSL_smali dir>

Each anchor must occur exactly once, or nothing is written and the script fails: a firmware whose navigation
differs needs a look, not a guess.
"""
import sys
from pathlib import Path

root = Path(sys.argv[1])
A = root / "com/mnsoft/navi/message/a.smali"
N = root / "com/mnsoft/navi/NativeCall.smali"

# message.a.e([BI)V dispatches the standard (0x6e, 0x7b) and v2.3 (0x32, 0x38) ADASIS segment frames.
E_OLD = ".method public static e([BI)V\n    .registers 4\n\n"
E_NEW = E_OLD + "    invoke-static {p0, p1}, Lccnc/hda/Hda;->std([BI)V\n\n"
# message.a.a(I[I[D[String)V sends the ADAS 2.0 frames (segments 0x17d5 and 0x17d8) as decoded ints.
V_OLD = ".method public static a(I[I[D[Ljava/lang/String;)V\n    .registers 19\n\n"
V_NEW = V_OLD + "    invoke-static/range {p0 .. p1}, Lccnc/hda/Hda;->v2(I[I)V\n\n"
# NativeCall.updateSCCData: v9/v10 hold curRoadClass/curLinkClass for SCC_HU_Navi_P.
S_OLD = "    move/from16 v10, p9\n"
S_NEW = S_OLD + ("\n    invoke-static {v9, v10}, Lccnc/hda/Hda;->sccRoad(II)I\n\n    move-result v9\n\n"
                 "    invoke-static {v10}, Lccnc/hda/Hda;->sccLink(I)I\n\n    move-result v10\n")


def once(text, old, what):
    if text.count(old) != 1:
        sys.exit(f"hooks.py: {what}: anchor found {text.count(old)} times, expected 1")


a = A.read_text()
once(a, E_OLD, "message.a.e([BI)V")
once(a, V_OLD, "message.a.a(I[I[D[String)V")
a = a.replace(E_OLD, E_NEW).replace(V_OLD, V_NEW)

n = N.read_text()
i = n.index(".method public static updateSCCData(")
j = n.index(".end method", i)
body = n[i:j]
once(body, S_OLD, "NativeCall.updateSCCData")
n = n[:i] + body.replace(S_OLD, S_NEW) + n[j:]

A.write_text(a)
N.write_text(n)
print("hooks.py: 3 hooks added")
