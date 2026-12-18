package hmgapi.hook;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.NinePatch;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.NinePatchDrawable;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import hmgapi.engine.CameraPaint;
import hmgapi.engine.CameraThemePolicy;
import hmgapi.engine.Json;

/**
 * HMG-API core-owned passive camera UI theming inside com.hkmc.system.app.rearcamera.
 *
 * Runs with Bridge.modsOff = true so no mod code or mod hooks ever load in the camera
 * process. Replaces only strict allowlisted UI drawables (controls, icons, arrows,
 * settings, sliders) and optionally repaints white stock car renders asynchronously via
 * CameraPaint. EarlyCam, hardware video, PgsService/guide lines, warnings (RCTA, RCCA,
 * door, PAS/PDW, RSPA, camera errors) and input handling remain 100% stock.
 *
 * Fails closed whenever root-published state.json is missing, unreadable, malformed,
 * in Safe Mode, or lacks an active camera_theme entry.
 */
final class CameraTheme {
    private static final String PACKAGE = "com.hkmc.system.app.rearcamera";
    private static final String SKIP = "";
    private static final int MAX_CACHE_ENTRIES = 96;
    private static final long MAX_CACHE_BYTES = 8L * 1024L * 1024L;
    private static final long STATE_POLL_MS = 500L;
    private static final int MAX_FAILURES = 3;
    private static final String[] EXTS = { ".9.png", ".png", ".webp" };

    /** Priority controls pre-warmed off the UI thread right after camera process bind. */
    private static final String[] PREWARM_ENTRIES = {
        "cam_bg_basic", "cam_bg_view_button", "cam_btn_view_sel",
        "cam_ico_off_nor", "cam_ico_off_dis", "cam_ico_on_nor", "cam_ico_on_dis",
        "cam_ico_home_n", "cam_ico_home_d",
        "cam_ico_set_n", "cam_ico_set_s", "cam_ico_set_d",
        "cam_ico_3d_view_n", "cam_ico_3d_view_s", "cam_ico_3d_view_d",
        "cam_ico_rear_01_n", "cam_ico_rear_01_s", "cam_ico_rear_01_d",
        "cam_ico_rear_02_n", "cam_ico_rear_02_s", "cam_ico_rear_02_d",
        "cam_ico_rear_03_n", "cam_ico_rear_03_s", "cam_ico_rear_03_d",
        "cam_ico_rear_ass_n", "cam_ico_rear_ass_s", "cam_ico_rear_ass_d",
        "cam_ico_rear_ass_top_n", "cam_ico_rear_ass_top_s", "cam_ico_rear_ass_top_d",
        "cam_ico_front_01_n", "cam_ico_front_01_s", "cam_ico_front_01_d",
        "cam_ico_front_02_n", "cam_ico_front_02_s", "cam_ico_front_02_d",
        "cam_ico_front_03_n", "cam_ico_front_03_s", "cam_ico_front_03_d",
        "cam_btn_back_n", "cam_btn_back_p", "cam_btn_back_d",
        "cam_btn_zoom_in_nor", "cam_btn_zoom_in_push", "cam_btn_zoom_out_nor", "cam_btn_zoom_out_push"
    };

    private static final ThreadLocal<Boolean> IN_HOOK = new ThreadLocal<Boolean>();

    private static final class Cached {
        final Drawable.ConstantState state; // null = negative cache (absent or unpaintable)
        final long bytes;

        Cached(Drawable.ConstantState state, long bytes) {
            this.state = state;
            this.bytes = bytes;
        }
    }

    private static final Cached MISS = new Cached(null, 0);

    private final Context appContext;
    private final File stateFile;
    private final File modsRoot;
    private volatile CameraThemePolicy.Spec spec;
    private volatile File themeDir;
    private volatile String themeCanonicalBase;
    private volatile boolean active;
    private volatile int activePaint;
    private volatile boolean tripped;
    private boolean stateEnabled;
    private int failures;
    private long lastStateCheckMs = -STATE_POLL_MS;
    private long stateMtime = -1, stateLen = -1;
    private long paintMtime = -1, paintLen = -1;
    private String paintFileValue;

    /** Resource-name cache strictly scoped per owning Resources instance to prevent cross-package ID collisions. */
    private final WeakHashMap<Resources, Map<Integer, String>> idNamesByRes =
            new WeakHashMap<Resources, Map<Integer, String>>();
    private final LinkedHashMap<String, Cached> cache = new LinkedHashMap<String, Cached>(64, 0.75f, true);
    private long cacheBytes;

    /** Single low-priority background worker for async asset pre-warming and non-blocking car repainting. */
    private final ThreadPoolExecutor worker;
    private final Set<String> paintInFlight = new HashSet<String>();

    CameraTheme(Context appContext, CameraThemePolicy.Spec initialSpec, File stateFile, File modsRoot) {
        this.appContext = appContext;
        this.stateFile = stateFile;
        this.modsRoot = modsRoot;
        this.worker = new ThreadPoolExecutor(
                0, 1, 15L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(16),
                new ThreadFactory() {
                    @Override
                    public Thread newThread(final Runnable r) {
                        Thread th = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                                } catch (Throwable ignored) {}
                                r.run();
                            }
                        }, "hmgapi-camtheme");
                        th.setDaemon(true);
                        return th;
                    }
                },
                new ThreadPoolExecutor.DiscardPolicy());
        applySpec(initialSpec);
    }

    /** Installs core-owned Resources drawable hooks in com.hkmc.system.app.rearcamera only. */
    static boolean install(LoadedApp app) {
        if (app == null || app.context == null) return false;
        if (!CameraResources.matchesProcess(Bridge.modsOff, app.packageName, app.processName, app.context.getPackageName())) {
            return false;
        }
        CameraThemePolicy.Spec bootSpec = Mods.cameraTheme;
        if (bootSpec == null && !Live.STATE.isFile()) return false;
        CameraTheme theme = new CameraTheme(app.context, bootSpec, Live.STATE, Mods.MODS);
        theme.refreshState(true);
        if (!theme.active || theme.spec == null) return false;
        Method target = findLoadDrawable();
        if (target == null) {
            HmgApi.i("camera theme: Resources.loadDrawable not found; stock UI unchanged");
            return false;
        }
        final CameraTheme t = theme;
        Bridge.hookMethod(target, new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param param) {
                if (t.tripped || Boolean.TRUE.equals(IN_HOOK.get())) return;
                IN_HOOK.set(Boolean.TRUE);
                try {
                    TypedValue tv = param.args[0] instanceof TypedValue ? (TypedValue) param.args[0] : null;
                    int id = param.args[1] instanceof Integer ? ((Integer) param.args[1]).intValue() : 0;
                    Drawable d = t.resolve((Resources) param.thisObject, tv, id);
                    if (d != null) param.setResult(d);
                } catch (Throwable err) {
                    t.recordFailure("before", err);
                } finally {
                    IN_HOOK.remove();
                }
            }

            @Override
            protected void afterHookedMethod(Param param) {
                if (t.tripped || param.hasThrowable() || Boolean.TRUE.equals(IN_HOOK.get())) return;
                Object resObj = param.getResult();
                if (!(resObj instanceof BitmapDrawable)) return;
                IN_HOOK.set(Boolean.TRUE);
                try {
                    TypedValue tv = param.args[0] instanceof TypedValue ? (TypedValue) param.args[0] : null;
                    int id = param.args[1] instanceof Integer ? ((Integer) param.args[1]).intValue() : 0;
                    Drawable painted = t.maybePaint((Resources) param.thisObject, tv, id, (BitmapDrawable) resObj);
                    if (painted != null) param.setResult(painted);
                } catch (Throwable err) {
                    t.recordFailure("after", err);
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
        theme.prewarmAsync(app.context.getResources());
        HmgApi.i("camera theme: active for mod " + theme.spec.mod + " (allowlisted UI drawables only; preview, warnings and input stock)");
        return true;
    }

    /** Pre-decodes priority rail/control assets off the UI thread so first camera open hits memory cache. */
    void prewarmAsync(final Resources res) {
        if (res == null || tripped || !active || themeDir == null) return;
        final boolean night = isNight(res);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                for (String entry : PREWARM_ENTRIES) {
                    if (tripped || !active) return;
                    String key = (night ? "n:" : "d:") + entry;
                    if (cacheGet(key) != null) continue;
                    Cached loaded = loadAssetDrawable(res, entry, night);
                    cachePut(key, loaded);
                }
            }
        });
    }

    private static Method findLoadDrawable() {
        try {
            Method m = Resources.class.getDeclaredMethod("loadDrawable", TypedValue.class, int.class);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private void applySpec(CameraThemePolicy.Spec next) {
        if (sameSpec(spec, next)) return;
        spec = next;
        clearCache();
        themeDir = null;
        themeCanonicalBase = null;
        if (next != null && next.dir != null && modsRoot != null) {
            try {
                File modDir = new File(modsRoot, next.mod);
                File d = new File(modDir, next.dir);
                String modBase = modDir.getCanonicalPath() + File.separator;
                String dirCanon = d.getCanonicalPath();
                if (d.isDirectory() && (dirCanon + File.separator).startsWith(modBase)) {
                    themeDir = d;
                    themeCanonicalBase = dirCanon + File.separator;
                }
            } catch (IOException ignored) {
                themeDir = null;
                themeCanonicalBase = null;
            }
        }
    }

    private static boolean sameSpec(CameraThemePolicy.Spec a, CameraThemePolicy.Spec b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return eq(a.mod, b.mod) && eq(a.dir, b.dir) && eq(a.switchSetting, b.switchSetting)
                && eq(a.paintSetting, b.paintSetting) && eq(a.paintFile, b.paintFile)
                && a.defaultPaint == b.defaultPaint;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /**
     * Refreshes Safe Mode, mod enablement, switch_setting and paint selection (throttled).
     * Always fails closed whenever root-published state.json is missing, unreadable, malformed,
     * in Safe Mode, or lacks an active camera_theme authorization.
     */
    @SuppressWarnings("unchecked")
    void refreshState(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastStateCheckMs < STATE_POLL_MS) return;
        lastStateCheckMs = now;

        if (stateFile == null || !stateFile.isFile()) {
            stateMtime = -1;
            stateLen = -1;
            stateEnabled = false;
            active = false;
            activePaint = 0;
            return;
        }

        long mt = stateFile.lastModified(), ln = stateFile.length();
        if (force || mt != stateMtime || ln != stateLen) {
            stateMtime = mt;
            stateLen = ln;
            try {
                Map<String, Object> state = Json.object(readSmallText(stateFile));
                if (state == null || Boolean.TRUE.equals(state.get("safe"))) {
                    stateEnabled = false;
                    active = false;
                    activePaint = 0;
                    return;
                }
                Object ct = state.get("camera_theme");
                if (ct instanceof Map) {
                    Map<String, Object> m = (Map<String, Object>) ct;
                    String modId = m.get("mod") instanceof String ? (String) m.get("mod") : null;
                    Map<String, Object> fakeMod = new HashMap<String, Object>();
                    fakeMod.put("camera_theme", m);
                    CameraThemePolicy.Spec parsed = CameraThemePolicy.parse(modId, fakeMod);
                    applySpec(parsed);
                    stateEnabled = parsed != null;
                } else {
                    stateEnabled = false;
                }
            } catch (Throwable ignored) {
                // Fail closed on any unreadable or malformed state.json.
                stateEnabled = false;
                active = false;
                activePaint = 0;
                return;
            }
        }

        CameraThemePolicy.Spec cur = spec;
        if (!stateEnabled || cur == null) {
            active = false;
            activePaint = 0;
            return;
        }
        if (cur.switchSetting != null) {
            try {
                ContentResolver cr = appContext == null ? null : appContext.getContentResolver();
                if (cr == null) {
                    active = false;
                    activePaint = 0;
                    return;
                }
                String v = Settings.Global.getString(cr, cur.switchSetting);
                if ("0".equals(v)) {
                    active = false;
                    activePaint = 0;
                    return;
                }
            } catch (Throwable ignored) {
                // Fail closed if declared switch_setting cannot be read.
                active = false;
                activePaint = 0;
                return;
            }
        }
        active = true;
        activePaint = resolvePaintColor(cur);
    }

    private int resolvePaintColor(CameraThemePolicy.Spec cur) {
        if (cur.paintSetting != null && appContext != null) {
            try {
                ContentResolver cr = appContext.getContentResolver();
                String v = cr == null ? null : Settings.Global.getString(cr, cur.paintSetting);
                if (v != null && !v.trim().isEmpty()) {
                    return CameraThemePolicy.parsePaintColor(v);
                }
            } catch (Throwable ignored) {
            }
        }
        if (cur.paintFile != null) {
            File f = new File(cur.paintFile);
            if (f.isFile()) {
                long mt = f.lastModified(), ln = f.length();
                if (mt != paintMtime || ln != paintLen) {
                    paintMtime = mt;
                    paintLen = ln;
                    try {
                        paintFileValue = readSmallText(f).trim();
                    } catch (IOException ignored) {
                        paintFileValue = null;
                    }
                }
                if (paintFileValue != null && !paintFileValue.isEmpty()) {
                    return CameraThemePolicy.parsePaintColor(paintFileValue);
                }
            } else {
                paintMtime = -1;
                paintLen = -1;
                paintFileValue = null;
            }
        }
        return cur.defaultPaint;
    }

    /** Resolves an allowlisted replacement drawable before stock loads, or null to keep stock. */
    Drawable resolve(Resources res, TypedValue tv, int id) {
        if (tripped || res == null || id == 0 || (id & 0xff000000) != 0x7f000000) return null;
        // Let XML selectors/drawables inflate normally so each leaf bitmap item flows back through here.
        if (tv != null && tv.string != null) {
            String path = tv.string.toString();
            if (path.endsWith(".xml")) return null;
        }
        refreshState(false);
        if (!active || themeDir == null) return null;
        String entry = entryName(res, id);
        if (entry == null || entry.isEmpty() || !CameraThemePolicy.isAllowedDrawable(entry)) return null;
        boolean night = isNight(res);
        String key = (night ? "n:" : "d:") + entry;
        Cached hit = cacheGet(key);
        if (hit == null) {
            hit = loadAssetDrawable(res, entry, night);
            cachePut(key, hit);
        }
        return hit.state == null ? null : hit.state.newDrawable(res);
    }

    /**
     * Non-blocking car-body repaint: returns cached repainted BitmapDrawable immediately on hit.
     * On cache miss, schedules segmentation off the UI thread and returns null (stock white car)
     * so first camera activation incurs zero segmentation latency.
     */
    Drawable maybePaint(Resources res, TypedValue tv, int id, BitmapDrawable stock) {
        if (tripped || res == null || stock == null || id == 0 || (id & 0xff000000) != 0x7f000000) return null;
        if (tv != null && tv.string != null && tv.string.toString().endsWith(".xml")) return null;
        refreshState(false);
        int body = activePaint;
        if (!active || body == 0) return null;
        String entry = entryName(res, id);
        if (entry == null || entry.isEmpty() || !CameraThemePolicy.isPaintableCar(entry)) return null;
        final String key = "p:" + entry + ":" + Integer.toHexString(body);
        Cached hit = cacheGet(key);
        if (hit != null) {
            return hit.state == null ? null : hit.state.newDrawable(res);
        }
        schedulePaintAsync(res, stock, body, key);
        return null;
    }

    private void schedulePaintAsync(final Resources res, BitmapDrawable stock, final int bodyColor, final String key) {
        Bitmap src = stock.getBitmap();
        if (src == null || src.isRecycled()) return;
        final int w = src.getWidth(), h = src.getHeight();
        if (w < 16 || h < 16 || (long) w * (long) h > 1920L * 1080L) return;
        synchronized (paintInFlight) {
            if (!paintInFlight.add(key)) return;
        }
        final int density = src.getDensity();
        final Bitmap copy;
        try {
            copy = src.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable err) {
            synchronized (paintInFlight) { paintInFlight.remove(key); }
            return;
        }
        if (copy == null) {
            synchronized (paintInFlight) { paintInFlight.remove(key); }
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (tripped || !active) return;
                    int[] px = new int[w * h];
                    copy.getPixels(px, 0, w, 0, 0, w, h);
                    if (!CameraPaint.repaintInPlace(px, w, h, bodyColor)) {
                        cachePut(key, MISS);
                        return;
                    }
                    Bitmap out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
                    out.setDensity(density);
                    BitmapDrawable d = new BitmapDrawable(res, out);
                    Drawable.ConstantState cs = d.getConstantState();
                    cachePut(key, cs == null ? MISS : new Cached(cs, (long) w * (long) h * 4L));
                } catch (OutOfMemoryError oom) {
                    clearCache();
                } catch (Throwable ignored) {
                    cachePut(key, MISS);
                } finally {
                    try { copy.recycle(); } catch (Throwable ignored) {}
                    synchronized (paintInFlight) { paintInFlight.remove(key); }
                }
            }
        });
    }

    /** Waits for pending background work (tests only). */
    void awaitBackgroundForTest(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean busy;
            synchronized (paintInFlight) {
                busy = !paintInFlight.isEmpty() || worker.getActiveCount() > 0 || !worker.getQueue().isEmpty();
            }
            if (!busy) return;
            try { Thread.sleep(10); } catch (InterruptedException e) { return; }
        }
    }

    private String entryName(Resources res, int id) {
        Integer key = Integer.valueOf(id);
        synchronized (idNamesByRes) {
            Map<Integer, String> map = idNamesByRes.get(res);
            if (map != null) {
                String cached = map.get(key);
                if (cached != null) return cached;
            }
        }
        String resolved = SKIP;
        try {
            if (PACKAGE.equals(res.getResourcePackageName(id))
                    && "drawable".equals(res.getResourceTypeName(id))) {
                String name = res.getResourceEntryName(id);
                if (CameraThemePolicy.isAllowedDrawable(name) || CameraThemePolicy.isPaintableCar(name)) {
                    resolved = name;
                }
            }
        } catch (Resources.NotFoundException ignored) {
            resolved = SKIP;
        }
        synchronized (idNamesByRes) {
            Map<Integer, String> map = idNamesByRes.get(res);
            if (map == null) {
                map = new HashMap<Integer, String>();
                idNamesByRes.put(res, map);
            }
            if (map.size() < 2048) map.put(key, resolved);
        }
        return resolved;
    }

    private static boolean isNight(Resources res) {
        Configuration cfg = res.getConfiguration();
        return cfg != null && (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private Cached loadAssetDrawable(Resources res, String entry, boolean night) {
        File dir = themeDir;
        String base = themeCanonicalBase;
        if (dir == null || base == null) return MISS;
        File file = findAsset(dir, base, entry, night);
        if (file == null) return MISS;
        try {
            long len = file.length();
            if (len <= 0 || len > CameraThemePolicy.MAX_FILE_BYTES) return MISS;
            byte[] data = readBytes(file, (int) len);
            int[] dims = CameraThemePolicy.imageDimensions(data);
            if (dims == null) return MISS;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inScaled = false;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            opts.inMutable = false;
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bm == null) return MISS;
            bm.setDensity(Bitmap.DENSITY_NONE);
            long mem = (long) bm.getWidth() * (long) bm.getHeight() * 4L;
            Drawable d;
            if (file.getName().endsWith(".9.png")) {
                byte[] chunk = bm.getNinePatchChunk();
                byte[] rawChunk = CameraThemePolicy.extractNinePatchChunk(data);
                int[] pad = CameraThemePolicy.extractNinePatchPadding(rawChunk);
                if (chunk == null || !NinePatch.isNinePatchChunk(chunk)) {
                    bm.recycle();
                    return MISS;
                }
                Rect padding = pad == null ? new Rect() : new Rect(pad[0], pad[1], pad[2], pad[3]);
                d = new NinePatchDrawable(res, bm, chunk, padding, entry);
            } else {
                d = new BitmapDrawable(res, bm);
            }
            Drawable.ConstantState cs = d.getConstantState();
            return cs == null ? MISS : new Cached(cs, mem);
        } catch (OutOfMemoryError oom) {
            clearCache();
            return MISS;
        } catch (Exception ignored) {
            return MISS;
        }
    }

    private static File findAsset(File dir, String canonicalBase, String entry, boolean night) {
        File sub = new File(dir, night ? "night" : "day");
        if (sub.isDirectory()) {
            File f = findInDir(sub, canonicalBase, entry);
            if (f != null) return f;
        }
        return findInDir(dir, canonicalBase, entry);
    }

    private static File findInDir(File folder, String canonicalBase, String entry) {
        for (String ext : EXTS) {
            File f = new File(folder, entry + ext);
            if (!f.isFile()) continue;
            try {
                if (f.getCanonicalPath().startsWith(canonicalBase)) return f;
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private Cached cacheGet(String key) {
        synchronized (cache) {
            return cache.get(key);
        }
    }

    private void cachePut(String key, Cached entry) {
        synchronized (cache) {
            Cached prev = cache.put(key, entry);
            if (prev != null) cacheBytes -= prev.bytes;
            cacheBytes += entry.bytes;
            Iterator<Map.Entry<String, Cached>> it = cache.entrySet().iterator();
            while ((cache.size() > MAX_CACHE_ENTRIES || cacheBytes > MAX_CACHE_BYTES) && it.hasNext()) {
                Map.Entry<String, Cached> oldest = it.next();
                cacheBytes -= oldest.getValue().bytes;
                it.remove();
            }
        }
    }

    private void clearCache() {
        synchronized (cache) {
            cache.clear();
            cacheBytes = 0;
        }
    }

    private synchronized void recordFailure(String phase, Throwable err) {
        failures++;
        HmgApi.e("camera theme (" + phase + ")", err);
        if (failures >= MAX_FAILURES) {
            tripped = true;
            active = false;
            clearCache();
            HmgApi.i("camera theme: disabled after " + failures + " errors; subsequent lookups will use stock UI");
        }
    }

    private static byte[] readBytes(File f, int len) throws IOException {
        byte[] out = new byte[len];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0, n;
            while (off < len && (n = in.read(out, off, len - off)) > 0) off += n;
            if (off != len) throw new IOException("short read");
            return out;
        } finally {
            in.close();
        }
    }

    private static String readSmallText(File f) throws IOException {
        long len = f.length();
        if (len <= 0 || len > 1024 * 1024) return "";
        return new String(readBytes(f, (int) len), "UTF-8");
    }
}
