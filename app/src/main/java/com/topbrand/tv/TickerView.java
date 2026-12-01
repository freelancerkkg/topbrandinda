package com.topbrand.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Smooth, endlessly scrolling news ticker. */
public class TickerView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private float offset = 0f;
    private float segmentWidth = 0f;
    private long lastFrame = 0L;
    private static final String SEP = "     \u25C6     ";

    public TickerView(Context context) {
        super(context);
        init();
    }

    public TickerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        paint.setColor(Color.WHITE);
        sepPaint.setColor(Color.rgb(200, 240, 60));
        if (Fonts.body() != null) {
            paint.setTypeface(Fonts.body());
        }
        sepPaint.setTypeface(android.graphics.Typeface.DEFAULT); // system font has the ◆ glyph
    }

    public void setText(String value) {
        String t = value == null ? "" : value.trim();
        if (t.equals(text)) return;
        text = t;
        offset = 0f;
        measure();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        paint.setTextSize(h * 0.42f);
        sepPaint.setTextSize(h * 0.42f);
        measure();
    }

    private void measure() {
        segmentWidth = text.isEmpty() ? 0f : paint.measureText(text) + sepPaint.measureText(SEP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (text.isEmpty() || segmentWidth <= 0) return;
        long now = SystemClock.uptimeMillis();
        if (lastFrame != 0L) {
            float speed = getHeight() * 1.8f; // px per second
            offset -= speed * (now - lastFrame) / 1000f;
            while (offset <= -segmentWidth) offset += segmentWidth;
        }
        lastFrame = now;
        float baseline = getHeight() / 2f - (paint.descent() + paint.ascent()) / 2f;
        float x = offset + getHeight() * 0.4f;
        while (x < getWidth()) {
            canvas.drawText(text, x, baseline, paint);
            float tw = paint.measureText(text);
            canvas.drawText(SEP, x + tw, baseline, sepPaint);
            x += segmentWidth;
        }
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        lastFrame = 0L;
    }
}
