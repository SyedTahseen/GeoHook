package io.github.syedtahseen.geohook.utils

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.syedtahseen.geohook.R

object NotificationsChannel {
    private const val LOCATION_CHANNEL = "set.location"
    private const val LOCATION_NOTIFICATION_ID = 123

    private fun createChannelIfNeeded(
        context: Context,
        id: String,
        name: String,
        description: String?,
        importance: Int
    ) {
        NotificationChannelCompat.Builder(id, importance).apply {
            setName(name)
            description?.let { setDescription(it) }
        }.build().also {
            NotificationManagerCompat.from(context).createNotificationChannel(it)
        }
    }

    fun createNotification(
        context: Context,
        channelId: String = LOCATION_CHANNEL,
        channelName: String = context.getString(R.string.notification_channel_name),
        channelDescription: String? = context.getString(R.string.notification_channel_description),
        importance: Int = NotificationManager.IMPORTANCE_DEFAULT,
        options: (NotificationCompat.Builder) -> Unit
    ): Notification {
        createChannelIfNeeded(context, channelId, channelName, channelDescription, importance)
        return NotificationCompat.Builder(context, channelId).apply { options(this) }.build()
    }

    fun showNotification(context: Context, options: (NotificationCompat.Builder) -> Unit) {
        val notification = createNotification(context, options = options)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(LOCATION_NOTIFICATION_ID, notification)
    }

    fun cancelNotification(context: Context) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(LOCATION_NOTIFICATION_ID)
    }
}
