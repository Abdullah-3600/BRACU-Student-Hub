package com.bracu.studenthub.feature

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.bracu.studenthub.databinding.ActivityCardViewBinding

/** Shows both sides of a saved card. Screenshots are blocked because cards are personal documents. */
class CardViewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCardViewBinding
    private var side = "back"
    private val cardId: String get() = intent.getStringExtra(EXTRA_ID).orEmpty()

    private val scan = CardScan(this) { uri -> onScanned(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        binding = ActivityCardViewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.hide()
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.btnFront.setOnClickListener {
            side = "front"
            scan.start()
        }
        binding.btnBack.setOnClickListener {
            side = "back"
            scan.start()
        }
        binding.btnDelete.setOnClickListener {
            confirmAction("Delete card", "Remove this card and both photos from this phone?", "Delete") {
                CardStore.delete(this, cardId)
                finish()
            }
        }
        render()
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_SCAN_BACK, false)) {
            side = "back"
            binding.root.post { scan.start() }
        }
    }

    private fun onScanned(uri: Uri) {
        if (CardStore.setSide(this, cardId, side, uri)) {
            featureToast(if (side == "front") "Front updated" else "Back saved")
            render()
        } else {
            featureToast("Could not save the image")
        }
    }

    private fun render() {
        val card = CardStore.list(this).firstOrNull { it.id == cardId }
        if (card == null) {
            finish()
            return
        }
        binding.toolbar.title = card.label
        val front = CardStore.decode(CardStore.file(this, cardId, "front"))
        val back = CardStore.decode(CardStore.file(this, cardId, "back"))
        binding.imgFront.setImageBitmap(front)
        binding.imgBack.setImageBitmap(back)
        binding.imgBack.visibility = if (back == null) View.GONE else View.VISIBLE
        binding.noBackText.visibility = if (back == null) View.VISIBLE else View.GONE
        binding.btnBack.text = if (back == null) "Scan back side" else "Rescan back side"
    }

    companion object {
        const val EXTRA_ID = "card_id"
        const val EXTRA_SCAN_BACK = "scan_back"
    }
}
