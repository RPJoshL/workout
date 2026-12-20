package de.rpjosh.rpout.android.activities.main.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.activities.components.AppListWithTimeText
import de.rpjosh.rpout.android.activities.components.CustomTimeText
import de.rpjosh.rpout.android.activities.main.SectionHeader
import de.rpjosh.rpout.android.activities.theme.RPoutTheme
import de.rpjosh.rpout.android.shared.controller.WorkoutController
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.devices.DeviceManager
import de.rpjosh.rpout.android.shared.devices.DeviceStateObserver
import de.rpjosh.rpout.android.shared.devices.DeviceType
import de.rpjosh.rpout.android.shared.inject.Inject
import de.rpjosh.rpout.android.shared.services.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SensorNewActivity : ComponentActivity() {

    @Inject private lateinit var workoutController: WorkoutController
    @Inject(parameters = ["SensorNew"])
    private lateinit var logger: Logger

    private var deviceManager: DeviceManager? = null
    private var searchJob: Job? = null

    val searchResults = mutableStateListOf<Device>()
    val isSearching = mutableStateOf(false)

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val allGranted = permissions.entries.all { it.value }
            if (allGranted) {
                logger.log("d", "Bluetooth permissions granted")
            } else {
                logger.log("w", "Bluetooth permissions not fully granted")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        Singleton.app(this)
        Singleton.getApp()!!.injection.inject(SensorNewActivity::class.java, null, false, this)

        checkAndRequestBluetoothPermissions()

        setContent {
            RPoutTheme {
                SensorNewScreen(
                    searchResults = searchResults,
                    isSearching = isSearching.value,
                    onSearchDevices = { searchDevices(it) },
                    onDeviceSelected = { Thread { onDeviceSelected(it) }.start() }
                )
            }
        }
    }

    private fun checkAndRequestBluetoothPermissions() {
        val permissions = mutableListOf<String>()

        if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        if (permissions.isNotEmpty()) {
            logger.log("d", "Requesting bluetooth permissions: $permissions")
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun searchDevices(typ: DeviceType) {
        searchJob?.cancel()
        deviceManager?.shutdown()

        val stateObserver = object : DeviceStateObserver {
            override fun onConnectionStateUpdated(state: DeviceConnectionState) {
                logger.log("d", "Device state: $state")
            }
        }

        val manager = typ.getManager(this, stateObserver, logger)
        deviceManager = manager

        isSearching.value = true
        searchResults.clear()

        searchJob = lifecycleScope.launch(Dispatchers.IO) {
            val existingDevices = workoutController.deviceDao().getAllDevices()

            try {
                manager.searchAvailableDevices().collect { device ->
                    withContext(Dispatchers.Main) {
                        if (searchResults.none { it.identifier == device.identifier } && existingDevices.none { it.identifier == device.identifier }) {
                            searchResults.add(device)
                        }
                    }
                }
            } catch (e: Exception) {
                logger.log("e", e, "Failed to search for devices")
            } finally {
                withContext(Dispatchers.Main) {
                    isSearching.value = false
                }
            }
        }
    }

    private fun onDeviceSelected(device: Device) {
        try {
            deviceManager?.pairDevice(device)
            val insertedId = workoutController.deviceDao().insertDevice(device)

            runOnUiThread {
                val intent = Intent(this, SensorViewActivity::class.java).apply {
                    putExtra(SensorViewActivity.INTENT_DEVICE_ID, insertedId)
                }
                startActivity(intent)
                finish()
            }
        } catch (e: Exception) {
            logger.log("e", e, "Failed to pair/save device ${device.name}")
        }
    }

    override fun onPause() {
        super.onPause()

        searchJob?.cancel()
        deviceManager?.shutdown()
        deviceManager = null
    }

    override fun onDestroy() {
        super.onDestroy()

        searchJob?.cancel()
        deviceManager?.shutdown()
        deviceManager = null
    }
}

@Composable
fun SensorNewScreen(
    searchResults: List<Device>,
    isSearching: Boolean,
    onSearchDevices: (type: DeviceType) -> Unit = {},
    onDeviceSelected: (device: Device) -> Unit = {}
) {
    var selectedDeviceType by remember { mutableStateOf<DeviceType?>(null) }
    var showTypePicker by remember { mutableStateOf(true) }

    LaunchedEffect(selectedDeviceType) {
        selectedDeviceType?.let { onSearchDevices(it) }
    }

    if (showTypePicker) {
        SensorTypeSelectionScreen(
            onTypeSelected = { type ->
                selectedDeviceType = type
                showTypePicker = false
            }
        )
    } else {
        SensorNewMainContent(
            selectedType = selectedDeviceType,
            searchResults = searchResults,
            isSearching = isSearching,
            onSelectTypeClick = { showTypePicker = true },
            onRefreshClick = { selectedDeviceType?.let { onSearchDevices(it) } },
            onDeviceSelected = onDeviceSelected
        )
    }
}

@Composable
fun SensorNewMainContent(
    selectedType: DeviceType?,
    searchResults: List<Device>,
    isSearching: Boolean,
    onSelectTypeClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDeviceSelected: (device: Device) -> Unit
) {
    val showRefreshButton = selectedType != null && !isSearching

    AppListWithTimeText(
        timeText = { mod -> CustomTimeText(
            text = if(isSearching) stringResource(R.string.sensor_searching) else stringResource(R.string.sensor_add_title),
            modifier = mod
        )},
        paddingTop = 46.dp,
        edgeButton = {
            if (showRefreshButton) {
                EdgeButton(
                    onClick = onRefreshClick
                ) {
                    Icon(
                        modifier = Modifier.size(28.dp),
                        painter = painterResource(R.drawable.baseline_refresh_24),
                        contentDescription = "Refresh sensors"
                    )
                }
            }
        }
    ) {
        item(key = "select-sensor-type") {
            if(selectedType == null) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onSelectTypeClick
                ) {
                    Text(
                        modifier = Modifier.fillMaxWidth(),
                        text = stringResource(R.string.sensor_select_type)
                    )
                }
            } else {
                Sensor(selectedType, onClick = onSelectTypeClick)
            }
        }

        if (selectedType != null) {
            item(key = "found-devices") {
                SectionHeader(text = stringResource(R.string.sensor_found_devices))
            }

            if (searchResults.isEmpty()) {
                item(key = "no-devices") {
                    Text(stringResource(R.string.sensor_no_devices))
                }
            }

            items(searchResults, key = { it.identifier }) { device ->
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = { Text(device.identifier) },
                    onClick = { onDeviceSelected(device) }
                ) {
                    Text(device.name)
                }
            }
        }
    }
}

@Composable
fun SensorTypeSelectionScreen(
    onTypeSelected: (DeviceType) -> Unit
) {
    val availableTypes = remember { DeviceType.entries }

    AppListWithTimeText(
        timeText = { mod -> CustomTimeText(
            text = stringResource(R.string.sensor_type_title),
            modifier = mod
        )}
    ) {
        items(availableTypes, key = { it.name }) { deviceType ->
            Sensor(
                typ = deviceType,
                onClick = { onTypeSelected(deviceType) }
            )
        }
    }
}

@Composable
fun Sensor(typ: DeviceType, onClick: () -> Unit = {}) {
    Button(
        modifier = Modifier.fillMaxWidth(),
        icon = {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(R.drawable.heart),
                contentDescription = "Sensor"
            )
        },
        onClick = onClick
    ) {
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = "${typ.brand} ${typ.deviceName}"
        )
    }
}

@WearPreview
@Composable
fun SensorNewPreview() {
    RPoutTheme {
        SensorNewScreen(
            isSearching = true,
            searchResults = listOf(
                Device(
                    identifier = "DEV_1",
                    name = "Polar H10",
                    type = DeviceType.POLAR_H10.name
                ),
                Device(
                    identifier = "DEV_2",
                    name = "Polar H9",
                    type = DeviceType.POLAR_H10.name
                ),
            )
        )
    }
}
