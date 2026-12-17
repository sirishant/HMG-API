package hmgapi.app;

import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;

/**
 * Get mods: HMG-API's mod catalogue (engine catalog, kept from the last check; "Check now"
 * fetches it again over home Wi-Fi). Each mod with what installing it would do here; Install
 * takes the mods it requires too (CatalogFlow), then offers to apply. A tab of the main screen.
 */
final class CatalogTab {
    final MainActivity a;

    CatalogTab(MainActivity a) {
        this.a = a;
    }

    private LinearLayout rows;
    private TextView message, when;
    private Button connect;
    private JSONArray mods;
    private boolean online;
    private static String query = "";
    private static int filter;   // kept while the app runs, like the search

    private LinearLayout chips;
    static final String[] FILTERS = { "Works on this car", "All", "Updates", "Installed", "Not installed" };

    View view() {
        LinearLayout root = Ui.column(a);
        LinearLayout list = Ui.scrolling(root, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        list.setPadding(Ui.dp(a, 28), Ui.dp(a, 24), Ui.dp(a, 28), Ui.dp(a, 24));
        // title and where it's from, the search box on the right
        LinearLayout top = Ui.row(a);
        LinearLayout words = Ui.column(a);
        Ui.title(words, "Catalogue");
        when = Ui.text(words, "", 18, false, Ui.GREY);
        when.setPadding(0, 0, 0, 0);
        top.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        android.widget.EditText search = Ui.field(a, "Search mods");
        search.setContentDescription("Search mods");
        search.setText(query);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence c, int s, int n, int k) {}

            @Override
            public void onTextChanged(CharSequence c, int s, int b, int n) {}

            @Override
            public void afterTextChanged(android.text.Editable e) {
                query = e.toString().trim().toLowerCase(java.util.Locale.ROOT);
                draw();
            }
        });
        top.addView(search, new LinearLayout.LayoutParams(Ui.dp(a, 320), Ui.dp(a, 58)));
        list.addView(top);
        Ui.text(list, "Mods the HMG-API project lists, each from its author's own GitHub release. Mods they need are installed "
                + "with them. Checked and downloaded over home Wi-Fi only.", 17, false, Ui.GREY);
        chips = Ui.row(a);
        chips.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
        list.addView(chips);
        message = Ui.text(list, "", 18, false, Ui.WARN);
        LinearLayout buttons = Ui.row(a);
        Ui.button(buttons, "Check now", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(true);
            }
        });
        connect = Ui.button(buttons, "Connect to home Wi-Fi (15 min)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                message.setText("Connecting to home Wi-Fi… (wireless CarPlay and Android Auto are off meanwhile)");
                CatalogFlow.connect(a, new Runnable() {
                    @Override
                    public void run() {
                        load(true);
                    }
                });
            }
        });
        connect.setVisibility(View.GONE);
        list.addView(buttons);
        rows = Ui.column(a);
        list.addView(rows);
        drawChips();
        load(false);
        return root;
    }

    private void drawChips() {
        chips.removeAllViews();
        for (int i = 0; i < FILTERS.length; i++) {
            final int n = i;
            Ui.chip(chips, FILTERS[i], i == filter, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    filter = n;
                    drawChips();
                    draw();
                }
            });
        }
    }

    private void load(final boolean refresh) {
        message.setText(refresh ? "Checking the catalogue…" : "Loading…");
        message.setVisibility(View.VISIBLE);   // GONE after a load with nothing to say
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return refresh ? Hmgapid.call(180000, "engine", "catalog", "--refresh") : Hmgapid.call(60000, "engine", "catalog");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                rows.removeAllViews();
                JSONObject d;
                try {
                    if (e != null) throw e;
                    d = CatalogFlow.json(r.output);
                } catch (Exception x) {
                    message.setText(e != null ? Hmgapid.unreachable(e) : "Couldn't read the catalogue: " + x.getMessage());
                    message.setVisibility(View.VISIBLE);
                    return;
                }
                online = d.optBoolean("online");
                connect.setVisibility(online ? View.GONE : View.VISIBLE);
                when.setText(CatalogFlow.checked(d));
                mods = d.optJSONArray("mods");
                if (d.has("error")) message.setText("Not checked: " + d.optString("error"));
                else if (mods == null || mods.length() == 0) message.setText(online ? "Tap Check now to get the catalogue."
                        : "Not checked yet. " + d.optString("offline", "") + ". Tap Connect to home Wi-Fi, in P, to check now.");
                else message.setText(online ? "" : "Offline (" + d.optString("offline") + "): showing the last check.");
                message.setVisibility(message.getText().length() > 0 ? View.VISIBLE : View.GONE);
                draw();
            }
        }.start(a);
    }

    /** does m pass the chosen filter and the search? */
    private boolean shown(JSONObject m) {
        String st = m.optString("status");
        // "Works on this car" keeps the cards that only need a newer HMG-API: they say to update it
        boolean fits = !m.has("unfit") || !m.optString("unfit").startsWith("car: ");
        boolean f = filter == 0 ? fits : filter == 1 || (filter == 2 ? "update".equals(st)
                : filter == 3 ? "same".equals(st) || "update".equals(st) || "older".equals(st) : "new".equals(st) || st.isEmpty());
        if (!f) return false;
        if (query.isEmpty()) return true;
        String hay = (m.optString("name") + " " + m.optString("id") + " " + m.optString("description") + " " + m.optJSONArray("authors"))
                .toLowerCase(java.util.Locale.ROOT);
        return hay.contains(query);
    }

    /** the cards, three to a row, the same height in a row */
    private void draw() {
        rows.removeAllViews();
        if (mods == null) return;
        LinearLayout line = null;
        int n = 0;
        for (int i = 0; i < mods.length(); i++) {
            JSONObject m = mods.optJSONObject(i);
            if (m == null || !shown(m)) continue;
            if (n % 3 == 0) {
                line = Ui.row(a);
                line.setGravity(0);
                line.setBaselineAligned(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = Ui.dp(a, 14);
                rows.addView(line, lp);
            }
            card(line, m, n % 3);
            n++;
        }
        for (; n % 3 != 0; n++) line.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));   // keep the last row's columns
        if (rows.getChildCount() == 0 && mods.length() > 0) {
            Ui.text(rows, query.isEmpty() ? "None here: try another filter." : "No mod matches \"" + query + "\".", 19, false, Ui.GREY);
        }
    }

    private void card(LinearLayout line, final JSONObject m, int col) {
        String st = m.optString("status");
        boolean unfit = m.has("unfit"), hmgapiUnfit = unfit && !m.optString("unfit").startsWith("car: ");
        LinearLayout k = Ui.column(a);
        k.setBackground(Ui.cardBack(a, false));
        k.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 16));
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        if (col > 0) kl.leftMargin = Ui.dp(a, 14);
        line.addView(k, kl);
        LinearLayout head = Ui.row(a);
        String name = m.optString("name", m.optString("id"));
        head.addView(Ui.tile(a, m.optString("id"), name, hmgapiUnfit, 48));
        LinearLayout nm = Ui.column(a);
        nm.setPadding(Ui.dp(a, 14), 0, 0, 0);
        TextView t = Ui.text(nm, name, 21, true, hmgapiUnfit ? Ui.GREY : Ui.TEXT);
        t.setPadding(0, 0, 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        JSONArray au = m.optJSONArray("authors");
        StringBuilder by = new StringBuilder();
        for (int i = 0; au != null && i < au.length(); i++) by.append(i > 0 ? ", " : "").append(au.optString(i));
        TextView w = Ui.text(nm, ModsTab.join(by.toString(), m.optString("version"), m.optBoolean("trusted") ? null : "not a listed author"), 18, false,
                m.optBoolean("trusted") ? Ui.GREY : Ui.WARN);
        w.setPadding(0, 0, 0, 0);
        w.setSingleLine(true);
        w.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(nm, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        k.addView(head);
        TextView about = Ui.text(k, m.optString("description"), 18, false, android.graphics.Color.rgb(196, 204, 199));
        about.setMaxLines(3);
        about.setEllipsize(android.text.TextUtils.TruncateAt.END);
        about.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        about.setMinLines(3);
        LinearLayout foot = Ui.row(a);
        String fit = hmgapiUnfit ? "Can't install" : unfit ? (m.optBoolean("any_car") ? "Your choice here" : "Not listed for this car")
                : "update".equals(st) ? "Update " + m.optString("installed") + " \u2192 " + m.optString("version")
                : "same".equals(st) ? (m.optBoolean("enabled", true) ? "Installed" : "Installed, off")
                : "older".equals(st) ? "Newer installed" : "Works on this car";
        TextView f = Ui.text(foot, fit, 18, true, hmgapiUnfit ? Ui.ERROR : unfit ? Ui.WARN : "update".equals(st) ? Ui.GREEN : Ui.ACCENT);
        f.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        f.setSingleLine(true);
        f.setEllipsize(android.text.TextUtils.TruncateAt.END);
        action(foot, m, st, hmgapiUnfit);
        k.addView(foot);
        k.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                details(m);
            }
        });
    }

    /** the card's button: Install (Install anyway… when not listed for this car), Update, Turn on; Details when it can't be installed or is already in */
    private void action(LinearLayout foot, final JSONObject m, String st, boolean hmgapiUnfit) {
        boolean done = "older".equals(st) || ("same".equals(st) && m.optBoolean("enabled", true));
        if (hmgapiUnfit || done) {
            Button d = Ui.button(foot, "Details", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    details(m);
                }
            });
            ((LinearLayout.LayoutParams) d.getLayoutParams()).rightMargin = 0;
            return;
        }
        final boolean update = "update".equals(st);
        // not listed for this car: the flow warns first and offers Install anyway, so the card says
        // so too, as a plain button (Install next to "Not listed for this car" reads as a contradiction)
        boolean carUnfit = m.has("unfit") && !m.optBoolean("any_car") && !update && !"same".equals(st);
        Button b = Ui.button(foot, update ? "Update" : "same".equals(st) ? "Turn on" : carUnfit ? "Install anyway…" : "Install",
                !"same".equals(st) && !carUnfit, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                install(m, update);
            }
        });
        ((LinearLayout.LayoutParams) b.getLayoutParams()).rightMargin = 0;
        if (!online && !"same".equals(st)) b.setEnabled(false);
    }

    /** everything the catalogue says about the mod here (the card shows the short of it) */
    private void details(JSONObject m) {
        LinearLayout box = Ui.column(a);
        row(box, m);
        new Ui.Ask(a).setTitle(m.optString("name", m.optString("id")) + " " + m.optString("version")).setView(box)
                .setPositiveButton("Close", null).show();
    }

    private void install(final JSONObject m, final boolean update) {
        CatalogFlow.start(a, Arrays.asList(m.optString("id")), update, new CatalogFlow.Done() {
            @Override
            public void installed(String output) {
                CatalogFlow.applyNow(a, "Installed", MainActivity.readable(output));
                load(false);
            }

            @Override
            public void failed(String output) {
                new Ui.Ask(a).setTitle("Not installed").setMessage(output)
                        .setPositiveButton("OK", null).show();
                load(false);
            }

            @Override
            void lost(String message) {
                new Ui.Ask(a).setTitle("Still installing").setMessage(message)
                        .setPositiveButton("OK", null).show();
            }
        });
    }

    /** the full text for the details: what it is here, by whom, what it needs, why it can't install */
    private void row(LinearLayout rows, final JSONObject m) {
        String st = m.optString("status");
        boolean unfit = m.has("unfit"), hmgapiUnfit = unfit && !m.optString("unfit").startsWith("car: ");
        String what;
        if ("same".equals(st)) what = "Installed" + (m.optBoolean("enabled", true) ? "" : " (turned off)");
        else if ("update".equals(st)) what = "Update from " + m.optString("installed");
        else if ("older".equals(st)) what = "Installed " + m.optString("installed") + " (newer than the catalogue's)";
        else what = "Not installed";
        Ui.text(rows, what, 19, false, "update".equals(st) ? Ui.GREEN : Ui.GREY);
        if (m.optString("description").length() > 0) Ui.text(rows, m.optString("description"), 19, false, Ui.TEXT);
        JSONArray au = m.optJSONArray("authors");
        StringBuilder by = new StringBuilder();
        for (int i = 0; au != null && i < au.length(); i++) by.append(i > 0 ? ", " : "").append(au.optString(i));
        if (by.length() > 0) Ui.text(rows, "By " + by + (m.optBoolean("trusted") ? "" : "  ·  not on HMG-API's trusted author list"
                + ("new".equals(st) ? ": installing it needs your yes" : "")), 18, false,
                m.optBoolean("trusted") ? Ui.GREY : Ui.WARN);
        JSONArray req = m.optJSONArray("requires");
        if (req != null && req.length() > 0) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < req.length(); i++) b.append(i > 0 ? ", " : "").append(req.optString(i));
            Ui.text(rows, "Needs " + b + " (installed with it if missing)", 18, false, Ui.GREY);
        }
        if (unfit) Ui.text(rows, hmgapiUnfit ? "Can't install: " + m.optString("unfit") : "Not listed for this head unit: " + m.optString("unfit").substring(5)
                + (m.optBoolean("any_car") ? " (you chose to use it here)" : ""),
                18, false, hmgapiUnfit ? Ui.ERROR : Ui.WARN);
    }
}
