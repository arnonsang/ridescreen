// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of ZTDash (fork of RideScreen AA / OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The ten "concept" dashes: deep instrument looks (chrome dial rims, glass glare, raised plates,
 * glossy glowing arcs, carbon texture, a recessed bezel) in the 1024 × 425 design space of
 * [RideScreenView]. Each has its own colours; the rider's custom accent replaces the main one.
 * Only real data is shown: anything the phone can't know is left out or drawn as a dash.
 */
internal class ConceptDash(private val num: Typeface, private val body: Typeface) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val blur4 = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL)
    private val blur10 = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL)

    // Speed history (one sample a second) for the telemetry trace, and acceleration from it.
    private val hist = FloatArray(90)
    private var histN = 0
    private var histAt = 0L
    private var lastSpeed = 0f
    private var lastSpeedAt = 0L
    private var accel = 0f // km/h per second, smoothed

    private lateinit var v: RideScreenView.V
    private var demo = false
    private var clock = ""
    private var margin = 10

    fun draw(c: Canvas, p: RideScreen.Preset, data: RideScreenView.V, demo: Boolean, clock: String,
             hole: RectF?, customAccent: Int, alertMargin: Int) {
        v = data; this.demo = demo; this.clock = clock; margin = alertMargin
        sample()
        val acc = { def: Int -> if (customAccent != 0) customAccent else def }
        val save = c.save()
        if (hole != null) c.clipOutRect(hole)
        when (p) {
            RideScreen.Preset.TRACK -> track(c, acc(RED))
            RideScreen.Preset.HYPER -> hyper(c, acc(GREEN))
            RideScreen.Preset.ROAD -> road(c, acc(ORANGE))
            RideScreen.Preset.SWEEP -> sweep(c, acc(GREEN))
            RideScreen.Preset.TELEMETRY -> telemetry(c, acc(YELLOW))
            RideScreen.Preset.TRISECTOR -> tri(c, acc(ORANGE2))
            RideScreen.Preset.CYBER -> cyber(c, acc(PURPLE))
            RideScreen.Preset.MINIMAL -> minimal(c, acc(RED2))
            RideScreen.Preset.STEALTH -> stealth(c, acc(GREEN))
            RideScreen.Preset.ALERT -> alert(c, acc(YELLOW2))
            else -> {}
        }
        c.restoreToCount(save)
        if (hole != null) holeFrame(c, hole, acc(if (p == RideScreen.Preset.ROAD) BLUE else GREEN))
    }

    // ---- data helpers ---------------------------------------------------------------------------

    private fun sample() {
        val now = SystemClock.elapsedRealtime()
        val s = v.speed.toFloat()
        if (lastSpeedAt > 0L) {
            val dt = (now - lastSpeedAt) / 1000f
            if (dt in 0.2f..5f) accel = accel * 0.6f + ((s - lastSpeed) / dt) * 0.4f
            else if (dt > 5f) accel = 0f
        }
        lastSpeed = s; lastSpeedAt = now
        if (demo) { accel = 3.2f; if (histN == 0) for (i in hist.indices) hist[i] = (40 + 25 * sin(i / 9.0)).toFloat(); histN = hist.size; return }
        if (now - histAt >= 1000L) {
            histAt = now
            System.arraycopy(hist, 1, hist, 0, hist.size - 1)
            hist[hist.size - 1] = s
            if (histN < hist.size) histN++
        }
    }

    /** Longitudinal g from the speed change (1 g ≈ 35.3 km/h per second). */
    private fun gForce() = (accel / 35.3f).coerceIn(-1.2f, 1.2f)
    private fun volts() = v.volts?.let { String.format(Locale.US, "%.1f V", it) } ?: "—"
    private fun heading() = RideData.headingLabel(v.heading)
    private fun lapLine(): Triple<String, String, String>? {
        val h = if (demo) LapTimer.Hud(true, false, 3, 104_220L, 103_100L, 103_100L, 2) else RideData.lap ?: return null
        val cur = if (h.waiting) "—" else LapTimer.formatMs(h.currentMs)
        val best = h.bestMs?.let { LapTimer.formatMs(it) } ?: "—"
        val delta = if (h.lastMs != null && h.bestMs != null) {
            val d = (h.lastMs - h.bestMs) / 1000.0
            String.format(Locale.US, "%+.2f", d)
        } else "—"
        return Triple("L${h.lap}", cur, "$best|$delta")
    }
    private fun speedFrac() = (v.speed.coerceIn(0, MAX) / MAX.toFloat())

    // ---- depth kit ------------------------------------------------------------------------------

    private fun a(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun base(c: Canvas, top: Int, bottom: Int, glow: Int) {
        fill.reset(); fill.isAntiAlias = true
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 0f, 0f, H, top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(-2000f, -2000f, W + 2000f, H + 2000f, fill)
        // Carbon weave: two faint diagonal hatches.
        fill.shader = null
        stroke.reset(); stroke.isAntiAlias = true; stroke.style = Paint.Style.STROKE; stroke.strokeWidth = 2f
        stroke.color = a(Color.WHITE, 8)
        var x = -H; while (x < W) { c.drawLine(x, H, x + H, 0f, stroke); x += 5f }
        stroke.color = a(Color.BLACK, 70)
        x = 0f; while (x < W + H) { c.drawLine(x, H, x - H, 0f, stroke); x += 5f }
        // Light from below in the accent, a soft ceiling light.
        fill.color = Color.BLACK; fill.shader = radial(W / 2, H * 1.05f, W * 0.6f, H * 0.45f, a(glow, 48))
        c.drawRect(0f, 0f, W, H, fill)
        fill.color = Color.BLACK; fill.shader = radial(W / 2, -H * 0.1f, W * 0.5f, H * 0.4f, a(Color.WHITE, 16))
        c.drawRect(0f, 0f, W, H, fill)
        fill.shader = null
    }

    /** Elliptical radial gradient from [color] to transparent. */
    private fun radial(cx: Float, cy: Float, rx: Float, ry: Float, color: Int): Shader {
        val g = RadialGradient(0f, 0f, 1f, color, a(color, 0), Shader.TileMode.CLAMP)
        g.setLocalMatrix(Matrix().apply { setScale(rx, ry); postTranslate(cx, cy) })
        return g
    }

    /** Vignette, glass sheen and the recessed bezel, drawn last. */
    private fun finish(c: Canvas, bezel: Int = 0xFF2B2F36.toInt()) {
        val g = RadialGradient(0f, 0f, 1f, intArrayOf(0, 0, a(Color.BLACK, 200)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        g.setLocalMatrix(Matrix().apply { setScale(W * 0.78f, H * 0.95f); postTranslate(W / 2, H * 0.48f) })
        fill.color = Color.BLACK; fill.shader = g; c.drawRect(0f, 0f, W, H, fill)
        path.reset(); path.moveTo(0f, 0f); path.lineTo(W, 0f); path.lineTo(W, H * 0.12f); path.lineTo(0f, H * 0.42f); path.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 0f, 0f, H * 0.42f, a(Color.WHITE, 22), a(Color.WHITE, 7), Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
        // Inner shadow top and bottom.
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 0f, 0f, 26f, a(Color.BLACK, 200), 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, 26f, fill)
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, H, 0f, H - 26f, a(Color.BLACK, 200), 0, Shader.TileMode.CLAMP); c.drawRect(0f, H - 26f, W, H, fill)
        fill.shader = null
        stroke.shader = null; stroke.maskFilter = null
        rect.set(1f, 1f, W - 1f, H - 1f)
        stroke.strokeWidth = 2f; stroke.color = bezel; c.drawRoundRect(rect, 20f, 20f, stroke)
        rect.inset(3f, 3f); stroke.strokeWidth = 3f; stroke.color = 0xFF050506.toInt(); c.drawRoundRect(rect, 18f, 18f, stroke)
        rect.inset(2.5f, 2.5f); stroke.strokeWidth = 1f; stroke.color = a(Color.WHITE, 22); c.drawRoundRect(rect, 16f, 16f, stroke)
    }

    /** Chrome-rimmed dial with a dark glass face lit faintly in [glow]. */
    private fun dial(c: Canvas, cx: Float, cy: Float, r: Float, glow: Int, face: Int) {
        fill.shader = null; fill.color = a(Color.BLACK, 190); fill.maskFilter = blur10
        c.drawCircle(cx, cy + 10f, r + 16f, fill); fill.maskFilter = null
        stroke.color = Color.BLACK; stroke.shader = LinearGradient(cx - r * 0.3f, cy - r, cx + r * 0.3f, cy + r,
            intArrayOf(0xFFF7F9FC.toInt(), 0xFF9097A1.toInt(), 0xFF22252B.toInt(), 0xFFC3C8D0.toInt(), 0xFF3A3E45.toInt()),
            floatArrayOf(0f, 0.22f, 0.45f, 0.7f, 1f), Shader.TileMode.CLAMP)
        stroke.strokeWidth = 12f; c.drawCircle(cx, cy, r + 9f, stroke); stroke.shader = null
        stroke.strokeWidth = 3f; stroke.color = Color.BLACK; c.drawCircle(cx, cy, r + 2.5f, stroke)
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx, cy - r * 0.24f, r * 1.3f, intArrayOf(face, 0xFF08090B.toInt(), 0xFF020203.toInt()),
            floatArrayOf(0f, 0.55f, 0.8f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx, cy, r * 0.62f, a(glow, 72), a(glow, 0), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 0.62f, fill); fill.shader = null
        stroke.color = a(Color.BLACK, 180); stroke.strokeWidth = 12f; stroke.maskFilter = blur4
        c.drawCircle(cx, cy, r - 5f, stroke); stroke.maskFilter = null
        stroke.color = a(Color.WHITE, 34); stroke.strokeWidth = 1f; c.drawCircle(cx, cy, r + 15f, stroke)
    }

    /** Glare across the upper part of a dial; draw after its contents. */
    private fun glass(c: Canvas, cx: Float, cy: Float, r: Float) {
        val save = c.save()
        path.reset(); path.addCircle(cx, cy, r, Path.Direction.CW); c.clipPath(path)
        path.reset(); path.moveTo(cx - r, cy - r); path.lineTo(cx + r, cy - r)
        path.lineTo(cx + r, cy - r * 0.32f); path.lineTo(cx - r, cy - r * 0.18f); path.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, cy - r, 0f, cy - r * 0.2f, a(Color.WHITE, 40), a(Color.WHITE, 10), Shader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        c.restoreToCount(save)
    }

    /** Raised metal-dark plate with a lit top edge and an optional accent stripe. */
    private fun plate(c: Canvas, l: Float, tp: Float, r: Float, b: Float, edge: Int? = null, rad: Float = 12f) {
        fill.shader = null; fill.color = a(Color.BLACK, 180); fill.maskFilter = blur10
        rect.set(l, tp + 8f, r, b + 8f); c.drawRoundRect(rect, rad, rad, fill); fill.maskFilter = null
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, tp, 0f, b, intArrayOf(0xFF1D2027.toInt(), 0xFF101216.toInt(), 0xFF08090B.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        rect.set(l, tp, r, b); c.drawRoundRect(rect, rad, rad, fill)
        stroke.color = Color.BLACK; stroke.shader = LinearGradient(0f, tp, 0f, b, intArrayOf(a(Color.WHITE, 56), a(Color.WHITE, 8), a(Color.BLACK, 128)),
            floatArrayOf(0f, 0.15f, 1f), Shader.TileMode.CLAMP)
        stroke.strokeWidth = 1.5f; c.drawRoundRect(rect, rad, rad, stroke); stroke.shader = null
        fill.shader = null; fill.color = a(Color.WHITE, 9)
        rect.set(l + 3f, tp + 3f, r - 3f, tp + (b - tp) * 0.42f); c.drawRoundRect(rect, rad - 3f, rad - 3f, fill)
        if (edge != null) {
            fill.color = a(edge, 90); fill.maskFilter = blur4; rect.set(l - 2f, tp + 8f, l + 5f, b - 8f); c.drawRect(rect, fill); fill.maskFilter = null
            fill.color = edge; rect.set(l, tp + 10f, l + 3f, b - 10f); c.drawRoundRect(rect, 1.5f, 1.5f, fill)
        }
    }

    /** Arc with glow and a glossy highlight down its middle (a lit tube). */
    private fun glossArc(c: Canvas, cx: Float, cy: Float, r: Float, start: Float, sweep: Float, w: Float, color: Int,
                         track: Int? = null, trackSweep: Float = 0f) {
        rect.set(cx - r, cy - r, cx + r, cy + r)
        stroke.shader = null; stroke.strokeCap = Paint.Cap.BUTT
        if (track != null) { stroke.strokeWidth = w; stroke.color = track; c.drawArc(rect, start, trackSweep, false, stroke) }
        if (sweep <= 0.3f) return
        stroke.strokeWidth = w + 14f; stroke.color = a(color, 70); stroke.maskFilter = blur10
        c.drawArc(rect, start, sweep, false, stroke); stroke.maskFilter = null
        stroke.strokeWidth = w; stroke.color = color; c.drawArc(rect, start, sweep, false, stroke)
        stroke.strokeWidth = (w * 0.22f).coerceAtLeast(2f); stroke.color = a(Color.WHITE, 95)
        c.drawArc(rect, start, sweep, false, stroke)
    }

    private fun pol(cx: Float, cy: Float, r: Float, deg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(deg.toDouble())
        return (cx + r * cos(rad)).toFloat() to (cy + r * sin(rad)).toFloat()
    }

    private fun ticks(c: Canvas, cx: Float, cy: Float, r: Float, a0: Float, a1: Float, n: Int, len: Float,
                      color: Int, redFrom: Int? = null, w: Float = 3f) {
        stroke.shader = null; stroke.strokeWidth = w; stroke.strokeCap = Paint.Cap.BUTT
        for (i in 0..n) {
            val ang = a0 + (a1 - a0) * i / n
            val (x0, y0) = pol(cx, cy, r, ang); val (x1, y1) = pol(cx, cy, r - if (i % 2 == 0) len else len / 2, ang)
            stroke.color = if (redFrom != null && i >= redFrom) RED else color
            c.drawLine(x0, y0, x1, y1, stroke)
        }
    }

    private fun nums(c: Canvas, cx: Float, cy: Float, r: Float, a0: Float, a1: Float, step: Int, color: Int, redFrom: Int?, size: Float) {
        var s = 0
        while (s <= MAX) {
            val (x, y) = pol(cx, cy, r, a0 + (a1 - a0) * s / MAX)
            t(c, s.toString(), x, y + size * 0.35f, size, if (redFrom != null && s >= redFrom) RED else color, Paint.Align.CENTER)
            s += step
        }
    }

    /** Outer-ring pointer, so the centre digits stay clear. */
    private fun needle(c: Canvas, cx: Float, cy: Float, r: Float, deg: Float, color: Int) {
        val (x, y) = pol(cx, cy, r, deg); val (bx, by) = pol(cx, cy, r * 0.8f, deg)
        val (lx, ly) = pol(cx, cy, r * 0.84f, deg + 2.5f); val (rx, ry) = pol(cx, cy, r * 0.84f, deg - 2.5f)
        path.reset(); path.moveTo(bx, by); path.lineTo(lx, ly); path.lineTo(x, y); path.lineTo(rx, ry); path.close()
        fill.shader = null; fill.color = a(Color.BLACK, 150); fill.maskFilter = blur4
        c.save(); c.translate(3f, 6f); c.drawPath(path, fill); c.restore(); fill.maskFilter = null
        fill.color = a(color, 120); fill.maskFilter = blur4; c.drawPath(path, fill); fill.maskFilter = null
        fill.color = color; c.drawPath(path, fill)
        stroke.strokeWidth = 1.5f; stroke.color = a(Color.WHITE, 180); c.drawLine(bx, by, x, y, stroke)
    }

    /** Big italic number with a drop shadow (depth) and optional glow. */
    private fun t(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
                  align: Paint.Align = Paint.Align.LEFT, glow: Int? = null, font: Typeface = num) {
        text.typeface = font; text.textSize = size; text.textAlign = align
        text.color = a(Color.BLACK, 200); text.maskFilter = blur4
        c.drawText(s, x, y + size * 0.05f + 2f, text); text.maskFilter = null
        if (glow != null) text.setShadowLayer(size * 0.18f, 0f, 0f, a(glow, 150)) else text.clearShadowLayer()
        text.color = color; c.drawText(s, x, y, text); text.clearShadowLayer()
    }

    private fun lab(c: Canvas, s: String, x: Float, y: Float, color: Int = LABEL, align: Paint.Align = Paint.Align.LEFT, size: Float = 14f) {
        text.typeface = body; text.textSize = size; text.textAlign = align; text.color = color
        text.textSkewX = -0.18f; text.letterSpacing = 0.06f; text.maskFilter = null; text.clearShadowLayer()
        c.drawText(s.uppercase(Locale.US), x, y, text)
        text.textSkewX = 0f; text.letterSpacing = 0f
    }

    private fun small(c: Canvas, s: String, x: Float, y: Float, color: Int = MUTE, align: Paint.Align = Paint.Align.LEFT, size: Float = 16f, maxW: Float = 0f) {
        text.typeface = body; text.textSize = size; text.textAlign = align; text.color = color; text.clearShadowLayer()
        var out = s
        if (maxW > 0f && text.measureText(out) > maxW) {
            while (out.length > 1 && text.measureText("$out…") > maxW) out = out.dropLast(1)
            out = "$out…"
        }
        c.drawText(out, x, y, text)
    }

    private fun hbar(c: Canvas, l: Float, tp: Float, r: Float, h: Float, frac: Float, on: Int, off: Int) {
        fill.shader = null; fill.color = off; rect.set(l, tp, r, tp + h); c.drawRoundRect(rect, 4f, 4f, fill)
        val w = (r - l) * frac.coerceIn(0f, 1f)
        if (w < 1f) return
        fill.color = a(on, 90); fill.maskFilter = blur4; rect.set(l, tp - 2f, l + w, tp + h + 2f); c.drawRect(rect, fill); fill.maskFilter = null
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, tp, 0f, tp + h, lighten(on), on, Shader.TileMode.CLAMP)
        rect.set(l, tp, l + w, tp + h); c.drawRoundRect(rect, 4f, 4f, fill); fill.shader = null
    }

    private fun lighten(color: Int): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * 0.35f).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * 0.35f).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * 0.35f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun badge(c: Canvas, name: String, value: String, y: Float, l: Float, r: Float, bg: Int) {
        small(c, name, l, y, INK, size = 20f)
        text.typeface = num; text.textSize = 20f
        val w = (text.measureText(value) + 14f).coerceAtLeast(40f)
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, y - 22f, 0f, y + 8f, lighten(bg), bg, Shader.TileMode.CLAMP)
        rect.set(r - w, y - 22f, r, y + 8f); c.drawRoundRect(rect, 4f, 4f, fill); fill.shader = null
        text.color = 0xFF0B0C0E.toInt(); text.textAlign = Paint.Align.CENTER; c.drawText(value, r - w / 2, y + 0f, text)
    }

    private fun holeFrame(c: Canvas, hole: RectF, color: Int) {
        if (demo) {
            fill.shader = null; fill.color = 0xFF0E1522.toInt(); c.drawRoundRect(hole, 12f, 12f, fill)
            stroke.shader = null; stroke.color = 0xFF1E2A3D.toInt(); stroke.strokeWidth = 12f
            val save = c.save(); c.clipRect(hole)
            c.drawLine(hole.left, hole.top + hole.height() * 0.3f, hole.right, hole.top + hole.height() * 0.3f, stroke)
            c.drawLine(hole.left + hole.width() * 0.35f, hole.top, hole.left + hole.width() * 0.35f, hole.bottom, stroke)
            stroke.color = color; stroke.strokeWidth = 9f
            path.reset(); path.moveTo(hole.centerX(), hole.bottom); path.lineTo(hole.centerX(), hole.centerY())
            path.quadTo(hole.centerX(), hole.centerY() - 30f, hole.centerX() + 30f, hole.centerY() - 30f); path.lineTo(hole.right, hole.centerY() - 30f)
            c.drawPath(path, stroke); c.restoreToCount(save)
        }
        stroke.color = Color.BLACK; stroke.shader = LinearGradient(0f, hole.top, 0f, hole.bottom, intArrayOf(0xFFC3C8D0.toInt(), 0xFF3A3E45.toInt(), 0xFF8A9099.toInt()), null, Shader.TileMode.CLAMP)
        stroke.strokeWidth = 4f; c.drawRoundRect(hole, 12f, 12f, stroke); stroke.shader = null
        stroke.strokeWidth = 1.5f; stroke.color = a(color, 160); rect.set(hole); rect.inset(4f, 4f); c.drawRoundRect(rect, 9f, 9f, stroke)
    }

    private fun cueChip(c: Canvas, l: Float, tp: Float, r: Float) {
        val cue = v.cue ?: return
        fill.shader = null; fill.color = a(0xFF0B0E14.toInt(), 230); rect.set(l, tp, r, tp + 34f); c.drawRoundRect(rect, 8f, 8f, fill)
        small(c, "${v.cueDist ?: ""} · ${v.street ?: cue}".trim(' ', '·'), l + 10f, tp + 23f, INK, size = 16f, maxW = r - l - 20f)
    }

    // ---- 01 Track ------------------------------------------------------------------------------

    private fun track(c: Canvas, acc: Int) {
        base(c, 0xFF0A0A0B.toInt(), 0xFF050505.toInt(), acc)
        plate(c, 18f, 6f, 1006f, 126f, rad = 10f)
        val n = 40; val lit = (speedFrac() * n).toInt()
        for (i in 0 until n) {
            val h = 14f + i * 2.6f; val x = 30f + i * 24f
            val red = i >= 30
            val on = i < lit
            val col = if (on) (if (red) RED else INK) else (if (red) 0xFF5A1F1F.toInt() else 0xFF2A2E35.toInt())
            if (on) { fill.color = a(col, 120); fill.maskFilter = blur4; rect.set(x - 1f, 110f - h - 1f, x + 19f, 111f); c.drawRect(rect, fill); fill.maskFilter = null }
            fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 110f - h, 0f, 110f, if (on) lighten(col) else col, col, Shader.TileMode.CLAMP)
            rect.set(x, 110f - h, x + 18f, 110f); c.drawRect(rect, fill); fill.shader = null
        }
        var s = 0
        while (s <= MAX) { t(c, s.toString(), 30f + s / MAX.toFloat() * 39 * 24, 40f, 22f, if (s >= 120) RED else INK, Paint.Align.CENTER); s += 20 }

        val lap = lapLine()
        plate(c, 26f, 134f, 346f, 406f, 0xFF4BE38A.toInt())
        if (lap != null) {
            val (best, delta) = lap.third.split("|").let { it[0] to it[1] }
            lab(c, "Current lap", 44f, 166f); t(c, lap.second, 44f, 226f, 64f, INK)
            lab(c, "Best", 44f, 262f); t(c, best, 110f, 266f, 30f, 0xFF4BE38A.toInt())
            lab(c, "Delta", 44f, 296f); t(c, delta, 110f, 300f, 30f, if ((delta.toDoubleOrNull() ?: 0.0) > 0.0) RED else 0xFF4BE38A.toInt())
        } else {
            lab(c, "Ride time", 44f, 166f); t(c, "${v.tripMin} MIN", 44f, 226f, 64f, INK)
            lab(c, "Max", 44f, 262f); t(c, "${v.max}", 110f, 266f, 30f, 0xFF4BE38A.toInt())
            lab(c, "Avg", 44f, 296f); t(c, "${v.avg}", 110f, 300f, 30f, 0xFF4BE38A.toInt())
        }
        t(c, v.temp, 44f, 360f, 34f, INK); small(c, v.rain ?: "${v.tripKm} km", 110f, 358f, maxW = 220f)

        t(c, lap?.first ?: heading(), 512f, 270f, 150f, acc, Paint.Align.CENTER, glow = acc)
        t(c, "${v.speed}", 500f, 370f, 90f, speedInk(), Paint.Align.CENTER)
        small(c, "km/h", 560f, 370f)

        plate(c, 690f, 140f, 1010f, 390f, 0xFFFFB020.toInt())
        badge(c, "Battery", v.volts?.let { String.format(Locale.US, "%.1f", it) } ?: "—", 186f, 710f, 990f, 0xFF4BE38A.toInt())
        badge(c, "Range km", v.range?.toString() ?: "—", 232f, 710f, 990f, 0xFFFFB020.toInt())
        badge(c, "Speed alert", if (margin > 0) "+$margin" else "OFF", 278f, 710f, 990f, INK)
        badge(c, "Lap timer", if (lap != null) "ON" else "OFF", 324f, 710f, 990f, INK)
        small(c, clock, 990f, 372f, INK, Paint.Align.RIGHT, 20f)
        finish(c)
    }

    // ---- 02 Hyper ------------------------------------------------------------------------------

    private fun hyper(c: Canvas, acc: Int) {
        base(c, 0xFF07090A.toInt(), 0xFF040506.toInt(), acc)
        val cx = 230f; val cy = 250f
        dial(c, cx, cy, 145f, acc, 0xFF10231A.toInt())
        glossArc(c, cx, cy, 190f, 140f, 180f * speedFrac(), 40f, acc, 0xFF14301A.toInt(), 180f)
        ticks(c, cx, cy, 165f, 140f, 320f, 16, 18f, INK, 12)
        nums(c, cx, cy, 128f, 140f, 320f, 20, INK, 120, 20f)
        t(c, "${v.speed}", cx - 30f, cy + 10f, 96f, speedInk(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx - 30f, cy + 40f, size = 18f, align = Paint.Align.CENTER)
        glass(c, cx, cy, 145f)

        plate(c, 590f, 30f, 990f, 70f, rad = 8f); lab(c, "Speed · 0–$MAX km/h", 600f, 24f)
        hbar(c, 600f, 40f, 980f, 22f, speedFrac(), 0xFF2FB6FF.toInt(), 0xFF12202A.toInt())
        plate(c, 586f, 96f, 876f, 314f)
        stroke.shader = null; stroke.strokeWidth = 1f; stroke.color = 0xFF2A2E35.toInt()
        for (i in 0..8) { c.drawLine(620f + i * 30f, 110f, 620f + i * 30f, 300f, stroke); c.drawLine(596f, 120f + i * 22f, 866f, 120f + i * 22f, stroke) }
        stroke.color = 0xFF5A606B.toInt(); stroke.strokeWidth = 2f; c.drawLine(731f, 110f, 731f, 300f, stroke); c.drawLine(596f, 205f, 866f, 205f, stroke)
        val gy = 205f - gForce() * 80f
        fill.color = a(RED, 150); fill.maskFilter = blur4; c.drawCircle(731f, gy, 12f, fill); fill.maskFilter = null
        fill.color = RED; c.drawCircle(731f, gy, 9f, fill)
        lab(c, "g · from speed change", 596f, 306f, size = 12f)

        plate(c, 880f, 96f, 1012f, 326f, acc)
        t(c, String.format(Locale.US, "%.1f g", abs(gForce())), 894f, 140f, 30f, INK); small(c, if (accel >= 0) "accel" else "braking", 894f, 160f)
        t(c, volts(), 894f, 210f, 30f, 0xFF4BE38A.toInt()); small(c, "battery", 894f, 230f)
        t(c, v.range?.toString() ?: "—", 894f, 280f, 30f, INK); small(c, "km range", 894f, 300f)

        val up = (accel / 12f).coerceIn(0f, 1f); val down = (-accel / 15f).coerceIn(0f, 1f)
        hbar(c, 150f, 375f, 470f, 18f, up, acc, 0xFF14301A.toInt()); lab(c, "Accelerating", 150f, 412f)
        hbar(c, 520f, 375f, 840f, 18f, down, RED, 0xFF301414.toInt()); lab(c, "Braking", 520f, 412f)
        small(c, clock, 990f, 405f, INK, Paint.Align.RIGHT, 20f)
        finish(c)
    }

    // ---- 03 Road info --------------------------------------------------------------------------

    private fun road(c: Canvas, acc: Int) {
        base(c, 0xFF120A06.toInt(), 0xFF050303.toInt(), acc)
        val cx = 512f; val cy = 225f; val r = 175f
        dial(c, cx, cy, r, acc, 0xFF2A1407.toInt())
        glossArc(c, cx, cy, 160f, 135f, 270f * speedFrac(), 14f, acc, 0xFF2A1A10.toInt(), 270f)
        ticks(c, cx, cy, 145f, 135f, 405f, 16, 14f, 0xFFF2C9A8.toInt(), 12)
        nums(c, cx, cy, 112f, 135f, 405f, 20, 0xFFFFE3CC.toInt(), 120, 18f)
        t(c, "${v.speed}", cx, cy + 28f, 84f, if (v.over) RED else 0xFFFFB070.toInt(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx, cy + 52f, align = Paint.Align.CENTER)
        t(c, heading(), cx, cy + 140f, 40f, 0xFFFFB020.toInt(), Paint.Align.CENTER)
        needle(c, cx, cy, 172f, 135f + 270f * speedFrac(), acc)
        glass(c, cx, cy, r)

        if (v.over) t(c, "!", 30f, 44f, 28f, RED)
        small(c, listOfNotNull(v.temp.takeIf { it != "—" }, v.rain).joinToString(" · "), 60f, 40f, MUTE, maxW = 300f)
        t(c, clock, 1000f, 44f, 30f, INK, Paint.Align.RIGHT)

        plate(c, 728f, 62f, 1014f, 374f, 0xFFFFB020.toInt())
        lab(c, if (v.cue != null) "Next turn" else "Heading", 744f, 92f)
        t(c, if (v.cue != null) (v.cueDist ?: "—") else heading(), 744f, 140f, 44f, 0xFFFFB020.toInt())
        small(c, v.cue ?: (v.street ?: ""), 744f, 164f, maxW = 250f)
        lab(c, "Air temp", 744f, 200f); t(c, v.temp, 744f, 240f, 36f, INK)
        lab(c, "Avg speed", 744f, 276f); t(c, "${v.avg} km/h", 744f, 316f, 34f, INK)
        small(c, v.arrival?.let { "Arrive $it" } ?: "Max ${v.max} km/h", 744f, 352f, maxW = 250f)
        small(c, "Trip ${v.tripMin} min · ${v.tripKm} km", 20f, 404f)
        t(c, volts(), 1006f, 406f, 26f, INK, Paint.Align.RIGHT)
        finish(c)
        cueChip(c, 30f, 80f, 270f)
    }

    // ---- 04 Sweep ------------------------------------------------------------------------------

    private fun sweep(c: Canvas, acc: Int) {
        base(c, 0xFF0A1A10.toInt(), 0xFF030504.toInt(), acc)
        fill.color = Color.BLACK; fill.shader = radial(W * 0.8f, H * 0.3f, W * 0.5f, H * 0.7f, a(acc, 40)); c.drawRect(0f, 0f, W, H, fill); fill.shader = null
        path.reset(); path.moveTo(300f, 380f); path.quadTo(520f, 380f, 640f, 250f); path.quadTo(760f, 120f, 980f, 40f)
        stroke.shader = null; stroke.strokeCap = Paint.Cap.BUTT; stroke.strokeWidth = 70f; stroke.color = 0xFF123020.toInt(); c.drawPath(path, stroke)
        val pm = PathMeasure(path, false); val lit = Path()
        pm.getSegment(0f, pm.length * speedFrac(), lit, true)
        stroke.strokeWidth = 84f; stroke.color = a(acc, 80); stroke.maskFilter = blur10; c.drawPath(lit, stroke); stroke.maskFilter = null
        stroke.strokeWidth = 70f; stroke.color = acc; c.drawPath(lit, stroke)
        stroke.strokeWidth = 14f; stroke.color = a(Color.WHITE, 90); c.drawPath(lit, stroke)
        stroke.strokeWidth = 3f; stroke.color = 0xFF0B0C0E.toInt()
        for (i in 0..20) {
            val pos = FloatArray(2); val tan = FloatArray(2); pm.getPosTan(pm.length * i / 20f, pos, tan)
            c.drawLine(pos[0] - tan[1] * 35f, pos[1] + tan[0] * 35f, pos[0] - tan[1] * 15f, pos[1] + tan[0] * 15f, stroke)
        }

        plate(c, 14f, 12f, 314f, 380f, acc)
        lab(c, "Heading", 30f, 44f); t(c, heading(), 30f, 98f, 56f, acc)
        lab(c, "Next turn", 30f, 140f)
        t(c, v.cueDist ?: "—", 30f, 186f, 40f, INK); small(c, v.cue ?: "No route", 30f, 210f, maxW = 270f)
        lab(c, "Arrive", 30f, 250f); t(c, v.arrival ?: clock, 30f, 296f, 38f, INK)
        small(c, v.remaining?.let { "$it left" } ?: "${v.tripKm} km · ${v.tripMin} min", 30f, 322f, maxW = 270f)

        t(c, "${v.speed}", 1000f, 330f, 150f, speedInk(), Paint.Align.RIGHT, glow = acc)
        small(c, "km/h", 1000f, 360f, align = Paint.Align.RIGHT, size = 22f)
        small(c, listOfNotNull(v.range?.let { "Range $it km" }, v.temp.takeIf { it != "—" }).joinToString(" · "), 24f, 408f)
        small(c, "${volts()} · $clock", 1000f, 408f, align = Paint.Align.RIGHT)
        finish(c)
    }

    // ---- 05 Telemetry --------------------------------------------------------------------------

    private fun telemetry(c: Canvas, acc: Int) {
        base(c, 0xFF07090A.toInt(), 0xFF040506.toInt(), acc)
        val n = 40; val lit = (speedFrac() * n).toInt()
        for (i in 0 until n) {
            val x = 20f + i * 24.5f
            fill.color = if (i < lit) (if (i < 30) 0xFF3DA8FF.toInt() else RED) else 0xFF1C2430.toInt()
            rect.set(x, 16f, x + 20f, 32f); c.drawRect(rect, fill)
        }
        val gx = 150f; val gy = 220f
        dial(c, gx, gy, 104f, RED, 0xFF1A1C22.toInt())
        stroke.shader = null; stroke.strokeWidth = 2f; stroke.color = 0xFF2A2E35.toInt()
        c.drawCircle(gx, gy, 60f, stroke); c.drawLine(gx - 100f, gy, gx + 100f, gy, stroke); c.drawLine(gx, gy - 100f, gx, gy + 100f, stroke)
        val dy = gy - gForce() * 90f
        fill.color = a(RED, 150); fill.maskFilter = blur4; c.drawCircle(gx, dy, 13f, fill); fill.maskFilter = null
        fill.color = RED; c.drawCircle(gx, dy, 10f, fill)
        glass(c, gx, gy, 104f)
        lab(c, "g · speed change", 70f, 350f)

        plate(c, 240f, 62f, 390f, 136f, rad = 10f)
        t(c, "${v.speed}", 256f, 116f, 48f, speedInk()); small(c, "km/h", 330f, 116f)

        val lap = lapLine()
        plate(c, 380f, 52f, 840f, 228f, acc)
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 62f, 0f, 96f, lighten(acc), acc, Shader.TileMode.CLAMP)
        rect.set(400f, 62f, 820f, 96f); c.drawRoundRect(rect, 6f, 6f, fill); fill.shader = null
        text.typeface = num; text.textSize = 24f; text.color = 0xFF0B0C0E.toInt(); text.textAlign = Paint.Align.CENTER; text.clearShadowLayer()
        val pill = if (lap != null) "LAP ${lap.first.drop(1)} · BEST ${lap.third.substringBefore('|')}" else "TRIP ${v.tripKm} KM · MAX ${v.max}"
        c.drawText(pill, 610f, 88f, text)
        t(c, lap?.second ?: clock, 610f, 196f, 96f, INK, Paint.Align.CENTER)

        // Speed trace, last 90 s.
        val l = 420f; val r = 820f; val top = 250f; val bot = 380f
        stroke.strokeWidth = 1f; stroke.color = 0xFF1C2026.toInt()
        for (k in 0..3) c.drawLine(l, top + k * (bot - top) / 3, r, top + k * (bot - top) / 3, stroke)
        if (histN > 1) {
            path.reset()
            val start = hist.size - histN
            for (i in start until hist.size) {
                val x = l + (r - l) * (i - start) / (histN - 1).toFloat()
                val y = bot - (bot - top) * (hist[i] / MAX).coerceIn(0f, 1f)
                if (i == start) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeJoin = Paint.Join.ROUND
            stroke.strokeWidth = 14f; stroke.color = a(acc, 70); stroke.maskFilter = blur10; c.drawPath(path, stroke); stroke.maskFilter = null
            stroke.strokeWidth = 7f; stroke.color = acc; c.drawPath(path, stroke)
            fill.color = Color.WHITE; c.drawCircle(r, bot - (bot - top) * (hist[hist.size - 1] / MAX).coerceIn(0f, 1f), 8f, fill)
            stroke.strokeCap = Paint.Cap.BUTT
        }
        lab(c, "Speed · last 90 s", l, 404f)

        plate(c, 878f, 88f, 1004f, 372f)
        val up = (accel / 12f).coerceIn(0f, 1f); val down = (-accel / 15f).coerceIn(0f, 1f)
        vbar(c, 900f, 100f, 360f, up, 0xFF3BE36A.toInt(), 0xFF12301A.toInt())
        vbar(c, 950f, 100f, 360f, down, RED, 0xFF301414.toInt())
        small(c, "accel", 900f, 400f, size = 14f); small(c, "brake", 950f, 400f, size = 14f)
        finish(c)
    }

    private fun vbar(c: Canvas, l: Float, tp: Float, b: Float, frac: Float, on: Int, off: Int) {
        fill.shader = null; fill.color = off; rect.set(l, tp, l + 34f, b); c.drawRoundRect(rect, 4f, 4f, fill)
        val h = (b - tp) * frac.coerceIn(0f, 1f); if (h < 1f) return
        fill.color = Color.BLACK; fill.shader = LinearGradient(l, 0f, l + 34f, 0f, lighten(on), on, Shader.TileMode.CLAMP)
        rect.set(l, b - h, l + 34f, b); c.drawRoundRect(rect, 4f, 4f, fill); fill.shader = null
    }

    // ---- 06 Tri-sector -------------------------------------------------------------------------

    private fun tri(c: Canvas, acc: Int) {
        base(c, 0xFF1E0F04.toInt(), 0xFF0A0502.toInt(), acc)
        dial(c, 190f, 230f, 110f, acc, 0xFF2A1406.toInt())
        glossArc(c, 190f, 230f, 170f, 120f, 180f * speedFrac(), 22f, acc, 0xFF3A1E08.toInt(), 180f)
        nums(c, 190f, 230f, 135f, 120f, 300f, 40, 0xFFFFD2A8.toInt(), 120, 22f)
        t(c, "${v.speed}", 150f, 300f, 70f, if (v.over) RED else 0xFFFFE6CC.toInt(), glow = acc)
        small(c, "km/h", 150f, 324f)

        val cx = 512f; val cy = 215f; val r = 160f
        dial(c, cx, cy, r, acc, 0xFF3A1C06.toInt())
        stroke.shader = null; stroke.strokeWidth = 5f; stroke.color = 0xFFC26414.toInt(); c.drawCircle(cx, cy, r, stroke)
        ticks(c, cx, cy, 150f, 0f, 360f, 36, 12f, 0xFFE89A54.toInt(), null, 2f)
        for ((deg, l) in listOf(-90f to "N", 0f to "E", 90f to "S", 180f to "W")) {
            val (x, y) = pol(cx, cy, 118f, deg); t(c, l, x, y + 12f, 32f, 0xFFFFD2A8.toInt(), Paint.Align.CENTER)
        }
        val h = (v.heading ?: 0f) - 90f
        val (nx, ny) = pol(cx, cy, 120f, h); val (tx, ty) = pol(cx, cy, 65f, h + 180f)
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = 14f; stroke.color = a(acc, 90); stroke.maskFilter = blur4
        c.drawLine(cx, cy, nx, ny, stroke); stroke.maskFilter = null
        stroke.strokeWidth = 8f; stroke.color = acc; c.drawLine(cx, cy, nx, ny, stroke)
        stroke.color = 0xFF7A3B0A.toInt(); c.drawLine(cx, cy, tx, ty, stroke); stroke.strokeCap = Paint.Cap.BUTT
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx - 5f, cy - 5f, 18f, 0xFFFFE6CC.toInt(), 0xFF8A5A2A.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, 14f, fill); fill.shader = null
        t(c, v.heading?.let { "${heading()} ${it.toInt()}°" } ?: "—", cx, cy + 80f, 26f, 0xFFFFD2A8.toInt(), Paint.Align.CENTER)
        glass(c, cx, cy, r)

        plate(c, 720f, 52f, 1000f, 382f, acc)
        lab(c, "Altitude", 740f, 88f, 0xFFFFB070.toInt()); t(c, v.alt?.let { "$it m" } ?: "—", 740f, 132f, 42f, 0xFFFFE6CC.toInt())
        lab(c, "Climb", 740f, 172f, 0xFFFFB070.toInt()); t(c, v.ascent?.let { "↑ $it m" } ?: "—", 740f, 214f, 36f, 0xFFFFE6CC.toInt())
        lab(c, "Trip", 740f, 254f, 0xFFFFB070.toInt()); t(c, "${v.tripKm} km", 740f, 296f, 36f, 0xFFFFE6CC.toInt())
        small(c, "${v.tripMin} min · $clock", 740f, 352f, 0xFFFFD2A8.toInt())
        finish(c, 0xFF7A3B0A.toInt())
    }

    // ---- 07 Cyber ------------------------------------------------------------------------------

    private fun hexPanel(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        path.reset()
        path.moveTo(x + 18f, y); path.lineTo(x + w - 18f, y); path.lineTo(x + w, y + 18f); path.lineTo(x + w, y + h - 18f)
        path.lineTo(x + w - 18f, y + h); path.lineTo(x + 18f, y + h); path.lineTo(x, y + h - 18f); path.lineTo(x, y + 18f); path.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, y, 0f, y + h, 0xFF101C40.toInt(), 0xFF070D22.toInt(), Shader.TileMode.CLAMP); c.drawPath(path, fill); fill.shader = null
        stroke.shader = null; stroke.strokeWidth = 8f; stroke.color = a(col, 90); stroke.maskFilter = blur4; c.drawPath(path, stroke); stroke.maskFilter = null
        stroke.strokeWidth = 3f; stroke.color = col; c.drawPath(path, stroke)
    }

    private fun cyber(c: Canvas, acc: Int) {
        base(c, 0xFF0C1640.toInt(), 0xFF030510.toInt(), 0xFF3D8BFF.toInt())
        val cyan = 0xFF22E3F0.toInt(); val pink = 0xFFFF4FD8.toInt()
        hexPanel(c, 20f, 20f, 280f, 180f, cyan); hexPanel(c, 20f, 225f, 280f, 180f, cyan)
        hexPanel(c, 724f, 20f, 280f, 180f, pink); hexPanel(c, 724f, 225f, 280f, 180f, pink)
        lab(c, "Next turn", 40f, 56f, cyan); t(c, v.cueDist ?: heading(), 40f, 104f, 40f, INK); small(c, v.cue ?: (v.street ?: "No route"), 40f, 132f, maxW = 240f)
        lab(c, "Now playing", 40f, 262f, cyan); small(c, v.title ?: "—", 40f, 300f, INK, size = 22f, maxW = 240f); small(c, v.artist ?: "", 40f, 326f, maxW = 240f)
        lab(c, "Clock", 744f, 56f, pink); t(c, clock, 744f, 110f, 48f, INK); small(c, v.arrival?.let { "ETA $it" } ?: "${v.tripMin} min ride", 744f, 136f)
        lab(c, "Battery", 744f, 262f, pink); t(c, volts(), 744f, 314f, 44f, 0xFF4BE38A.toInt()); small(c, v.phone?.let { "Phone $it%" } ?: "", 744f, 340f)

        val cx = 512f; val cy = 212f; val r = 175f
        dial(c, cx, cy, r, acc, 0xFF14204A.toInt())
        stroke.shader = null; stroke.strokeWidth = 10f; stroke.color = a(0xFF3D8BFF.toInt(), 110); stroke.maskFilter = blur4
        c.drawCircle(cx, cy, r, stroke); stroke.maskFilter = null
        stroke.strokeWidth = 4f; stroke.color = 0xFF3D8BFF.toInt(); c.drawCircle(cx, cy, r, stroke)
        glossArc(c, cx, cy, 160f, 135f, 270f * speedFrac(), 10f, acc)
        // Pulse line: calm when slow, sharper with speed.
        path.reset()
        val amp = 6f + speedFrac() * 70f
        for (i in 0..40) {
            val x = 340f + i * 8.6f
            val y = cy + when (i) { 16 -> -amp; 17 -> amp * 0.7f; 18 -> -amp * 0.25f; else -> sin(i * 0.9f) * 6f }
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke.strokeWidth = 10f; stroke.color = a(0xFFFF3B5C.toInt(), 80); stroke.maskFilter = blur4; c.drawPath(path, stroke); stroke.maskFilter = null
        stroke.strokeWidth = 4f; stroke.color = 0xFFFF3B5C.toInt(); c.drawPath(path, stroke)
        t(c, "ZT368K", cx, 122f, 30f, cyan, Paint.Align.CENTER, glow = cyan)
        t(c, "${v.speed}", cx, 330f, 80f, speedInk(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx, 354f, align = Paint.Align.CENTER)
        glass(c, cx, cy, r)
        finish(c, 0xFF1E3A7A.toInt())
    }

    // ---- 08 Minimal ----------------------------------------------------------------------------

    private fun minimal(c: Canvas, acc: Int) {
        base(c, 0xFF0A0405.toInt(), 0xFF030202.toInt(), acc)
        fill.color = Color.BLACK; fill.shader = radial(W / 2, H * 0.8f, W * 0.5f, H * 0.7f, a(acc, 38)); c.drawRect(0f, 0f, W, H, fill); fill.shader = null
        val cx = 512f; val cy = 330f
        dial(c, cx, cy, 300f, acc, 0xFF2A080B.toInt())
        glossArc(c, cx, cy, 290f, 190f, 160f * speedFrac(), 34f, acc, 0xFF2A0E10.toInt(), 160f)
        ticks(c, cx, cy, 262f, 190f, 350f, 16, 14f, INK, 12)
        nums(c, cx, cy, 228f, 190f, 350f, 20, INK, 120, 22f)
        t(c, "${v.speed}", cx, 290f, 140f, speedInk(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx, 316f, align = Paint.Align.CENTER, size = 20f)
        glass(c, cx, cy, 300f)
        path.reset(); path.moveTo(420f, 425f); path.lineTo(460f, 370f); path.lineTo(564f, 370f); path.lineTo(604f, 425f); path.close()
        fill.color = 0xFF2A0E10.toInt(); c.drawPath(path, fill)
        stroke.strokeWidth = 3f; stroke.color = acc; c.drawPath(path, stroke)
        t(c, heading(), cx, 414f, 44f, acc, Paint.Align.CENTER)

        plate(c, 30f, 292f, 300f, 416f, acc)
        lab(c, "Air temp", 48f, 322f); t(c, v.temp, 48f, 366f, 40f, INK); small(c, v.rain ?: "", 48f, 396f, maxW = 240f)
        plate(c, 724f, 292f, 1004f, 416f, acc)
        lab(c, "Trip", 986f, 322f, align = Paint.Align.RIGHT); t(c, "${v.tripKm} km", 986f, 366f, 40f, INK, Paint.Align.RIGHT)
        small(c, "${v.tripMin} min · max ${v.max}", 986f, 396f, align = Paint.Align.RIGHT)
        // Battery: six cells from 11.5 V to 13.5 V.
        val cells = v.volts?.let { (((it - 11.5f) / 2f) * 6).toInt().coerceIn(0, 6) } ?: 0
        for (i in 0 until 6) { fill.color = if (i < cells) acc else 0xFF2A0E10.toInt(); rect.set(860f + i * 16f, 36f, 872f + i * 16f, 62f); c.drawRoundRect(rect, 2f, 2f, fill) }
        small(c, volts(), 1000f, 58f, align = Paint.Align.RIGHT)
        small(c, clock, 30f, 58f, INK, size = 22f)
        finish(c)
    }

    // ---- 09 Stealth ----------------------------------------------------------------------------

    private fun stealth(c: Canvas, acc: Int) {
        base(c, 0xFF0A2414.toInt(), 0xFF020403.toInt(), acc)
        val cx = 512f; val cy = 212f; val r = 180f
        dial(c, cx, cy, r, acc, 0xFF0C2A16.toInt())
        glossArc(c, cx, cy, 160f, 135f, 270f * speedFrac(), 18f, acc, 0xFF0F2A16.toInt(), 270f)
        ticks(c, cx, cy, 140f, 135f, 405f, 16, 12f, 0xFF9BF0B4.toInt(), null, 2f)
        nums(c, cx, cy, 108f, 135f, 405f, 40, 0xFFBFF7CF.toInt(), null, 22f)
        t(c, "${v.speed}", cx, cy + 30f, 88f, speedInk(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx, cy + 56f, align = Paint.Align.CENTER)
        needle(c, cx, cy, 177f, 135f + 270f * speedFrac(), acc)
        glass(c, cx, cy, r)

        lab(c, "Navigation", 50f, 70f, acc)
        t(c, v.cueDist?.let { "↱ $it" } ?: heading(), 60f, 350f, 30f, INK)
        t(c, heading(), 50f, 400f, 40f, acc)
        plate(c, 760f, 190f, 1010f, 370f, acc)
        lab(c, "Range", 780f, 224f, acc); t(c, v.range?.let { "$it km" } ?: "—", 780f, 266f, 40f, INK)
        lab(c, "Battery", 780f, 302f, acc); t(c, volts(), 780f, 342f, 34f, INK)
        small(c, clock, 1000f, 60f, INK, Paint.Align.RIGHT, 24f)
        small(c, "${v.tripKm} km · ${v.tripMin} min", 1000f, 404f, align = Paint.Align.RIGHT)
        finish(c, 0xFF1E5A2E.toInt())
        cueChip(c, 60f, 100f, 250f)
    }

    // ---- 10 Alert ------------------------------------------------------------------------------

    private fun alert(c: Canvas, acc: Int) {
        base(c, 0xFF0A0A06.toInt(), 0xFF060604.toInt(), acc)
        val cx = 512f; val cy = 200f; val r = 170f
        dial(c, cx, cy, r, acc, 0xFF24240C.toInt())
        glossArc(c, cx, cy, 155f, 150f, 240f * speedFrac(), 22f, acc, 0xFF2A2A10.toInt(), 240f)
        rect.set(cx - 155f, cy - 155f, cx + 155f, cy + 155f)
        stroke.strokeWidth = 22f; stroke.color = a(RED, 130); c.drawArc(rect, 330f, 60f, false, stroke)
        t(c, "${v.speed}", cx, cy + 34f, 100f, speedInk(), Paint.Align.CENTER, glow = acc)
        small(c, "km/h", cx, cy + 60f, align = Paint.Align.CENTER)
        needle(c, cx, cy, 167f, 150f + 240f * speedFrac(), acc)
        glass(c, cx, cy, r)

        fun block(l: Float, rr: Float) {
            plate(c, l - 4f, 14f, rr + 4f, 206f)
            fill.color = Color.BLACK; fill.shader = LinearGradient(0f, 20f, 0f, 200f, lighten(acc), acc, Shader.TileMode.CLAMP)
            rect.set(l, 20f, rr, 200f); c.drawRoundRect(rect, 6f, 6f, fill); fill.shader = null
        }
        val ink = 0xFF0B0C0E.toInt()
        block(20f, 300f)
        val rainy = v.rain != null
        text.clearShadowLayer()
        small(c, if (rainy) "⚠" else "☀", 40f, 66f, ink, size = 36f)
        text.typeface = num; text.textSize = 44f; text.color = ink; text.textAlign = Paint.Align.LEFT
        c.drawText(if (rainy) "RAIN" else v.temp, 40f, 130f, text)
        small(c, v.rain ?: "No rain forecast", 40f, 166f, ink, size = 17f, maxW = 250f)
        block(724f, 1004f)
        text.typeface = num; text.textSize = 48f; text.color = ink; text.textAlign = Paint.Align.RIGHT
        c.drawText(v.limit?.let { "LIMIT $it" } ?: "NO LIMIT", 990f, 80f, text)
        small(c, if (margin > 0) "alert at +$margin" else "speed alert off", 990f, 112f, ink, Paint.Align.RIGHT, 18f)
        small(c, if (v.limit == null) "no limit data here" else if (v.over) "SLOW DOWN" else "under the limit", 990f, 138f, ink, Paint.Align.RIGHT, 18f)

        for (i in 0 until 9) {
            val on = 8 - i < ((v.volts ?: 0f) - 11.5f) / 2f * 9
            fill.color = if (on) acc else 0xFF2A2A10.toInt(); rect.set(24f, 220f + i * 20f, 44f, 234f + i * 20f); c.drawRect(rect, fill)
        }
        plate(c, 54f, 222f, 314f, 402f)
        lab(c, "Battery", 74f, 254f); t(c, volts(), 74f, 296f, 36f, INK)
        lab(c, "Air", 74f, 330f); t(c, v.temp, 74f, 370f, 34f, INK)

        plate(c, 728f, 290f, 1008f, 396f)
        val left = v.remaining?.filter { it.isDigit() || it == '.' }?.toFloatOrNull()
        val done = v.tripKm.toFloatOrNull() ?: 0f
        lab(c, if (left != null) "Route progress" else "Trip", 744f, 322f)
        small(c, if (left != null) "${v.tripKm} / ${String.format(Locale.US, "%.1f", done + left)} km" else "${v.tripKm} km · $clock", 992f, 322f, align = Paint.Align.RIGHT)
        hbar(c, 744f, 352f, 992f, 16f, if (left != null && done + left > 0f) done / (done + left) else 0f, acc, 0xFF2A2A10.toInt())
        finish(c)
    }

    private fun speedInk() = if (v.over) RED else INK

    companion object {
        const val W = 1024f
        const val H = 425f
        const val MAX = 160
        private const val INK = 0xFFF2F4F8.toInt()
        private const val MUTE = 0xFFAEB4BF.toInt()
        private const val LABEL = 0xFFC9CED8.toInt()
        private const val RED = 0xFFFF3B30.toInt()
        private const val RED2 = 0xFFFF2D3A.toInt()
        private const val GREEN = 0xFF3BE36A.toInt()
        private const val ORANGE = 0xFFFF7A1A.toInt()
        private const val ORANGE2 = 0xFFFF8A1A.toInt()
        private const val YELLOW = 0xFFFFC93C.toInt()
        private const val YELLOW2 = 0xFFFFE14D.toInt()
        private const val PURPLE = 0xFF9B6BFF.toInt()
        private const val BLUE = 0xFF3D8BFF.toInt()

        private val roadHole = RectF(20f, 70f, 280f, 360f)
        private val stealthHole = RectF(50f, 90f, 260f, 310f)

        /** Map window for concept presets that show the live map, in design space. */
        fun hole(p: RideScreen.Preset): RectF? = when (p) {
            RideScreen.Preset.ROAD -> roadHole
            RideScreen.Preset.STEALTH -> stealthHole
            else -> null
        }
    }
}
