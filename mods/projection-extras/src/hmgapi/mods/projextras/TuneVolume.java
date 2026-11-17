package hmgapi.mods.projextras;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;

import hmgapi.hook.ModContext;

/**
 * The TUNE knob as a second volume knob on Android Auto.
 *
 * With Android Auto as the car's source, a TUNE turn that no screen uses reaches GPM's key
 * listener, and stock GPM answers it with "Feature Currently Unavailable." (OSD 18; when
 * Android Auto has audio focus or its assistant runs). In exactly that case the turn now does
 * what the VOLUME knob does: the car's own MicomAudioService.adjustStreamVolume(3, +-1,
 * detents, 9) (the knob's call from ModeManagerService: the car picks the stream playing,
 * steps it, sends the MICOM volume and shows its own volume panel). TUNE keeps its use
 * everywhere else: radio, USB and Bluetooth lists, car screens, calls (the car blocks TUNE
 * during a call before GPM hears it).
 *
 * The steps go out on one thread of their own, in order, off GPM's main thread.
 */
final class TuneVolume {
    static final int STREAM_MUSIC = 3, FLAGS_KNOB = 9;   // the volume knob's own arguments

    private static final ThreadLocal<Integer> sTurn = new ThreadLocal<Integer>();
    private static Handler sHandler;
    private static Object sAudio;

    private TuneVolume() {}

    /** GPM's onKeyForService, before: a TUNE turn's down is remembered for this call only */
    static void keyBefore(int action, int flags, int code, int repeat) {
        int steps = Rules.tuneSteps(action, flags, code, repeat);
        if (steps != 0) sTurn.set(steps);
    }

    static void keyAfter() {
        sTurn.remove();
    }

    /** GPM's sendToOsdMessage(type, id): true when it was TUNE's "unavailable", now a volume step */
    static boolean osd(final ModContext mod, final Context ctx, int id) {
        if (id != 18) return false;
        Integer t = sTurn.get();
        if (t == null || ctx == null) return false;
        sTurn.remove();
        final int steps = t;
        handler().post(new Runnable() {
            @Override
            public void run() {
                step(mod, ctx, steps);
            }
        });
        return true;
    }

    private static synchronized Handler handler() {
        if (sHandler == null) {
            HandlerThread th = new HandlerThread("hmgapi-tune-volume");
            th.start();
            sHandler = new Handler(th.getLooper());
        }
        return sHandler;
    }

    static void step(ModContext mod, Context ctx, int steps) {
        int dir = steps > 0 ? 1 : -1, n = Math.abs(steps);
        try {
            Class<?> c = Class.forName("com.hkmc.media.MicomAudioManager");
            if (sAudio == null) sAudio = c.getConstructor(Context.class).newInstance(ctx);
            Object r = c.getMethod("adjustStreamVolume", Integer.class, Integer.class, Integer.class, Integer.class)
                    .invoke(sAudio, STREAM_MUSIC, dir, n, FLAGS_KNOB);
            mod.log("Android Auto: TUNE as volume " + (dir > 0 ? "up " : "down ") + n + " (" + r + ")");
        } catch (Throwable e) {
            sAudio = null;
            mod.error("Android Auto: TUNE as volume", e);
        }
    }
}
