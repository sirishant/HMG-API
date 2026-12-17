package hmgapi.app;

import android.content.DialogInterface;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Mods: every installed mod on the left with its state (green on, yellow a
 * conflict, red not loaded on this car or an error, grey off), and the chosen one on
 * the right: its switch, why it isn't running if it isn't, its settings (saved as
 * they change), its log
 * (HMG-API's log lines for it and its services' output), Remove.
 */
final class ModsTab {
    final MainActivity a;
    LinearLayout list, detail;
    List<Mod> mods = new ArrayList<Mod>();
    String chosen;
    int updates;   // public/updates.json's count (mods and HMG-API)

    static final class Mod {
        String id, name, version = "", description = "", authors = "", license = "", state, error;
        String update;   // a newer version in the catalogue or the mod's releases (public/updates.json), or null
        String updateRepo;   // the update is from this repo's releases (not the catalogue), or null
        String source = "", repo, choice, withdrawn;   // where its updates come from (catalogue, releases, off); a maintainer's withdrawal
        boolean listed;
        List<String> requires = new ArrayList<String>();
        boolean enabled, hasCode;
        List<String> services = new ArrayList<String>();
        /** its mod.json: hook points (id -> observe|change|replace), car commands, the hotspot, network rules */
        java.util.Map<String, String> points = new java.util.LinkedHashMap<String, String>();
        List<String> commands = new ArrayList<String>();
        /** the owner's answers: command -> allowed | not allowed (none: asks once) */
        java.util.Map<String, String> answers = new java.util.HashMap<String, String>();
        boolean hotspot, network;
        /** optional "requires" entries: {id, what it adds (or "")} */
        List<String[]> optional = new ArrayList<String[]>();

        int color() {
            if (!enabled || "safe".equals(state)) return Ui.OFF;
            if ("conflict".equals(state)) return Ui.WARN;
            if ("error".equals(state) || "unsupported".equals(state)) return Ui.ERROR;
            return Ui.ACCENT;
        }

        String label() {
            if (!enabled) return "Off";
            if ("safe".equals(state) || MainActivity.safeMode()) return "On, held by safe mode";
            if ("conflict".equals(state)) return "Conflict";
            if ("error".equals(state)) return "Error";
            if ("unsupported".equals(state)) return "Not for this car";
            if (hasCode && "disabled".equals(state)) return "On, loads at the next restart";
            return "On";
        }
    }

    ModsTab(MainActivity a) {
        this.a = a;
    }

    View view() {
        LinearLayout root = Ui.row(a);
        root.setGravity(0);
        LinearLayout side = Ui.panel(Ui.column(a), 18);
        count = Ui.text(side, "Installed", 20, true, Ui.GREY);
        count.setPadding(Ui.dp(a, 6), 0, 0, Ui.dp(a, 8));
        list = Ui.scrolling(side, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        root.addView(side, new LinearLayout.LayoutParams(Ui.wide(a, 600, 0.4f), LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout right = Ui.panel(Ui.column(a), 0);
        detail = Ui.scrolling(right, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        detail.setPadding(Ui.dp(a, 32), Ui.dp(a, 26), Ui.dp(a, 32), Ui.dp(a, 26));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        rl.leftMargin = Ui.dp(a, 22);
        root.addView(right, rl);
        Ui.text(list, "Loading…", 18, false, Ui.GREY);
        load();
        return root;
    }

    TextView count;

    void load() {
        new Ui.Job<List<Mod>>() {
            @Override
            List<Mod> work() throws Exception {
                JSONObject status = null;
                try {
                    status = new JSONObject(HmgApiStatus.json);
                } catch (Exception ignored) {
                    // hooks not running: states unknown
                }
                List<Mod> out = new ArrayList<Mod>();
                JSONObject up = null;
                try {
                    up = new JSONObject(UsbFolders.read(new java.io.File("/data/hmgapi/public/updates.json")));
                } catch (Exception ignored) {
                    // no check yet
                }
                updates = up == null ? 0 : up.optInt("count");
                JSONArray ups = up == null ? null : up.optJSONArray("mods");
                JSONObject srcs = up == null ? null : up.optJSONObject("sources");
                JSONArray wds = up == null ? null : up.optJSONArray("withdrawn");
                Boolean trusted = null;   // Settings > Vehicle: mods' commands allowed without asking
                for (String line : Hmgapid.call("mods").output.split("\n")) {
                    String[] w = line.split("\t");
                    if (w.length < 2) continue;
                    Mod m = new Mod();
                    m.id = w[0];
                    m.name = m.id;
                    m.enabled = "enabled".equals(w[1].trim());
                    try {
                        JSONObject j = new JSONObject(Hmgapid.call("mod-file", m.id, "mod.json").output);
                        m.name = j.optString("name", m.id);
                        m.version = j.optString("version", "");
                        m.description = j.optString("description", "");
                        m.license = j.optString("license", "");
                        JSONArray au = j.optJSONArray("authors");
                        for (int i = 0; au != null && i < au.length(); i++) m.authors += (i > 0 ? ", " : "") + au.optString(i);
                        m.hasCode = j.has("hooks");
                        JSONObject hk = j.optJSONObject("hooks");
                        JSONObject pts = hk == null ? null : hk.optJSONObject("points");
                        for (java.util.Iterator<String> it = pts == null ? null : pts.keys(); it != null && it.hasNext(); ) {
                            String k = it.next();
                            // "mode" or, since #566, {"mode": ..., "optional": true}
                            JSONObject o = pts.optJSONObject(k);
                            m.points.put(k, o != null ? o.optString("mode") : pts.optString(k));
                        }
                        // old ids as the engine reports them now (its lines use current ids)
                        m.points = ModFacts.canonicalKeys(m.points, aliases(a));
                        JSONObject veh = j.optJSONObject("vehicle");
                        JSONArray cm = veh == null ? null : veh.optJSONArray("commands");
                        for (int i = 0; cm != null && i < cm.length(); i++) m.commands.add(cm.optString(i));
                        for (String c : m.commands) {
                            if (trusted == null) trusted = "on".equals(Hmgapid.call("allow", "trust_commands").output.trim());
                            if (trusted || "on".equals(Hmgapid.call("allow", "cmd." + m.id + "." + c).output.trim())) m.answers.put(c, "allowed");
                            else if ("on".equals(Hmgapid.call("allow", "nocmd." + m.id + "." + c).output.trim())) m.answers.put(c, "not allowed");
                        }
                        JSONObject wifi = j.optJSONObject("wifi");
                        m.hotspot = wifi != null && wifi.optBoolean("hotspot");
                        m.network = j.has("network");
                        JSONArray rq = j.optJSONArray("requires");
                        for (int i = 0; rq != null && i < rq.length(); i++) {
                            Object o = rq.get(i);
                            String rid = o instanceof JSONObject ? ((JSONObject) o).optString("id") : String.valueOf(o).trim().split(" ")[0];
                            JSONObject r = o instanceof JSONObject ? (JSONObject) o : null;
                            if (r != null && r.optBoolean("optional")) m.optional.add(new String[] {rid, r.optString("adds", "")});
                            else m.requires.add(rid);
                        }
                        JSONArray sv = j.optJSONArray("services");
                        for (int i = 0; sv != null && i < sv.length(); i++) m.services.add(sv.getJSONObject(i).optString("name"));
                    } catch (Exception e) {
                        m.state = "error";
                        m.error = "its mod.json can't be read: " + e.getMessage();
                    }
                    JSONArray st = status == null ? null : status.optJSONArray("mods");
                    for (int i = 0; st != null && i < st.length(); i++) {
                        JSONObject s = st.getJSONObject(i);
                        if (!m.id.equals(s.optString("id"))) continue;
                        if (m.state == null) m.state = s.optString("state");
                        if (m.error == null && s.has("error")) m.error = s.optString("error");
                    }
                    for (int i = 0; ups != null && i < ups.length(); i++) {
                        JSONObject u = ups.getJSONObject(i);
                        if (!m.id.equals(u.optString("id")) || !m.version.equals(u.optString("installed"))) continue;
                        m.update = u.optString("version");
                        if ("release".equals(u.optString("source"))) m.updateRepo = u.optString("repo").replace("https://github.com/", "");
                    }
                    JSONObject src = srcs == null ? null : srcs.optJSONObject(m.id);
                    if (src != null) {
                        m.source = src.optString("source");
                        m.repo = src.has("repo") ? src.optString("repo") : null;
                        m.choice = src.has("choice") ? src.optString("choice") : null;
                        m.listed = src.optBoolean("listed");
                    }
                    for (int i = 0; wds != null && i < wds.length(); i++) {
                        JSONObject wo = wds.getJSONObject(i);
                        if (m.id.equals(wo.optString("id")) && m.version.equals(wo.optString("version"))) m.withdrawn = wo.optString("why");
                    }
                    out.add(m);
                }
                return out;
            }

            @Override
            void done(List<Mod> r, Exception e) {
                list.removeAllViews();
                if (e != null) {
                    Ui.text(list, "  " + Hmgapid.unreachable(e), 17, false, Ui.ERROR);
                    return;
                }
                mods = r;
                count.setText("Installed (" + r.size() + ")");
                if (r.isEmpty()) {
                    detail.removeAllViews();
                    Ui.title(detail, "No mods yet");
                    Ui.text(detail, "Get them in Get mods: from HMG-API's catalogue over home Wi-Fi, or from mod zips in "
                            + "HMGAPI/updates/ on a USB stick.", 19, false, Ui.GREY);
                    Ui.button(detail, "Get mods", true, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            a.show(MainActivity.GET);
                        }
                    });
                    return;
                }
                if (chosen == null) chosen = r.get(0).id;
                drawList();
                for (Mod m : r) if (m.id.equals(chosen)) show(m);
            }
        }.start(a);
    }

    void drawList() {
        list.removeAllViews();
        for (final Mod m : mods) {
            LinearLayout row = Ui.row(a);
            boolean sel = m.id.equals(chosen);
            row.setBackground(Ui.cardBack(a, sel));
            row.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
            row.setMinimumHeight(Ui.dp(a, 92));
            row.addView(Ui.tile(a, m.id, m.name, !m.enabled, 56));
            LinearLayout t = Ui.column(a);
            TextView name = Ui.text(t, m.name, 21, true, Ui.TEXT);
            name.setPadding(0, 0, 0, 0);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout st = Ui.row(a);
            st.addView(Ui.dot(a, m.color(), 12));
            ((LinearLayout.LayoutParams) st.getChildAt(0).getLayoutParams()).setMargins(0, 0, Ui.dp(a, 10), 0);
            int off = 0;
            for (ModFacts.Row r : ModFacts.rows(MainActivity.lastPlan, m.id, m.points, m.commands, m.enabled)) {
                if (!"Command".equals(r.kind) && (r.level == 1 || r.level == 2)) off++;
            }
            String state = m.label().equals("On") ? (off > 0 ? "On  \u00b7  " + off + (off == 1 ? " hook off" : " hooks off") : "On  \u00b7  running")
                    : m.label();
            TextView sub = Ui.text(st, join(state, m.version.isEmpty() ? null : m.version, m.update != null ? "update " + m.update : null), 18, false,
                    m.update != null ? Ui.GREEN : off > 0 && m.enabled ? Ui.WARN : m.color() == Ui.ACCENT ? Ui.GREEN : m.color() == Ui.OFF ? Ui.GREY : m.color());
            sub.setPadding(0, 0, 0, 0);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(st);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            tl.leftMargin = Ui.dp(a, 16);
            row.addView(t, tl);
            Switch on = Ui.style(new Switch(a));
            on.setChecked(shown(m));   // what the owner last asked for while a switch is on its way
            on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean checked) {
                    toggle(m, checked);
                }
            });
            row.addView(on);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.saveThen(new Runnable() {
                        @Override
                        public void run() {
                            chosen = m.id;
                            drawList();
                            show(m);
                        }
                    });
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(a, 10);
            list.addView(row, lp);
        }
    }

    /** the mod on or off (hmgapid enable/disable): takes effect with Apply, or at the restart for code */
    /** per mod: the on/off the owner last asked for while a switch is on its way; and which mods have one on its way */
    private final java.util.Map<String, Boolean> want = new java.util.HashMap<String, Boolean>();
    private final java.util.Set<String> sending = new java.util.HashSet<String>();

    /**
     * A tap compares with what the owner last asked for, not m.enabled (that only changes once
     * load() comes back), so off then on again quickly isn't lost. One job per mod at a time:
     * a tap while one runs only updates what's wanted, and the job sends that when it's done.
     */
    void toggle(final Mod m, final boolean checked) {
        Boolean was = want.get(m.id);
        if (checked == (was != null ? was : m.enabled)) return;
        want.put(m.id, checked);
        if (!sending.contains(m.id)) send(m, checked);
    }

    /** the switch's state: what the owner last asked for while it's on its way, else the mod's */
    private boolean shown(Mod m) {
        Boolean w = want.get(m.id);
        return w != null ? w : m.enabled;
    }

    private void send(final Mod m, final boolean on) {
        sending.add(m.id);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call(on ? "enable" : "disable", m.id);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                sending.remove(m.id);
                if (e != null || r.code != 0) {
                    want.remove(m.id);
                    a.message("Couldn't switch " + m.name, e != null ? e.getMessage() : r.output.trim());
                    load();
                    return;
                }
                Boolean w = want.get(m.id);
                if (w != null && w != on) {   // tapped again while this one ran: send the newest
                    send(m, w);
                    return;
                }
                want.remove(m.id);
                if (m.hasCode) a.needRestart();
                else a.refreshStatus();
                load();
            }
        }.start(a);
    }

    /** a box for something the owner should read first (an error, a conflict, a withdrawal) */
    TextView notice(String head, String text, int color) {
        TextView box = Ui.text(detail, head + "\n" + text, 19, false, Ui.TEXT);
        android.text.SpannableString sp = new android.text.SpannableString(box.getText());
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, head.length(), 0);
        sp.setSpan(new android.text.style.ForegroundColorSpan(color), 0, head.length(), 0);
        box.setText(sp);
        box.setBackground(Ui.box(a, android.graphics.Color.argb(28, android.graphics.Color.red(color), android.graphics.Color.green(color),
                android.graphics.Color.blue(color)), android.graphics.Color.argb(120, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color)), 14));
        int p = Ui.dp(a, 18);
        box.setPadding(p, Ui.dp(a, 14), p, Ui.dp(a, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
        box.setLayoutParams(lp);
        return box;
    }

    void show(final Mod m) {
        a.form = null;
        detail.removeAllViews();
        final List<ModFacts.Row> rows = ModFacts.rows(MainActivity.lastPlan, m.id, m.points, m.commands, m.enabled, m.answers);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.tile(a, m.id, m.name, !m.enabled, 72));
        LinearLayout names = Ui.column(a);
        names.setPadding(Ui.dp(a, 20), 0, 0, 0);
        Ui.title(names, m.name);
        Ui.text(names, join(m.version, m.authors.isEmpty() ? null : "by " + m.authors, m.license), 19, false, Ui.GREY).setPadding(0, 0, 0, 0);
        head.addView(names, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Switch on = Ui.style(new Switch(a));
        on.setChecked(shown(m));
        on.setContentDescription(m.name + " on");
        on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                toggle(m, checked);
            }
        });
        head.addView(on);
        detail.addView(head);
        Ui.gap(detail, 16);
        LinearLayout stats = Ui.row(a);
        int off = 0;
        for (ModFacts.Row r : rows) if (!"Command".equals(r.kind) && r.level > 0 && r.level < 3) off++;
        String status = m.label() + (m.enabled && off > 0 ? ", " + off + (off == 1 ? " hook off" : " hooks off") : "");
        Ui.stat(stats, "Status", status, off > 0 && m.enabled ? Ui.WARN : m.color() == Ui.OFF ? Ui.GREY : m.color() == Ui.ACCENT ? Ui.GREEN : m.color());
        String hc = ModFacts.hookCount(rows);
        Ui.stat(stats, "Hook points", hc != null ? hc : m.hasCode ? "None asked" : "No code", Ui.TEXT);
        Ui.stat(stats, "Changes", ModFacts.summary(MainActivity.lastPlan, m.id, m.hotspot, m.network, m.enabled), Ui.TEXT);
        detail.addView(stats);
        Ui.gap(detail, 8);
        if (m.enabled && m.color() != Ui.ACCENT && m.error != null) {
            detail.addView(notice(m.color() == Ui.WARN ? "Conflict" : "Not running", m.error, m.color()));
            if (m.color() == Ui.ERROR) {
                Ui.button(detail, "Make a Car Report", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.show(MainActivity.REPORT);
                    }
                });
            }
        }
        if (off > 0 && m.enabled) {
            detail.addView(notice("Limited on this car", "This car's map lets mods use " + (off == 1 ? "one of its hook points" : off + " of its hook points")
                    + " only partly or not at all, so " + (off == 1 ? "that hook stays" : "those hooks stay") + " off. Its other hooks work.", Ui.WARN));
        }
        if (!m.description.isEmpty()) Ui.text(detail, m.description, 19, false, Ui.TEXT);
        if (m.withdrawn != null) {
            detail.addView(notice("Withdrawn", "HMG-API's maintainers withdrew " + m.name + " " + m.version + ": " + m.withdrawn
                    + ". Update it, or turn it off until there's a fixed version.", Ui.WARN));
        }
        if (m.update != null) {
            Ui.text(detail, m.updateRepo != null ? "Version " + m.update + " is in " + m.updateRepo + "'s releases (signed by the same author; "
                    + "not reviewed for the catalogue)." : "Version " + m.update + " is in the catalogue.", 17, false, Ui.GREEN);
            Ui.button(detail, "Update to " + m.update, true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CatalogFlow.start(a, java.util.Arrays.asList(m.id), true, new CatalogFlow.Done() {
                        @Override
                        public void installed(String output) {
                            a.message("Updated " + m.name, MainActivity.readable(output));
                            load();
                            a.plan();
                        }

                        @Override
                        public void failed(String output) {
                            a.message("Not updated", output);
                        }

                        @Override
                        void lost(String message) {
                            a.message("Still updating", message);
                            a.plan();   // waits for the engine, then shows what changed
                        }
                    });
                }
            });
        }
        if (!m.requires.isEmpty()) Ui.text(detail, "Needs " + join(m.requires.toArray(new String[0])).replace("  ·  ", ", "), 15, false, Ui.GREY);
        for (String[] o : m.optional) {   // mods it does more with: what each adds, and whether it's here
            Mod other = null;
            for (Mod x : mods) if (x.id.equals(o[0])) other = x;
            String state = other == null ? "not installed" : other.enabled ? "on" : "off";
            Ui.text(detail, "Works with " + (other == null ? o[0] : other.name) + " (" + state + ")"
                    + (o[1].isEmpty() ? "" : ": " + o[1]), 16, false, other != null && other.enabled ? Ui.TEXT : Ui.GREY);
        }
        if (m.listed || m.repo != null) updatesFrom(m);

        if (!rows.isEmpty()) {
            Ui.line(detail);
            Ui.heading(detail, "Hook points and car commands");
            pointRows(rows, false);
        }

        Ui.line(detail);
        Ui.heading(detail, "Settings");
        LinearLayout settings = Ui.column(a);   // filled when they're read
        detail.addView(settings);
        a.form = new SettingsForm(a, settings, m.id, new Runnable() {
            @Override
            public void run() {
                a.refreshStatus();
            }
        });
        a.form.load();

        Ui.gap(detail, 12);
        LinearLayout buttons = Ui.row(a);
        Ui.button(buttons, "View log", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLog(m);
            }
        });
        Ui.button(buttons, "What it changes", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChanges(m);
            }
        });
        View fill = new View(a);
        buttons.addView(fill, new LinearLayout.LayoutParams(0, 1, 1));
        Ui.button(buttons, "Remove", Ui.DANGER, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRemove(m);
            }
        });
        detail.addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** the most rows shown before "Show all" */
    static final int FEW = 8;

    /**
     * The rows: all of them when there are few or the owner asked; else the ones that don't load
     * as asked (limited, never runs here, off) and the car commands, then a line saying the rest
     * load, with Show all.
     */
    void pointRows(final List<ModFacts.Row> rows, boolean all) {
        final LinearLayout box = Ui.column(a);
        detail.addView(box, detail.getChildCount());
        int loaded = 0;
        boolean checking = false;
        for (ModFacts.Row r : rows) {
            boolean point = !"Command".equals(r.kind);
            if (all || rows.size() <= FEW || !point || r.level > 0 && r.level != 4) pointRow(box, r);
            else loaded++;
            if (r.level == 4) checking = true;
        }
        if (loaded == 0) return;
        LinearLayout more = Ui.row(a);
        more.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 4));
        TextView t = Ui.text(more, checking ? "Checking " + loaded + " hook points…"
                : (loaded == rows.size() ? "All " : "The other ") + loaded + " hook points load here.", 19, false, checking ? Ui.GREY : Ui.GREEN);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Ui.button(more, "Show all " + rows.size(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                box.removeAllViews();
                int at = detail.indexOfChild(box);
                detail.removeView(box);
                LinearLayout full = Ui.column(a);
                detail.addView(full, at);
                for (ModFacts.Row r : rows) pointRow(full, r);
            }
        });
        box.addView(more);
    }

    /** a plan arrived: the list's states and the open mod's stats and rows can change (not while a setting is being typed) */
    void planArrived() {
        if (mods.isEmpty()) return;
        drawList();
        if (a.form != null && a.form.unsaved()) return;
        for (Mod m : mods) if (m.id.equals(chosen)) show(m);
    }

    /** a hook point or car command: its name and kind, its id, a tag, its state here */
    void pointRow(LinearLayout detail, ModFacts.Row r) {
        LinearLayout row = Ui.row(a);
        row.setMinimumHeight(Ui.dp(a, 64));
        row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        LinearLayout t = Ui.column(a);
        TextView n = Ui.text(t, r.name + "  \u00b7  " + r.kind, 20, false, Ui.TEXT);
        n.setPadding(0, 0, 0, 0);
        TextView id = Ui.text(t, r.id, 17, false, Ui.GREY);
        id.setPadding(0, 0, 0, 0);
        id.setSingleLine(true);
        id.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (r.tag != null) {
            TextView tag = Ui.text(row, r.tag, 18, false, Ui.WARN);
            tag.setBackground(Ui.box(a, android.graphics.Color.rgb(58, 50, 32), 0, 8));
            tag.setPadding(Ui.dp(a, 12), Ui.dp(a, 4), Ui.dp(a, 12), Ui.dp(a, 4));
            ((LinearLayout.LayoutParams) tag.getLayoutParams()).rightMargin = Ui.dp(a, 14);
        }
        int c = r.level == 0 ? Ui.ACCENT : r.level == 1 ? Ui.WARN : r.level == 5 ? Ui.TEXT : Ui.GREY;
        TextView st = Ui.text(row, r.state, 19, r.level == 1, c);
        st.setPadding(0, 0, 0, 0);
        detail.addView(row);
        View rule = new View(a);
        rule.setBackgroundColor(Ui.LINE);
        detail.addView(rule, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(a, 2))));
    }

    /** the mod's log: HMG-API's lines for it, then its services' last lines */
    void showLog(final Mod m) {
        final LinearLayout box = Ui.column(a);
        final TextView log = Ui.mono(box);
        log.setText("Loading…");
        new Ui.Ask(a).setTitle(m.name + ": log").setView(box).setPositiveButton("Close", null).show();
        new Ui.Job<String>() {
            @Override
            String work() throws Exception {
                StringBuilder s = new StringBuilder();
                for (String l : Hmgapid.call("log").output.split("\n")) {
                    int i = l.indexOf("[" + m.id + "] ");
                    if (i >= 0) s.append(LogsTab.time(l)).append("  ").append(l.substring(i + m.id.length() + 3)).append('\n');
                }
                for (String sv : m.services) {
                    Hmgapid.Result r = Hmgapid.call("service-log", m.id, sv);
                    if (r.code != 0) continue;
                    String[] ls = r.output.split("\n");
                    s.append("\n\u2014 service ").append(sv).append(" \u2014\n");
                    for (int i = Math.max(0, ls.length - 40); i < ls.length; i++) s.append(ls[i]).append('\n');
                }
                return s.toString().trim();
            }

            @Override
            void done(String r, Exception e) {
                log.setText(e != null ? "Can't read the log: " + e.getMessage() : r.isEmpty() ? "Nothing logged yet." : tail(r, 120));
            }
        }.start(a);
    }

    /** what the mod changes on this car, from the last plan: files, settings, and the rest it asks for */
    void showChanges(Mod m) {
        LinearLayout box = Ui.column(a);
        String plan = MainActivity.lastPlan;
        if (plan == null) {
            Ui.text(box, "HMG-API hasn't checked yet: open this again in a moment.", 19, false, Ui.GREY);
        } else {
            List<String> files = ModFacts.files(plan, m.id), settings = new ArrayList<String>(), other = new ArrayList<String>();
            for (String l : ModFacts.lines(plan, m.id)) {
                String w = l.split(" ", 2)[0];
                String rest = l.substring(w.length()).trim().replaceAll(" -> [0-9a-f]{32}", "");
                if (w.equals("setting")) settings.add(rest);
                else if (!w.equals("change") && !w.equals("update") && !w.equals("same") && !w.equals("wrote") && !w.equals("hooks")
                        && !w.equals("ok")) other.add(l.trim().replaceAll(" +", " "));
            }
            if (m.hotspot) other.add("the Wi-Fi hotspot, turned on for it");
            group(box, "System files", files);
            group(box, "Settings", settings);
            group(box, "Also", other);
            if (files.isEmpty() && settings.isEmpty() && other.isEmpty()) {
                Ui.text(box, m.name + " changes no system file or setting on this car.", 19, false, Ui.GREY);
            }
            Ui.text(box, "Everything here goes back to stock when the mod is removed and the changes are applied.", 17, false, Ui.GREY);
        }
        new Ui.Ask(a).setTitle("What " + m.name + " changes").setView(box).setPositiveButton("Close", null).show();
    }

    private void group(LinearLayout box, String head, List<String> lines) {
        if (lines.isEmpty()) return;
        Ui.heading(box, head + "  (" + lines.size() + ")");
        LinearLayout k = Ui.card(box);
        for (String l : lines) Ui.text(k, l, 18, false, Ui.TEXT);
    }

    /** where the mod's updates come from: the catalogue, its own GitHub releases, or nowhere (engine update-source) */
    void updatesFrom(final Mod m) {
        Ui.line(detail);
        Ui.heading(detail, "Updates");
        String repo = m.repo == null ? null : m.repo.replace("https://github.com/", "");
        Ui.text(detail, "catalogue".equals(m.source) ? "From HMG-API's catalogue." + (repo != null ? " Its own releases (" + repo + ") can be followed instead, "
                + "for example to test a new version before it's listed." : "")
                : "releases".equals(m.source) ? "From " + repo + "'s releases on GitHub" + (m.listed ? ", instead of the catalogue." : ": it isn't in "
                + "the catalogue.") + " Only a release signed with the same author key as the installed version is offered."
                : "Off: HMG-API doesn't check for updates of " + m.name + ".", 16, false, Ui.GREY);
        LinearLayout row = Ui.row(a);
        if (m.listed && !"catalogue".equals(m.source)) source(row, m, "From the catalogue", "catalogue");
        if (repo != null && !"releases".equals(m.source)) source(row, m, "From its releases", "releases");
        if (!"off".equals(m.source)) source(row, m, "Don't check", "off");
        if (m.choice != null) source(row, m, "Default", "default");
        detail.addView(row);
    }

    private void source(LinearLayout row, final Mod m, String label, final String to) {
        Ui.button(row, label, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Ui.Job<Hmgapid.Result>() {
                    @Override
                    Hmgapid.Result work() throws Exception {
                        return Hmgapid.call("engine", "update-source", m.id, to);
                    }

                    @Override
                    void done(Hmgapid.Result r, Exception e) {
                        if (e != null || r.code != 0) a.message("Not changed", e != null ? e.getMessage() : MainActivity.readable(r.output));
                        else android.widget.Toast.makeText(a, MainActivity.readable(r.output).trim(), android.widget.Toast.LENGTH_LONG).show();
                        load();
                    }
                }.start(a);
            }
        });
    }

    private static java.util.Map<String, String> aliases;

    /** old hook point id -> new (core/hookpoints-aliases.json, packed as an asset), read once */
    static synchronized java.util.Map<String, String> aliases(android.content.Context c) {
        if (aliases != null) return aliases;
        java.util.Map<String, String> m = new java.util.HashMap<String, String>();
        try {
            java.io.InputStream in = c.getAssets().open("hookpoints-aliases.json");
            try {
                JSONObject j = new JSONObject(new String(UsbFolders.readAll(in), "UTF-8"));
                for (java.util.Iterator<String> it = j.keys(); it.hasNext(); ) {
                    String k = it.next();
                    m.put(k, j.optString(k));
                }
            } finally {
                in.close();
            }
        } catch (Exception e) {
            // none packed: ids as the mod names them
        }
        return aliases = m;
    }

    static String join(String... parts) {
        StringBuilder s = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) s.append(s.length() > 0 ? "  ·  " : "").append(p);
        return s.toString();
    }

    static String tail(String s, int lines) {
        String[] ls = s.split("\n");
        if (ls.length <= lines) return s;
        StringBuilder b = new StringBuilder();
        for (int i = ls.length - lines; i < ls.length; i++) b.append(ls[i]).append('\n');
        return b.toString().trim();
    }

    /** A mod off the head unit: its folder goes now; what it changed goes back to stock with the next apply. */
    void confirmRemove(final Mod m) {
        List<String> need = new ArrayList<String>();
        for (Mod o : mods) if (o.requires.contains(m.id)) need.add(o.name);
        new Ui.Ask(a)
                .setTitle("Remove " + m.name + "?")
                .setMessage((need.isEmpty() ? "" : join(need.toArray(new String[0])).replace("  ·  ", ", ") + (need.size() == 1 ? " needs" : " need")
                        + " it: " + (need.size() == 1 ? "it" : "they") + " won't load until it's installed again.\n\n")
                        + "Everything it changed goes back to stock when you apply the changes. Its settings are kept "
                        + "in case you install it again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        new Ui.Job<Hmgapid.Result>() {
                            @Override
                            Hmgapid.Result work() throws Exception {
                                return Hmgapid.call("engine", "remove", m.id);
                            }

                            @Override
                            void done(Hmgapid.Result r, Exception e) {
                                if (e != null || r.code != 0) {
                                    a.message("Couldn't remove " + m.name, e != null ? e.getMessage() : MainActivity.readable(r.output));
                                    return;
                                }
                                if (m.hasCode) a.needRestart();
                                else a.refreshStatus();
                                chosen = null;
                                load();
                            }
                        }.start(a);
                    }
                })
                .show();
    }
}
