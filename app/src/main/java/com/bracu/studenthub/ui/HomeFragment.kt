package com.bracu.studenthub.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.FragmentHomeBinding
import com.bracu.studenthub.feature.AdminActivity
import com.bracu.studenthub.feature.CalendarActivity
import com.bracu.studenthub.feature.FacultyListActivity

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
        binding.cardAdmin.visibility = if (app.tokenStore.role == "admin") View.VISIBLE else View.GONE
        binding.cardAdmin.setOnClickListener {
            startActivity(Intent(requireContext(), AdminActivity::class.java))
        }
    }
}
