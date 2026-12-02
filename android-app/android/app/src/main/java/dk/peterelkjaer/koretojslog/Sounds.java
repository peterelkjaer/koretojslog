package dk.peterelkjaer.koretojslog;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * Korte lyde til køreskærmen. De genereres i koden og afspilles som navigationslyd,
 * så de kommer ud i bilens/headsettets højttaler via Android Auto og dæmper musikken kortvarigt.
 */
final class Sounds {
    private Sounds() { }
    private static final int RATE = 22050;
    private static short[] pling, chime;
    private static final Handler h = new Handler(Looper.getMainLooper());

    /** Lyd 4 "Dobbelt-pling": to stille toner, der går opad. Gul lampe. */
    static void pling(Context c) {
        if (pling == null) pling = mix(0.75, new double[]{0, 0.16}, new short[][]{
            bell(659, 0.5, 9, 0.4, 12), bell(880, 0.55, 8, 0.4, 12)});
        play(c, pling);
    }

    /** Lyd 9 "Tre bløde toner": tre klokketoner, der går nedad. Rød lampe. */
    static void chime(Context c) {
        if (chime == null) chime = mix(1.3, new double[]{0, 0.3, 0.6}, new short[][]{
            bell(784, 0.6, 5, 0.5, 9), bell(659, 0.6, 5, 0.5, 9), bell(523, 0.7, 4, 0.5, 9)});
        play(c, chime);
    }

    /** Klokketone med grundtone og 2. harmoniske (samme opskrift som lydeksemplerne). */
    private static short[] bell(double f, double dur, double dec, double vol, double dec2) {
        int n = (int) (RATE * dur); short[] s = new short[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            double v = Math.sin(2 * Math.PI * f * t) * Math.exp(-t * dec) + 0.2 * Math.sin(2 * Math.PI * f * 2 * t) * Math.exp(-t * dec2);
            s[i] = (short) (v / 1.2 * Math.min(1, t / 0.004) * vol * 32767);
        }
        return s;
    }

    private static short[] mix(double len, double[] starts, short[][] parts) {
        int n = (int) (RATE * len); int[] acc = new int[n];
        for (int k = 0; k < parts.length; k++) {
            int o = (int) (RATE * starts[k]);
            for (int i = 0; i < parts[k].length && o + i < n; i++) acc[o + i] += parts[k][i];
        }
        short[] s = new short[n];
        for (int i = 0; i < n; i++) s[i] = (short) Math.max(-32767, Math.min(32767, acc[i]));
        return s;
    }

    private static void play(Context ctx, short[] pcm) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            Object focus = null;
            if (Build.VERSION.SDK_INT >= 26) {
                AudioFocusRequest fr = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build();
                am.requestAudioFocus(fr); focus = fr;
            } else {
                //noinspection deprecation
                am.requestAudioFocus(null, AudioManager.STREAM_NOTIFICATION, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            }
            AudioTrack tr = new AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC).build();
            tr.write(pcm, 0, pcm.length);
            tr.play();
            final Object f = focus;
            h.postDelayed(() -> {
                try { tr.stop(); } catch (Exception ignored) { }
                tr.release();
                if (Build.VERSION.SDK_INT >= 26 && f != null) am.abandonAudioFocusRequest((AudioFocusRequest) f);
                else //noinspection deprecation
                    am.abandonAudioFocus(null);
            }, pcm.length * 1000L / RATE + 250);
        } catch (Exception e) {
            TripStore.logEvent(ctx, "Lyd kunne ikke afspilles: " + e.getClass().getSimpleName());
        }
    }
}
