package com.glasshome

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var bg: ImageView
    private val widgets = mutableListOf<GlassView>()
    private val prefs by lazy { getSharedPreferences("s", 0) }
    private val photo by lazy { File(filesDir, "wall") }
    private val tick = object : Runnable {
        override fun run() { widgets.forEach { it.invalidate() }; root.postDelayed(this, 5000) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Cfg.blur = prefs.getInt("blur", 4)
        Cfg.corner = prefs.getInt("corner", 36)
        Cfg.refraction = prefs.getInt("refraction", 50)
        Cfg.disperse = prefs.getInt("disperse", 10)
        Cfg.size = prefs.getInt("size", 100)
        root = FrameLayout(this)
        bg = ImageView(this)
        root.addView(bg, -1, -1)
        root.setOnLongClickListener { settings(); true }
        add("clock", 300, 140, 30, 80, { now("HH:mm") to now("EEEE, d MMMM") }) {
            open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        }
        add("battery", 140, 140, 30, 250, { "${battery()}%" to "Battery" }) {
            open(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
        }
        add("apps", 140, 140, 190, 250, { "Apps" to "Tap to open" }) { drawer() }
        add("set", 300, 90, 30, 420, { "Customise" to "" }) { settings() }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) load()
        }
        setContentView(root)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun now(f: String) = SimpleDateFormat(f, Locale.getDefault()).format(Date())
    private fun battery() = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
    private fun open(i: Intent) { runCatching { startActivity(i) } }

    private fun add(key: String, w: Int, h: Int, px: Int, py: Int, text: () -> Pair<String, String>, tap: () -> Unit) {
        val v = GlassView(this, key, text)
        v.tag = w to h
        v.onTap = tap
        v.x = prefs.getFloat("${key}x", dp(px).toFloat())
        v.y = prefs.getFloat("${key}y", dp(py).toFloat())
        widgets.add(v)
        root.addView(v, FrameLayout.LayoutParams(dp(w) * Cfg.size / 100, dp(h) * Cfg.size / 100))
    }

    private fun load() {
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        val strength = Cfg.blur
        thread {
            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(full)
            val src = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    d.setTargetSampleSize(maxOf(1, minOf(info.size.width / w, info.size.height / h)))
                }
            }.getOrNull()
            if (src != null) {
                val s = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
                val m = Matrix()
                m.setScale(s, s)
                m.postTranslate((w - src.width * s) / 2, (h - src.height * s) / 2)
                canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                val p = Paint()
                p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(0xFF0F2027.toInt(), 0xFF7B2FF7.toInt(), 0xFFF7797D.toInt()), null, Shader.TileMode.CLAMP)
                canvas.drawPaint(p)
                p.shader = null
                p.color = 0x99FFD166.toInt()
                canvas.drawCircle(w * 0.75f, h * 0.25f, w * 0.28f, p)
                p.color = 0x9906D6A0.toInt()
                canvas.drawCircle(w * 0.2f, h * 0.6f, w * 0.34f, p)
            }
            val small = blur(Bitmap.createScaledBitmap(full, w / 8, h / 8, true), strength)
            runOnUiThread {
                bg.setImageBitmap(full)
                Cfg.blurred = small
                Cfg.ratioX = small.width.toFloat() / w
                Cfg.ratioY = small.height.toFloat() / h
                widgets.forEach { it.invalidate() }
            }
        }
    }

    private fun blur(b: Bitmap, r: Int): Bitmap {
        if (r == 0) return b
        val w = b.width
        val h = b.height
        var a = IntArray(w * h)
        var o = IntArray(w * h)
        b.getPixels(a, 0, w, 0, 0, w, h)
        repeat(6) { pass ->
            val horizontal = pass % 2 == 0
            for (y in 0 until h) for (x in 0 until w) {
                var red = 0
                var green = 0
                var blue = 0
                for (k in -r..r) {
                    val c = if (horizontal) a[y * w + (x + k).coerceIn(0, w - 1)]
                            else a[(y + k).coerceIn(0, h - 1) * w + x]
                    red += Color.red(c); green += Color.green(c); blue += Color.blue(c)
                }
                val n = 2 * r + 1
                o[y * w + x] = Color.rgb(red / n, green / n, blue / n)
            }
            a = o.also { o = a }
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun drawer() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
        val names = apps.map { it.loadLabel(pm).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Apps").setItems(names) { _, i ->
            pm.getLaunchIntentForPackage(apps[i].activityInfo.packageName)?.let { open(it) }
        }.show()
    }

    private fun settings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(12), dp(20), dp(12))
        fun slider(name: String, key: String, max: Int, value: Int, set: (Int) -> Unit) {
            box.addView(TextView(this).apply { text = name })
            val s = SeekBar(this)
            s.max = max
            s.progress = value
            s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, user: Boolean) {
                    set(p)
                    widgets.forEach { it.invalidate() }
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {
                    prefs.edit().putInt(key, bar.progress).apply()
                    if (key == "blur") load()
                }
            })
            box.addView(s)
        }
        slider("Blur", "blur", 10, Cfg.blur) { Cfg.blur = it }
        slider("Corner roundness", "corner", 70, Cfg.corner) { Cfg.corner = it }
        slider("Refraction", "refraction", 100, Cfg.refraction) { Cfg.refraction = it }
        slider("Rainbow edge", "disperse", 30, Cfg.disperse) { Cfg.disperse = it }
        slider("Widget size", "size", 130, Cfg.size) { p ->
            Cfg.size = maxOf(60, p)
            widgets.forEach {
                val (w, h) = it.tag as Pair<*, *>
                it.layoutParams = FrameLayout.LayoutParams(dp(w as Int) * Cfg.size / 100, dp(h as Int) * Cfg.size / 100)
            }
        }
        AlertDialog.Builder(this).setTitle("Customise").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Wallpaper") { _, _ ->
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
            }
            .setNeutralButton("Default launcher") { _, _ -> open(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .setNegativeButton("Close", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        contentResolver.openInputStream(uri)?.use { input -> photo.outputStream().use { input.copyTo(it) } }
        load()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}
    override fun onResume() { super.onResume(); root.post(tick) }
    override fun onPause() { super.onPause(); root.removeCallbacks(tick) }
}
