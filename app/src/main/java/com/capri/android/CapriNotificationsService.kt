package com.capri.android

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

class CapriNotificationsService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private val dataLock = Any()
    private var sessions: MediaSessionManager? = null
    private val controllers = mutableListOf<MediaController>()
    private val posted = LinkedHashMap<String, StatusBarNotification>()
    private val seen = LinkedHashSet<String>()

    private val changed =
        MediaSessionManager.OnActiveSessionsChangedListener { list ->
            watch(list ?: emptyList())
        }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publishMedia()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publishMedia()
        }

        override fun onSessionDestroyed() {
            publishMedia()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this

        val manager = getSystemService(MediaSessionManager::class.java)
            ?: return

        sessions = manager
        val component = ComponentName(this, CapriNotificationsService::class.java)

        try {
            manager.addOnActiveSessionsChangedListener(changed, component, main)
            watch(manager.getActiveSessions(component))

            activeNotifications?.forEach { notification ->
                onNotificationPosted(notification)
            }
        } catch (e: SecurityException) {
            android.util.Log.w("CAPRI_ANDROID", "Media session access unavailable", e)
        }
    }

    private fun clearPhoneState() {
        val keys = synchronized(dataLock) {
            val current = posted.keys.toList()
            posted.clear()
            current
        }
        seen.clear()
        synchronized(lock) {
            keys.forEach { key ->
                addEventLocked("note:removed", JSONObject().put("key", key))
            }
            if (media.length() > 0) {
                media = JSONObject()
                addEventLocked("media:update", media)
            }
        }
    }

    override fun onListenerDisconnected() {
        sessions?.removeOnActiveSessionsChangedListener(changed)
        sessions = null
        clearPhoneState()

        synchronized(dataLock) {
            controllers.forEach {
                runCatching { it.unregisterCallback(callback) }
            }
            controllers.clear()
        }

        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        sessions?.removeOnActiveSessionsChangedListener(changed)
        clearPhoneState()
        synchronized(dataLock) {
            controllers.forEach {
                runCatching { it.unregisterCallback(callback) }
            }
            controllers.clear()
        }

        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun watch(list: List<MediaController>) {
        synchronized(dataLock) {
            controllers.forEach {
                runCatching { it.unregisterCallback(callback) }
            }
            controllers.clear()

            list.forEach { controller ->
                runCatching {
                    controller.registerCallback(callback, main)
                    controllers.add(controller)
                }
            }
        }

        publishMedia()
    }

    private fun current(): MediaController? {
        return synchronized(dataLock) {
            controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.firstOrNull()
        }
    }

    private fun publishMedia() {
        val controller = current()
        val metadata = controller?.metadata
        val json = JSONObject()

        if (controller != null && metadata != null) {
            val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: ""

            val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: ""

            json.put("title", title)
                .put("artist", artist)
                .put("app", appLabel(controller.packageName))
                .put("pkg", controller.packageName)
                .put(
                    "playing",
                    controller.playbackState?.state == PlaybackState.STATE_PLAYING
                )
        }

        synchronized(lock) {
            if (json.toString() == media.toString()) return
            media = json
            addEventLocked("media:update", json)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification

        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return
        if (notification.category in QUIET) return

        val ranking = NotificationListenerService.Ranking()
        if (
            currentRanking?.getRanking(sbn.key, ranking) == true &&
            ranking.importance < NotificationManager.IMPORTANCE_DEFAULT
        ) return

        if (
            notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 &&
            sbn.key in seen
        ) return

        seen.add(sbn.key)
        if (seen.size > 200) seen.remove(seen.first())

        synchronized(dataLock) {
            posted[sbn.key] = sbn
            if (posted.size > 100) {
                posted.remove(posted.keys.first())
            }
        }

        val title = notification.extras.getCharSequence(
            Notification.EXTRA_CONVERSATION_TITLE
        ) ?: notification.extras.getCharSequence(Notification.EXTRA_TITLE)

        val data = JSONObject()
            .put("key", sbn.key)
            .put("app", appLabel(sbn.packageName))
            .put("pkg", sbn.packageName)
            .put("title", title?.toString()?.take(80) ?: "")
            .put("category", notification.category ?: "")

        synchronized(lock) {
            addEventLocked("note:posted", data)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(dataLock) {
            posted.remove(sbn.key)
        }

        synchronized(lock) {
            addEventLocked(
                "note:removed",
                JSONObject().put("key", sbn.key)
            )
        }
    }

    private fun appLabel(pkg: String): String {
        return try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    companion object {
        private val lock = Any()

        @Volatile
        private var instance: CapriNotificationsService? = null

        private var media = JSONObject()
        private val events = ArrayList<JSONObject>()
        private var nextEventId = 0L

        private val QUIET = setOf(
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_STATUS,
            Notification.CATEGORY_TRANSPORT
        )

        private fun addEventLocked(type: String, data: JSONObject) {
            nextEventId++

            events.add(
                JSONObject()
                    .put("id", nextEventId)
                    .put("type", type)
                    .put("data", data)
            )

            while (events.size > 100) {
                events.removeAt(0)
            }
        }

        @JvmStatic
        fun allowed(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false

            val component = ComponentName(
                context,
                CapriNotificationsService::class.java
            )

            return enabled.split(':').any {
                ComponentName.unflattenFromString(it) == component
            }
        }

        @JvmStatic
        fun state(context: Context, since: Long): JSONObject {
            synchronized(lock) {
                val pending = JSONArray()

                events.forEach { event ->
                    if (event.optLong("id") > since) {
                        pending.put(event)
                    }
                }

                return JSONObject()
                    .put("allowed", allowed(context))
                    .put("lastId", nextEventId)
                    .put("events", pending)
                    .put("media", JSONObject(media.toString()))
            }
        }

        @JvmStatic
        fun openNotification(key: String): Boolean {
            val service = instance ?: return false
            val sbn = synchronized(service.dataLock) {
                service.posted[key]
            } ?: return false
            val intent = sbn.notification.contentIntent ?: return false

            return try {
                intent.send()

                if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) {
                    service.cancelNotification(key)
                }

                true
            } catch (_: Exception) {
                false
            }
        }

        @JvmStatic
        fun controlMedia(action: String): Boolean {
            val controller = instance?.current() ?: return false
            val controls = controller.transportControls

            return try {
                when (action) {
                    "play" -> controls.play()
                    "pause" -> controls.pause()
                    "toggle" -> {
                        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                            controls.pause()
                        } else {
                            controls.play()
                        }
                    }
                    "next" -> controls.skipToNext()
                    "previous" -> controls.skipToPrevious()
                    else -> return false
                }

                true
            } catch (_: Exception) {
                false
            }
        }

        @JvmStatic
        fun openPlayer(context: Context): Boolean {
            val controller = instance?.current() ?: return false

            return try {
                val sessionIntent = controller.sessionActivity

                if (sessionIntent != null) {
                    sessionIntent.send()
                    true
                } else {
                    val launch = context.packageManager
                        .getLaunchIntentForPackage(controller.packageName)
                        ?: return false

                    launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    true
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
