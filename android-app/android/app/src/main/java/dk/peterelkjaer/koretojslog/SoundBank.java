package dk.peterelkjaer.koretojslog;

import java.util.HashMap;
import java.util.Map;

/**
 * De 8 advarselslyde, genereret i koden (ingen lydfiler). Ren Java uden Android, så de kan afprøves på en computer.
 * De samme opskrifter står i app.js (objektet Snd) til browserudgaven – ret begge steder.
 */
final class SoundBank {
    private SoundBank() { }
    static final int RATE = 22050;
    static final String NONE = "none";
    private static final Map<String, short[]> cache = new HashMap<>();

    /** Lydens samples, eller null ved "none" og ukendte navne. */
    static synchronized short[] get(String id) {
        if (id == null || NONE.equals(id)) return null;
        short[] s = cache.get(id);
        if (s == null && (s = make(id)) != null) cache.put(id, s);
        return s;
    }

    private static short[] make(String id) {
        switch (id) {
            case "ping": return new Mix(0.8).add(0, bell(880, 0.8, 6, 0.5, 10)).pcm();
            case "drop": return new Mix(0.7).add(0, glide(500, 1150, 0.3, 0.6)).add(0.2, glide(650, 1450, 0.4, 0.6)).pcm();
            case "double": return new Mix(0.75).add(0, bell(659, 0.5, 9, 0.4, 12)).add(0.16, bell(880, 0.55, 8, 0.4, 12)).pcm();
            case "three": return new Mix(1.3).add(0, bell(784, 0.6, 5, 0.5, 9)).add(0.3, bell(659, 0.6, 5, 0.5, 9)).add(0.6, bell(523, 0.7, 4, 0.5, 9)).pcm();
            case "fanfare": return new Mix(1.1).add(0, bell(523, 0.4, 9, 0.45, 12)).add(0.11, bell(659, 0.4, 9, 0.45, 12))
                .add(0.22, bell(784, 0.4, 9, 0.45, 12)).add(0.33, bell(1047, 0.75, 5, 0.5, 9)).pcm();
            case "gong": return new Mix(1.8).add(0, bell(523, 1.8, 2.4, 0.5, 4)).add(0, bell(785, 1.5, 3.5, 0.25, 6)).pcm();
            case "beep": return new Mix(0.45).add(0, beep(1000, 0.13, 0.45)).add(0.22, beep(1000, 0.13, 0.45)).pcm();
            case "alarm": {
                Mix m = new Mix(1.3);
                for (double t : new double[]{0, 0.42, 0.84}) m.add(t, beep(1175, 0.17, 0.55)).add(t + 0.18, beep(880, 0.17, 0.55));
                return m.pcm();
            }
            default: return null;
        }
    }

    private interface Wave { double at(double t); }

    private static double[] tone(double dur, Wave w) {
        double[] s = new double[(int) (RATE * dur)];
        for (int i = 0; i < s.length; i++) s[i] = w.at(i / (double) RATE);
        return s;
    }

    /** Klokketone med grundtone og 2. harmoniske. */
    private static double[] bell(double f, double dur, double dec, double vol, double dec2) {
        return tone(dur, t -> (Math.sin(2 * Math.PI * f * t) * Math.exp(-t * dec) + 0.2 * Math.sin(4 * Math.PI * f * t) * Math.exp(-t * dec2))
            / 1.2 * Math.min(1, t / 0.004) * vol);
    }

    /** Elektronisk bip med jævn styrke. */
    private static double[] beep(double f, double dur, double vol) {
        return tone(dur, t -> (Math.sin(2 * Math.PI * f * t) + 0.25 * Math.sin(6 * Math.PI * f * t)) / 1.25
            * Math.min(1, Math.min(t / 0.008, (dur - t) / 0.012)) * vol);
    }

    /** Tone, der glider fra a til b Hz. */
    private static double[] glide(double a, double b, double dur, double vol) {
        return tone(dur, t -> Math.sin(2 * Math.PI * (a * t + (b - a) * t * t / (2 * dur))) * Math.min(1, t / 0.005) * Math.exp(-t * 9) * vol);
    }

    private static final class Mix {
        private final double[] acc;
        Mix(double len) { acc = new double[(int) (RATE * len)]; }
        Mix add(double start, double[] part) {
            int o = (int) (RATE * start);
            for (int i = 0; i < part.length && o + i < acc.length; i++) acc[o + i] += part[i];
            return this;
        }
        short[] pcm() {
            short[] s = new short[acc.length];
            for (int i = 0; i < s.length; i++) s[i] = (short) (Math.max(-1, Math.min(1, acc[i])) * 32767);
            return s;
        }
    }
}
