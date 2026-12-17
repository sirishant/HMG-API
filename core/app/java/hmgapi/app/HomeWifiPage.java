package hmgapi.app;

import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings > Wi-Fi, Home Wi-Fi: the owner's switch, the saved networks (Android's own Wi-Fi config), the
 * networks seen last time home Wi-Fi was on, add and forget. Everything goes through hmgapid wifi
 * (the keeper's script, as root); a key is only ever sent to it, never shown or logged. Typing a
 * key needs the car in P.
 */
final class HomeWifiPage {
    final MainActivity a;
    final SettingsTab tab;
    final LinearLayout page;
    LinearLayout saved, found;

    HomeWifiPage(MainActivity a, SettingsTab tab) {
        this.a = a;
        this.tab = tab;
        this.page = tab.page;
    }

    /**
     * The page, as in the design: Home Wi-Fi (the switch, where it is now, Connect now with its time
     * limit), saved networks and those seen last time side by side, the car's Wi-Fi switch, and the
     * mobile data rule.
     */
    void show() {
        LinearLayout k = tab.card(page);
        tab.toggle(k, "Home Wi-Fi", "When the car has been off for 30 seconds, the head unit joins your home Wi-Fi, for the catalogue "
                + "and updates. The car's Wi-Fi for wireless CarPlay and Android Auto goes off meanwhile and comes back when you switch on. "
                + "Only HMG-API and mods that ask use it. Turning it on needs applying and a restart.", "home_wifi", false, new Runnable() {
                    @Override
                    public void run() {
                        a.needRestart();   // the car's Wi-Fi client feature: one file, read at boot
                        a.plan();
                    }
                });
        tab.rule(k);
        String now = now();
        boolean up = now.startsWith("connected");
        LinearLayout state = Ui.row(a);
        state.addView(Ui.dot(a, up ? Ui.ACCENT : Ui.GREY, 12));
        LinearLayout words = Ui.column(a);
        Ui.text(words, "Now: " + now, 20, true, Ui.TEXT).setPadding(0, 0, 0, 0);
        Ui.text(words, up ? "Wireless CarPlay and Android Auto are off until this ends." : "Wireless CarPlay and Android Auto work as usual.",
                18, false, Ui.GREY).setPadding(0, 0, 0, 0);
        state.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        final SharedPreferences prefs = a.getSharedPreferences("hmgapi", Context.MODE_PRIVATE);
        final CheckBox limit = Ui.style(new CheckBox(a));
        limit.setText("Turn off after");
        limit.setTextColor(Ui.GREY);
        Ui.size(limit, 18);
        limit.setChecked(prefs.getBoolean("wifi_now_timer", true));
        state.addView(limit);
        final EditText minutes = Ui.field(a, "");
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        minutes.setGravity(android.view.Gravity.CENTER);
        minutes.setText(String.valueOf(prefs.getInt("wifi_now_minutes", 30)));
        minutes.setEnabled(limit.isChecked());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(Ui.dp(a, 90), Ui.dp(a, 54));
        ml.setMargins(Ui.dp(a, 8), 0, Ui.dp(a, 8), 0);
        state.addView(minutes, ml);
        Ui.text(state, "min", 18, false, Ui.GREY).setPadding(0, 0, Ui.dp(a, 14), 0);
        limit.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                minutes.setEnabled(on);
                prefs.edit().putBoolean("wifi_now_timer", on).apply();
            }
        });
        Ui.button(state, up ? "Back to the car's Wi-Fi" : "Connect now", !up, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (now().startsWith("connected")) {
                    request("back", null);
                    return;
                }
                if (!limit.isChecked()) {
                    request("now", "0");
                    return;
                }
                int m = -1;
                try {
                    m = Integer.parseInt(minutes.getText().toString().trim());
                } catch (NumberFormatException e) {
                    // left at -1: refused below
                }
                if (m < 1 || m > 240) {
                    a.message("Home Wi-Fi", "Minutes: 1 to 240. Untick the box for no time limit.");
                    return;
                }
                prefs.edit().putInt("wifi_now_minutes", m).apply();
                request("now", String.valueOf(m));
            }
        });
        k.addView(state);
        tab.note(k, "Connect now works in P, until you shift out of P, tap Back, the head unit restarts, or the minutes are up. You can "
                + "leave this app meanwhile.");

        LinearLayout[] two = tab.pair(page);
        LinearLayout sh = Ui.row(a);
        tab.head(sh, "Saved networks").setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Ui.button(sh, "Add a network", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                add();
            }
        });
        two[0].addView(sh);
        saved = Ui.column(a);
        two[0].addView(saved);
        tab.note(two[0], "Typing a key needs the car in P. Keys are only sent to HMG-API, never shown or logged.");
        tab.head(two[1], "Seen last time");
        tab.note(two[1], "while home Wi-Fi was on (it looks while the car is off)").setPadding(0, 0, 0, Ui.dp(a, 6));
        found = Ui.column(a);
        two[1].addView(found);

        LinearLayout car = tab.card(page);
        tab.toggle(car, "Turn on the car's Wi-Fi", "On (the default): HMG-API makes sure the car's Wi-Fi can be used: it turns on the "
                + "hotspot feature (some cars ship with it off, so their Wi-Fi never powers up) and the car's own Wi-Fi client. Nothing "
                + "connects until you or a mod use it. Off: Wi-Fi stays as the car had it, and mods that need it may not work. Needs "
                + "applying and a restart.", "no_base_state", true, new Runnable() {
                    @Override
                    public void run() {
                        a.needRestart();   // feature files: read at boot
                        a.plan();
                    }
                });
        tab.footnote("Mods never use the car's mobile data, DNS included: only home Wi-Fi, for the mods that ask. To let one mod use it "
                + "anyway, at your own risk, list it in hmgapi.json overrides.allow_cellular.", Ui.GREY);
        loadSaved();
        scan();
    }

    /** signal strength as four bars growing in height, lit up to the strength */
    View bars(int dbm) {
        int n = dbm >= -55 ? 4 : dbm >= -65 ? 3 : dbm >= -75 ? 2 : 1;
        LinearLayout b = Ui.row(a);
        b.setGravity(android.view.Gravity.BOTTOM);
        for (int i = 0; i < 4; i++) {
            View v = new View(a);
            v.setBackground(Ui.box(a, i < n ? Ui.ACCENT : android.graphics.Color.rgb(43, 58, 49), 0, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 8), Ui.dp(a, 10 + i * 6));
            lp.rightMargin = Ui.dp(a, 3);
            b.addView(v, lp);
        }
        b.setContentDescription("Signal " + n + " of 4");
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(a, 30));
        bl.rightMargin = Ui.dp(a, 16);
        b.setLayoutParams(bl);
        return b;
    }

    /** a network's row: [bars,] its name and what it is, then its button */
    LinearLayout netRow(LinearLayout list, View lead, String name, String sub, boolean dim) {
        LinearLayout row = Ui.row(a);
        row.setMinimumHeight(Ui.dp(a, 64));
        if (lead != null) row.addView(lead);
        LinearLayout w = Ui.column(a);
        Ui.text(w, name, 21, true, dim ? Ui.GREY : Ui.TEXT).setPadding(0, 0, 0, 0);
        if (sub != null) Ui.text(w, sub, 18, false, Ui.GREY).setPadding(0, 0, 0, 0);
        row.addView(w, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        list.addView(row);
        View line = new View(a);
        line.setBackgroundColor(Ui.LINE);
        list.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(a, 2))));
        return row;
    }

    void add() {
        final EditText name = Ui.field(a, "Network name");
        new Ui.Ask(a).setTitle("Add a network").setView(name)
                .setPositiveButton("Next", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (!n.isEmpty()) join(n, false);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    static String now() {
        try {
            JSONObject w = new JSONObject(UsbFolders.read(new File("/data/hmgapi/public/wifi.json")));
            String s = w.optString("state");
            if ("up".equals(s)) return "connected, " + w.optInt("rssi") + " dBm, " + w.optInt("freq") + " MHz";
            if ("waiting".equals(s)) return "the car is on: home Wi-Fi waits until it's off";
            if ("searching".equals(s)) return "the car is off: looking for a saved network";
            if ("nonetworks".equals(s)) return "no saved networks yet";
            if ("nolease".equals(s)) return "joined, waiting for an address";
            if ("stock".equals(s)) return "the car's own Wi-Fi settings have the Wi-Fi";
            if ("clash".equals(s)) return "a network uses 192.168.0.x, the car Wi-Fi's own addresses: it can't be used";
            if ("off".equals(s)) return "off";
            return s;
        } catch (Exception e) {
            return "off";
        }
    }

    /** hmgapid wifi now [minutes] | back: home Wi-Fi on request (in P; 0 minutes: until out of P), and back */
    void request(final String verb, final String minutes) {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return minutes == null ? Hmgapid.call("wifi", verb) : Hmgapid.call("wifi", verb, minutes);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                a.message("Home Wi-Fi", e != null ? "HMG-API isn't answering." : r.output.trim());
            }
        }.start(a);
    }

    void loadSaved() {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("wifi", "saved");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                saved.removeAllViews();
                if (e != null || r.code != 0) {
                    Ui.text(saved, e != null ? "HMG-API isn't answering." : r.output.trim(), 16, false, Ui.GREY);
                    return;
                }
                boolean any = false;
                for (final String name : r.output.split("\n")) {
                    if (name.trim().isEmpty()) continue;
                    any = true;
                    LinearLayout row = netRow(saved, null, name, null, false);
                    Ui.button(row, "Forget", new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            forget(name);
                        }
                    });
                }
                if (!any) Ui.text(saved, "None yet: join one that was seen, or add one by its name.", 19, false, Ui.GREY);
            }
        }.start(a);
    }

    void scan() {
        found.removeAllViews();

        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("wifi", "seen");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                found.removeAllViews();
                if (e != null || r.code != 0) {
                    Ui.text(found, e != null ? "HMG-API isn't answering." : r.output.trim(), 16, false, Ui.GREY);
                    return;
                }
                // strongest per name; "<MHz>\t<dBm>\t<flags>\t<name>"
                Map<String, String[]> best = new LinkedHashMap<String, String[]>();
                for (String l : r.output.split("\n")) {
                    String[] f = l.split("\t", 4);
                    if (f.length < 4 || f[3].isEmpty()) continue;
                    f[0] = f[0].trim();
                    f[1] = f[1].trim();
                    if (!whole(f[0]) || !whole(f[1])) continue;   // a line that doesn't parse: skipped, not a crash
                    String[] was = best.get(f[3]);
                    if (was == null || Integer.parseInt(f[1]) > Integer.parseInt(was[1])) best.put(f[3], f);
                }
                List<String[]> list = new ArrayList<String[]>(best.values());
                java.util.Collections.sort(list, new java.util.Comparator<String[]>() {
                    @Override
                    public int compare(String[] x, String[] y) {
                        return Integer.parseInt(y[1]) - Integer.parseInt(x[1]);
                    }
                });
                if (list.isEmpty()) Ui.text(found, "Nothing yet: home Wi-Fi hasn't been on. Add a network by its name.", 19, false, Ui.GREY);
                for (final String[] f : list) {
                    final boolean open = !f[2].contains("WPA") && !f[2].contains("WEP");
                    final boolean usable = !f[2].contains("WEP") && !f[2].contains("EAP");
                    int mhz = Integer.parseInt(f[0]);
                    LinearLayout row = netRow(found, bars(Integer.parseInt(f[1])), f[3], (mhz < 3000 ? "2.4" : "5") + " GHz, " + f[1] + " dBm"
                            + (open ? ", open" : usable ? "" : ", not supported"), !usable);
                    if (!usable) continue;
                    Ui.button(row, "Join", new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            join(f[3], open);
                        }
                    });
                }
            }
        }.start(a);
    }

    void join(final String name, final boolean open) {
        if (open) {
            save(name, "");
            return;
        }
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("vehicle", "gear.park");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                boolean parked = e == null && r.code == 0 && r.output.trim().endsWith(" 1");
                if (!parked) {
                    a.message("Home Wi-Fi", "Shift to P to type a Wi-Fi key.");
                    return;
                }
                final EditText key = Ui.field(a, "Key");
                key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                new Ui.Ask(a).setTitle(name).setView(key)
                        .setPositiveButton("Join", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                save(name, key.getText().toString());
                            }
                        })
                        .setNegativeButton("Cancel", null).show();
            }
        }.start(a);
    }

    void save(final String name, final String key) {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return key.isEmpty() ? Hmgapid.call("wifi", "join", name) : Hmgapid.call("wifi", "join", name, key);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e != null || r.code != 0) {
                    a.message("Home Wi-Fi", e != null ? "HMG-API isn't answering." : r.output.trim());
                    return;
                }
                a.message("Home Wi-Fi", "Saved. The head unit joins it the next time the car is off in range.");
                loadSaved();
            }
        }.start(a);
    }

    void forget(final String name) {
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("wifi", "forget", name);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                loadSaved();
            }
        }.start(a);
    }

    /** a whole number, with a sign or not ("2437", "-61"), that fits an int */
    static boolean whole(String s) {
        try {
            Integer.parseInt(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
