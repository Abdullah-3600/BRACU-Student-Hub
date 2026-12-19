package com.bracu.studenthub.feature

import android.content.Intent
import android.net.Uri

/** Wallet of the student's cards (ID, library card...). Each card is scanned with the camera, front and optionally back. */
class CardsActivity : ListScreenActivity() {
    override val screenTitle = "My Cards"
    override val emptyText = "No cards saved yet."

    private var pendingLabel: String? = null

    private val scan = CardScan(this) { uri -> onScanned(uri) }

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = "Add a card"
        val cards = CardStore.list(this)
        val rows = mutableListOf<RowItem>()
        rows += RowItem("SAVED ON THIS PHONE ONLY", header = true)
        if (cards.isEmpty()) {
            rows += RowItem("No cards yet", "Tap the button below, scan the front of your card, then the back if it has one.")
        }
        cards.forEach { c ->
            rows += RowItem(
                title = c.label,
                subtitle = "Front saved" + if (c.hasBack) " • Back saved" else " • No back side yet",
                onClick = { startActivity(Intent(this, CardViewActivity::class.java).putExtra(CardViewActivity.EXTRA_ID, c.id)) },
            )
        }
        return FOutcome.Ok(rows)
    }

    override fun onAddClicked() {
        showForm(
            title = "New card",
            fields = listOf(FormField("label", "Card name (e.g. BRACU ID, Library card)")),
            positive = "Scan front",
        ) { v, close ->
            val label = v["label"].orEmpty()
            if (label.isBlank()) {
                toast("Give the card a name")
                close(false)
                return@showForm
            }
            pendingLabel = label.take(40)
            close(true)
            scan.start()
        }
    }

    private fun onScanned(uri: Uri) {
        val label = pendingLabel ?: return
        pendingLabel = null
        val card = CardStore.addCard(this, label, uri)
        if (card == null) {
            toast("Could not save the image")
            return
        }
        reload()
        confirmAction("Scan the back?", "Front of \"$label\" is saved. Does the card have a back side you want to keep?", "Scan back") {
            startActivity(
                Intent(this, CardViewActivity::class.java)
                    .putExtra(CardViewActivity.EXTRA_ID, card.id)
                    .putExtra(CardViewActivity.EXTRA_SCAN_BACK, true),
            )
        }
    }
}
