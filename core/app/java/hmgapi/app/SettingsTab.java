package hmgapi.app;

import android.content.DialogInterface;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;

/**
 * HMG-API's own settings, by category, each a page of cards on the glow: Vehicle (the owner's
 * switches for mods' commands, the parked rule), Wi-Fi (the car's Wi-Fi, home Wi-Fi), Phone
 * projection (what mods set), Updates (the automatic check, the car's own over-the-air updates,
 * a USB stick), Hook map (this car's map, checks, mapping it from its own files), Safety (safe
 * mode, the boot guard, what no mod may touch), Recovery stick (engine rescue-stick), Uninstall
 * (engine uninstall-hmgapi), About. The
 * switches are kept by hmgapid (allow <name>).
 */
final class SettingsTab {
    static final String[] CATS = { "Vehicle", "Wi-Fi", "Phone projection", "Updates", "Hook map", "Safety", "Recovery stick", "Uninstall", "About" };
    final MainActivity a;
    LinearLayout cats, page;
    static final int UPDATES = 3, SAFE = 5;   // CATS: Updates; Safety (safe mode, what no mod may touch)
    static int current;   // the category shown last, kept while the app runs

    SettingsTab(MainActivity a) {
        this.a = a;
    }

    View view() {
        LinearLayout root = Ui.row(a);
        root.setGravity(0);
        LinearLayout side = Ui.panel(Ui.column(a), 16);
        cats = Ui.scrolling(side, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        // nine categories: they fit at 720 px tall, and a shorter screen scrolls, with its scrollbar
        // kept (it only shows when the list doesn't fit) so it's clear there's more
        ((View) cats.getParent()).setScrollbarFadingEnabled(false);
        root.addView(side, new LinearLayout.LayoutParams(Ui.wide(a, 360, 0.25f), LinearLayout.LayoutParams.MATCH_PARENT));
        // the page: its cards straight on the glow, as in the design
        LinearLayout right = Ui.column(a);
        page = Ui.scrolling(right, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        rl.leftMargin = Ui.dp(a, 24);
        root.addView(right, rl);
        show(current);
        return root;
    }

    void show(int n) {
        if (n < 0 || n >= CATS.length) n = 0;
        current = n;
        cats.removeAllViews();
        for (int i = 0; i < CATS.length; i++) {
            final int k = i;
            TextView t = Ui.text(cats, CATS[i], 21, i == n, i == n ? Ui.GREEN : Ui.TEXT);
            t.setPadding(Ui.dp(a, 22), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));   // 9 rows of ~52 px: they fit under the header at 720
            t.setBackground(i == n ? Ui.cardBack(a, true) : null);
            LinearLayout.LayoutParams tl = (LinearLayout.LayoutParams) t.getLayoutParams();
            tl.bottomMargin = Ui.dp(a, 2);
            t.setLayoutParams(tl);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    show(k);
                }
            });
        }
        page.removeAllViews();
        Ui.title(page, CATS[n]).setPadding(0, 0, 0, Ui.dp(a, 8));
        String c = CATS[n];
        if ("Vehicle".equals(c)) vehicle();
        else if ("Wi-Fi".equals(c)) new HomeWifiPage(a, this).show();
        else if ("Phone projection".equals(c)) projection();
        else if ("Updates".equals(c)) updates();
        else if ("Hook map".equals(c)) hookMap();
        else if ("Safety".equals(c)) safeMode();
        else if ("Recovery stick".equals(c)) recovery();
        else if ("Uninstall".equals(c)) uninstall();
        else about();
    }

    // ---- the pages' parts: cards, a switch with its title and words, two cards side by side, facts

    /** a card on the page (a panel, as in the design) */
    LinearLayout card(LinearLayout parent) {
        LinearLayout k = Ui.column(a);
        k.setBackground(Ui.panelBack(a));
        k.setPadding(Ui.dp(a, 26), Ui.dp(a, 20), Ui.dp(a, 26), Ui.dp(a, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(a, 16);
        parent.addView(k, lp);
        return k;
    }

    /** two cards side by side, the same height */
    LinearLayout[] pair(LinearLayout parent) {
        LinearLayout row = Ui.row(a);
        row.setGravity(0);
        row.setBaselineAligned(false);
        LinearLayout[] k = new LinearLayout[2];
        for (int i = 0; i < 2; i++) {
            k[i] = Ui.column(a);
            k[i].setBackground(Ui.panelBack(a));
            k[i].setPadding(Ui.dp(a, 24), Ui.dp(a, 18), Ui.dp(a, 24), Ui.dp(a, 18));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            if (i == 1) lp.leftMargin = Ui.dp(a, 16);
            row.addView(k[i], lp);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = Ui.dp(a, 16);
        parent.addView(row, rl);
        return k;
    }

    /** a card's title */
    TextView head(LinearLayout parent, String t) {
        TextView v = Ui.text(parent, t, 22, true, Ui.TEXT);
        v.setPadding(0, 0, 0, Ui.dp(a, 2));
        return v;
    }

    /** words under a title */
    TextView note(LinearLayout parent, String t) {
        return Ui.text(parent, t, 19, false, Ui.GREY);
    }

    /** a switch kept by hmgapid (allow name), with its title and words on the left */
    Switch toggle(LinearLayout parent, String title, String about, String name, boolean inverted, Runnable changed) {
        LinearLayout row = Ui.row(a);
        LinearLayout words = Ui.column(a);
        head(words, title);
        if (about != null) note(words, about).setPadding(0, 0, 0, 0);
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Switch sw = Ui.style(new Switch(a));
        sw.setContentDescription(title);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sl.leftMargin = Ui.dp(a, 22);
        row.addView(sw, sl);
        row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        parent.addView(row);
        Ui.allowSwitch(a, sw, name, inverted, changed);
        tapRow(row, sw);
        return sw;
    }

    /** the whole row toggles its switch: the switch alone is a small target */
    static void tapRow(View row, final Switch sw) {
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sw.isEnabled()) sw.toggle();
            }
        });
    }

    /** a line between parts of a card */
    void rule(LinearLayout parent) {
        View v = new View(a);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(a, 2)));
        lp.setMargins(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
        parent.addView(v, lp);
    }

    /** a fact: its name on the left, the value on the right, a line under it */
    void fact(LinearLayout parent, String k, String v) {
        LinearLayout r = Ui.row(a);
        r.setMinimumHeight(Ui.dp(a, 60));
        TextView kt = Ui.text(r, k, 20, false, Ui.GREY);
        kt.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView vt = Ui.text(r, v, 21, true, Ui.TEXT);
        vt.setGravity(android.view.Gravity.END);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f);
        vl.leftMargin = Ui.dp(a, 16);
        vt.setLayoutParams(vl);
        parent.addView(r);
        View line = new View(a);
        line.setBackgroundColor(Ui.LINE);
        parent.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(a, 2))));
    }

    /** a footnote under the cards: a square and a line */
    void footnote(String t, int color) {
        TextView v = Ui.text(page, t, 19, false, Ui.GREY);
        v.setCompoundDrawables(Ui.square(a, color, 12), null, null, null);
        v.setCompoundDrawablePadding(Ui.dp(a, 12));
    }

    // ---- Vehicle

    void vehicle() {
        LinearLayout k = card(page);
        toggle(k, "Ask before a mod's first car command", "The first time a mod uses a car command (seat heat, charge door, ambient "
                + "light…) HMG-API asks you on screen, once per mod and command. Giving back what a mod took (release, stop, off) never asks.",
                "trust_commands", true, null);
        Ui.button(k, "Forget my answers (ask again)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Ui.Job<Hmgapid.Result>() {
                    @Override
                    Hmgapid.Result work() throws Exception {
                        return Hmgapid.call("allow", "commands_reset", "on");
                    }

                    @Override
                    void done(Hmgapid.Result r, Exception e) {
                        a.message("Answers", e == null && r.code == 0 ? "Forgotten: mods ask again." : "Couldn't forget them.");
                    }
                }.start(a);
            }
        });
        parkRule(card(page));
        LinearLayout[] two = pair(page);
        toggle(two[0], "Startup notice", "Lets a mod dismiss the notice the car shows at start, which the driver is meant to read and "
                + "accept. It uses a factory function with no known way to undo it; only in P, once per start.",
                "startup_notice", false, null);
        toggle(two[1], "Ambient light", "Turn on to keep every mod off the light. Mods that change it put your colour or theme and "
                + "brightness back when they let go; a change you make in the car's menu becomes the one they put back.",
                "block_ambient_light", false, null);
    }

    /** the owner's parked rule (hmgapid park-rule): when mods that asked for it put things away */
    static final String[] PARK_VALUES = { "door", "closed", "60", "300" };
    static final String[] PARK_LABELS = { "A door opened, then all closed", "All doors closed", "Closed 1 min", "Closed 5 min" };

    void parkRule(final LinearLayout k) {
        head(k, "When the car is parked");
        note(k, "Mods can tidy up when you park and leave: wireless CarPlay and Android Auto end the phone's session, so your phone "
                + "lets go of the car. Each choice also needs the car off and in P. The head unit stays on for a while after you switch "
                + "off, so \"All doors closed\" is already true while you sit in the car. Switching the car on lets mods bring things back.");
        final LinearLayout holder = Ui.column(a);
        k.addView(holder);
        readParkRule(holder);
    }

    /** read it (the choices greyed out meanwhile); not read: a line saying so, and Try again */
    void readParkRule(final LinearLayout holder) {
        drawParkRule(holder, null, null);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("park-rule");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e == null && r.code == 0) drawParkRule(holder, r.output.trim(), null);
                else drawParkRule(holder, null, e != null ? Hmgapid.unreachable(e) : r.output.trim());
            }
        }.start(a);
    }

    /** now: the rule, or null while it's read or when it couldn't be (failed: why) */
    void drawParkRule(final LinearLayout holder, String now, String failed) {
        holder.removeAllViews();
        final RadioGroup g = Ui.segmented(a, PARK_LABELS, PARK_VALUES, now, false);
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(now != null);   // not read yet: nothing to change
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gl.topMargin = Ui.dp(a, 8);
        holder.addView(g, gl);
        g.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int id) {
                View b = group.findViewById(id);
                if (b == null) return;
                final String to = String.valueOf(b.getTag());
                new Ui.Job<Hmgapid.Result>() {
                    @Override
                    Hmgapid.Result work() throws Exception {
                        return Hmgapid.call("park-rule", to);
                    }

                    @Override
                    void done(Hmgapid.Result r, Exception e) {
                        if (e == null && r.code == 0) {
                            drawParkRule(holder, r.output.trim(), null);
                            return;
                        }
                        // not saved: say so, and show the rule as it is now
                        android.widget.Toast.makeText(a, "Couldn't save it", android.widget.Toast.LENGTH_SHORT).show();
                        readParkRule(holder);
                    }
                }.start(a);
            }
        });
        if (now != null && java.util.Arrays.asList(PARK_VALUES).indexOf(now) < 0) {
            note(holder, "Now: all doors closed for " + now + " s (set with hmgapid park-rule)");
        }
        if (failed != null) {
            TextView t = Ui.text(holder, "Couldn't read the parked rule" + (failed.isEmpty() ? "." : ": " + failed), 18, false, Ui.ERROR);
            t.setPadding(0, Ui.dp(a, 8), 0, 0);
            Ui.button(holder, "Try again", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    readParkRule(holder);
                }
            });
        }
    }

    /** Are HMG-API's hooks running on this car? The update block is one of them. */
    static boolean hooksOn() {
        try {
            JSONObject map = new JSONObject(HmgApiStatus.json).optJSONObject("map");
            return map != null && map.optBoolean("on");
        } catch (Exception e) {   // no status at all: the hooks didn't load
            return false;
        }
    }

    // ---- Phone projection

    void projection() {
        LinearLayout k = card(page);
        head(k, "What mods change in Android Auto and CarPlay");
        note(k, "Each is set in its mod's settings (Mods). Changes take effect the next time the phone connects after a restart.");
        File state = new File("/data/hmgapi/public/state.json");
        try {
            // written at the first mod change or Apply: a fresh install has none yet, and no mod either
            JSONObject p = state.exists() ? new JSONObject(read(state)).optJSONObject("projection") : null;
            if (p == null || p.length() == 0) {
                Ui.text(k, "No mod changes phone projection.", 20, false, Ui.TEXT);
            } else {
                if (p.has("aa_density")) fact(k, "Android Auto density", p.optInt("aa_density") + " dpi (stock 240), set by " + p.optString("aa_density_by"));
                JSONArray rm = p.optJSONArray("aa_sensors_remove");
                if (rm != null) fact(k, "Sensors not offered to the phone", rm.join(", ").replace("\"", ""));
                JSONArray add = p.optJSONArray("aa_sensors_add");
                if (add != null) fact(k, "Sensors offered as well", add.join(", ").replace("\"", ""));
                JSONObject own = p.optJSONObject("aa_sensors_add_patched");
                if (own != null) fact(k, "Sensors offered with a mod's own library patch", own.toString().replaceAll("[{}\"]", "").replace(":", ": ").replace("],", "], "));
                JSONArray raw = p.optJSONArray("aa_raw");
                if (raw != null) fact(k, "Raw sensor data sent by", raw.join(", ").replace("\"", "") + " (with its own library patch)");
                JSONArray ev = p.optJSONArray("events");
                if (ev != null) fact(k, "Apps told about connections", ev.join(", ").replace("\"", ""));
            }
        } catch (Exception e) {
            Ui.text(k, "Can't read HMG-API's state: " + e.getMessage(), 19, false, Ui.ERROR);
        }
        footnote("Wireless CarPlay and Android Auto are a mod too: Mods > Wireless CarPlay + Android Auto.", Ui.ACCENT);
    }

    // ---- Updates

    void updates() {
        LinearLayout k = card(page);
        head(k, "Automatic");
        toggle(k, "Check when home Wi-Fi connects", "At most every 6 hours, and never over the car's mobile data.", "no_update_check", true, null);
        rule(k);
        toggle(k, "Also download mod updates", "Only plain updates: one that needs another mod installed or turned on waits for your "
                + "Update. Nothing downloaded runs before you apply; the version before is kept to go back to.", "auto_stage_updates", false, null);
        rule(k);
        TextView self = note(k, "HMG-API itself is only ever updated when you tap its Update, in P.");
        self.setCompoundDrawables(Ui.square(a, Ui.WARN, 12), null, null, null);
        self.setCompoundDrawablePadding(Ui.dp(a, 12));

        LinearLayout[] two = pair(page);
        LinearLayout car = two[0];
        LinearLayout ch = Ui.row(a);
        head(ch, "The car's own updates").setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        car.addView(ch);
        if (!hooksOn()) {
            Ui.text(car, "HMG-API's hooks aren't running on this car (Hook map), so it isn't blocking over-the-air updates: the car can "
                    + "download and install them. Until the hooks run, the car's own switch counts: Settings > General > Install "
                    + "Infotainment System Updates Automatically.", 19, true, Ui.WARN);
        }
        toggle(car, "Allow over-the-air updates", "Off (the default): HMG-API blocks the car's own over-the-air downloads, so an update "
                + "can't replace what HMG-API and your mods depend on. USB and dealer updates still work. Takes effect at the next restart.",
                "ota_updates", false, new Runnable() {
                    @Override
                    public void run() {
                        a.needRestart();
                    }
                });
        LinearLayout usb = two[1];
        head(usb, "From a USB stick");
        note(usb, "HMG-API releases and mod zips in HMGAPI/updates/ on a USB stick: for a car with no home Wi-Fi, or a mod that isn't "
                + "in the catalogue.");
        Ui.button(usb, "Check the USB stick", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivityForResult(new android.content.Intent(a, UpdatesActivity.class), MainActivity.UPDATES);
            }
        });
        footnote("Updates waiting are in Get mods.", Ui.ACCENT);
    }

    // ---- Hook map

    void hookMap() {
        LinearLayout[] two = pair(page);
        final LinearLayout facts = Ui.column(a);
        two[0].addView(facts);
        Ui.text(facts, "Reading the map…", 19, false, Ui.GREY);
        new Ui.Job<String>() {
            @Override
            String work() throws Exception {
                return Hmgapid.call("engine", "map").output.trim();
            }

            @Override
            void done(String r, Exception e) {
                facts.removeAllViews();
                if (e != null) {
                    Ui.text(facts, Hmgapid.unreachable(e), 19, false, Ui.ERROR);
                    return;
                }
                fact(facts, "This car", MainActivity.subtitle());
                MapLine m = MapLine.parse(r.split("\n")[0]);
                for (String[] f : m.facts()) fact(facts, f[0], f[1]);
            }
        }.start(a);
        Ui.gap(two[0], 8);
        LinearLayout b1 = Ui.row(a);
        Ui.button(b1, "Check the map on this car", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run("Checking the map…", "verify-map");
            }
        });
        Ui.button(b1, "Map this car from its files", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Ui.Ask(a).setTitle("Map this car from its own files?")
                        .setMessage("HMG-API finds its hook points in this car's apps. If HMG-API has no map for this car, or "
                                + "its map doesn't fit this car's software, it keeps this one (\"probed\"); its hooks run after "
                                + "the map check passes and a restart. A Car Report sends it to HMG-API's maintainers.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Map it", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                run("Mapping this car (about a minute)…", "map-car", "--write");
                            }
                        }).show();
            }
        });
        two[0].addView(b1);
        Ui.button(two[0], "Map the points HMG-API's map lacks", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run("Mapping this car's missing points (about a minute)…", "map-car", "--local");
            }
        });
        Runnable restart = new Runnable() {
            @Override
            public void run() {
                a.needRestart();
            }
        };
        toggle(two[1], "Use points mapped on this car", "Points newer than HMG-API's map, found in this car's own apps by name and "
                + "checked here, for readings and mods that only watch. Done after each install or update. Takes effect at the next restart.",
                "no_local_points", true, restart);
        rule(two[1]);
        toggle(two[1], "Try unchecked maps", "For a car HMG-API is new on: every hook may use the points found on this car, not only "
                + "readings and mods that watch; a map that failed its check stays off either way. Your risk: if Android keeps failing "
                + "to start, the boot guard turns hooks off until you reset it (Safety). Takes effect at the next restart.",
                "testing_maps", false, restart);
        footnote("A Car Report sends this car's map and the points mapped on it to HMG-API's maintainers.", Ui.ACCENT);
    }

    // ---- Recovery stick

    /** engine rescue-stick: this unit's stock app_process to HMGAPI-RESCUE/ on the USB stick */
    void recovery() {
        LinearLayout k = card(page);
        head(k, "A stick that brings Android back");
        note(k, "If HMG-API's copy of a core Android file (app_process) is ever lost and the head unit stops at the logo, this stick "
                + "brings it back: it copies this head unit's own stock file to the folder HMGAPI-RESCUE on the stick. Keep the stick; "
                + "if it's ever needed, plug it in and switch the car on. FAT32, exFAT and NTFS sticks work. The stick you installed "
                + "HMG-API with already has it.");
        final TextView msg = Ui.text(k, "", 19, false, Ui.TEXT);
        msg.setVisibility(View.GONE);
        Ui.button(k, "Make a recovery stick", true, new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                v.setEnabled(false);
                msg.setVisibility(View.VISIBLE);
                msg.setText("Writing to the USB stick…");
                new Ui.Job<Hmgapid.Result>() {
                    @Override
                    Hmgapid.Result work() throws Exception {
                        return Hmgapid.call(60000, "engine", "rescue-stick");
                    }

                    @Override
                    void done(Hmgapid.Result r, Exception e) {
                        v.setEnabled(true);
                        if (e != null) {
                            msg.setText("Couldn't make it: " + e.getMessage());
                            return;
                        }
                        StringBuilder t = new StringBuilder(r.code == 0 ? "Done. Keep this stick somewhere safe.\n" : "");
                        for (String l : r.output.split("\n")) if (l.startsWith("rescue-stick: ")) t.append(l.substring(14)).append('\n');
                        msg.setText(t.toString().trim());
                    }
                }.start(a);
            }
        });
        footnote("It writes to every USB stick plugged in, a music stick too (one small folder, nothing else changed), so take out any "
                + "you don't want it on.", Ui.WARN);
    }

    // ---- Uninstall

    /**
     * engine uninstall-hmgapi: the installed uninstaller (/data/hmgapi/uninstall.sh), as the USB
     * stick and adb run it. Its steps show on the progress screen; at the last one this app goes.
     */
    void uninstall() {
        LinearLayout k = card(page);
        head(k, "Uninstall HMG-API");
        note(k, "Takes HMG-API off this head unit. Every file and setting HMG-API or a mod changed goes back to the stock "
                + "bytes, HMG-API's own system files go, the mods' apps are turned off and this app is removed. Then restart "
                + "the head unit. Only with the car in P; it takes a few minutes, so keep the car switched on.");
        rule(k);
        LinearLayout row = Ui.row(a);
        LinearLayout words = Ui.column(a);
        head(words, "Also delete my mods and settings");
        note(words, "Off: your mods, their settings and HMG-API's stock backups stay in HMG-API's folder, so installing "
                + "HMG-API again brings your mods back.").setPadding(0, 0, 0, 0);
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        final Switch purge = Ui.style(new Switch(a));
        purge.setContentDescription("Also delete my mods and settings");
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sl.leftMargin = Ui.dp(a, 22);
        row.addView(purge, sl);
        row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 12));
        k.addView(row);
        tapRow(row, purge);
        Ui.button(k, "Uninstall HMG-API…", Ui.DANGER, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final boolean all = purge.isChecked();
                new Ui.Ask(a).setTitle("Uninstall HMG-API?")
                        .setMessage(all
                                ? "Everything goes back to stock, this app is removed, and your mods and settings are deleted. "
                                        + "This can't be undone."
                                : "Everything goes back to stock and this app is removed. Your mods and settings stay on the "
                                        + "head unit for a later install.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton(all ? "Uninstall and delete" : "Uninstall", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                uninstallInPark(all);
                            }
                        }).show();
            }
        });
        footnote("Something wrong with a mod? Safety > Safe mode turns every mod off without removing anything.", Ui.ACCENT);
        footnote("Without the screen: a USB stick with an empty file named UNINSTALL in its HMGAPI folder (Engineering Mode, "
                + "DSP, Update OTA), or over adb: hmgapi-adb.sh uninstall.", Ui.GREY);
    }

    /**
     * Only in P, checked here and again by the engine (75, 76). The stick and adb only warn out of
     * P, but this is one tap on the screen, maybe while driving. No gear reading on this car: no
     * override here; the owner uses adb or the stick, in P.
     */
    void uninstallInPark(final boolean purge) {
        new Ui.Job<Integer>() {
            @Override
            Integer work() throws Exception {
                Hmgapid.Result r = Hmgapid.call("vehicle", "gear.park");
                return r.code == 0 ? Park.parse(r.output) : -1;
            }

            @Override
            void done(Integer g, Exception e) {
                int v = e != null || g == null ? -1 : g;
                if (v == 1) runUninstall(purge);
                else if (v == 0) Park.notParked(a, "Uninstalling HMG-API");
                else gearUnknown();
            }
        }.start(a);
    }

    void gearUnknown() {
        a.message("Can't check that the car is in P",
                "HMG-API can't read the gear on this car, and it only uninstalls from the screen in P. Two other ways, "
                        + "with the car in P:\n\n- over adb: hmgapid engine uninstall-hmgapi --gear-unknown-ok (add --purge to delete "
                        + "your mods and settings too)\n- a USB stick with an empty file named UNINSTALL in its HMGAPI folder "
                        + "(Engineering Mode, DSP, Update OTA)\n\nNothing was changed.");
    }

    void runUninstall(final boolean purge) {
        final long since = System.currentTimeMillis() - 2000;
        ProgressActivity.openFor(a, since);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return purge ? Hmgapid.call(900000, "engine", "uninstall-hmgapi", "--purge")
                        : Hmgapid.call(900000, "engine", "uninstall-hmgapi");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                // at its last step the uninstaller removes this app: usually nothing is left to answer
                if (e != null) {
                    a.message("Lost contact while uninstalling", e.getMessage() + ". The uninstaller finishes on its own; "
                            + "restart the head unit once it's done.");
                    return;
                }
                if (!ProgressActivity.startedSince(since)) {
                    // it stopped before its first step, whatever the code (not in P, another run, no
                    // uninstaller, the root check): the screen would wait on "Starting…" over this answer,
                    // so back here. A failure partway stays on the progress screen, which names the step
                    a.startActivity(new Intent(a, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    if (r.code == Park.NOT_PARKED) Park.notParked(a, "Uninstalling HMG-API");
                    else if (r.code == Park.UNKNOWN) gearUnknown();
                    else if (r.code == UpdatesActivity.LOCK_HELD || r.code == 4)
                        a.message("Not uninstalled", "Something else HMG-API runs (an apply, an install, an update) hasn't "
                                + "finished. Nothing was changed: try again once it has.");
                    else a.message("Not uninstalled", r.output.trim());
                    return;
                }
                a.message(r.code == 0 ? "HMG-API uninstalled" : "Not uninstalled", r.output.trim());
                if (r.code == 0) a.needRestart();
            }
        }.start(a);
    }

    // ---- About

    void about() {
        String v;
        try {
            v = new JSONObject(HmgApiStatus.json).optString("hmgapi");
        } catch (Exception e) {
            v = "?";
        }
        LinearLayout row = Ui.row(a);
        row.setGravity(0);
        row.setBaselineAligned(false);
        LinearLayout logo = Ui.column(a);
        logo.setBackground(Ui.panelBack(a));
        logo.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        logo.setPadding(Ui.dp(a, 28), Ui.dp(a, 30), Ui.dp(a, 28), Ui.dp(a, 26));
        Rail.Mark mark = new Rail.Mark(a);
        logo.addView(mark, new LinearLayout.LayoutParams(Ui.dp(a, 130), Ui.dp(a, 130)));
        TextView name = Ui.text(logo, "HMG-API", 28, true, Ui.TEXT);
        name.setGravity(android.view.Gravity.CENTER);
        TextView about = note(logo, "Mods for Gen5W head units. Installs from a USB stick (updates also over adb and from the app), "
                + "and every change it makes to the head unit can be put back to stock.");
        about.setGravity(android.view.Gravity.CENTER);
        row.addView(logo, new LinearLayout.LayoutParams(Ui.wide(a, 420, 0.22f), LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout facts = Ui.column(a);
        facts.setBackground(Ui.panelBack(a));
        facts.setPadding(Ui.dp(a, 26), Ui.dp(a, 12), Ui.dp(a, 26), Ui.dp(a, 12));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        fl.leftMargin = Ui.dp(a, 16);
        row.addView(facts, fl);
        page.addView(row);
        fact(facts, "Version", "HMG-API " + v);
        fact(facts, "License", "AGPL-3.0 (mods have their own)");
        fact(facts, "Source and help", "github.com/Open-HMG/HMG-API");
        fact(facts, "Guides", "github.com/Open-HMG/HMG-API/wiki");
        fact(facts, "Support the project", "github.com/Open-HMG/HMG-API/wiki/Support");
    }

    // ---- Safety

    /**
     * The car's safety functions no mod may touch (hmgapi.engine.Protected, no override): from the
     * last engine plan's "safety process" lines when there is one, else the list as built in.
     */
    static java.util.List<String> offLimits(String plan) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (plan != null) {
            for (String l : plan.split("\n")) {
                if (!l.startsWith("safety ")) continue;
                String t = l.replaceFirst("^safety +", "").replaceFirst(" \\(no mod, built in\\)$", "");
                int c = t.indexOf(": ");
                if (!t.startsWith("process ") || c < 0) continue;   // the apps; their classes and points say the same in code terms
                t = t.substring(c + 2);
                out.add(t.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + t.substring(1));
            }
        }
        if (out.isEmpty()) {
            out.add("The rear camera, 360 view (AVM/SVM) and parking guide lines");
            out.add("The emergency call (eCall)");
            out.add("Telematics: SOS and crash calls");
        }
        return new java.util.ArrayList<String>(out);
    }
    void safeMode() {
        JSONObject st = MainActivity.publicState();
        boolean on = st.optBoolean("safe");
        if (on && st.optString("safe_why").startsWith("boot guard")) {
            Ui.text(page, "HMG-API turned safe mode on by itself: Android failed to start several times in a row. Turn off or "
                    + "remove the mod you added or changed last (Mods), then turn safe mode off and restart.", 17, true, Ui.WARN);
        }
        // safe mode: a card with the switch
        LinearLayout card = card(page);
        LinearLayout top = Ui.row(a);
        LinearLayout words = Ui.column(a);
        Ui.text(words, "Safe mode", 23, true, Ui.TEXT).setPadding(0, 0, 0, 0);
        Ui.text(words, "Turns every mod off at once without removing anything: no mod's hooks (from the next restart), services, apps "
                + "or network rules; adb stays reachable. HMG-API and this app stay on. Use it to see whether a mod is behind a problem. "
                + "Changes mods made to system files stay as they are: Remove a mod, or uninstall, to put those back.",
                19, false, Ui.GREY);
        top.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        final Switch sw = Ui.style(new Switch(a));
        sw.setContentDescription("Safe mode");
        LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        swl.leftMargin = Ui.dp(a, 22);
        top.addView(sw, swl);
        card.addView(top);
        tapRow(top, sw);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, final boolean checked) {
                sw.setEnabled(false);
                new Ui.Job<Hmgapid.Result>() {
                    @Override
                    Hmgapid.Result work() throws Exception {
                        return Hmgapid.call(120000, "engine", "safe", checked ? "on" : "off");
                    }

                    @Override
                    void done(Hmgapid.Result r, Exception e) {
                        boolean ok = e == null && r.code == 0;
                        a.message(ok ? (checked ? "Safe mode on" : "Safe mode off") : "Didn't work", e != null ? Hmgapid.unreachable(e) : r.output.trim());
                        if (ok && r.output.contains("restart the head unit")) a.needRestart();
                        else a.refreshStatus();
                        show(current);
                    }
                }.start(a);
            }
        });

        // two cards side by side: the boot guard's state, what no mod may touch
        LinearLayout two = Ui.row(a);
        two.setGravity(0);
        two.setBaselineAligned(false);
        LinearLayout guard = Ui.column(a);
        guard.setBackground(Ui.panelBack(a));
        guard.setPadding(Ui.dp(a, 22), Ui.dp(a, 18), Ui.dp(a, 22), Ui.dp(a, 18));
        two.addView(guard, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        LinearLayout limits = Ui.column(a);
        limits.setBackground(Ui.panelBack(a));
        limits.setPadding(Ui.dp(a, 22), Ui.dp(a, 18), Ui.dp(a, 22), Ui.dp(a, 18));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        ll.leftMargin = Ui.dp(a, 16);
        two.addView(limits, ll);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = Ui.dp(a, 10);
        page.addView(two, tl);

        LinearLayout gh = Ui.row(a);
        Ui.text(gh, "Boot guard", 22, true, Ui.TEXT).setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        final TextView state = Ui.pill(gh, "Checking", Ui.GREY);
        guard.addView(gh);
        final TextView guardText = Ui.text(guard, "", 19, false, Ui.GREY);
        final android.widget.Button reset = Ui.button(guard, "Reset and restart…", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // the reset restarts the head unit (hooks come back with the next boot): ask first, as the banner does
                new Ui.Ask(a).setTitle("Reset the boot guard?")
                        .setMessage("The head unit restarts and the hooks are back on after it. Turn off or remove the mod "
                                + "you added or changed last first: if Android fails again, the guard turns them off again.")
                        .setNegativeButton("Not now", null)
                        .setPositiveButton("Reset and restart", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                a.resetBootGuard();
                            }
                        }).show();
            }
        });
        reset.setEnabled(false);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("engine", "boot-guard");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e != null || r.code != 0) {
                    guardText.setText("Can't read it: " + (e != null ? Hmgapid.unreachable(e) : r.output.trim()));
                    return;
                }
                boolean tripped = r.output.contains("boot guard: tripped");
                String why = null;
                StringBuilder counts = new StringBuilder();
                for (String l : r.output.split("\n")) {
                    if (l.startsWith("why: ")) why = l.substring(5);
                    else if (l.startsWith("starts ")) counts.append(counts.length() > 0 ? "\n" : "").append(l.substring(0, 1).toUpperCase(java.util.Locale.ROOT))
                            .append(l.substring(1));
                }
                ((LinearLayout) state.getParent()).removeView(state);
                Ui.pill((LinearLayout) guard.getChildAt(0), tripped ? "Hooks off" : "OK", tripped ? Ui.ERROR : Ui.ACCENT);
                guardText.setText((tripped ? "Android failed to start with mods" + (why != null ? ": " + why : "") + ". Turn off or remove "
                        + "the mod you changed last, then reset: hooks are back after the restart.\n" : "Android started normally. "
                        + "If it keeps failing with mods, safe mode comes on first; if that fails too, hooks stay off until you reset it.\n")
                        + counts);
                reset.setEnabled(tripped);
            }
        }.start(a);

        LinearLayout lh = Ui.row(a);
        Ui.text(lh, "Off limits to every mod", 22, true, Ui.TEXT);
        limits.addView(lh);
        for (String l : offLimits(MainActivity.lastPlan)) {
            TextView c = Ui.text(limits, l, 18, false, Ui.TEXT);
            c.setBackground(Ui.box(a, android.graphics.Color.argb(13, 255, 255, 255), 0, 10));
            c.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
            LinearLayout.LayoutParams cl = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (cl == null) cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cl.width = LinearLayout.LayoutParams.WRAP_CONTENT;
            cl.topMargin = Ui.dp(a, 8);
            c.setLayoutParams(cl);
        }
        Ui.text(limits, "No mod loads in these and none hooks their code, and there's no override.", 19, false, Ui.GREY);

        Ui.text(page, "Without the screen, over adb: adb shell \"hmgapid engine safe on\" (or off).", 17, false, Ui.GREY);
    }
    void run(String waiting, final String... cmd) {
        final android.app.Dialog wait = new Ui.Ask(a).setMessage(waiting).setCancelable(false).show();
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                String[] c = new String[cmd.length + 1];
                c[0] = "engine";
                System.arraycopy(cmd, 0, c, 1, cmd.length);
                return Hmgapid.call(600000, c);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                wait.dismiss();
                a.message(e != null || r.code != 0 ? "Didn't work" : "Done", e != null ? e.getMessage() : r.output.trim());
                if (e == null && r.code == 0) a.needRestart();
                show(current);
            }
        }.start(a);
    }
    static String read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            return new String(b, 0, n, "UTF-8");
        } finally {
            in.close();
        }
    }
}
