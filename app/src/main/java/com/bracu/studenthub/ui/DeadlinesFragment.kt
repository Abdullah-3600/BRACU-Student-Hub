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
import com.bracu.studenthub.databinding.FragmentDeadlinesBinding
import com.bracu.studenthub.forceLogout
import com.bracu.studenthub.repo
import com.bracu.studenthub.toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class DeadlinesFragment : Fragment(R.layout.fragment_deadlines) {

    private val vm: DeadlinesViewModel by viewModels { VmFactory { DeadlinesViewModel(repo) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentDeadlinesBinding.bind(view)

        val adapter = EventAdapter { event ->
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete reminder?")
                .setMessage(event.title)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ -> vm.delete(event.id) }
                .show()
        }
        binding.recycler.layoutManager = LinearLayoutManager(requireContext())
        binding.recycler.adapter = adapter
        binding.addReminderButton.setOnClickListener { findNavController().navigate(R.id.addReminderFragment) }
        binding.actionButton.text = "Retry"
        binding.actionButton.setOnClickListener { vm.refresh() }

        collectIn(vm.state) { s ->
            if (s.unauthorized) {
                forceLogout()
                return@collectIn
            }
            binding.progress.visibility = if (s.loading) View.VISIBLE else View.GONE
            adapter.submit(s.events)

            val message = when {
                s.error != null -> s.error
                !s.loading && s.events.isEmpty() ->
                    "Nothing coming up. Pick your courses in My Courses to see their deadlines, or add a reminder."
                else -> null
            }
            binding.messageText.text = message
            binding.messageText.visibility = if (message == null) View.GONE else View.VISIBLE
            binding.actionButton.visibility = if (s.error != null) View.VISIBLE else View.GONE

            s.toast?.let {
                requireContext().toast(it)
                vm.toastShown()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
