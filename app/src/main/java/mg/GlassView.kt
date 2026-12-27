package mg

import android.content.Context
import android.graphics.*
import android.view.View

private const val AGSL = """
uniform shader content;
uniform float2 size;
uniform float2 origin;
uniform float2 ratio;
uniform float radius;
uniform float band;
uniform float amount;
uniform float disperse;

half4 pick(float2 p) { return content.eval((p + origin) * ratio); }

half4 main(float2 p) {
    float2 h = size * 0.5;
    float2 c = p - h;
    float2 q = abs(c) - h + radius;
    float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    if (-sd >= band) return half4(pick(p).rgb * 0.9 + 0.08, 1.0);
    float2 n = (q.x > 0.0 && q.y > 0.0) ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    n *= sign(c);
    float x = clamp(1.0 + sd / band, 0.0, 1.0);
    float2 d = -n * (1.0 - sqrt(1.0 - x * x)) * amount;
    half3 col = pick(p + d).rgb;
    if (disperse > 0.0) {
        col.r = pick(p + d * (1.0 + disperse)).r;
        col.b = pick(p + d * (1.0 - disperse)).b;
    }
    col = col * 0.9 + 0.08;
    float lit = 0.4 + 0.6 * abs(dot(n, float2(0.707, 0.707)));
    float rim = smoothstep(4.0, 0.0, -sd);
    float glow = smoothstep(band, 0.0, -sd);
    col = mix(col, half3(1.0), rim * lit * 0.8 + glow * glow * lit * 0.15);
    return half4(col, 1.0);
}
"""

object Cfg {
    var blurred: Bitmap? = null
    var ratioX = 1f
    var ratioY = 1f
    var blur = 4
    var corner = 36
    var refraction = 50
    var disperse = 10
}

class GlassView(c: Context, private val label: () -> Pair<String, String>) : View(c) {
    private val shader = RuntimeShader(AGSL)
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; setShadowLayer(8f, 0f, 2f, 0x66000000)
    }
    private var bound: Bitmap? = null
    private val at = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        val bmp = Cfg.blurred ?: return
        if (bmp !== bound) {
            val s = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            s.filterMode = BitmapShader.FILTER_MODE_LINEAR
            shader.setInputShader("content", s)
            bound = bmp
        }
        val dp = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(Cfg.corner * dp, w / 2, h / 2)
        shader.setFloatUniform("size", w, h)
        getLocationInWindow(at)
        shader.setFloatUniform("origin", at[0].toFloat(), at[1].toFloat())
        shader.setFloatUniform("ratio", Cfg.ratioX, Cfg.ratioY)
        shader.setFloatUniform("radius", r)
        shader.setFloatUniform("band", 24 * dp)
        shader.setFloatUniform("amount", Cfg.refraction * dp)
        shader.setFloatUniform("disperse", Cfg.disperse / 100f)
        // AGSL needs a GPU canvas
        canvas.drawRoundRect(0f, 0f, w, h, r, r, if (canvas.isHardwareAccelerated) glass else ink)
        val (big, small) = label()
        ink.textSize = minOf(h * 0.34f, w * 0.26f)
        canvas.drawText(big, w / 2, if (small.isEmpty()) h * 0.62f else h * 0.54f, ink)
        ink.textSize = minOf(h * 0.13f, w * 0.09f)
        canvas.drawText(small, w / 2, h * 0.78f, ink)
    }

}
