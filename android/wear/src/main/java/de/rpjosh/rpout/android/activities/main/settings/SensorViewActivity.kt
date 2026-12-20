package de.rpjosh.rpout.android.activities.main.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.activities.components.AppListWithTimeText
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.activities.theme.text
import de.rpjosh.rpout.android.shared.controller.WorkoutController
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.devices.DeviceDataObserver
import de.rpjosh.rpout.android.shared.models.HeartRateZone
import de.rpjosh.rpout.android.shared.devices.DeviceManager
import de.rpjosh.rpout.android.shared.devices.DeviceStateObserver
import de.rpjosh.rpout.android.shared.devices.LiveData
import de.rpjosh.rpout.android.shared.inject.Inject
import de.rpjosh.rpout.android.shared.services.Logger
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

class SensorViewActivity : ComponentActivity() {

    companion object {
        const val INTENT_DEVICE_ID = "deviceId"
    }

    @Inject private lateinit var workoutController: WorkoutController
    @Inject(parameters = ["SensorView"])
    private lateinit var logger: Logger

    private val deviceState = mutableStateOf<Device?>(null)
    private val connectionState = mutableStateOf(DeviceConnectionState.DISCONNECTED)
    private val heartRateState = mutableStateOf<Int?>(null)

    private var deviceManager: DeviceManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        Singleton.app(this)
        Singleton.getApp()!!.injection.inject(SensorViewActivity::class.java, null, false, this)

        setContent {
            RPoutTheme {
                deviceState.value?.let {
                    SensorViewScreen(
                        device = it,
                        connectionState = connectionState.value,
                        heartRate = heartRateState.value,
                        onDeleteClick = {
                            Thread { deleteDevice(it.id) }.start()
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        loadDevice()
    }

    private fun loadDevice() {
        val deviceId = intent.getLongExtra(INTENT_DEVICE_ID, 0L)

        if (deviceId != 0L) {
            Thread {
                workoutController.deviceDao().getDeviceById(deviceId)?.let {
                    deviceState.value = it
                    connectToDevice(it)
                }
            }.start()
        }
    }

    private fun connectToDevice(device: Device) {
        deviceManager?.shutdown()

        val type = device.getDeviceType() ?: return

        val stateObserver = object : DeviceStateObserver {
            override fun onConnectionStateUpdated(state: DeviceConnectionState) {
                runOnUiThread {
                    connectionState.value = state
                }
            }
        }

        val manager = type.getManager(this, stateObserver, logger)
        deviceManager = manager

        val observer = object : DeviceDataObserver {
            override fun onNewDeviceData(data: List<LiveData>) {
                val latestHr = data.filter { it.heartRate != null }
                    .maxByOrNull { it.timestamp }?.heartRate

                if (latestHr != null) {
                    runOnUiThread {
                        heartRateState.value = latestHr
                    }
                }
            }
        }

        manager.prepareLiveTracking(device, observer)
    }

    private fun deleteDevice(deviceId: Long) {
        workoutController.deviceDao().deleteDeviceById(deviceId)
        runOnUiThread {
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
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
fun SensorViewScreen(
    device: Device,
    connectionState: DeviceConnectionState = DeviceConnectionState.DISCONNECTED,
    heartRate: Int? = null,
    onDeleteClick: () -> Unit = {}
) {
    val isConnected = (connectionState == DeviceConnectionState.CONNECTED)

    val iconRotate = remember { mutableFloatStateOf(0f) }
    val iconRotating by animateFloatAsState(
        targetValue = iconRotate.floatValue,
        animationSpec = tween(3000),
        label = "Connecting rotating icon"
    )

    LaunchedEffect(isConnected) {
        var isDark = false

        while (!isConnected) {
            delay(1000.milliseconds)
            isDark = !isDark
            if (isDark) iconRotate.floatValue += 360f
        }
    }

    AppListWithTimeText(
        verticalArrangement = 6.dp,
        edgeButton = {
            EdgeButton(
                onClick = onDeleteClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Icon(
                    painter = painterResource(R.drawable.baseline_delete_24),
                    contentDescription = "Delete sensor",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    ) {
        item(key = "connection-status") {
            if (isConnected) {
                Icon(
                    painter = painterResource(R.drawable.check),
                    contentDescription = stringResource(R.string.sensor_status_connected),
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            } else {

                Icon(
                    painter = painterResource(R.drawable.gps_connecting),
                    contentDescription = stringResource(R.string.sensor_status_connecting),
                    modifier = Modifier
                        .size(36.dp)
                        .rotate(iconRotating),
                    tint = text
                )
            }
        }

        item{/* Spacer */}

        item(key = "sensor-name") {
            Text(
                text = device.name
            )
        }

        if (device.identifier.isNotEmpty()) {
            item(key = "sensor-identifier") {
                Text(
                    text = stringResource(R.string.sensor_id_label, device.identifier)
                )
            }
        }

        if (heartRate != null) {
            val hrColor = HeartRateZone.getZone(heartRate).color

            item(key = "sensor-live-hr") {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.heart),
                        contentDescription = "Heart rate",
                        modifier = Modifier.size(20.dp),
                        tint = hrColor
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$heartRate bpm",
                        color = hrColor
                    )
                }
            }
        }
    }
}

@WearPreview
@Composable
fun SensorViewPreview() {
    RPoutTheme {
        SensorViewScreen(
            device = Device(
                id = 1,
                identifier = "00:11:22:33:44:55",
                name = "Polar H10 123456",
                type = "POLAR_H10"
            ),
            connectionState = DeviceConnectionState.CONNECTING,
            heartRate = 135
        )
    }
}
