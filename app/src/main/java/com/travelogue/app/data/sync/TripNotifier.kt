package com.travelogue.app.data.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.travelogue.app.MainActivity
import com.travelogue.app.R

/**
 * Notifications about shared trips: "Priya added 4 photos to Goa trip", and trips that were taken
 * away. Shown only while the app is in the background; on screen the changes simply appear.
 */
class TripNotifier(private val context: Context) {

    fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyActivity(items: List<TripActivity>) {
        if (!canNotify()) return
        ensureChannel()
        items.forEach { a ->
            val who = when (a.people.size) {
                0 -> "Someone"
                1 -> a.people[0]
                2 -> "${a.people[0]} and ${a.people[1]}"
                else -> "${a.people[0]} and ${a.people.size - 1} others"
            }
            val what = a.added.entries.sortedByDescending { it.value }.joinToString(", ") { (table, n) -> describe(table, n) }
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_travelogue)
                .setContentTitle(a.tripName)
                .setContentText("$who added $what")
                .setStyle(NotificationCompat.BigTextStyle().bigText("$who added $what"))
                .setContentIntent(openTrip(a.tripId))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(TAG, a.tripId.toInt(), n) }
        }
    }

    fun notifyNotice(notice: TripNotice) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_travelogue)
            .setContentTitle(if (notice.reason == TripNotice.DELETED) "Trip deleted" else "Removed from a trip")
            .setContentText(notice.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.message))
            .setContentIntent(openTrip(null))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, notice.id.hashCode(), n) }
    }

    private fun describe(table: String, n: Int): String {
        val (one, many) = when (table) {
            "trip_photos" -> "a photo" to "photos"
            "places" -> "a place" to "places"
            "diary_entries" -> "a diary entry" to "diary entries"
            "expenses" -> "an expense" to "expenses"
            "hotels" -> "a stay" to "stays"
            "bookings" -> "a booking" to "bookings"
            "itinerary_activities" -> "a plan" to "plans"
            "documents" -> "a document" to "documents"
            else -> "an item" to "items"
        }
        return if (n == 1) one else "$n $many"
    }

    private fun openTrip(tripId: Long?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            tripId?.let { putExtra(EXTRA_TRIP_ID, it) }
        }
        return PendingIntent.getActivity(
            context, (tripId ?: 0L).toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Shared trips", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When someone adds photos, places or notes to a trip you share"
            },
        )
    }

    companion object {
        private const val CHANNEL = "shared_trips"
        private const val TAG = "trip"
        const val EXTRA_TRIP_ID = "com.travelogue.app.TRIP_ID"
    }
}
