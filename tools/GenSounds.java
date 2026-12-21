import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Vygeneruje zvuky upozornení (vlastná syntéza, bez cudzích nahrávok a licencií).
 * Spustenie z koreňa projektu: java tools/GenSounds.java app/src/main/res/raw
 */
public class GenSounds {
    static final int RATE = 44100;

    /** Tón so začiatkom v čase at (s): partials = {násobok frekvencie, sila, doznievanie v s}. */
    static void tone(double[] out, double at, double freq, double gain, double[][] partials) {
        int start = (int) (at * RATE);
        for (int i = start; i < out.length; i++) {
            double t = (i - start) / (double) RATE;
            double attack = Math.min(1, t / 0.004);
            for (double[] p : partials)
                out[i] += gain * attack * p[1] * Math.exp(-t / p[2]) * Math.sin(2 * Math.PI * freq * p[0] * t);
        }
    }

    static void write(File f, double[] s) throws Exception {
        double peak = 0;
        for (double v : s) peak = Math.max(peak, Math.abs(v));
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(f))) {
            o.writeBytes("RIFF"); le(o, 36 + s.length * 2, 4); o.writeBytes("WAVEfmt ");
            le(o, 16, 4); le(o, 1, 2); le(o, 1, 2); le(o, RATE, 4); le(o, RATE * 2, 4); le(o, 2, 2); le(o, 16, 2);
            o.writeBytes("data"); le(o, s.length * 2, 4);
            int fade = RATE / 20;
            for (int i = 0; i < s.length; i++) {
                double end = Math.min(1, (s.length - 1 - i) / (double) fade);
                le(o, (int) Math.round(s[i] / peak * 0.85 * 32767 * end), 2);
            }
        }
    }

    static void le(DataOutputStream o, int v, int bytes) throws Exception {
        for (int i = 0; i < bytes; i++) o.write(v >> (8 * i));
    }

    static double[] seconds(double s) { return new double[(int) (s * RATE)]; }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        // krátke ticho na začiatku – zosilňovač rádia sa stihne zapnúť a neodreže nástup tónu
        double at = 0.05;

        double[] bell = seconds(1.2);
        double[][] metal = {{1, 1, 0.35}, {2.0, 0.45, 0.22}, {2.76, 0.25, 0.14}, {5.4, 0.1, 0.06}};
        tone(bell, at, 1174.66, 1, metal);
        write(new File(dir, "notif_bell.wav"), bell);

        double[] two = seconds(1.0);
        double[][] soft = {{1, 1, 0.22}, {2, 0.18, 0.12}, {3, 0.05, 0.06}};
        tone(two, at, 783.99, 0.9, soft);
        tone(two, at + 0.16, 1046.50, 1, soft);
        write(new File(dir, "notif_two_tones.wav"), two);

        double[] marimba = seconds(0.95);
        double[][] wood = {{1, 1, 0.16}, {4, 0.3, 0.05}, {9.2, 0.08, 0.015}};
        tone(marimba, at, 523.25, 0.9, wood);
        tone(marimba, at + 0.11, 659.26, 0.95, wood);
        tone(marimba, at + 0.22, 783.99, 1, wood);
        write(new File(dir, "notif_marimba.wav"), marimba);
    }
}
