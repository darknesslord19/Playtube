package com.play.tube.ui.music

import android.content.Context
import com.play.tube.util.AppPrefs

/** Record colours for "Darknes düzen 2" (0 = taken from the song cover). */
object VinylColors {
    val OPTIONS: List<Pair<String, Int>> = listOf(
        "Otomatik (kapak rengi)" to 0,
        "Bordo" to 0xFFC2185B.toInt(),
        "Kırmızı" to 0xFFE02424.toInt(),
        "Turuncu" to 0xFFF97316.toInt(),
        "Altın" to 0xFFD4A017.toInt(),
        "Yeşil" to 0xFF22C55E.toInt(),
        "Turkuaz" to 0xFF14B8C4.toInt(),
        "Mavi" to 0xFF3B82F6.toInt(),
        "Mor" to 0xFF8B5CF6.toInt(),
        "Pembe" to 0xFFEC4899.toInt(),
        "Gümüş" to 0xFF9CA3AF.toInt(),
        "Siyah" to 0xFF1C1C21.toInt()
    )

    fun label(): String = OPTIONS.firstOrNull { it.second == AppPrefs.vinylColor }?.first ?: "Özel"

    fun pick(ctx: Context, onPicked: () -> Unit) {
        val current = OPTIONS.indexOfFirst { it.second == AppPrefs.vinylColor }
        com.play.tube.ui.common.PremiumDialog(ctx)
            .setTitle("Plak rengi")
            .setSingleChoiceItems(OPTIONS.map { it.first }.toTypedArray(), current) { dialog, which ->
                AppPrefs.vinylColor = OPTIONS[which].second
                dialog.dismiss()
                onPicked()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
