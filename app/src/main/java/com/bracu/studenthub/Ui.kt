package com.bracu.studenthub

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bracu.studenthub.data.Repository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

val Fragment.repo: Repository
    get() = (requireActivity().application as StudentHubApp).repo

val Activity.studentHubApp: StudentHubApp
    get() = application as StudentHubApp

/** Builds a ViewModel with constructor arguments (we do not use Hilt). */
class VmFactory<T : ViewModel>(private val create: () -> T) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = create() as V
}

fun <T> Fragment.collectIn(flow: Flow<T>, action: (T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { action(it) }
        }
    }
}

fun <T> AppCompatActivity.collectIn(flow: Flow<T>, action: (T) -> Unit) {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { action(it) }
        }
    }
}

fun Context.toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

/** Opens any link in the best app for it (YouTube app, Drive app, browser...). */
fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        toast("No app can open this link")
    }
}

/** Called when the server says the saved token is no longer valid. */
fun Fragment.forceLogout() {
    (activity as? MainActivity)?.forceLogout()
}
