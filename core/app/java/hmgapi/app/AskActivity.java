package hmgapi.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONObject;

/**
 * The owner's OK for a mod's first use of a car command: the vehicle service opens
 * this (am start, extras mod and command) and refuses the command until it's answered.
 * Allow / Don't allow is kept per mod and command (hmgapid allow cmd.<mod>.<command>,
 * nocmd.<mod>.<command>); Settings, Vehicle forgets the answers.
 */
public class AskActivity extends Activity {
    static final String[][] WHAT = {
        { "charge_target", "change the AC or DC battery charge limit in Park" },
        { "charge_door", "open and close the charge door" },
        { "seat_heat", "turn seat heating up or down" },
        { "seat_vent", "turn seat ventilation up or down" },
        { "wheel_heat", "turn the steering wheel heat on" },
        { "conditioning", "start battery conditioning" },
        { "conditioning_setting", "turn the Battery Conditioning setting on or off" },
        { "ambient_light", "change the ambient light" },
        { "guide_lines", "turn the parking guide lines on or off" },
        { "rear_camera", "show the rear camera" },
        { "startup_notice", "dismiss the startup notice" },
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        final String mod = getIntent().getStringExtra("mod"), cmd = getIntent().getStringExtra("command");
        if (mod == null || cmd == null || !mod.matches("[a-z0-9][a-z0-9._-]*") || !cmd.matches("[a-z0-9_]+")) {
            finish();
            return;
        }
        String what = "use " + cmd;
        for (String[] w : WHAT) if (w[0].equals(cmd)) what = w[1];
        // a panel on the dimmed screen: HMG-API's mark (yellow: it waits for you), the question, the answers
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        LinearLayout box = Ui.panel(Ui.row(this), 32);
        box.setGravity(android.view.Gravity.TOP);
        Rail.Mark mark = new Rail.Mark(this);
        mark.status(Rail.APPLY);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84));
        ml.rightMargin = Ui.dp(this, 26);
        box.addView(mark, ml);
        // the words scroll when they don't fit (a large font size, a long mod name); the buttons stay
        LinearLayout side = new Ui.FitColumn(this, box.getPaddingTop() + box.getPaddingBottom());
        box.addView(side, new LinearLayout.LayoutParams(Ui.wide(this, 820, 0.8f), LinearLayout.LayoutParams.WRAP_CONTENT));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalFadingEdgeEnabled(false);
        sv.setScrollbarFadingEnabled(false);
        LinearLayout list = Ui.column(this);
        sv.addView(list);
        side.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        setContentView(box);
        final android.widget.TextView q = Ui.title(list, "Allow " + mod + " to " + what + "?");
        Ui.text(list, "A mod asked for this car command for the first time. Your answer is kept for this mod and command; "
                + "you can change it in HMG-API: Settings, Vehicle.", 19, false, Ui.GREY);
        final String fwhat = what;
        new Ui.Job<String>() {
            @Override
            String work() throws Exception {
                return new JSONObject(Hmgapid.call("mod-file", mod, "mod.json").output).optString("name", mod);
            }

            @Override
            void done(String name, Exception e) {
                if (e == null) q.setText("Allow " + name + " to " + fwhat + "?");
            }
        }.start(this);
        error = Ui.text(list, "", 19, false, Ui.ERROR);
        error.setVisibility(View.GONE);
        buttons = Ui.row(this);
        buttons.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, Ui.dp(this, 14), 0, 0);
        Ui.button(buttons, "Don't allow", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer(mod, cmd, false);
            }
        });
        Ui.button(buttons, "Allow", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer(mod, cmd, true);
            }
        });
        side.addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout buttons;
    private android.widget.TextView error;

    /**
     * Stored with two allow calls (the other answer off, this one on). Either failing: the panel
     * stays, says so, and can be answered again; only a stored answer closes it.
     */
    void answer(final String mod, final String cmd, final boolean yes) {
        setButtons(false);
        error.setVisibility(View.GONE);
        new Ui.Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                Hmgapid.Result r = Hmgapid.call("allow", (yes ? "nocmd." : "cmd.") + mod + "." + cmd, "off");
                if (r.code != 0) return r;
                return Hmgapid.call("allow", (yes ? "cmd." : "nocmd.") + mod + "." + cmd, "on");
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                if (e == null && r.code == 0) {
                    finish();
                    return;
                }
                String why = e != null ? Hmgapid.unreachable(e) : r.output.trim();
                error.setText("Your answer wasn't saved" + (why.isEmpty() ? "." : ": " + why) + " Try again.");
                error.setVisibility(View.VISIBLE);
                setButtons(true);
            }
        }.start(this);
    }

    private void setButtons(boolean on) {
        for (int i = 0; i < buttons.getChildCount(); i++) buttons.getChildAt(i).setEnabled(on);
    }
}
