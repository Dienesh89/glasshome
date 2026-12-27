package com.glasshome.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.RemoteViews;

/** Runs inside the launcher process when hosted by this launcher, so it knows its screen position. */
@RemoteViews.RemoteView
public class GlassView extends FrameLayout {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RuntimeShader shader = new RuntimeShader(Glass.SHADER);
    private final int[] loc = new int[2];
    private int lastX, lastY;
    private Bitmap bitmap;
    private BitmapShader input;
    private final ViewTreeObserver.OnPreDrawListener follow = () -> {
        getLocationOnScreen(loc);
        if (loc[0] != lastX || loc[1] != lastY) invalidate();
        return true;
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (p, k) -> invalidate();

    public GlassView(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(follow);
        Glass.prefs(getContext()).registerOnSharedPreferenceChangeListener(changed);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(follow);
        Glass.prefs(getContext()).unregisterOnSharedPreferenceChangeListener(changed);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        SharedPreferences s = Glass.prefs(getContext());
        float px = getResources().getDisplayMetrics().density;
        float radius = s.getInt("radius", 32) * px;
        Bitmap b = Glass.wallpaper(getContext());
        getLocationOnScreen(loc);
        lastX = loc[0];
        lastY = loc[1];
        if (b == null || !canvas.isHardwareAccelerated()) {
            paint.setShader(null);
            paint.setColor(0x55ffffff);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            return;
        }
        if (b != bitmap) {
            bitmap = b;
            input = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("content", input);
        }
        Rect screen = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        shader.setFloatUniform("size", getWidth(), getHeight());
        shader.setFloatUniform("origin", loc[0], loc[1]);
        shader.setFloatUniform("scale", b.getWidth() / (float) screen.width(), b.getHeight() / (float) screen.height());
        shader.setFloatUniform("radius", radius);
        shader.setFloatUniform("band", Math.max(1f, s.getInt("band", 18) * px));
        shader.setFloatUniform("bend", s.getInt("bend", 28) * px);
        shader.setFloatUniform("disperse", s.getInt("disperse", 0) / 100f);
        shader.setFloatUniform("tint", s.getInt("tint", 8) / 100f);
        shader.setFloatUniform("px", px);
        paint.setShader(shader);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
    }
}
