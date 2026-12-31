package com.crtfilter

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.*
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import kotlin.random.Random

fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("crt", Context.MODE_PRIVATE)

class CrtView(c: Context) : View(c) {
    private val p = prefs(c)
    private val lines = Paint()
    private val vignette = Paint()
    private val tint = Paint()
    private val band = Paint()
    private val flick = Paint()
    private val noise = Paint()
    private val matrix = Matrix()
    private val noiseShader = BitmapShader(Bitmap.createBitmap(
        IntArray(128 * 128) { val v = Random.nextInt(256); Color.rgb(v, v, v) }, 128, 128, Bitmap.Config.ARGB_8888),
        Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    private var animated = false

    private fun value(k: String, d: Float) = p.getFloat(k, d)

    fun reload() {
        val step = value("spacing", 4f).toInt().coerceIn(2, 12)
        val scan = (value("scan", .5f) * 255).toInt()
        val mask = (value("mask", .2f) * 90).toInt()
        val tile = Bitmap.createBitmap(6, step, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        val paint = Paint()
        intArrayOf(Color.RED, Color.GREEN, Color.BLUE).forEachIndexed { i, color ->
            paint.color = color
            paint.alpha = mask
            canvas.drawRect(i * 2f, 0f, i * 2f + 2, step.toFloat(), paint)
        }
        paint.color = Color.BLACK
        paint.alpha = scan
        canvas.drawRect(0f, 0f, 6f, step / 2f, paint)
        lines.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

        tint.color = if (p.getInt("tint", 0) == 2) Color.rgb(255, 176, 0) else Color.rgb(40, 255, 90)
        tint.alpha = if (p.getInt("tint", 0) == 0) 0 else (value("tintPower", .2f) * 120).toInt()
        noise.shader = noiseShader
        noise.alpha = (value("noise", .1f) * 90).toInt()
        animated = value("noise", .1f) > 0 || value("flicker", .15f) > 0 || value("roll", .2f) > 0
        buildVignette()
        invalidate()
    }

    private fun buildVignette() {
        if (width == 0 || height == 0) return
        val a = (value("vignette", .5f) * 255).toInt()
        vignette.shader = RadialGradient(width / 2f, height / 2f, maxOf(width, height) * .65f,
            intArrayOf(0, 0, Color.argb(a, 0, 0, 0)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        band.shader = LinearGradient(0f, 0f, 0f, height * .18f,
            intArrayOf(0, Color.argb(60, 255, 255, 255), 0), null, Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = buildVignette()

    override fun onDraw(c: Canvas) {
        c.drawPaint(tint)
        c.drawPaint(lines)
        c.drawPaint(vignette)
        if (noise.alpha > 0) {
            matrix.setTranslate(Random.nextInt(128).toFloat(), Random.nextInt(128).toFloat())
            noiseShader.setLocalMatrix(matrix)
            c.drawPaint(noise)
        }
        val roll = value("roll", .2f)
        if (roll > 0) {
            val h = height * .18f
            val y = (SystemClock.uptimeMillis() % 6000) / 6000f * (height + h) - h
            band.alpha = (roll * 255).toInt()
            c.save()
            c.translate(0f, y)
            c.drawRect(0f, 0f, width.toFloat(), h, band)
            c.restore()
        }
        flick.color = Color.BLACK
        flick.alpha = (Random.nextFloat() * value("flicker", .15f) * 45).toInt()
        c.drawPaint(flick)
        if (animated) postInvalidateDelayed(50)
    }
}

class CrtService : Service() {
    private var view: CrtView? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> view?.reload() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("crt", "Filtre CRT", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, CrtService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "crt").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Filtre CRT actif").setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)

        if (intent?.action == "STOP" || !Settings.canDrawOverlays(this)) {
            prefs(this).edit().putBoolean("on", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null) {
            val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT)
            // Au-delà de 0.8, Android 12+ bloque les touches à travers la superposition
            lp.alpha = .8f
            if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0
            view = CrtView(this).also { it.reload(); getSystemService(WindowManager::class.java).addView(it, lp) }
            prefs(this).registerOnSharedPreferenceChangeListener(listener)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        prefs(this).unregisterOnSharedPreferenceChangeListener(listener)
        view?.let { getSystemService(WindowManager::class.java).removeView(it) }
        view = null
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val p = prefs(c)
        if (i.action == Intent.ACTION_BOOT_COMPLETED && p.getBoolean("on", false) &&
            p.getBoolean("boot", true) && Settings.canDrawOverlays(c))
            c.startForegroundService(Intent(c, CrtService::class.java))
    }
}
