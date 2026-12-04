package de.rpjosh.rpout.android.shared.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationManagerCompat

class MediaNotificationListenerService : NotificationListenerService() {

    companion object {
        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context, MediaNotificationListenerService::class.java)
        }

        fun isPermissionGranted(context: Context): Boolean {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            return enabledPackages.contains(context.packageName)
        }

        fun openSettings(context: Context) {
            // Note: this settings page is not available on Pixel Watch
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            try {
                context.startActivity(intent)
            } catch (ex: Exception) {
                Log.d("RPdb-Logger", "Failed to open notification listener settings", ex)
            }
        }

        fun checkAndRequestPermission(context: Context): Boolean {
            return if (isPermissionGranted(context)) {
                true
            } else {
                openSettings(context)
                false
            }
        }
    }
}
