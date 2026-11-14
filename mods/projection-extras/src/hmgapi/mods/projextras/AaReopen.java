package hmgapi.mods.projextras;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.reflect.Method;

import hmgapi.hook.ModContext;

/**
 * Android Auto's screen comes back when the car is turned on again, if it was on screen when the
 * car went off and the session is still up (ReopenRules has the choices; idea from Tilepad's
 * Auto-Open Phone Projection, written here for GPM's own process).
 *
 * At car off the car switches to its home screen (log41, 7 Nov 09:27:31: launcher started, GPM's
 * MainActivity paused, the session stayed up); at car on the home screen stays. In GPM's
 * process:
 *  - its MainActivity coming and going, from the application's activity callbacks;
 *  - the car's power status, from its sticky broadcast (as the Wireless bridge and the Bluetooth
 *    watchdog read it);
 *  - after car on: the car's mode manager (the client GPM itself uses; the same process-wide
 *    instance) says whether Android Auto's mode is available (GPM sets mode 0x74 available while
 *    its video is up), whether the rear camera or a popup is showing; the top activity says
 *    whether the car's home screen is up (GPM runs as system, so it may read it);
 *  - the screen opens as GPM's own startMainActivity does (and as NavKeys does): Android Auto at
 *    its last view.
 */
final class AaReopen {
    static final String GPM_SCREEN = NavKeys.GPM_SCREEN;
    static final String MODE_MANAGER = "com.hkmc.mode.ModeManager";
    static final int MODE_ANDROID_AUTO = NavKeys.MODE_ANDROID_AUTO;

    private static final ReopenRules sRules = new ReopenRules();
    private static boolean sStarted;
    private static Handler sHandler;
    private static Object sModes;
    private static ModContext sMod;
    private static Context sContext;

    private AaReopen() {}

    /** GPM's service is up: start watching (once per process) */
    static synchronized void start(ModContext mod, Context service) {
        if (sStarted || service == null) return;
        sStarted = true;
        sMod = mod;
        sContext = service;
        sHandler = new Handler(Looper.getMainLooper());
        try {
            Context app = service.getApplicationContext();
            if (app instanceof Application) {
                ((Application) app).registerActivityLifecycleCallbacks(new Screens());
            } else {
                mod.log("Android Auto: reopen at car on is off: no application to watch the screen from");
                return;
            }
            sModes = Class.forName(MODE_MANAGER, true, service.getClassLoader())
                    .getConstructor(Context.class).newInstance(service);
            Intent last = service.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    power(i.getIntExtra(Switch.EXTRA_ACC, -1), false);
                }
            }, new IntentFilter(Switch.ACC_CHANGED));
            if (last != null) power(last.getIntExtra(Switch.EXTRA_ACC, -1), true);
        } catch (Throwable t) {
            mod.error("Android Auto reopen at car on", t);
        }
    }

    private static void power(int acc, boolean first) {
        if (acc < 0) return;
        long now = SystemClock.elapsedRealtime();
        boolean carOff = Rules.carOffStatus(acc);
        boolean was;
        boolean back;
        synchronized (sRules) {
            back = sRules.power(carOff, first, now);
            was = sRules.wasOnAtOff();
        }
        if (first) return;
        if (carOff) {
            if (was) sMod.log("Android Auto: car off (" + acc + ") with Android Auto on screen; it comes back when the car is on");
        } else if (back) {
            sMod.log("Android Auto: car on, bringing Android Auto's screen back");
            sHandler.removeCallbacks(LOOK);
            sHandler.postDelayed(LOOK, ReopenRules.FIRST_LOOK_MS);
        }
    }

    private static final Runnable LOOK = new Runnable() {
        @Override
        public void run() {
            look();
        }
    };

    private static void look() {
        boolean available = false, camera = false, popup = false;
        try {
            available = contains((int[]) call("getAvailableMediaModes"), MODE_ANDROID_AUTO);
            camera = Boolean.TRUE.equals(call("isRearViewOn"));
            popup = Boolean.TRUE.equals(call("isPopUpActivityShowing"));
        } catch (Throwable t) {
            sMod.error("Android Auto reopen: the car's modes", t);
        }
        String top = CarPlayPopup.topActivity(sContext);
        int r;
        String why;
        synchronized (sRules) {
            r = sRules.look(available, camera, popup, top, ReopenRules.home(top), SystemClock.elapsedRealtime());
            why = sRules.reason();
        }
        if (r == ReopenRules.WAIT) {
            sHandler.postDelayed(LOOK, ReopenRules.LOOK_MS);
        } else if (r == ReopenRules.DONE) {
            sMod.log("Android Auto: not brought back at car on: " + why);
        } else if (r == ReopenRules.OPEN) {
            try {
                sContext.startActivity(new Intent().setClassName(AaKeys.GPM, GPM_SCREEN).addFlags(NavKeys.SCREEN_FLAGS));
                sMod.log("Android Auto: car on, Android Auto's screen is back");
            } catch (Throwable t) {
                sMod.error("Android Auto reopen at car on", t);
            }
        }
    }

    private static Object call(String name) throws Exception {
        Method m = sModes.getClass().getMethod(name);
        return m.invoke(sModes);
    }

    private static boolean contains(int[] modes, int mode) {
        if (modes == null) return false;
        for (int m : modes) if (m == mode) return true;
        return false;
    }

    /** GPM's MainActivity on screen or not */
    private static final class Screens implements Application.ActivityLifecycleCallbacks {
        private static boolean ours(Activity a) {
            return a != null && GPM_SCREEN.equals(a.getClass().getName());
        }

        @Override
        public void onActivityResumed(Activity a) {
            if (!ours(a)) return;
            synchronized (sRules) {
                sRules.screen(true, SystemClock.elapsedRealtime());
            }
        }

        @Override
        public void onActivityPaused(Activity a) {
            if (!ours(a)) return;
            synchronized (sRules) {
                sRules.screen(false, SystemClock.elapsedRealtime());
            }
        }

        @Override
        public void onActivityCreated(Activity a, Bundle b) {}

        @Override
        public void onActivityStarted(Activity a) {}

        @Override
        public void onActivityStopped(Activity a) {}

        @Override
        public void onActivitySaveInstanceState(Activity a, Bundle b) {}

        @Override
        public void onActivityDestroyed(Activity a) {}
    }
}
