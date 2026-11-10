package hmgapi.mods.compasstest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.lang.reflect.Method;

import hmgapi.hook.Cluster;
import hmgapi.hook.LoadedApp;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;
import hmgapi.hook.ModEntry;

/**
 * One-off test, Creta only: which compass steps does the cluster draw? The car's own
 * navigation sends its compass only when the heading moves about 22.5 degrees; an earlier
 * build of ours sent 7.5 degree steps. This runs in the car navigation's process, started by
 * svc/compass-test.sh once the car is parked, and steps the compass through set angles, each
 * named in a toast:
 *
 *   1. the turn frame only (updateTBTInfo type 8): 0 to 90 in 7.5 degree steps, the sub frame held at 0
 *   2. the sub frame only (updateTBTSubInfo's direction): the same steps, the turn frame held at 0
 *   3. both: 0, 90, 180, 270
 *
 * 3 s a step (4 s in part 3). While it runs, every compass frame the navigation sends
 * carries the test's values instead of its own (hooks in "change" mode: the Wireless mod
 * already replaces these points), so the two can't alternate. Afterwards the navigation's
 * own last frames go out again. The values are what the cluster gets (the car mirrors its
 * heading: cluster 90 is a heading of 270). Results: the HMG-API tag in the drive log and
 * what the owner saw.
 */
public final class CompassTest extends ModEntry {
    static final String NAVIGATION = "com.mnsoft.navi";
    static final String ACTION_START = "hmgapi.compasstest.START";
    static final int TYPE_COMPASS = 8, UNIT_NONE = 0x0f;
    static final long STEP_MS = 3000, CARDINAL_MS = 4000;

    /** the test's values while it runs (NaN: not running) */
    static volatile float turnDeg = Float.NaN, subDeg = Float.NaN;
    static volatile boolean running;
    /** the navigation's own last compass frames, to put back afterwards */
    static volatile Object turnThis, subThis;
    static volatile Method turnMethod, subMethod;
    static volatile Object[] turnArgs, subArgs;
    static int rewritten;
    /** set while this test sends its own frames */
    static final ThreadLocal<Boolean> OURS = new ThreadLocal<Boolean>();
    static boolean hooked;

    @Override
    public void appLoaded(final ModContext mod, final LoadedApp app) {
        if (!NAVIGATION.equals(app.packageName) || !NAVIGATION.equals(app.processName)) return;
        synchronized (CompassTest.class) {
            if (hooked) return;
            hooked = true;
        }
        mod.hook(null, "framework.navigation_cluster.update_tbt_info", new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                if (OURS.get() != null || p.args.length < 3 || !(p.args[0] instanceof Integer) || (Integer) p.args[0] != TYPE_COMPASS) return;
                if (!running) {
                    turnThis = p.thisObject;
                    turnMethod = p.method instanceof Method ? (Method) p.method : null;
                    turnArgs = p.args.clone();
                    return;
                }
                p.args[2] = Float.valueOf(turnDeg);
                rewritten++;
            }
        });
        mod.hook(null, "framework.navigation_cluster.update_tbt_sub_info", new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                // the compass sub frame: no distance (-3), no unit (0x0f), the heading in the 8th argument
                if (OURS.get() != null || p.args.length < 8 || !(p.args[2] instanceof Integer) || (Integer) p.args[2] != UNIT_NONE
                        || !(p.args[7] instanceof Float)) return;
                if (!running) {
                    subThis = p.thisObject;
                    subMethod = p.method instanceof Method ? (Method) p.method : null;
                    subArgs = p.args.clone();
                    return;
                }
                p.args[7] = Float.valueOf(subDeg);
                rewritten++;
            }
        });
        app.context.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                mod.log("compass test: start asked" + (running ? " (already running)" : ""));
                if (running) return;
                running = true;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            sequence(mod, app.context);
                        } catch (Throwable t) {
                            mod.error("compass test", t);
                        } finally {
                            running = false;
                            restore(mod);
                        }
                    }
                }, "CompassTest").start();
            }
        }, new IntentFilter(ACTION_START));
        mod.log("compass test: ready in the navigation");
    }

    static void sequence(ModContext mod, Context context) throws InterruptedException {
        Cluster cluster = Cluster.of(context);
        if (cluster == null) {
            mod.log("compass test: no cluster here");
            return;
        }
        mod.log("compass test: started");
        for (int k = 0; k <= 12; k++) step(mod, context, cluster, "1 of 3, turn frame only", k * 7.5f, 0f, STEP_MS);
        for (int k = 0; k <= 12; k++) step(mod, context, cluster, "2 of 3, sub frame only", 0f, k * 7.5f, STEP_MS);
        for (int k = 0; k < 4; k++) step(mod, context, cluster, "3 of 3, both", k * 90f, k * 90f, CARDINAL_MS);
        mod.log("compass test: done (" + rewritten + " of the navigation's own frames carried the test's values)");
        toast(context, "Compass test done: which steps moved the compass in parts 1 and 2?");
    }

    static void step(ModContext mod, Context context, Cluster cluster, String part, float turn, float sub, long ms)
            throws InterruptedException {
        turnDeg = turn;
        subDeg = sub;
        OURS.set(Boolean.TRUE);
        try {
            cluster.tbtInfo(TYPE_COMPASS, 0, turn, 0f, 0, 0, 0, 0, -1);
            cluster.tbtSubInfo(0f, -3, UNIT_NONE, -1, -1, -1, -1, sub, 0, -1);
        } finally {
            OURS.remove();
        }
        String what = "Compass test " + part + ": turn " + fmt(turn) + ", sub " + fmt(sub);
        mod.log(what);
        toast(context, what);
        Thread.sleep(ms);
    }

    static String fmt(float d) {
        return d == (int) d ? String.valueOf((int) d) : String.valueOf(d);
    }

    /** the navigation's own last compass frames again (it sends one only when its heading moves) */
    static void restore(ModContext mod) {
        try {
            if (turnMethod != null && turnArgs != null) turnMethod.invoke(turnThis, turnArgs);
            if (subMethod != null && subArgs != null) subMethod.invoke(subThis, subArgs);
            mod.log("compass test: the navigation's own compass put back"
                    + (turnArgs == null ? " (it had sent no compass frame; it sends one when the heading moves)" : ""));
        } catch (Throwable t) {
            mod.error("compass test: putting the navigation's compass back", t);
        }
    }

    static void toast(Context c, String text) {
        try {
            c.sendBroadcast(new Intent("com.hkmc.intent.action.TOAST").putExtra("com.hkmc.intent.extra.TOAST_MESSAGE", text)
                    .putExtra("com.hkmc.intent.extra.TOAST_POPUPSHOWING", true));
        } catch (Throwable t) {
            // a toast is a convenience
        }
    }
}
