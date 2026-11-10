package hmgapi.mods.belttest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;
import hmgapi.hook.ModEntry;

/**
 * One-off test: which of the car's values follow the seat belts on the Creta?
 *
 * HMG-API 1.0.12 reads the belts from the telematics CAN service (tm_hscan_service): the
 * front passenger's getAsstStBltSwSta (0 unless the service sees the ignition: its body CAN
 * getIGNStatus or getIGN3Status) and the rear getRr*StBltSwSta (straight from the signal store
 * mCanCsm, get_Warn_*StBltSwSta). In every drive log so far every belt read 0, also with a
 * rear passenger buckled. The "Warn_" names suggest a warning message that may only carry
 * them while the cluster's belt reminder is on (a guess).
 *
 * Reads only, in system_server: the service's belt getters and both ignition flags, and the
 * store's no-argument get/is methods about belts, seats, occupants or the passenger, every
 * 0.5 s from 60 s after the car's automotive services load, for 30 minutes; a line whenever
 * a value changes (HMG-API tag, the drive log). Nothing is set or sent.
 */
public final class BeltTest extends ModEntry {
    static final String SERVICE = "tm_hscan_service";
    static final Pattern WANTED = Pattern.compile("(?i).*(blt|belt|occup|seat|pass|asst|ods|psng).*");
    static final String[] SERVICE_GETTERS = { "getDrvStBltSwSta", "getAsstStBltSwSta", "getRrLfgStBltSwSta",
        "getRrCtrStBltSwSta", "getRrRtStBltSwSta" };
    static final long FIRST_MS = 60000, EVERY_MS = 500, RUN_MS = 30 * 60000L;

    private static boolean sStarted;

    @Override
    public void zygoteInit(final ModContext mod) {
        mod.hook(null, "framework.hkmc_loader.automotive_service", new MethodHook() {
            @Override
            protected void afterHookedMethod(Param p) {
                if (sStarted || android.os.Process.myUid() != 1000) return;
                sStarted = true;
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        loop(mod);
                    }
                }, "hmgapi-belt-test");
                t.setDaemon(true);
                t.start();
            }
        });
    }

    static void loop(ModContext mod) {
        sleep(FIRST_MS);
        Object svc = null, csm = null;
        List<Method> store = new ArrayList<Method>();
        String last = null;
        long start = System.currentTimeMillis();
        int tries = 0;
        while (System.currentTimeMillis() - start < RUN_MS) {
            try {
                if (svc == null) {
                    svc = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
                    if (svc == null) {
                        if (tries++ % 20 == 0) mod.log("belts: " + SERVICE + " not registered yet");
                        sleep(5000);
                        continue;
                    }
                    csm = field(svc, "mCanCsm");
                    if (csm != null) {
                        for (Method m : csm.getClass().getMethods()) {
                            if (m.getParameterTypes().length == 0 && !Modifier.isStatic(m.getModifiers())
                                && (m.getName().startsWith("get") || m.getName().startsWith("is"))
                                && WANTED.matcher(m.getName()).matches()) store.add(m);
                        }
                        mod.log("belts: signal store " + csm.getClass().getName() + ", " + store.size() + " getters: " + names(store));
                    } else {
                        mod.log("belts: no signal store (mCanCsm) in the service");
                    }
                    mod.log("belts: watching for 30 minutes; buckle and unbuckle each seat, 10 s apart");
                }
                StringBuilder b = new StringBuilder();
                b.append("ign=").append(ign(svc, "getBodyCanApi", "getIGNStatus"))
                 .append(" ign3=").append(ign(svc, "getDrivingInfoMgr", "getIGN3Status"));
                for (String g : SERVICE_GETTERS) b.append(' ').append(g).append('=').append(call(svc, g));
                for (Method m : store) b.append(' ').append(m.getName()).append('=').append(invoke(m, csm));
                String now = b.toString();
                if (!now.equals(last)) {
                    mod.log("belts: " + now);
                    last = now;
                }
            } catch (Throwable e) {
                if (tries++ % 20 == 0) mod.error("belt test", e);
            }
            sleep(EVERY_MS);
        }
        mod.log("belts: 30 minutes up, stopped");
    }

    /** one of the service's own ignition flags: getter of a helper object, then its flag */
    static String ign(Object svc, String helper, String flag) {
        try {
            Object h = svc.getClass().getMethod(helper).invoke(svc);
            return String.valueOf(h.getClass().getMethod(flag).invoke(h));
        } catch (Throwable e) {
            return "?";
        }
    }

    static String call(Object o, String name) {
        try {
            return String.valueOf(o.getClass().getMethod(name).invoke(o));
        } catch (NoSuchMethodException e) {
            return "none";
        } catch (Throwable e) {
            return "!" + root(e).getClass().getSimpleName();
        }
    }

    static String invoke(Method m, Object o) {
        try {
            return String.valueOf(m.invoke(o));
        } catch (Throwable e) {
            return "!" + root(e).getClass().getSimpleName();
        }
    }

    static Object field(Object o, String name) throws IllegalAccessException {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException e) {
                // the superclass, then
            }
        }
        return null;
    }

    static String names(List<Method> ms) {
        StringBuilder b = new StringBuilder();
        for (Method m : ms) b.append(b.length() == 0 ? "" : ",").append(m.getName());
        return b.toString();
    }

    static Throwable root(Throwable e) {
        while (e.getCause() != null && e.getCause() != e) e = e.getCause();
        return e;
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            // go on
        }
    }
}
