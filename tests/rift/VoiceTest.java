public class VoiceTest {
    public static void main(String[] a) {
        dev.rift.ai.RiftVoice v = new dev.rift.ai.RiftVoice();
        boolean ok = true;
        ok &= "Okay. Warm-up's over.".equals(v.onLosing(10)) && v.onLosing(500) == null;
        ok &= v.onDominating(20) == null;
        String t1 = v.onDominating(300), t2 = v.onDominating(310), t3 = v.onDominating(600);
        ok &= t1 != null && t2 == null && t3 != null && !t1.equals(t3);
        v.reset(); ok &= v.onLosing(900) != null;
        System.out.println(ok ? "ALL OK" : "FAILED"); if (!ok) System.exit(1);
    }
}
