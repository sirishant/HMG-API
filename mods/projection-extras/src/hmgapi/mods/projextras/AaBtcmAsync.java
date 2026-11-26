package hmgapi.mods.projextras;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import hmgapi.hook.Hooks;
import hmgapi.hook.LoadedApp;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;

/**
 * Android Auto's Bluetooth pairing request no longer holds up the session.
 *
 * About 2 minutes into each wireless session the phone sends Android Auto's routine Bluetooth
 * pairing request. Stock GPM answers it on the session's reader thread (the one that also reads
 * the phone's ping replies, audio and video): BluetoothEndpoint.onPairingRequest, then
 * GalReceiverService.pairingRequestFromBluetoothExplorer, then the Bluetooth helper's
 * IbtcmSetupConnectivityConnectionStatus(1, true, 0), a synchronous binder call into the car's
 * Bluetooth manager (BTCM, com.android.bluetooth). When BTCM is busy paging absent phones, that
 * call took 5.7 to 12.5 s on 26 Nov; the ping reply sat unread and GPM's own 3 s ping timer ended
 * the session. The call is void and nothing in GPM reads anything back from it: the "delayed
 * pairing" answer GPM sends 1 s later is a fixed message, and BTCM's own answer comes later as a
 * broadcast. At the session's end GPM makes the same call with false from its main thread, which
 * then waited for the stuck true call as well.
 *
 * So, in GPM's process only: each call goes to one FIFO thread (true then false stay in order)
 * and GPM's thread goes on at once. A line in the log when a call takes 1 s or more, and when a
 * new session starts while one is still running.
 *
 * HMG-API has no hook point for the framework method and no public way to call a hooked method's
 * original, so it's hooked by name (as ev-routing-creta does) and the worker calls it through
 * reflection, which comes back through this hook: on the worker the hook lets it through.
 */
final class AaBtcmAsync {
    static final String MANAGER = "com.broadcom.bt.hfdevice.hfbtcm.HfDeviceBTCMManager";
    static final String METHOD = "IbtcmSetupConnectivityConnectionStatus";

    private static volatile BtcmQueue queue;

    private AaBtcmAsync() {}

    static void gpm(final ModContext mod, LoadedApp app) {
        if (!AaKeys.GPM.equals(app.processName)) return;
        final HandlerThread thread = new HandlerThread("hmgapi-aa-btcm");
        try {
            final Method real = Hooks.findMethodExact(Hooks.findClass(MANAGER, app.classLoader), METHOD,
                    int.class, boolean.class, int.class);
            if (real.getReturnType() != void.class) throw new IllegalStateException(METHOD + " isn't void here");
            thread.start();
            final Handler h = new Handler(thread.getLooper());
            final BtcmQueue q = new BtcmQueue(new BtcmQueue.Worker() {
                @Override
                public boolean post(Runnable r) {
                    return h.post(r);
                }

                @Override
                public boolean onWorker() {
                    return Thread.currentThread() == thread;
                }
            }, new BtcmQueue.Call() {
                @Override
                public void run(Object self, Object[] args) throws Throwable {
                    try {
                        real.invoke(self, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
            }, new BtcmQueue.Out() {
                @Override
                public long now() {
                    return SystemClock.elapsedRealtime();
                }

                @Override
                public void log(String line) {
                    mod.log(line);
                }

                @Override
                public void error(String what, Throwable t) {
                    mod.error(what, t);
                }
            });
            queue = q;
            Hooks.findAndHookMethod(real.getDeclaringClass(), METHOD, int.class, boolean.class, int.class, new MethodHook() {
                @Override
                protected void beforeHookedMethod(Param p) {
                    if (!mod.enabled()) return;   // the mod turned off: stock
                    if (q.offer(p.thisObject, p.args)) p.setResult(null);
                }
            });
        } catch (Throwable t) {
            queue = null;
            thread.quit();
            mod.error("Android Auto: Bluetooth manager's connectivity status stays on GPM's thread", t);
            return;
        }
        mod.log("Android Auto: the Bluetooth manager's connectivity status runs on its own thread (GPM doesn't wait for it)");
    }

    /** a new Android Auto session (AaKeys: GPM sets up the session's sensors) */
    static void sessionStarted(ModContext mod) {
        BtcmQueue q = queue;
        if (q == null) return;
        String line = q.sessionStarted();
        if (line != null) mod.log(line);
    }
}
