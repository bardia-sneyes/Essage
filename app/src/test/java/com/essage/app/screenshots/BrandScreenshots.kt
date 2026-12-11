package com.essage.app.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.remember
import com.essage.app.brands.BrandLogos
import com.essage.app.brands.BrandsError
import com.essage.app.brands.BrandsUi
import com.essage.app.details.DetailsActions
import com.essage.app.details.DetailsContent
import com.essage.app.details.DetailsHeader
import com.essage.app.details.DetailsState
import com.essage.app.details.ThreadContent
import com.essage.app.inbox.InboxContent
import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxUiState
import com.essage.app.search.SearchContent
import com.essage.app.search.SearchUiState
import com.essage.app.settings.AppSettings
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsPageContent
import com.essage.app.settings.SettingsSystem
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import java.io.File
import org.junit.Test
import org.robolectric.annotation.Config

/** Business names and logos, with made-up businesses and logos drawn here. */
class BrandScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val bank = Brand("example-bank", "Example Bank", 0xFFFFFFFF.toInt(), 0xFFF4F4F4.toInt(), logo("bank", 0xFF1565C0.toInt()))
    private val shop = Brand("sample-shop", "Sample Shop", 0xFFE53935.toInt(), 0xFFC62828.toInt(), logo("shop", Color.WHITE))
    private val cafe = Brand("quiet-cafe", "Quiet Cafe", 0xFF00695C.toInt(), 0xFF00695C.toInt(), null)
    private val persianBank = bank.copy(name = "بانک نمونه")

    /** A plain shape in the middle of a see-through square, the way the list's logos are laid out. */
    private fun logo(name: String, argb: Int): String {
        val bitmap = Bitmap.createBitmap(288, 288, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb }
        Canvas(bitmap).apply {
            drawCircle(120f, 144f, 48f, paint)
            drawRoundRect(140f, 96f, 208f, 192f, 16f, 16f, paint)
        }
        val file = File.createTempFile(name, ".png").apply { deleteOnExit() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // In memory before anything is drawn: Robolectric can't decode a picture first on a background thread.
        checkNotNull(BrandLogos.load(file.path))
        return file.path
    }

    private fun settings(name: String, ui: BrandsUi, on: Boolean = true, rtl: Boolean = false) = snap(name, rtl = rtl) {
        SettingsPageContent(
            page = SettingsPage.Messages,
            settings = AppSettings(businessNames = on),
            system = SettingsSystem(),
            actions = SettingsActions(),
            onBack = {},
            brands = ui,
        )
    }

    private val ready = BrandsUi(known = 84, updatedAt = Fakes.now - 2 * Fakes.DAY)

    @Test
    fun settingOff() = settings("brands-settings-off", BrandsUi(), on = false)

    @Test
    fun settingOn() = settings("brands-settings-on", ready)

    @Test
    fun settingFailed() = settings("brands-settings-failed", BrandsUi(error = BrandsError.Offline))

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun settingPersian() = settings("brands-settings-fa", ready, rtl = true)

    private fun details(name: String, person: Recipient, hidden: Brand? = null, rtl: Boolean = false) = snap(name, rtl = rtl) {
        DetailsContent(
            threadId = 7,
            membersHint = 1,
            state = DetailsState(
                header = DetailsHeader(person.label, person.label, null, listOf(person), listOf(person.address), hiddenBrand = hidden),
                content = ThreadContent.of(listOf(Fakes.message("Your card ending 1234 was charged", 30 * Fakes.DAY, address = person.address))),
            ),
            actions = remember {
                DetailsActions(
                    onCall = {}, onContact = {}, onCopy = {}, onRename = {}, onToggleMute = {}, onTogglePin = {},
                    onToggleArchive = {}, onNotifications = {}, onBubble = {}, onBlock = {}, onSpam = {}, onDelete = {},
                    onMember = {}, onOpenMedia = {}, onOpenFile = {}, onOpenLink = {},
                )
            },
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
        )
    }

    @Test
    fun detailsNamed() = details("brands-details", Recipient("+98700012", null, null, bank))

    @Test
    fun detailsNumberInstead() = details("brands-details-number", Recipient("+98700012", null, null), hidden = bank)

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun detailsPersian() = details("brands-details-fa", Recipient("+98700012", null, null, persianBank), rtl = true)

    @Test
    fun search() = snap("brands-search") {
        val people = listOf(bank to "+98700012", shop to "4321", cafe to "QUIETCAFE").mapIndexed { i, (brand, address) ->
            Conversation(i + 1L, listOf(Recipient(address, null, null, brand)), "", Fakes.now, 0)
        }
        SearchContent(state = SearchUiState(query = "a", people = people, resultsFor = "a"), onBack = {}, onQueryChange = {}, onOpenConversation = { _, _, _, _ -> })
    }

    /** Business rows next to a contact, a group and a bare number; the first is unread. */
    @Test
    fun inbox() = snap("brands-inbox") {
        fun row(id: Long, snippet: String, unread: Int, vararg people: Recipient) =
            InboxItem(Conversation(id, people.toList(), snippet, Fakes.now - id * Fakes.HOUR, unread), null, MessageCategory.Personal)
        InboxContent(
            state = InboxUiState(
                loading = false,
                now = Fakes.now,
                items = listOf(
                    row(1, "Your card ending 1234 was charged", 1, Recipient("+98700012", null, null, bank)),
                    row(2, "Your order is on its way", 0, Recipient("4321", null, null, shop)),
                    row(3, "See you at 11", 0, Fakes.person("Mara Okafor", "+15551230001")),
                    row(4, "Your table is booked", 2, Recipient("QUIETCAFE", null, null, cafe)),
                    row(5, "Who is this?", 0, Fakes.person(null, "+15551230003")),
                ),
            ),
            snackbar = remember { EssageSnackbarHostState() },
            onOpenConversation = { _, _ -> },
            onNewMessage = {},
            onOpenSettings = {},
            onOpenSearch = {},
            onOpenArchived = {},
            onSelectFilter = {},
            onLongPress = {},
            onArchive = {},
            onDelete = {},
        )
    }
}
