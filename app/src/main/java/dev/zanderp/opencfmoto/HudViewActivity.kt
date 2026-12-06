// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Alexandru <https://alexandru.rocks> and the OpenCfMoto contributors.
// Part of OpenCfMoto. Free software under the GNU AGPL v3 or later; see LICENSE and NOTICE.
package dev.zanderp.opencfmoto

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.widget.ImageView
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.zanderp.opencfmoto.aa.AaInput

/**
 * Full-screen in-app dash: live AA video when connected, or Map / GPX phone preview when
 * [GpxSession] is active without a bike (debug / offline).
 */
class HudViewActivity : AppCompatActivity() {

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (RemotePad.consume(this, event)) return true
        return super.dispatchKeyEvent(event)
    }

    private lateinit var surface: SurfaceView
    private lateinit var gpxHost: FrameLayout
    private lateinit var hint: TextView
    private lateinit var titleView: TextView
    private var attached = false
    private var noSessionToastAt = 0L
    private var fullscreen = false
    private var gpxPreview = false
    private var gpxUi: GpxDashUi? = null
    private var boundSessionKey: String? = null
    private lateinit var insetsController: WindowInsetsControllerCompat

    // Live mirror of the ride screen the bike is showing (map / custom screens). Frames are copied
    // from the dash Presentation window; touches on the phone go back to it via GpxSession.
    private lateinit var mirror: ImageView
    private var mirroring = false
    private var grabbing = false
    private var shownBmp: Bitmap? = null
    private var spareBmp: Bitmap? = null
    private var resumed = false
    private var lastMode = ""
    private val ui = Handler(Looper.getMainLooper())
    private val mirrorTick = object : Runnable {
        override fun run() {
            if (!mirroring) return
            grabFrame()
            ui.postDelayed(this, MIRROR_FRAME_MS)
        }
    }
    // Swap views automatically when Android Auto / the ride screen starts or stops.
    private val modeWatch = object : Runnable {
        override fun run() {
            if (!resumed) return
            if (wantedMode() != lastMode) refreshMode(forceReload = false)
            ui.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hud_view)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        surface = findViewById(R.id.hud_surface)
        gpxHost = findViewById(R.id.hud_gpx_host)
        hint = findViewById(R.id.hud_hint)
        titleView = findViewById(R.id.hud_title)
        mirror = findViewById(R.id.hud_mirror)
        mirror.setOnTouchListener { _, e -> onMirrorTouch(e); true }

        insetsController = WindowInsetsControllerCompat(window, findViewById(R.id.hud_root)).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val topbar = findViewById<View>(R.id.hud_topbar)
        val baseTopPad = topbar.paddingTop
        val baseLeftPad = topbar.paddingLeft
        val baseRightPad = topbar.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(topbar) { v, insets ->
            val bars = insets.getInsets(
                SafeInsets.BARS or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(baseLeftPad + bars.left, baseTopPad + bars.top, baseRightPad + bars.right, v.paddingBottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreen) setFullscreen(false) else finish()
            }
        })

        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (gpxPreview) return
                val pipe = AaVideoBridge.pipeline
                if (pipe == null) {
                    LogBus.log("[HUD] no AA pipeline — preview will show once Android Auto is live")
                    return
                }
                if (!attached) {
                    pipe.setPreviewSurface(holder.surface, width, height)
                    attached = true
                    LogBus.log("[HUD] preview surface attached ${width}x$height")
                } else {
                    pipe.updatePreviewSize(width, height)
                }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (attached) {
                    AaVideoBridge.pipeline?.clearPreviewSurface()
                    attached = false
                    LogBus.log("[HUD] preview surface detached")
                }
            }
        })

        surface.setOnTouchListener { _, e -> onSurfaceTouch(e); true }

        findViewById<View>(R.id.hud_close).setOnClickListener { finish() }
        findViewById<View>(R.id.hud_map_hub).setOnClickListener {
            GpxActivity.start(this)
        }
        findViewById<View>(R.id.hud_toggle_controls).setOnClickListener { toggleControls() }
        findViewById<View>(R.id.hud_fullscreen).setOnClickListener { setFullscreen(!fullscreen) }
        findViewById<View>(R.id.hud_theme).setOnClickListener { cycleMapTheme() }

        findViewById<View>(R.id.hud_knob_back).setOnClickListener { scroll(-1) }
        findViewById<View>(R.id.hud_knob_fwd).setOnClickListener { scroll(+1) }
        findViewById<View>(R.id.hud_left).setOnClickListener { key(AaInput.KEY_LEFT) }
        findViewById<View>(R.id.hud_right).setOnClickListener { key(AaInput.KEY_RIGHT) }
        findViewById<View>(R.id.hud_up).setOnClickListener { key(AaInput.KEY_UP) }
        findViewById<View>(R.id.hud_down).setOnClickListener { key(AaInput.KEY_DOWN) }
        findViewById<View>(R.id.hud_ok).setOnClickListener { key(AaInput.KEY_ENTER) }
        findViewById<View>(R.id.hud_back).setOnClickListener { key(AaInput.KEY_BACK) }
        findViewById<View>(R.id.hud_home).setOnClickListener { key(AaInput.KEY_HOME) }
        findViewById<View>(R.id.hud_voice).setOnClickListener {
            ensureMicPermission()
            key(AaInput.KEY_ASSISTANT)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Force rebuild when Hub opens a new GPX / nav session into an existing preview.
        refreshMode(forceReload = true)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        refreshMode(forceReload = false)
        ui.postDelayed(modeWatch, 1500)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // We keep configChanges so the map isn't torn down — still reflow the Waze chrome.
        gpxUi?.onConfigurationChanged()
    }

    override fun onPause() {
        resumed = false
        ui.removeCallbacks(modeWatch)
        stopMirror()
        if (isFinishing) stopGpxPreview()
        super.onPause()
    }

    override fun onDestroy() {
        stopGpxPreview()
        super.onDestroy()
    }

    private fun sessionKey(): String =
        "${GpxSession.mode}|${GpxSession.trackName}|${GpxSession.trackFile?.absolutePath}|${GpxSession.destination?.lat}|${GpxSession.destination?.lon}"

    private fun wantedMode(): String = when {
        AaVideoBridge.pipeline != null -> "aa"
        VideoPipeline.ownDash?.dashWindow() != null -> "mirror"
        GpxSession.active -> "gpx"
        else -> "none"
    }

    private fun refreshMode(forceReload: Boolean) {
        // Live Android Auto video always wins. Next best is a true mirror of the ride screen the
        // bike is showing; the phone-only Map preview is just a fallback with no bike at all.
        lastMode = wantedMode()
        if (lastMode == "mirror") {
            startMirror()
            return
        }
        stopMirror()
        val live = AaVideoBridge.pipeline != null
        val wantGpx = !live && GpxSession.active
        if (wantGpx) {
            val key = sessionKey()
            val needReload = forceReload ||
                intent.getBooleanExtra(EXTRA_FORCE_RELOAD, false) ||
                key != boundSessionKey
            intent.removeExtra(EXTRA_FORCE_RELOAD)
            startGpxPreview(reload = needReload)
        } else {
            stopGpxPreview()
            val live = AaVideoBridge.pipeline != null
            hint.visibility = if (live) View.GONE else View.VISIBLE
            surface.visibility = View.VISIBLE
            gpxHost.visibility = View.GONE
            findViewById<View>(R.id.hud_topbar).visibility =
                if (fullscreen) View.GONE else View.VISIBLE
            findViewById<View>(R.id.hud_map_hub).visibility = View.GONE
            findViewById<View>(R.id.hud_controls).visibility =
                if (fullscreen) View.GONE else View.VISIBLE
            findViewById<View>(R.id.hud_toggle_controls).visibility = View.VISIBLE
            titleView.text = "Dash view"
        }
    }

    private fun startGpxPreview(reload: Boolean) {
        if (gpxPreview && gpxUi != null && !reload) {
            hint.visibility = View.GONE
            return
        }
        stopGpxPreview()
        gpxPreview = true
        gpxHost.removeAllViews()
        val root = try {
            LayoutInflater.from(this).inflate(R.layout.presentation_gpx, gpxHost, false)
        } catch (e: Exception) {
            gpxPreview = false
            LogBus.log("[HUD] inflate map chrome failed: $e")
            Toast.makeText(this, "Map UI failed to open", Toast.LENGTH_LONG).show()
            return
        }
        gpxHost.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val ui = GpxDashUi(this, root, { LogBus.log(it) }, isAlive = { !isFinishing && gpxPreview })
        val ok = try {
            ui.bind()
        } catch (e: Exception) {
            LogBus.log("[HUD] bind map failed: $e")
            false
        } catch (oom: OutOfMemoryError) {
            LogBus.log("[HUD] bind map OOM: $oom")
            false
        }
        if (!ok) {
            gpxPreview = false
            try { ui.release() } catch (_: Exception) {}
            gpxHost.removeAllViews()
            Toast.makeText(this, "Could not load map — try again from Map hub", Toast.LENGTH_LONG).show()
            return
        }
        gpxUi = ui
        boundSessionKey = sessionKey()
        surface.visibility = View.GONE
        gpxHost.visibility = View.VISIBLE
        hint.visibility = View.GONE
        // Map chrome has its own search / Hub / close — hide Dash topbar so search
        // isn't crushed under the punch-hole + app bar.
        findViewById<View>(R.id.hud_topbar).visibility = View.GONE
        findViewById<View>(R.id.hud_map_hub).visibility = View.GONE
        findViewById<View>(R.id.hud_controls).visibility = View.GONE
        findViewById<View>(R.id.hud_toggle_controls).visibility = View.GONE
        // Waze-style: ride immersive — no system status bar eating the map.
        insetsController.hide(SafeInsets.BARS)
        titleView.text = when (GpxSession.mode) {
            GpxSession.Mode.GPX -> "GPX · ${GpxSession.trackName}"
            GpxSession.Mode.NAV_TO -> "Nav · ${GpxSession.trackName}"
            GpxSession.Mode.FREE_RIDE -> "Map preview"
        }
        LogBus.log("[HUD] Map preview bound (${GpxSession.mode} '${GpxSession.trackName}')")
    }

    private fun startMirror() {
        stopGpxPreview()
        surface.visibility = View.GONE
        gpxHost.visibility = View.GONE
        hint.visibility = View.GONE
        mirror.visibility = View.VISIBLE
        findViewById<View>(R.id.hud_topbar).visibility = if (fullscreen) View.GONE else View.VISIBLE
        findViewById<View>(R.id.hud_map_hub).visibility = View.GONE
        findViewById<View>(R.id.hud_controls).visibility = if (fullscreen) View.GONE else View.VISIBLE
        findViewById<View>(R.id.hud_toggle_controls).visibility = View.VISIBLE
        titleView.text = getString(R.string.hud_mirror_title)
        if (!mirroring) {
            mirroring = true
            LogBus.log("[HUD] mirroring ride screen")
            ui.post(mirrorTick)
        }
    }

    private fun stopMirror() {
        if (!mirroring) return
        mirroring = false
        ui.removeCallbacks(mirrorTick)
        mirror.visibility = View.GONE
        mirror.setImageDrawable(null)
        shownBmp = null
        spareBmp = null
    }

    private fun grabFrame() {
        if (grabbing) return
        val pipe = VideoPipeline.ownDash
        val win = pipe?.dashWindow()
        if (pipe == null || win == null) { refreshMode(forceReload = false); return }
        val (w, h) = pipe.dashSize()
        if (w <= 0 || h <= 0) return
        val bmp = spareBmp?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        grabbing = true
        try {
            PixelCopy.request(win, bmp, { result ->
                grabbing = false
                if (result != PixelCopy.SUCCESS && !softwareDraw(win, bmp)) return@request
                showFrame(bmp)
            }, ui)
        } catch (e: Exception) {
            grabbing = false
            if (softwareDraw(win, bmp)) showFrame(bmp)
        }
    }

    /** Fallback when the window can't be pixel-copied (map tiles may be missing in this path). */
    private fun softwareDraw(win: android.view.Window, bmp: Bitmap): Boolean = try {
        win.decorView.draw(Canvas(bmp)); true
    } catch (_: Exception) { false }

    private fun showFrame(bmp: Bitmap) {
        if (!mirroring) return
        spareBmp = shownBmp
        shownBmp = bmp
        mirror.setImageBitmap(bmp)
    }

    private fun onMirrorTouch(e: MotionEvent) {
        if (!mirroring) return
        val action = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> 0
            MotionEvent.ACTION_MOVE -> 2
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1
            else -> return
        }
        val (sw, sh) = VideoPipeline.ownDash?.dashSize() ?: return
        val idx = e.findPointerIndex(0).takeIf { it >= 0 } ?: return
        val src = mapToRect(e.getX(idx), e.getY(idx), mirror.width, mirror.height, sw, sh, clamp = action != 0) ?: return
        GpxSession.dispatchTouch(action, src.first, src.second)
    }

    private fun stopGpxPreview() {
        if (!gpxPreview && gpxUi == null) {
            boundSessionKey = null
            return
        }
        gpxPreview = false
        boundSessionKey = null
        try { gpxUi?.release() } catch (_: Exception) {}
        gpxUi = null
        gpxHost.removeAllViews()
        gpxHost.visibility = View.GONE
        insetsController.show(SafeInsets.BARS)
    }

    private fun cycleMapTheme() {
        val theme = NightPrefs.cycle(this)
        val on = NightPrefs.isNightNow(this)
        AaVideoBridge.nightSink?.invoke(on)
        gpxUi?.applyTheme()
        val extra = if (theme == MapTheme.AUTO) " (${if (on) "night" else "day"} now)" else ""
        Toast.makeText(this, getString(R.string.setup_toast_map_theme, getString(theme.labelRes)) + extra, Toast.LENGTH_SHORT).show()
    }

    private fun toggleControls() {
        if (gpxPreview) return
        val bar = findViewById<View>(R.id.hud_controls)
        bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        findViewById<View>(R.id.hud_topbar).visibility = if (on) View.GONE else View.VISIBLE
        if (!gpxPreview) {
            findViewById<View>(R.id.hud_controls).visibility = if (on) View.GONE else View.VISIBLE
        }
        if (on) {
            insetsController.hide(SafeInsets.BARS)
            Toast.makeText(this, "Fullscreen — press Back to exit", Toast.LENGTH_SHORT).show()
        } else {
            insetsController.show(SafeInsets.BARS)
        }
    }

    private fun onSurfaceTouch(e: MotionEvent) {
        if (gpxPreview) return
        val sink = AaVideoBridge.previewTouchSink
        if (sink == null) {
            val now = System.currentTimeMillis()
            if (now - noSessionToastAt > 3000) {
                noSessionToastAt = now
                Toast.makeText(this, "Connect to the bike first", Toast.LENGTH_SHORT).show()
            }
            return
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                forward(sink, e, e.actionIndex, AaInput.ACTION_DOWN)
            MotionEvent.ACTION_MOVE ->
                for (i in 0 until e.pointerCount) forward(sink, e, i, AaInput.ACTION_MOVE)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                forward(sink, e, e.actionIndex, AaInput.ACTION_UP)
            MotionEvent.ACTION_CANCEL ->
                for (i in 0 until e.pointerCount) forward(sink, e, i, AaInput.ACTION_UP)
        }
    }

    private fun forward(
        sink: (Int, Int, Int, Int) -> Unit,
        e: MotionEvent,
        index: Int,
        action: Int,
    ) {
        val src = mapToSource(e.getX(index), e.getY(index)) ?: return
        sink(action, e.getPointerId(index), src.first, src.second)
    }

    private fun mapToSource(vx: Float, vy: Float): Pair<Int, Int>? = mapToRect(
        vx, vy, surface.width, surface.height,
        BikeProfileHolder.aaUsableWidth, BikeProfileHolder.aaUsableHeight, clamp = false,
    )

    /** Phone view point → source canvas point, for a source letterboxed (fit-center) in the view. */
    private fun mapToRect(vx: Float, vy: Float, vw: Int, vh: Int, sw: Int, sh: Int, clamp: Boolean): Pair<Int, Int>? {
        if (vw == 0 || vh == 0 || sw == 0 || sh == 0) return null

        val srcAspect = sw.toFloat() / sh
        val viewAspect = vw.toFloat() / vh
        val rectW: Int
        val rectH: Int
        if (srcAspect < viewAspect) {
            rectH = vh; rectW = Math.round(vh * srcAspect)
        } else {
            rectW = vw; rectH = Math.round(vw / srcAspect)
        }
        val rectX = (vw - rectW) / 2
        val rectY = (vh - rectH) / 2

        val rx = vx - rectX
        val ry = vy - rectY
        if (!clamp && (rx < 0 || ry < 0 || rx >= rectW || ry >= rectH)) return null
        val sx = (rx * sw / rectW).toInt().coerceIn(0, sw - 1)
        val sy = (ry * sh / rectH).toInt().coerceIn(0, sh - 1)
        return sx to sy
    }

    private fun key(code: Int) {
        if (gpxPreview) {
            Toast.makeText(this, "AA controls need a bike connection", Toast.LENGTH_SHORT).show()
            return
        }
        val sink = (if (mirroring) MapInputBridge.keySink else null) ?: AaVideoBridge.keySink
        if (sink == null) {
            Toast.makeText(this, "Connect to the bike first", Toast.LENGTH_SHORT).show()
        } else {
            sink(code)
        }
    }

    private fun scroll(delta: Int) {
        if (gpxPreview) {
            Toast.makeText(this, "AA controls need a bike connection", Toast.LENGTH_SHORT).show()
            return
        }
        val sink = (if (mirroring) MapInputBridge.scrollSink else null) ?: AaVideoBridge.scrollSink
        if (sink == null) {
            Toast.makeText(this, "Connect to the bike first", Toast.LENGTH_SHORT).show()
        } else {
            sink(delta)
        }
    }

    private fun ensureMicPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
    }

    companion object {
        private const val REQ_MIC = 72
        private const val MIRROR_FRAME_MS = 70L
        const val EXTRA_GPX_PREVIEW = "gpx_preview"
        const val EXTRA_FORCE_RELOAD = "gpx_force_reload"

        fun startGpxPreview(ctx: android.content.Context) {
            ctx.startActivity(
                Intent(ctx, HudViewActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(EXTRA_GPX_PREVIEW, true)
                    putExtra(EXTRA_FORCE_RELOAD, true)
                },
            )
        }
    }
}
