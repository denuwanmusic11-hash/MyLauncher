package com.example.glasslauncher

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    data class AppInfo(val label: String, val pkg: String, val icon: Drawable)

    private lateinit var prefs: SharedPreferences
    private lateinit var homeLayer: View
    private lateinit var homeGrid: GridLayout
    private lateinit var dock: LinearLayout
    private lateinit var drawer: View
    private lateinit var drawerGrid: GridView
    private lateinit var search: EditText

    private var apps: List<AppInfo> = emptyList()
    private var shown: List<AppInfo> = emptyList()
    private var drawerOpen = false
    private var dp = 1f

    private val iconOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, view.width * 0.26f)
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            makeAppView(shown[position], true)
    }

    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (Math.abs(vy) < Math.abs(vx)) return false
                if (!drawerOpen && vy < -800) {
                    openDrawer(); return true
                }
                if (drawerOpen && vy > 800 && drawerAtTop()) {
                    closeDrawer(); return true
                }
                return false
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        dp = resources.displayMetrics.density
        prefs = getSharedPreferences("launcher", Context.MODE_PRIVATE)

        homeLayer = findViewById(R.id.homeLayer)
        homeGrid = findViewById(R.id.homeGrid)
        dock = findViewById(R.id.dock)
        drawer = findViewById(R.id.drawer)
        drawerGrid = findViewById(R.id.drawerGrid)
        search = findViewById(R.id.search)

        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val base = (20 * dp).toInt()
            homeLayer.setPadding(base, bars.top + base, base, bars.bottom + base)
            drawer.setPadding(base, bars.top + base / 2, base, bars.bottom + base / 2)
            insets
        }

        drawerGrid.adapter = adapter
        drawerGrid.setOnItemClickListener { _, _, pos, _ -> launch(shown[pos]) }
        drawerGrid.setOnItemLongClickListener { _, _, pos, _ -> appMenu(shown[pos]); true }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = filter(s?.toString() ?: "")
        })
        search.setOnEditorActionListener { _, _, _ ->
            shown.firstOrNull()?.let { launch(it) }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        loadApps()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) closeDrawer()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (drawerOpen) closeDrawer()
    }

    // ---------- Apps ----------

    private fun loadApps() {
        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = pm.queryIntentActivities(main, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
        filter(search.text.toString())
        refreshHome()
    }

    private fun filter(q: String) {
        val query = q.trim()
        shown = if (query.isEmpty()) apps else apps.filter { it.label.contains(query, ignoreCase = true) }
        adapter.notifyDataSetChanged()
    }

    private fun makeAppView(app: AppInfo, showLabel: Boolean): View {
        val v = layoutInflater.inflate(R.layout.item_app, null)
        v.findViewById<ImageView>(R.id.icon).apply {
            setImageDrawable(app.icon)
            outlineProvider = iconOutline
            clipToOutline = true
        }
        v.findViewById<TextView>(R.id.label).apply {
            text = app.label
            visibility = if (showLabel) View.VISIBLE else View.GONE
        }
        return v
    }

    private fun launch(app: AppInfo) {
        packageManager.getLaunchIntentForPackage(app.pkg)?.let { startActivity(it) }
        closeDrawer()
    }

    // ---------- Home + Dock ----------

    private fun getList(key: String, default: List<String>): List<String> {
        val s = prefs.getString(key, null) ?: return default
        return s.split(",").filter { it.isNotEmpty() }
    }

    private fun saveList(key: String, list: List<String>) {
        prefs.edit().putString(key, list.joinToString(",")).apply()
    }

    private fun defaultDock(): List<String> {
        val pm = packageManager
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        )
        return intents
            .mapNotNull { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }
            .filter { p -> apps.any { it.pkg == p } }
            .distinct()
            .take(4)
    }

    private fun refreshHome() {
        homeGrid.removeAllViews()
        getList("home", emptyList()).mapNotNull { p -> apps.find { it.pkg == p } }.forEach { app ->
            val v = makeAppView(app, true)
            v.setOnClickListener { launch(app) }
            v.setOnLongClickListener { unpinMenu(app, "home"); true }
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            )
            lp.width = 0
            homeGrid.addView(v, lp)
        }

        dock.removeAllViews()
        getList("dock", defaultDock()).mapNotNull { p -> apps.find { it.pkg == p } }.forEach { app ->
            val v = makeAppView(app, false)
            v.setOnClickListener { launch(app) }
            v.setOnLongClickListener { unpinMenu(app, "dock"); true }
            dock.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun appMenu(app: AppInfo) {
        val items = arrayOf("Home එකට දාන්න", "Dock එකට දාන්න", "Uninstall කරන්න")
        AlertDialog.Builder(this).setTitle(app.label).setItems(items) { _, which ->
            when (which) {
                0 -> {
                    val l = getList("home", emptyList()).toMutableList()
                    if (app.pkg !in l && l.size < 8) l.add(app.pkg)
                    saveList("home", l)
                    refreshHome()
                }
                1 -> {
                    val l = getList("dock", defaultDock()).toMutableList()
                    if (app.pkg !in l && l.size < 5) l.add(app.pkg)
                    saveList("dock", l)
                    refreshHome()
                }
                2 -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")))
            }
        }.show()
    }

    private fun unpinMenu(app: AppInfo, key: String) {
        AlertDialog.Builder(this).setTitle(app.label)
            .setItems(arrayOf("ඉවත් කරන්න")) { _, _ ->
                val l = getList(key, if (key == "dock") defaultDock() else emptyList()).toMutableList()
                l.remove(app.pkg)
                saveList(key, l)
                refreshHome()
            }.show()
    }

    // ---------- Drawer (glass blur) ----------

    private fun drawerAtTop(): Boolean {
        if (drawerGrid.firstVisiblePosition != 0) return false
        val first = drawerGrid.getChildAt(0) ?: return true
        return first.top >= 0
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        search.setText("")
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = 120 * dp
        drawer.animate().alpha(1f).translationY(0f).setDuration(250).start()
        animateBlur(0, 90)
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
        drawer.animate().alpha(0f).translationY(120 * dp).setDuration(200)
            .withEndAction { if (!drawerOpen) drawer.visibility = View.GONE }
            .start()
        animateBlur(90, 0)
    }

    private fun animateBlur(from: Int, to: Int) {
        ValueAnimator.ofInt(from, to).apply {
            duration = 250
            addUpdateListener {
                try {
                    window.setBackgroundBlurRadius(it.animatedValue as Int)
                } catch (_: Throwable) {
                }
            }
            start()
        }
    }
}
