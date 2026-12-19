package com.bracu.studenthub.feature

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bracu.studenthub.LoginActivity
import com.bracu.studenthub.StudentHubApp
import com.bracu.studenthub.databinding.ActivityListScreenBinding
import com.bracu.studenthub.databinding.ItemListHeaderBinding
import com.bracu.studenthub.databinding.ItemListRowBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** One line in a list screen. header = true draws a section heading instead of a tappable row. */
class RowItem(
    val title: String,
    val subtitle: String = "",
    val header: Boolean = false,
    val searchText: String = "$title $subtitle",
    val onClick: (() -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
)

private class RowHolder(val b: ItemListRowBinding) : RecyclerView.ViewHolder(b.root)
private class HeaderHolder(val b: ItemListHeaderBinding) : RecyclerView.ViewHolder(b.root)

internal class RowAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var items: List<RowItem> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemViewType(position: Int): Int = if (items[position].header) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 1) {
            HeaderHolder(ItemListHeaderBinding.inflate(inflater, parent, false))
        } else {
            RowHolder(ItemListRowBinding.inflate(inflater, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = items[position]
        when (holder) {
            is HeaderHolder -> holder.b.headerText.text = item.title
            is RowHolder -> {
                holder.b.rowTitle.text = item.title
                holder.b.rowSubtitle.text = item.subtitle
                holder.b.rowSubtitle.visibility = if (item.subtitle.isBlank()) View.GONE else View.VISIBLE
                val click = item.onClick
                holder.b.root.isClickable = click != null
                holder.b.root.setOnClickListener(if (click == null) null else View.OnClickListener { click() })
                val longClick = item.onLongClick
                holder.b.root.setOnLongClickListener(
                    if (longClick == null) null else View.OnLongClickListener {
                        longClick()
                        true
                    },
                )
            }
        }
    }
}

/**
 * Base class for every v1.1 screen: toolbar, optional search box, a list of RowItems,
 * loading / empty / error states and an optional bottom button.
 */
abstract class ListScreenActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private val adapter = RowAdapter()
    private var allRows: List<RowItem> = emptyList()

    protected val app: StudentHubApp get() = application as StudentHubApp
    protected val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    protected val isAdmin: Boolean get() = app.tokenStore.role == "admin"

    protected abstract val screenTitle: String
    protected open val searchHint: String? = null
    protected open val emptyText: String = "Nothing here yet."

    /** Text of the bottom button; set it (or null) inside loadRows(). */
    protected var addLabel: String? = null

    protected abstract suspend fun loadRows(): FOutcome<List<RowItem>>
    protected open fun onAddClicked() {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.hide()

        binding.toolbar.title = screenTitle
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.retryButton.setOnClickListener { reload() }
        binding.addButton.setOnClickListener { onAddClicked() }

        val hint = searchHint
        if (hint != null) {
            binding.searchLayout.visibility = View.VISIBLE
            binding.searchLayout.hint = hint
            binding.searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    protected fun reload() {
        binding.progress.visibility = View.VISIBLE
        binding.messageBox.visibility = View.GONE
        uiScope.launch {
            when (val r = loadRows()) {
                is FOutcome.Ok -> {
                    binding.progress.visibility = View.GONE
                    allRows = r.value
                    applyFilter()
                    val label = addLabel
                    binding.addButton.visibility = if (label == null) View.GONE else View.VISIBLE
                    binding.addButton.text = label.orEmpty()
                }
                is FOutcome.Fail -> {
                    binding.progress.visibility = View.GONE
                    if (r.unauthorized) forceLogout() else showMessage(r.message, retry = true)
                }
            }
        }
    }

    private fun applyFilter() {
        val q = binding.searchInput.text?.toString()?.trim()?.lowercase().orEmpty()
        val rows = if (q.isEmpty()) allRows else allRows.filter { !it.header && it.searchText.lowercase().contains(q) }
        adapter.items = rows
        if (rows.isEmpty()) {
            showMessage(if (q.isEmpty()) emptyText else "No matches.", retry = false)
        } else {
            binding.messageBox.visibility = View.GONE
        }
    }

    private fun showMessage(message: String, retry: Boolean) {
        binding.messageText.text = message
        binding.retryButton.visibility = if (retry) View.VISIBLE else View.GONE
        binding.messageBox.visibility = View.VISIBLE
    }

    protected fun toast(message: String) = featureToast(message)

    /** Runs a request, handles "session expired", and reports back on the main thread. */
    protected fun <T> request(
        block: suspend () -> FOutcome<T>,
        onOk: (T) -> Unit,
        onFail: (String) -> Unit = { toast(it) },
    ) {
        uiScope.launch {
            when (val r = block()) {
                is FOutcome.Ok -> onOk(r.value)
                is FOutcome.Fail -> if (r.unauthorized) forceLogout() else onFail(r.message)
            }
        }
    }

    protected fun forceLogout() {
        app.repo.logout()
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }
}
