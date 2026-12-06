package com.essage.core.telephony

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms

/** [DefaultSmsRole] backed by [RoleManager] (API 29+). */
internal class RoleManagerDefaultSmsRole(private val context: Context) : DefaultSmsRole {

    private val roleManager: RoleManager?
        get() = context.getSystemService(RoleManager::class.java)

    override fun isDefault(): Boolean {
        val manager = roleManager
            ?: return Sms.getDefaultSmsPackage(context) == context.packageName
        return manager.isRoleAvailable(RoleManager.ROLE_SMS) &&
            manager.isRoleHeld(RoleManager.ROLE_SMS)
    }

    override fun requestIntent(): Intent {
        val manager = roleManager
        if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_SMS)) {
            return manager.createRequestRoleIntent(RoleManager.ROLE_SMS)
        }
        return Intent(Sms.Intents.ACTION_CHANGE_DEFAULT)
            .putExtra(Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
    }

    override fun canRequest(): Boolean {
        val manager = roleManager
        if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_SMS)) return true
        // The old overlay lives in the system; launching it blindly throws when a build lacks it.
        return context.packageManager.queryIntentActivities(requestIntent(), 0).isNotEmpty()
    }
}
