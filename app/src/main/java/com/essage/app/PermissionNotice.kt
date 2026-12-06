package com.essage.app

/** What Essage tells the user to switch back on: something they refused, or later revoked. */
internal enum class PermissionNotice {
    /** Notifications are off for the app (the permission was refused, or the system setting is off). */
    Notifications,

    /** Without contacts, names show as phone numbers. */
    Contacts,
    ;

    companion object {
        /**
         * The one notice to show now, or null. A notice the user already dismissed stays quiet
         * until its permission has been back on and gone again (the caller clears it then).
         */
        fun next(notificationsOn: Boolean, contactsGranted: Boolean, dismissed: Set<PermissionNotice>): PermissionNotice? =
            listOf(Notifications to !notificationsOn, Contacts to !contactsGranted)
                .firstOrNull { (notice, missing) -> missing && notice !in dismissed }
                ?.first
    }
}
