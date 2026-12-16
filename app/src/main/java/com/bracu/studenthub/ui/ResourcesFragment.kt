package com.bracu.studenthub.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.bracu.studenthub.R
import com.bracu.studenthub.VmFactory
import com.bracu.studenthub.collectIn
import com.bracu.studenthub.data.CourseDto
import com.bracu.studenthub.databinding.FragmentResourcesBinding
import com.bracu.studenthub.forceLogout
import com.bracu.studenthub.repo

class ResourcesFragment : Fragment(R.layout.fragment_resources) {

    private val vm: ResourcesViewModel by viewModels { VmFactory { ResourcesViewModel(repo) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentResourcesBinding.bind(view)
        val adapter = ResourceAdapter { vm.retry() }
        binding.recycler.layoutManager = LinearLayoutManager(requireContext())
        binding.recycler.adapter = adapter

        var shownCourses: List<CourseDto>? = null
        binding.courseDropdown.setOnItemClickListener { _, _, position, _ ->
            shownCourses?.getOrNull(position)?.let { vm.selectCourse(it.id) }
        }

        collectIn(vm.state) { s ->
            if (s.unauthorized) {
                forceLogout()
                return@collectIn
            }
            binding.progress.visibility = if (s.loadingCourses || s.loadingResources) View.VISIBLE else View.GONE
            binding.courseLayout.visibility = if (s.courses.isEmpty()) View.GONE else View.VISIBLE

            if (shownCourses != s.courses) {
                shownCourses = s.courses
                val labels = s.courses.map { "${it.code} - ${it.name}" }
                binding.courseDropdown.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels))
            }
            val selected = s.courses.firstOrNull { it.id == s.selectedCourseId }
            if (selected != null) {
                binding.courseDropdown.setText("${selected.code} - ${selected.name}", false)
            }

            adapter.submit(s.resources)

            // Message area: error, no courses, or empty course.
            val message: String?
            var actionText: String? = null
            var action: (() -> Unit)? = null
            when {
                s.error != null -> {
                    message = s.error
                    actionText = "Retry"
                    action = { vm.retry() }
                }
                !s.loadingCourses && s.courses.isEmpty() -> {
                    message = "You haven't picked any courses yet."
                    actionText = "Pick my courses"
                    action = { findNavController().navigate(R.id.myCoursesFragment) }
                }
                !s.loadingResources && selected != null && s.resources.isEmpty() ->
                    message = "No resources have been published for this course yet."
                else -> message = null
            }
            binding.messageText.text = message
            binding.messageText.visibility = if (message == null) View.GONE else View.VISIBLE
            binding.actionButton.visibility = if (actionText == null) View.GONE else View.VISIBLE
            binding.actionButton.text = actionText
            binding.actionButton.setOnClickListener { action?.invoke() }
        }
    }

    override fun onResume() {
        super.onResume()
        // The student may have changed their courses on another screen.
        vm.loadCourses()
    }
}
