package com.play.tube.ui.shorts

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.play.tube.R
import com.play.tube.ui.common.VideoUiModel

/** Shorts tab grid: tall 9:16 cards, two per row, like YouTube's Shorts shelf. */
class ShortsGridAdapter(private val onClick: (VideoUiModel) -> Unit) :
    ListAdapter<VideoUiModel, ShortsGridAdapter.VH>(DIFF) {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.scThumb)
        val title: TextView = v.findViewById(R.id.scTitle)
        val views: TextView = v.findViewById(R.id.scViews)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_short_card, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val m = getItem(position)
        // 9:16 card from the column width
        h.itemView.post {
            val w = h.itemView.width
            if (w > 0 && h.itemView.layoutParams.height != w * 16 / 9) {
                h.itemView.layoutParams = h.itemView.layoutParams.apply { height = w * 16 / 9 }
            }
        }
        h.title.text = m.title
        h.views.text = m.viewsLabel
        h.views.visibility = if (m.viewCount > 0) View.VISIBLE else View.GONE
        // Prefer the vertical frame of the video (oar2) when YouTube has it.
        com.play.tube.util.Thumbs.load(h.thumb, m.thumbnailUrl)
        h.itemView.setOnClickListener { onClick(m) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<VideoUiModel>() {
            override fun areItemsTheSame(a: VideoUiModel, b: VideoUiModel) = a.url == b.url
            override fun areContentsTheSame(a: VideoUiModel, b: VideoUiModel) = a == b
        }
    }
}
