package com.topbrand.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Brand typefaces bundled in assets/fonts (all SIL Open Font License). */
public final class Fonts {
    private static Typeface display, body, bodyBold, mono;

    private Fonts() {
    }

    public static synchronized void init(Context c) {
        if (display != null) return;
        display = load(c, "fonts/unbounded_bold.ttf", Typeface.DEFAULT_BOLD);
        body = load(c, "fonts/dmsans_regular.ttf", Typeface.DEFAULT);
        bodyBold = load(c, "fonts/dmsans_bold.ttf", Typeface.DEFAULT_BOLD);
        mono = load(c, "fonts/jetbrainsmono_bold.ttf", Typeface.MONOSPACE);
    }

    private static Typeface load(Context c, String path, Typeface fallback) {
        try {
            return Typeface.createFromAsset(c.getAssets(), path);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    public static Typeface display() { return display; }

    public static Typeface body() { return body; }

    public static Typeface bodyBold() { return bodyBold; }

    public static Typeface mono() { return mono; }

    /** Applies fonts by view tag: "display", "mono", "bold"; everything else gets the body face. */
    public static void apply(View v) {
        if (v instanceof TextView) {
            Object tag = v.getTag();
            TextView t = (TextView) v;
            if ("display".equals(tag)) t.setTypeface(display);
            else if ("mono".equals(tag)) t.setTypeface(mono);
            else if ("bold".equals(tag)) t.setTypeface(bodyBold);
            else t.setTypeface(body);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                apply(g.getChildAt(i));
            }
        }
    }
}
