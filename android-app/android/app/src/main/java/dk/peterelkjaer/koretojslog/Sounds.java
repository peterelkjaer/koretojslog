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
import android.os.SystemClock;

/**
 * Afspiller advarselslydene fra SoundBank som navigationslyd, så de kommer ud i bilens/headsettets højttaler
 * og dæmper musikken kortvarigt. Bruges af Android Auto-skærmen, telefonens Ride Mode og prøveknapperne i Indstillinger.
 * Alt kører på hovedtråden.
 */
final class Sounds {
    private Sounds() { }
    private static final Handler h = new Handler(Looper.getMainLooper());
    private static final long GAP_MS = 250;
    private static long busyUntil = 0;
    private static Runnable stopCurrent;

    /** Advarsel: spilles efter en lyd, der allerede er i gang, så to lamper ikke lyder oven i hinanden. */
    static void play(Context c, String id) {
        short[] pcm = SoundBank.get(id); if (pcm == null) return;
        h.post(() -> {
            long now = SystemClock.uptimeMillis(), at = Math.max(now, busyUntil);
            busyUntil = at + lengthMs(pcm) + GAP_MS;
            h.postDelayed(() -> start(c, pcm), at - now);
        });
    }

    /** Prøv en lyd i Indstillinger: afbryder den, der spiller. */
    static void preview(Context c, String id) {
        short[] pcm = SoundBank.get(id);
        h.post(() -> {
            if (stopCurrent != null) stopCurrent.run();
            busyUntil = 0;
            if (pcm == null) return;
            busyUntil = SystemClock.uptimeMillis() + lengthMs(pcm) + GAP_MS;
            start(c, pcm);
        });
    }

    private static long lengthMs(short[] pcm) { return pcm.length * 1000L / SoundBank.RATE; }

    private static void start(Context ctx, short[] pcm) {
        try {
            if (stopCurrent != null) stopCurrent.run();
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
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SoundBank.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC).build();
            final Object f = focus;
            Runnable stop = new Runnable() {
                @Override public void run() {
                    h.removeCallbacks(this);
                    if (stopCurrent == this) stopCurrent = null;
                    try { tr.stop(); } catch (Exception ignored) { }
                    tr.release();
                    if (Build.VERSION.SDK_INT >= 26 && f != null) am.abandonAudioFocusRequest((AudioFocusRequest) f);
                    else //noinspection deprecation
                        am.abandonAudioFocus(null);
                }
            };
            stopCurrent = stop;
            h.postDelayed(stop, lengthMs(pcm) + 200);
            tr.write(pcm, 0, pcm.length);
            tr.play();
        } catch (Exception e) {
            TripStore.logEvent(ctx, "Lyd kunne ikke afspilles: " + e.getClass().getSimpleName());
        }
    }
}
