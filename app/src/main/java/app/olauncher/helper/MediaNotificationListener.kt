package app.olauncher.helper

import android.service.notification.NotificationListenerService

/**
 * Only here so the launcher may read the active media sessions (MediaSessionManager needs a
 * notification listener the user has allowed). Notifications themselves are ignored.
 */
class MediaNotificationListener : NotificationListenerService()
