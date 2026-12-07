package com.travelogue.app.ui.navigation

import android.content.Intent
import com.travelogue.app.data.sync.TripNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Something the app was opened for from outside: a notification about a trip, or an invite link. */
sealed interface AppLink {
    data class OpenTrip(val tripId: Long) : AppLink
    /** Home, where invitations and notices about shared trips wait. */
    data object OpenHome : AppLink
    data class JoinTrip(val code: String) : AppLink
}

/** Holds the latest link until [AppRoot] handles it. */
object AppLinks {
    private val _pending = MutableStateFlow<AppLink?>(null)
    val pending: StateFlow<AppLink?> = _pending

    fun handled() { _pending.value = null }

    /** Asks [AppRoot] to go somewhere, e.g. to a trip right after joining it. */
    fun open(link: AppLink) { _pending.value = link }

    /** Reads an intent from a notification or an invite link. */
    fun offer(intent: Intent?) {
        intent ?: return
        intent.getLongExtra(TripNotifier.EXTRA_TRIP_ID, -1L).takeIf { it > 0 }?.let {
            _pending.value = AppLink.OpenTrip(it)
            intent.removeExtra(TripNotifier.EXTRA_TRIP_ID)
            return
        }
        if (intent.getBooleanExtra(TripNotifier.EXTRA_OPEN_HOME, false)) {
            _pending.value = AppLink.OpenHome
            intent.removeExtra(TripNotifier.EXTRA_OPEN_HOME)
            return
        }
        val data = intent.data ?: return
        val code = when {
            // travelogue://join/<code>
            data.scheme == "travelogue" && data.host == "join" -> data.lastPathSegment ?: data.getQueryParameter("code")
            // https://kiranbchitari.github.io/Travelogue/join.html?code=<code>
            data.scheme == "https" -> data.getQueryParameter("code")
            else -> null
        }?.trim()?.lowercase()?.takeIf { INVITE_CODE.matches(it) } ?: return
        _pending.value = AppLink.JoinTrip(code)
        intent.data = null
    }

    /** The web address shared for an invite link; the page opens the app, or the Play Store. */
    fun inviteUrl(code: String) = "https://kiranbchitari.github.io/Travelogue/join.html?code=$code"

    private val INVITE_CODE = Regex("^[a-z0-9]{6,32}$")
}
