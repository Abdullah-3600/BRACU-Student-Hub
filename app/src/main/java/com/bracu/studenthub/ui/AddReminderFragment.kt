package com.bracu.studenthub.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.VmFactory
import com.bracu.studenthub.collectIn
import com.bracu.studenthub.data.CourseDto
import com.bracu.studenthub.databinding.FragmentAddReminderBinding
import com.bracu.studenthub.forceLogout
import com.bracu.studenthub.repo
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class AddReminderFragment : Fragment(R.layout.fragment_add_reminder) {

    private val vm: AddReminderViewModel by viewModels { VmFactory { AddReminderViewModel(repo) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentAddReminderBinding.bind(view)
        val locale = Locale.getDefault()

        binding.backButton.setOnClickListener { findNavController().popBackStack() }

        binding.dateButton.setOnClickListener {
            val picker = MaterialDatePicker.Builder.datePicker().setTitleText("Pick a date").build()
            picker.addOnPositiveButtonClickListener { millis ->
                // The picker returns midnight UTC of the chosen day.
                vm.setDate(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
            }
            picker.show(childFragmentManager, "date")
        }

        binding.timeButton.setOnClickListener {
            val now = vm.state.value.time ?: LocalTime.now()
            val picker = MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_12H)
                .setHour(now.hour)
                .setMinute(now.minute)
                .setTitleText("Pick a time")
                .build()
            picker.addOnPositiveButtonClickListener { vm.setTime(LocalTime.of(picker.hour, picker.minute)) }
            picker.show(childFragmentManager, "time")
        }

        binding.saveButton.setOnClickListener { vm.save(binding.titleInput.text?.toString().orEmpty()) }

        var shownCourses: List<CourseDto>? = null
        binding.courseDropdown.setOnItemClickListener { _, _, position, _ ->
            // Position 0 is "No course"
            vm.setCourse(shownCourses?.getOrNull(position - 1)?.id)
        }

        collectIn(vm.state) { s ->
            if (s.unauthorized) {
                forceLogout()
                return@collectIn
            }
            if (s.done) {
                findNavController().popBackStack()
                return@collectIn
            }
            if (shownCourses != s.courses) {
                shownCourses = s.courses
                val labels = listOf("No course (general)") + s.courses.map { "${it.code} - ${it.name}" }
                binding.courseDropdown.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels))
            }
            val selected = s.courses.firstOrNull { it.id == s.courseId }
            binding.courseDropdown.setText(selected?.let { "${it.code} - ${it.name}" } ?: "No course (general)", false)

            binding.dateButton.text = s.date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)) ?: "Pick date"
            binding.timeButton.text = s.time?.format(DateTimeFormatter.ofPattern("h:mm a", locale)) ?: "Pick time"

            binding.saveButton.isEnabled = !s.saving
            binding.progress.visibility = if (s.saving) View.VISIBLE else View.GONE
            binding.errorText.text = s.error
            binding.errorText.visibility = if (s.error == null) View.GONE else View.VISIBLE
        }
    }
}
