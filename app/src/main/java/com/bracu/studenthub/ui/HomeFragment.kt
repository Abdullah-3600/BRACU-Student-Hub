package com.bracu.studenthub.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.FragmentHomeBinding
import com.bracu.studenthub.feature.AdminActivity
import com.bracu.studenthub.feature.CalendarActivity
import com.bracu.studenthub.feature.CgpaActivity
import com.bracu.studenthub.feature.ExamLogic
import com.bracu.studenthub.feature.ExamSlot
import com.bracu.studenthub.feature.ExamsActivity
import com.bracu.studenthub.feature.FOutcome
import com.bracu.studenthub.feature.FacultyListActivity
import com.bracu.studenthub.feature.Net
import com.bracu.studenthub.feature.RequestsActivity
import com.bracu.studenthub.feature.SemestersActivity
import com.bracu.studenthub.feature.StudyGroupsActivity
import com.bracu.studenthub.feature.fetch
import kotlinx.coroutines.launch

class HomeFragment : Fragment(R.layout.fragment_home) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentHomeBinding.bind(view)
        val app = requireActivity().application as StudentHubApp
        val name = app.tokenStore.name.ifBlank { "student" }
        binding.greeting.text = "Hello, $name"

        val nav = findNavController()
        binding.cardResources.setOnClickListener { nav.navigate(R.id.resourcesFragment) }
        binding.cardDeadlines.setOnClickListener { nav.navigate(R.id.deadlinesFragment) }
        binding.cardCourses.setOnClickListener { nav.navigate(R.id.myCoursesFragment) }
        binding.cardFaculty.setOnClickListener {
            startActivity(Intent(requireContext(), FacultyListActivity::class.java))
        }
        binding.cardCalendar.setOnClickListener {
            startActivity(Intent(requireContext(), CalendarActivity::class.java))
        }
        binding.cardStudyGroups.setOnClickListener {
            startActivity(Intent(requireContext(), StudyGroupsActivity::class.java))
        }
        binding.cardSemesters.setOnClickListener {
            startActivity(Intent(requireContext(), SemestersActivity::class.java))
        }
        binding.cardExams.setOnClickListener {
            startActivity(Intent(requireContext(), ExamsActivity::class.java))
        }
        binding.cardCgpa.setOnClickListener {
            startActivity(Intent(requireContext(), CgpaActivity::class.java))
        }
        binding.cardRequests.setOnClickListener {
            startActivity(Intent(requireContext(), RequestsActivity::class.java))
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val r = Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams")
            if (r is FOutcome.Ok) {
                binding.cardExamsSummary.text = ExamLogic.nextExamText(ExamLogic.build(requireContext(), r.value))
            }
        }
        binding.cardAdmin.visibility = if (app.tokenStore.role == "admin") View.VISIBLE else View.GONE
        binding.cardAdmin.setOnClickListener {
            startActivity(Intent(requireContext(), AdminActivity::class.java))
        }
    }
}
