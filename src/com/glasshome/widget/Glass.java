package com.glasshome.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import java.io.File;
import java.io.FileOutputStream;

/** Settings, the pre-blurred wallpaper cache and the shader. */
final class Glass {
    static final String RES_PKG = "com.motorola.launcher3";
    private static Bitmap cached;
    private static long stamp;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("glass", Context.MODE_PRIVATE); }
    static File source(Context c) { return new File(c.getFilesDir(), "glass_source.png"); }
    static File blurred(Context c) { return new File(c.getFilesDir(), "glass_blur.png"); }

    static synchronized Bitmap wallpaper(Context c) {
        File f = blurred(c);
        if (!f.exists()) return null;
        if (cached == null || stamp != f.lastModified()) {
            cached = BitmapFactory.decodeFile(f.getPath());
            stamp = f.lastModified();
        }
        return cached;
    }

    /** Runs once per wallpaper or blur change, never per frame. */
    static void rebuild(Context c, int radius) throws Exception {
        Bitmap src = BitmapFactory.decodeFile(source(c).getPath());
        if (src == null) return;
        Bitmap small = Bitmap.createScaledBitmap(src, Math.max(1, src.getWidth() / 8),
                Math.max(1, src.getHeight() / 8), true).copy(Bitmap.Config.ARGB_8888, true);
        if (radius > 0) {
            int w = small.getWidth(), h = small.getHeight();
            int[] a = new int[w * h], b = new int[w * h];
            small.getPixels(a, 0, w, 0, 0, w, h);
            for (int i = 0; i < 3; i++) {
                box(a, b, w, h, radius, 1, w);
                box(b, a, h, w, radius, w, 1);
            }
            small.setPixels(a, 0, w, 0, 0, w, h);
        }
        try (FileOutputStream out = new FileOutputStream(blurred(c))) {
            small.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void box(int[] in, int[] out, int len, int lines, int r, int step, int lineStep) {
        for (int l = 0; l < lines; l++) {
            int base = l * lineStep, red = 0, g = 0, b = 0, n = 2 * r + 1;
            for (int i = -r; i <= r; i++) {
                int p = in[base + Math.min(len - 1, Math.max(0, i)) * step];
                red += p >> 16 & 255; g += p >> 8 & 255; b += p & 255;
            }
            for (int i = 0; i < len; i++) {
                out[base + i * step] = 0xff000000 | (red / n) << 16 | (g / n) << 8 | b / n;
                int add = in[base + Math.min(len - 1, i + r + 1) * step];
                int sub = in[base + Math.max(0, i - r) * step];
                red += (add >> 16 & 255) - (sub >> 16 & 255);
                g += (add >> 8 & 255) - (sub >> 8 & 255);
                b += (add & 255) - (sub & 255);
            }
        }
    }

    static final String SHADER = String.join("\n",
        "uniform shader content;",
        "uniform float2 size; uniform float2 origin; uniform float2 scale;",
        "uniform float radius; uniform float band; uniform float bend; uniform float disperse; uniform float tint; uniform float px;",
        "float sdf(float2 p, float2 h, float r) { float2 q = abs(p) - h + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }",
        "half4 tex(float2 c) { return content.eval((origin + c) * scale); }",
        "half4 main(float2 c) {",
        "  float2 h = size * 0.5; float2 p = c - h;",
        "  float r = min(radius, min(h.x, h.y));",
        "  float d = sdf(p, h, r);",
        "  if (d > 0.5) return half4(0.0);",
        "  float inside = -d;",
        "  if (inside >= band) return half4(mix(tex(c).rgb, half3(1.0), half(tint)), 1.0);",
        "  float2 q = abs(p) - h + r;",
        "  float2 n = (q.x > 0.0 || q.y > 0.0) ? normalize(max(q, 0.0) + 0.0001) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));",
        "  n *= sign(p + 0.0001);",
        "  float x = clamp(1.0 - inside / band, 0.0, 1.0);",
        "  float2 off = -n * (1.0 - sqrt(1.0 - x * x)) * bend;",
        "  half3 col = tex(c + off).rgb;",
        "  if (disperse > 0.0) { col.r = tex(c + off * (1.0 + disperse)).r; col.b = tex(c + off * (1.0 - disperse)).b; }",
        "  col = mix(col, half3(1.0), half(tint));",
        "  float light = abs(dot(n, float2(0.7071, 0.7071)));",
        "  float rim = 1.0 - smoothstep(0.0, 1.5 * px, inside);",
        "  float glow = x * x * x;",
        "  col += half3((rim * 0.65 + glow * 0.18) * (0.25 + 0.75 * light * light));",
        "  float a = clamp(0.5 - d, 0.0, 1.0);",
        "  return half4(col * half(a), half(a));",
        "}");
}
