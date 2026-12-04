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
    private var sleepSel = 0

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun tv(t: String, sz: Float = 15f, c: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = sz; setTextColor(c) }
    private fun lab(t: String) = tv(t.uppercase(), 11f, DIM).apply { letterSpacing = 0.12f; setPadding(0, dp(14), 0, dp(2)) }
    private fun lp(w: Int, hh: Int, top: Int = 0) = LinearLayout.LayoutParams(w, hh).apply { topMargin = top }
    private fun reskin() = skin.forEach { it() }
    private fun dim(c: Int) = Color.rgb(Color.red(c) / 2, Color.green(c) / 2, Color.blue(c) / 2)

    // Efecto "liquid glass": relleno translúcido con degradado y borde de luz
    private fun glass(tint: Int = 0, r: Int = 22) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (tint == 0) intArrayOf(0x4DFFFFFF, 0x1AFFFFFF) else intArrayOf((tint and 0xFFFFFF) or (0xAA shl 24), (tint and 0xFFFFFF) or (0x55 shl 24))
    ).apply { cornerRadius = dp(r).toFloat(); setStroke(dp(1), 0x66FFFFFF) }

    private fun card(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = glass(0, 26); setPadding(dp(18), dp(8), dp(18), dp(16))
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

    private fun sw(t: String, on: Boolean, f: (Boolean) -> Unit) = Switch(this).apply {
        text = t; setTextColor(Color.WHITE); isChecked = on; setPadding(0, dp(12), 0, 0)
        setOnCheckedChangeListener { _, c -> f(c); save() }
    }

    private fun save() = pr.edit().putFloat("hue", LightService.mHue).putInt("sat", LightService.mSat).putInt("bri", LightService.mBri)
        .putInt("fx", LightService.mFx).putInt("spd", LightService.mSpeed).putInt("style", LightService.style).putInt("mfx", LightService.mfx)
        .putBoolean("art", LightService.useArt).putBoolean("on", LightService.mOn).putBoolean("auto", LightService.autoFx).putBoolean("drops", LightService.drops)
        .putInt("gr", LightService.gR).putInt("gg", LightService.gG).putInt("gb", LightService.gB).putInt("ord", LightService.order).putInt("gam", LightService.gamma10).apply()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        pr = getSharedPreferences("p", 0)
        LightService.mHue = pr.getFloat("hue", 280f); LightService.mSat = pr.getInt("sat", 100); LightService.mBri = pr.getInt("bri", 100)
        LightService.mFx = pr.getInt("fx", 0); LightService.mSpeed = pr.getInt("spd", 50); LightService.style = pr.getInt("style", 1)
        LightService.mfx = pr.getInt("mfx", 0); LightService.useArt = pr.getBoolean("art", true); LightService.mOn = pr.getBoolean("on", true)
        LightService.autoFx = pr.getBoolean("auto", false); LightService.drops = pr.getBoolean("drops", true)
        LightService.gR = pr.getInt("gr", 100); LightService.gG = pr.getInt("gg", 100); LightService.gB = pr.getInt("gb", 100)
        LightService.order = pr.getInt("ord", 0); LightService.gamma10 = pr.getInt("gam", 14)
        window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT

        // ----- Fondo difuminado con los colores de la portada -----
        bgView = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#3A2470"), BG))) }
        val scrim = View(this).apply { setBackgroundColor(Color.argb(110, 0, 0, 0)) }

        // ----- Pestaña Música -----
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; background = glass(0, 28); elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(28).toFloat()) } }
            clipToOutline = true
        }
        skin.add { cover.outlineSpotShadowColor = acc; cover.outlineAmbientShadowColor = acc }
        songT = tv("Nada sonando", 22f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0); maxLines = 2 }
        artist = tv("Pulsa Iniciar y pon música", 14f, DIM).apply { gravity = Gravity.CENTER }
        info = tv("♪ — BPM", 13f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        bass = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        skin.add { bass.progressTintList = ColorStateList.valueOf(acc) }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = glass(0, 30); setPadding(dp(22), dp(24), dp(22), dp(18))
            layoutParams = lp(-1, -2).apply { bottomMargin = dp(12) }
            addView(cover, lp(dp(240), dp(240)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(songT); addView(artist); addView(info); addView(bass, lp(-1, dp(8)))
        }
        status = tv("", 14f, Color.WHITE)
        val music = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(hero); addView(card(lab("Estado"), status))
            addView(card(
                lab("Efecto musical"),
                chips(listOf("Pulso", "Paleta", "Arcoíris", "Fuego", "Rayos", "Respiración", "Fusión"), { LightService.mfx }) { LightService.mfx = it },
                lab("Estilo de reacción"),
                chips(listOf("Suave", "Normal", "Fuerte"), { LightService.style }) { LightService.style = it },
                lab("Color de las luces"),
                chips(listOf("De la portada", "Color fijo"), { if (LightService.useArt) 0 else 1 }) { LightService.useArt = it == 0 },
                lab("Ajustes del ritmo"),
                slider("Intensidad máxima", 100, pr.getInt("sens", 100)) { pr.edit().putInt("sens", it).apply() },
                slider("Precisión (relajada ← → estricta: solo golpes fuertes)", 100, pr.getInt("prec", 60)) { pr.edit().putInt("prec", it).apply() },
                sw("Auto-efectos (cambia cada 20 s)", LightService.autoFx) { LightService.autoFx = it },
                sw("Detector de drops (estrobo blanco)", LightService.drops) { LightService.drops = it }
            ))
            addView(btn("▶  Iniciar música") { startMusic() })
            addView(btn("■  Detener todo", false) { startService(Intent(this@MainActivity, LightService::class.java).setAction("STOP")) })
        }

        // ----- Pestaña Control -----
        val rainbow = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(-65536, -256, -16711936, -16711681, -16776961, -65281, -65536)).apply { cornerRadius = dp(6).toFloat(); setSize(0, dp(10)) }
        val white = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(-1, Color.HSVToColor(floatArrayOf(LightService.mHue, 1f, 1f)))).apply { cornerRadius = dp(6).toFloat(); setSize(0, dp(10)) }
        val hueS = slider("Tono", 360, LightService.mHue.toInt(), rainbow) { LightService.mHue = it.toFloat() }
        val satS = slider("Saturación (0 = blanco)", 100, LightService.mSat, white) { LightService.mSat = it }
        val briS = slider("Brillo", 100, LightService.mBri) { LightService.mBri = it }
        val spdS = slider("Velocidad del efecto", 100, LightService.mSpeed) { LightService.mSpeed = it }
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
        fun saveScene(i: Int) { pr.edit().putString("sc$i", "${LightService.mHue},${LightService.mSat},${LightService.mBri},${LightService.mFx},${LightService.mSpeed}").apply(); Toast.makeText(this, "Escena ${i + 1} guardada", Toast.LENGTH_SHORT).show() }
        fun loadScene(i: Int) {
            val p = pr.getString("sc$i", null)?.split(",") ?: run { Toast.makeText(this, "Escena vacía", Toast.LENGTH_SHORT).show(); return }
            LightService.mHue = p[0].toFloat(); LightService.mSat = p[1].toInt(); LightService.mBri = p[2].toInt(); LightService.mFx = p[3].toInt(); LightService.mSpeed = p[4].toInt()
            (hueS.tag as SeekBar).progress = LightService.mHue.toInt(); (satS.tag as SeekBar).progress = LightService.mSat
            (briS.tag as SeekBar).progress = LightService.mBri; (spdS.tag as SeekBar).progress = LightService.mSpeed; save()
        }
        prev = View(this).apply { layoutParams = lp(-1, dp(70), dp(8)) }
        val control = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(card(lab("Vista previa de las luces"), prev, btn("🎛  Activar control manual") { startManual() }))
            addView(card(Switch(this@MainActivity).apply { text = "Luces encendidas"; setTextColor(Color.WHITE); setPadding(0, dp(12), 0, 0); isChecked = LightService.mOn; setOnCheckedChangeListener { _, c -> LightService.mOn = c; save() } },
                lab("Colores rápidos"), presets, hueS, satS, briS))
            addView(card(lab("Efectos"),
                chips(listOf("Fijo", "Respirar", "Estrobo", "Arcoíris", "Pulso", "Aleatorio", "Fuego", "Policía", "Tormenta", "Aurora", "Ola"), { LightService.mFx }) { LightService.mFx = it }, spdS))
            addView(card(lab("Escenas favoritas"), tv("Toca un número para cargar. Guarda el ajuste actual con el disquete.", 12f, DIM),
                chips(listOf("Escena 1", "Escena 2", "Escena 3"), { -1 }) { loadScene(it) },
                chips(listOf("💾 1", "💾 2", "💾 3"), { -1 }) { saveScene(it) }))
        }

        // ----- Pestaña Ajustes -----
        val ajustes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(card(lab("Apagado automático"), tv("Apaga las luces solas pasado el tiempo. Ideal para dormir.", 12f, DIM),
                chips(listOf("Nunca", "15 min", "30 min", "1 h", "2 h"), { sleepSel }) {
                    sleepSel = it; LightService.sleepAt = if (it == 0) 0L else SystemClock.elapsedRealtime() + intArrayOf(0, 15, 30, 60, 120)[it] * 60000L
                }))
            addView(card(lab("Orden de color de la cinta"), tv("Si el rojo sale verde o el azul sale rojo, cambia el orden hasta que coincida con la pantalla.", 12f, DIM),
                chips(listOf("RGB", "RBG", "GRB", "GBR", "BRG", "BGR"), { LightService.order }) { LightService.order = it }))
            addView(card(lab("Balance y contraste"), tv("Las cintas mezclan mal algunos colores. Baja el canal que se pase.", 12f, DIM),
                slider("Rojo", 100, LightService.gR) { LightService.gR = it },
                slider("Verde", 100, LightService.gG) { LightService.gG = it },
                slider("Azul", 100, LightService.gB) { LightService.gB = it },
                slider("Contraste (más alto = bajadas más marcadas)", 20, LightService.gamma10 - 10) { LightService.gamma10 = it + 10 },
                btn("Restablecer calibración", false) { LightService.gR = 100; LightService.gG = 100; LightService.gB = 100; LightService.order = 0; LightService.gamma10 = 14; save(); recreate() }))
        }

        // ----- Pestañas -----
        val panels = listOf(music, control, ajustes)
        val tabs = LinearLayout(this)
        val tabViews = listOf("🎵  Música", "🎛  Control", "⚙  Ajustes").map { n -> tv(n, 15f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) } }
        var cur = 0
        fun paintTabs() { tabViews.forEachIndexed { i, t -> t.background = glass(if (i == cur) acc else 0, 18) } }
        fun show(i: Int) { cur = i; panels.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }; paintTabs() }
        skin.add { paintTabs() }
        tabViews.forEachIndexed { i, t -> t.setOnClickListener { show(i) }; tabs.addView(t, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, dp(24)); panels.forEach { addView(it) } }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(48), dp(16), 0)
            addView(tv("Luces", 30f).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(tv("Tu cuarto, al ritmo de la música", 13f, DIM).apply { setPadding(0, 0, 0, dp(14)) })
            addView(tabs); addView(ScrollView(this@MainActivity).apply { isVerticalScrollBarEnabled = false; addView(body) }, lp(-1, 0).apply { weight = 1f })
        }
        setContentView(FrameLayout(this).apply { setBackgroundColor(BG); addView(bgView, -1, -1); addView(scrim, -1, -1); addView(content, -1, -1) })
        show(0); reskin()
        tick(); animTick()
    }

    // Anima la portada al ritmo de los golpes de bajo
    private fun animTick() {
        val k = 1f + 0.06f * LightService.pulseLvl
        cover.scaleX = k; cover.scaleY = k
        bass.progress = (LightService.bassLvl * 100).toInt()
        h.postDelayed({ animTick() }, 33)
    }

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
