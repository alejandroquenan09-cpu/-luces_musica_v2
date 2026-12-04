package com.luces.musica

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*

class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var pr: SharedPreferences
    private var acc = Color.parseColor("#7C4DFF")
    private val BG = Color.parseColor("#0E0E14")
    private val DIM = Color.parseColor("#B8B8C8")
    private val skin = ArrayList<() -> Unit>()
    private lateinit var bgView: ImageView
    private lateinit var status: TextView
    private lateinit var cover: ImageView
    private lateinit var songT: TextView
    private lateinit var artist: TextView
    private lateinit var info: TextView
    private lateinit var bass: ProgressBar
    private lateinit var prev: View
    private var pending: (() -> Unit)? = null
    private var lastArt: Bitmap? = null
    private var lastSong = 0

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun tv(t: String, sz: Float = 15f, c: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = sz; setTextColor(c) }
    private fun lp(w: Int, hh: Int, top: Int = 0) = LinearLayout.LayoutParams(w, hh).apply { topMargin = top }
    private fun reskin() = skin.forEach { it() }

    // Efecto "liquid glass": relleno translúcido con degradado y borde de luz
    private fun glass(tint: Int = 0, r: Int = 22) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (tint == 0) intArrayOf(0x4DFFFFFF, 0x1AFFFFFF) else intArrayOf((tint and 0xFFFFFF) or (0xAA shl 24), (tint and 0xFFFFFF) or (0x55 shl 24))
    ).apply { cornerRadius = dp(r).toFloat(); setStroke(dp(1), 0x66FFFFFF) }

    private fun card(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = glass(0, 26); setPadding(dp(18), dp(16), dp(18), dp(16))
        v.forEach { addView(it) }; layoutParams = lp(-1, -2).apply { bottomMargin = dp(12) }
    }

    private fun btn(t: String, primary: Boolean = true, f: () -> Unit): TextView {
        val b = tv(t).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(14), dp(16), dp(14)); setOnClickListener { f() }; layoutParams = lp(-1, -2, dp(10)) }
        skin.add { b.background = glass(if (primary) acc else 0, 22) }
        return b
    }

    private fun slider(l: String, mx: Int, v: Int, track: Drawable? = null, f: (Int) -> Unit): LinearLayout {
        val sb = SeekBar(this).apply {
            this.max = mx; progress = v
            if (track != null) progressDrawable = track
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { if (u) { f(p); save() } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        skin.add { val cs = ColorStateList.valueOf(acc); sb.thumbTintList = cs; if (track == null) sb.progressTintList = cs }
        return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = sb; setPadding(0, dp(8), 0, 0); addView(tv(l, 13f, DIM)); addView(sb) }
    }

    private fun chips(names: List<String>, sel: () -> Int, onSel: (Int) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val items = ArrayList<TextView>()
        fun paint() { items.forEachIndexed { i, t -> t.background = glass(if (i == sel()) acc else 0, 16) } }
        names.forEachIndexed { i, n ->
            val t = tv(n, 14f).apply { setPadding(dp(14), dp(9), dp(14), dp(9)); setOnClickListener { onSel(i); save(); paint() }; layoutParams = lp(-2, -2).apply { rightMargin = dp(8) } }
            items.add(t); row.addView(t)
        }
        skin.add { paint() }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setPadding(0, dp(8), 0, 0); addView(row) }
    }

    private fun save() = pr.edit().putFloat("hue", LightService.mHue).putInt("sat", LightService.mSat).putInt("bri", LightService.mBri)
        .putInt("fx", LightService.mFx).putInt("spd", LightService.mSpeed).putInt("style", LightService.style).putInt("mfx", LightService.mfx)
        .putBoolean("art", LightService.useArt).putBoolean("on", LightService.mOn).apply()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        pr = getSharedPreferences("p", 0)
        LightService.mHue = pr.getFloat("hue", 280f); LightService.mSat = pr.getInt("sat", 100); LightService.mBri = pr.getInt("bri", 100)
        LightService.mFx = pr.getInt("fx", 0); LightService.mSpeed = pr.getInt("spd", 50); LightService.style = pr.getInt("style", 1)
        LightService.mfx = pr.getInt("mfx", 0); LightService.useArt = pr.getBoolean("art", true); LightService.mOn = pr.getBoolean("on", true)
        window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT

        // ----- Fondo difuminado con los colores de la portada -----
        bgView = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#3A2470"), BG))) }
        val scrim = View(this).apply { setBackgroundColor(Color.argb(120, 0, 0, 0)) }

        // ----- Pestaña Música -----
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; background = glass(0, 28)
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(28).toFloat()) } }
            clipToOutline = true
        }
        songT = tv("Nada sonando", 22f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        artist = tv("Pulsa Iniciar y pon música", 14f, DIM).apply { gravity = Gravity.CENTER }
        info = tv("♪ — BPM", 13f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        bass = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        skin.add { bass.progressTintList = ColorStateList.valueOf(acc) }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = glass(0, 30); setPadding(dp(20), dp(20), dp(20), dp(16))
            layoutParams = lp(-1, -2).apply { bottomMargin = dp(12) }
            addView(cover, lp(dp(250), dp(250)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(songT); addView(artist); addView(info); addView(bass, lp(-1, dp(8)))
        }
        status = tv("", 14f, DIM)
        val music = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(hero); addView(card(tv("Estado", 13f, DIM), status))
            addView(card(
                tv("Efecto musical", 13f, DIM),
                chips(listOf("Pulso", "Paleta", "Arcoíris", "Fuego", "Rayos"), { LightService.mfx }) { LightService.mfx = it },
                tv("Estilo de reacción", 13f, DIM).apply { setPadding(0, dp(12), 0, 0) },
                chips(listOf("Suave", "Normal", "Fuerte"), { LightService.style }) { LightService.style = it },
                tv("Color de las luces", 13f, DIM).apply { setPadding(0, dp(12), 0, 0) },
                chips(listOf("De la portada", "Color fijo"), { if (LightService.useArt) 0 else 1 }) { LightService.useArt = it == 0 },
                slider("Intensidad máxima", 100, pr.getInt("sens", 100)) { pr.edit().putInt("sens", it).apply() }
            ))
            addView(btn("▶  Iniciar música") { startMusic() })
            addView(btn("■  Detener todo", false) { startService(Intent(this@MainActivity, LightService::class.java).setAction("STOP")) })
        }

        // ----- Pestaña Control -----
        val rainbow = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(-65536, -256, -16711936, -16711681, -16776961, -65281, -65536)).apply { cornerRadius = dp(6).toFloat(); setSize(0, dp(10)) }
        val white = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(-1, Color.HSVToColor(floatArrayOf(LightService.mHue, 1f, 1f)))).apply { cornerRadius = dp(6).toFloat(); setSize(0, dp(10)) }
        val hueS = slider("Tono", 360, LightService.mHue.toInt(), rainbow) { LightService.mHue = it.toFloat() }
        val satS = slider("Saturación (0 = blanco)", 100, LightService.mSat, white) { LightService.mSat = it }
        val presets = LinearLayout(this).apply {
            setPadding(0, dp(6), 0, dp(4))
            listOf(0f to 100, 25f to 100, 55f to 100, 120f to 100, 180f to 100, 220f to 100, 280f to 100, 320f to 100, 0f to 0).forEach { (hu, sa) ->
                addView(View(this@MainActivity).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.HSVToColor(floatArrayOf(hu, sa / 100f, 1f))); setStroke(dp(2), 0x88FFFFFF.toInt()) }
                    setOnClickListener { LightService.mHue = hu; LightService.mSat = sa; (hueS.tag as SeekBar).progress = hu.toInt(); (satS.tag as SeekBar).progress = sa; save() }
                    layoutParams = lp(dp(32), dp(32)).apply { rightMargin = dp(8) }
                })
            }
        }
        prev = View(this).apply { layoutParams = lp(-1, dp(70), dp(8)) }
        val control = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(card(tv("Vista previa de las luces", 13f, DIM), prev, btn("🎛  Activar control manual") { startManual() }))
            addView(card(Switch(this@MainActivity).apply { text = "Luces encendidas"; setTextColor(Color.WHITE); isChecked = LightService.mOn; setOnCheckedChangeListener { _, c -> LightService.mOn = c; save() } },
                tv("Colores rápidos", 13f, DIM).apply { setPadding(0, dp(12), 0, 0) }, presets, hueS, satS,
                slider("Brillo", 100, LightService.mBri) { LightService.mBri = it }))
            addView(card(tv("Efectos", 13f, DIM),
                chips(listOf("Fijo", "Respirar", "Estrobo", "Arcoíris", "Pulso", "Aleatorio", "Fuego", "Policía", "Tormenta", "Aurora", "Ola"), { LightService.mFx }) { LightService.mFx = it },
                slider("Velocidad del efecto", 100, LightService.mSpeed) { LightService.mSpeed = it }))
        }

        // ----- Pestañas -----
        val tabM = tv("🎵  Música", 16f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) }
        val tabC = tv("🎛  Control", 16f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) }
        var onMusic = true
        fun paintTabs() { tabM.background = glass(if (onMusic) acc else 0, 18); tabC.background = glass(if (onMusic) 0 else acc, 18) }
        fun show(m: Boolean) { onMusic = m; music.visibility = if (m) View.VISIBLE else View.GONE; control.visibility = if (m) View.GONE else View.VISIBLE; paintTabs() }
        skin.add { paintTabs() }
        tabM.setOnClickListener { show(true) }; tabC.setOnClickListener { show(false) }
        val tabs = LinearLayout(this).apply {
            addView(tabM, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            addView(tabC, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, dp(24)); addView(music); addView(control) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(48), dp(16), 0)
            addView(tv("Luces", 28f).apply { typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dp(12)) })
            addView(tabs); addView(ScrollView(this@MainActivity).apply { isVerticalScrollBarEnabled = false; addView(body) }, lp(-1, 0).apply { weight = 1f })
        }
        setContentView(FrameLayout(this).apply { setBackgroundColor(BG); addView(bgView, -1, -1); addView(scrim, -1, -1); addView(content, -1, -1) })
        show(true); reskin()
        tick()
    }

    private fun dim(c: Int) = Color.rgb(Color.red(c) / 2, Color.green(c) / 2, Color.blue(c) / 2)

    private fun tick() {
        status.text = LightService.status
        prev.background = GradientDrawable().apply { setColor(LightService.color); cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x66FFFFFF) }
        if (LightService.title.isNotEmpty()) { songT.text = LightService.title; artist.text = LightService.artist }
        val a = LightService.art; val sg = LightService.song
        if (a !== lastArt || sg != lastSong) {
            lastArt = a; lastSong = sg; acc = sg
            if (a != null) { cover.setImageBitmap(a); bgView.setImageBitmap(Bitmap.createScaledBitmap(a, 14, 14, true)) }
            else { cover.setImageDrawable(null); bgView.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(dim(sg), BG))) }
            bgView.alpha = 0.2f; bgView.animate().alpha(1f).setDuration(700).start()
            reskin()
        }
        bass.progress = (LightService.bassLvl * 100).toInt()
        info.text = "♪ " + (if (LightService.bpm > 0) "${LightService.bpm} BPM" else "— BPM") + "   ·   " + (if (LightService.mode == "music") "Reaccionando a la música" else "Música detenida")
        h.postDelayed({ tick() }, 300)
    }

    private fun perms(next: () -> Unit) {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 31) { need += Manifest.permission.BLUETOOTH_SCAN; need += Manifest.permission.BLUETOOTH_CONNECT }
        else need += Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val miss = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isNotEmpty()) { pending = next; requestPermissions(miss.toTypedArray(), 1) } else next()
    }

    private fun startManual() = perms { startForegroundService(Intent(this, LightService::class.java).setAction("MANUAL")) }

    private fun startMusic() = perms {
        val en = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (en == null || !en.contains(packageName)) {
            Toast.makeText(this, "Activa el acceso a notificaciones para Luces (así leo la portada)", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2)
        }
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        val n = pending; pending = null; n?.invoke()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        if (rc == 2 && res == RESULT_OK && d != null)
            startForegroundService(Intent(this, LightService::class.java).putExtra("code", res).putExtra("data", d))
    }
}
