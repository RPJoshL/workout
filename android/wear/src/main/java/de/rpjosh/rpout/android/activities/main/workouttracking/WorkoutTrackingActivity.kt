package de.rpjosh.rpout.android.activities.main.workouttracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import android.os.Bundle
import android.os.Parcelable
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.VibratorManager
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.ArcPaddingValues
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.curvedComposable
import androidx.wear.compose.foundation.curvedRow
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.curvedText
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import androidx.wear.compose.material3.ripple
import com.google.android.horologist.annotations.ExperimentalHorologistApi
import com.google.android.horologist.health.composables.ActiveDurationText
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.activities.components.GpsStatusIndicator
import de.rpjosh.rpout.android.activities.components.IndicatorTypes
import de.rpjosh.rpout.android.activities.main.WorkoutFinishedActivity
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.models.ExternalDeviceType
import de.rpjosh.rpout.android.activities.theme.FontSourceSanseProSemibold
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.activities.theme.backgroundLighter
import de.rpjosh.rpout.android.activities.theme.error
import de.rpjosh.rpout.android.activities.theme.overlayAmbient
import de.rpjosh.rpout.android.activities.theme.text
import de.rpjosh.rpout.android.activities.theme.textDarker
import de.rpjosh.rpout.android.activities.theme.textHint
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.shared.models.ActivityType
import de.rpjosh.rpout.android.shared.models.HeartRateZone
import de.rpjosh.rpout.android.shared.models.DismissGestureActionTracking
import de.rpjosh.rpout.android.shared.models.MediaControlType
import de.rpjosh.rpout.android.shared.models.PrimaryGestureActionTracking
import de.rpjosh.rpout.android.shared.models.WorkoutType
import de.rpjosh.rpout.android.shared.music.MediaController
import de.rpjosh.rpout.android.shared.music.PlayInfo
import de.rpjosh.rpout.android.shared.music.SessionManager
import de.rpjosh.rpout.android.shared.services.Logger
import de.rpjosh.rpout.android.workout.State
import de.rpjosh.rpout.android.workout.WorkoutManager
import de.rpjosh.rpout.android.workout.WorkoutTrackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import java.time.Duration
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.parcelize.Parcelize
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer

@Parcelize
data class Notification(
    val id: Long,
    val read: Boolean,
    @param:DrawableRes val icon: Int,
    val category: String = "",
    val lastNotified: Int = 0,
) : Parcelable

class WorkoutTrackingActivity: ComponentActivity(), AmbientLifecycleObserver.AmbientLifecycleCallback {

    companion object {
        /** How often the watch should vibrate when an unread notification is pending */
        const val NOTIFICATION_REMEMBER_INTERVAL = 4 * 60

        const val BROADCAST_NOTIFICATION = "de.rpjosh.rpout.android.workout.NOTIFICATION"
        const val BROADCAST_NOTIFICATION_ID = "notification_id"
        const val BROADCAST_ACTION = "notification_action"
        const val BROADCAST_CATEGORY = "notification_category"

        const val STATE_LAST_NOTIFICATION = "last_notification"
        const val STATE_LAST_NOTIFIED_TIME = "last_notification_notified_time"

        const val BROADCAST_WORKOUT_STATE_UPDATE = "de.rpjosh.rpout.android.workout.WORKOUT_STATE"
        const val BROADCAST_NEW_STATE = "workout_newState"

        const val BATTERY_LOW_THRESHOLD = 15

        const val INTENT_EXTRA_PAGE = "extra_page"
        const val BROADCAST_SWITCH_TAB = "de.rpjosh.rpout.android.activities.main.workouttracking.SWITCH_TAB"
    }

    private val ambientObserver = AmbientLifecycleObserver(this, this)
    private val isAmbient = mutableStateOf(false)

    private lateinit var manager: WorkoutManager
    /** Snapshot of settings when activity was created. That's important for sensor management */
    private lateinit var settings: WorkoutType

    private lateinit var logger: Logger

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    private val scope = CoroutineScope(newSingleThreadContext("pauseResumeWorkout"))

    private lateinit var powerManager: PowerManager
    @Volatile private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var tiltSensor: TiltToWake

    private val lastNotification = mutableStateOf<Notification?>(null)
    private val requestedPage = mutableIntStateOf(-1)

    private lateinit var batteryManager: BatteryManager
    private lateinit var vibrator: VibratorManager
    @Volatile private var lastVibratedForNotification = AtomicLong(0)

    private val playInfo = mutableStateOf<PlayInfo?>(null)
    private var mediaController: MediaController? = null

    private val notificationBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(BROADCAST_NOTIFICATION_ID, -1)
            val action = intent.getStringExtra(BROADCAST_ACTION)
            val category = intent.getStringExtra(BROADCAST_CATEGORY)

            if (::logger.isInitialized) logger.log("d", "Received notification with action = $action | id = $id | category = $category")

            // Battery icon mustn't be changed
            if (lastNotification.value?.category == "battery") {
                logger.log("d", "Notification cannot be applied because battery is low")
                return
            }

            if(action == "CREATE") {
                vibrateForNotification()
                lastNotification.value = Notification(id, false, R.drawable.rpdb, category = category ?: "")
            } else if (action == "DELETE" && lastNotification.value?.id == id) {
                lastNotification.value = null
            }
        }
    }

    private val workoutStatusBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val newState = intent.getStringExtra(BROADCAST_NEW_STATE)

            when(newState) {
                "stop" -> {
                    onTrackingStop()
                }
                else -> {
                    logger.log("w", "Received unknown workout state update: $newState")
                }
            }
        }
    }

    private val switchTabBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.hasExtra(INTENT_EXTRA_PAGE)) {
                requestedPage.intValue = intent.getIntExtra(INTENT_EXTRA_PAGE, 1)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (intent.getBooleanExtra(WorkoutManager.INTENT_NOTIFICATION_GET_ONETIME_LOCATION, false)) {
            vibrateForNotification()
            manager.requestOneTimeLocation(this)
        }

        if (intent.hasExtra(INTENT_EXTRA_PAGE)) {
            requestedPage.intValue = intent.getIntExtra(INTENT_EXTRA_PAGE, 1)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Activity is restarted when wake lock is started / ended
        var wasAlreadyStarted = false
        savedInstanceState?.let {
            wasAlreadyStarted = true

            // Restore data
            lastNotification.value = savedInstanceState.getParcelable(STATE_LAST_NOTIFICATION, Notification::class.java)
            lastVibratedForNotification.set(savedInstanceState.getLong(STATE_LAST_NOTIFIED_TIME, 0))
        }

        // Init dependencies
        batteryManager = getSystemService(BATTERY_SERVICE) as BatteryManager
        vibrator = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager

        // Register broadcast receiver
        registerReceiver(notificationBroadcastReceiver, IntentFilter(BROADCAST_NOTIFICATION), RECEIVER_EXPORTED)
        registerReceiver(workoutStatusBroadcastReceiver, IntentFilter(BROADCAST_WORKOUT_STATE_UPDATE), RECEIVER_EXPORTED)
        registerReceiver(switchTabBroadcastReceiver, IntentFilter(BROADCAST_SWITCH_TAB), RECEIVER_NOT_EXPORTED)

        // Check if workout manager is available
        val manager = WorkoutManager.workoutManager
        if (manager == null) {
            finish()
            return
        } else {
            this.manager = manager
            this.settings = manager.type.copy()

            this.logger = Singleton.appController.injection.inject(Logger::class.java, arrayOf("WorkoutTrackingActivity"), false)
            this.powerManager = getSystemService(POWER_SERVICE) as PowerManager

            tiltSensor = TiltToWake(
                context = baseContext, settings,
                onTilted = { onTilted() },
                logger = Singleton.appController.injection.inject(
                    Logger::class.java,
                    arrayOf("TiltToWake"),
                    false
                )
            )

            if(settings.getMediaControlType() != MediaControlType.DISABLED) {
                mediaController = SessionManager(this, Singleton.appController.injection.inject(Logger::class.java, arrayOf("Media"), false))
            }

            scope.launch {
                manager.start()

                // Notify foreground service to update notification duration
                val serviceIntent = Intent(this@WorkoutTrackingActivity, WorkoutTrackService::class.java)
                serviceIntent.action = "NOTIFICATION"
                ContextCompat.startForegroundService(this@WorkoutTrackingActivity, serviceIntent)

                // Automatically enable wet mode for water activities.
                if (manager.type.isWaterActivity() && !wasAlreadyStarted) {
                    runOnUiThread {
                        Toast.makeText(this@WorkoutTrackingActivity, getString(R.string.main_autoWetMode), Toast.LENGTH_SHORT).show()
                        onLockScreen()
                    }
                }

                if (!wasAlreadyStarted && intent.getBooleanExtra(WorkoutManager.INTENT_NOTIFICATION_GET_ONETIME_LOCATION, false)) {
                    logger.log("d", "Received request to retry getting one time location (inside onCreate)")

                    vibrateForNotification()
                    manager.requestOneTimeLocation(this@WorkoutTrackingActivity)
                }
            }
        }

        lifecycle.addObserver(ambientObserver)
        setTheme(android.R.style.Theme_DeviceDefault)

        // Disallow user to go back
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            // Do nothing
        }

        // Use wakelock (if required)
        setWakelock()

        setContent {
            RPoutTheme {
                WorkoutTrackingScreen(
                   isAmbient = isAmbient.value,
                    manager = manager,
                    lastNotification = lastNotification.value,
                    requestedPage = requestedPage.intValue,
                    playInfo = playInfo.value, mediaController = mediaController,
                    onStop = { onTrackingStop() },
                    onScreenLock = { onLockScreen() },
                    onPauseResume = { onPauseResume() },
                    onNotificationRead = {
                        if (lastNotification.value?.read == false) {
                            vibrator.defaultVibrator.vibrate(VibrationEffect.createOneShot(120, 255))
                            lastNotification.value = lastNotification.value?.copy(read = true)
                        }
                    }
                )
            }
        }
    }

    private fun onTrackingStop() {
        val intent = Intent(this,  WorkoutFinishedActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        finish()
    }

    private fun onLockScreen() {
        // To disable: END_WET_MODE | Intent filter: com.google.android.clockwork.actions.WET_MODE_STARTED (_ENDED).
        // It's not publicly documented. Thanks google
        val intent = Intent("com.google.android.wearable.action.ENABLE_WET_MODE")
        intent.putExtra("relaunch_component_name", componentName.flattenToString())
        sendBroadcast(intent)
    }

    private fun onPauseResume() {
        scope.launch {
            if (manager.state.value == State.PAUSED) manager.resume()
            else manager.pause()

            // Delete any previous notifications. It's expected the user paused the activity to read it.
            // Additionally, it's a workaround if an external app doesn't delete notifications correctly
            lastNotification.value = null

            // Notify foreground service to update notification duration
            val serviceIntent = Intent(this@WorkoutTrackingActivity, WorkoutTrackService::class.java)
            serviceIntent.action = "NOTIFICATION"
            ContextCompat.startForegroundService(this@WorkoutTrackingActivity, serviceIntent)
        }
    }

    override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
        isAmbient.value = true
        tiltSensor.register()
        manager.phoneTracking.disableHighSamplingInterval()

        super.onEnterAmbient(ambientDetails)
    }

    override fun onExitAmbient() {
        isAmbient.value = false
        tiltSensor.deRegister()

        scope.launch {
            manager.phoneTracking.enableHighSamplingInterval()
        }

        super.onExitAmbient()
    }

    override fun onDestroy() {
        releaseWakelock()
        tiltSensor.deRegister()
        lifecycle.removeObserver(ambientObserver)
        unregisterReceiver(notificationBroadcastReceiver)
        unregisterReceiver(workoutStatusBroadcastReceiver)
        unregisterReceiver(switchTabBroadcastReceiver)

        super.onDestroy()
    }

    override fun onPause() {
        releaseWakelock()
        manager.phoneTracking.disableHighSamplingInterval()

        super.onPause()
    }

    override fun onResume() {
        setWakelock()

        scope.launch {
            manager.phoneTracking.enableHighSamplingInterval()
        }

        super.onResume()
    }

    override fun onStop() {
        super.onStop()

        mediaController?.unregister()
    }

    override fun onStart() {
        super.onStart()

        mediaController?.register {
            runOnUiThread {
                playInfo.value = it
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putParcelable(STATE_LAST_NOTIFICATION, lastNotification.value)
        outState.putLong(STATE_LAST_NOTIFIED_TIME, lastVibratedForNotification.get())
    }

    private fun setWakelock() {
        if (manager.type.liveUpdates && wakeLock == null) {
            logger.log("d", "Aquired a wake lock to keep UI updating")
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RPout:exercise")
            wakeLock?.acquire(Duration.ofHours(4).toMillis())
        }
    }

    private fun releaseWakelock() {
        if (wakeLock != null && wakeLock?.isHeld == true) {
            logger.log("d", "Release wake lock")
            wakeLock!!.release()
            wakeLock = null
        }
    }

    private fun onTilted() {
        // I really didn't found another possible way to wake up the screen without relaunching the activity
        val wakeLock = powerManager.newWakeLock(
            PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
            "RPout::WakeScreenUp"
        )
        wakeLock.acquire(2000L)

        // TurnScreenOn alone without wakelock doesn't work
        setTurnScreenOn(true)
    }

    override fun onUpdateAmbient() {
        super.onUpdateAmbient()

        // Check battery level
        if (batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) <= BATTERY_LOW_THRESHOLD && lastNotification.value?.category != "battery") {
            lastNotification.value = Notification(-111, false, R.drawable.battery_low, "battery")
            vibrateForNotification()
        }

        // Vibrate again after threshold is over
        if (lastNotification.value?.read == false && (System.currentTimeMillis() / 1000) - lastVibratedForNotification.get() > NOTIFICATION_REMEMBER_INTERVAL) {
            vibrateForNotification()
        }
    }

    @Synchronized
    private fun vibrateForNotification() {
        lastVibratedForNotification.set(System.currentTimeMillis() / 1000)

        val pattern = longArrayOf(50, 220, 150, 280,  300, 220, 150, 280,  300, 400)
        vibrator.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

}

@Composable
fun WorkoutTrackingScreen(
    isAmbient: Boolean, manager: WorkoutManager, lastNotification: Notification?,
    requestedPage: Int = -1,
    playInfo: PlayInfo?, mediaController: MediaController?,
    onStop: () -> Unit, onScreenLock: () -> Unit, onPauseResume: () -> Unit,
    onNotificationRead: (id: Long) -> Unit,
) {
    val scope = rememberCoroutineScope()

    /** Whether the GPS signal is already acquired */
    val gpsConnected = remember { derivedStateOf {manager.state.value == State.TRACKED || manager.state.value == State.PAUSED || manager.healthSupportedCapabilities?.gps == false } }
    /** (Animated) rotation value of the GPS icon */
    val gpsRotation = remember { Animatable(0f) }

    // Texts cannot be obtained inside curvedText
    val txtPaused = stringResource(R.string.main_paused)
    val txtGpsConnecting = stringResource(R.string.main_gpsConnecting)

    // Animate GPS icon
    LaunchedEffect(gpsConnected.value, isAmbient) {
        if (!gpsConnected.value && !isAmbient) {
            while (isActive) {
                gpsRotation.animateTo(
                    gpsRotation.value + 360f,
                    animationSpec = tween(2800)
                )

                // So we have a pause between animations
                delay(1100L.milliseconds)
            }
        }
    }

    // Page state
    val activityType = ActivityType.fromInt(manager.type.id.toInt())
    val hasDetailsPage = activityType in listOf(ActivityType.TYPE_PUMP_FOILING)
    val pagerState = rememberPagerState(initialPage = if(requestedPage > 0) requestedPage else 1) {
        if(hasDetailsPage && mediaController != null) 4
        else 3
    }
    
    // Handle requested page switch
    LaunchedEffect(requestedPage) {
        if (requestedPage != -1 && pagerState.currentPage != requestedPage) {
            pagerState.animateScrollToPage(requestedPage)
        }
    }

    // Go back to main page when locking screen with touch lock
    val enableTouchLock = {
        scope.launch {
            pagerState.animateScrollToPage(1)
            onScreenLock()
        }
    }

    val primaryGestureAction = remember { manager.type.getPrimaryGestureAction() }
    val dismissGestureAction = remember { manager.type.getDismissGestureAction() }

    val primaryGestureConfig = rememberOneHandedGestureConfiguration(
        action = OneHandedGestureAction.Primary,
        gestureId = "workout_tracking"
    )
    val dismissGestureConfig = rememberOneHandedGestureConfiguration(
        action = OneHandedGestureAction.Dismiss,
        gestureId = "workout_tracking_dismiss"
    )

    var gestureModifier: Modifier = Modifier

    if (primaryGestureAction != PrimaryGestureActionTracking.DISABLED) {
        gestureModifier = gestureModifier.oneHandedGesture(
            gestureConfiguration = primaryGestureConfig,
            onGestureLabel = when (primaryGestureAction) {
                PrimaryGestureActionTracking.PAUSE_RESUME -> "pause or resume workout"
                PrimaryGestureActionTracking.CHANGE_PAGE -> "change page"
                else -> ""
            },
            onGesture = {
                // Only execute gesture when media is playing currently
                if(playInfo != null && mediaController != null && manager.type.mediaControlGestures == 1) {
                    if(playInfo.isPlaying) mediaController.pause()
                    else mediaController.play()

                    return@oneHandedGesture
                }

                when (primaryGestureAction) {
                    PrimaryGestureActionTracking.PAUSE_RESUME -> {
                        onPauseResume()
                    }
                    PrimaryGestureActionTracking.CHANGE_PAGE -> {
                        scope.launch {
                            val nextPage = if (pagerState.currentPage == 1) 2 else 1
                            pagerState.animateScrollToPage(nextPage)
                        }
                    }
                    else -> {}
                }
            }
        )
    }

    if (dismissGestureAction != DismissGestureActionTracking.DISABLED) {
        gestureModifier = gestureModifier.oneHandedGesture(
            gestureConfiguration = dismissGestureConfig,
            onGestureLabel = when (dismissGestureAction) {
                DismissGestureActionTracking.PAUSE_RESUME -> "pause or resume workout"
                DismissGestureActionTracking.STOP -> "stop workout"
                else -> ""
            },
            onGesture = {
                when (dismissGestureAction) {
                    DismissGestureActionTracking.PAUSE_RESUME -> {
                        onPauseResume()
                    }
                    DismissGestureActionTracking.STOP -> {
                        onStop()
                    }
                    else -> {}
                }
            }
        )
    }

    val hasGps = manager.healthSupportedCapabilities?.gps == true
    val hasExternalDev = manager.type.getExternalDeviceType() != ExternalDeviceType.NONE

    val isGpsConnected = gpsConnected.value
    val isDevConnected = manager.workoutData.deviceState.value == DeviceConnectionState.CONNECTED

    val allConnected = (!hasGps || isGpsConnected) && (!hasExternalDev || isDevConnected)

    AppScaffold (
        timeText = {
            if (manager.state.value == State.PAUSED) {
                CurvedLayout {
                    curvedRow {
                        curvedText(
                            text = txtPaused,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = if (isAmbient) textDarker else manager.typeAccentColor.value
                        )
                    }
                }
            } else if (!allConnected) {
                val indicatorTypes = mutableListOf<IndicatorTypes>()
                if (hasGps) indicatorTypes.add(IndicatorTypes("GPS", isGpsConnected))
                if (hasExternalDev) indicatorTypes.add(IndicatorTypes("DEV", isDevConnected))

                GpsStatusIndicator(types = indicatorTypes)
            } else {
                TimeText()
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxSize().then(gestureModifier)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { index ->
                AnimatedPage(index, pagerState) {
                    Box {
                        when (index) {
                            0 -> WorkoutTrackActionTab(manager, onStop, { enableTouchLock() }, onPauseResume)
                            1 -> WorkoutTrackMainTab(isAmbient, manager, playInfo, mediaController, isPageActive = pagerState.currentPage == index, lastNotification, onNotificationRead)
                            2 -> when (activityType) {
                                ActivityType.TYPE_PUMP_FOILING -> FoilingMetricsScreen(manager)
                                else -> {
                                    if(mediaController != null) MediaPlayerScreen(playInfo, mediaController, isAmbient, isPageActive = pagerState.currentPage == index)
                                    else WorkoutTrackExtraTab()
                                }
                            }
                            3 -> {
                                if(hasDetailsPage && mediaController != null) MediaPlayerScreen(playInfo, mediaController, isAmbient, isPageActive = pagerState.currentPage == index)
                                else WorkoutTrackExtraTab()
                            }
                        }

                        if (isAmbient) {
                            Box(modifier = Modifier.background(overlayAmbient).fillMaxSize())
                        }
                    }
                }
            }
            if (!isAmbient) {
                HorizontalPageIndicator(
                    pagerState = pagerState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp, start = 1.dp)
                )
            }
        }
    }
}

@Composable
fun WorkoutTrackActionTab(manager: WorkoutManager, onStop: () -> Unit, onScreenLock: () -> Unit, onPauseResume: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(start = 25.dp, end = 25.dp, top = 12.dp, bottom = 30.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth().align(Alignment.Center),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            IconButton(
                icon = R.drawable.lock,
                color = manager.typeAccentColor.value,
                onClick = onScreenLock
            )

            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    icon = R.drawable.stop,
                    color = error,
                    onClick = onStop
                )

                IconButton(
                    icon = if(manager.state.value == State.PAUSED) R.drawable.start else R.drawable.pause,
                    color = manager.typeAccentColor.value,
                    onClick = onPauseResume
                )
            }
        }
    }
}

@Composable
fun IconButton(
    icon: Int,
    color: Color,
    contentDescription: String = "",
    onClick: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val scale = (configuration.screenWidthDp / 192f).coerceAtLeast(1.0f)

    Button(
        onClick = { onClick() },
        colors = ButtonDefaults.buttonColors(containerColor = backgroundLighter),
    ) {
        Icon(
            modifier = Modifier.size(34.dp * scale).padding(4.dp * scale),
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = color
        )
    }
}

@OptIn(ExperimentalHorologistApi::class)
@Composable
fun WorkoutTrackMainTab(
    isAmbient: Boolean,
    manager: WorkoutManager,
    playInfo: PlayInfo?, mediaController: MediaController?,
    isPageActive: Boolean,
    notification: Notification?, onNotificationRead: (id: Long) -> Unit
) {
    val scale = LocalConfiguration.current.screenScale()
    val speedText =  remember { derivedStateOf { manager.workoutData.getFormattedSpeed(manager.type.id) } }


    val showMediaPlayer = playInfo != null && mediaController != null &&
            manager.type.getMediaControlType() == MediaControlType.MAIN_SCREEN &&
            LocalConfiguration.current.screenWidthDp >= 225

    // Right side heart rate indicator
    Box(
        modifier = Modifier
            .padding(end = 3.dp, bottom = 2.dp)
            .rotaryVolumeControl(
                mediaController = mediaController,
                isPageActive = isPageActive && showMediaPlayer
            )
    ) {
        HeartRateIndicator(manager)

        Column(
            modifier = Modifier
                .padding(top = 24.dp, bottom = 15.dp, start = 3.dp, end = 8.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            ActiveDurationText(
                checkpoint = manager.workoutData.activeDuration.value,
                state = manager.workoutData.exerciseState.value,
                content = {
                    Text(
                        text = formatDuration(it),
                        fontSize = 35.sp * scale,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                        fontFamily = FontFamily(FontSourceSanseProSemibold)
                    )
                }
            )

            if(showMediaPlayer) {
                SongText(isAmbient, playInfo)
            }

            Column(verticalArrangement = Arrangement.spacedBy((-8).dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextWithHint(
                        txt = String.format(
                            Locale.ENGLISH,
                            if(notification != null && manager.workoutData.distance.value.value > 10000) "%.1f" else "%.2f",
                            manager.workoutData.distance.value.value / 1000.0
                        ),
                        hint = "km"
                    )

                    if(notification != null && !notification.read) {
                        NotificationBox(notification, onNotificationRead)
                    } else if(showMediaPlayer) {
                        MediaControlBox(isAmbient, playInfo, mediaController)
                    } else if (notification != null) {
                        NotificationBox(notification, onNotificationRead)
                    }

                    val isExternalDevConnected = manager.workoutData.deviceState.value == DeviceConnectionState.CONNECTED && manager.type.getExternalDeviceType() != ExternalDeviceType.NONE
                    val displayHr = if (isExternalDevConnected) manager.workoutData.heartRateExternal else manager.workoutData.heartRate

                    TextWithHint(
                        modifier = Modifier.padding(end = if(displayHr.value.value < 100) 5.dp else 0.dp),
                        txt = displayHr.value.value.toString(),
                        color = displayHr.color.value,
                        hint = "bpm",
                        widthHintText = if(notification != null || showMediaPlayer) "122" else null
                    )
                }
            }

            TextWithHint(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally).padding(start = 6.dp)
                    .offset(y = if(showMediaPlayer) -(4).dp else 0.dp)
                    .wrapContentHeight(align = Alignment.Top, unbounded = true),
                txt = speedText.value,
                hint = if (speedText.value.contains(":")) "min/km" else "km/h"
            )
        }
    }
}

fun formatDuration(duration: Duration): String {
    var rtc = ""

    if (duration.toHours() > 0) rtc += "${duration.toHours()}:"
    rtc += String.format(
        Locale.ENGLISH,
        "%02d:%02d",
        duration.toMinutesPart(),
        duration.toSecondsPart()
    )

    return rtc
}

@Composable
fun Configuration.screenScale(): Float {
    var scale = screenWidthDp / 192f
    // The screen for 192.dp was always a little bit too small, so we adjust the scale manually
    if (scale > 1.05f) scale -= 0.05f
    return scale.coerceAtLeast(1.0f)
}

@Composable
fun TextWithHint(
    txt: String, hint: String,
    modifier: Modifier = Modifier,
    color: Color = text,
    fontSize: TextUnit = 35.sp,
    /** Static text to measure the width. The elements min width will be set to this value */
    widthHintText: String? = null
) {
    val scale = LocalConfiguration.current.screenScale()

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val minWidth = remember(scale, fontSize, widthHintText) {
        if(widthHintText.isNullOrEmpty()) Dp.Unspecified

        val style = TextStyle(
            fontSize = fontSize * scale,
            fontFamily = FontFamily(FontSourceSanseProSemibold),
            letterSpacing = 0.2.sp
        )

        val width3DigitsPx = textMeasurer.measure(widthHintText ?: "", style).size.width
        with(density) { width3DigitsPx.toDp() } + 2.dp
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((-6).dp),
        modifier = modifier.widthIn(min = minWidth)
    ) {
        Text(
            text = txt,
            color = color,
            fontSize = fontSize * scale,
            textAlign = TextAlign.End,
            fontFamily = FontFamily(FontSourceSanseProSemibold),
            letterSpacing = TextUnit(0.2f, TextUnitType.Sp),
        )

        Text(
            text = hint,
            fontSize = 14.sp * scale,
            color = textHint
        )
    }
}

@Composable
fun NotificationBox(notification: Notification, onNotificationClick: (id: Long) -> Unit) {
    val color = remember(notification) {
        var baseColor = Color(0xFF00FFB7)
        var readColor = Color(0x9900FFB7)

        // Handling of extra categories
        if (notification.category == "battery") {
            baseColor = Color(0xFFFF4D4D)
            readColor = Color(0x90FF4D4D)
        }

        if (notification.read) readColor else baseColor
    }

    val scale = LocalConfiguration.current.screenScale()

    Box(
        modifier = Modifier
            .size(16.dp * scale * 2)
            .padding(top = 6.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(
                    bounded = false, // Box is little smaller than content
                    radius = 16.dp * scale
                ),
            ) {
                onNotificationClick(notification.id)
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier) {
            if(!notification.read) {
                drawCircle(
                    color = color.copy(alpha = color.alpha - 0.2f),
                    radius = 16.dp.toPx() * scale,
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .size((if(notification.read) 27.dp else 20.dp) * scale)
        ) {
            Icon(
                modifier = Modifier.padding(2.dp),
                painter = painterResource(notification.icon),
                contentDescription = "Notification icon",
                tint = color
            )
        }
    }
}

@Composable
fun MediaControlBox(isAmbient: Boolean, playInfo: PlayInfo, mediaController: MediaController) {
    val songColors = rememberSongColorScheme(
        artworkData = playInfo.artworkData,
        title = playInfo.title,
        artist = playInfo.artist,
    )

    PlayPauseButton(
        44.dp, playInfo, isAmbient, songColors,
        onClick = {
            if (playInfo.isPlaying) mediaController.pause()
            else mediaController.play()
        }
    )
}

@Composable
fun SongText(isAmbient: Boolean, playInfo: PlayInfo) {
    val songColors = rememberSongColorScheme(
        artworkData = playInfo.artworkData,
        title = playInfo.title,
        artist = playInfo.artist,
    )

    var text = playInfo.title
    if(playInfo.artist.isNotEmpty() && !playInfo.artist.equals("Unbekannt") && (text + playInfo.artist).length < 29) {
        text = playInfo.artist + " - " + playInfo.title
    }

    Text(
        modifier = Modifier.fillMaxWidth(),
        text = text,
        textAlign = TextAlign.Center,
        color = if (isAmbient) Color.White else songColors.primary,
        fontSize = 14.sp,
        maxLines = 1
    )
}

@Composable
fun WorkoutTrackExtraTab() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 5.dp, end = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Not implemented",
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun BoxScope.HeartRateIndicator(manager: WorkoutManager) {
    val scale = LocalConfiguration.current.screenScale()

    val isExternalDevConnected = manager.workoutData.deviceState.value == DeviceConnectionState.CONNECTED && manager.type.getExternalDeviceType() != ExternalDeviceType.NONE
    val currentHr = if (isExternalDevConnected) manager.workoutData.heartRateExternal.value.value else manager.workoutData.heartRate.value.value

    CurvedLayout(modifier = Modifier
        .align(Alignment.Center)
        .rotate(90f)
    ) {
        curvedRow {
            for(i in 5 downTo 1 step 1) {
                val col = HeartRateZone.zones[i].color
                val currentZone = HeartRateZone.getZone(currentHr)

                curvedComposable(modifier = CurvedModifier.padding(ArcPaddingValues(after = 3.dp)) ) {
                    Box(modifier = Modifier
                        .height(7.dp * scale).width(15.dp * scale)
                    ) {

                        // Highlight the currently active zone
                        if (i == currentZone.id) {
                            Box(modifier = Modifier.fillMaxSize().background(color = col, shape = RoundedCornerShape(1.dp)))
                        }

                        Box(
                            modifier = Modifier
                                .height(6.dp * scale).width(14.dp * scale).align(Alignment.Center)
                        ) {
                            // Default background indicator
                            Box(
                                modifier = Modifier.fillMaxSize()
                                    .background(
                                        color = HeartRateZone.zones[i].color,
                                        shape = RoundedCornerShape(1.dp)
                                    )
                            ) {}
                            // Overlay that is always visible to make the colors less bright
                            Box(
                                modifier = Modifier.background(
                                    color = Color(0x30000000),
                                    shape = RoundedCornerShape(1.dp)
                                ).fillMaxSize()
                            )

                            if (currentZone.id <= i) {
                                // Overlay to indicate progress
                                val next = if (i == 5) 190 else HeartRateZone.zones[i + 1].min
                                var percentage = (next - currentHr) / (next.toDouble() - HeartRateZone.zones[i].min)
                                if (currentZone.id != i) percentage = 1.0

                                if (percentage > 0.2) {
                                    Box(
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .background(color = Color(0xA0000000))
                                                .align(Alignment.CenterStart)
                                                .width(14.dp * percentage.toFloat() * scale)
                                                .fillMaxHeight()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@WearPreview
@Composable
fun WorkoutTrackActionTabPreview() {
    // Initialize dummy workout manager for tests
    val manager = WorkoutManager.forPreview()

    RPoutTheme {
        WorkoutTrackActionTab(manager, {}, {}, {})
    }
}

@WearPreview
@Composable
fun WorkoutTrackingPreview() {
    // Initialize dummy workout manager for tests
    val manager = WorkoutManager.forPreview(totalKm = 22.56, heartRate = 122, mediaControlType = MediaControlType.MAIN_SCREEN)
    val notification = remember { mutableStateOf<Notification?>(Notification(0, true, R.drawable.battery_low, category = "batter")) }

    val mediaPlayInfo = dummyPlayInfo()
    val mediaController = DummyMediaController()

    LaunchedEffect(Unit) {
        while(true) {
            manager.workoutData.heartRate.value.value += 1
            delay(1.seconds)
        }
    }

    RPoutTheme {
        WorkoutTrackingScreen(
            false, manager, notification.value, -1,
            mediaPlayInfo, mediaController,
            {}, {}, {},
            onNotificationRead = { notification.value = notification.value?.copy(read = !(notification.value?.read ?: false)) }
        )
    }
}
