// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of OpenCfMoto / ZTDash. Free software under the GNU AGPL v3 or later; see LICENSE and NOTICE.
package dev.zanderp.opencfmoto

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.card.MaterialCardView

/**
 * Settings page navigation: a sticky row of section chips above the long Setup scroll, the
 * everyday sections first, and the expert ones (bike profile, clock lab, Wi‑Fi & logs, supported
 * bikes) folded under "Advanced". Only re-arranges the existing cards, so every setting keeps its
 * own wiring in [SetupActivity]. The "Getting started" steps stay first.
 */
object SetupNav {
    private data class Section(val label: String, val card: View, val advanced: Boolean = false)

    fun install(a: AppCompatActivity) {
        val scroll = a.findViewById<ScrollView>(R.id.setup_root) ?: return
        val col = scroll.getChildAt(0) as? LinearLayout ?: return
        val cards = (0 until col.childCount).map { col.getChildAt(it) }.filterIsInstance<MaterialCardView>()
        if (cards.size != 11) return // layout changed — leave the page as it is
        val firstIdx = col.indexOfChild(cards[0])
        // XML order: start, screen, battery, profile, handlebar, bluetooth, startup, clock, extras, wifi, bikes
        val start = cards[0]; val screen = cards[1]; val battery = cards[2]; val profile = cards[3]
        val handlebar = cards[4]; val bt = cards[5]; val startup = cards[6]; val clock = cards[7]
        val extras = cards[8]; val wifi = cards[9]; val bikes = cards[10]
        val sections = listOf(
            Section(a.getString(R.string.setupnav_start), start),
            Section(a.getString(R.string.setupnav_screen), screen),
            Section(a.getString(R.string.setupnav_riding), extras),
            Section(a.getString(R.string.setupnav_buttons), handlebar),
            Section(a.getString(R.string.setupnav_bluetooth), bt),
            Section(a.getString(R.string.setupnav_startup), startup),
            Section(a.getString(R.string.setupnav_battery), battery),
            Section(a.getString(R.string.setupnav_bike), profile, advanced = true),
            Section(a.getString(R.string.setupnav_clock), clock, advanced = true),
            Section(a.getString(R.string.setupnav_logs), wifi, advanced = true),
            Section(a.getString(R.string.setupnav_bikes), bikes, advanced = true),
        )
        cards.forEach { col.removeView(it) }
        val dp = a.resources.displayMetrics.density
        val advToggle = advancedToggle(a, dp)
        var at = firstIdx
        sections.forEach { s ->
            if (s.advanced && advToggle.parent == null) col.addView(advToggle, at++)
            col.addView(s.card, at++)
            if (s.advanced) s.card.visibility = View.GONE
        }
        var advOpen = false
        fun setAdvanced(open: Boolean) {
            advOpen = open
            sections.filter { it.advanced }.forEach { it.card.visibility = if (open) View.VISIBLE else View.GONE }
            advToggle.text = a.getString(if (open) R.string.setupnav_adv_hide else R.string.setupnav_adv_show)
        }
        advToggle.setOnClickListener { setAdvanced(!advOpen) }
        setAdvanced(false)

        // Sticky chip bar above the scroll.
        val parent = scroll.parent as ViewGroup
        val idx = parent.indexOfChild(scroll)
        parent.removeView(scroll)
        val wrapper = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(a, R.color.bg))
        }
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
        }
        val bar = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        val chips = sections.filter { !it.advanced }.map { it to chip(a, it.label, dp) } +
            listOf(Section(a.getString(R.string.setupnav_advanced), advToggle, advanced = true) to chip(a, a.getString(R.string.setupnav_advanced), dp))
        chips.forEach { (s, c) ->
            row.addView(c)
            c.setOnClickListener {
                if (s.advanced && !advOpen) setAdvanced(true)
                scroll.post { scroll.smoothScrollTo(0, (s.card.top - 8 * dp).toInt().coerceAtLeast(0)) }
            }
        }
        wrapper.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wrapper.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        parent.addView(wrapper, idx, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Status bar inset now belongs to the chip bar; the scroll keeps the bottom inset.
        ViewCompat.setOnApplyWindowInsetsListener(wrapper) { v, insets ->
            v.setPadding(0, insets.getInsets(SafeInsets.BARS).top, 0, 0); insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            v.setPadding(v.paddingLeft, 0, v.paddingRight, insets.getInsets(SafeInsets.BARS).bottom); insets
        }
        ViewCompat.requestApplyInsets(wrapper)

        // Highlight the chip for the section in view.
        fun highlight() {
            val y = scroll.scrollY + (48 * dp).toInt()
            val cur = chips.lastOrNull { (s, _) -> s.card.visibility == View.VISIBLE && s.card.top <= y }
                ?: chips.first()
            chips.forEach { (s, c) -> style(a, c, s === cur.first) }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> highlight() }
        scroll.post { highlight() }
    }

    private fun chip(a: AppCompatActivity, label: String, dp: Float) = TextView(a).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = (8 * dp).toInt() }
        style(a, this, false)
    }

    private fun style(a: AppCompatActivity, c: TextView, on: Boolean) {
        val dp = a.resources.displayMetrics.density
        c.background = GradientDrawable().apply {
            cornerRadius = 18 * dp
            setColor(ContextCompat.getColor(a, if (on) R.color.brand_gold else R.color.surface_high))
            if (!on) setStroke((1 * dp).toInt(), ContextCompat.getColor(a, R.color.outline))
        }
        c.setTextColor(ContextCompat.getColor(a, if (on) R.color.on_brand else R.color.text_primary))
        c.setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
    }

    private fun advancedToggle(a: AppCompatActivity, dp: Float) = TextView(a).apply {
        textSize = 15f
        setTextColor(ContextCompat.getColor(a, R.color.text_primary))
        setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp
            setColor(ContextCompat.getColor(a, R.color.surface))
            setStroke((1 * dp).toInt(), ContextCompat.getColor(a, R.color.outline))
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = (12 * dp).toInt() }
    }
}
