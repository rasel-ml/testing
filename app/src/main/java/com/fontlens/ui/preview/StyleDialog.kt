package com.fontlens.ui.preview

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fontlens.R
import com.fontlens.utils.ThemeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tabbed style dialogs for the preview screen.
 *  - Background: Solid | Gradient | Texture (the texture grid ends with a "+" that opens the image picker)
 *  - Font colour: Solid | Gradient
 * The solid tab embeds the existing [ColorPickerDialog] content unchanged.
 */
object StyleDialog {

    private val PALETTE = longArrayOf(
        0xFFF44336, 0xFFFF5722, 0xFFFF9800, 0xFFFFC107, 0xFFFFEB3B, 0xFFCDDC39,
        0xFF8BC34A, 0xFF4CAF50, 0xFF009688, 0xFF00BCD4, 0xFF03A9F4, 0xFF2196F3,
        0xFF3F51B5, 0xFF673AB7, 0xFF9C27B0, 0xFFE91E63, 0xFF795548, 0xFF607D8B,
        0xFFFFFFFF, 0xFFBDBDBD, 0xFF424242, 0xFF000000
    ).map { it.toInt() }

    fun showBackground(
        ctx: Context, scope: CoroutineScope, initialColor: Int, initialGradient: GradientSpec?, selectedTexture: String?,
        onSolid: (Int) -> Unit, onGradient: (GradientSpec) -> Unit, onTexture: (String) -> Unit, onCustomImage: () -> Unit
    ) = show(
        ctx, scope, ctx.getString(R.string.background), initialColor, initialGradient, true, selectedTexture,
        onSolid, onGradient, onTexture, onCustomImage
    )

    fun showFontColor(
        ctx: Context, initialColor: Int, initialGradient: GradientSpec?,
        onSolid: (Int) -> Unit, onGradient: (GradientSpec) -> Unit
    ) = show(
        ctx, null, ctx.getString(R.string.font_color), initialColor, initialGradient, false, null,
        onSolid, onGradient, {}, {}
    )

    private fun show(
        ctx: Context, scope: CoroutineScope?, title: String, initialColor: Int, initialGradient: GradientSpec?,
        withTexture: Boolean, selectedTexture: String?,
        onSolid: (Int) -> Unit, onGradient: (GradientSpec) -> Unit, onTexture: (String) -> Unit, onCustomImage: () -> Unit
    ) {
        val dp = ctx.resources.displayMetrics.density
        val p = ThemeManager.activePalette
        fun px(v: Int) = (v * dp).toInt()

        val solid = ColorPickerDialog.createContent(ctx, initialColor)
        val gradient = GradientPane(ctx, initialGradient)
        var dialogRef: AlertDialog? = null
        val texture: View? = if (withTexture) texturePane(ctx, scope!!, selectedTexture, { name ->
            onTexture(name); dialogRef?.dismiss()
        }, { onCustomImage(); dialogRef?.dismiss() }) else null

        val body = FrameLayout(ctx)
        val panes = buildList {
            add(ctx.getString(R.string.tab_solid) to solid.view)
            add(ctx.getString(R.string.tab_gradient) to gradient.view)
            if (texture != null) add(ctx.getString(R.string.tab_texture) to texture)
        }
        panes.forEach { body.addView(it.second, FrameLayout.LayoutParams(-1, -2)) }

        val tabRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16), px(8), px(16), px(4)) }
        val tabViews = panes.map { (label, _) ->
            TextView(ctx).apply {
                text = label; gravity = Gravity.CENTER; textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, px(36), 1f).apply { marginEnd = px(6) }
                isClickable = true; isFocusable = true
            }.also { tabRow.addView(it) }
        }
        var current = 0
        fun select(i: Int) {
            current = i
            panes.forEachIndexed { idx, pane -> pane.second.visibility = if (idx == i) View.VISIBLE else View.GONE }
            tabViews.forEachIndexed { idx, tv ->
                val on = idx == i
                tv.setBackgroundResource(if (on) R.drawable.bg_style_btn_active else R.drawable.bg_style_btn)
                tv.setTextColor(if (on) p.accent else p.textMuted)
            }
            // the texture tab applies on tap, so it has no Apply button
            dialogRef?.getButton(AlertDialog.BUTTON_POSITIVE)?.visibility =
                if (texture != null && i == panes.lastIndex) View.GONE else View.VISIBLE
        }
        tabViews.forEachIndexed { i, tv -> tv.setOnClickListener { select(i) } }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabRow)
            addView(android.widget.ScrollView(ctx).apply { addView(body) }, LinearLayout.LayoutParams(-1, -2))
        }

        val dialog = AlertDialog.Builder(ctx)
            .setTitle(title).setView(root)
            .setPositiveButton(R.string.apply, null)   // overridden below so invalid input keeps the dialog open
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialogRef = dialog
        dialog.setOnShowListener {
            select(current)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (current == 0) { onSolid(solid.color()); dialog.dismiss() }
                else {
                    val spec = gradient.spec()
                    if (spec == null) Toast.makeText(ctx, R.string.gradient_need_two, Toast.LENGTH_SHORT).show()
                    else { onGradient(spec); dialog.dismiss() }
                }
            }
        }
        select(0)
        dialog.show()
    }

    /** Fixed-size cells wrapped into rows by available width; the block of cells is centred horizontally. */
    private class ChipGrid(ctx: Context, private val cell: Int) : ViewGroup(ctx) {
        private var cols = 1

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val avail = View.MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
            cols = (avail / cell).coerceAtLeast(1)
            val n = childCount
            val cellSpec = View.MeasureSpec.makeMeasureSpec(cell, View.MeasureSpec.EXACTLY)
            for (i in 0 until n) getChildAt(i).measure(cellSpec, cellSpec)
            val rows = (n + cols - 1) / cols
            val wanted = minOf(cols, n).coerceAtLeast(1) * cell + paddingLeft + paddingRight
            setMeasuredDimension(resolveSize(wanted, widthSpec), rows * cell + paddingTop + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val n = childCount
            val used = minOf(cols, n) * cell
            val left = paddingLeft + ((r - l) - paddingLeft - paddingRight - used) / 2
            for (i in 0 until n) {
                val x = left + (i % cols) * cell
                val y = paddingTop + (i / cols) * cell
                getChildAt(i).layout(x, y, x + cell, y + cell)
            }
        }
    }

    // ── gradient tab ────────────────────────────────────────────────────────

    private class GradientPane(val ctx: Context, initial: GradientSpec?) {
        private val dp = ctx.resources.displayMetrics.density
        private val p = ThemeManager.activePalette
        private fun px(v: Int) = (v * dp).toInt()

        private val colors = mutableListOf<Int>()         // chip colours (palette + custom ones)
        private val selected = mutableListOf<Int>()       // selection order = gradient order
        private var type = initial?.type ?: GradientType.LINEAR
        /** Chips flow into as many columns as fit the width the dialog really offers, centred, never clipped. */
        private val grid = ChipGrid(ctx, (50 * ctx.resources.displayMetrics.density).toInt())
        private val strip = View(ctx)
        private val typeViews = mutableMapOf<GradientType, TextView>()

        val view = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(8)) }

        init {
            colors += PALETTE
            initial?.colors?.forEach { c -> if (c !in colors) colors.add(0, c); selected += c }
            view.addView(TextView(ctx).apply { setText(R.string.gradient_hint); textSize = 12f; setTextColor(p.textMuted) })
            view.addView(strip, LinearLayout.LayoutParams(-1, px(36)).apply { topMargin = px(8); bottomMargin = px(8) })
            view.addView(grid, LinearLayout.LayoutParams(-1, -2))
            view.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    GradientType.values().forEach { t ->
                        val tv = TextView(ctx).apply {
                            setText(t.label); textSize = 13f; gravity = Gravity.CENTER
                            setPadding(px(14), 0, px(14), 0)
                            isClickable = true; isFocusable = true
                            setOnClickListener { type = t; refresh() }
                        }
                        typeViews[t] = tv
                        addView(tv, LinearLayout.LayoutParams(-2, px(36)).apply { marginEnd = px(6) })
                    }
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            refresh()
        }

        /** The chosen gradient, or null when fewer than two colours are selected. */
        fun spec() = if (selected.size >= 2) GradientSpec(selected.toIntArray(), type) else null

        private fun chip(color: Int?, on: Boolean): View = FrameLayout(ctx).apply {
            val size = px(38)
            val dot = TextView(ctx).apply {
                gravity = Gravity.CENTER; textSize = 16f
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (color != null) setColor(color) else setColor(Color.TRANSPARENT)
                    setStroke(if (on) px(3) else px(1), if (on) p.accent else p.textMuted)
                }
                if (color == null) { text = "+"; setTextColor(p.textMuted); textSize = 20f }
                else if (on) {
                    text = (selected.indexOf(color) + 1).toString()
                    setTextColor(if (Color.luminance(color) > 0.5f) Color.BLACK else Color.WHITE)
                    textSize = 13f
                }
            }
            addView(dot, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }

        private fun refresh() {
            grid.removeAllViews()
            colors.forEach { c ->
                grid.addView(chip(c, c in selected).apply {
                    setOnClickListener { if (c in selected) selected.remove(c) else selected.add(c); refresh() }
                })
            }
            grid.addView(chip(null, false).apply {
                contentDescription = ctx.getString(R.string.add_custom_color)
                setOnClickListener {
                    ColorPickerDialog.show(ctx, ctx.getString(R.string.add_custom_color), Color.WHITE) { c ->
                        if (c !in colors) colors.add(c)
                        if (c !in selected) selected.add(c)
                        refresh()
                    }
                }
            })
            typeViews.forEach { (t, tv) ->
                val on = t == type
                tv.setBackgroundResource(if (on) R.drawable.bg_style_btn_active else R.drawable.bg_style_btn)
                tv.setTextColor(if (on) p.accent else p.textMuted)
            }
            // live preview strip (needs ≥ 2 colours; one colour shows flat)
            val s = spec()
            strip.background = when {
                s != null -> s.drawable()
                selected.size == 1 -> android.graphics.drawable.ColorDrawable(selected[0])
                else -> GradientDrawable().apply { setStroke(px(1), p.textMuted) }
            }
        }
    }

    // ── texture tab ─────────────────────────────────────────────────────────

    private class SquareImageView(ctx: Context) : androidx.appcompat.widget.AppCompatImageView(ctx) {
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
    }

    private fun texturePane(
        ctx: Context, scope: CoroutineScope, selected: String?, onPick: (String) -> Unit, onCustom: () -> Unit
    ): View {
        val dp = ctx.resources.displayMetrics.density
        val p = ThemeManager.activePalette
        val names = TextureStore.list(ctx)
        val appCtx = ctx.applicationContext
        val cellMin = (96 * dp).toInt()

        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = names.size + 1
            override fun getItemViewType(position: Int) = if (position == names.size) 1 else 0
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val m = (4 * dp).toInt()
                val iv = SquareImageView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(m, m, m, m) }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    isClickable = true; isFocusable = true
                }
                return object : RecyclerView.ViewHolder(iv) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val iv = holder.itemView as ImageView
                iv.setImageDrawable(null); iv.tag = position
                if (position == names.size) {                       // custom image
                    iv.scaleType = ImageView.ScaleType.CENTER
                    iv.setImageResource(R.drawable.ic_add_image)
                    iv.imageTintList = ColorStateList.valueOf(p.textMuted)
                    iv.contentDescription = ctx.getString(R.string.texture_custom_image)
                    iv.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke((1.5f * dp).toInt(), p.textMuted)
                    }
                    iv.clipToOutline = true
                    iv.setOnClickListener { onCustom() }
                    return
                }
                val name = names[position]
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.imageTintList = null
                iv.contentDescription = TextureStore.label(name)
                iv.background = GradientDrawable().apply {
                    cornerRadius = 8 * dp; setColor(p.bgPrimary)
                    setStroke(if (name == selected) (3 * dp).toInt() else (1 * dp).toInt(), if (name == selected) p.accent else p.textMuted)
                }
                iv.setOnClickListener { onPick(name) }
                scope.launch {
                    val bmp = withContext(Dispatchers.IO) { TextureStore.thumb(appCtx, name) }
                    if (iv.tag == position && bmp != null) iv.setImageBitmap(bmp)
                }
            }
        }

        val lm = GridLayoutManager(ctx, 3)
        return RecyclerView(ctx).apply {
            layoutManager = lm
            this.adapter = adapter
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(-1, (340 * dp).toInt())
            // responsive: as many columns as fit the measured width
            addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
                val usable = (r - l) - v.paddingLeft - v.paddingRight
                val span = (usable / cellMin).coerceAtLeast(1)
                if (lm.spanCount != span) lm.spanCount = span
            }
        }
    }
}
