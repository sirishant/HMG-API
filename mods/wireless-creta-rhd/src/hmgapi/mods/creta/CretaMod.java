package hmgapi.mods.creta;

import java.lang.reflect.Method;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;

import hmgapi.hook.Cluster;
import hmgapi.hook.LoadedApp;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;
import hmgapi.hook.ModEntry;
import hmgapi.hook.Points;
import hmgapi.mods.wireless.api.TurnDisplay;

/**
 * Registers the Creta Electric's cluster display with the Wireless mod, in Android
 * Auto's app and in DiPO for CarPlay, and gives Android Auto the car's compass (AaCompass). CRETA-SPECIFIC: mod.json's "system" keeps this mod off every other car.
 */
public final class CretaMod extends ModEntry {
    static final String GPM = "com.google.android.projection.sink";
    static final String DIPO = "com.daudio.app.dipo";
    static final String WIRELESS = "wireless-carplay-aa";
    static final String NAVIGATION = "com.mnsoft.navi";
    static final String TRAP_POINT = "framework.navigation_cluster.update_tbt_trap_info";
    /** the trap frame as one object, which the car's navigation sends (it has a few more fields) */
    static final String TRAP_NEW_POINT = "framework.navigation_cluster.update_tbt_trap_info_new";
    /** the car navigation's latest trap frame, from its process to Android Auto's */
    static final String ACTION_NAVI_TRAP = "hmgapi.creta.NAVI_TRAP";
    /** the car navigation's turn frame: its compass is held back while our arrival screen shows */
    static final String TBT_POINT = "framework.navigation_cluster.update_tbt_info";
    /** from Android Auto's app (or DiPO) to the car navigation: hold its compass for "ms" (0: no longer) */
    static final String ACTION_ARRIVAL_HOLD = "hmgapi.creta.ARRIVAL_HOLD";
    static final long ARRIVAL_HOLD_MAX_MS = 10000;
    /** the car's speed: the telematics CAN service, as HMG-API's vehicle service reads it */
    static final String HCAN_JAR = "/system/framework/com.hkmc.ext.hcan.jar";
    static final long SPEED_RETRY_MS = 30000;
    static final int[] TRAP_CLEAR = CretaRhd.TRAP_CLEAR;

    @Override
    public void appLoaded(final ModContext mod, LoadedApp app) {
        if (NAVIGATION.equals(app.packageName)) {
            shareNaviTrap(mod, app);
            return;
        }
        if (!GPM.equals(app.packageName) && !DIPO.equals(app.packageName)) return;
        if (GPM.equals(app.packageName)) aaCompass(mod, app);
        Object r = mod.use(WIRELESS, "turn_display");
        if (!(r instanceof TurnDisplay.Registry)) {
            mod.log("the Wireless mod has no turn display here, nothing to do");
            return;
        }
        ((TurnDisplay.Registry) r).set(new TurnDisplay.Factory() {
            @Override
            public TurnDisplay create(Context context, Cluster cluster, Handler handler) {
                mod.log("Creta cluster display for this connection");
                CretaRhd d = new CretaRhd(context, cluster, handler, carSide(mod, context));
                display = d;
                return d;
            }
        });
    }

    /** this process's display for the current connection (one at a time), for its end */
    private static volatile CretaRhd display;

    /** Turned off while apps run: the distance beside the lanes goes (the display's other frames are the Wireless mod's to clear). */
    @Override
    public void onEnabled(ModContext mod, boolean enabled) {
        CretaRhd d = display;
        if (!enabled && d != null) d.ended();
    }

    /** the car's heading, whole degrees clockwise from north, about once a second (also parked) */
    static final String NAVI_GPS_ACTION = "com.hkmc.telematics.gis.action.NAVI_GPS_CHANGED";
    static final String NAVI_HEADING_EXTRA = "com.hkmc.telematics.gis.extra.HEADING";
    /** the same broadcast's fix type and HDOP (ints), for the log */
    static final String NAVI_TYPE_EXTRA = "com.hkmc.telematics.gis.extra.TYPE";
    static final String NAVI_HDOP_EXTRA = "com.hkmc.telematics.gis.extra.HDOP";
    private static AaCompass.Coordinator compass;
    private static boolean compassListening;

    /**
     * Android Auto's car compass (AaCompass, after lemoyneiv's 5997f7e): the sensor itself is
     * offered by HMG-API from mod.json "projection"; here the car's heading is kept, and once
     * SensorSource.init has registered, it goes to that session's sensor service until the
     * session ends. Observe hooks only: nothing here can change how a session starts.
     */
    private static synchronized void aaCompass(final ModContext mod, final LoadedApp app) {
        if (compass != null) return;
        final AaCompass.Coordinator c = new AaCompass.Coordinator(new AaCompass.Log() {
            @Override
            public void log(String line) {
                mod.log(line);
            }

            @Override
            public void error(String what, Throwable t) {
                mod.error(what, t);
            }
        });
        final Speed speed = new Speed(mod, "Android Auto compass");
        c.setSpeed(new AaCompass.Speed() {
            @Override
            public float kmh() {
                return speed.read();
            }
        });
        compass = c;
        if (GPM.equals(app.processName)) listenHeading(mod, app.context);
        mod.hook(app.classLoader, "gpm.sensor_source.init", new MethodHook() {
            @Override
            protected void afterHookedMethod(Param p) {
                if (!Boolean.TRUE.equals(p.getResult()) || p.thisObject == null) return;
                try {
                    listenHeading(mod, app.context);
                    final Object source = p.thisObject;
                    final Method report = reportCompass(source);
                    c.start(new AaCompass.Sink() {
                        @Override
                        public int send(int bearingE6) throws Exception {
                            Object rc = report.invoke(source, bearingE6, false, 0, false, 0);
                            return rc instanceof Integer ? (Integer) rc : 0;
                        }
                    });
                } catch (Throwable t) {
                    mod.error("Android Auto compass: not started for this session", t);
                }
            }
        });
        MethodHook ended = new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                c.stop();
                CretaRhd d = display;
                display = null;
                if (d != null) d.ended();   // the distance beside the lanes, if the guidance end didn't clear it
            }
        };
        mod.hook(app.classLoader, "gpm.receiver.destroy", ended);
        mod.hook(app.classLoader, "gpm.receiver_service.disconnected", ended);
        mod.log("Android Auto compass: the car's heading for Android Auto in " + app.processName);
    }

    /** once per process: the car's heading as it comes */
    private static synchronized void listenHeading(final ModContext mod, Context context) {
        if (compassListening || context == null || compass == null) return;
        try {
            final AaCompass.Coordinator c = compass;
            Context ctx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            ctx.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context x, Intent i) {
                    float b = AaCompass.bearingOf(i.getIntExtra(NAVI_HEADING_EXTRA, -1));
                    if (!Float.isNaN(b)) c.onHeading(b, i.getIntExtra(NAVI_TYPE_EXTRA, -1), i.getIntExtra(NAVI_HDOP_EXTRA, -1));
                }
            }, new IntentFilter(NAVI_GPS_ACTION));
            compassListening = true;
        } catch (Throwable t) {
            mod.error("Android Auto compass: the car's heading", t);
        }
    }

    /** SensorSource.nativeReportCompassData(int, boolean, int, boolean, int) (upstream's lookup) */
    static Method reportCompass(Object source) throws NoSuchMethodException {
        for (Class<?> k = source.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod("nativeReportCompassData", int.class, boolean.class, int.class, boolean.class, int.class);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException e) {
                // its superclass
            }
        }
        throw new NoSuchMethodException("SensorSource.nativeReportCompassData(IZIZI)I");
    }

    /**
     * In the car navigation: every trap frame it sends (speed limit, cameras, tolls) also
     * goes to Android Auto's app, so the bar's frames carry them instead of clearing them.
     */
    private static void shareNaviTrap(final ModContext mod, final LoadedApp app) {
        mod.hook(null, TRAP_POINT, new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                try {
                    if (p.args == null || p.args.length != TRAP_CLEAR.length) return;
                    int[] f = new int[TRAP_CLEAR.length];
                    for (int i = 0; i < f.length; i++) f[i] = (Integer) p.args[i];
                    app.context.sendBroadcast(new Intent(ACTION_NAVI_TRAP).setPackage(GPM).putExtra("trap", f));
                    app.context.sendBroadcast(new Intent(ACTION_NAVI_TRAP).setPackage(DIPO).putExtra("trap", f));
                } catch (Throwable t) {
                    mod.error("navigation trap frame", t);
                }
            }
        });
        mod.hook(null, TRAP_NEW_POINT, new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                try {
                    if (!(p.args[0] instanceof Parcelable)) return;
                    Parcelable f = (Parcelable) p.args[0];
                    app.context.sendBroadcast(new Intent(ACTION_NAVI_TRAP).setPackage(GPM).putExtra("trap_info", f));
                    app.context.sendBroadcast(new Intent(ACTION_NAVI_TRAP).setPackage(DIPO).putExtra("trap_info", f));
                } catch (Throwable t) {
                    mod.error("navigation trap frame", t);
                }
            }
        });
        mod.hook(null, TBT_POINT, new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                try {
                    if (!holdListening) listenHold(mod, app.context);
                    long until = holdUntil;
                    if (until != 0 && CretaRhd.holdCompass(p.args, SystemClock.elapsedRealtime(), until) && !holdLogged) {
                        holdLogged = true;
                        mod.log("Creta cluster display: the car navigation's compass kept off the arrival screen");
                    }
                } catch (Throwable t) {
                    mod.error("navigation compass during the arrival screen", t);
                }
            }
        });
        listenHold(mod, app.context);
        mod.log("Creta: the navigation's speed limit and cameras go along with the bar");
    }

    /** until when (elapsedRealtime) the car navigation's compass gives way to our arrival screen; 0: not */
    static volatile long holdUntil;
    private static volatile boolean holdLogged;
    private static volatile boolean holdListening;

    /** once per navigation process: the arrival screen's hold, from Android Auto's app or DiPO */
    private static synchronized void listenHold(final ModContext mod, Context context) {
        if (holdListening || context == null) return;
        try {
            Context c = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            c.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context x, Intent i) {
                    long ms = Math.min(ARRIVAL_HOLD_MAX_MS, i.getLongExtra("ms", 0L));
                    long n = SystemClock.elapsedRealtime();
                    if (ms <= 0) {
                        holdUntil = 0;
                    } else {
                        if (holdUntil == 0 || n >= holdUntil) holdLogged = false;
                        holdUntil = n + ms;
                    }
                }
            }, new IntentFilter(ACTION_ARRIVAL_HOLD));
            holdListening = true;
        } catch (Throwable t) {
            mod.error("arrival screen hold", t);
        }
    }

    static volatile int[] naviTrap;
    /** the navigation's latest trap frame as an object, when that's the call it used last */
    static volatile Object naviTrapInfo;
    private static boolean listening;

    /** once per process: the navigation's frames as they come */
    private static synchronized void listenNaviTrap(ModContext mod, Context context) {
        if (listening) return;
        try {
            Context c = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            c.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context x, Intent i) {
                    int[] f = i.getIntArrayExtra("trap");
                    if (f != null && f.length == TRAP_CLEAR.length) {
                        naviTrap = f;
                        naviTrapInfo = null;
                    }
                    Parcelable o = i.getParcelableExtra("trap_info");
                    if (o != null) naviTrapInfo = o;
                }
            }, new IntentFilter(ACTION_NAVI_TRAP));
            listening = true;
        } catch (Throwable t) {
            mod.error("navigation trap frames", t);
        }
    }

    /** a copy of the navigation's trap object with our bar level (the original stays as it was) */
    static Object withBar(Object info, int level) throws Exception {
        Parcel p = Parcel.obtain();
        try {
            ((Parcelable) info).writeToParcel(p, 0);
            p.setDataPosition(0);
            Object copy = info.getClass().getConstructor(Parcel.class).newInstance(p);
            copy.getClass().getField("barGraphLevel").setInt(copy, level);
            return copy;
        } finally {
            p.recycle();
        }
    }

    /**
     * The car's side of the display. The bar moves with the trap frame: the navigation's latest
     * frame (or stock GPM's clear before it sent one) with the level in place. HMG-API's Cluster
     * has no call for it, so it goes to the car's own NavigationCluster. The speed is the car's
     * (telematics CAN service, km/h), read through the hook map's points as HMG-API's vehicle
     * service does; the EV routing mod's GPM code reads the same service from this app. The
     * arrival screen's hold goes to the car navigation.
     */
    private static CretaRhd.CarSide carSide(final ModContext mod, final Context context) {
        Method m = null;
        Object nc = null;
        try {
            nc = Points.newInstance(null, "framework.navigation_cluster.new", context);
            Class<?>[] ints = new Class<?>[17];
            java.util.Arrays.fill(ints, int.class);
            m = nc.getClass().getMethod("updateTBTTrapInfo", ints);
        } catch (Throwable t) {
            mod.error("no trap frame, the bar won't move", t);
        }
        Method mNew = null;
        try {
            if (nc != null) {
                for (Method x : nc.getClass().getMethods()) {
                    if ("updateTBTTrapInfoNew".equals(x.getName()) && x.getParameterTypes().length == 1) mNew = x;
                }
            }
        } catch (Throwable t) {
            mod.error("no object trap frame", t);
        }
        Method mRemain = null;
        try {
            if (nc != null) mRemain = nc.getClass().getMethod("updateRemainDis", int.class, int.class, int.class, int.class);
        } catch (Throwable t) {
            mod.error("no remaining distance call, no distance beside the lanes", t);
        }
        final Method methodRemain = mRemain;
        final Method method = m, methodNew = mNew;
        final Object cluster = nc;
        listenNaviTrap(mod, context);
        final Speed speed = new Speed(mod, "Creta cluster display");
        return new CretaRhd.CarSide() {
            @Override
            public void bar(int level) {
                if (method == null) return;
                try {
                    Object info = naviTrapInfo;
                    if (info != null && methodNew != null) {
                        methodNew.invoke(cluster, withBar(info, level));
                        return;
                    }
                    int[] f = CretaRhd.trapWith(naviTrap, level);
                    Object[] args = new Object[f.length];
                    for (int i = 0; i < f.length; i++) args[i] = f[i];
                    method.invoke(cluster, args);
                } catch (Throwable t) {
                    mod.error("trap frame", t);
                }
            }

            @Override
            public float speedKmh() {
                return speed.read();
            }

            @Override
            public void arrivalHold(long ms) {
                try {
                    context.sendBroadcast(new Intent(ACTION_ARRIVAL_HOLD).setPackage(NAVIGATION).putExtra("ms", ms));
                } catch (Throwable t) {
                    mod.error("arrival screen hold", t);
                }
            }

            @Override
            public void remainDis(int distance, int unit, int decimal, int junction) {
                if (methodRemain == null) return;
                if (distance != CretaRhd.REMAIN_CLEAR && !mod.enabled()) return;   // turned off: clears only
                try {
                    methodRemain.invoke(cluster, distance, unit, decimal, junction);
                } catch (Throwable t) {
                    if (!remainFailed) mod.error("distance beside the lanes", t);
                    remainFailed = true;
                }
            }

            private boolean remainFailed;

            @Override
            public void log(String line) {
                mod.log(line);
            }
        };
    }

    /** The car's speed in km/h (getCarSpeed(0)), NaN when the service can't be had; tried again every 30 s. */
    static final class Speed {
        private final ModContext mod;
        /** whose speed it is, for the log */
        private final String who;
        private Object service;
        private ClassLoader hcan;
        private long retryAt;
        private boolean told;

        Speed(ModContext mod, String who) {
            this.mod = mod;
            this.who = who;
        }

        float read() {
            long n = SystemClock.elapsedRealtime();
            try {
                if (service == null) {
                    if (n < retryAt) return Float.NaN;
                    if (hcan == null) hcan = new dalvik.system.PathClassLoader(HCAN_JAR, CretaMod.class.getClassLoader());
                    String name = (String) Points.get(hcan, "framework.hscan_adapter.service_name", null);
                    Object b = Points.call(null, "framework.service_manager.get_service", null, name);
                    if (b != null) service = Points.call(hcan, "framework.hscan_service_stub.as_interface", null, b);
                    if (service == null) {
                        retryAt = n + SPEED_RETRY_MS;
                        if (!told) mod.log(who + ": no telematics CAN service for the speed yet");
                        told = true;
                        return Float.NaN;
                    }
                }
                Object v = Points.call(service.getClass().getClassLoader(), "framework.hscan_service.car_speed", service, (byte) 0);
                return v instanceof Number ? ((Number) v).floatValue() : Float.NaN;
            } catch (Throwable t) {
                service = null;
                retryAt = n + SPEED_RETRY_MS;
                if (!told) mod.error(who + ": car speed", t);
                told = true;
                return Float.NaN;
            }
        }
    }
}
