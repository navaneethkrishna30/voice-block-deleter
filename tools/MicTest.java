import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;

/** Lists microphones, then shows the loudest sample of two seconds from the default one. */
public class MicTest {
    public static void main(String[] a) throws Exception {
        System.out.println(ALUtil.getStringList(0, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER));
        long d = ALC11.alcCaptureOpenDevice((CharSequence) null, 16000, AL10.AL_FORMAT_MONO16, 16000);
        System.out.println("device " + d);
        if (d == 0) return;
        ALC11.alcCaptureStart(d);
        int peak = 0, total = 0;
        for (long end = System.nanoTime() + 2_000_000_000L; System.nanoTime() < end; Thread.sleep(10)) {
            int n = ALC10.alcGetInteger(d, ALC11.ALC_CAPTURE_SAMPLES);
            if (n == 0) continue;
            short[] s = new short[n];
            ALC11.alcCaptureSamples(d, s, n);
            total += n;
            for (short x : s) peak = Math.max(peak, Math.abs(x));
        }
        System.out.println("samples " + total + ", peak " + peak);
        ALC11.alcCaptureCloseDevice(d);
    }
}
