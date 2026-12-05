package com.bracu.studenthub.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bracu.studenthub.data.CourseDto
import com.bracu.studenthub.databinding.ItemCourseBinding

class CourseAdapter(private val onToggle: (CourseDto, Boolean) -> Unit) : RecyclerView.Adapter<CourseAdapter.Holder>() {

    private var courses: List<CourseDto> = emptyList()
    private var enrolled: Set<Int> = emptySet()

    fun submit(courses: List<CourseDto>, enrolled: Set<Int>) {
        this.courses = courses
        this.enrolled = enrolled
        notifyDataSetChanged()
    }

    override fun getItemCount() = courses.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemCourseBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val course = courses[position]
        holder.bind(course, course.id in enrolled, onToggle)
    }

    class Holder(private val binding: ItemCourseBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(course: CourseDto, isEnrolled: Boolean, onToggle: (CourseDto, Boolean) -> Unit) {
            binding.nameText.text = "${course.code} - ${course.name}"
            val credit = course.credit?.let { "${it.toString().removeSuffix(".0")} credits" }
            binding.metaText.text = listOfNotNull(course.department, credit).joinToString(" \u00B7 ")

            // Clear the listener first so setting isChecked does not trigger a toggle.
            binding.check.setOnCheckedChangeListener(null)
            binding.check.isChecked = isEnrolled
            binding.check.setOnCheckedChangeListener { _, checked -> onToggle(course, checked) }
            binding.root.setOnClickListener { binding.check.toggle() }
        }
    }
}
