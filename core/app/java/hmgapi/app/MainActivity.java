package hmgapi.app;

import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * HMG-API's app: an icon rail on the left (HMG-API's mark, its centre the status light: all
 * good, changes to apply, a problem, safe mode, an install running; then one icon per screen),
 * and on the right a header (the screen's name, HMG-API's version and car, what HMG-API is
 * doing on this car: hooks, safe mode, changes not applied, a restart needed; Restart and Apply)
 * over the screen: Mods (each mod's state, switch, settings and log), Get mods (the catalogue
 * and updates), Settings (HMG-API's own, by category), Car Report, Logs.
 */
public class MainActivity extends Activity {
    static final String[] TABS = { "Mods", "Get mods", "Settings", "Car Report", "Logs" };
    static final int[] ICONS = { Rail.ICON_MODS, Rail.ICON_GET, Rail.ICON_SETTINGS, Rail.ICON_REPORT, Rail.ICON_LOGS };
    static final int MODS = 0, GET = 1, SETTINGS = 2, REPORT = 3, LOGS = 4;
    /** the catalogue and updates share the Get mods screen */
    static final int CATALOGUE = GET, UPDATES_TAB = GET;
    private LinearLayout pills;
    private FrameLayout content;
    private Rail rail;
    private TextView heading, restartButton;
    private LinearLayout banner;
    int current;   // the tab shown (ProblemPage redraws only its own)
    private boolean pendingChanges;
    private boolean planning;   // plan() is running: the status pill comes from its answer
    private boolean hooksDown;   // hooks not running, or the boot guard turned them off
    private boolean hooksOff;    // hooks off for this car (no usable map): the light is yellow
    /** the Mods screen while it's shown: redrawn when a plan arrives (its stats and hook points come from it) */
    private ModsTab modsTab;
    /** the mod settings on screen (Mods tab), saved before Apply or a change of screen */
    SettingsForm form;
    private int statusRun;
    /** the last engine plan's output (the Mods screen shows a mod's hook point limits from it), or null */
    static String lastPlan;   // the newest plan; written on the UI thread only (status() and plan(), in done())

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ui.row(this);
        root.setGravity(0);
        root.setBackground(Ui.glow());
        rail = new Rail(this, TABS, ICONS, new Rail.Pick() {
            @Override
            public void pick(final int n) {
                saveThen(new Runnable() {
                    @Override
                    public void run() {
                        show(n);
                    }
                });
            }
        });
        // the rail scrolls when the screen is too short for it (Logs, the last, below the edge at 600 px)
        android.widget.ScrollView railScroll = new android.widget.ScrollView(this);
        railScroll.setFillViewport(true);
        railScroll.setVerticalFadingEdgeEnabled(false);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.addView(rail, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(railScroll, new LinearLayout.LayoutParams(Ui.dp(this, 104), LinearLayout.LayoutParams.MATCH_PARENT));
        View edge = new View(this);
        edge.setBackgroundColor(Ui.EDGE);
        root.addView(edge, new LinearLayout.LayoutParams(Math.max(1, Ui.dp(this, 2)), LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout main = Ui.column(this);
        main.setPadding(Ui.dp(this, 32), Ui.dp(this, 22), Ui.dp(this, 32), Ui.dp(this, 24));
        // header: the screen's name over HMG-API's version and car; the status pills; Restart, Apply
        LinearLayout top = Ui.row(this);
        LinearLayout title = Ui.column(this);
        heading = Ui.title(title, "");
        Ui.text(title, subtitle(), 18, false, Ui.GREY).setPadding(0, 0, 0, 0);
        top.addView(title);
        pills = new Ui.FitRow(this);   // only pills that fit whole: the first ("changes not applied") is kept
        pills.setPadding(Ui.dp(this, 28), 0, Ui.dp(this, 12), 0);
        top.addView(pills, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout actions = Ui.row(this);
        restartButton = Ui.button(actions, "Restart unit", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Park.confirmRestart(MainActivity.this);
            }
        });
        Ui.button(actions, "Apply changes", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveThen(new Runnable() {
                    @Override
                    public void run() {
                        plan();
                    }
                }, false);
            }
        }).setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        top.addView(actions);
        main.addView(top);
        // safe mode or the boot guard: said under the header on every screen, with the way out
        banner = Ui.column(this);
        main.addView(banner);
        content = new FrameLayout(this);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        cl.topMargin = Ui.dp(this, 18);
        main.addView(content, cl);
        root.addView(main, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        setContentView(root);
        show(getIntent().getIntExtra("tab", 0));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (form != null) form.flush(null);   // leaving with a text field open: keep what was typed
    }

    @Override
    protected void onDestroy() {
        if (rail != null) rail.removeCallbacks(remark);   // the 5 s look while an install runs: not for a closed screen
        super.onDestroy();
    }

    /** Saves mod settings still being edited, then runs next; doesn't if they can't be saved (the form says why). */
    void saveThen(Runnable next) {
        saveThen(next, true);
    }

    /** status: refresh the header's pills after a save (Apply doesn't: its plan sets them) */
    void saveThen(final Runnable next, final boolean status) {
        if (form == null) {
            next.run();
            return;
        }
        final boolean[] saved = { false };
        saved[0] = form.flush(new Runnable() {
            @Override
            public void run() {
                next.run();
                if (status && saved[0]) refreshStatus();
            }
        });
    }

    void show(int n) {
        if (n < 0 || n >= TABS.length) n = MODS;
        current = n;
        form = null;
        rail.select(n);
        heading.setText(TABS[n]);
        rail.badge(GET, updatesCount());
        content.removeAllViews();
        View v;
        if (n == GET) {
            // the catalogue on the left, updates on the right: one place to get mods and keep them current
            LinearLayout two = Ui.row(this);
            two.setGravity(0);
            two.addView(Ui.panel(new CatalogTab(this).view(), 0), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(Ui.wide(this, 500, 0.3f), LinearLayout.LayoutParams.MATCH_PARENT);
            rl.leftMargin = Ui.dp(this, 22);
            two.addView(Ui.panel(new UpdatesTab(this).view(), 0), rl);
            v = two;
        } else {
            modsTab = n == MODS ? new ModsTab(this) : null;
            v = n == MODS ? modsTab.view() : n == SETTINGS ? new SettingsTab(this).view()
                    : n == REPORT ? Ui.panel(new ReportTab(this).view(), 0) : Ui.panel(new LogsTab(this).view(), 20);
        }
        content.addView(v);
    }

    /** how many updates the last check found (public/updates.json, written by the engine) */
    static int updatesCount() {
        try {
            return new org.json.JSONObject(UsbFolders.read(new java.io.File("/data/hmgapi/public/updates.json"))).optInt("count");
        } catch (Exception e) {
            return 0;
        }
    }

    /** "(usa 260903)" -> "(USA 260903)" */
    static String upRegion(String car) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(([a-z]{2,4}) ").matcher(car);
        return m.find() ? car.substring(0, m.start(1)) + m.group(1).toUpperCase(java.util.Locale.ROOT) + car.substring(m.end(1)) : car;
    }

    /** "1.0.0 · Kia EV6 (USA 260507)" from the hook runtime's status */
    static String subtitle() {
        try {
            JSONObject s = new JSONObject(HmgApiStatus.json);
            JSONObject map = s.optJSONObject("map");
            // "Kia EV6 (usa 260903)": the region as people write it, USA
            String car = map != null && map.has("car") ? upRegion(map.optString("car")) : null;
            return s.optString("hmgapi") + (car != null ? "  ·  " + car : "");
        } catch (Exception e) {
            return "hooks not running";
        }
    }

    // ---- status: hooks, changes not applied, restart needed

    void refreshStatus() {
        final int run = ++statusRun;   // an older check finishing later doesn't add its pill too
        pills.removeAllViews();
        changesPill = null;
        hooksDown = false;
        hooksOff = false;
        if (restartNeeded()) Ui.pill(pills, "Restart needed", Ui.WARN);
        hooksPill(run);
        gearPill(run);
        afterNemesisPill();
        boolean safe = safeMode();
        if (safe) Ui.pill(pills, "Safe mode: mods off", Ui.WARN);
        banner(safe);
        mark();
        if (planning) return;   // back from Updates: plan() asks already (two at once only wait on each other)
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.shared(600000, "engine", "plan");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (run != statusRun) return;   // an older check that finished late: a newer plan stands
                // here, after that check and on the UI thread: lastPlan is only ever the newest plan
                if (e == null && (r.code == 0 || r.code == PLAN_PROBLEM)) lastPlan = r.output;   // a problem's plan still has the hook lines
                pendingChanges = e == null && r.code == 0 && changes(r.output);
                changesPill();
                mark();
                if (modsTab != null) modsTab.planArrived();
            }
        }.start(this);
    }

    private TextView changesPill;

    /** "N changes not applied", from the last plan (one pill, replaced) */
    private void changesPill() {
        if (changesPill != null) pills.removeView(changesPill);
        changesPill = null;
        if (!pendingChanges) return;
        int n = changeCount(lastPlan);
        changesPill = Ui.pill(pills, n == 1 ? "1 mod's changes not applied" : n > 1 ? n + " mods' changes not applied" : "Changes not applied", Ui.WARN);
        // first: the one to act on stays in view when the row is full (it doesn't wrap)
        pills.removeView(changesPill);
        pills.addView(changesPill, 0);
    }

    /** how many mods the plan's changes are for (a mod patching 5 files counts once) */
    static int changeCount(String out) {
        return PlanLines.changedMods(out).size();
    }

    /** the gear, as the P check reads it: "In P", "Not in P", or nothing when the car gives no reading */
    private void gearPill(final int run) {
        new Ui.Job<Integer>() {
            @Override
            Integer work() throws Exception {
                Hmgapid.Result r = Hmgapid.call("vehicle", "gear.park");
                return r.code == 0 ? Park.parse(r.output) : -1;
            }

            @Override
            void done(Integer g, Exception e) {
                if (run != statusRun || e != null || g == null || g < 0) return;
                TextView p = Ui.pill(pills, g == 1 ? "In P" : "Not in P", g == 1 ? Ui.ACCENT : Ui.WARN);
                pills.removeView(p);
                pills.addView(p, Math.min(1, pills.getChildCount()));   // after the hooks pill
            }
        }.start(this);
    }

    private void hooksPill(int run) {
        try {
            JSONObject map = new JSONObject(HmgApiStatus.json).optJSONObject("map");
            if (map == null || !map.optBoolean("on")) {
                hooksOff = true;
                Ui.pill(pills, "Hooks off for this car", Ui.WARN);
            }
            else Ui.pill(pills, "Hooks on" + (map.optBoolean("checked_here") || "verified".equals(map.optString("status"))
                    ? " (map checked)" : ""), Ui.ACCENT);
        } catch (Exception e) {
            hooksDown = true;
            whyNotRunning(run, Ui.pill(pills, "Hooks not running", Ui.ERROR));
        }
    }

    /** the rail's status light, from what the header shows */
    /**
     * The status light and the updates badge. What they need from files (state.json,
     * updates.json, the progress file and /proc, restart-needed) is read by a background job and
     * kept here: mark() draws from what's kept at once and asks for a fresh read, so the UI
     * thread never waits on the unit's flash. One read at a time; asks during one get one more.
     */
    private void mark() {
        if (haveMarks) showMark();
        readMarks();
    }

    private boolean haveMarks, markSafe, markInstalling, markRestart, reading, readAgain;
    private int markUpdates;

    private void showMark() {
        rail.status(hooksDown ? Rail.PROBLEM : markSafe ? Rail.SAFE : markInstalling ? Rail.UPDATING
                : pendingChanges || hooksOff || markRestart ? Rail.APPLY : Rail.OK);
        rail.badge(GET, markUpdates);
        // Also visible on narrow screens, or if the app was reopened mid-update.
        boolean ready = markRestart && !markInstalling;
        restartButton.setText(ready ? "Restart now" : "Restart unit");
        restartButton.setTextColor(ready ? Ui.WARN : Ui.TEXT);
        // while an install runs, look again every 5 s: the light stops cycling when it ends
        rail.removeCallbacks(remark);
        if (markInstalling) rail.postDelayed(remark, 5000);
    }

    private void readMarks() {
        if (reading) {
            readAgain = true;
            return;
        }
        reading = true;
        new Ui.Job<int[]>() {
            @Override
            int[] work() throws Exception {
                return new int[] { safeMode() ? 1 : 0, ProgressActivity.running() ? 1 : 0, restartNeeded() ? 1 : 0, updatesCount() };
            }

            @Override
            void done(int[] m, Exception e) {
                reading = false;
                if (m != null) {
                    markSafe = m[0] == 1;
                    markInstalling = m[1] == 1;
                    markRestart = m[2] == 1;
                    markUpdates = m[3];
                    haveMarks = true;
                    if (rail != null && !isFinishing()) showMark();
                }
                if (readAgain) {
                    readAgain = false;
                    readMarks();
                }
            }
        }.start(this);
    }

    private final Runnable remark = new Runnable() {
        @Override
        public void run() {
            mark();
        }
    };

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && rail != null) mark();   // back from a dialog or the progress screen
    }

    /** safe mode on: a banner under the header, on every screen, with the way out */
    private void banner(boolean safe) {
        banner.removeAllViews();
        if (!safe) return;
        alert("Safe mode is on: no mod runs", "HMG-API's own hooks run, your mods don't. Nothing was removed: turn it off in Settings, Safety, then restart.", Ui.WARN, "Safety settings",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        saveThen(new Runnable() {   // a mod setting being typed is saved first, as the rail does
                            @Override
                            public void run() {
                                SettingsTab.current = SettingsTab.SAFE;
                                show(SETTINGS);
                            }
                        });
                    }
                });
    }

    private void guardBanner(final String out) {
        banner.removeAllViews();
        alert("The boot guard turned HMG-API's hooks off", "Android didn't finish starting several times in a row. Mods with code "
                + "don't run until you reset it.", Ui.ERROR, "What happened", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        bootGuard(out, true);
                    }
                });
    }

    private void alert(String head, String text, int color, String button, View.OnClickListener click) {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.box(this, android.graphics.Color.argb(28, android.graphics.Color.red(color), android.graphics.Color.green(color),
                android.graphics.Color.blue(color)), android.graphics.Color.argb(120, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color)), 14));
        row.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        View sq = Ui.dot(this, color, 16);
        row.addView(sq);
        LinearLayout words = Ui.column(this);
        Ui.text(words, head, 20, true, Ui.TEXT).setPadding(0, 0, 0, 0);
        Ui.text(words, text, 18, false, Ui.GREY).setPadding(0, 0, 0, 0);
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Ui.button(row, button, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 16);
        banner.addView(row, lp);
    }

    /** the public state (state.json, written by the engine), or an empty one */
    static JSONObject publicState() {
        try {
            return new JSONObject(SettingsTab.read(new java.io.File("/data/hmgapi/public/state.json")));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** safe mode on (hmgapi.engine.Safe): every mod off */
    static boolean safeMode() {
        return publicState().optBoolean("safe");
    }

    /**
     * After NEMESIS was removed, HMG-API checks its own state once at the next start
     * (after-nemesis.sh, /data/hmgapi/public/after-nemesis): a pill with what it found. HMG-API
     * names what NEMESIS left and doesn't touch it. An all-clear, or only what NEMESIS left, can be
     * hidden; HMG-API's own problems stay until a later start finds them gone. The script checks
     * again at each start while anything is off, and rewrites the file (a new "when", so a hidden
     * notice shows again) only when what it found changes.
     */
    static final String AFTER_NEMESIS = "/data/hmgapi/public/after-nemesis";

    private void afterNemesisPill() {
        final java.util.List<String> lines = new java.util.ArrayList<String>();
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(AFTER_NEMESIS), "UTF-8"));
            for (String l; (l = r.readLine()) != null; ) lines.add(l);
        } catch (Exception e) {
            return;   // no file: NEMESIS never left this unit (or never was on it)
        } finally {
            try {
                if (r != null) r.close();
            } catch (Exception ignored) {
            }
        }
        String when = "", result = "";
        int n = 0;
        final StringBuilder own = new StringBuilder(), left = new StringBuilder(), notes = new StringBuilder();
        for (String l : lines) {
            int sp = l.indexOf(' ');
            String k = sp < 0 ? l : l.substring(0, sp), v = sp < 0 ? "" : l.substring(sp + 1);
            if ("when".equals(k)) when = v;
            else if ("result".equals(k)) result = v;
            else if ("ok".equals(k)) own.append("✓ ").append(v).append('\n');
            else if ("problem".equals(k)) { own.append("✗ ").append(v).append('\n'); n++; }
            else if ("leftover".equals(k)) { left.append("• ").append(v).append('\n'); n++; }
            else if ("note".equals(k)) notes.append("• ").append(v).append('\n');
        }
        final boolean ok = "ok".equals(result);
        final boolean hideable = !"problems".equals(result);   // only what NEMESIS left, or nothing: the owner may hide it
        final String key = when;
        final SharedPreferences prefs = getSharedPreferences("hmgapi", MODE_PRIVATE);
        if (hideable && key.equals(prefs.getString("after_nemesis_hidden", null))) return;
        TextView pill = Ui.pill(pills, ok ? "NEMESIS removed: HMG-API checked"
                : hideable ? "After NEMESIS: " + n + " left by NEMESIS" : "After NEMESIS: " + n + " to look at",
                ok ? Ui.ACCENT : Ui.WARN);
        final String text = "HMG-API checked its own state after NEMESIS was removed (" + when + ").\n\n"
                + "HMG-API:\n" + own
                + (left.length() > 0 ? "\nLeft by NEMESIS (HMG-API doesn't touch these):\n" + left : "")
                + (notes.length() > 0 ? "\nWorth knowing:\n" + notes : "");
        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.Ask d = new Ui.Ask(MainActivity.this)
                        .setTitle(ok ? "NEMESIS removed" : "After removing NEMESIS").setMessage(text.trim())
                        .setPositiveButton("OK", null);
                if (hideable) {
                    d.setNegativeButton("Hide this", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface x, int which) {
                            prefs.edit().putString("after_nemesis_hidden", key).apply();
                            refreshStatus();
                        }
                    });
                }
                d.show();
            }
        });
    }

    /**
     * Hooks not running: the boot guard says whether it turned them off and why (engine
     * boot-guard). Tapping the pill shows that, with a reset (then a restart) when it tripped.
     */
    private void whyNotRunning(final int run, final TextView pill) {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("engine", "boot-guard");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (run != statusRun || e != null || r.code != 0) return;
                final String out = r.output.trim();
                final boolean tripped = out.contains("boot guard: tripped");
                TextView p = pill;
                if (tripped) {
                    // in the place of the pill it replaces, ahead of the pills added after it
                    int at = pills.indexOfChild(pill);
                    pills.removeView(pill);
                    p = Ui.pill(pills, "Hooks off: boot guard", Ui.ERROR);
                    if (at >= 0) {
                        pills.removeView(p);
                        pills.addView(p, at);
                    }
                    guardBanner(out);
                }
                p.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        bootGuard(out, tripped);
                    }
                });
            }
        }.start(this);
    }

    private void bootGuard(String out, boolean tripped) {
        String why = null;
        StringBuilder counts = new StringBuilder();
        for (String l : out.split("\n")) {
            if (l.startsWith("why: ")) why = l.substring(5);
            else if (l.startsWith("starts ") || l.startsWith("hook/disable")) counts.append(l).append('\n');
        }
        Ui.Ask d = new Ui.Ask(this).setTitle(tripped ? "HMG-API's boot guard turned its hooks off" : "Hooks not running");
        if (tripped) {
            d.setMessage((why != null ? why + "\n\n" : "")
                    + "Mods with code don't run until you reset it. Turn off or remove the mod you added or changed last, "
                    + "then reset: hooks are back on after the restart. If Android fails again, the guard turns them off again.\n\n"
                    + counts.toString().trim())
                    .setNegativeButton("Not now", null)
                    .setPositiveButton("Reset and restart", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface di, int which) {
                            resetBootGuard();
                        }
                    });
        } else {
            d.setMessage("The boot guard didn't turn them off.\n\n" + counts.toString().trim()).setPositiveButton("OK", null);
        }
        d.show();
    }

    void resetBootGuard() {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("engine", "boot-guard", "reset");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e == null && r.code == 0) restart();
                else message("Couldn't reset the boot guard", e != null ? Hmgapid.unreachable(e) : r.output.trim());
            }
        }.start(this);
    }

    /** the boot this process runs in (to the 10 s): a restart flag is only for the boot it was set in */
    static long boot() {
        return (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 10000;
    }

    boolean restartNeeded() {
        // boot.sh rolled a cut-off apply back and waits for the car to be parked to restart, or left it to the owner
        if (new java.io.File("/data/hmgapi/public/restart-needed").isFile()) return true;
        return getSharedPreferences("hmgapi", MODE_PRIVATE).getLong("restart_boot", -1) == boot();
    }

    /** a change that takes effect at the next restart (a mod with code on or off, OTA updates) */
    void needRestart() {
        SharedPreferences p = getSharedPreferences("hmgapi", MODE_PRIVATE);
        p.edit().putLong("restart_boot", boot()).apply();
        refreshStatus();
    }

    // ---- apply (engine plan first, then apply on confirmation)

    static final int UPDATES = 1;
    /** engine plan's exit when a mod has a problem: nothing applies, but the plan is whole */
    static final int PLAN_PROBLEM = 3;

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == UPDATES && (current == MODS || current == GET)) show(current);   // again: new mods, versions, the updates count
        if (request == UPDATES && result == RESULT_OK) plan();   // mods were installed: apply them (plan first)
    }

    void plan() {
        final android.app.Dialog wait = new Ui.Ask(this).setMessage("Checking what would change…").show();
        planning = true;
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call(600000, "engine", "plan");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                wait.dismiss();
                planning = false;
                statusRun++;   // this answer is newer than any check still running
                boolean changed = e == null && r.code == 0 && changes(r.output);
                if (e == null && (r.code == 0 || r.code == PLAN_PROBLEM)) lastPlan = r.output;
                pendingChanges = changed;
                changesPill();
                mark();
                if (modsTab != null) modsTab.planArrived();
                if (e != null) {
                    message("Couldn't check", e.getMessage());
                    return;
                }
                if (r.code != 0) {
                    new Ui.Ask(MainActivity.this).setTitle("Can't apply").setView(PlanView.view(MainActivity.this, r.output))
                            .setPositiveButton("OK", null).show();
                    return;
                }
                if (!changes(r.output)) {
                    message("Nothing to change", restartNeeded() ? "Everything is applied. Mods with code start or stop at the next restart."
                            : "Everything is applied.");
                    return;
                }
                final boolean files = filesChange(r.output);
                new Ui.Ask(MainActivity.this).setTitle("Apply these changes?")
                        .setMessage(files ? "This changes system files, so it only starts with the car in P. " + Park.STAY : null)
                        .setView(PlanView.view(MainActivity.this, r.output))
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (!files) {
                                    apply(false);
                                    return;
                                }
                                Park.then(MainActivity.this, APPLYING, new Park.Go() {
                                    @Override
                                    public void go(boolean unknownOk) {
                                        apply(unknownOk);
                                    }
                                });
                            }
                        }).show();
            }
        }.start(this);
    }

    static final String APPLYING = "Applying changes to system files";

    private void apply(final boolean unknownOk) {
        final android.app.Dialog wait = new Ui.Ask(this)
                .setMessage("Applying… (rebuilding apps can take a few minutes; leave the head unit on)").setCancelable(false).show();
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call(900000, Park.with(unknownOk, "engine", "apply"));
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                wait.dismiss();
                if (e != null) {
                    message("Lost contact while applying", e.getMessage() + ". The apply finishes on its own; open HMG-API again to check.");
                    return;
                }
                // the car left P since the check (or gives no reading): nothing was changed
                if (Park.refused(MainActivity.this, r, APPLYING, new Park.Go() {
                    @Override
                    public void go(boolean ok) {
                        apply(ok);
                    }
                })) return;
                boolean restart = restartNeeded() || r.output.contains("restart the head unit");
                if (r.output.contains("restart the head unit")) needRestart();
                Ui.Ask d = new Ui.Ask(MainActivity.this)
                        .setTitle(r.code == 0 ? (restart ? "Applied: restart to finish" : "Applied") : "Not applied")
                        .setView(PlanView.view(MainActivity.this, r.output));
                if (r.code == 0 && restart) {
                    d.setNegativeButton("Later", null).setPositiveButton("Restart now", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface x, int which) {
                            restart();
                        }
                    });
                } else {
                    d.setPositiveButton("OK", null);
                }
                d.show();
                if (r.code == 0) {   // applied: no changes wait (the next plan says so too, a while later)
                    pendingChanges = false;
                    changesPill();
                    mark();
                }
                refreshStatus();
                show(current);
            }
        }.start(this);
    }

    void message(String title, String text) {
        new Ui.Ask(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    /** Does an engine plan change files on /system (only in P: hmgapi.engine.ParkGate)? */
    static boolean filesChange(String out) {
        for (String l : out.split("\n")) {
            if (l.startsWith("change ") || l.startsWith("update ") || l.startsWith("restore ")) return true;
        }
        return false;
    }

    /** Does an engine plan change anything? */
    static boolean changes(String out) {
        for (String l : out.split("\n")) {
            if (l.startsWith("change ") || l.startsWith("update ") || l.startsWith("restore ")) return true;
            if (l.startsWith("setting ")) return true;
        }
        return false;
    }

    /** Engine output for people: no unchanged files, md5s or per-file write lines. */
    static String readable(String out) {
        StringBuilder b = new StringBuilder();
        for (String l : out.split("\n")) {
            if (l.startsWith("same ") || l.startsWith("wrote ") || l.startsWith("ok ")) continue;
            l = l.replaceAll(" -> [0-9a-f]{32}", "").replaceAll("^([a-z]+) +", "$1  ");
            b.append(l).append('\n');
        }
        return b.toString().trim();
    }

    void restart() {
        Park.restart(this);
    }
}
