package com.travelogue.app.ui.navigation

import androidx.compose.runtime.Stable
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import com.travelogue.app.data.sync.ActivityEntry
import java.time.LocalDate

/**
 * Navigation actions available to every screen. Screens never touch the NavController directly,
 * which keeps routes in one place.
 */
@Stable
class Nav(val controller: NavHostController) {
    fun back() {
        // While a screen is already animating out it is no longer RESUMED; a second tap on back or
        // save in that window must not pop the screen underneath as well.
        if (controller.currentBackStackEntry?.lifecycle?.currentState != Lifecycle.State.RESUMED) return
        if (controller.previousBackStackEntry != null) controller.popBackStack()
    }

    private fun go(route: Any) = controller.navigate(route) { launchSingleTop = true }

    /** Switches bottom-bar tab, preserving each tab's state. */
    fun tab(route: Any) = controller.navigate(route) {
        popUpTo(controller.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun newTrip() = go(TripEditorRoute())
    /** A new trip with its dates already filled in, e.g. from a break found in the holiday planner. */
    fun planTrip(start: LocalDate, end: LocalDate) = go(TripEditorRoute(startDay = start.toEpochDay(), endDay = end.toEpochDay()))
    fun holidays() = go(HolidayPlannerRoute)
    fun editTrip(tripId: Long) = go(TripEditorRoute(tripId))
    fun trip(tripId: Long, tab: Int = TripTab.OVERVIEW, fromNotification: Boolean = false) = go(TripDetailRoute(tripId, tab, fromNotification))
    fun tripFinance(tripId: Long) = go(TripFinanceRoute(tripId))
    fun tripTimeline(tripId: Long) = go(TripTimelineRoute(tripId))
    fun tripRoute(tripId: Long) = go(TripRouteMapRoute(tripId))
    fun tripGallery(tripId: Long) = go(TripGalleryRoute(tripId))
    fun tripSharing(tripId: Long) = go(TripSharingRoute(tripId))
    fun joinTrip(code: String) = go(JoinTripRoute(code))

    fun notifications() = go(NotificationsRoute)

    /** The page a line of trip activity is about: "Priya added 3 photos" opens that trip's gallery. */
    fun openActivity(e: ActivityEntry) = when (e.table) {
        "trip_photos" -> tripGallery(e.tripId)
        "places" -> trip(e.tripId, TripTab.PLACES, fromNotification = true)
        "diary_entries" -> trip(e.tripId, TripTab.DIARY, fromNotification = true)
        "expenses" -> trip(e.tripId, TripTab.EXPENSES, fromNotification = true)
        "hotels" -> trip(e.tripId, TripTab.HOTELS, fromNotification = true)
        "bookings", "documents" -> trip(e.tripId, TripTab.BOOKINGS, fromNotification = true)
        "itinerary_activities" -> trip(e.tripId, TripTab.ITINERARY, fromNotification = true)
        // Someone joined or left: the people on the trip.
        else -> tripSharing(e.tripId)
    }

    fun profile() = go(ProfileRoute())

    /** The profile step right after the first sign-in on this phone. */
    fun profileSetup() = go(ProfileRoute(setup = true))

    /** After joining from an invite link, replace the join screen with the trip. */
    fun replaceJoinWithTrip(tripId: Long) = controller.navigate(TripDetailRoute(tripId)) {
        popUpTo<JoinTripRoute> { inclusive = true }
        launchSingleTop = true
    }

    /** After leaving a shared trip it is gone from this phone: close its screens. */
    fun leftTrip() {
        if (!controller.popBackStack<TripDetailRoute>(inclusive = true)) back()
    }

    /** After creating a trip, replace the editor with the new trip's detail screen. */
    fun replaceWithTrip(tripId: Long) = controller.navigate(TripDetailRoute(tripId)) {
        popUpTo<TripEditorRoute> { inclusive = true }
    }

    /** [day] sets the date of a new expense, diary entry, place or hotel stay (Trip mode, when looking at another day). */
    fun expenseEditor(tripId: Long, expenseId: Long = 0, day: LocalDate? = null) = go(ExpenseEditorRoute(tripId, expenseId, day?.toEpochDay() ?: 0))
    fun activityEditor(tripId: Long, activityId: Long = 0, dayId: Long = 0) = go(ActivityEditorRoute(tripId, activityId, dayId))
    fun hotelEditor(tripId: Long, hotelId: Long = 0, day: LocalDate? = null) = go(HotelEditorRoute(tripId, hotelId, day?.toEpochDay() ?: 0))
    fun hotel(hotelId: Long) = go(HotelDetailRoute(hotelId))
    fun placeEditor(tripId: Long, placeId: Long = 0, day: LocalDate? = null) = go(PlaceEditorRoute(tripId, placeId, day?.toEpochDay() ?: 0))
    fun place(placeId: Long) = go(PlaceDetailRoute(placeId))
    fun bookingEditor(tripId: Long, bookingId: Long = 0) = go(BookingEditorRoute(tripId, bookingId))
    fun contactEditor(tripId: Long, contactId: Long = 0) = go(ContactEditorRoute(tripId, contactId))
    fun diaryEditor(tripId: Long, entryId: Long = 0, day: LocalDate? = null) = go(DiaryEditorRoute(tripId, entryId, day?.toEpochDay() ?: 0))
    fun diaryEntry(entryId: Long) = go(DiaryDetailRoute(entryId))
    fun photo(tripId: Long, photoId: Long, favouritesOnly: Boolean = false) = go(PhotoViewerRoute(tripId, photoId, favouritesOnly))

    fun categories() = go(ManageCategoriesRoute)
    fun travellers() = go(ManageTravellersRoute)
    fun exchangeRates() = go(ExchangeRatesRoute)
    fun backup() = go(BackupRoute)
}
