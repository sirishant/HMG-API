package hmgapi.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * The few views HMG-API's screens are made of (plain code, no layouts: the app stays tiny).
 * The look: a dark green glow behind rounded panels, cards inside them, the logo's green for
 * what's on and the one main button, square status dots like the logo's cells.
 */
final class Ui {
    static final int BG = Color.rgb(11, 18, 14);
    static final int PANEL = Color.rgb(24, 36, 29);       // a panel's colour, for what draws on one
    static final int PANEL2 = Color.rgb(31, 43, 36);      // a card on a panel
    static final int LINE = Color.rgb(34, 48, 41);
    static final int EDGE = Color.rgb(30, 42, 35);        // a panel's border
    static final int ACCENT = Color.rgb(65, 174, 71);     // the logo's green
    static final int GREEN = Color.rgb(150, 220, 160);
    static final int WARN = Color.rgb(230, 196, 90);
    static final int ERROR = Color.rgb(240, 138, 128);
    static final int GREY = Color.rgb(167, 180, 172);
    static final int OFF = Color.rgb(95, 106, 99);
    static final int TEXT = Color.rgb(235, 240, 236);
    static final int ON_ACCENT = Color.rgb(10, 20, 12);   // text on the green

    private Ui() {}

    /**
     * Roboto, regular and bold. On these units Android's default family is the car's own font and
     * only its bold is Roboto, so the two weights didn't match: the files are loaded by path
     * (Android 4.4 ships both), and the default family is only the fallback.
     */
    private static Typeface regular, bold;

    static Typeface regular() {
        if (regular == null) regular = font("Roboto-Regular.ttf", Typeface.DEFAULT);
        return regular;
    }

    static Typeface bold() {
        if (bold == null) bold = font("Roboto-Bold.ttf", Typeface.DEFAULT_BOLD);
        return bold;
    }

    private static Typeface font(String file, Typeface fallback) {
        try {
            java.io.File f = new java.io.File("/system/fonts/" + file);
            if (f.isFile()) return Typeface.createFromFile(f);
        } catch (RuntimeException e) {
            // a font file Android can't read: the default family
        }
        return fallback;
    }

    /** A scrolling page on the glow; returns the column to add views to. */
    static LinearLayout page(Activity a) {
        ScrollView scroll = new ScrollView(a);
        scroll.setBackground(glow());
        LinearLayout list = column(a);
        int pad = dp(a, 32);
        list.setPadding(pad, dp(a, 24), pad, dp(a, 24));
        scroll.addView(list);
        a.setContentView(scroll);
        return list;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /**
     * A column no taller than the screen allows (fitHeight, less "less": the padding of what it's
     * in): when its content is taller, its weighted child (a ScrollView added with weight 1) gives
     * up the difference and scrolls, so the rows above and below it (a title, the buttons) always
     * show. For a dialog, whose window is as tall as its content. The limit is worked out at the
     * first measure after the column is attached (the window's size is known then), and again after
     * a configuration change.
     */
    static final class FitColumn extends LinearLayout {
        private final int less;
        private int max = -1;   // worked out once per attach (a call to the window manager), not each layout

        FitColumn(Context c, int less) {
            super(c);
            setOrientation(VERTICAL);
            this.less = less;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            max = -1;
        }

        @Override
        protected void onConfigurationChanged(android.content.res.Configuration c) {
            super.onConfigurationChanged(c);
            max = -1;
            requestLayout();
        }

        @Override
        protected void onMeasure(int w, int h) {
            if (max < 0) max = fitHeight(getContext()) - less;
            int mode = MeasureSpec.getMode(h), size = MeasureSpec.getSize(h);
            if (max > 0 && (mode == MeasureSpec.UNSPECIFIED || size > max)) {
                h = MeasureSpec.makeMeasureSpec(max, mode == MeasureSpec.EXACTLY ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST);
            }
            super.onMeasure(w, h);
        }
    }

    /**
     * The most a dialog may take on c's screen: the window's visible part (the head unit's status
     * bar takes some of it), less a margin above and below
     */
    static int fitHeight(Context c) {
        android.graphics.Rect win = new android.graphics.Rect();
        if (c instanceof Activity) ((Activity) c).getWindow().getDecorView().getWindowVisibleDisplayFrame(win);
        int tall = win.height() > 0 ? win.height() : c.getResources().getDisplayMetrics().heightPixels;
        return Math.max(dp(c, 200), tall - 2 * dp(c, 24));
    }

    /** a scrolling column inside a parent, filling it */
    static LinearLayout scrolling(LinearLayout parent, float weight, int width) {
        ScrollView s = new ScrollView(parent.getContext());
        s.setVerticalFadingEdgeEnabled(false);
        LinearLayout col = column(parent.getContext());
        s.addView(col);
        parent.addView(s, new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.MATCH_PARENT, weight));
        return col;
    }

    static TextView text(LinearLayout list, String s, int sp, boolean bold, int color) {
        TextView t = new TextView(list.getContext());
        t.setText(s);
        size(t, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Ui.bold());
        t.setLineSpacing(0, 1.12f);
        t.setPadding(0, dp(list.getContext(), 4), 0, dp(list.getContext(), 4));
        list.addView(t);
        return t;
    }

    /** a page or panel heading */
    static TextView title(LinearLayout list, String s) {
        TextView t = text(list, s, 28, true, TEXT);
        t.setPadding(0, 0, 0, dp(list.getContext(), 2));
        return t;
    }

    /** a heading inside a page (a group of settings) */
    static TextView heading(LinearLayout list, String s) {
        TextView t = text(list, s, 21, true, GREEN);
        t.setPadding(0, dp(list.getContext(), 10), 0, dp(list.getContext(), 4));
        return t;
    }

    // ---- buttons: one primary (green) per screen, secondary, danger (Remove, Uninstall)

    static final int SECONDARY = 0, PRIMARY = 1, DANGER = 2;

    static Button button(LinearLayout list, String label, View.OnClickListener click) {
        return button(list, label, SECONDARY, click);
    }

    static Button button(LinearLayout list, String label, boolean primary, View.OnClickListener click) {
        return button(list, label, primary ? PRIMARY : SECONDARY, click);
    }

    static Button button(LinearLayout list, String label, int kind, View.OnClickListener click) {
        Context c = list.getContext();
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        size(b, 20);
        b.setTypeface(Ui.bold());
        // disabled: the theme's grey, readable on the dark (Holo's own dimming made it near black)
        b.setTextColor(new android.content.res.ColorStateList(new int[][] { { -android.R.attr.state_enabled }, {} },
                new int[] { OFF, kind == PRIMARY ? ON_ACCENT : kind == DANGER ? ERROR : TEXT }));
        b.setBackground(buttonBack(c, kind));
        int p = dp(c, 24);
        b.setPadding(p, dp(c, 12), p, dp(c, 12));
        b.setMinHeight(dp(c, 64));
        b.setMinimumHeight(dp(c, 64));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), dp(c, 12), dp(c, 6));
        list.addView(b, lp);
        return b;
    }

    private static Drawable buttonBack(Context c, int kind) {
        int fill = kind == PRIMARY ? ACCENT : Color.argb(14, 255, 255, 255);
        int border = kind == PRIMARY ? 0 : kind == DANGER ? Color.rgb(110, 58, 54) : Color.rgb(48, 66, 56);
        int down = kind == PRIMARY ? Color.rgb(52, 140, 57) : Color.argb(40, 255, 255, 255);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] { android.R.attr.state_pressed }, box(c, down, border, 12));
        s.addState(new int[] { -android.R.attr.state_enabled }, box(c, Color.argb(8, 255, 255, 255), Color.rgb(36, 48, 42), 12));
        s.addState(new int[0], box(c, fill, border, 12));
        return s;
    }

    /** a rounded box: fill, optional border (0: none), radius in dp */
    static GradientDrawable box(Context c, int fill, int border, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radius));
        if (border != 0) d.setStroke(Math.max(1, dp(c, 2)), border);
        return d;
    }

    /** a panel's background: a slight diagonal gradient, a thin border, round corners */
    static Drawable panelBack(Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] { Color.argb(235, 28, 42, 34), Color.argb(235, 15, 23, 19) });
        d.setCornerRadius(dp(c, 20));
        d.setStroke(Math.max(1, dp(c, 2)), EDGE);
        return d;
    }

    /** a card inside a panel (a mod's row, a stat, a group of settings) */
    static Drawable cardBack(Context c, boolean selected) {
        return box(c, selected ? Color.rgb(21, 48, 28) : Color.argb(10, 255, 255, 255),
                selected ? Color.rgb(42, 103, 50) : Color.rgb(34, 48, 41), 14);
    }

    /** makes v a panel, with a margin around it (dp) */
    static <V extends View> V panel(V v, int pad) {
        Context c = v.getContext();
        v.setBackground(panelBack(c));
        v.setPadding(dp(c, pad), dp(c, pad), dp(c, pad), dp(c, pad));
        return v;
    }

    /** a card column added to list */
    static LinearLayout card(LinearLayout list) {
        Context c = list.getContext();
        LinearLayout k = column(c);
        k.setBackground(cardBack(c, false));
        int p = dp(c, 20);
        k.setPadding(p, dp(c, 14), p, dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), 0, dp(c, 6));
        list.addView(k, lp);
        return k;
    }

    /** a small card with a label over a value (a mod's version, state, source) */
    static TextView stat(LinearLayout row, String label, String value, int color) {
        Context c = row.getContext();
        LinearLayout k = column(c);
        k.setBackground(cardBack(c, false));
        k.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        text(k, label, 17, false, GREY).setPadding(0, 0, 0, 0);
        TextView v = text(k, value, 22, true, color);
        v.setPadding(0, dp(c, 2), 0, 0);
        v.setMaxLines(2);   // a narrow screen wraps the value before cutting it short ("No system…" at 1280)
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(0, 0, dp(c, 12), 0);
        row.addView(k, lp);
        return v;
    }

    /** the app's background: a soft green glow low in the middle, fading to near black */
    static Drawable glow() {
        return new Drawable() {
            private final Paint p = new Paint();
            private Rect last;

            @Override
            public void draw(Canvas cv) {
                Rect b = getBounds();
                if (!b.equals(last)) {
                    last = new Rect(b);
                    float cx = b.left + b.width() * 0.52f, cy = b.top + b.height() * 0.62f;
                    float r = Math.max(b.width() * 0.42f, b.height() * 0.8f);
                    p.setShader(new RadialGradient(cx, cy, r, new int[] { Color.rgb(21, 47, 25), BG, Color.rgb(8, 13, 10) },
                            new float[] { 0f, 0.62f, 1f }, Shader.TileMode.CLAMP));
                }
                cv.drawRect(b, p);
            }

            @Override
            public void setAlpha(int alpha) {}

            @Override
            public void setColorFilter(ColorFilter cf) {}

            @Override
            public int getOpacity() {
                return PixelFormat.OPAQUE;
            }
        };
    }

    /** a square status dot, like the logo's cells */
    static Drawable square(Context c, int color, int sizeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, Math.max(2, sizeDp / 4)));
        d.setSize(dp(c, sizeDp), dp(c, sizeDp));
        d.setBounds(0, 0, dp(c, sizeDp), dp(c, sizeDp));
        return d;
    }

    /** a status pill: a square dot and a short text, on a tint of the same colour */
    /**
     * A row that shows only children that fit whole: one that doesn't fit is hidden, and later
     * (shorter) ones are still tried, so nothing is cut off mid-word ("Hooks on (map" at 1280).
     * Put the one that matters most first. Children it hid come back when there's room again.
     */
    static final class FitRow extends LinearLayout {
        private final java.util.Set<View> hidden = new java.util.HashSet<View>();

        FitRow(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            if (MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) {
                int room = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight(), used = 0;
                int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                for (int i = 0; i < getChildCount(); i++) {
                    View v = getChildAt(i);
                    if (v.getVisibility() == GONE && !hidden.contains(v)) continue;   // gone for its own reasons
                    v.measure(free, free);
                    LayoutParams lp = (LayoutParams) v.getLayoutParams();
                    int w = v.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                    boolean fits = used + w <= room;
                    if (fits) used += w;
                    if (fits && hidden.remove(v)) v.setVisibility(VISIBLE);
                    else if (!fits && v.getVisibility() != GONE) {
                        hidden.add(v);
                        v.setVisibility(GONE);
                    }
                }
            }
            super.onMeasure(ws, hs);
        }

        @Override
        public void removeAllViews() {
            hidden.clear();
            super.removeAllViews();
        }

        @Override
        public void removeView(View v) {
            hidden.remove(v);
            super.removeView(v);
        }
    }

    static TextView pill(LinearLayout list, String s, int color) {
        Context c = list.getContext();
        TextView t = new TextView(c);
        t.setText(s);
        size(t, 18);
        t.setTypeface(Ui.bold());
        t.setTextColor(TEXT);
        t.setSingleLine(true);
        t.setBackground(box(c, Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(110, Color.red(color), Color.green(color), Color.blue(color)), 12));
        t.setCompoundDrawables(square(c, color, 12), null, null, null);
        t.setCompoundDrawablePadding(dp(c, 12));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 16), dp(c, 8), dp(c, 18), dp(c, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 4), dp(c, 10), dp(c, 4));
        list.addView(t, lp);
        return t;
    }

    /** a small square dot (a mod row's state) */
    static View dot(Context c, int color, int sizeDp) {
        View v = new View(c);
        v.setBackground(square(c, color, sizeDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        lp.setMargins(dp(c, 4), 0, dp(c, 14), 0);
        v.setLayoutParams(lp);
        return v;
    }

    /** gives a Switch the app's look: a green track when on, a light knob, no ON/OFF text */
    static Switch style(Switch sw) {
        Context c = sw.getContext();
        sw.setTextOn("");
        sw.setTextOff("");
        int h = dp(c, 40);
        StateListDrawable track = new StateListDrawable();
        GradientDrawable on = box(c, ACCENT, 0, 20), off = box(c, Color.rgb(51, 64, 58), 0, 20);
        GradientDrawable dis = box(c, Color.rgb(30, 38, 34), Color.rgb(44, 54, 49), 20);
        for (GradientDrawable g : new GradientDrawable[] { on, off, dis }) g.setSize(2 * h, h);
        track.addState(new int[] { -android.R.attr.state_enabled }, dis);
        track.addState(new int[] { android.R.attr.state_checked }, on);
        track.addState(new int[0], off);
        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(Color.rgb(6, 22, 10));
        knob.setSize(h, h);
        GradientDrawable knobOff = new GradientDrawable();
        knobOff.setShape(GradientDrawable.OVAL);
        knobOff.setColor(Color.rgb(141, 153, 143));
        knobOff.setSize(h, h);
        StateListDrawable thumb = new StateListDrawable();
        int in = dp(c, 5);
        thumb.addState(new int[] { android.R.attr.state_checked }, new InsetDrawable(knob, in));
        thumb.addState(new int[0], new InsetDrawable(knobOff, in));
        sw.setThumbDrawable(thumb);
        sw.setTrackDrawable(track);
        // Android 4.4 sizes the thumb from its text plus this padding (not from the drawable, as
        // from 5.0): with no text, half the knob on each side makes it a knob wide, the switch two
        sw.setThumbTextPadding(h / 2);
        sw.setSwitchMinWidth(2 * h);
        return sw;
    }

    /** gives a CheckBox the app's look: a rounded square, green with a tick when ticked */
    static android.widget.CheckBox style(android.widget.CheckBox b) {
        Context c = b.getContext();
        int sz = dp(c, 34);
        GradientDrawable off = box(c, Color.argb(10, 255, 255, 255), Color.rgb(74, 92, 82), 8);
        off.setSize(sz, sz);
        Drawable on = tickBox(c, ACCENT, ON_ACCENT, 8, sz);   // one drawable, not a LayerDrawable (see TickBox)
        GradientDrawable dis = box(c, Color.argb(6, 255, 255, 255), Color.rgb(48, 58, 52), 8);
        dis.setSize(sz, sz);
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[] { -android.R.attr.state_enabled }, dis);
        st.addState(new int[] { android.R.attr.state_checked }, on);
        st.addState(new int[0], off);
        b.setButtonDrawable(st);
        b.setPadding(dp(c, 14), b.getPaddingTop(), b.getPaddingRight(), b.getPaddingBottom());
        return b;
    }

    /** a line: label on the left, a switch on the right */
    static Switch switchRow(LinearLayout list, String label) {
        Context c = list.getContext();
        LinearLayout r = row(c);
        TextView t = new TextView(c);
        t.setText(label);
        size(t, 19);
        t.setTextColor(TEXT);
        r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Switch sw = style(new Switch(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(c, 16);
        r.addView(sw, lp);
        r.setPadding(0, dp(c, 8), 0, dp(c, 8));
        list.addView(r);
        SettingsTab.tapRow(r, sw);   // the label toggles it too
        return sw;
    }

    /** monospace text on a dark box (logs) */
    static TextView mono(LinearLayout list) {
        Context c = list.getContext();
        TextView t = new TextView(c);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16 * t.getResources().getDisplayMetrics().scaledDensity * K);
        t.setTextColor(Color.rgb(196, 206, 200));
        t.setBackground(box(c, Color.argb(150, 6, 10, 8), LINE, 14));
        int p = dp(c, 16);
        t.setPadding(p, p, p, p);
        t.setTextIsSelectable(true);
        list.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return t;
    }

    static void line(LinearLayout list) {
        View v = new View(list.getContext());
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(list.getContext(), 2)));
        lp.setMargins(0, dp(list.getContext(), 14), 0, dp(list.getContext(), 14));
        list.addView(v, lp);
    }

    static void gap(LinearLayout list, int dp) {
        View g = new View(list.getContext());
        g.setMinimumHeight(dp(list.getContext(), dp));
        list.addView(g);
    }

    /**
     * Sizes are for the head unit's wide screen (1920x720 at density 1.5): the numbers
     * in this app are scaled by K so the screens fit it as designed.
     */
    static final float K = 0.66f;

    /** no text smaller than this (in this app's sp): it's read at arm's length, often at a glance */
    static final int SMALLEST = 17;

    /**
     * A fixed width that a smaller screen can't overflow: dp(v), but no more than share of the
     * screen's width. The layout is tuned for 1920 px (most Gen5W panels: 243x92 mm); the 8"
     * 16:9 Creta panels (176x99 mm, likely 1280x720, unconfirmed) are narrower. Same idea as the
     * dialogs' cap (Ask: min(dp(1100), 80%)).
     */
    static int wide(Context c, int v, float share) {
        return Math.min(dp(c, v), Math.round(c.getResources().getDisplayMetrics().widthPixels * share));
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density * K);
    }

    /** text size in "sp" as written in this app, scaled like dp */
    static void size(TextView t, float sp) {
        Typeface now = t.getTypeface();
        if (now != Typeface.MONOSPACE) t.setTypeface(now != null && now.isBold() ? bold() : regular());
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(sp, SMALLEST) * t.getResources().getDisplayMetrics().scaledDensity * K);
    }

    /**
     * A dialog in the app's look, with AlertDialog.Builder's calls (title, message, a view,
     * up to three buttons). show() returns the Dialog. With no buttons it's a "please wait":
     * a progress bar under the message.
     */
    static final class Ask {
        private final Context c;
        private CharSequence title, message;
        private View view, lead;
        private boolean cancelable = true;
        private final String[] labels = new String[3];
        private final DialogInterface.OnClickListener[] clicks = new DialogInterface.OnClickListener[3];
        private static final int POS = 0, NEG = 1, NEU = 2;

        Ask(Context c) {
            this.c = c;
        }

        Ask setTitle(CharSequence t) {
            title = t;
            return this;
        }

        Ask setMessage(CharSequence m) {
            message = m;
            return this;
        }

        /** a picture left of the title (the gear in Shift to P) */
        Ask setLead(View v) {
            lead = v;
            return this;
        }

        Ask setView(View v) {
            view = v;
            return this;
        }

        private String[] items;
        private boolean[] picked;
        private DialogInterface.OnMultiChoiceClickListener pick;

        /** a list to tick: a switch per item (picked is updated as the owner switches) */
        Ask setMultiChoiceItems(String[] items, boolean[] picked, DialogInterface.OnMultiChoiceClickListener k) {
            this.items = items;
            this.picked = picked;
            pick = k;
            return this;
        }

        Ask setCancelable(boolean b) {
            cancelable = b;
            return this;
        }

        Ask setPositiveButton(CharSequence l, DialogInterface.OnClickListener k) {
            labels[POS] = String.valueOf(l);
            clicks[POS] = k;
            return this;
        }

        Ask setNegativeButton(CharSequence l, DialogInterface.OnClickListener k) {
            labels[NEG] = String.valueOf(l);
            clicks[NEG] = k;
            return this;
        }

        Ask setNeutralButton(CharSequence l, DialogInterface.OnClickListener k) {
            labels[NEU] = String.valueOf(l);
            clicks[NEU] = k;
            return this;
        }

        Dialog show() {
            final Dialog d = new Dialog(c, android.R.style.Theme_Holo_Dialog_NoActionBar);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            // no taller than the screen: the title and the buttons stay, the middle scrolls
            LinearLayout box = panel(new FitColumn(c, 0), 32);
            if (lead != null) {
                LinearLayout top = row(c);
                top.addView(lead);
                LinearLayout words = column(c);
                words.setPadding(dp(c, 26), 0, 0, 0);
                if (title != null) title(words, String.valueOf(title));
                top.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                top.setPadding(0, 0, 0, dp(c, 14));
                box.addView(top);
            } else if (title != null) {
                title(box, String.valueOf(title));
            }
            ScrollView sv = new ScrollView(c);
            sv.setVerticalFadingEdgeEnabled(false);
            sv.setScrollbarFadingEnabled(false);   // a bar that stays: there's more below
            LinearLayout body = column(c);
            sv.addView(body);
            if (message != null) {
                TextView m = text(body, "", 19, false, GREY);
                m.setText(message);
            }
            if (items != null) {
                for (int i = 0; i < items.length; i++) {
                    final int n = i;
                    Switch sw = switchRow(body, items[i]);
                    sw.setChecked(picked != null && picked[i]);
                    sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                            if (picked != null) picked[n] = on;
                            if (pick != null) pick.onClick(d, n, on);
                        }
                    });
                }
            }
            if (view != null) {
                if (view.getParent() != null) ((ViewGroup) view.getParent()).removeView(view);
                body.addView(view);
            }
            // weight 1: the part that shrinks (FitColumn) when the whole is taller than the screen
            final LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            box.addView(sv, fill);
            boolean any = labels[POS] != null || labels[NEG] != null || labels[NEU] != null;
            if (!any) {
                // "please wait": HMG-API's mark with its cells going round (as the rail while an install runs)
                // left of the words, in place of Android's blue bar
                box.removeView(sv);
                LinearLayout wait = row(c);
                Rail.Mark mark = new Rail.Mark(c);
                mark.status(Rail.UPDATING);
                LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(c, 64), dp(c, 64));
                ml.rightMargin = dp(c, 22);
                wait.addView(mark, ml);
                wait.addView(sv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                box.addView(wait, fill);
            } else {
                LinearLayout buttons = row(c);
                buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                buttons.setPadding(0, dp(c, 16), 0, 0);
                for (final int which : new int[] { NEU, NEG, POS }) {
                    if (labels[which] == null) continue;
                    boolean danger = which == POS && labels[POS].matches("(?i)(remove|uninstall|delete|reset).*");
                    button(buttons, labels[which], which == POS ? (danger ? DANGER : PRIMARY) : SECONDARY, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            d.dismiss();
                            if (clicks[which] != null) clicks[which].onClick(d, which == POS ? DialogInterface.BUTTON_POSITIVE
                                    : which == NEG ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_NEUTRAL);
                        }
                    });
                }
                box.addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            d.setContentView(box);
            d.setCancelable(cancelable);
            Window w = d.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(c, 1100), Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.8f)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.7f);
            d.show();
            return d;
        }
    }

    /**
     * A segmented control: the choices side by side (stacked: vertical), the chosen one green. Its
     * buttons' ids are 1000 + their index and their tags the values.
     */
    static android.widget.RadioGroup segmented(Context c, String[] labels, String[] values, String chosen, boolean vertical) {
        android.widget.RadioGroup g = new android.widget.RadioGroup(c);
        g.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        g.setBackground(box(c, Color.argb(10, 255, 255, 255), Color.rgb(44, 54, 49), 14));
        g.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        for (int k = 0; k < labels.length; k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(c);
            rb.setButtonDrawable(new StateListDrawable());   // no radio circle
            rb.setText(labels[k]);
            size(rb, 19);
            rb.setTypeface(bold());
            rb.setGravity(Gravity.CENTER);
            rb.setPadding(dp(c, 22), 0, dp(c, 22), 0);
            rb.setTextColor(new android.content.res.ColorStateList(new int[][] { { android.R.attr.state_checked }, { -android.R.attr.state_enabled }, {} },
                    new int[] { ON_ACCENT, OFF, TEXT }));
            StateListDrawable back = new StateListDrawable();
            back.addState(new int[] { android.R.attr.state_checked }, box(c, ACCENT, 0, 11));
            back.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
            rb.setBackground(back);
            rb.setTag(values[k]);
            rb.setId(1000 + k);
            g.addView(rb, new android.widget.RadioGroup.LayoutParams(vertical ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(c, 52)));
            if (values[k].equals(chosen)) g.check(rb.getId());
        }
        return g;
    }

    /** tile colours (background, letter), as in the design; a mod keeps its pair (by its id) */
    private static final int[][] TILES = {
        { Color.rgb(30, 58, 95), Color.rgb(207, 226, 255) }, { Color.rgb(58, 47, 26), Color.rgb(245, 220, 160) },
        { Color.rgb(23, 58, 43), Color.rgb(185, 236, 210) }, { Color.rgb(23, 58, 58), Color.rgb(189, 240, 238) },
        { Color.rgb(59, 43, 90), Color.rgb(226, 214, 255) }, { Color.rgb(19, 48, 59), Color.rgb(191, 234, 246) },
        { Color.rgb(61, 38, 34), Color.rgb(255, 211, 204) },
    };
    static final int[] TILE_OFF = { Color.rgb(42, 47, 44), Color.rgb(201, 209, 204) };

    static int[] tileColours(String id) {
        return TILES[(id.hashCode() & 0x7fffffff) % TILES.length];
    }

    /** a mod's tile: its first letter on its colour pair (greyed when off) */
    static TextView tile(Context c, String id, String name, boolean off, int sizeDp) {
        TextView t = new TextView(c);
        String n = name.trim();
        t.setText(n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
        size(t, Math.max(SMALLEST, sizeDp * 2 / 5));
        t.setTypeface(Ui.bold());
        t.setGravity(Gravity.CENTER);
        int[] k = off ? TILE_OFF : tileColours(id);
        t.setTextColor(k[1]);
        t.setBackground(box(c, k[0], 0, Math.max(10, sizeDp / 4)));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return t;
    }

    /** a filter chip: light when chosen, outlined when not */
    static TextView chip(LinearLayout row, String label, boolean on, View.OnClickListener click) {
        Context c = row.getContext();
        TextView t = new TextView(c);
        t.setText(label);
        size(t, 18);
        t.setTypeface(Ui.bold());
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(on ? Color.rgb(15, 19, 17) : Color.rgb(207, 215, 210));
        t.setBackground(on ? box(c, TEXT, 0, 24) : box(c, 0, Color.rgb(52, 64, 58), 24));
        t.setPadding(dp(c, 20), 0, dp(c, 20), 0);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 48));
        lp.setMargins(0, 0, dp(c, 10), 0);
        row.addView(t, lp);
        return t;
    }

    /** a text box in the look (search, settings' text and numbers) */
    static android.widget.EditText field(Context c, String hint) {
        android.widget.EditText t = new android.widget.EditText(c);
        t.setHint(hint);
        t.setHintTextColor(OFF);
        t.setTextColor(TEXT);
        size(t, 20);
        t.setSingleLine(true);
        t.setBackground(box(c, Color.argb(10, 255, 255, 255), Color.rgb(44, 54, 49), 14));
        t.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        t.setMinHeight(dp(c, 58));
        return t;
    }

    /** a tick, drawn (no font on 4.4 is sure to have one) */
    /** a tick on its own (color), over nothing */
    static Drawable tick(int color) {
        return new TickBox(0, color, 0, -1);
    }

    /** a filled rounded square (fill, radius dp) with a tick in it: a ticked box or a done step */
    static Drawable tickBox(Context c, int fill, int tickColor, int radiusDp, int sizePx) {
        return new TickBox(fill, tickColor, dp(c, radiusDp), sizePx);
    }

    /**
     * The tick, drawn on a rounded square (fill 0: none). One Drawable, with a ConstantState:
     * Android 4.4 copies drawables through getConstantState().newDrawable() when a state list
     * or a LayerDrawable is mutated (a CheckBox being ticked does that), and an anonymous
     * Drawable has none (NullPointerException in LayerDrawable$LayerState, Settings > Wi-Fi).
     */
    static final class TickBox extends Drawable {
        private final int fill, color, radius, size;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final android.graphics.RectF r = new android.graphics.RectF();

        TickBox(int fill, int color, int radius, int size) {
            this.fill = fill;
            this.color = color;
            this.radius = radius;
            this.size = size;
        }

        @Override
        public void draw(Canvas cv) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            if (fill != 0) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(fill);
                r.set(b);
                cv.drawRoundRect(r, radius, radius, p);
            }
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, w * 0.12f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            path.reset();
            path.moveTo(b.left + w * 0.26f, b.top + h * 0.52f);
            path.lineTo(b.left + w * 0.44f, b.top + h * 0.70f);
            path.lineTo(b.left + w * 0.76f, b.top + h * 0.34f);
            cv.drawPath(path, p);
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter cf) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public ConstantState getConstantState() {
            return new ConstantState() {
                @Override
                public Drawable newDrawable() {
                    return new TickBox(fill, color, radius, size);
                }

                @Override
                public int getChangingConfigurations() {
                    return 0;
                }
            };
        }
    }

    /** Run off the UI thread, then show the result on it. */
    abstract static class Job<T> {
        abstract T work() throws Exception;

        abstract void done(T result, Exception error);

        void start(final Activity a) {
            new Thread("hmgapi-job") {
                @Override
                public void run() {
                    T r = null;
                    Exception err = null;
                    try {
                        r = work();
                    } catch (Exception e) {
                        err = e;
                    }
                    final T fr = r;
                    final Exception fe = err;
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // not on a closed screen: finishing, or destroyed without finishing (a
                            // configuration change, such as the display's day/night switch, recreates
                            // it), where a dialog done() shows would throw BadTokenException
                            if (!a.isFinishing() && !a.isDestroyed()) done(fr, fe);
                        }
                    });
                }
            }.start();
        }
    }

    /** an owner switch kept by hmgapid (allow <name> on|off); inverted: the switch shows the opposite */
    static void allowSwitch(final Activity a, final Switch sw, final String name, final boolean inverted, final Runnable changed) {
        sw.setEnabled(false);
        new Job<Hmgapid.Result>() {
            @Override
            Hmgapid.Result work() throws Exception {
                return Hmgapid.call("allow", name);
            }

            @Override
            void done(Hmgapid.Result r, Exception e) {
                boolean on = e == null && r.code == 0 && r.output.trim().equals("on");
                sw.setChecked(inverted ? !on : on);
                sw.setEnabled(true);
                sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, final boolean checked) {
                        new Job<Hmgapid.Result>() {
                            @Override
                            Hmgapid.Result work() throws Exception {
                                return Hmgapid.call("allow", name, (checked ^ inverted) ? "on" : "off");
                            }

                            @Override
                            void done(Hmgapid.Result r, Exception e) {
                                if (e != null || r.code != 0) {
                                    android.widget.Toast.makeText(a, "Couldn't save it", android.widget.Toast.LENGTH_SHORT).show();
                                } else if (changed != null) {
                                    changed.run();
                                }
                            }
                        }.start(a);
                    }
                });
            }
        }.start(a);
    }
}
