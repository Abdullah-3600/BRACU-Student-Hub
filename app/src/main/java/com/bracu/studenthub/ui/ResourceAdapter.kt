package com.bracu.studenthub.ui

import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bracu.studenthub.R
import com.bracu.studenthub.data.ResourceDto
import com.bracu.studenthub.databinding.ItemHeaderBinding
import com.bracu.studenthub.databinding.ItemResourceBinding
import com.bracu.studenthub.feature.showResourceOptions
import com.bracu.studenthub.openLink

private sealed interface Row {
    data class Header(val title: String) : Row
    data class Item(val resource: ResourceDto) : Row
}

/** Shows resources grouped as Lecture Slides / Lab Materials / Past Questions / Other. */
class ResourceAdapter(private val onChanged: () -> Unit = {}) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var rows: List<Row> = emptyList()

    fun submit(resources: List<ResourceDto>) {
        val groups = listOf(
            "lecture_slide" to "Lecture Slides",
            "lab_material" to "Lab Materials",
            "past_question" to "Past Questions",
        )
        val known = groups.map { it.first }.toSet()
        val built = mutableListOf<Row>()
        for ((type, title) in groups) {
            val items = resources.filter { it.type == type }
            if (items.isNotEmpty()) {
                built += Row.Header(title)
                built += items.map { Row.Item(it) }
            }
        }
        val others = resources.filter { it.type !in known }
        if (others.isNotEmpty()) {
            built += Row.Header("Other")
            built += others.map { Row.Item(it) }
        }
        rows = built
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(ItemHeaderBinding.inflate(inflater, parent, false))
        } else {
            ItemHolder(ItemResourceBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).binding.headerText.text = row.title
            is Row.Item -> (holder as ItemHolder).bind(row.resource, onChanged)
        }
    }

    private class HeaderHolder(val binding: ItemHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    private class ItemHolder(val binding: ItemResourceBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(resource: ResourceDto, onChanged: () -> Unit) {
            binding.titleText.text = resource.title
            val rating = resource.avgRating
            val ratingText = if (rating == null) "not rated yet" else "★ ${"%.1f".format(rating)} (${resource.ratingCount})"
            binding.hostText.text = "${hostOf(resource.url)} • $ratingText • hold to rate or report"
            binding.iconView.setImageResource(iconFor(resource.url))
            binding.root.setOnClickListener { it.context.openLink(resource.url) }
            binding.root.setOnLongClickListener {
                showResourceOptions(it.context, resource.id, resource.title, resource.myRating, onChanged)
                true
            }
        }
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1

        fun hostOf(url: String): String = Uri.parse(url).host?.removePrefix("www.") ?: url

        /** Picks an icon from where the link points to: YouTube, a cloud drive, a PDF, or any other link. */
        fun iconFor(url: String): Int {
            val host = Uri.parse(url).host?.lowercase().orEmpty()
            val path = url.lowercase().substringBefore('?')
            val cloudHosts = listOf(
                "drive.google", "docs.google", "onedrive", "1drv.ms", "sharepoint", "dropbox", "mega.nz", "box.com", "icloud",
            )
            return when {
                host.contains("youtube") || host.contains("youtu.be") -> R.drawable.ic_play
                cloudHosts.any { host.contains(it) } -> R.drawable.ic_cloud
                path.endsWith(".pdf") || path.endsWith(".ppt") || path.endsWith(".pptx") || path.endsWith(".doc") || path.endsWith(".docx") -> R.drawable.ic_description
                else -> R.drawable.ic_link
            }
        }
    }
}
