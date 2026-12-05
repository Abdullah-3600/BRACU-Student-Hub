package com.bracu.studenthub.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bracu.studenthub.data.EventDto
import com.bracu.studenthub.databinding.ItemEventBinding
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class EventAdapter(private val onDelete: (EventDto) -> Unit) : RecyclerView.Adapter<EventAdapter.Holder>() {

    private var items: List<EventDto> = emptyList()

    fun submit(events: List<EventDto>) {
        items = events
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemEventBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position], onDelete)

    class Holder(private val binding: ItemEventBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(event: EventDto, onDelete: (EventDto) -> Unit) {
            val locale = Locale.getDefault()
            val whenAt = try {
                OffsetDateTime.parse(event.eventDate).atZoneSameInstant(ZoneId.systemDefault())
            } catch (e: Exception) {
                null
            }
            binding.monthText.text = whenAt?.format(DateTimeFormatter.ofPattern("MMM", locale))?.uppercase(locale).orEmpty()
            binding.dayText.text = whenAt?.format(DateTimeFormatter.ofPattern("d", locale)).orEmpty()
            binding.titleText.text = event.title

            val time = whenAt?.format(DateTimeFormatter.ofPattern("h:mm a", locale)).orEmpty()
            val parts = listOfNotNull(
                time.ifBlank { null },
                event.courseCode,
                if (event.personal) "Personal reminder" else event.eventType.replaceFirstChar { it.uppercase() },
            )
            binding.metaText.text = parts.joinToString(" \u00B7 ")

            binding.deleteButton.visibility = if (event.personal) View.VISIBLE else View.GONE
            binding.deleteButton.setOnClickListener { onDelete(event) }
        }
    }
}
