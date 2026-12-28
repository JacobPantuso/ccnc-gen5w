"""Run with the unpacked HKMC_TAppEV3 smali directory as the first argument."""
import pathlib, re, subprocess, sys, tempfile

root = pathlib.Path(__file__).resolve().parents[2]
stock = next(pathlib.Path(sys.argv[1]).rglob("ev3/ssearch/b.smali")).read_text()
setter = stock.split(" d(Landroid/content/Intent;)")[-1].split(".end method")[0]
for key, first, size in [(10002, 20014, 3), (10007, 20017, 3), (10008, 20020, 4)]:
    assert f"{key:#x} ->" in setter
    blocks = re.findall(rf"\.packed-switch {first:#x}\n(.*?)\.end packed-switch", setter, re.S)
    assert len(blocks) == (2 if key == 10007 else 1)
    assert all(len(b.split()) == size for b in blocks)
    if key == 10007:
        assert blocks[1].split()[0] == blocks[1].split()[2]
for key in (40012, 40013):
    case = re.search(rf"{key:#x} -> (:\w+)", setter)[1]
    assert case+"\n    move v0, v1\n\n    move v1, v5\n\n    goto :goto_53" in setter
with tempfile.TemporaryDirectory() as tmp:
    test = pathlib.Path(tmp)/"Test.java"
    test.write_text("""package dev.ccnc.settings.sections;
class Test {
  public static void main(String[] args) {
    for (int i=0;i<=150;i++)
      assert EvPolicy.percent(i+".0")==((i>=50 && i<=100 && i%10==0)?i:-1);
    for (String s:new String[]{null,"","NaN","Infinity","59.5","80%"}) assert EvPolicy.percent(s)==-1;
    for (int key:new int[]{10001,10002,10007,10008,40012,40013})
      for(int i=20000;i<20040;i++)
        assert EvPolicy.choice(key,i)==(key==10002 && i>=20014 && i<=20016 ||
          key==10007 && i>=20017 && i<=20019 || key==10008 && i>=20020 && i<=20023);
  }
}""")
    subprocess.run(["javac","--release","8","-d",tmp,root/"ccnc-settings/src/main/java/dev/ccnc/settings/sections/EvPolicy.java",test],check=True)
    subprocess.run(["java","-ea","-cp",tmp,"dev.ccnc.settings.sections.Test"],check=True)
print("EV3 stock option ranges, unsupported charge setters and 397 policy checks passed")
