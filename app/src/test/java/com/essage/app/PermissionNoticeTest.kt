package com.essage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionNoticeTest {
    private val none = emptySet<PermissionNotice>()

    @Test
    fun nothingWhenEverythingIsOn() {
        assertNull(PermissionNotice.next(notificationsOn = true, contactsGranted = true, dismissed = none))
    }

    @Test
    fun notificationsComeBeforeContacts() {
        assertEquals(PermissionNotice.Notifications, PermissionNotice.next(false, false, none))
        assertEquals(PermissionNotice.Contacts, PermissionNotice.next(true, false, none))
    }

    @Test
    fun aDismissedNoticeStaysQuiet() {
        assertEquals(PermissionNotice.Contacts, PermissionNotice.next(false, false, setOf(PermissionNotice.Notifications)))
        assertNull(PermissionNotice.next(false, false, PermissionNotice.entries.toSet()))
    }
}
