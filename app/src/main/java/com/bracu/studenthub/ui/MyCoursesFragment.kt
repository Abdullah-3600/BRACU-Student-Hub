package com.bracu.studenthub.ui

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.bracu.studenthub.R
import com.bracu.studenthub.VmFactory
import com.bracu.studenthub.collectIn
import com.bracu.studenthub.databinding.FragmentMyCoursesBinding
import com.bracu.studenthub.forceLogout
import com.bracu.studenthub.repo
import com.bracu.studenthub.toast

class MyCoursesFragment : Fragment(R.layout.fragment_my_courses) {

    private val vm: MyCoursesViewModel by viewModels { VmFactory { MyCoursesViewModel(repo) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentMyCoursesBinding.bind(view)

        val adapter = CourseAdapter { course, checked -> vm.toggle(course.id, checked) }
        binding.recycler.layoutManager = LinearLayoutManager(requireContext())
        binding.recycler.adapter = adapter
        binding.backButton.setOnClickListener { findNavController().popBackStack() }
        binding.actionButton.setOnClickListener { vm.load() }

        collectIn(vm.state) { s ->
            if (s.unauthorized) {
                forceLogout()
                return@collectIn
            }
            binding.progress.visibility = if (s.loading) View.VISIBLE else View.GONE
            adapter.submit(s.courses, s.enrolledIds)

            binding.messageText.text = s.error
            binding.messageText.visibility = if (s.error == null) View.GONE else View.VISIBLE
            binding.actionButton.visibility = if (s.error == null) View.GONE else View.VISIBLE

            s.toast?.let {
                requireContext().toast(it)
                vm.toastShown()
            }
        }
    }
}
