package com.bracu.studenthub.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.ThemePrefs
import com.bracu.studenthub.databinding.FragmentProfileBinding
import com.bracu.studenthub.feature.AdminActivity
import com.bracu.studenthub.feature.CardsActivity
import com.bracu.studenthub.feature.ReminderScheduler
import com.bracu.studenthub.feature.showChangePasswordDialog
import com.bracu.studenthub.forceLogout

class ProfileFragment : Fragment(R.layout.fragment_profile) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentProfileBinding.bind(view)
        val app = requireActivity().application as StudentHubApp
        val tokens = app.tokenStore

        binding.nameText.text = tokens.name
        binding.emailText.text = tokens.email
        binding.roleText.text = tokens.role.replaceFirstChar { it.uppercase() }

        // Show the saved theme first, then listen for changes (so we don't trigger a recreate on load).
        binding.themeToggle.check(
            when (ThemePrefs.get(requireContext())) {
                ThemePrefs.LIGHT -> R.id.btnLight
                ThemePrefs.SYSTEM -> R.id.btnSystem
                else -> R.id.btnDark
            },
        )
        binding.themeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.btnLight -> ThemePrefs.LIGHT
                R.id.btnSystem -> ThemePrefs.SYSTEM
                else -> ThemePrefs.DARK
            }
            ThemePrefs.set(requireContext(), mode)
        }

        binding.myCoursesButton.setOnClickListener { findNavController().navigate(R.id.myCoursesFragment) }
        binding.btnCards.setOnClickListener { startActivity(Intent(requireContext(), CardsActivity::class.java)) }

        fun refreshReminderButton() {
            val on = ReminderScheduler.isEnabled(requireContext())
            binding.btnReminders.text = if (on) "Reminders: ON (tap to turn off)" else "Reminders: OFF (tap to turn on)"
        }
        refreshReminderButton()
        binding.btnReminders.setOnClickListener {
            val turnOn = !ReminderScheduler.isEnabled(requireContext())
            ReminderScheduler.setEnabled(requireContext(), turnOn)
            refreshReminderButton()
        }

        val isAdmin = tokens.role == "admin"
        binding.btnAdminDashboard.visibility = if (isAdmin) View.VISIBLE else View.GONE
        binding.btnAdminDashboard.setOnClickListener { startActivity(Intent(requireContext(), AdminActivity::class.java)) }

        binding.btnChangePassword.setOnClickListener {
            showChangePasswordDialog(requireActivity() as androidx.appcompat.app.AppCompatActivity)
        }
        binding.logoutButton.setOnClickListener { forceLogout() }
    }
}
