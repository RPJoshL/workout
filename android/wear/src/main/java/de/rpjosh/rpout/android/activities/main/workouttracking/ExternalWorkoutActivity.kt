package de.rpjosh.rpout.android.activities.main.workouttracking

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.activities.components.AppListWithTimeText
import de.rpjosh.rpout.android.activities.main.WorkoutFinishedActivity
import de.rpjosh.rpout.android.complication.ExternalWorkoutComplication
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.activities.theme.backgroundLighter
import de.rpjosh.rpout.android.activities.theme.text
import de.rpjosh.rpout.android.activities.theme.textBlue
import de.rpjosh.rpout.android.activities.theme.textGreen
import de.rpjosh.rpout.android.shared.controller.WorkoutController
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.devices.DeviceManager
import de.rpjosh.rpout.android.shared.devices.DeviceStateObserver
import de.rpjosh.rpout.android.shared.devices.OfflineWorkoutStatus
import de.rpjosh.rpout.android.shared.inject.Inject
import de.rpjosh.rpout.android.shared.models.GpsWorkout
import de.rpjosh.rpout.android.shared.services.Logger
import de.rpjosh.rpout.android.shared.services.ResponseViewInterface
import de.rpjosh.rpout.android.shared.services.Tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ExternalWorkoutActivity : ComponentActivity() {

    companion object {
        const val KEY_WORKOUT_ID = "workoutId"
    }

    @Inject private lateinit var workoutController: WorkoutController
    @Inject private lateinit var responseView: ResponseViewInterface
    @Inject(parameters = ["ExternalWorkout"])
    private lateinit var logger: Logger

    private val workoutState = mutableStateOf<GpsWorkout?>(null)
    private val connectionState = mutableStateOf(DeviceConnectionState.DISCONNECTED)
    private val offlineStatusState = mutableStateOf<OfflineWorkoutStatus?>(null)

    private val device = mutableStateOf<Device?>(null)
    private var deviceManager: DeviceManager? = null
    private var autoCloseJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        // Keep display on
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        Singleton.app(this)
        Singleton.getApp()!!.injection.inject(ExternalWorkoutActivity::class.java, null, false, this)

        setContent {
            RPoutTheme {
                val workout = workoutState.value
                if (workout != null) {
                    ExternalWorkoutScreen(
                        workout = workout,
                        connectionState = connectionState.value,
                        offlineStatus = offlineStatusState.value,
                        onStopClick = { stopExternalWorkout(workout) },
                        onDeleteClick = { deleteExternalWorkout(workout) }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        loadWorkoutAndConnect()

        autoCloseJob?.cancel()
        autoCloseJob = lifecycleScope.launch {
            delay(120.seconds)
            logger.log("d", "2 minute timeout reached - closing ExternalWorkoutActivity")
            finish()
        }
    }

    private fun loadWorkoutAndConnect() {
        val workoutId = intent.getLongExtra(KEY_WORKOUT_ID, 0L)
        if (workoutId == 0L) {
            finish()
            return
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val workout = workoutController.dao().getWorkout(workoutId)

            // Validate workout state
            if(workout?.deviceId == null || workout.isFinished || !workout.isExternal) {
                finish()
                return@launch
            }

            withContext(Dispatchers.Main) {
                workoutState.value = workout
            }

            val dbDevice = workoutController.deviceDao().getDeviceById(workout.deviceId!!)
            withContext(Dispatchers.Main) {
                device.value = dbDevice
            }

            if (dbDevice != null) {
                connectAndCheckWorkout(dbDevice, workout)
            }
        }
    }

    private fun connectAndCheckWorkout(device: Device, workout: GpsWorkout) {
        deviceManager?.shutdown()

        val type = device.getDeviceType() ?: return

        val stateObserver = object : DeviceStateObserver {
            override fun onConnectionStateUpdated(state: DeviceConnectionState) {
                runOnUiThread {
                    connectionState.value = state
                    if (state == DeviceConnectionState.CONNECTED) {
                        checkOfflineWorkoutStatus(device, workout)
                    }
                }
            }
        }

        val manager = type.getManager(this, stateObserver, logger)
        deviceManager = manager
        manager.connect(device)
    }

    private fun checkOfflineWorkoutStatus(device: Device, workout: GpsWorkout) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val status = deviceManager?.checkOfflineWorkout(device, workout)
                withContext(Dispatchers.Main) {
                    offlineStatusState.value = status
                }
            } catch (e: Exception) {
                logger.log("e", e, "Failed to check offline workout status")

                withContext(Dispatchers.Main) {
                    offlineStatusState.value = OfflineWorkoutStatus.NOT_FOUND
                }
            }
        }
    }

    private fun stopExternalWorkout(workout: GpsWorkout) {
        val targetDevice = device.value

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if(targetDevice == null || deviceManager == null) {
                    responseView.displayError(Tr.get("workout_noDeviceConnected"))
                    return@launch
                }

                val points = try {
                    deviceManager?.stopOfflineWorkout(targetDevice, workout) ?: emptyList()
                } catch (e: Exception) {
                    logger.log("e", e, "Failed to stop offline workout on external device")
                    responseView.displayError(e.message ?: Tr.get("workout_stopError"))
                    return@launch
                }

                if (points.isNotEmpty()) {
                    workoutController.dao().insertGpsWorkoutPoints(points)
                }

                workout.isFinished = true
                workout.endTime = System.currentTimeMillis() / 1000
                workoutController.dao().updateWorkout(workout)

                ExternalWorkoutComplication.requestUpdate(this@ExternalWorkoutActivity)

                withContext(Dispatchers.Main) {
                    val intent = Intent(this@ExternalWorkoutActivity, WorkoutFinishedActivity::class.java).apply {
                        putExtra(WorkoutFinishedActivity.KEY_WORKOUT_ID, workout.id)
                    }
                    startActivity(intent)
                    finish()
                }
            } catch (e: Exception) {
                logger.log("e", e, "Failed to stop external workout")
                responseView.displayError(e.message ?: Tr.get("workout_stopError"))
            }
        }
    }

    private fun deleteExternalWorkout(workout: GpsWorkout) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                workoutController.dao().deleteWorkout(workout.id)

                ExternalWorkoutComplication.requestUpdate(this@ExternalWorkoutActivity)

                withContext(Dispatchers.Main) {
                    finish()
                }
            } catch (e: Exception) {
                logger.log("e", e, "Failed to delete external workout")
            }
        }
    }

    override fun onPause() {
        super.onPause()

        autoCloseJob?.cancel()
        autoCloseJob = null

        deviceManager?.disconnect()
        deviceManager?.shutdown()
        deviceManager = null
    }

    override fun onDestroy() {
        super.onDestroy()

        deviceManager?.disconnect()
        deviceManager?.shutdown()
        deviceManager = null
    }
}

@Composable
fun ExternalWorkoutScreen(
    workout: GpsWorkout,
    connectionState: DeviceConnectionState = DeviceConnectionState.DISCONNECTED,
    offlineStatus: OfflineWorkoutStatus? = null,
    onStopClick: () -> Unit = {},
    onDeleteClick: () -> Unit = {}
) {
    val scale = LocalConfiguration.current.screenScale()

    val isConnected = (connectionState == DeviceConnectionState.CONNECTED)
    val isRunning = (isConnected && offlineStatus == OfflineWorkoutStatus.RUNNING)
    val isStopped = (isConnected && offlineStatus == OfflineWorkoutStatus.STOPPED)
    val isError = offlineStatus == OfflineWorkoutStatus.NOT_FOUND

    val iconRotate = remember { mutableFloatStateOf(0f) }
    val iconRotating by animateFloatAsState(
        targetValue = iconRotate.floatValue,
        animationSpec = tween(3000),
        label = "External workout status icon"
    )

    LaunchedEffect(isConnected) {
        var step = false
        while (!isConnected) {
            delay(1000.milliseconds)
            step = !step
            if (step) iconRotate.floatValue += 360f
        }
    }

    var durationSeconds by remember { mutableLongStateOf((System.currentTimeMillis() / 1000) - workout.startTime) }

    LaunchedEffect(workout.startTime, isRunning) {
        while (isRunning) {
            durationSeconds = (System.currentTimeMillis() / 1000) - workout.startTime
            delay(1000.milliseconds)
        }
    }

    AppListWithTimeText(
        verticalArrangement = 8.dp,
        paddingTop = 32.dp,
        paddingBottom = 10.dp
    ) {
        item(key = "status-header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isRunning) {
                    if(LocalConfiguration.current.screenWidthDp >= 225) {
                        Icon(
                            painter = painterResource(R.drawable.check),
                            contentDescription = "Status",
                            modifier = Modifier.size(24.dp),
                            tint = textGreen
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(R.string.external_workout_running),
                        color = textGreen,
                        fontWeight = FontWeight.Bold
                    )
                } else if (isStopped) {
                    if(LocalConfiguration.current.screenWidthDp >= 225) {
                        Icon(
                            painter = painterResource(R.drawable.stop),
                            contentDescription = "Status",
                            modifier = Modifier.size(20.dp),
                            tint = text
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(R.string.external_workout_stopped),
                        color = text,
                        fontWeight = FontWeight.Bold
                    )
                } else if (isError) {
                    Icon(
                        painter = painterResource(R.drawable.baseline_delete_24),
                        contentDescription = "Status",
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.external_workout_error),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.gps_connecting),
                        contentDescription = "Status",
                        modifier = Modifier
                            .size(24.dp)
                            .rotate(iconRotating)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sensor_status_connecting),
                    )
                }
            }
        }

        item(key = "workout-duration") {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (isRunning) {
                    val hrs = durationSeconds / 3600
                    val mins = (durationSeconds % 3600) / 60
                    val secs = durationSeconds % 60
                    val formattedDuration = if (hrs > 0) {
                        String.format("%02d:%02d:%02d", hrs, mins, secs)
                    } else {
                        String.format("%02d:%02d", mins, secs)
                    }

                    Text(
                        text = formattedDuration,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = textBlue,
                        textAlign = TextAlign.Center
                    )
                } else {
                    val dateTime = LocalDateTime.ofInstant(
                        Instant.ofEpochSecond(workout.startTime),
                        ZoneId.systemDefault()
                    )
                    val formattedStartTime = dateTime.format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))

                    Text(
                        text = "Start: $formattedStartTime",
                        fontSize = 16.sp,
                        color = text,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item(key = "workout-actions-row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onDeleteClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.size(50.dp * scale)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.baseline_delete_24),
                        contentDescription = "Delete",
                        modifier = Modifier.size(25.dp * scale)
                    )
                }

                Button(
                    onClick = onStopClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = backgroundLighter,
                        contentColor = text
                    ),
                    modifier = Modifier.size(50.dp * scale)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.stop),
                        contentDescription = "Stop",
                        modifier = Modifier.size(25.dp * scale)
                    )
                }
            }
        }
    }
}

@WearPreview
@Composable
fun ExternalWorkoutPreview() {
    RPoutTheme {
        ExternalWorkoutScreen(
            workout = GpsWorkout(
                id = 1L,
                type = 1L,
                isExternal = true,
                startTime = (System.currentTimeMillis() / 1000) - 1250
            ),
            connectionState = DeviceConnectionState.CONNECTED,
            offlineStatus = OfflineWorkoutStatus.RUNNING
        )
    }
}
