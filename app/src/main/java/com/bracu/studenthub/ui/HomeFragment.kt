package com.bracu.studenthub.ui

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.FragmentHomeBinding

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
    }
}
