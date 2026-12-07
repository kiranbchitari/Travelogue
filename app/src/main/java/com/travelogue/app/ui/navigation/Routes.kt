package com.travelogue.app.ui.navigation

import kotlinx.serialization.Serializable

// Top-level tabs
@Serializable data object HomeRoute
@Serializable data object TripsRoute
@Serializable data object ExpensesRoute
@Serializable data object MemoriesRoute
@Serializable data object SettingsRoute

// Trips
/** [startDay]/[endDay] are epoch days that prefill a new trip's dates (0 = not set). */
@Serializable data class TripEditorRoute(val tripId: Long = 0, val startDay: Long = 0, val endDay: Long = 0)
/** [fromNotification]: opened from one line of the Notifications list, so the trip's other new activity stays new. */
@Serializable data class TripDetailRoute(val tripId: Long, val tab: Int = 0, val fromNotification: Boolean = false)
@Serializable data class TripFinanceRoute(val tripId: Long)
@Serializable data class TripTimelineRoute(val tripId: Long)
@Serializable data class TripRouteMapRoute(val tripId: Long)
@Serializable data class TripGalleryRoute(val tripId: Long)
@Serializable data class TripSharingRoute(val tripId: Long)
/** Joining a shared trip from an invite link. */
@Serializable data class JoinTripRoute(val code: String)

/** Everything that happened on shared trips, invitations included. */
@Serializable data object NotificationsRoute

// Account
/** [setup]: the step right after the first sign-in ("Skip for now" instead of back). */
@Serializable data class ProfileRoute(val setup: Boolean = false)

// Records inside a trip (id = 0 means "new")
/** [day] (an epoch day, 0 for none) is the date a new record starts on, when it is not simply today. Hotels, places and diary entries take it too. */
@Serializable data class ExpenseEditorRoute(val tripId: Long, val expenseId: Long = 0, val day: Long = 0)
@Serializable data class ActivityEditorRoute(val tripId: Long, val activityId: Long = 0, val dayId: Long = 0)
@Serializable data class HotelEditorRoute(val tripId: Long, val hotelId: Long = 0, val day: Long = 0)
@Serializable data class HotelDetailRoute(val hotelId: Long)
@Serializable data class PlaceEditorRoute(val tripId: Long, val placeId: Long = 0, val day: Long = 0)
@Serializable data class PlaceDetailRoute(val placeId: Long)
@Serializable data class BookingEditorRoute(val tripId: Long, val bookingId: Long = 0)
@Serializable data class ContactEditorRoute(val tripId: Long, val contactId: Long = 0)
/** [day] as in [ExpenseEditorRoute]: the date a new entry starts on. */
@Serializable data class DiaryEditorRoute(val tripId: Long, val entryId: Long = 0, val day: Long = 0)
@Serializable data class DiaryDetailRoute(val entryId: Long)

/** tripId = 0 shows photos from all trips. */
@Serializable data class PhotoViewerRoute(val tripId: Long, val photoId: Long, val favouritesOnly: Boolean = false)

/** Calendar of the user's and their partner's days off. */
@Serializable data object HolidayPlannerRoute

// Settings
@Serializable data object ManageCategoriesRoute
@Serializable data object ManageTravellersRoute
@Serializable data object ExchangeRatesRoute
@Serializable data object BackupRoute

/** Tab indices of the trip detail screen. */
object TripTab {
    const val OVERVIEW = 0
    const val ITINERARY = 1
    const val EXPENSES = 2
    const val PLACES = 3
    const val HOTELS = 4
    const val BOOKINGS = 5
    const val CONTACTS = 6
    const val DIARY = 7
    val titles = listOf("Overview", "Itinerary", "Expenses", "Places", "Hotels", "Bookings", "Contacts", "Diary")
}
