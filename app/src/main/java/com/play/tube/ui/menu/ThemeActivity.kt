package com.play.tube.ui.menu

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.play.tube.R
import com.play.tube.databinding.ActivitySettingsPageBinding
import com.play.tube.util.AccentPalette
import com.play.tube.util.AppPrefs
import com.play.tube.util.Haptics
import com.play.tube.util.Themes

/**
 * Settings › Theme: appearance mode cards, a live preview, the preset color
 * palette and the user's own colors (made in a HSV picker sheet). The only
 * colorful screen of the settings: everything else stays monochrome.
 */
class ThemeActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsPageBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsPageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.title.text = "Tema"
        binding.backButton.setOnClickListener { finish() }
        render()
    }

    override fun onResume() {
        super.onResume()
        Themes.recreateIfNeeded(this)
    }

    private val accent get() = Themes.accentInt()
    private val onSurface get() = getColor(R.color.on_surface)
    private val variant get() = getColor(R.color.on_surface_variant)

    private fun render() {
        val c = binding.content
        c.removeAllViews()
        c.addView(text("Uygulamanın görünümü ve vurgu rengi.", 13f, variant).also {
            it.setPadding(dp(6), 0, dp(6), 0)
        })

        // --- mode cards ---
        c.addView(caption("Görünüm modu"))
        val modes = listOf(
            Triple(AppPrefs.THEME_DARK, "Koyu", MiniTheme.DARK),
            Triple(AppPrefs.THEME_LIGHT, "Açık", MiniTheme.LIGHT),
            Triple(AppPrefs.THEME_PITCH_BLACK, "Simsiyah", MiniTheme.BLACK),
            Triple(AppPrefs.THEME_AUTO, "Sistem", MiniTheme.AUTO)
        )
        val modeRow = LinearLayout(this).apply { setPadding(dp(10), dp(10), dp(10), dp(10)) }
        modes.forEach { (key, label, kind) ->
            val selected = AppPrefs.theme == key
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(6), dp(6), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Themes.elevatedColor(this@ThemeActivity))
                    setStroke(dp(if (selected) 2 else 1), if (selected) accent else getColor(R.color.glass_stroke))
                }
                addView(MiniThemeView(this@ThemeActivity, kind, accent),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
                addView(text(label, 12f, if (selected) onSurface else variant, bold = true).also {
                    it.setPadding(0, dp(7), 0, 0)
                })
                setOnClickListener {
                    Haptics.soft(it)
                    if (AppPrefs.theme != key) Themes.setTheme(key, this@ThemeActivity)
                }
            }
            modeRow.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also {
                it.marginStart = dp(3); it.marginEnd = dp(3)
            })
        }
        c.addView(card(modeRow))

        // --- live preview ---
        c.addView(caption("Canlı önizleme"))
        c.addView(card(previewBlock()))

        // --- palette ---
        c.addView(caption("Renk kartelası"))
        val pal = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14)) }
        pal.addView(labelRow("Hazır renkler", Themes.hexOf(accent)))
        pal.addView(swatchGrid(AccentPalette.PRESETS.map { it.second }, addButton = false))
        val mine = AppPrefs.customAccents
        pal.addView(labelRow("Kendi renklerim", "${mine.size} renk").also {
            (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(16)
        })
        pal.addView(swatchGrid(mine, addButton = true))
        pal.addView(text("Rengi silmek için üzerine basılı tutun.", 11.5f, variant).also { it.setPadding(dp(2), dp(10), 0, 0) })
        c.addView(card(pal))
    }

    // ----- building blocks -----

    private fun previewBlock(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
                elevation = dp(4).toFloat()
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_ln_play)
                    setColorFilter(onAccent(accent))
                }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(text("Örnek video", 14.5f, onSurface, bold = true))
                addView(text("DarknesTube · 2:41 / 4:38", 12f, variant))
            })
        })
        addView(LinearLayout(context).apply {
            background = round(getColor(R.color.glass_stroke), 4)
            addView(View(context).apply { background = round(accent, 4) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f))
            addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).also { it.topMargin = dp(14) })
        addView(LinearLayout(context).apply {
            listOf("Tümü", "Aksiyon", "Animasyon").forEachIndexed { i, s ->
                addView(text(s, 12f, if (i == 0) onAccent(accent) else variant, bold = true).apply {
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    background = round(if (i == 0) accent else Themes.elevatedColor(context), 99)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.marginEnd = dp(6) })
            }
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(androidx.appcompat.widget.SwitchCompat(context).apply {
                isChecked = true
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                trackTintList = ColorStateList.valueOf(accent)
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(14) })
    }

    private fun swatchGrid(colors: List<String>, addButton: Boolean): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = colors.map { it as String? }.toMutableList()
        if (addButton) cells.add(null)
        cells.chunked(COLS).forEach { rowItems ->
            val row = LinearLayout(this)
            for (i in 0 until COLS) {
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also {
                    it.marginStart = dp(5); it.marginEnd = dp(5)
                }
                if (i >= rowItems.size) { row.addView(View(this), lp); continue }
                val hex = rowItems[i]
                val v = if (hex == null) SwatchView(this, 0, selected = false, add = true).apply {
                    setOnClickListener { Haptics.soft(it); openPicker() }
                } else {
                    val col = Themes.parseHex(hex) ?: continue
                    SwatchView(this, col, selected = AppPrefs.accent.equals(hex, true)).apply {
                        contentDescription = hex
                        setOnClickListener { Haptics.soft(it); applyAccent(hex) }
                        if (addButton) setOnLongClickListener { confirmDelete(hex); true }
                    }
                }
                row.addView(v, lp)
            }
            wrap.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(10) })
        }
        return wrap
    }

    private fun applyAccent(hex: String) {
        if (AppPrefs.accent.equals(hex, true)) return
        Themes.setAccent(hex.uppercase(), this)
    }

    private fun confirmDelete(hex: String) {
        com.play.tube.ui.common.PremiumDialog(this)
            .setTitle("Rengi sil")
            .setMessage("$hex kendi renklerinizden silinsin mi?")
            .setPositiveButton("Sil") { _, _ ->
                AppPrefs.customAccents = AppPrefs.customAccents.filterNot { it.equals(hex, true) }
                if (AppPrefs.accent.equals(hex, true)) Themes.setAccent("#E02424", this) else render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- custom color picker sheet -----

    private fun openPicker() {
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(26))
        }
        root.addView(View(this).apply { background = round(getColor(R.color.glass_stroke), 9) },
            LinearLayout.LayoutParams(dp(40), dp(5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = dp(14) })
        root.addView(text("Renk oluştur", 19f, onSurface, bold = true))

        val sv = SvView(this)
        val hue = HueView(this)
        val preview = View(this)
        val hexField = EditText(this).apply {
            setTextColor(onSurface)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            isAllCaps = true
            filters = arrayOf(InputFilter.LengthFilter(7), InputFilter.AllCaps())
            background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat(); setColor(Themes.elevatedColor(context))
                setStroke(dp(1), getColor(R.color.glass_stroke))
            }
            setPadding(dp(14), 0, dp(14), 0)
            isSingleLine = true
        }
        val hint = text("", 11.5f, variant)
        val harmony = LinearLayout(this)
        val save = text("Kaydet ve uygula", 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
        }
        var editing = false

        fun current() = Color.HSVToColor(hsv)
        lateinit var refresh: () -> Unit
        refresh = {
            val col = current()
            sv.set(hsv[0], hsv[1], hsv[2]); hue.set(hsv[0])
            preview.background = round(col, 15)
            if (!editing) { editing = true; hexField.setText(Themes.hexOf(col)); hexField.setSelection(hexField.text.length); editing = false }
            save.background = round(col, 16); save.setTextColor(onAccent(col))
            val l = luminance(col)
            hint.text = when {
                l < 0.03 -> "⚠ Çok koyu · koyu temada zor görünür"
                l > 0.75 -> "⚠ Çok açık · üzerindeki yazı okunmaz"
                else -> "Önerilen tonlar · dokununca seçilir"
            }
            hint.setTextColor(if (l < 0.03 || l > 0.75) 0xFFF5A524.toInt() else variant)
            harmony.removeAllViews()
            listOf(floatArrayOf(0f, .55f, 1f), floatArrayOf(0f, .75f, .95f), floatArrayOf(0f, hsv[1], hsv[2]),
                floatArrayOf(30f, hsv[1], hsv[2]), floatArrayOf(-30f, hsv[1], hsv[2]), floatArrayOf(180f, hsv[1], hsv[2])
            ).forEach { d ->
                val h = floatArrayOf((hsv[0] + d[0] + 360f) % 360f, d[1], d[2])
                val hc = Color.HSVToColor(h)
                harmony.addView(View(this).apply {
                    background = round(hc, 10)
                    setOnClickListener { hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]; refresh() }
                }, LinearLayout.LayoutParams(0, dp(30), 1f).also { it.marginEnd = dp(8) })
            }
        }
        sv.onChange = { s, v -> hsv[1] = s; hsv[2] = v; refresh() }
        hue.onChange = { h -> hsv[0] = h; refresh() }
        hexField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (editing) return
                val t = s.toString().let { if (it.startsWith("#")) it else "#$it" }
                Themes.parseHex(t)?.let { Color.colorToHSV(it, hsv); editing = true; refresh(); editing = false }
            }
        })

        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)).also { it.topMargin = dp(14) })
        root.addView(hue, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).also { it.topMargin = dp(14) })
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(preview, LinearLayout.LayoutParams(dp(50), dp(50)))
            addView(hexField, LinearLayout.LayoutParams(0, dp(50), 1f).also { it.marginStart = dp(10) })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(16) })
        root.addView(hint.also { it.setPadding(dp(2), dp(10), 0, dp(8)) })
        root.addView(harmony, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(LinearLayout(this).apply {
            addView(text("Vazgeç", 15f, onSurface, bold = true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat(); setColor(Themes.elevatedColor(context)); setStroke(dp(1), getColor(R.color.glass_stroke))
                }
                setOnClickListener { sheet.dismiss() }
            }, LinearLayout.LayoutParams(0, dp(52), 1f).also { it.marginEnd = dp(10) })
            addView(save.apply {
                setOnClickListener {
                    val hex = Themes.hexOf(current())
                    AppPrefs.customAccents = AppPrefs.customAccents + hex
                    sheet.dismiss()
                    Themes.setAccent(hex, this@ThemeActivity)
                }
            }, LinearLayout.LayoutParams(0, dp(52), 1f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(18) })

        refresh()
        sheet.setContentView(root)
        sheet.behavior.isDraggable = false
        sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    // ----- small helpers -----

    private fun card(child: View): View = FrameLayout(this).apply {
        setBackgroundResource(R.drawable.bg_glass_card)
        clipToOutline = true
        addView(child)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(8) }
    }

    private fun caption(s: String) = text(s.uppercase(), 12f, variant, bold = true).apply {
        letterSpacing = 0.12f
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
            it.topMargin = dp(22); it.marginStart = dp(8)
        }
    }

    private fun labelRow(title: String, value: String) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(text(title, 14f, onSurface, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(text(value, 12f, variant).apply { typeface = Typeface.MONOSPACE })
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun round(color: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat(); setColor(color)
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    // ----- custom views -----

    enum class MiniTheme { DARK, LIGHT, BLACK, AUTO }

    /** A tiny drawing of a screen in the given mode. */
    private class MiniThemeView(ctx: Context, val kind: MiniTheme, val accent: Int) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = ctx.resources.displayMetrics.density
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val r = 9 * d
            fun screen(left: Float, right: Float, bg: Int, bar: Int, bar2: Int) {
                c.save(); c.clipRect(left, 0f, right, h)
                p.color = bg; c.drawRoundRect(RectF(0f, 0f, w, h), r, r, p)
                p.color = bar; c.drawRoundRect(RectF(6 * d, 7 * d, w * 0.7f, 13 * d), 3 * d, 3 * d, p)
                p.color = bar2; c.drawRoundRect(RectF(6 * d, 17 * d, w - 6 * d, 23 * d), 3 * d, 3 * d, p)
                p.color = accent; c.drawRoundRect(RectF(6 * d, h - 15 * d, w - 6 * d, h - 6 * d), 4.5f * d, 4.5f * d, p)
                c.restore()
            }
            val dark = { l: Float, rr: Float -> screen(l, rr, 0xFF0B0B0D.toInt(), 0xFF2A2A30.toInt(), 0xFF1C1C21.toInt()) }
            val light = { l: Float, rr: Float -> screen(l, rr, 0xFFF4F4F6.toInt(), 0xFFDADADF.toInt(), 0xFFE8E8EC.toInt()) }
            when (kind) {
                MiniTheme.DARK -> dark(0f, w)
                MiniTheme.LIGHT -> light(0f, w)
                MiniTheme.BLACK -> screen(0f, w, Color.BLACK, 0xFF1A1A1A.toInt(), 0xFF0E0E0E.toInt())
                MiniTheme.AUTO -> { light(0f, w / 2); dark(w / 2, w) }
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x33808080
            c.drawRoundRect(RectF(d / 2, d / 2, w - d / 2, h - d / 2), r, r, p); p.style = Paint.Style.FILL
        }
    }

    /** Round glossy color dot (square cell); the add variant is a dashed "+". */
    private class SwatchView(ctx: Context, val color: Int, val selected: Boolean, val add: Boolean = false) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = ctx.resources.displayMetrics.density
        private val fg = ctx.getColor(R.color.on_surface)
        private val bgc = ctx.getColor(R.color.on_surface_variant)
        override fun onMeasure(w: Int, h: Int) {
            val s = MeasureSpec.getSize(w); setMeasuredDimension(s, s)
        }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val r = width / 2f - 4 * d
            if (add) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = bgc
                p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(4 * d, 3 * d), 0f)
                c.drawCircle(cx, cy, r, p); p.pathEffect = null
                p.strokeWidth = 1.8f * d; p.strokeCap = Paint.Cap.ROUND; p.color = fg
                c.drawLine(cx - r * .35f, cy, cx + r * .35f, cy, p); c.drawLine(cx, cy - r * .35f, cx, cy + r * .35f, p)
                p.style = Paint.Style.FILL
                return
            }
            if (selected) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = fg
                c.drawCircle(cx, cy, r + 2.5f * d, p); p.style = Paint.Style.FILL
            }
            p.shader = null; p.color = color
            c.drawCircle(cx, cy, if (selected) r - 1.5f * d else r, p)
            p.shader = RadialGradient(cx - r * .35f, cy - r * .45f, r * .9f, 0x80FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, if (selected) r - 1.5f * d else r, p); p.shader = null
            if (selected) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * d; p.strokeCap = Paint.Cap.ROUND
                p.strokeJoin = Paint.Join.ROUND; p.color = if (luminance(color) > 0.6) 0xFF111111.toInt() else Color.WHITE
                val path = android.graphics.Path().apply {
                    moveTo(cx - r * .32f, cy + r * .02f); lineTo(cx - r * .06f, cy + r * .28f); lineTo(cx + r * .36f, cy - r * .22f)
                }
                c.drawPath(path, p); p.style = Paint.Style.FILL
            }
        }
    }

    /** Saturation (x) / value (y) square for the current hue. */
    private class SvView(ctx: Context) : View(ctx) {
        var onChange: ((Float, Float) -> Unit)? = null
        private var h = 0f; private var s = 1f; private var v = 1f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = ctx.resources.displayMetrics.density
        fun set(h: Float, s: Float, v: Float) { this.h = h; this.s = s; this.v = v; invalidate() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val hh = height.toFloat(); val r = 18 * d
            val rect = RectF(0f, 0f, w, hh)
            p.shader = LinearGradient(0f, 0f, w, 0f, Color.WHITE, Color.HSVToColor(floatArrayOf(h, 1f, 1f)), Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, p)
            p.shader = LinearGradient(0f, 0f, 0f, hh, 0x00000000, Color.BLACK, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, p); p.shader = null
            val x = s * w; val y = (1 - v) * hh
            p.color = Color.HSVToColor(floatArrayOf(h, s, v)); c.drawCircle(x, y, 11 * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = Color.WHITE; c.drawCircle(x, y, 11 * d, p)
            p.strokeWidth = d; p.color = 0x66000000; c.drawCircle(x, y, 12.5f * d, p); p.style = Paint.Style.FILL
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            val ns = (e.x / width).coerceIn(0f, 1f); val nv = 1 - (e.y / height).coerceIn(0f, 1f)
            onChange?.invoke(ns, nv); return true
        }
    }

    /** Hue rainbow bar. */
    private class HueView(ctx: Context) : View(ctx) {
        var onChange: ((Float) -> Unit)? = null
        private var h = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = ctx.resources.displayMetrics.density
        fun set(h: Float) { this.h = h; invalidate() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val hh = height.toFloat(); val bar = 18 * d; val top = (hh - bar) / 2
            val cols = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f)) }.also { it[6] = Color.RED }
            p.shader = LinearGradient(bar / 2, 0f, w - bar / 2, 0f, cols, null, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(0f, top, w, top + bar), bar / 2, bar / 2, p); p.shader = null
            val x = bar / 2 + h / 360f * (w - bar)
            p.color = Color.HSVToColor(floatArrayOf(h, 1f, 1f)); c.drawCircle(x, hh / 2, 12 * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = Color.WHITE; c.drawCircle(x, hh / 2, 12 * d, p)
            p.strokeWidth = d; p.color = 0x66000000; c.drawCircle(x, hh / 2, 13.5f * d, p); p.style = Paint.Style.FILL
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            val bar = 18 * d
            onChange?.invoke(((e.x - bar / 2) / (width - bar)).coerceIn(0f, 1f) * 359.9f); return true
        }
    }

    companion object {
        private const val COLS = 6

        fun start(context: Context) = context.startActivity(Intent(context, ThemeActivity::class.java))

        fun luminance(c: Int): Double {
            fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
        }

        fun onAccent(c: Int): Int = if (luminance(c) > 0.55) 0xFF111111.toInt() else Color.WHITE

        /** Human name of the current accent (preset name or its hex). */
        fun accentName(ctx: Context): String {
            val hex = Themes.hexOf(Themes.accentInt())
            return AccentPalette.PRESETS.firstOrNull { it.second.equals(hex, true) }?.first ?: hex
        }
    }
}
