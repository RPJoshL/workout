package de.rpjosh.rpout.android.activities.main.workoutstart

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaPlayer
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.rpjosh.rpout.android.activities.WearPreview
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureClickIndicatorState
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.RPout
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.components.GpsStatusIndicator
import de.rpjosh.rpout.android.activities.components.IndicatorTypes
import de.rpjosh.rpout.android.activities.main.workouttracking.ExternalWorkoutActivity
import de.rpjosh.rpout.android.activities.main.workouttracking.WorkoutTrackingActivity
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.activities.theme.backgroundLighter
import de.rpjosh.rpout.android.activities.theme.error
import de.rpjosh.rpout.android.activities.theme.textHintDarker
import de.rpjosh.rpout.android.shared.controller.AppController
import de.rpjosh.rpout.android.shared.devices.Capability
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.models.ExternalDeviceType
import de.rpjosh.rpout.android.shared.models.GPSMode
import de.rpjosh.rpout.android.shared.services.Tr
import de.rpjosh.rpout.android.workout.State
import de.rpjosh.rpout.android.workout.SupportedCapabilities
import de.rpjosh.rpout.android.workout.WorkoutManager
import de.rpjosh.rpout.android.workout.WorkoutTrackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

class WorkoutStartActivity : ComponentActivity() {

    private lateinit var workoutManager: WorkoutManager

    private var availableDevices: MutableList<Device> = mutableStateListOf()
    private val isStarting = mutableStateOf(false)

    // Manager that is already initialized
    private val managerForUI = mutableStateOf<WorkoutManager?>(null)

    /** Whether the workout is already started -> don't stop exercise */
    @Volatile private var isStarted = false

    companion object {
        const val KEY_TYPE_ID = "TYPE_ID"
        const val INTENT_WORKOUT_INITED = "WORKOUT_STARTED"
        const val BROADCAST_FILTER_ACTION = "WORKOUT_START_BROADCAST_ACTION"
    }

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getBooleanExtra(INTENT_WORKOUT_INITED, false)) {
                // Nothing to handle currently
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()

        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        // Do not turn display off
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Get provided workout type ID
        var typeId = 1L
        intent.extras?.let {
            typeId = it.getLong(KEY_TYPE_ID)
        }

        // Register broadcast listener
        registerReceiver(broadcastReceiver, IntentFilter(BROADCAST_FILTER_ACTION), RECEIVER_EXPORTED)

        // Initialize workout manager
        workoutManager = WorkoutManager(typeId)
        Singleton.appController.injection.inject(WorkoutManager::class.java, null,  false, workoutManager)
        Thread{
            workoutManager.init()
            WorkoutManager.workoutManager = workoutManager

            // Load available devices
            val devices = workoutManager.deviceDao().getAllDevices()

            runOnUiThread {
                availableDevices.addAll(devices)
                managerForUI.value = workoutManager
            }

            // Start the tracking
            val serviceIntent = Intent(RPout.getAppContext(), WorkoutTrackService::class.java)
            serviceIntent.action = "START"
            ContextCompat.startForegroundService(this, serviceIntent)
        }.start()

        setContent {
            RPoutTheme {
                WorkoutStartScreen(managerForUI.value, availableDevices, isStarting) { onStartExercise() }
            }
        }
    }

    private fun onStartExercise() {
        // Special flow for external workouts as we don't use the exercise client
        if(workoutManager.type.getExternalDeviceType() == ExternalDeviceType.EXTERNAL_WORKOUT) {
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        workoutManager.startExternal()
                    }

                    val intent = Intent(this@WorkoutStartActivity, ExternalWorkoutActivity::class.java).apply{
                        putExtra(ExternalWorkoutActivity.KEY_WORKOUT_ID, workoutManager.gpsWorkout.id)
                    }
                    startActivity(intent)

                    // Workout will be finished in onPause
                    finish()
                } catch (e: Exception) {
                    AppController.logger.log("e", e, "Failed to start offline workout")
                    runOnUiThread {
                        Toast.makeText(this@WorkoutStartActivity, "Error", Toast.LENGTH_LONG).show()

                        // So the user has the possibility to try again
                        isStarting.value = false
                    }
                }
            }.start()

            return
        }

        isStarted = true
        val intent = Intent(this, WorkoutTrackingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        finish()
    }

    override fun onPause() {
        super.onPause()

        // Stop the tracking
        if (!isStarted) {
            val serviceIntent = Intent(RPout.getAppContext(), WorkoutTrackService::class.java)
            serviceIntent.action = "STOP"
            ContextCompat.startForegroundService(this, serviceIntent)
        }
    }
    override fun onDestroy() {
        super.onDestroy()

        unregisterReceiver(broadcastReceiver)

        // Workout tracker is already stopped in onPause
    }

    override fun onResume() {
        super.onResume()

        // Start the tracking (again)
        val serviceIntent = Intent(RPout.getAppContext(), WorkoutTrackService::class.java)
        serviceIntent.action = "START"
        ContextCompat.startForegroundService(this, serviceIntent)
    }
}

@Composable
fun WorkoutStartScreen(manager: WorkoutManager?, availableDevices: List<Device>, isStarting: MutableState<Boolean>, onStart: () -> Unit) {
    val scope = rememberCoroutineScope()

    // States that are shared between the two pages and must be in sync
    val gpsMode = remember(manager) { mutableStateOf(manager?.type?.getGPSMode() ?: GPSMode.DEFAULT) }
    val externalDeviceType = remember(manager) { mutableStateOf(
        if(manager?.type?.externalDevice != null) manager.type.getExternalDeviceType() else ExternalDeviceType.NONE
    )}
    val externalDevice = remember(manager) { mutableStateOf(manager?.type?.externalDevice) }
    val selectedDevice = availableDevices.find { it.id == externalDevice.value }

    val pagerState = rememberPagerState { 2 }

    AppScaffold(
        timeText = {}
    ) {
        if(manager == null) {
            return@AppScaffold
        }

        ScreenScaffold {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { index ->
                AnimatedPage(index, pagerState) {
                    when(index) {
                        0 -> StartPage(
                            manager, gpsMode, externalDeviceType,
                            externalDevice = selectedDevice,
                            isStarting = isStarting,
                            onGoToSettings = { scope.launch { pagerState.animateScrollToPage(1) } },
                            onStart = onStart
                        )
                        1 -> SettingsPage(
                            manager = manager,
                            gpsMode = gpsMode,
                            externalDeviceType = externalDeviceType,
                            externalDevice = externalDevice,
                            availableDevices = availableDevices,
                            isVisible = pagerState.currentPage == 1
                        )
                    }
                }
            }

            HorizontalPageIndicator(
                pagerState = pagerState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp, start = 1.dp)
            )
        }
    }
}

@Composable
fun StartPage(
    manager: WorkoutManager,
    gpsMode: MutableState<GPSMode>,
    externalDeviceType: MutableState<ExternalDeviceType>,
    externalDevice: Device?,
    isStarting: MutableState<Boolean>,
    onGoToSettings: () -> Unit,
    onStart: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    /** Whether the GPS and external devices are connected */
    val gpsConnected = if (manager.healthSupportedCapabilities?.gps == false) {
        manager.workoutData.location.value.value.latitude != 0.0
    } else {
        manager.state.value == State.READY
    }
    val externalDeviceConnected = externalDeviceType.value == ExternalDeviceType.NONE || manager.workoutData.deviceState.value == DeviceConnectionState.CONNECTED

    val startingProgress = remember { Animatable(0f) }
    LaunchedEffect(isStarting.value) {
        if(!isStarting.value) startingProgress.snapTo(0f)
    }

    val gestureConfig = rememberOneHandedGestureConfiguration(
        action = OneHandedGestureAction.Primary,
        gestureId = "workout_start"
    )
    val gestureIndicatorState = remember { OneHandedGestureClickIndicatorState() }
    val startInteractionSource = remember { MutableInteractionSource() }

    val configuration = LocalConfiguration.current
    val scale = (configuration.screenWidthDp / 192f).coerceAtLeast(1.0f)

    val phoneConnected = remember { mutableStateOf(true) }
    LaunchedEffect(gpsMode.value) {
        while (gpsMode.value == GPSMode.USE_PHONE) {
            delay(200.milliseconds) // Start delay is expected until connection to phone was validated
            phoneConnected.value = manager.phoneTracking.initialPhoneConnected
            delay(200.milliseconds)
        }
    }

    /** Whether the start is disabled */
    val startDisabled = manager.state.value == State.ERROR || (
            externalDeviceType.value == ExternalDeviceType.EXTERNAL_WORKOUT && manager.workoutData.deviceState.value != DeviceConnectionState.CONNECTED
    )

    val isPreview = LocalInspectionMode.current
    val onClickStart: () -> Unit = {
        coroutineScope.launch {
            if (startDisabled || isStarting.value) {
                return@launch
            }

            if (isPreview) {
                isStarting.value = true
                startingProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 3000, easing = LinearEasing)
                )
                return@launch
            }

            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val vibrator = context.getSystemService(Vibrator::class.java)
                    val mediaPlayer = MediaPlayer.create(context, R.raw.start_tick)
                    mediaPlayer?.setVolume(0.15f, 0.15f)
                    mediaPlayer?.start()
                    mediaPlayer?.setOnCompletionListener { it.release() }

                    val pattern = longArrayOf(150, 1000, 120, 1000, 120, 1000, 120, 120, 120)
                    val amplitude = intArrayOf(255, 0, 230, 0, 230, 0, 255, 0, 255)
                    val vibrationEffect = VibrationEffect.createWaveform(pattern, amplitude, -1)
                    vibrator?.vibrate(vibrationEffect)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // Give UI some time to hide elements
            delay(100.milliseconds)
            isStarting.value = true
            startingProgress.snapTo(0f)
            delay(100.milliseconds)

            // Real-time progress timer (independent of system animation scale / developer options).
            // Just because I'm using it and the experience is otherwise bad :)
            val startTime = System.currentTimeMillis()
            val durationMs = 3200L

            while (isActive) {
                val elapsed = System.currentTimeMillis() - startTime
                val progress = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
                startingProgress.snapTo(progress)

                if (progress >= 1f) break
                delay(16.milliseconds)
            }

            // Play start confirmation sound in application context so the sound
            // survives activity change
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val mediaPlayer2 = MediaPlayer.create(context, R.raw.start_start)
                    mediaPlayer2?.setVolume(0.15f, 0.15f)
                    mediaPlayer2?.start()
                    mediaPlayer2?.setOnCompletionListener { it.release() }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            delay(50.milliseconds)
            onStart()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 2.dp, end = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        val types = mutableListOf<IndicatorTypes>()

        // We want to indicate one time location requests but doesn't want to display a successfull location request
        if (manager.healthSupportedCapabilities?.gps == true || !gpsConnected) types.add(IndicatorTypes("GPS", gpsConnected))
        if (externalDeviceType.value != ExternalDeviceType.NONE) types.add(IndicatorTypes("DEV", externalDeviceConnected))

        GpsStatusIndicator(
            types = types,
            onClick = {
                manager.reconnect()
            }
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = manager.type.getName(Tr.getUsedLanguage()),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = if(manager.type.getName(Tr.getUsedLanguage()).length > 10) 24.dp else 14.dp),
                fontWeight = FontWeight.Bold,
                color = manager.typeAccentColor.value
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .padding(start = 8.dp, end = 8.dp, top = 12.dp)
            ) {
                if (!isStarting.value) {
                    val showGPSToggle = manager.type.isGPSTrackingSupported() && gpsMode.value != GPSMode.DISABLED
                    val usePhone = gpsMode.value == GPSMode.USE_PHONE

                    Button(
                        modifier = Modifier
                            .size(43.dp * scale)
                            .border(
                                width = 2.dp,
                                color = if(!showGPSToggle) Color.Transparent
                                        else if(usePhone && !phoneConnected.value) error
                                        else if(usePhone) manager.typeAccentColor.value
                                        else textHintDarker, CircleShape
                            ),
                        onClick = {
                            if(!showGPSToggle) {
                                onGoToSettings()
                                return@Button
                            }

                            val newMode = if(usePhone) GPSMode.DEFAULT else GPSMode.USE_PHONE
                            gpsMode.value = newMode
                            Thread{ manager.changeSettings(context, gpsMode = newMode) }.start()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = backgroundLighter),
                    ) {
                        Icon(
                            painter = painterResource(
                                if(showGPSToggle) R.drawable.ic_phone else R.drawable.settings
                            ),
                            contentDescription = "Settings",
                            modifier = Modifier.size(22.dp * scale),
                            tint = manager.typeAccentColor.value.copy(alpha = if(usePhone) 1.0f else 0.6f)
                        )
                    }
                }

                val buttonSize = 54.dp * scale
                val progressStrokeWidth = 3.dp * scale
                val buttonPadding = 3.dp * scale

                Box(
                    modifier = Modifier.size(buttonSize + (progressStrokeWidth * 2) + (buttonPadding * 2)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isStarting.value) {
                        // CircularProgressIndicater lagged a lot
                        Canvas(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val stroke = progressStrokeWidth.toPx()
                            val radius = (size.minDimension - stroke) / 2f

                            drawCircle(
                                color = backgroundLighter,
                                radius = radius,
                                style = Stroke(width = stroke)
                            )

                            drawArc(
                                color = manager.typeAccentColor.value,
                                startAngle = -90f,
                                sweepAngle = 360f * startingProgress.value.coerceIn(0f, 1f),
                                useCenter = false,
                                style = Stroke(
                                    width = stroke,
                                    cap = StrokeCap.Round
                                )
                            )
                        }
                    }

                    Button(
                        shape = CircleShape,
                        interactionSource = startInteractionSource,
                        modifier = Modifier
                            .size(buttonSize)
                            .oneHandedGesture(
                                gestureConfiguration = gestureConfig,
                                interactionSource = startInteractionSource,
                                onGestureLabel = "start workout",
                                onGestureAvailable = {
                                    coroutineScope.launch { gestureIndicatorState.showIndicator() }
                                },
                                onGesture = onClickStart,
                            ),
                        onClick = onClickStart,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (startDisabled || isStarting.value) backgroundLighter else manager.typeAccentColor.value
                        ),
                    ) {
                        OneHandedGestureClickIndicator(gestureConfig, gestureIndicatorState) {
                            Icon(
                                painter = painterResource(R.drawable.start),
                                contentDescription = "Start",
                                modifier = Modifier.size(28.dp * scale),
                                tint = if (isStarting.value) manager.typeAccentColor.value else Color.Black,
                            )
                        }
                    }
                }

                if (!isStarting.value) {
                    val showExternalDevice = externalDevice != null

                    Button(
                        onClick = {
                            if(!showExternalDevice) {
                                onGoToSettings()
                                return@Button
                            }

                            val newType = when(externalDeviceType.value) {
                                ExternalDeviceType.NONE -> ExternalDeviceType.HEART_RATE
                                ExternalDeviceType.HEART_RATE -> {
                                    if(externalDevice.getDeviceType()?.capability?.contains(Capability.OFFLINE_WORKOUT) == true) {
                                        ExternalDeviceType.EXTERNAL_WORKOUT
                                    } else {
                                        ExternalDeviceType.NONE
                                    }
                                }
                                ExternalDeviceType.EXTERNAL_WORKOUT -> ExternalDeviceType.NONE
                            }

                            externalDeviceType.value = newType
                            Thread{ manager.changeSettings(context, externalDeviceType = newType) }.start()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = backgroundLighter),
                        modifier = Modifier
                            .size(43.dp * scale)
                            .border(
                                width = 2.dp,
                                color = if(!showExternalDevice || externalDeviceType.value == ExternalDeviceType.NONE) Color.Transparent
                                else if(manager.workoutData.deviceState.value != DeviceConnectionState.CONNECTED) error
                                else manager.typeAccentColor.value, CircleShape
                            ),
                    ) {
                        Icon(
                            painter = painterResource(
                                if(showExternalDevice) {
                                    if(externalDeviceType.value == ExternalDeviceType.EXTERNAL_WORKOUT) R.drawable.baseline_airplanemode_active_24
                                    else R.drawable.heart
                                } else R.drawable.settings
                            ),
                            contentDescription = "Settings",
                            modifier = Modifier.size(22.dp * scale),
                            tint = manager.typeAccentColor.value
                        )
                    }
                }
            }

            val heartRate = if(externalDeviceType.value == ExternalDeviceType.NONE) manager.workoutData.heartRate else manager.workoutData.heartRateExternal

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.heart),
                    contentDescription = "Heart rate",
                    modifier = Modifier.size(18.dp),
                    tint = heartRate.color.value
                )
                Text(
                    text = heartRate.value.value.toString(),
                    fontSize = 15.sp,
                    color = heartRate.color.value
                )
            }
        }
    }
}

@WearPreview
@Composable
fun WorkoutStartPreview() {
    val isStarting = remember { mutableStateOf(false) }

    // Initialize dummy workout manager for tests
    val manager = WorkoutManager.forPreview()

    manager.type.gpsMode = GPSMode.USE_PHONE.id
    manager.type.externalDeviceType = ExternalDeviceType.HEART_RATE.id

    manager.type.externalDevice = 20
    manager.healthSupportedCapabilities = SupportedCapabilities(gps = true)

    RPoutTheme {
        WorkoutStartScreen(manager, listOf(
            Device(20, "", "", "")
        ), isStarting, onStart = {})
    }
}
