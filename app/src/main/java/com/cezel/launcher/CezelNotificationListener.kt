package com.cezel.launcher

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow

data class CezelNotificationItem(
    val key: String,
    val title: String,
    val message: String,
    val packageName: String,
    val postedAt: Long
)

object CezelNotificationStore {
    val notifications = MutableStateFlow<List<CezelNotificationItem>>(emptyList())
}

class CezelNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshNotifications()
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
                    CezelNotificationItem(
                        key = status.key,
                        title = title,
                        message = message,
                        packageName = status.packageName,
                        postedAt = status.postTime
                    )
                }
                .sortedByDescending { it.postedAt }
        } catch (_: Exception) {
            emptyList()
        }
        CezelNotificationStore.notifications.value = current
    }
}
