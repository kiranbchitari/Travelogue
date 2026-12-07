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
 * Notifications about shared trips: "Priya added 4 photos", invitations, and trips that were taken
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
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_travelogue)
                .setContentTitle(a.tripName)
                .setContentText(a.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
                .setContentIntent(openTrip(a.tripId))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(TAG, a.tripId.toInt(), n) }
        }
    }

    /** "Priya invited you to Goa trip": opens the app, where the invitation waits on Home. */
    fun notifyInvite(invite: ReceivedInvite) {
        if (!canNotify()) return
        ensureChannel()
        val who = invite.invitedByName?.takeIf { it.isNotBlank() } ?: invite.invitedByEmail ?: "Someone"
        val text = "$who invited you to “${invite.tripName}”." +
            if (invite.role == TripMember.ROLE_VIEWER) " You'll be able to see the trip." else " Join to plan it together."
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_travelogue)
            .setContentTitle("Trip invitation")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openTrip(null))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_INVITE, invite.id.hashCode(), n) }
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

    private fun openTrip(tripId: Long?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (tripId != null) putExtra(EXTRA_TRIP_ID, tripId) else putExtra(EXTRA_OPEN_HOME, true)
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
                description = "Trip invitations, and when someone adds photos, places or notes to a trip you share"
            },
        )
    }

    companion object {
        private const val CHANNEL = "shared_trips"
        private const val TAG = "trip"
        private const val TAG_INVITE = "invite"
        const val EXTRA_TRIP_ID = "com.travelogue.app.TRIP_ID"
        const val EXTRA_OPEN_HOME = "com.travelogue.app.OPEN_HOME"
    }
}
