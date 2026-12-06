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

/**
 * Settings page navigation (full Settings screen only, not a single hub section): a sticky row of
 * section chips above the long Setup scroll, with the expert cards folded under "Advanced". The
 * dashboard and handlebar sections live on the Controls screen, so their chips open it. Only
 * shows/hides and scrolls the existing cards, so every setting keeps its wiring in [SetupActivity].
 */
object SetupNav {
    private class Section(val label: String, val cards: List<View>, val advanced: Boolean = false, val open: (() -> Unit)? = null) {
        val anchor: View? get() = cards.firstOrNull()
    }

    fun install(a: AppCompatActivity) {
        if (a.intent.getStringExtra(SettingsSection.EXTRA) != null) return // one hub section: nothing to navigate
        val scroll = a.findViewById<ScrollView>(R.id.setup_root) ?: return
        val col = scroll.getChildAt(0) as? LinearLayout ?: return
        fun cards(vararg ids: Int) = ids.toList().mapNotNull { a.findViewById<View>(it) }
        fun controls(sec: SettingsSection) = {
            a.startActivity(android.content.Intent(a, ControlsActivity::class.java).putExtra(SettingsSection.EXTRA, sec.key))
        }
        val adv = cards(
            R.id.card_adv_profile, R.id.card_adv_layout, R.id.card_adv_res, R.id.card_adv_touch,
            R.id.card_adv_transport, R.id.card_adv_recovery, R.id.card_adv_clocklab, R.id.card_adv_diag, R.id.card_adv_bikes,
        )
        if (adv.isEmpty()) return
        val sections = listOf(
            Section(a.getString(R.string.setupnav_start), cards(R.id.card_start, R.id.card_connection, R.id.card_resume)),
            Section(a.getString(R.string.setupnav_screen), cards(R.id.card_display, R.id.card_theme, R.id.card_power)),
            Section(a.getString(R.string.setupnav_riding), cards(R.id.card_route)),
            Section(a.getString(R.string.settings_sec_dashboard), emptyList(), open = controls(SettingsSection.DASHBOARD)),
            Section(a.getString(R.string.setupnav_buttons), emptyList(), open = controls(SettingsSection.HANDLEBAR)),
            Section(a.getString(R.string.settings_sec_watch), cards(R.id.card_watch)),
            Section(a.getString(R.string.settings_sec_privacy), cards(R.id.card_privacy)),
            Section(a.getString(R.string.setupnav_advanced), adv, advanced = true),
        )
        val dp = a.resources.displayMetrics.density
        val advToggle = advancedToggle(a, dp)
        col.addView(advToggle, col.indexOfChild(adv.first()))
        var advOpen = false
        fun setAdvanced(open: Boolean) {
            advOpen = open
            adv.forEach { it.visibility = if (open) View.VISIBLE else View.GONE }
            a.findViewById<View>(R.id.adv_notice)?.visibility = if (open) View.VISIBLE else View.GONE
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
        val chips = sections.filter { it.open != null || it.anchor != null }.map { it to chip(a, it.label + if (it.open != null) " ›" else "", dp) }
        chips.forEach { (s, c) ->
            row.addView(c)
            c.setOnClickListener {
                s.open?.let { go -> go(); return@setOnClickListener }
                if (s.advanced && !advOpen) setAdvanced(true)
                val target = if (s.advanced) advToggle else s.anchor ?: return@setOnClickListener
                scroll.post { scroll.smoothScrollTo(0, (target.top - 8 * dp).toInt().coerceAtLeast(0)) }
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
        val inPage = chips.filter { it.first.open == null }
        fun highlight() {
            val y = scroll.scrollY + (48 * dp).toInt()
            val cur = inPage.lastOrNull { (s, _) ->
                val t = if (s.advanced) advToggle else s.anchor
                t != null && t.visibility == View.VISIBLE && t.top <= y
            } ?: inPage.first()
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
