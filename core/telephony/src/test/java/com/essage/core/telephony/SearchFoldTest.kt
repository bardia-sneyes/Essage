package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFoldTest {
    @Test
    fun `arabic yeh and kaf become persian`() {
        assertEquals("کتاب علی", SearchFold.fold("كتاب علي"))
        assertEquals("کتاب علی", SearchFold.fold("کتاب علی"))
    }

    @Test
    fun `digits of every script become ascii`() {
        assertEquals("0123456789", SearchFold.fold("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("0123456789", SearchFold.fold("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("کد 1234", SearchFold.fold("کد ۱۲۳۴"))
    }

    @Test
    fun `zero width non-joiner is dropped`() {
        assertEquals("میخواهم", SearchFold.fold("می‌خواهم"))
    }

    @Test
    fun `other text is unchanged`() {
        assertEquals("Hello 50% off", SearchFold.fold("Hello 50% off"))
        assertEquals("", SearchFold.fold("‌"))
    }

    @Test
    fun `column expression only folds what the query can be affected by`() {
        val plain = SearchFold.columnExpression("body", "hello")
        assertTrue(plain.startsWith("REPLACE(body,"))
        assertFalse(plain.contains("ي"))
        assertFalse(plain.contains("٠"))

        val letters = SearchFold.columnExpression("body", "علی")
        assertTrue(letters.contains("'ي', 'ی'"))
        assertFalse(letters.contains("'ك'"))

        val digits = SearchFold.columnExpression("body", "1234")
        assertTrue(digits.contains("'۱', '1'"))
        assertTrue(digits.contains("'١', '1'"))
    }
}
