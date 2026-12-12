package com.analectaday

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("analect", Context.MODE_PRIVATE)

    var favourites: Set<String>
        get() = sp.getStringSet("favs", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("favs", v) }

    var showZh: Boolean
        get() = sp.getBoolean("showZh", true)
        set(v) = sp.edit { putBoolean("showZh", v) }

    var notifyEnabled: Boolean
        get() = sp.getBoolean("notifyEnabled", false)
        set(v) = sp.edit { putBoolean("notifyEnabled", v) }

    var notifyHour: Int
        get() = sp.getInt("notifyHour", 8)
        set(v) = sp.edit { putInt("notifyHour", v) }

    var notifyMinute: Int
        get() = sp.getInt("notifyMinute", 0)
        set(v) = sp.edit { putInt("notifyMinute", v) }

    /** Whether we've already offered notifications on first launch. */
    var askedOnce: Boolean
        get() = sp.getBoolean("askedOnce", false)
        set(v) = sp.edit { putBoolean("askedOnce", v) }

    /** Epoch day of the last notification posted, so one day never gets two. */
    var lastNotifiedDay: Long
        get() = sp.getLong("lastNotifiedDay", Long.MIN_VALUE)
        set(v) = sp.edit { putLong("lastNotifiedDay", v) }
}
