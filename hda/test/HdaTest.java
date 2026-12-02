package ccnc.hda;
public class HdaTest {
  // decode exactly like message.a.p([B)V
  static int frc(byte[] d){ return (d[3]>>2)&7; }
  static int fow(byte[] d){ return (((d[4]&1))<<3) | ((d[3]>>5)&7); }
  public static void main(String[] x){
    java.util.Random r = new java.util.Random(1);
    Hda.next = Long.MAX_VALUE; Hda.mode = Hda.ON; Hda.frc = 1; Hda.fow = 1;
    for (int i=0;i<10000;i++){
      byte[] d = new byte[8]; r.nextBytes(d); d[0] = (byte)((d[0]&~7)|2);
      byte[] o = d.clone();
      Hda.std(d, 0x6e);
      if (frc(d)!=1 || fow(d)!=1) throw new Error("set");
      // every other bit unchanged
      for (int b=0;b<8;b++){ int m = b==3?0x03:b==4?0xfe:0xff; if ((d[b]&m)!=(o[b]&m)) throw new Error("bit "+b); }
    }
    Hda.fow = 9; byte[] d = new byte[8]; d[0]=2; Hda.std(d,0x7b); if (fow(d)!=9) throw new Error("fow9");
    // v2.3 untouched unless enabled
    d = new byte[8]; d[0]=2; Hda.std(d,0x32); if (frc(d)!=0) throw new Error("v23");
    Hda.v23=1; Hda.std(d,0x32); if (frc(d)!=1) throw new Error("v23 on");
    // non-segment type untouched
    d = new byte[8]; d[0]=3; Hda.std(d,0x6e); if (frc(d)!=0) throw new Error("type");
    // other fnCodes untouched, short arrays safe, null safe
    d = new byte[8]; d[0]=2; Hda.std(d,0x6f); if (frc(d)!=0) throw new Error("fn");
    Hda.std(new byte[3],0x6e); Hda.std(null,0x6e);
    int[] a = new int[10]; a[5]=4; a[7]=3; Hda.v2(0x17d5,a); if (a[5]!=1||a[7]!=9) throw new Error("v2");
    a[5]=4; Hda.v2(0x17d4,a); if (a[5]!=4) throw new Error("v2 pos");
    Hda.mode = Hda.LOG; a[5]=4; a[7]=3; Hda.v2(0x17d5,a); if (a[5]!=4||a[7]!=3) throw new Error("log mode");
    d = new byte[8]; d[0]=2; d[3]=(byte)(3<<2); Hda.std(d,0x6e); if (frc(d)!=3) throw new Error("log std");
    if (Hda.sccRoad(5,6)!=5 || Hda.sccLink(6)!=6) throw new Error("scc log");
    Hda.mode = Hda.ON; Hda.sccRoad=-1; if (Hda.sccRoad(5,6)!=5) throw new Error("scc leave");
    Hda.sccRoad=0; Hda.sccLink=2; if (Hda.sccRoad(5,6)!=0 || Hda.sccLink(6)!=2) throw new Error("scc set");
    System.out.println("ok");
  }
}
