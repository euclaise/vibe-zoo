package com.analectaday

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.time.LocalDate

sealed interface Mode {
    data class Day(val offset: Int) : Mode
    data class Single(val passage: Passage, val label: String) : Mode
}

class AppState(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val library: Library = Library.get(app)

    var today by mutableStateOf(LocalDate.now())
    var mode: Mode by mutableStateOf(Mode.Day(0))
    var favourites by mutableStateOf(prefs.favourites)
        private set
    var showZh by mutableStateOf(prefs.showZh)
        private set

    // Notification settings mirrored as state so the UI updates.
    var notifyEnabled by mutableStateOf(prefs.notifyEnabled)
        private set
    var notifyHour by mutableIntStateOf(prefs.notifyHour)
        private set
    var notifyMinute by mutableIntStateOf(prefs.notifyMinute)
        private set
    var canPost by mutableStateOf(DailyNotifier.hasPostPermission(app))
    var canExact by mutableStateOf(DailyNotifier.canExact(app))

    /** Bumped when the reading view should be brought into view (e.g. opened from a notification). */
    var scrollToTop by mutableIntStateOf(0)
        private set

    var message by mutableStateOf("")
    var messageSeq by mutableIntStateOf(0)

    val current: Passage
        get() = when (val m = mode) {
            is Mode.Day -> library.forDay(today.plusDays(m.offset.toLong()))
            is Mode.Single -> m.passage
        }

    fun say(text: String) { message = text; messageSeq++ }

    /** Called on resume: the date may have rolled over, permissions may have changed. */
    fun refresh() {
        today = LocalDate.now()
        val ctx = getApplication<Application>()
        canPost = DailyNotifier.hasPostPermission(ctx)
        canExact = DailyNotifier.canExact(ctx)
        if (notifyEnabled) DailyNotifier.schedule(ctx)
    }

    fun step(delta: Int) {
        val off = (mode as? Mode.Day)?.offset ?: 0
        mode = Mode.Day(off + delta)
    }
    fun goToday() { mode = Mode.Day(0) }
    fun openEpochDay(epochDay: Long) {
        mode = Mode.Day((epochDay - today.toEpochDay()).toInt())
        scrollToTop++
    }

    fun random() {
        val cur = current
        val all = library.passages
        var p: Passage
        do { p = all.random() } while (p === cur && all.size > 1)
        mode = Mode.Single(p, "Random")
    }
    fun open(p: Passage, label: String) { mode = Mode.Single(p, label) }

    fun toggleFavourite(p: Passage) {
        favourites = if (p.id in favourites) favourites - p.id else favourites + p.id
        prefs.favourites = favourites
    }
    fun toggleZh() { showZh = !showZh; prefs.showZh = showZh }

    fun setNotify(enabled: Boolean) {
        notifyEnabled = enabled
        prefs.notifyEnabled = enabled
        DailyNotifier.schedule(getApplication())
    }
    fun setTime(h: Int, m: Int) {
        notifyHour = h; notifyMinute = m
        prefs.notifyHour = h; prefs.notifyMinute = m
        // A newly chosen time should always fire, even if today's alert already went out.
        prefs.lastNotifiedDay = Long.MIN_VALUE
        DailyNotifier.schedule(getApplication())
    }
}
