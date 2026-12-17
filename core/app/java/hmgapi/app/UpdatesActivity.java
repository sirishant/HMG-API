package hmgapi.app;

import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Updates from a USB stick: every zip in HMGAPI/updates/ (engine usb-scan), with what
 * installing it would do. Mod packages install with hmgapid engine install (a new mod
 * by an author not on the trusted list asks first); a HMG-API release runs its own installer. After a
 * mod install the main screen applies the changes (plan first).
 */
public class UpdatesActivity extends Activity {
    private LinearLayout list, rows;
    private TextView message;
    private boolean installedMods;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // as the main screen: the glow, a header (the title and what the stick holds; Check again, Back),
        // the zips as cards two to a row
        LinearLayout root = Ui.column(this);
        root.setBackground(Ui.glow());
        root.setPadding(Ui.dp(this, 32), Ui.dp(this, 22), Ui.dp(this, 32), Ui.dp(this, 22));
        LinearLayout top = Ui.row(this);
        LinearLayout words = Ui.column(this);
        Ui.title(words, "Updates from a USB stick");
        message = Ui.text(words, "", 19, false, Ui.GREY);
        message.setPadding(0, 0, 0, 0);
        top.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Ui.button(top, "Check the stick again", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scan(true);
            }
        });
        Ui.button(top, "Back", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        root.addView(top);
        list = Ui.scrolling(root, 1, LinearLayout.LayoutParams.MATCH_PARENT);
        ((LinearLayout.LayoutParams) ((View) list.getParent()).getLayoutParams()).height = 0;
        ((LinearLayout.LayoutParams) ((View) list.getParent()).getLayoutParams()).topMargin = Ui.dp(this, 16);
        Ui.text(list, "HMG-API releases and mod zips in HMGAPI/updates/ on the stick. Installs start only with the car in P.", 18, false, Ui.GREY);
        rows = Ui.column(this);
        list.addView(rows);
        setContentView(root);
        scan(false);
    }

    @Override
    public void finish() {
        setResult(installedMods ? RESULT_OK : RESULT_CANCELED);   // the main screen applies after mod installs
        super.finish();
    }

    private void scan(final boolean fresh) {
        message.setText("Looking at the USB stick…");
        rows.removeAllViews();
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return fresh ? Hmgapid.call(300000, "engine", "usb-scan") : Hmgapid.shared(300000, "engine", "usb-scan");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e != null || r.code != 0) {
                    message.setText("Couldn't read the stick: " + (e != null ? e.getMessage() : r.output.trim()));
                    return;
                }
                try {
                    JSONObject d = new JSONObject(r.output.trim().substring(r.output.trim().indexOf('{')));
                    JSONArray p = d.optJSONArray("packages");
                    if (d.has("hint")) message.setText(d.optString("hint"));
                    else if (p == null || p.length() == 0) message.setText("No zips in HMGAPI/updates/ on the stick.");
                    else message.setText(p.length() + (p.length() == 1 ? " zip" : " zips") + " on the stick  \u00b7  HMG-API "
                            + d.optString("hmgapi") + " installed");
                    LinearLayout line = null;
                    for (int i = 0; p != null && i < p.length(); i++) {
                        if (i % 2 == 0) {
                            line = Ui.row(UpdatesActivity.this);
                            line.setGravity(0);
                            line.setBaselineAligned(false);
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                            lp.bottomMargin = Ui.dp(UpdatesActivity.this, 16);
                            rows.addView(line, lp);
                        }
                        row(line, p.getJSONObject(i), i % 2);
                    }
                    if (p != null && p.length() % 2 == 1) line.addView(new View(UpdatesActivity.this), new LinearLayout.LayoutParams(0, 1, 1));
                } catch (Exception x) {
                    message.setText("Couldn't read the scan: " + x.getMessage());
                }
            }
        }.start(this);
    }

    /** a zip on the stick as a card: what it is, what installing it would do here, its button */
    private void row(LinearLayout line, final JSONObject p, int col) {
        String kind = p.optString("kind"), status = p.optString("status");
        String file = p.optString("file");
        boolean refused = "refused".equals(status), hmgapi = "hmgapi".equals(kind);
        final LinearLayout k = Ui.column(this);
        k.setBackground(Ui.panelBack(this));
        k.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 16));
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        if (col > 0) kl.leftMargin = Ui.dp(this, 16);
        line.addView(k, kl);
        String name = "unknown".equals(kind) ? file.substring(file.lastIndexOf('/') + 1) : p.optString("name");
        LinearLayout head = Ui.row(this);
        if (hmgapi) {
            Rail.Mark mark = new Rail.Mark(this);
            head.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        } else {
            head.addView(Ui.tile(this, p.optString("id", name), name, refused, 56));
        }
        LinearLayout words = Ui.column(this);
        words.setPadding(Ui.dp(this, 16), 0, 0, 0);
        TextView t = Ui.text(words, name, 22, true, refused ? Ui.GREY : Ui.TEXT);
        t.setPadding(0, 0, 0, 0);
        String what;
        int c;
        if (refused) {
            what = "Can't install";
            c = Ui.ERROR;
        } else if ("new".equals(status)) {
            what = (hmgapi ? "HMG-API " : "New mod  \u00b7  ") + p.optString("version");
            c = Ui.GREEN;
        } else if ("update".equals(status)) {
            what = "Update " + p.optString("installed") + "  \u2192  " + p.optString("version");
            c = Ui.GREEN;
        } else if ("same".equals(status)) {
            what = p.optString("version") + ", installed";
            c = Ui.GREY;
        } else {
            what = p.optString("version") + ", older than the installed " + p.optString("installed");
            c = Ui.GREY;
        }
        Ui.text(words, what, 19, true, c).setPadding(0, 0, 0, 0);
        head.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        k.addView(head);
        if (refused) Ui.text(k, p.optString("reason").replaceFirst("\\. To install it anyway.*$", ""), 19, false, Ui.ERROR);
        if (p.optString("description").length() > 0) Ui.text(k, p.optString("description"), 19, false, Ui.TEXT);
        JSONArray notes = p.optJSONArray("notes");
        for (int i = 0; notes != null && i < notes.length(); i++) {
            Ui.text(k, notes.optString(i).replaceFirst("^note +", ""), 18, false, Ui.WARN);
        }
        View fill = new View(this);
        k.addView(fill, new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout foot = Ui.row(this);
        foot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        k.addView(foot, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (refused && p.has("any_car")) {
            Ui.button(foot, "Install anyway…", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmAnyCar(p);
                }
            });
            return;
        }
        if (refused || "older".equals(status)) return;
        String label = hmgapi ? ("same".equals(status) ? "Reinstall HMG-API" : "Update HMG-API")
                : "same".equals(status) ? "Reinstall" : "update".equals(status) ? "Update" : "Install";
        Ui.button(foot, label, !"same".equals(status), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("hmgapi".equals(p.optString("kind"))) confirmHmgApi(p);
                else if ("new".equals(p.optString("status")) && p.optString("author", "").isEmpty()) confirmAuthor(p, false);
                else install(p, null, false);
            }
        });
    }

    /** Only the car is wrong (mod.json "system"): the owner may install it anyway. */
    private void confirmAnyCar(final JSONObject p) {
        new Ui.Ask(this)
                .setTitle("Install " + p.optString("name") + " anyway?")
                .setMessage("Its author didn't list this head unit:\n\n" + p.optString("reason").replaceFirst("\\. To install it anyway.*$", "")
                        + "\n\nIt may not work here, or may need something this unit doesn't have. HMG-API keeps a backup of "
                        + "every file it changes, and removing the mod puts them back. Install it only if you know it suits "
                        + "this car (for example, the author or a Car Report says so).")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Install anyway", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if ("new".equals(p.optString("any_car")) && p.optString("author", "").isEmpty()) confirmAuthor(p, true);
                        else install(p, null, true);
                    }
                }).show();
    }

    private void confirmAuthor(final JSONObject p, final boolean anyCar) {
        new Ui.Ask(this)
                .setTitle("Install " + p.optString("name") + "?")
                .setMessage("This mod's author isn't on HMG-API's trusted author list (author key "
                        + p.optString("uuid") + ").\n\nOnly install mods from authors you trust: a mod's code runs inside "
                        + "the head unit's apps. Updates to it will only be accepted from this same key.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Install", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        install(p, null, anyCar);
                    }
                }).show();
    }

    static final String INSTALLING = "Installing a mod";

    /** a mod's install leads to an apply (Apply changes), so it starts only in P too (Park) */
    private void install(final JSONObject p, final String uuid, final boolean anyCar) {
        Park.then(this, INSTALLING, new Park.Go() {
            @Override
            public void go(boolean unknownOk) {
                installNow(p, uuid, anyCar);
            }
        });
    }

    private void installNow(final JSONObject p, final String uuid, final boolean anyCar) {
        message.setText("Installing " + p.optString("name") + "… " + Park.STAY);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                java.util.List<String> c = new java.util.ArrayList<String>(java.util.Arrays.asList("engine", "install", p.optString("file")));
                if (uuid != null) c.addAll(java.util.Arrays.asList("--uuid", uuid));
                if (anyCar) c.add("--any-car");
                return Hmgapid.call(300000, c.toArray(new String[0]));
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e != null || r.code != 0) {
                    message.setText("Not installed: " + (e != null ? e.getMessage() : MainActivity.readable(r.output)));
                    return;
                }
                installedMods = true;
                message.setText("Installed " + p.optString("name") + ". Go back to apply the changes.");
                scan(true);
            }
        }.start(this);
    }

    private void confirmHmgApi(final JSONObject p) {
        new Ui.Ask(this)
                .setTitle("Update HMG-API to " + p.optString("version") + "?")
                .setMessage("HMG-API's installer runs (it takes a minute; leave the head unit on), then the head unit "
                        + "needs a restart. Your mods and settings stay.\n\nIt changes system files, so it only starts with "
                        + "the car in P. " + Park.STAY)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Update", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        Park.then(UpdatesActivity.this, UPDATING, new Park.Go() {
                            @Override
                            public void go(boolean unknownOk) {
                                updateHmgApi(p, unknownOk);
                            }
                        });
                    }
                }).show();
    }

    static final String UPDATING = "Updating HMG-API";
    /** install.sh: another install or uninstall has the lock (install/common/lib.sh LOCK_HELD) */
    static final int LOCK_HELD = 77;

    private void updateHmgApi(final JSONObject p, final boolean unknownOk) {
        message.setText("Updating HMG-API… " + Park.STAY);
        // the installer's steps on their own screen; its app install replaces this app partway, and
        // install.sh opens the screen again from the new one
        ProgressActivity.openFor(this);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call(900000, Park.with(unknownOk, "engine", "update-hmgapi", p.optString("file")));
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e != null) {
                    message.setText("Lost contact while updating (" + e.getMessage() + "). The installer finishes on its "
                            + "own; restart the head unit once it's done.");
                    return;
                }
                if (r.code == Park.NOT_PARKED || r.code == Park.UNKNOWN || r.code == LOCK_HELD) {
                    // refused before the installer ran (not in P, no reading, another install or
                    // uninstall running): the progress screen
                    // would wait on "Starting…" over this one's answer; back to this screen first
                    startActivity(new Intent(UpdatesActivity.this, UpdatesActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                }
                if (r.code == LOCK_HELD) {
                    new Ui.Ask(UpdatesActivity.this).setTitle("Not updated")
                            .setMessage("Another HMG-API install or uninstall is running on this head unit. Nothing was changed: "
                                    + "try again once it has finished.").setPositiveButton("OK", null).show();
                    message.setText("Not updated: another install or uninstall is running.");
                    return;
                }
                if (Park.refused(UpdatesActivity.this, r, UPDATING, new Park.Go() {
                    @Override
                    public void go(boolean ok) {
                        updateHmgApi(p, ok);
                    }
                })) {
                    message.setText("Not updated yet: the car must be in P.");
                    return;
                }
                Ui.Ask d = new Ui.Ask(UpdatesActivity.this)
                        .setTitle(r.code == 0 ? "HMG-API updated" : "Not updated").setMessage(r.output.trim());
                if (r.code == 0) {
                    d.setNegativeButton("Later", null).setPositiveButton("Restart now", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface x, int which) {
                            Park.restart(UpdatesActivity.this);   // only in P
                        }
                    });
                } else {
                    d.setPositiveButton("OK", null);
                }
                d.show();
                message.setText(r.code == 0 ? "HMG-API updated: restart the head unit." : "Not updated.");
            }
        }.start(this);
    }
}
