package com.bracu.studenthub.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.FragmentHomeBinding
import com.bracu.studenthub.databinding.ItemListRowBinding
import com.bracu.studenthub.feature.CalEvent
import com.bracu.studenthub.feature.CalendarActivity
import com.bracu.studenthub.feature.CgpaActivity
import com.bracu.studenthub.feature.ClassSlot
import com.bracu.studenthub.feature.ExamLogic
import com.bracu.studenthub.feature.ExamSlot
import com.bracu.studenthub.feature.ExamsActivity
import com.bracu.studenthub.feature.FOutcome
import com.bracu.studenthub.feature.Net
import com.bracu.studenthub.feature.Notice
import com.bracu.studenthub.feature.NoticePrefs
import com.bracu.studenthub.feature.NoticesActivity
import com.bracu.studenthub.feature.RequestsActivity
import com.bracu.studenthub.feature.RoutineActivity
import com.bracu.studenthub.feature.RoutineLogic
import com.bracu.studenthub.feature.SemestersActivity
import com.bracu.studenthub.feature.fetch
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Home dashboard: upcoming deadlines, today's classes, and shortcuts to the other tools. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private var _binding: FragmentHomeBinding? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentHomeBinding.bind(view)
        _binding = binding
        val app = requireActivity().application as StudentHubApp
        binding.greeting.text = "Hello, ${app.tokenStore.name.ifBlank { "student" }}"

        val nav = findNavController()
        binding.seeAllNotices.setOnClickListener { open(NoticesActivity::class.java) }
        binding.seeAllDeadlines.setOnClickListener { nav.navigate(R.id.deadlinesFragment) }
        binding.seeRoutine.setOnClickListener { open(RoutineActivity::class.java) }
        binding.cardExams.setOnClickListener { open(ExamsActivity::class.java) }
        binding.cardCalendar.setOnClickListener { open(CalendarActivity::class.java) }
        binding.cardCgpa.setOnClickListener { open(CgpaActivity::class.java) }
        binding.cardRequests.setOnClickListener { open(RequestsActivity::class.java) }
        binding.cardSemesters.setOnClickListener { open(SemestersActivity::class.java) }
    }

    override fun onResume() {
        super.onResume()
        loadNotices()
        loadDeadlines()
        loadRoutine()
        loadExamSummary()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun open(cls: Class<*>) = startActivity(Intent(requireContext(), cls))

    private fun addRow(box: ViewGroup, title: String, subtitle: String, onClick: (() -> Unit)?) {
        val row = ItemListRowBinding.inflate(LayoutInflater.from(requireContext()), box, false)
        row.rowTitle.text = title
        row.rowSubtitle.text = subtitle
        row.rowSubtitle.visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
        if (onClick != null) row.root.setOnClickListener { onClick() } else row.root.isClickable = false
        box.addView(row.root)
    }

    private fun loadNotices() {
        val app = requireActivity().application as StudentHubApp
        viewLifecycleOwner.lifecycleScope.launch {
            val r = Net.fetch<List<Notice>>(app, "GET", "/notices")
            val binding = _binding ?: return@launch
            binding.noticesBox.removeAllViews()
            if (r !is FOutcome.Ok) {
                addRow(binding.noticesBox, "Could not load notices", "", null)
                return@launch
            }
            val unseen = r.value.count { it.id > NoticePrefs.lastSeen(requireContext()) }
            binding.noticesTitle.text = if (unseen > 0) "Notices ($unseen new)" else "Notices"
            val toNotices = { open(NoticesActivity::class.java) }
            if (r.value.isEmpty()) addRow(binding.noticesBox, "No notices right now", "", toNotices)
            r.value.take(3).forEach { n ->
                val tag = n.courseCode?.let { "$it • " } ?: ""
                addRow(
                    binding.noticesBox,
                    (if (n.pinned) "Pinned: " else "") + n.title,
                    tag + n.body.take(90) + if (n.body.length > 90) "..." else "",
                    toNotices,
                )
            }
        }
    }

    private fun loadDeadlines() {
        val app = requireActivity().application as StudentHubApp
        viewLifecycleOwner.lifecycleScope.launch {
            val r = Net.fetch<List<CalEvent>>(app, "GET", "/events")
            val box = _binding?.deadlinesBox ?: return@launch
            box.removeAllViews()
            if (r !is FOutcome.Ok) {
                addRow(box, "Could not load deadlines", "Pull the app back to the front to retry.", null)
                return@launch
            }
            val zone = ZoneId.systemDefault()
            val now = OffsetDateTime.now()
            val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)
            val upcoming = r.value.mapNotNull { e ->
                try { e to OffsetDateTime.parse(e.eventDate) } catch (ex: Exception) { null }
            }.filter { it.second.isAfter(now) }.sortedBy { it.second }.take(4)
            if (upcoming.isEmpty()) {
                addRow(box, "No upcoming deadlines", "Add your own reminders from the Deadlines tab.", { findNavController().navigate(R.id.deadlinesFragment) })
            }
            upcoming.forEach { (e, at) ->
                val code = e.courseCode?.takeIf { it.isNotBlank() }?.let { "$it • " } ?: ""
                addRow(
                    box,
                    e.title,
                    code + dayFormat.format(at.atZoneSameInstant(zone)) + if (e.personal) " • personal" else "",
                    { findNavController().navigate(R.id.deadlinesFragment) },
                )
            }
        }
    }

    private fun loadRoutine() {
        val app = requireActivity().application as StudentHubApp
        viewLifecycleOwner.lifecycleScope.launch {
            val r = Net.fetch<List<ClassSlot>>(app, "GET", "/me/routine")
            val box = _binding?.routineBox ?: return@launch
            box.removeAllViews()
            if (r !is FOutcome.Ok) {
                addRow(box, "Could not load your classes", "", null)
                return@launch
            }
            val toRoutine = { open(RoutineActivity::class.java) }
            if (r.value.isEmpty()) {
                addRow(box, "No class routine yet", "Pick your courses in Profile > My Courses. Classes appear once the admin publishes the routine.", toRoutine)
                return@launch
            }
            val view = RoutineLogic.build(requireContext(), r.value)
            if (view.needsPick.isNotEmpty()) {
                addRow(box, "Choose your sections", "Some of your courses have several sections. Tap to pick yours.", toRoutine)
            }
            val today = RoutineLogic.today(view)
            if (today.isEmpty() && view.needsPick.isEmpty()) {
                addRow(box, "No classes today", "Tap for the full weekly routine.", toRoutine)
            }
            today.forEach { s ->
                val faculty = RoutineLogic.facultyLabel(s)
                addRow(
                    box,
                    "${ExamLogic.time(s.startMin)} - ${ExamLogic.time(s.endMin)} • ${s.courseCode}" +
                        (if (s.section.isNotBlank()) " (Sec ${s.section})" else ""),
                    "Room ${s.room}" + (if (faculty.isNotBlank()) " • $faculty" else "") + " • ${RoutineLogic.statusOf(s)}",
                    toRoutine,
                )
            }
        }
    }

    private fun loadExamSummary() {
        val app = requireActivity().application as StudentHubApp
        viewLifecycleOwner.lifecycleScope.launch {
            val r = Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams")
            if (r is FOutcome.Ok) {
                _binding?.cardExamsSummary?.text = ExamLogic.nextExamText(ExamLogic.build(requireContext(), r.value))
            }
        }
    }
}
