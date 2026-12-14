package com.bracu.studenthub.feature

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.bracu.studenthub.StudentHubApp
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FormField(
    val key: String,
    val hint: String,
    val value: String = "",
    val multiline: Boolean = false,
    val numeric: Boolean = false,
    val password: Boolean = false,
    /** When set the field becomes a dropdown with these options. */
    val choices: List<String>? = null,
)

/**
 * Shows a form dialog. onSubmit receives the trimmed values and a close(success) callback:
 * call close(true) to dismiss the dialog, close(false) to keep it open so the user can fix input.
 */
fun Context.showForm(
    title: String,
    fields: List<FormField>,
    positive: String = "Save",
    onSubmit: (values: Map<String, String>, close: (Boolean) -> Unit) -> Unit,
) {
    val pad = (20 * resources.displayMetrics.density).toInt()
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
    }
    val inputs = LinkedHashMap<String, TextView>()
    for (f in fields) {
        val styleAttr = if (f.choices != null) {
            com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle
        } else {
            com.google.android.material.R.attr.textInputOutlinedStyle
        }
        val layout = TextInputLayout(this, null, styleAttr)
        layout.hint = f.hint
        layout.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = pad / 2 }

        val input: TextView
        if (f.choices != null) {
            val dropdown = MaterialAutoCompleteTextView(layout.context)
            dropdown.inputType = InputType.TYPE_NULL
            dropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, f.choices))
            dropdown.setText(f.value, false)
            input = dropdown
        } else {
            val edit = TextInputEditText(layout.context)
            var type = InputType.TYPE_CLASS_TEXT
            if (f.multiline) {
                type = type or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                edit.minLines = 3
            }
            if (f.numeric) type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            if (f.password) type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            edit.inputType = type
            edit.setText(f.value)
            input = edit
        }
        layout.addView(input)
        box.addView(layout)
        inputs[f.key] = input
    }

    val dialog: AlertDialog = MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(box)
        .setPositiveButton(positive, null)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.show()
    val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    button.setOnClickListener {
        button.isEnabled = false
        val values = inputs.mapValues { entry -> entry.value.text?.toString()?.trim().orEmpty() }
        onSubmit(values) { success ->
            if (success) dialog.dismiss() else button.isEnabled = true
        }
    }
}

fun Context.confirmAction(title: String, message: String, positive: String, onYes: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(positive) { _, _ -> onYes() }
        .setNegativeButton("Cancel", null)
        .show()
}

fun Context.chooseOne(title: String, labels: List<String>, onPick: (Int) -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setItems(labels.toTypedArray()) { _, which -> onPick(which) }
        .show()
}

fun Context.featureToast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

/** "Change password" dialog. Call from the Profile screen: showChangePasswordDialog(requireActivity() as AppCompatActivity) */
fun showChangePasswordDialog(activity: AppCompatActivity) {
    val app = activity.application as StudentHubApp
    activity.showForm(
        title = "Change password",
        fields = listOf(
            FormField("current", "Current password", password = true),
            FormField("new", "New password (min 8 characters)", password = true),
        ),
        positive = "Change",
    ) { values, close ->
        val current = values["current"].orEmpty()
        val newPassword = values["new"].orEmpty()
        if (current.isEmpty() || newPassword.length < 8) {
            activity.featureToast("Enter your current password and a new one of at least 8 characters")
            close(false)
            return@showForm
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            val r = Net.fetch<FeatureOk>(
                app, "POST", "/me/password",
                Net.encode(ChangePasswordInput(current, newPassword)),
            )
            when (r) {
                is FOutcome.Ok -> {
                    activity.featureToast("Password changed")
                    close(true)
                }
                is FOutcome.Fail -> {
                    activity.featureToast(r.message)
                    close(false)
                }
            }
        }
    }
}
