package ba.gt7.inzinjer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * Efekat "radio veze iz boxa": uski frekventni opseg (kao telefon/toki-voki), blaga distorzija,
 * šum, "kšš" pri otvaranju veze i "roger beep" + šum na kraju.
 */
public final class RadioFx {
    private RadioFx() {}

    /** Rezultat čitanja WAV fajla. */
    public static final class Pcm {
        public final short[] samples; public final int sampleRate;
        public Pcm(short[] s, int sr) { samples = s; sampleRate = sr; }
    }

    /** Čita 16-bitni PCM WAV (mono ili stereo → mono). Vraća null ako format nije podržan. */
    public static Pcm readWav(File f) throws IOException {
        byte[] all;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            all = bo.toByteArray();
        }
        if (all.length < 44 || all[0] != 'R' || all[8] != 'W') return null;
        ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12, channels = 1, sr = 22050, bits = 16, fmt = 1;
        while (pos + 8 <= all.length) {
            int id = b.getInt(pos), size = b.getInt(pos + 4);
            int body = pos + 8;
            if (id == 0x20746d66) { // "fmt "
                fmt = b.getShort(body) & 0xffff; channels = b.getShort(body + 2);
                sr = b.getInt(body + 4); bits = b.getShort(body + 14);
            } else if (id == 0x61746164) { // "data"
                if (fmt != 1 || bits != 16 || channels < 1) return null;
                int len = Math.min(size < 0 ? Integer.MAX_VALUE : size, all.length - body);
                int frames = len / (2 * channels);
                short[] s = new short[frames];
                for (int i = 0; i < frames; i++) {
                    int acc = 0;
                    for (int c = 0; c < channels; c++) acc += b.getShort(body + (i * channels + c) * 2);
                    s[i] = (short) (acc / channels);
                }
                return new Pcm(s, sr);
            }
            pos = body + size + (size & 1);
        }
        return null;
    }

    /** Bikvadratni filter (RBJ cookbook). */
    private static final class Biquad {
        double b0, b1, b2, a1, a2, x1, x2, y1, y2;
        static Biquad lowpass(double f, double sr, double q) { return make(f, sr, q, false); }
        static Biquad highpass(double f, double sr, double q) { return make(f, sr, q, true); }
        private static Biquad make(double f, double sr, double q, boolean hp) {
            Biquad o = new Biquad();
            double w = 2 * Math.PI * Math.min(f, sr * 0.45) / sr, cs = Math.cos(w), al = Math.sin(w) / (2 * q);
            double a0 = 1 + al;
            if (hp) { o.b0 = (1 + cs) / 2; o.b1 = -(1 + cs); o.b2 = (1 + cs) / 2; }
            else { o.b0 = (1 - cs) / 2; o.b1 = 1 - cs; o.b2 = (1 - cs) / 2; }
            o.a1 = -2 * cs; o.a2 = 1 - al;
            o.b0 /= a0; o.b1 /= a0; o.b2 /= a0; o.a1 /= a0; o.a2 /= a0;
            return o;
        }
        double p(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y; return y;
        }
    }

    private static final class Band {
        final Biquad h1, h2, l1, l2;
        Band(int sr, double lo, double hi) {
            h1 = Biquad.highpass(lo, sr, 0.707); h2 = Biquad.highpass(lo, sr, 0.707);
            l1 = Biquad.lowpass(hi, sr, 0.707); l2 = Biquad.lowpass(hi, sr, 0.707);
        }
        double p(double x) { return l2.p(l1.p(h2.p(h1.p(x)))); }
    }

    /** Primjenjuje radio efekat; vraća novi niz (sa dodanim "kšš" na početku i beep-om na kraju). */
    public static short[] process(short[] in, int sr, long seed) {
        Random rnd = new Random(seed);
        // 1) normalizacija
        int peak = 1;
        for (short v : in) peak = Math.max(peak, Math.abs(v));
        double norm = 0.95 / peak;

        int pre = (int) (sr * 0.14), beep = (int) (sr * 0.07), gap = (int) (sr * 0.03), tail = (int) (sr * 0.18);
        int total = pre + in.length + gap + beep + tail;
        double[] out = new double[total];

        // 2) "kšš" otvaranja veze
        Band nb = new Band(sr, 500, 3200);
        for (int i = 0; i < pre; i++) {
            double t = (double) i / pre;
            double env = t < 0.45 ? 1.0 : Math.max(0, 1 - (t - 0.45) / 0.55) * 0.25;
            out[i] = nb.p(rnd.nextGaussian()) * 0.55 * env;
        }

        // 3) govor: uski opseg + kompresija/distorzija + šum + blagi "bitcrush"
        Band vb = new Band(sr, 380, 2900);
        Band noiseB = new Band(sr, 400, 3000);
        double drive = 3.2;
        double hold = 0; int holdN = Math.max(1, sr / 11025), cnt = 0;
        for (int i = 0; i < in.length; i++) {
            double x = vb.p(in[i] * norm);
            x = Math.tanh(x * drive) / Math.tanh(drive);
            if (cnt++ % holdN == 0) hold = x; // smanjena "rezolucija" uzorkovanja
            x = 0.7 * x + 0.3 * hold;
            x = Math.round(x * 512) / 512.0;  // ~10 bita
            x += noiseB.p(rnd.nextGaussian()) * 0.035;
            out[pre + i] = x * 0.85;
        }

        // 4) roger beep (dva tona) i šum zatvaranja
        int b0 = pre + in.length + gap;
        for (int i = 0; i < beep; i++) {
            double f = i < beep / 2 ? 1250 : 1650;
            double env = Math.min(1, Math.min(i, beep - i) / (sr * 0.004));
            out[b0 + i] = Math.sin(2 * Math.PI * f * i / sr) * 0.32 * env;
        }
        Band tb = new Band(sr, 600, 3400);
        int t0 = b0 + beep;
        for (int i = 0; i < tail; i++) {
            double env = Math.pow(1 - (double) i / tail, 1.5);
            out[t0 + i] = tb.p(rnd.nextGaussian()) * 0.5 * env;
        }

        short[] res = new short[total];
        for (int i = 0; i < total; i++) {
            double v = Math.max(-1, Math.min(1, out[i]));
            res[i] = (short) Math.round(v * 30000);
        }
        return res;
    }

    /** Pomoćno za testove: zapisuje mono 16-bit WAV. */
    public static byte[] toWav(short[] s, int sr) {
        ByteBuffer b = ByteBuffer.allocate(44 + s.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + s.length * 2).put("WAVE".getBytes())
         .put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
         .putInt(sr).putInt(sr * 2).putShort((short) 2).putShort((short) 16)
         .put("data".getBytes()).putInt(s.length * 2);
        for (short v : s) b.putShort(v);
        return b.array();
    }
}
