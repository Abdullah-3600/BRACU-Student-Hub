package com.bracu.studenthub

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.bracu.studenthub.databinding.ActivityLoginBinding

class LoginActivity : AppCompatActivity() {

    private val vm: AuthViewModel by viewModels { VmFactory { AuthViewModel(studentHubApp.repo) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (studentHubApp.tokenStore.isLoggedIn) {
            goToMain()
            return
        }
        val binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.loginButton.setOnClickListener {
            vm.login(binding.emailInput.text?.toString().orEmpty(), binding.passwordInput.text?.toString().orEmpty())
        }
        binding.createAccountButton.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
        binding.forgotButton.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Forgot password?")
                .setMessage("Ask a BRACU Student Hub admin to reset it. They will give you a temporary password; sign in and change it from Profile.")
                .setPositiveButton("OK", null)
                .show()
        }

        collectIn(vm.state) { state ->
            val loading = state is AuthState.Loading
            binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
            binding.wakeHint.visibility = if (loading) View.VISIBLE else View.GONE
            binding.loginButton.isEnabled = !loading
            if (state is AuthState.Error) {
                binding.errorText.text = state.message
                binding.errorText.visibility = View.VISIBLE
                vm.clearError()
            } else if (loading) {
                binding.errorText.visibility = View.GONE
            }
            if (state is AuthState.Success) goToMain()
        }
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }
}
