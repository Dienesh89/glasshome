package mg

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.*
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

class Main : Activity() {
    private var items = mutableListOf<JSONObject>()
    private var page = 0
    private var w = 0
    private var h = 0
    private var top = 0
    private var bottom = 0
    private lateinit var root: FrameLayout
    private lateinit var bg: ImageView
    private lateinit var desk: Desk
    private var overlay: View? = null
    private val glasses = mutableListOf<GlassView>()
    private val pages = mutableListOf<FrameLayout>()
    private val prefs by lazy { getSharedPreferences("s", 0) }
    private val photo by lazy { File(filesDir, "wall") }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val cellW get() = w / 4
    private val dockH get() = dp(96)
    private val gridH get() = h - top - bottom - dockH - dp(20)
    private val cellH get() = gridH / 6

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Cfg.blur = prefs.getInt("blur", 4)
        Cfg.corner = prefs.getInt("corner", 28)
        Cfg.refraction = prefs.getInt("refraction", 50)
        Cfg.disperse = prefs.getInt("disperse", 10)
        window.statusBarColor = 0
        window.navigationBarColor = 0
        window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this)
        bg = ImageView(this)
        desk = Desk(this)
        root.addView(bg, -1, -1)
        root.addView(desk, -1, -1)
        root.setOnApplyWindowInsetsListener { _, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars())
            top = bars.top; bottom = bars.bottom
            root.post { build() }
            i
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            if (r - l != w || b - t != h) { w = r - l; h = b - t; wallpaper(); root.post { build() } }
        }
        setContentView(root)
    }

    private fun apps() = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
        .distinctBy { it.first }.sortedBy { it.second.lowercase() }

    private fun item(type: String, pg: Int, x: Int, y: Int, sx: Int = 1, sy: Int = 1) =
        JSONObject().put("t", type).put("p", pg).put("x", x).put("y", y).put("w", sx).put("h", sy)

    private fun load() {
        val saved = prefs.getString("items", null)
        if (saved != null) {
            val a = JSONArray(saved)
            items = MutableList(a.length()) { a.getJSONObject(it) }
            return
        }
        items = mutableListOf(item("clock", 0, 0, 0, 4, 2), item("date", 0, 0, 2, 2, 1), item("battery", 0, 2, 2, 2, 1))
        val installed = apps()
        listOf(Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://google.com")), Intent("android.media.action.STILL_IMAGE_CAMERA"))
            .forEachIndexed { i, intent ->
                packageManager.resolveActivity(intent, 0)?.let { items.add(item("app", -1, i, 0).put("pkg", it.activityInfo.packageName)) }
            }
        installed.take(8).forEachIndexed { i, a -> items.add(item("app", 0, i % 4, 4 + i / 4).put("pkg", a.first)) }
    }

    private fun save() = prefs.edit().putString("items", JSONArray(items).toString()).apply()

    private fun icon(pkg: String, label: Boolean, color: Int = Color.WHITE): TextView {
        val v = TextView(this)
        val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        val d = info?.loadIcon(packageManager)
        d?.setBounds(0, 0, dp(52), dp(52))
        v.setCompoundDrawables(null, d, null, null)
        style(v, if (label) info?.loadLabel(packageManager)?.toString() ?: "" else "", color)
        v.setOnClickListener { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } }
        return v
    }

    private fun style(v: TextView, s: String, color: Int) {
        v.text = s; v.gravity = Gravity.CENTER_HORIZONTAL; v.maxLines = 1
        v.ellipsize = TextUtils.TruncateAt.END; v.textSize = 12f; v.setTextColor(color)
        v.setPadding(dp(4), dp(8), dp(4), 0); v.compoundDrawablePadding = dp(6)
    }

    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    private fun folderView(o: JSONObject): View {
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(0, dp(8), 0, 0)
        val grid = GridLayout(this); grid.columnCount = 2; grid.background = round(0xAAFFFFFF.toInt(), 18)
        grid.setPadding(dp(6), dp(6), dp(6), dp(6))
        val a = o.getJSONArray("apps")
        for (i in 0 until minOf(4, a.length())) {
            val d = runCatching { packageManager.getApplicationIcon(a.getString(i)) }.getOrNull()
            grid.addView(ImageView(this).apply { setImageDrawable(d); setPadding(dp(1), dp(1), dp(1), dp(1)) }, dp(20), dp(20))
        }
        box.addView(grid, dp(52), dp(52))
        val name = TextView(this); style(name, o.optString("name", "Folder"), Color.WHITE); box.addView(name)
        box.setOnClickListener { openFolder(o) }
        return box
    }

    private fun build() {
        if (w == 0) return
        if (items.isEmpty()) load()
        desk.removeAllViews(); glasses.clear(); pages.clear()
        val count = maxOf(1, (items.maxOfOrNull { it.getInt("p") } ?: 0) + 1)
        page = page.coerceIn(0, count - 1)
        for (p in 0 until count) {
            val f = FrameLayout(this)
            f.setOnLongClickListener { homeMenu(it); true }
            f.translationX = ((p - page) * w).toFloat()
            desk.addView(f, FrameLayout.LayoutParams(w, gridH).apply { topMargin = top })
            pages.add(f)
        }
        val dock = FrameLayout(this)
        desk.addView(dock, FrameLayout.LayoutParams(w, dockH).apply { topMargin = h - bottom - dockH })
        val dots = TextView(this); dots.gravity = Gravity.CENTER; dots.setTextColor(Color.WHITE); dots.tag = "dots"
        dots.text = (0 until count).joinToString("  ") { if (it == page) "●" else "•" }
        desk.addView(dots, FrameLayout.LayoutParams(w, dp(20)).apply { topMargin = top + gridH })
        for (o in items) {
            val p = o.getInt("p")
            val view: View = when (o.getString("t")) {
                "app" -> icon(o.getString("pkg"), p >= 0)
                "folder" -> folderView(o)
                else -> GlassView(this) { widgetText(o.getString("t")) }.also { glasses.add(it) }
            }
            view.setOnLongClickListener { v -> v.startDragAndDrop(null, View.DragShadowBuilder(v), o, 0); true }
            val m = if (view is GlassView) dp(8) else 0
            val lp = FrameLayout.LayoutParams(cellW * o.getInt("w") - 2 * m, (if (p < 0) dockH else cellH * o.getInt("h")) - 2 * m)
            lp.leftMargin = cellW * o.getInt("x") + m
            lp.topMargin = (if (p < 0) 0 else cellH * o.getInt("y")) + m
            (if (p < 0) dock else pages[p]).addView(view, lp)
        }
    }

    private fun widgetText(type: String): Pair<String, String> {
        fun now(f: String) = SimpleDateFormat(f, Locale.getDefault()).format(Date())
        return when (type) {
            "clock" -> now("h:mm") to now("EEEE, d MMMM")
            "date" -> now("d MMM") to now("EEEE")
            else -> "${getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%" to "Battery"
        }
    }

    private fun free(o: JSONObject, p: Int, x: Int, y: Int): Boolean {
        val sx = o.getInt("w"); val sy = o.getInt("h")
        if (x + sx > 4 || y + sy > if (p < 0) 1 else 6) return false
        return items.none { it !== o && it.getInt("p") == p && x < it.getInt("x") + it.getInt("w") && x + sx > it.getInt("x") &&
            y < it.getInt("y") + it.getInt("h") && y + sy > it.getInt("y") }
    }

    private fun place(o: JSONObject) {
        for (p in page..page + 20) for (y in 0 until 6) for (x in 0 until 4) if (free(o, p, x, y)) {
            o.put("p", p).put("x", x).put("y", y); items.add(o); page = p; save(); build(); return
        }
    }

    private fun drop(o: JSONObject, px: Float, py: Float) {
        if (py < top + dp(56) && o.getInt("y") + o.getInt("p") != 0) { remove(o, px > w / 2); return }
        val dock = py > h - bottom - dockH
        if (!dock && (px > w - dp(24) || px < dp(24))) {
            val p = page + if (px > w / 2) 1 else -1
            if (p >= 0) for (y in 0 until 6) for (x in 0 until 4) if (free(o, p, x, y)) {
                o.put("p", p).put("x", x).put("y", y); page = p; save(); build(); return
            }
            return
        }
        val p = if (dock) -1 else page
        val x = Math.round(px / cellW - o.getInt("w") / 2f).coerceIn(0, 4 - o.getInt("w"))
        val y = if (dock) 0 else Math.round((py - top) / cellH - o.getInt("h") / 2f).coerceIn(0, 6 - o.getInt("h"))
        if (o.getInt("p") == p && o.getInt("x") == x && o.getInt("y") == y) { itemMenu(o, x, y, dock); return }
        val hit = items.firstOrNull { it !== o && it.getInt("p") == p && it.getInt("x") == x && it.getInt("y") == y }
        if (hit != null && o.getString("t") == "app" && hit.getString("t") in listOf("app", "folder")) {
            if (hit.getString("t") == "app") hit.put("t", "folder").put("name", "Folder").put("apps", JSONArray().put(hit.remove("pkg")))
            hit.getJSONArray("apps").put(o.getString("pkg")); items.remove(o)
        } else if (free(o, p, x, y)) o.put("p", p).put("x", x).put("y", y)
        save(); build()
    }

    private fun remove(o: JSONObject, uninstall: Boolean) {
        if (uninstall && o.getString("t") == "app") startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + o.getString("pkg"))))
        else { items.remove(o); save(); build() }
    }

    private fun itemMenu(o: JSONObject, x: Int, y: Int, dock: Boolean) {
        val anchor = View(this)
        desk.addView(anchor, FrameLayout.LayoutParams(cellW, 1).apply {
            leftMargin = x * cellW; topMargin = if (dock) h - bottom - dockH else top + y * cellH })
        val m = PopupMenu(this, anchor)
        if (o.getString("t") == "app") { m.menu.add("App info"); m.menu.add("Uninstall") }
        m.menu.add("Remove")
        m.setOnMenuItemClickListener {
            when (it.title) {
                "App info" -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + o.getString("pkg"))))
                "Uninstall" -> remove(o, true)
                else -> remove(o, false)
            }
            true
        }
        m.show()
    }

    private fun homeMenu(v: View) {
        val names = arrayOf("Add clock widget", "Add date widget", "Add battery widget", "Change wallpaper", "Glass settings", "Default launcher")
        AlertDialog.Builder(this).setItems(names) { _, i ->
            when (i) {
                0 -> place(item("clock", 0, 0, 0, 4, 2))
                1 -> place(item("date", 0, 0, 0, 2, 1))
                2 -> place(item("battery", 0, 0, 0, 2, 1))
                3 -> startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
                4 -> glassSettings()
                else -> startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            }
        }.show()
    }

    private fun glassSettings() {
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(20), dp(12), dp(20), dp(12))
        fun slider(name: String, key: String, max: Int, value: Int, set: (Int) -> Unit) {
            box.addView(TextView(this).apply { text = name })
            val s = SeekBar(this); s.max = max; s.progress = value
            s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, user: Boolean) { set(p); glasses.forEach { it.invalidate() } }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {
                    prefs.edit().putInt(key, bar.progress).apply()
                    if (key == "blur") wallpaper()
                }
            })
            box.addView(s)
        }
        slider("Blur", "blur", 10, Cfg.blur) { Cfg.blur = it }
        slider("Corners", "corner", 60, Cfg.corner) { Cfg.corner = it }
        slider("Refraction", "refraction", 100, Cfg.refraction) { Cfg.refraction = it }
        slider("Rainbow edge", "disperse", 30, Cfg.disperse) { Cfg.disperse = it }
        AlertDialog.Builder(this).setView(box).setPositiveButton("Done", null).show()
    }

    private fun close() { overlay?.let { root.removeView(it) }; overlay = null; desk.visibility = View.VISIBLE }

    private fun openFolder(o: JSONObject) {
        val o2 = FrameLayout(this); o2.setBackgroundColor(0x55000000)
        val small = Cfg.blurred
        if (small != null) o2.addView(ImageView(this).apply { setImageBitmap(small); scaleType = ImageView.ScaleType.FIT_XY; alpha = 0.95f }, -1, -1)
        val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(16), 0, dp(16), 0)
        val name = EditText(this); name.setText(o.optString("name")); name.textSize = 28f; name.setTextColor(Color.WHITE)
        name.background = null; name.isSingleLine = true
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { o.put("name", s.toString()); save() }
            override fun afterTextChanged(s: Editable?) {}
        })
        box.addView(name)
        val grid = GridLayout(this); grid.columnCount = 4
        val a = o.getJSONArray("apps")
        for (i in 0 until a.length()) {
            val pkg = a.getString(i)
            val v = icon(pkg, true)
            v.setOnLongClickListener { a.remove(i); close(); place(item("app", 0, 0, 0).put("pkg", pkg)); if (a.length() == 0) { items.remove(o); save(); build() }; true }
            grid.addView(v, (w - dp(32)) / 4, dp(96))
        }
        box.addView(grid)
        o2.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        o2.setOnClickListener { close(); build() }
        overlay = o2; desk.visibility = View.INVISIBLE; root.addView(o2, -1, -1)
    }

    private fun drawer() {
        if (overlay != null) return
        val all = apps()
        var shown = all
        val panel = LinearLayout(this); panel.orientation = LinearLayout.VERTICAL; panel.isClickable = true
        panel.setBackgroundColor(Color.WHITE); panel.setPadding(dp(8), top + dp(8), dp(8), bottom)
        val search = EditText(this); search.hint = "Search apps"; search.isSingleLine = true
        search.background = round(0xFFF0F1F5.toInt(), 28); search.setPadding(dp(20), dp(14), dp(20), dp(14))
        panel.addView(search, -1, -2)
        val grid = GridView(this); grid.numColumns = 4; grid.verticalSpacing = dp(12); grid.setPadding(0, dp(12), 0, 0)
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View = icon(shown[i].first, true, 0xFF222222.toInt()).apply {
                isClickable = false; setOnClickListener(null); isClickable = false
                layoutParams = AbsListView.LayoutParams(-1, dp(92))
            }
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, i, _ -> packageManager.getLaunchIntentForPackage(shown[i].first)?.let { close(); startActivity(it) } }
        grid.setOnItemLongClickListener { _, _, i, _ ->
            close(); place(item("app", 0, 0, 0).put("pkg", shown[i].first)); true
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                shown = all.filter { it.second.contains(s.toString(), true) }; adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        panel.addView(grid, -1, -1)
        overlay = panel; root.addView(panel, -1, -1)
        panel.translationY = h.toFloat(); panel.animate().translationY(0f).setDuration(220).start()
    }

    private fun slide(dx: Float, animate: Boolean) {
        pages.forEachIndexed { p, f ->
            val to = (p - page) * w + dx
            if (animate) f.animate().translationX(to).setDuration(220).setUpdateListener { glasses.forEach { it.invalidate() } }.start()
            else f.translationX = to
        }
        glasses.forEach { it.invalidate() }
    }

    inner class Desk(c: Context) : FrameLayout(c) {
        private var x0 = 0f
        private var y0 = 0f
        private var mode = 0
        private val slop = ViewConfiguration.get(c).scaledTouchSlop

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { x0 = e.x; y0 = e.y; mode = 0 }
            if (e.actionMasked == MotionEvent.ACTION_MOVE) {
                val dx = e.x - x0; val dy = e.y - y0
                if (abs(dx) > slop && abs(dx) > abs(dy)) mode = 1
                else if (dy < -slop * 2 && abs(dy) > abs(dx)) mode = 2
            }
            return mode != 0
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            onInterceptTouchEvent(e)
            if (mode == 1) slide(e.x - x0, false)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (mode == 2) drawer()
                if (mode == 1) {
                    val dx = e.x - x0
                    if (dx < -w / 5 && page < pages.size - 1) page++ else if (dx > w / 5 && page > 0) page--
                    slide(0f, true)
                    findViewWithTag<TextView>("dots")?.text = pages.indices.joinToString("  ") { if (it == page) "●" else "•" }
                }
                mode = 0
            }
            return true
        }

        override fun onDragEvent(e: DragEvent): Boolean {
            if (e.action == DragEvent.ACTION_DROP) {
                val o = e.localState as JSONObject
                val x = e.x; val y = e.y
                post { drop(o, x, y) }
            }
            if (e.action == DragEvent.ACTION_DRAG_STARTED && findViewWithTag<View>("bar") == null) {
                val bar = TextView(context); bar.tag = "bar"; bar.text = "✕ Remove                🗑 Uninstall"
                bar.gravity = Gravity.CENTER; bar.setTextColor(Color.WHITE); bar.setBackgroundColor(0x66000000)
                addView(bar, LayoutParams(-1, dp(56)).apply { topMargin = this@Main.top })
            }
            if (e.action == DragEvent.ACTION_DRAG_ENDED) post { findViewWithTag<View>("bar")?.let { removeView(it) } }
            return true
        }
    }

    private fun wallpaper() {
        if (w == 0 || h == 0) return
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(full)
        val src = runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } }.getOrNull()
        if (src != null) {
            val s = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
            val m = Matrix(); m.setScale(s, s); m.postTranslate((w - src.width * s) / 2, (h - src.height * s) / 2)
            canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val p = Paint()
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFF4F7A8C.toInt(), 0xFF1F2A33.toInt(), 0xFFB5482F.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawPaint(p)
            p.shader = null; p.color = 0xCCE0763A.toInt()
            canvas.drawCircle(w * 0.3f, h * 0.55f, w * 0.45f, p)
        }
        bg.setImageBitmap(full)
        val small = blur(Bitmap.createScaledBitmap(full, w / 8, h / 8, true), Cfg.blur)
        Cfg.blurred = small; Cfg.ratioX = small.width.toFloat() / w; Cfg.ratioY = small.height.toFloat() / h
        glasses.forEach { it.invalidate() }
    }

    private fun blur(b: Bitmap, r: Int): Bitmap {
        if (r == 0) return b
        val bw = b.width; val bh = b.height
        var a = IntArray(bw * bh); var o = IntArray(bw * bh)
        b.getPixels(a, 0, bw, 0, 0, bw, bh)
        repeat(4) { pass ->
            for (y in 0 until bh) for (x in 0 until bw) {
                var red = 0; var green = 0; var blue = 0
                for (k in -r..r) {
                    val c = if (pass % 2 == 0) a[y * bw + (x + k).coerceIn(0, bw - 1)] else a[(y + k).coerceIn(0, bh - 1) * bw + x]
                    red += Color.red(c); green += Color.green(c); blue += Color.blue(c)
                }
                val n = 2 * r + 1
                o[y * bw + x] = Color.rgb(red / n, green / n, blue / n)
            }
            val t = a; a = o; o = t
        }
        return Bitmap.createBitmap(a, bw, bh, Bitmap.Config.ARGB_8888)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        contentResolver.openInputStream(uri)?.use { input -> photo.outputStream().use { input.copyTo(it) } }
        wallpaper()
    }

    private val tick = object : Runnable {
        override fun run() { glasses.forEach { it.invalidate() }; root.postDelayed(this, 5000) }
    }
    override fun onResume() { super.onResume(); root.post(tick); if (w > 0) root.post { if (overlay == null) build() } }
    override fun onPause() { super.onPause(); root.removeCallbacks(tick) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); close(); page = 0; build() }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (overlay != null) { close(); build() } }
}
