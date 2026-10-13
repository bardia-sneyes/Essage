package com.essage.app.lock

import com.essage.app.settings.AppSettings
import com.essage.app.settings.LockAfter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private var now = 0L
    private var settings = AppSettings(appLock = true, lockAfter = LockAfter.OneMinute)
    private val lock = AppLock({ settings }, { now })

    @Test
    fun startsLockedWhenOn() {
        assertTrue(lock.locked.value)
        assertFalse(AppLock({ AppSettings() }, { 0L }).locked.value)
    }

    @Test
    fun locksAgainOnlyAfterTheChosenTime() {
        lock.unlock()
        lock.onBackground()
        now += 30_000
        lock.onForeground()
        assertFalse(lock.locked.value)
        lock.onBackground()
        now += 60_000
        lock.onForeground()
        assertTrue(lock.locked.value)
    }

    @Test
    fun immediatelyLocksOnAnyReturn() {
        settings = settings.copy(lockAfter = LockAfter.Immediately)
        lock.unlock()
        lock.onBackground()
        lock.onForeground()
        assertTrue(lock.locked.value)
    }

    @Test
    fun turningItOffUnlocks() {
        settings = settings.copy(appLock = false)
        lock.onSettingChanged(false)
        assertFalse(lock.locked.value)
        lock.onBackground()
        now += 3_600_000
        lock.onForeground()
        assertFalse(lock.locked.value)
    }
}
