package dev.ccnc.common;

public final class ChooserFramesTest {
    public static void main(String[] args) {
        ChooserFrames draw = new ChooserFrames();
        assert draw.repaint(false, false, 0) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 150) == ChooserFrames.NONE;
        assert draw.repaint(true, false, 170) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 780) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 790) == ChooserFrames.NONE;
        int full = 0, ring = 0;
        for (int i = 0; i < 180; i++) {
            int code = draw.repaint(false, true, 1000 + i * 1000 / 60);
            if (code == ChooserFrames.RING) ring++;
            if (code == ChooserFrames.FULL) full++;
        }
        assert full == 1 && ring == 59 : full + "/" + ring;
        assert draw.repaint(true, false, 4000) == ChooserFrames.FULL;
        assert draw.repaint(true, false, 4200) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 4400) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 4500) == ChooserFrames.NONE;
        assert draw.repaint(false, true, 4600) == ChooserFrames.FULL;
        assert draw.repaint(false, false, 4601) == ChooserFrames.FULL;
        System.out.println("ok    chooser static, motion, final pose and countdown (180 ticks, 1 full + 59 ring)");
    }
}
