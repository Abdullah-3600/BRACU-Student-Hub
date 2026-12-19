package com.bracu.studenthub.feature

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.FragmentListScreenBinding
import com.bracu.studenthub.forceLogout
import kotlinx.coroutines.launch

/** Same idea as ListScreenActivity, but as a tab inside the bottom navigation. */
abstract class ListScreenFragment : Fragment(R.layout.fragment_list_screen) {

    private var _b: FragmentListScreenBinding? = null
    protected val b: FragmentListScreenBinding get() = _b!!
    private val adapter = RowAdapter()
    private var allRows: List<RowItem> = emptyList()

    protected val app: StudentHubApp get() = requireActivity().application as StudentHubApp
    protected val isAdmin: Boolean get() = app.tokenStore.role == "admin"

    protected abstract val screenTitle: String
    protected open val searchHint: String? = null
    protected open val emptyText: String = "Nothing here yet."
    protected var addLabel: String? = null

    protected abstract suspend fun loadRows(): FOutcome<List<RowItem>>
    protected open fun onAddClicked() {}
    protected open fun onViewReady() {}

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentListScreenBinding.bind(view)
        b.screenTitle.text = screenTitle
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.retryButton.setOnClickListener { reload() }
        b.addButton.setOnClickListener { onAddClicked() }
        val hint = searchHint
        if (hint != null) {
            b.searchLayout.visibility = View.VISIBLE
            b.searchLayout.hint = hint
            b.searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
        onViewReady()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroyView() {
        _b = null
        super.onDestroyView()
    }

    protected fun reload() {
        if (_b == null) return
        b.progress.visibility = View.VISIBLE
        b.messageBox.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            when (val r = loadRows()) {
                is FOutcome.Ok -> {
                    val binding = _b ?: return@launch
                    binding.progress.visibility = View.GONE
                    allRows = r.value
                    applyFilter()
                    val label = addLabel
                    binding.addButton.visibility = if (label == null) View.GONE else View.VISIBLE
                    binding.addButton.text = label.orEmpty()
                }
                is FOutcome.Fail -> {
                    val binding = _b ?: return@launch
                    binding.progress.visibility = View.GONE
                    if (r.unauthorized) forceLogout() else showMessage(r.message, retry = true)
                }
            }
        }
    }

    private fun applyFilter() {
        val binding = _b ?: return
        val q = binding.searchInput.text?.toString()?.trim()?.lowercase().orEmpty()
        val rows = if (q.isEmpty()) allRows else allRows.filter { !it.header && it.searchText.lowercase().contains(q) }
        adapter.items = rows
        if (rows.isEmpty()) {
            showMessage(if (q.isEmpty()) emptyText else "No matches.", retry = false)
        } else {
            binding.messageBox.visibility = View.GONE
        }
    }

    protected fun showMessage(message: String, retry: Boolean) {
        val binding = _b ?: return
        binding.messageText.text = message
        binding.retryButton.visibility = if (retry) View.VISIBLE else View.GONE
        binding.messageBox.visibility = View.VISIBLE
    }

    protected fun toast(message: String) = requireContext().featureToast(message)

    protected fun <T> request(
        block: suspend () -> FOutcome<T>,
        onOk: (T) -> Unit,
        onFail: (String) -> Unit = { toast(it) },
    ) {
        viewLifecycleOwner.lifecycleScope.launch {
            when (val r = block()) {
                is FOutcome.Ok -> onOk(r.value)
                is FOutcome.Fail -> if (r.unauthorized) forceLogout() else onFail(r.message)
            }
        }
    }
}
