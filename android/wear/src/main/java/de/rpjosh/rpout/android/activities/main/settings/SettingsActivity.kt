package de.rpjosh.rpout.android.activities.main.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.activities.main.SectionHeader
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.shared.controller.WorkoutController
import de.rpjosh.rpout.android.shared.devices.Device

class SettingsActivity : ComponentActivity() {

    private lateinit var workoutController: WorkoutController
    private val savedDevices = mutableStateListOf<Device>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        if (Singleton.getApp() == null) Singleton.app(this)
        workoutController = Singleton.appController.injection.inject(WorkoutController::class.java, null, false)

        setContent {
            RPoutTheme {
                SettingsScreen(
                    devices = savedDevices,
                    onDeviceClick = { openDeviceView(it) },
                    onAddSensorClick = { openNewSensorScreen() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        loadDevices()
    }

    private fun loadDevices() {
        Thread {
            val list = workoutController.deviceDao().getAllDevices()

            runOnUiThread {
                savedDevices.clear()
                savedDevices.addAll(list)
            }
        }.start()
    }

    private fun openDeviceView(device: Device) {
        val intent = Intent(this, SensorViewActivity::class.java).apply {
            putExtra(SensorViewActivity.INTENT_DEVICE_ID, device.id)
        }

        startActivity(intent)
    }

    private fun openNewSensorScreen() {
        startActivity(Intent(this, SensorNewActivity::class.java))
    }
}

@Composable
fun SettingsScreen(
    devices: List<Device>,
    onDeviceClick: (Device) -> Unit,
    onAddSensorClick: () -> Unit
) {
    val listState = remember { ScalingLazyListState() }

    ScreenScaffold(scrollState = listState) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            flingBehavior = ScalingLazyColumnDefaults.snapFlingBehavior(state = listState),
            contentPadding = PaddingValues(
                top = 8.dp,
                start = 12.dp,
                end = 12.dp,
                bottom = 40.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            anchorType = ScalingLazyListAnchorType.ItemCenter,
            autoCentering = null
        ) {
            item(key = "header-sensors") {
                SectionHeader(text = stringResource(R.string.settings_sensors_section))
            }

            items(devices, key = { it.id }) { device ->
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    icon = {
                        Icon(
                            modifier = Modifier.size(24.dp),
                            painter = painterResource(R.drawable.heart),
                            contentDescription = "Sensor"
                        )
                    },
                    onClick = { onDeviceClick(device) }
                ) {
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        text = device.name
                    )
                }
            }

            item(key = "add-sensor") {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    icon = {
                        Icon(
                            modifier = Modifier.size(24.dp),
                            painter = painterResource(R.drawable.baseline_add_24),
                            contentDescription = "Add device"
                        )
                    },
                    onClick = onAddSensorClick
                ) {
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        text = stringResource(R.string.settings_connect_sensor)
                    )
                }
            }
        }
    }
}

@WearPreview
@Composable
fun SettingsPreview() {
    val sampleDevices = listOf(
        Device(id = 1, identifier = "00:11:22:33:44:55", name = "Polar H10", type = "POLAR_H10")
    )

    RPoutTheme {
        SettingsScreen(
            devices = sampleDevices,
            onDeviceClick = {},
            onAddSensorClick = {}
        )
    }
}
