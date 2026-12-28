package com.essage.app.discounts

import android.app.Application
import android.content.Intent
import com.essage.app.LaunchRequest
import com.essage.app.MainActivity
import com.essage.app.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DiscountShortcutTest {
    private val context get() = RuntimeEnvironment.getApplication()

    /** A shortcut that names another package is silently dropped by the launcher. */
    @Test
    fun `the shortcuts open Discounts and Financials in the installed app`() {
        val xml = context.resources.getXml(R.xml.shortcuts)
        val opened = ArrayList<LaunchRequest?>()
        while (xml.next() != XmlPullParser.END_DOCUMENT) if (xml.eventType == XmlPullParser.START_TAG && xml.name == "intent") {
            assertEquals(context.packageName, xml.getAttributeValue(ANDROID, "targetPackage"))
            assertEquals(MainActivity::class.java.name, xml.getAttributeValue(ANDROID, "targetClass"))
            opened += LaunchRequest.from(Intent(xml.getAttributeValue(ANDROID, "action")))
        }
        assertEquals(setOf(LaunchRequest.Discounts, LaunchRequest.Financials), opened.toSet())
        assertNotNull(context.getDrawable(R.drawable.ic_shortcut_discounts))
        assertNotNull(context.getDrawable(R.drawable.ic_shortcut_financials))
    }

    @Test
    fun `the copy for com_essage_debug only differs in the package`() {
        fun lines(set: String) = File("src/$set/res/xml/shortcuts.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "").lines().filter { it.isNotBlank() }
        assertEquals(lines("main").map { it.replace("\"com.essage\"", "\"com.essage.debug\"") }, lines("suffixed"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
