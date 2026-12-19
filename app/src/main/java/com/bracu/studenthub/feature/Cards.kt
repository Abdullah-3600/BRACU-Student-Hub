package com.bracu.studenthub.feature

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

@Serializable
data class SavedCard(val id: String, val label: String, val hasFront: Boolean = false, val hasBack: Boolean = false)

/** Cards live only on this phone, in the app's private storage (never uploaded, not backed up). */
object CardStore {
    private fun prefs(c: Context) = c.getSharedPreferences("cards_prefs", Context.MODE_PRIVATE)
    private fun dir(c: Context) = File(c.filesDir, "cards").apply { mkdirs() }

    fun file(c: Context, id: String, side: String) = File(dir(c), "${id}_$side.jpg")

    fun list(c: Context): List<SavedCard> = try {
        val text = prefs(c).getString("cards", null)
        if (text == null) emptyList() else Net.json.decodeFromString<List<SavedCard>>(text)
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(c: Context, cards: List<SavedCard>) {
        prefs(c).edit().putString("cards", Net.json.encodeToString(cards)).apply()
    }

    private fun copy(c: Context, uri: Uri, dest: File): Boolean = try {
        c.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } } != null
    } catch (e: Exception) {
        false
    }

    fun addCard(c: Context, label: String, front: Uri): SavedCard? {
        val id = UUID.randomUUID().toString().take(12)
        if (!copy(c, front, file(c, id, "front"))) return null
        val card = SavedCard(id, label, hasFront = true)
        save(c, list(c) + card)
        return card
    }

    fun setSide(c: Context, id: String, side: String, uri: Uri): Boolean {
        if (!copy(c, uri, file(c, id, side))) return false
        save(c, list(c).map { if (it.id == id) (if (side == "front") it.copy(hasFront = true) else it.copy(hasBack = true)) else it })
        return true
    }

    fun delete(c: Context, id: String) {
        file(c, id, "front").delete()
        file(c, id, "back").delete()
        save(c, list(c).filter { it.id != id })
    }

    fun decode(file: File, maxWidth: Int = 1600): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxWidth) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/**
 * Wraps Google's document scanner: it opens the camera, finds the card edges automatically, crops
 * and straightens it, and hands back one cropped JPEG. Must be created as a property of the activity.
 */
class CardScan(private val activity: ComponentActivity, private val onImage: (Uri) -> Unit) {
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val uri = GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.firstOrNull()?.imageUri
            if (uri != null) onImage(uri) else activity.featureToast("No image was captured")
        }
    }

    fun start() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(false)
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(activity)
            .addOnSuccessListener { sender -> launcher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { activity.featureToast("The card scanner is not available on this phone (it needs Google Play services).") }
    }
}
