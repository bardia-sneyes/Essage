package com.essage.app.settings

import androidx.annotation.StringRes
import com.essage.app.R
import com.essage.core.telephony.SimCard
import java.text.Normalizer

/** The pages Settings opens from its first screen, one per category. */
enum class SettingsPage(val route: String, @StringRes val title: Int, @StringRes val summary: Int) {
    Appearance("appearance", R.string.set_section_appearance, R.string.set_page_appearance_summary),
    Messages("messages", R.string.set_section_messages, R.string.set_page_messages_summary),
    Codes("codes", R.string.set_section_codes, R.string.set_page_codes_summary),
    Money("money", R.string.money_title, R.string.set_page_money_summary),
    Spam("spam", R.string.set_page_spam, R.string.set_page_spam_summary),
    Privacy("privacy", R.string.set_page_privacy, R.string.set_page_privacy_summary),
    Storage("storage", R.string.set_page_storage, R.string.set_page_storage_summary),
    About("about", R.string.set_page_about, R.string.set_page_about_summary),
    ;

    companion object {
        fun fromRoute(route: String?): SettingsPage? = entries.firstOrNull { it.route == route }
    }
}

/** What the system reports about permissions, power, roles and SIMs; the defaults hide every warning. */
data class SettingsSystem(
    val canOverlay: Boolean = true,
    val batteryUnrestricted: Boolean = true,
    val isDefault: Boolean = true,
    val sims: List<SimCard> = emptyList(),
    /** The phone has a screen lock, so app lock can be turned on. */
    val canLock: Boolean = true,
    /** Essage's own language; null hides the row (before Android 13). */
    val language: AppLanguage? = null,
    val version: String = "",
)

/**
 * One row Settings search can find: [key] names the row on its [page] (the page scrolls to it
 * and flashes it), or with no page it is a screen of its own, opened by [key] ("starred",
 * "scheduled"). [title] and [detail] are what is searched, in the language on screen.
 */
data class SettingEntry(
    val key: String,
    val page: SettingsPage?,
    @StringRes val title: Int,
    @StringRes val detail: Int? = null,
)

/** Rows Settings search finds, in the order the pages show them. */
object SettingsIndex {
    const val STARRED = "starred"
    const val SCHEDULED = "scheduled"

    fun entries(system: SettingsSystem, starred: Boolean = true): List<SettingEntry> = buildList {
        SettingsPage.entries.forEach { add(SettingEntry("page", it, it.title, it.summary)) }
        val a = SettingsPage.Appearance
        add(SettingEntry("theme", a, R.string.set_theme, R.string.set_theme_detail))
        add(SettingEntry("text_size", a, R.string.set_text_size, R.string.set_text_size_detail))
        if (system.language != null) add(SettingEntry("language", a, R.string.set_language, R.string.set_language_detail))
        val m = SettingsPage.Messages
        add(SettingEntry("delivery_reports", m, R.string.set_delivery_reports, R.string.set_delivery_reports_detail))
        add(SettingEntry("auto_download_mms", m, R.string.set_auto_download_mms, R.string.set_auto_download_mms_detail))
        add(SettingEntry("link_previews", m, R.string.set_link_previews, R.string.set_link_previews_detail))
        if (system.sims.size > 1) add(SettingEntry("default_sim", m, R.string.set_default_sim, R.string.set_default_sim_detail))
        add(SettingEntry("business_names", m, R.string.set_business_names, R.string.set_business_names_detail))
        val c = SettingsPage.Codes
        add(SettingEntry("code_popup", c, R.string.set_code_popup, R.string.set_code_popup_detail))
        if (system.canOverlay) add(SettingEntry("test_popup", c, R.string.set_test_popup, R.string.set_test_popup_detail))
        add(SettingEntry("bank_cards", c, R.string.set_bank_cards, R.string.set_bank_cards_detail))
        add(SettingEntry("bank_minimum", c, R.string.set_bank_minimum, R.string.set_bank_minimum_detail))
        if (system.canOverlay) add(SettingEntry("test_bank_card", c, R.string.set_test_bank_card, R.string.set_test_bank_card_detail))
        add(SettingEntry("auto_copy", c, R.string.set_auto_copy, R.string.set_auto_copy_detail))
        add(SettingEntry("clear_clipboard", c, R.string.set_clear_clipboard, R.string.set_clear_clipboard_detail))
        add(SettingEntry("hide_codes_lock", c, R.string.set_hide_codes_lock, R.string.set_hide_codes_lock_detail))
        add(SettingEntry("codes_out_of_inbox", c, R.string.set_codes_out_of_inbox, R.string.set_codes_out_of_inbox_detail))
        add(SettingEntry("delete_old_codes", c, R.string.set_delete_old_codes, R.string.set_delete_old_codes_detail))
        add(SettingEntry("popup_log", c, R.string.set_popup_log, R.string.set_popup_log_detail))
        val mo = SettingsPage.Money
        add(SettingEntry("money", mo, R.string.set_money, R.string.set_money_detail))
        add(SettingEntry("money_minimum", mo, R.string.set_money_minimum, R.string.set_money_minimum_detail))
        add(SettingEntry("money_deposit_minimum", mo, R.string.set_money_deposit_minimum, R.string.set_money_deposit_minimum_detail))
        add(SettingEntry("money_ask_on_card", mo, R.string.set_money_ask_on_card, R.string.set_money_ask_on_card_detail))
        add(SettingEntry("money_ask_at_unlock", mo, R.string.set_money_ask_at_unlock, R.string.set_money_ask_at_unlock_detail))
        add(SettingEntry("money_accounts", mo, R.string.set_money_accounts, R.string.set_money_accounts_detail))
        add(SettingEntry("money_categories", mo, R.string.set_money_categories, R.string.set_money_categories_detail))
        add(SettingEntry("money_rules", mo, R.string.set_money_rules, R.string.set_money_rules_detail))
        add(SettingEntry("money_limits", mo, R.string.set_money_limits, R.string.set_money_limits_detail))
        add(SettingEntry("money_month_start", mo, R.string.set_money_month_start, R.string.set_money_month_start_detail))
        add(SettingEntry("money_count_people", mo, R.string.set_money_count_people, R.string.set_money_count_people_detail))
        add(SettingEntry("money_auto_sales", mo, R.string.set_money_auto_sales, R.string.set_money_auto_sales_detail))
        add(SettingEntry("money_export", mo, R.string.set_money_export, R.string.set_money_export_detail))
        add(SettingEntry("money_banks", mo, R.string.set_money_banks, R.string.set_money_banks_detail))
        add(SettingEntry("money_clear", mo, R.string.set_money_clear, R.string.set_money_clear_detail))
        val s = SettingsPage.Spam
        add(SettingEntry("spam_filters", s, R.string.set_spam_filters, R.string.set_spam_filters_detail))
        add(SettingEntry("blocked_numbers", s, R.string.set_blocked_numbers, R.string.set_blocked_numbers_detail))
        add(SettingEntry("delete_spam", s, R.string.set_delete_spam, R.string.set_delete_spam_detail))
        val p = SettingsPage.Privacy
        add(SettingEntry("app_lock", p, R.string.set_app_lock, R.string.set_app_lock_detail))
        add(SettingEntry("lock_again", p, R.string.set_lock_again, R.string.set_lock_again_detail))
        add(SettingEntry("notification_text", p, R.string.set_notification_text, R.string.set_notification_text_detail))
        val st = SettingsPage.Storage
        add(SettingEntry("backup", st, R.string.set_section_backup, R.string.set_backup_intro))
        add(SettingEntry("backup_media", st, R.string.set_backup_include_media, R.string.set_backup_include_media_detail))
        add(SettingEntry("analysis_export", st, R.string.set_backup_analysis_export, R.string.set_backup_analysis_detail))
        add(SettingEntry("delete_old_messages", st, R.string.set_delete_old_messages, R.string.set_delete_old_messages_detail))
        val ab = SettingsPage.About
        add(SettingEntry("updates", ab, R.string.upd_title, R.string.upd_search_detail))
        add(SettingEntry("auto_update", ab, R.string.upd_auto, R.string.upd_auto_detail))
        add(SettingEntry("default_app", ab, R.string.set_section_default, R.string.set_is_default_detail))
        add(SettingEntry("creator", ab, R.string.about_made_by, R.string.about_creator_name))
        add(SettingEntry("github", ab, R.string.about_github, R.string.about_creator_name))
        add(SettingEntry("linkedin", ab, R.string.about_linkedin, R.string.about_creator_name))
        if (starred) add(SettingEntry(STARRED, null, R.string.set_starred, R.string.set_starred_detail))
        add(SettingEntry(SCHEDULED, null, R.string.set_scheduled_messages, R.string.set_scheduled_messages_detail))
    }
}

/**
 * Matching for Settings search, forgiving the ways Persian is typed: Arabic and Persian forms of
 * ی and ک, the zero-width non-joiner (یک‌بار, یکبار and یک بار all match), short vowel marks
 * and hamza (ـهٔ), Persian and Arabic digits, and case and accents in English.
 */
object SettingsSearch {
    /**
     * Whether every word of [query] starts a word of [text] ("clip" finds "clipboard", "lock" doesn't
     * find "blocking"). A word may run across spaces, so "onetime" finds "one-time" and "یکبار"
     * finds "یک بار". A blank query matches nothing.
     */
    fun matches(query: String, text: String): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        val haystack = normalize(text).split(' ').filter { it.isNotEmpty() }
        // Each word of the text with the ones after it run together: "one time codes" gives
        // "onetimecodes", "timecodes" and "codes".
        val runs = haystack.indices.map { i -> haystack.subList(i, haystack.size).joinToString("") }
        // Spaces typed inside a word ("یک بار" for یک‌بار) are forgiven too.
        return words.all { word -> runs.any { it.startsWith(word) } } || runs.any { it.startsWith(words.joinToString("")) }
    }

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                // Combining marks: Latin accents, Arabic short vowels, the hamza of ـهٔ, superscript alef.
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                ch == '‌' || ch == '‍' || ch == '‏' || ch == '‎' || ch == 'ـ' -> Unit
                ch == 'ي' || ch == 'ى' || ch == 'ئ' -> out.append('ی')
                ch == 'ك' -> out.append('ک')
                ch == 'ة' || ch == 'ۀ' -> out.append('ه')
                ch == 'أ' || ch == 'إ' || ch == 'آ' -> out.append('ا')
                ch in '۰'..'۹' -> out.append('0' + (ch - '۰'))
                ch in '٠'..'٩' -> out.append('0' + (ch - '٠'))
                ch.isWhitespace() || ch == '-' -> out.append(' ')
                else -> out.append(ch.lowercaseChar())
            }
        }
        return out.toString().replace(Regex(" +"), " ").trim()
    }
}
