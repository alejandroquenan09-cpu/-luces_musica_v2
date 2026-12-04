package com.luces.musica

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.*
import android.media.projection.*
import android.media.session.*
import android.os.*
import android.service.notification.NotificationListenerService
import androidx.palette.graphics.Palette
import kotlin.math.*

class NotifListener : NotificationListenerService()

@SuppressLint("MissingPermission")
class LightService : Service() {
    companion object {
        @Volatile var status = "Detenido"; @Volatile var color = Color.BLACK; @Volatile var mode = "off"
        @Volatile var song = Color.rgb(255, 80, 0); @Volatile var title = ""; @Volatile var artist = ""; @Volatile var art: Bitmap? = null
        @Volatile var bpm = 0; @Volatile var bassLvl = 0f; @Volatile var pulseLvl = 0f
        @Volatile var mOn = true; @Volatile var mHue = 280f; @Volatile var mSat = 100; @Volatile var mBri = 100; @Volatile var mFx = 0; @Volatile var mSpeed = 50
        @Volatile var style = 1; @Volatile var useArt = true; @Volatile var mfx = 0
        @Volatile var pal = intArrayOf(Color.rgb(255, 80, 0))
        @Volatile var autoFx = false; @Volatile var drops = true; @Volatile var sleepAt = 0L
        @Volatile var gR = 100; @Volatile var gG = 100; @Volatile var gB = 100; @Volatile var order = 0; @Volatile var gamma10 = 14
    }

    @Volatile private var running = false
    @Volatile private var ready = false
    private val h = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var chr: BluetoothGattCharacteristic? = null
    private var proj: MediaProjection? = null
    private var th: Thread? = null
    private var lastKey = ""
    private var fromArt = false
    private var lastSend = 0L
    private val seen = LinkedHashSet<String>()
    private val pre = listOf("ELK", "LED", "BLE", "MELK", "LOTUS", "TRIONES", "QHM")

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i == null || i.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        val music = i.action != "MANUAL"
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("l", "Luces", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, LightService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "l").setContentTitle("Luces conectadas").setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Detener", stop).build()).build()
        startForeground(1, n, if (music) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        mode = "switching"; th?.join(500)
        proj?.stop(); proj = null
        if (music) {
            proj = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra<Intent>("data")!!)
            proj!!.registerCallback(object : MediaProjection.Callback() {}, h)
        }
        if (!running) { running = true; status = "Buscando luces…"; scan(); h.post(poll) }
        mode = if (music) "music" else "manual"
        th = Thread { if (music) loop() else manual() }.also { it.start() }
        return START_NOT_STICKY
    }

    // ---------- Bluetooth (Lotus Lantern / ELK-BLEDOM) ----------
    private fun scanner() = getSystemService(BluetoothManager::class.java).adapter?.bluetoothLeScanner

    private fun scan() {
        val sc = scanner()
        if (sc == null) { status = "Enciende el Bluetooth"; h.postDelayed({ if (running && !ready) scan() }, 3000); return }
        sc.startScan(scanCb)
    }

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(t: Int, r: ScanResult) {
            val n = r.scanRecord?.deviceName ?: return
            if (pre.any { n.uppercase().startsWith(it) }) {
                scanner()?.stopScan(this)
                status = "Conectando a $n…"
                gatt = r.device.connectGatt(this@LightService, false, gcb, BluetoothDevice.TRANSPORT_LE)
            } else { seen.add(n); status = "Buscando luces… vi: " + seen.take(5).joinToString() }
        }
    }

    private val gcb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, s: Int, ns: Int) {
            if (ns == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
            else { ready = false; g.close(); gatt = null; if (running) { status = "Reconectando…"; h.postDelayed({ if (running) scan() }, 2000) } }
        }
        override fun onServicesDiscovered(g: BluetoothGatt, s: Int) {
            chr = g.services.flatMap { it.characteristics }.firstOrNull {
                val u = it.uuid.toString(); u.startsWith("0000fff3") || u.startsWith("0000ffe9") || u.startsWith("0000ffe1")
            }
            if (chr == null) { status = "Estas luces no tienen un canal compatible"; return }
            ready = true; status = "Luces conectadas ✔"
            write(cmd(0, 4, 0xF0, 0, 1, 0xFF))
        }
    }

    private fun cmd(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) =
        byteArrayOf(0x7E, a.toByte(), b.toByte(), c.toByte(), d.toByte(), e.toByte(), f.toByte(), 0, 0xEF.toByte())

    @Suppress("DEPRECATION")
    private fun write(b: ByteArray) {
        val c = chr ?: return
        if (!ready) return
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        c.value = b
        gatt?.writeCharacteristic(c)
    }

    // Aplica balance de color, contraste (gamma) y orden de canales de la cinta
    private fun out(c: Int, b: Float) {
        val gm = gamma10 / 10f
        fun ch(v: Int, gain: Int) = (255f * (v / 255f * b).coerceIn(0f, 1f).pow(gm) * gain / 100f).toInt().coerceIn(0, 255)
        val r = ch(Color.red(c), gR); val g = ch(Color.green(c), gG); val bl = ch(Color.blue(c), gB)
        color = Color.rgb(r, g, bl)
        val o = when (order) { 1 -> intArrayOf(r, bl, g); 2 -> intArrayOf(g, r, bl); 3 -> intArrayOf(g, bl, r); 4 -> intArrayOf(bl, r, g); 5 -> intArrayOf(bl, g, r); else -> intArrayOf(r, g, bl) }
        write(cmd(0, 5, 3, o[0], o[1], o[2]))
    }

    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    // ---------- Color y datos de la canción ----------
    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            if (sleepAt > 0 && SystemClock.elapsedRealtime() > sleepAt) { sleepAt = 0; stopSelf(); return }
            try { checkMedia() } catch (e: Exception) { if (!ready) status = "Activa el acceso a notificaciones para Luces" }
            h.postDelayed(this, 1000)
        }
    }

    private fun checkMedia() {
        val l = getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(this, NotifListener::class.java))
        val c = l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull() ?: return
        val m = c.metadata ?: return
        val t = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val a = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val key = "$t|$a"
        if (key == lastKey && (fromArt || bmp == null)) return
        lastKey = key; fromArt = bmp != null
        title = t; artist = a; art = bmp
        song = if (bmp != null) fromBitmap(bmp) else Color.HSVToColor(floatArrayOf(abs(key.hashCode()) % 360f, 1f, 1f))
        if (bmp == null) pal = intArrayOf(song)
    }

    private fun boost(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        if (hsv[1] >= 0.15f) hsv[1] = max(hsv[1], 0.75f)
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    private fun fromBitmap(b: Bitmap): Int {
        val p = Palette.from(Bitmap.createScaledBitmap(b, 96, 96, true)).maximumColorCount(16).generate()
        val ok = p.swatches.filter { it.hsl[2] in 0.2f..0.85f }
        val sw = ok.maxByOrNull { it.population * (0.3f + it.hsl[1]) } ?: p.dominantSwatch
        val main = boost(sw?.rgb ?: Color.rgb(255, 80, 0))
        pal = ok.filter { it.hsl[1] > 0.25f }.sortedByDescending { it.population }.take(4).map { boost(it.rgb) }.toIntArray().let { if (it.isEmpty()) intArrayOf(main) else it }
        return main
    }

    // ---------- Modo manual: color, brillo y efectos ----------
    private fun manual() {
        var t = 0f; var step = -1; var rh = 0f; var fl = 1f
        val rnd = java.util.Random()
        while (running && mode == "manual") {
            t += 0.05f * (0.2f + mSpeed / 50f)
            var hue = mHue; var b = mBri / 100f; var sat = mSat / 100f
            when (mFx) {
                1 -> b *= 0.5f + 0.5f * sin(t * 2f)
                2 -> b *= if ((t * 2).toInt() % 2 == 0) 1f else 0f
                3 -> hue = (t * 40f) % 360f
                4 -> b *= exp(-(t % 1.5f) * 4f)
                5 -> { if (t.toInt() != step) { step = t.toInt(); rh = rnd.nextFloat() * 360f }; hue = rh }
                6 -> { hue = 10f + rnd.nextFloat() * 30f; sat = 1f; fl += 0.4f * (rnd.nextFloat() - fl); b *= 0.35f + 0.65f * fl }
                7 -> { hue = if ((t * 3).toInt() % 2 == 0) 0f else 230f; sat = 1f; b *= if ((t * 12).toInt() % 3 == 0) 0f else 1f }
                8 -> { sat = 0.15f; fl *= 0.82f; if (rnd.nextFloat() < 0.04f) fl = 1f; b *= fl }
                9 -> { hue = 120f + 160f * (0.5f + 0.5f * sin(t * 0.5f)); b *= 0.5f + 0.5f * sin(t * 0.9f + 1f) }
                10 -> hue = mHue + 45f * sin(t)
            }
            if (!mOn) b = 0f
            out(Color.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, sat.coerceIn(0f, 1f), 1f)), b.coerceIn(0f, 1f))
            Thread.sleep(45)
        }
    }

    // ---------- Modo música ----------
    // Bombo y bajo (pasa-bajos de 2 polos ~100 Hz) -> fuerza de ataque -> umbral adaptativo ->
    // golpes validados contra el pulso del tema (los fuera de tiempo se atenúan).
    private fun loop() {
        try {
            val sr = 44100
            val cfg = AudioPlaybackCaptureConfiguration.Builder(proj!!).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).build()
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val rec = AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(16384).setAudioPlaybackCaptureConfig(cfg).build()
            rec.startRecording()
            val pr = getSharedPreferences("p", 0)
            val buf = ShortArray(1024)
            val dt = 512f / sr
            val hist = FloatArray(86); var hi = 0
            val bins = FloatArray(40)
            fun addIv(ms: Float) {
                val i = ((ms - 300f) / 20f).toInt()
                if (i in bins.indices) { bins[i] += 1f; if (i > 0) bins[i - 1] += 0.5f; if (i < bins.size - 1) bins[i + 1] += 0.5f }
            }
            var l1 = 0f; var l2 = 0f; var prevV = 0f; var peakOs = 0.002f; var pv = 0.01f
            var vol = 0f; var shortE = 0f; var longE = 0f; var pulse = 0f; var quiet = 0
            var lastBeat = 0L; var lastStrong = 0L; var grid = 0L; var period = 0f
            var beats = 0; var hueAcc = 0f; var fire = 1f
            var dropUntil = 0L; var lastDrop = 0L; var fxAt = SystemClock.elapsedRealtime()
            while (running && mode == "music") {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                val fr = n / 2
                var eb = 0f; var er = 0f
                for (k in 0 until fr) {
                    val x = (buf[2 * k] + buf[2 * k + 1]) / 65536f
                    l1 += 0.0143f * (x - l1); l2 += 0.0143f * (l1 - l2)
                    eb += l2 * l2; er += x * x
                }
                val v = sqrt(eb / fr); val rms = sqrt(er / fr)
                val now = SystemClock.elapsedRealtime()
                quiet = if (rms < 0.003f) quiet + 1 else 0
                val os = max(0f, v - prevV); prevV = v
                hist[hi] = os; hi = (hi + 1) % hist.size
                var mean = 0f; for (q in hist) mean += q
                mean /= hist.size
                var sd = 0f; for (q in hist) sd += (q - mean) * (q - mean)
                sd = sqrt(sd / hist.size)
                peakOs = max(os, peakOs * 0.9995f).coerceAtLeast(0.0015f)
                pv = max(v, pv * 0.9993f).coerceAtLeast(0.004f)
                val prec = pr.getInt("prec", 60) / 100f
                val thr = mean + (1f + 1.6f * prec) * sd
                var beat = false
                if (os > thr && os > 0.18f * peakOs && v > 0.004f && now - lastBeat > 240) {
                    var s = (os / peakOs).coerceIn(0.4f, 1f)
                    if (period > 0f && grid > 0L) {
                        val ph = (now - grid) / period; val f2 = ph - floor(ph)
                        if (min(f2, 1f - f2) > 0.2f) s *= 0.35f else grid = now
                    } else if (grid == 0L) grid = now
                    if (s > 0.45f) {
                        if (lastStrong > 0) {
                            for (i in bins.indices) bins[i] *= 0.985f
                            val iv = (now - lastStrong).toFloat()
                            addIv(iv); if (iv > 600f) addIv(iv / 2f)
                            var bi = 0; for (i in bins.indices) if (bins[i] > bins[bi]) bi = i
                            period = if (bins[bi] > 3f) 310f + 20f * bi else 0f
                        }
                        lastStrong = now
                    }
                    pulse = max(pulse, s); lastBeat = now; beats++; hueAcc = (hueAcc + 28f) % 360f; beat = true
                }
                if (lastBeat > 0 && now - lastBeat > 6000) { bins.fill(0f); period = 0f; grid = 0L; lastStrong = 0L }
                pulse *= exp(-dt / ((if (period > 0f) period * 0.33f else 260f).coerceIn(110f, 420f) / 1000f))
                pulseLvl = pulse; bassLvl = (v / pv).coerceIn(0f, 1f)
                bpm = if (period > 0f && now - lastBeat < 3000) (60000f / period).toInt() else 0
                vol += 0.012f * (rms * 4f - vol)
                shortE += 0.06f * (rms - shortE); longE += 0.004f * (rms - longE)
                if (drops && now - lastDrop > 8000 && longE > 0.01f && shortE > longE * 1.8f) { dropUntil = now + 800; lastDrop = now }
                if (autoFx && now - fxAt > 20000) { mfx = (mfx + 1) % 7; fxAt = now }
                val level = 0.35f + 0.65f * vol.coerceIn(0f, 1f)
                val fl = floatArrayOf(0.25f, 0.1f, 0f)[style.coerceIn(0, 2)]
                val rb = if (period > 0f && grid > 0L) 0.5f + 0.5f * cos(2f * PI.toFloat() * ((now - grid) / period)) else pulse
                var b = if (quiet > 80) 0f else level * (fl + (1f - fl) * pulse)
                var c = if (useArt) song else Color.HSVToColor(floatArrayOf(mHue, mSat / 100f, 1f))
                when (mfx) {
                    1 -> if (useArt && pal.isNotEmpty()) c = pal[beats % pal.size]
                    2 -> c = Color.HSVToColor(floatArrayOf(hueAcc, 1f, 1f))
                    3 -> { fire += 0.5f * (kotlin.random.Random.nextFloat() - fire); c = Color.HSVToColor(floatArrayOf(8f + 30f * (1f - pulse), 1f, 1f)); b *= 0.6f + 0.4f * fire }
                    4 -> { b = if (quiet > 80) 0f else level * pulse * pulse; c = Color.rgb((Color.red(c) + 510) / 3, (Color.green(c) + 510) / 3, (Color.blue(c) + 510) / 3) }
                    5 -> if (quiet <= 80) b = level * (0.12f + 0.88f * rb)
                    6 -> if (useArt && pal.size > 1) c = mix(pal[beats % pal.size], pal[(beats + 1) % pal.size], 1f - pulse)
                }
                if (now < dropUntil) { c = Color.WHITE; b = if ((now / 55) % 2 == 0L) 1f else 0f }
                b = (b * pr.getInt("sens", 100) / 100f).coerceIn(0f, 1f)
                if (now - lastSend >= (if (beat) 20 else 45)) { lastSend = now; out(c, b) }
            }
            rec.stop(); rec.release()
        } catch (e: Exception) { status = "Error de audio: " + e.message }
        bassLvl = 0f; bpm = 0; pulseLvl = 0f
    }

    override fun onDestroy() {
        running = false; mode = "off"
        h.removeCallbacksAndMessages(null)
        try { scanner()?.stopScan(scanCb) } catch (e: Exception) {}
        th?.join(400)
        out(Color.BLACK, 0f)
        gatt?.close()
        proj?.stop()
        status = "Detenido"; color = Color.BLACK
        super.onDestroy()
    }
}
