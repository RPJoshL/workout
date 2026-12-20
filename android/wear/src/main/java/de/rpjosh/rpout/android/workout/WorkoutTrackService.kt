package de.rpjosh.rpout.android.workout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.wear.ongoing.OngoingActivity
import de.rpjosh.rpout.android.shared.services.Tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.wear.ongoing.Status
import com.caverock.androidsvg.SVG
import de.rpjosh.rpout.android.activities.main.workouttracking.WorkoutTrackingActivity
import de.rpjosh.rpout.android.shared.helper.TimeHelper
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import androidx.core.graphics.createBitmap
import de.rpjosh.rpout.android.activities.main.workoutstart.WorkoutStartActivity

/**
 * WorkoutTrackService is a foreground service that tracks a workout in the
 * background and updates the matching data in the WorkoutManager
 */
class WorkoutTrackService: Service() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    override fun onCreate() {
        super.onCreate()

        // Start the foreground service
        startForeground(141, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )

        // Workout manager is required. If we don't have one, the service was probably restarted by the system
        if (WorkoutManager.workoutManager == null) {
            stopSelf()
            return
        }

        // Initialize workout
        val t = this
        scope.launch {
            val attributedContext = t.createAttributionContext("workout-tracking")
            WorkoutManager.workoutManager?.initExercise(attributedContext, WorkoutTrackingActivity::class.java, Singleton.appController.injection)
            sendStartIntentToActivity()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Stop service if we received a stop command
        when (intent?.action?.uppercase()) {
            "STOP" -> {
                scope.launch {
                    WorkoutManager.workoutManager?.shutdownExercise()
                    WorkoutManager.workoutManager = null
                }
                stopSelf()
            }
            "RESTART" -> {
                scope.launch {
                    WorkoutManager.workoutManager?.reinitExercise(Singleton.appController.injection)
                    sendStartIntentToActivity()
                }
            }
            "NOTIFICATION" -> {
                if (WorkoutManager.workoutManager == null) {
                    return START_STICKY
                }

                // Update the displayed foreground notification
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(141, buildNotification())
            }
        }

        // Return sticky that the service is restarted if the system kills the service
        return START_STICKY
    }

    private fun sendStartIntentToActivity() {
        val intent = Intent(WorkoutStartActivity.BROADCAST_FILTER_ACTION).apply {
            putExtra(WorkoutStartActivity.INTENT_WORKOUT_INITED, true)
        }
        sendBroadcast(intent)
    }

    /**
     * Creates a notification for the foreground service
     */
    private fun buildNotification(): Notification {
        val channelId = "Workout"
        val notificationId = 12
        val channel = NotificationChannel(
            channelId,
            Tr.get("workoutService_channel"),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)

        // On tap action
        val notificationIntent = Intent(applicationContext, WorkoutManager.workoutManager?.activityClass ?: this.javaClass)
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Get workout manager
        val workoutManager = WorkoutManager.workoutManager

        // Get icon to render
        val svgString = workoutManager?.type?.icon?.replace("\"currentColor\"", "\"" + workoutManager.type.tagDark + "\"")
        val svg = SVG.getFromString(svgString ?: WorkoutManager.DUMMY_SVG)
        svg.documentWidth = 64f
        svg.documentHeight = 64f
        // Convert it into a drawable
        val bitmap = createBitmap(svg.documentWidth.toInt(), svg.documentHeight.toInt())
        val canvas = Canvas(bitmap)
        svg.renderToCanvas(canvas)

        val builder = NotificationCompat.Builder(this, channelId)
            .setContentTitle(Tr.get("workoutService_title"))
            .setContentText(Tr.get("workoutService_text"))
            .setSmallIcon(IconCompat.createWithBitmap(bitmap))
            .setLargeIcon(bitmap)
            // Ongoing notification
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        // Get duration of workout
        val checkpoint = workoutManager?.workoutData?.activeDuration?.value
        val checkpointBootTime = TimeHelper.getBootTimeFromUnixTime(checkpoint?.time?.epochSecond ?: 0) + ((checkpoint?.time?.nano ?: 0) / 1_000_000)
        val activeDurationMs = checkpoint?.activeDuration?.toMillis()

        val isWorkoutPaused = workoutManager?.state?.value in arrayOf(State.PAUSED, State.READY, State.PRE_GPS_CONNECTING, State.ERROR)
        val isWorkoutPreparing = workoutManager == null || activeDurationMs == null || workoutManager.state.value in arrayOf(State.READY, State.PRE_GPS_CONNECTING, State.ERROR)

        val timeZeroMillis = if (isWorkoutPreparing) SystemClock.elapsedRealtime() else checkpointBootTime - activeDurationMs
        val pausedAtMillis = if (isWorkoutPreparing) timeZeroMillis else if (isWorkoutPaused) checkpointBootTime else -1L

        // Add ongoing activity text
        val type = workoutManager?.type
        if (type != null) {
            val onGoingStatus = Status.Builder()
                .addTemplate(type.getName(Tr.getUsedLanguage()) + " #duration#")
                .addPart("duration", Status.StopwatchPart(timeZeroMillis, pausedAtMillis))
                .build()

            // Cannot use dynamic SVG icon because of this error: "The interactive icon is not resource type. Ignore it.".
            // Therefore (and only because of this reason), we've added all types redundant to this app...
            val iconArray = arrayOf(
                R.drawable.type_1, R.drawable.type_2, R.drawable.type_3, R.drawable.type_4, R.drawable.type_5,
                R.drawable.type_6, R.drawable.type_7, R.drawable.type_8, R.drawable.type_9, R.drawable.type_10
            )

            val iconRes = if (type.id.toInt() in 1..iconArray.size) iconArray[(type.id - 1).toInt()] else iconArray.first()

            val onGoingActivity = OngoingActivity.Builder(applicationContext, notificationId, builder)
                .setStaticIcon(iconRes)
                .setTouchIntent(pendingIntent)
                .setStatus(onGoingStatus)
                .build()
            onGoingActivity.apply(applicationContext)
        }

        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? {
        // Don't allow binding
        return null
    }

}