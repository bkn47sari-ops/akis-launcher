package com.cezel.launcher

import android.app.PendingIntent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow

data class CezelNotificationItem(
    val key: String,
    val title: String,
    val message: String,
    val packageName: String,
    val appName: String,
    val postedAt: Long,
    val contentIntent: PendingIntent?
)

object CezelNotificationStore {
    val notifications = MutableStateFlow<List<CezelNotificationItem>>(emptyList())
    @Volatile private var listener: CezelNotificationListener? = null

    internal fun attach(service: CezelNotificationListener) {
        listener = service
    }

    internal fun detach(service: CezelNotificationListener) {
        if (listener === service) listener = null
    }

    fun dismiss(key: String) {
        listener?.dismissOne(key)
    }

    fun dismissAll() {
        listener?.dismissAll()
    }
}

class CezelNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        CezelNotificationStore.attach(this)
        refreshNotifications()
    }

    override fun onDestroy() {
        CezelNotificationStore.detach(this)
        super.onDestroy()
    }

    internal fun dismissOne(key: String) {
        try {
            cancelNotification(key)
        } catch (_: Exception) { }
    }

    internal fun dismissAll() {
        try {
            cancelAllNotifications()
        } catch (_: Exception) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    private fun refreshNotifications() {
        val current = try {
            activeNotifications.orEmpty()
                .filterNot { it.isOngoing }
                .map { status ->
                    val extras = status.notification.extras
                    val title = extras.getCharSequence("android.title")?.toString()
                        ?.takeIf { it.isNotBlank() } ?: status.packageName
                    val message = (
                        extras.getCharSequence("android.bigText")
                            ?: extras.getCharSequence("android.text")
                        )?.toString().orEmpty()
                    val appName = try {
                        packageManager.getApplicationLabel(
                            packageManager.getApplicationInfo(status.packageName, 0)
                        ).toString()
                    } catch (_: Exception) {
                        status.packageName.substringAfterLast('.')
                    }
                    CezelNotificationItem(
                        key = status.key,
                        title = title,
                        message = message,
                        packageName = status.packageName,
                        appName = appName,
                        postedAt = status.postTime,
                        contentIntent = status.notification.contentIntent
                    )
                }
                .sortedByDescending { it.postedAt }
        } catch (_: Exception) {
            emptyList()
        }
        CezelNotificationStore.notifications.value = current
    }
}
