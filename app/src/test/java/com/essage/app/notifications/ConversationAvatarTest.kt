package com.essage.app.notifications

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Color
import androidx.core.graphics.drawable.IconCompat
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class ConversationAvatarTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun spec_usesInitials() {
        assertEquals("AL", ConversationAvatar.spec("Ada Lovelace").initials)
        assertEquals("M", ConversationAvatar.spec("Mom").initials)
        assertEquals("#", ConversationAvatar.spec("+1 555 0100").initials)
        assertEquals("ب", ConversationAvatar.spec("بردیا").initials)
    }

    @Test
    fun spec_isMonochromeAndStable() {
        val spec = ConversationAvatar.spec("Ada Lovelace")
        assertEquals(spec, ConversationAvatar.spec("  ada lovelace "))
        for (argb in listOf(spec.startArgb, spec.endArgb)) {
            assertEquals(255, Color.alpha(argb))
            // Gray: every channel within a few steps of the others.
            val channels = listOf(Color.red(argb), Color.green(argb), Color.blue(argb))
            assertTrue("$channels is not gray", channels.max() - channels.min() <= 12)
        }
    }

    @Test
    fun initials_fitInsideTheSafeZone() {
        val size = 324
        val text = ConversationAvatar.initialsTextSize(size)
        val safe = size * ConversationAvatar.SAFE_ZONE_DP / ConversationAvatar.ADAPTIVE_SIZE_DP.toFloat()
        assertTrue(text > 0f)
        assertTrue(text < safe / 2f)
    }

    @Test
    fun render_fillsTheWholeSquareAndDrawsInitials() {
        val spec = ConversationAvatar.spec("Ada Lovelace")
        val bitmap = ConversationAvatar.render(spec, 216)
        assertEquals(216, bitmap.width)
        assertEquals(216, bitmap.height)
        // Full bleed: even the corners are opaque gradient.
        assertEquals(255, Color.alpha(bitmap.getPixel(0, 0)))
        assertEquals(255, Color.alpha(bitmap.getPixel(215, 215)))
        // White initials somewhere in the middle row.
        val middle = (0 until 216).map { bitmap.getPixel(it, 108) }
        assertTrue(middle.any { Color.red(it) > 200 && Color.green(it) > 200 && Color.blue(it) > 200 })
    }

    @Test
    fun icon_isAnAdaptiveBitmap() {
        val icon = ConversationAvatar.icon(context, "Ada Lovelace")
        assertEquals(IconCompat.TYPE_ADAPTIVE_BITMAP, icon.type)
    }

    @Test
    fun person_carriesNameKeyAndIcon() {
        val icon = ConversationAvatar.icon(context, "Ada")
        val person = ConversationAvatar.person("+15550100", "Ada", icon)
        assertEquals("Ada", person.name)
        assertEquals("+15550100", person.key)
        assertNotNull(person.icon)
    }

    @Test
    fun shortcut_isAConversationThatOpensTheThread() {
        val icon = ConversationAvatar.icon(context, "Ada")
        val info = ConversationShortcuts(context).build(42, "Ada", "+15550100", icon)
        assertEquals(ConversationIds.shortcutId(42), info.id)
        assertEquals(ConversationIds.shortcutId(42), info.locusId?.id)
        assertEquals("Ada", info.shortLabel.toString())
        assertTrue(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION in info.categories.orEmpty())
        assertEquals(42L, info.intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L))
        assertEquals(Intent.ACTION_VIEW, info.intent.action)
    }

    @Test
    fun personKey_isTheAddressOrTheThread() {
        assertEquals("+15550100", ConversationIds.personKey(5, "+15550100"))
        assertEquals(ConversationIds.shortcutId(5), ConversationIds.personKey(5, null))
        assertEquals(ConversationIds.shortcutId(5), ConversationIds.personKey(5, " "))
    }

    @Test
    fun bubbleIntent_targetsTheEmbeddedActivityPerThread() {
        val shortcuts = ConversationShortcuts(context)
        val a = shortcuts.bubbleIntent(1)
        val b = shortcuts.bubbleIntent(2)
        assertEquals(BubbleActivity::class.java.name, a.component?.className)
        assertEquals(1L, a.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L))
        assertNotEquals(a.data, b.data)
    }
}
