package com.play.tube.cast

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.play.tube.R
import com.play.tube.playback.PlaybackCenter
import com.play.tube.util.Themes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "TV'de oynat": pair once with the code from the TV's YouTube app, then send
 * the current video and drive it from the phone like a remote.
 */
object TvRemote {

    fun open(a: AppCompatActivity) {
        if (YouTubeTvLink.saved(a) == null) showPairing(a) else sendCurrent(a)
    }

    // ----- pairing -----

    private fun showPairing(a: AppCompatActivity) {
        val sheet = BottomSheetDialog(a)
        val root = column(a)
        root.addView(title(a, "TV'ye bağlan"))
        root.addView(body(a,
            "1. TV'de YouTube uygulamasını açın.\n" +
            "2. Ayarlar › Telefonu TV'ye bağla › \"TV kodu ile bağla\"yı seçin.\n" +
            "3. Ekranda çıkan 12 haneli kodu aşağıya yazın.\n\n" +
            "Bir kez bağlamanız yeterli; TV hatırlanır."))
        val field = EditText(a).apply {
            hint = "000 000 000 000"
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 22f
            letterSpacing = 0.1f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setTextColor(a.getColor(R.color.on_surface))
            background = box(a, Themes.elevatedColor(a), 16)
            setPadding(dp(a, 14), dp(a, 14), dp(a, 14), dp(a, 14))
        }
        root.addView(field, lp(a, top = 16))
        val status = body(a, "")
        root.addView(status)
        val go = button(a, "Bağla ve oynat", primary = true)
        root.addView(go, lp(a, top = 14, h = 52))
        root.addView(button(a, "Chromecast ile dene", primary = false).apply {
            setOnClickListener { sheet.dismiss(); CastHelper.castCurrent(a) }
        }, lp(a, top = 10, h = 48))
        go.setOnClickListener {
            status.text = "Bağlanıyor…"
            go.isEnabled = false
            a.lifecycleScope.launch {
                try {
                    val s = YouTubeTvLink.pair(a, field.text.toString())
                    sheet.dismiss()
                    Toast.makeText(a, "${s.name} bağlandı", Toast.LENGTH_SHORT).show()
                    sendCurrent(a)
                } catch (e: Exception) {
                    status.text = "Bağlanamadı: kodu kontrol edin (${e.message})"
                    go.isEnabled = true
                }
            }
        }
        sheet.setContentView(root)
        sheet.show()
    }

    // ----- send + remote -----

    private fun sendCurrent(a: AppCompatActivity) {
        val entry = PlaybackCenter.currentEntry
        val id = entry?.url?.let { YouTubeTvLink.videoId(it) }
        if (entry == null || id == null) {
            Toast.makeText(a, "Gönderilecek video yok", Toast.LENGTH_SHORT).show(); return
        }
        val start = runCatching { PlaybackCenter.player.currentPosition / 1000 }.getOrDefault(0L)
        val state = State(start, entry.durationSec, entry.title)
        val sheet = showRemote(a, state)
        a.lifecycleScope.launch {
            try {
                YouTubeTvLink.playVideo(a, id, start)
                runCatching { PlaybackCenter.player.pause() }
                state.playing = true; state.mark = SystemClock.elapsedRealtime()
                state.status?.text = "TV'de oynatılıyor"
            } catch (e: Exception) {
                state.status?.text = "Gönderilemedi (${e.message}). TV açık mı?"
            }
        }
        sheet.show()
    }

    private class State(var base: Long, val duration: Long, val title: String) {
        var playing = false
        var mark = SystemClock.elapsedRealtime()
        var status: TextView? = null
        fun pos(): Long = if (playing) base + (SystemClock.elapsedRealtime() - mark) / 1000 else base
        fun setPos(p: Long) { base = p.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE); mark = SystemClock.elapsedRealtime() }
    }

    private fun showRemote(a: AppCompatActivity, st: State): BottomSheetDialog {
        val sheet = BottomSheetDialog(a)
        val tvName = YouTubeTvLink.saved(a)?.name ?: "TV"
        val root = column(a)
        root.addView(body(a, "📺  $tvName").apply { setTextColor(a.getColor(R.color.on_surface_variant)) })
        root.addView(title(a, st.title).apply { maxLines = 2 })
        val status = body(a, "Gönderiliyor…"); st.status = status
        root.addView(status)

        fun cmd(block: suspend () -> Unit) {
            a.lifecycleScope.launch {
                try { block() } catch (e: Exception) { status.text = "Komut gitmedi (${e.message})" }
            }
        }

        // Position
        val seek = SeekBar(a).apply { max = st.duration.toInt().coerceAtLeast(1) }
        val times = body(a, "")
        root.addView(seek, lp(a, top = 18))
        root.addView(times)
        var dragging = false
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) times.text = "${fmt(p.toLong())} / ${fmt(st.duration)}" }
            override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
            override fun onStopTrackingTouch(s: SeekBar?) {
                dragging = false
                st.setPos(seek.progress.toLong())
                cmd { YouTubeTvLink.seekTo(a, st.base) }
            }
        })

        // Transport
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER }
        val playBtn = round(a, R.drawable.ic_ln_play, 68, primary = true)
        fun syncPlay() = playBtn.getChildAt(0).let { (it as ImageView).setImageResource(if (st.playing) R.drawable.ic_pause else R.drawable.ic_ln_play) }
        row.addView(round(a, R.drawable.ic_replay_10, 52).apply {
            setOnClickListener { st.setPos(st.pos() - 10); cmd { YouTubeTvLink.seekTo(a, st.base) } }
        })
        row.addView(playBtn.apply {
            (layoutParams as? LinearLayout.LayoutParams)
            setOnClickListener {
                if (st.playing) { st.base = st.pos(); st.playing = false; cmd { YouTubeTvLink.pause(a) } }
                else { st.playing = true; st.mark = SystemClock.elapsedRealtime(); cmd { YouTubeTvLink.play(a) } }
                syncPlay()
            }
        }, LinearLayout.LayoutParams(dp(a, 68), dp(a, 68)).also { it.marginStart = dp(a, 22); it.marginEnd = dp(a, 22) })
        row.addView(round(a, R.drawable.ic_forward_10, 52).apply {
            setOnClickListener { st.setPos(st.pos() + 10); cmd { YouTubeTvLink.seekTo(a, st.base) } }
        })
        root.addView(row, lp(a, top = 14))

        // Volume
        root.addView(body(a, "Ses").apply { setPadding(0, dp(a, 18), 0, 0) })
        root.addView(SeekBar(a).apply {
            max = 100; progress = 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { val v = progress; cmd { YouTubeTvLink.setVolume(a, v) } }
            })
        }, lp(a, top = 4))

        // Bottom actions
        val acts = LinearLayout(a)
        acts.addView(button(a, "Telefonda devam et", false).apply {
            setOnClickListener {
                val p = st.pos()
                cmd { YouTubeTvLink.pause(a) }
                runCatching { PlaybackCenter.player.seekTo(p * 1000); PlaybackCenter.player.play() }
                sheet.dismiss()
            }
        }, LinearLayout.LayoutParams(0, dp(a, 48), 1f).also { it.marginEnd = dp(a, 8) })
        acts.addView(button(a, "Başka TV", false).apply {
            setOnClickListener { YouTubeTvLink.forget(a); sheet.dismiss(); showPairing(a) }
        }, LinearLayout.LayoutParams(0, dp(a, 48), 1f))
        root.addView(acts, lp(a, top = 18))

        // Tick the position estimate
        var ticker: Job? = null
        sheet.setOnShowListener {
            ticker = a.lifecycleScope.launch {
                while (true) {
                    if (!dragging) {
                        val p = st.pos()
                        seek.progress = p.toInt()
                        times.text = "${fmt(p)} / ${fmt(st.duration)}"
                    }
                    delay(1000)
                }
            }
        }
        sheet.setOnDismissListener { ticker?.cancel() }
        sheet.setContentView(root)
        return sheet
    }

    // ----- tiny UI helpers -----

    private fun fmt(s: Long): String {
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec)
    }

    private fun dp(a: android.content.Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()

    private fun column(a: AppCompatActivity) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(a, 22), dp(a, 18), dp(a, 22), dp(a, 26))
    }

    private fun lp(a: android.content.Context, top: Int = 0, h: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (h > 0) dp(a, h) else ViewGroup.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(a, top) }

    private fun title(a: android.content.Context, s: String) = TextView(a).apply {
        text = s; textSize = 19f; setTextColor(a.getColor(R.color.on_surface))
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(0, dp(a, 4), 0, dp(a, 2))
    }

    private fun body(a: android.content.Context, s: String) = TextView(a).apply {
        text = s; textSize = 13.5f; setTextColor(a.getColor(R.color.on_surface_variant))
        setLineSpacing(0f, 1.15f); setPadding(0, dp(a, 6), 0, 0)
    }

    private fun box(a: android.content.Context, color: Int, r: Int) = GradientDrawable().apply {
        cornerRadius = dp(a, r).toFloat(); setColor(color)
    }

    private fun button(a: android.content.Context, s: String, primary: Boolean) = TextView(a).apply {
        text = s; gravity = Gravity.CENTER; textSize = 14.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        val accent = Themes.accentColor(a)
        setTextColor(if (primary) com.play.tube.ui.menu.ThemeActivity.onAccent(accent) else a.getColor(R.color.on_surface))
        background = if (primary) box(a, accent, 16) else GradientDrawable().apply {
            cornerRadius = dp(a, 16).toFloat(); setColor(Themes.elevatedColor(a)); setStroke(dp(a, 1), a.getColor(R.color.glass_stroke))
        }
        isFocusable = true; isClickable = true
    }

    private fun round(a: android.content.Context, icon: Int, size: Int, primary: Boolean = false) = android.widget.FrameLayout(a).apply {
        val accent = Themes.accentColor(a)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (primary) accent else Themes.elevatedColor(a))
            if (!primary) setStroke(dp(a, 1), a.getColor(R.color.glass_stroke))
        }
        isFocusable = true; isClickable = true
        addView(ImageView(a).apply {
            setImageResource(icon)
            setColorFilter(if (primary) com.play.tube.ui.menu.ThemeActivity.onAccent(accent) else a.getColor(R.color.on_surface))
        }, android.widget.FrameLayout.LayoutParams(dp(a, size / 2 - 2), dp(a, size / 2 - 2), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(a, size), dp(a, size))
    }
}
