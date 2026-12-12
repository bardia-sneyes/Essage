package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Test

class StopAdsTest {
    private val rules = RuleCategorizer()
    private fun can(sender: String, body: String) = StopAds.canReply(sender, body, rules)

    @Test
    fun theFooterInItsUsualForms() {
        for (yes in listOf("حراج پاییزه\nلغو11", "حراج لغو 11", "حراج لغو: 11", "حراج لغو۱۱", "حراج لغو١١")) assertEquals(yes, true, StopAds.hasFooter(yes))
        for (no in listOf("حراج پاییزه", "نوبت شما لغو شد", "لغو 111", "لغو سفارش تا ساعت 11")) assertEquals(no, false, StopAds.hasFooter(no))
    }

    @Test
    fun onlyBulkLinesAreAnswered() {
        val ad = "حراج پاییزه فروشگاه نمونه تا ۵۰٪ تخفیف لغو11"
        for (bulk in listOf("+98300012345", "+9850001234567", "+989990012345", "09982012345", "+9890001234")) assertEquals(bulk, true, can(bulk, ad))
        for (other in listOf("+989121230001", "09351230001", "NEMOONE", "", "+14155550100")) assertEquals(other, false, can(other, ad))
        assertEquals("no footer", false, can("+98300012345", "حراج پاییزه"))
    }

    @Test
    fun aScamIsNotAnswered() {
        assertEquals(false, can("+98300012345", "ابلاغیه قضایی شما صادر شد: https://nemoone.ir/a لغو11"))
        assertEquals(false, can("+98300012345", "شما برنده قرعه کشی شدید! همین حالا کلیک کنید و اطلاعات کارت را وارد کنید: bit.ly/nmv1 لغو11"))
    }

    @Test
    fun theReplyIsNoConversation() {
        for (yes in listOf("11", " ۱۱ ", "١١")) assertEquals(yes, true, StopAds.isReply(yes))
        for (no in listOf("", "111", "11 لطفا", "سلام")) assertEquals(no, false, StopAds.isReply(no))
    }
}
