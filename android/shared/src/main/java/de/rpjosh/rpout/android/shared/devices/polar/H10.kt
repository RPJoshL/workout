package de.rpjosh.rpout.android.shared.devices.polar

import android.content.Context
import android.util.Log
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApiCallbackProvider
import com.polar.sdk.api.PolarBleApiDefaultImpl
import com.polar.sdk.api.PolarH10OfflineExerciseApi
import com.polar.sdk.api.model.PolarDeviceInfo
import com.polar.sdk.api.model.PolarHrData
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.devices.DeviceConnectionState
import de.rpjosh.rpout.android.shared.devices.DeviceDataObserver
import de.rpjosh.rpout.android.shared.devices.DeviceManager
import de.rpjosh.rpout.android.shared.devices.DeviceStateObserver
import de.rpjosh.rpout.android.shared.devices.DeviceType
import de.rpjosh.rpout.android.shared.devices.LiveData
import de.rpjosh.rpout.android.shared.devices.OfflineWorkoutStatus
import de.rpjosh.rpout.android.shared.helper.TimeHelper
import de.rpjosh.rpout.android.shared.models.GpsWorkout
import de.rpjosh.rpout.android.shared.models.GpsWorkoutPoint
import de.rpjosh.rpout.android.shared.services.Logger
import io.reactivex.rxjava3.disposables.Disposable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.rx3.await
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

class H10(
    val context: Context,
    val deviceStateObserver: DeviceStateObserver,
    val logger: Logger
): DeviceManager, PolarBleApiCallbackProvider {

    /** The device ID of the currently connected device */
    var connectedDevice: String? = null

    /** Observer for live data */
    var liveDataObserver: DeviceDataObserver? = null

    /** Disposable for HR streaming subscription */
    private var hrDisposable: Disposable? = null

    /** Discovered BLE features per device ID */
    private val readyFeaturesMap = mutableMapOf<String, MutableSet<PolarBleApi.PolarBleSdkFeature>>()

    private var lastState = DeviceConnectionState.DISCONNECTED

    val api = PolarBleApiDefaultImpl.defaultImplementation(
        context,
        setOf(
            PolarBleApi.PolarBleSdkFeature.FEATURE_HR,
            PolarBleApi.PolarBleSdkFeature.FEATURE_DEVICE_INFO,
            PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING,
            PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING
        )
    )

    init {
        api.setApiCallback(this)
        api.setAutomaticReconnection(true)
        api.setApiLogger {
            Log.d("RPout-Polar", it)
        }
    }

    override suspend fun searchAvailableDevices(): Flow<Device> {
        return api.searchForDevice()
            .asFlow()
            .map {
                Device(
                    identifier = it.deviceId,
                    name = getDeviceName(it.deviceId, it.name),
                    type = DeviceType.POLAR_H10.name
                )
            }
    }

    private fun getDeviceName(identifier: String, name: String): String {
        if(identifier.length < 5) return name

        return name.replace(" $identifier", "")
    }

    override fun pairDevice(device: Device) {
        api.connectToDevice(device.identifier)
    }

    override fun shutdown() {
        logger.log("d", "Shutting down...")
        disconnect()
        api.shutDown()
    }
    override fun disconnect() {
        stopHrStreaming()
        liveDataObserver = null

        connectedDevice?.let { api.disconnectFromDevice(it) }
    }
    override fun connect(device: Device) {
        if (connectedDevice != device.identifier || lastState != DeviceConnectionState.CONNECTED) {
            api.connectToDevice(device.identifier)
        }
    }

    override fun isReady(): Boolean {
        return checkIfDeviceReady(false)
    }

    override fun prepareLiveTracking(device: Device, observer: DeviceDataObserver) {
        this.liveDataObserver = observer

        if (connectedDevice != device.identifier) {
            api.connectToDevice(device.identifier)
        }

        startHrStreaming(device.identifier)
    }
    override fun startLiveTracking(device: Device, observer: DeviceDataObserver) {
        prepareLiveTracking(device, observer)
    }

    override fun stopLiveTracking(device: Device) {
        stopHrStreaming()
        this.liveDataObserver = null
    }

    fun startHrStreaming(deviceId: String) {
        if (hrDisposable?.isDisposed == false) {
            return
        }

        if (connectedDevice != deviceId) {
            logger.log("d", "Device $deviceId is not connected yet. Delaying HR streaming until connected and features were discovered")
            return
        }

        val readyFeatures = readyFeaturesMap[deviceId]
        val isStreamingReady = readyFeatures?.contains(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING) == true ||
                readyFeatures?.contains(PolarBleApi.PolarBleSdkFeature.FEATURE_HR) == true

        if (!isStreamingReady) {
            logger.log("d", "BLE features for device $deviceId not yet discovered. Delaying HR streaming start")
            return
        }

        logger.log("d", "Starting HR streaming for device $deviceId")
        hrDisposable = api.startHrStreaming(deviceId)
            .subscribe(
                { polarHrData ->
                    val currentObserver = liveDataObserver ?: return@subscribe
                    currentObserver.onNewDeviceData(
                        polarHrData.samples.map {
                            LiveData(
                                timestamp = System.currentTimeMillis(),
                                heartRate = it.hr
                            )
                        }
                    )
                },
                { error ->
                    logger.log("e", "Error in HR streaming for $deviceId: ${error.message}")
                }
            )
    }

    fun stopHrStreaming() {
        if (hrDisposable != null) {
            logger.log("d", "Stopping HR streaming")

            hrDisposable?.dispose()
            hrDisposable = null
        }
    }

    override fun prepareOfflineWorkout(device: Device, observer: DeviceDataObserver) {
        // Start with heart rate streaming so user sees the HR in prepare screen
        prepareLiveTracking(device, observer)
    }

    override suspend fun startOfflineWorkout(device: Device, workout: GpsWorkout) {
        // Not required anymore, no live updates available
        stopHrStreaming()

        // Check if supported by device
        if(!(readyFeaturesMap[device.identifier]?.contains(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING) ?: false)) {
            throw Exception("Device not ready or not supported for offline workout")
        }

        api.startRecording(
            identifier = device.identifier,
            exerciseId = workout.id.toString(),
            // We cannot use the 5s interval. This will result into data points every 10s
            interval = PolarH10OfflineExerciseApi.RecordingInterval.INTERVAL_1S,
            type = PolarH10OfflineExerciseApi.SampleType.HR
        ).await()
    }

    override suspend fun checkOfflineWorkout(device: Device, workout: GpsWorkout): OfflineWorkoutStatus {
        val status = api.requestRecordingStatus(device.identifier).await()

        if(status.second != workout.id.toString()) {
           logger.log("i", "Stored offline workout doesn't match expected one: ${status.second} != ${workout.id}")
           return OfflineWorkoutStatus.NOT_FOUND
       }

        return if (status.first) OfflineWorkoutStatus.RUNNING else OfflineWorkoutStatus.STOPPED
    }

    override suspend fun stopOfflineWorkout(device: Device, workout: GpsWorkout): List<GpsWorkoutPoint> {
        api.stopRecording(device.identifier).await()

        val exercises = api.listExercises(device.identifier).asFlow().toList()

        val entry = exercises.firstOrNull {
            it.identifier == workout.id.toString()
        } ?: throw IllegalStateException("Polar workout not found")

        val exerciseData = api.fetchExercise(device.identifier, entry).await()

        val data = exerciseData.hrSamples.mapIndexed { index, hr ->
            val timestamp = (entry.date.time / 1000) + index * exerciseData.recordingInterval
            GpsWorkoutPoint(
                workoutId = workout.id,
                unixTime = timestamp,
                time = TimeHelper.fromClientToServer(    LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(timestamp),
                    ZoneId.systemDefault()
                )),
                heartRate = hr
            )
        }

        // Exercise not required anymore on the device
        api.removeExercise(device.identifier, entry).await()

        return data
    }

    override fun batteryLevelReceived(identifier: String, level: Int) {
        logger.log("d", "Battery level for $identifier: $level%")
    }

    override fun blePowerStateChanged(powered: Boolean) {
        logger.log("d", "BLE power state changed: $powered")
    }

    override fun bleSdkFeatureReady(
        identifier: String,
        feature: PolarBleApi.PolarBleSdkFeature
    ) {
        logger.log("d", "Ble SDK feature ready: $feature for $identifier")
        readyFeaturesMap.getOrPut(identifier) { mutableSetOf() }.add(feature)

        checkIfDeviceReady()
    }

    override fun deviceConnected(polarDeviceInfo: PolarDeviceInfo) {
        val currentID = connectedDevice

        if(currentID != null && connectedDevice != polarDeviceInfo.deviceId) {
            logger.log("w", "Another device is connecting (id: ${polarDeviceInfo.deviceId} | current: ${currentID}). Multiple connections are not supported. Disconnecting old one!")
            api.disconnectFromDevice(currentID)
        }

        connectedDevice = polarDeviceInfo.deviceId
        lastState = DeviceConnectionState.CONNECTED

        checkIfDeviceReady()
    }

    private fun checkIfDeviceReady(triggerCallback: Boolean = true): Boolean {
        // Device not connected
        if(lastState != DeviceConnectionState.CONNECTED) return false

        // Check if all features are available. We can only use the device when all BLE features were discoverd
        val dev = connectedDevice
        val readyFeatures = readyFeaturesMap[dev]
        if(dev == null || readyFeatures.isNullOrEmpty() ||
            !readyFeatures.contains(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING) ||
            !readyFeatures.contains(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING)
        ) {
           return false
        }

        if(triggerCallback) {
            deviceStateObserver.onConnectionStateUpdated(DeviceConnectionState.CONNECTED)
            if (liveDataObserver != null) {
                startHrStreaming(dev)
            }
        }

        return true
    }

    override fun deviceConnecting(polarDeviceInfo: PolarDeviceInfo) {
        val currentID = connectedDevice
        lastState = DeviceConnectionState.CONNECTING

        if(currentID != null && connectedDevice != polarDeviceInfo.deviceId) {
            logger.log("w", "Another device is connecting (id: ${polarDeviceInfo.deviceId} | current: ${currentID}). Multiple connections are not supported. Disconnecting old one!")
            api.disconnectFromDevice(currentID)
        }

        deviceStateObserver.onConnectionStateUpdated(DeviceConnectionState.CONNECTING)
    }

    override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
        readyFeaturesMap.remove(polarDeviceInfo.deviceId)

        if(polarDeviceInfo.deviceId == connectedDevice) {
            stopHrStreaming()
            connectedDevice = null
            lastState = DeviceConnectionState.DISCONNECTED
            deviceStateObserver.onConnectionStateUpdated(DeviceConnectionState.DISCONNECTED)
        }
    }

    override fun disInformationReceived(identifier: String, uuid: UUID, value: String) {}
    @Deprecated("upstream")
    override fun hrFeatureReady(identifier: String) {}
    @Deprecated("upstream")
    override fun hrNotificationReceived(identifier: String, data: PolarHrData.PolarHrSample) {}
    @Deprecated("upstream")
    override fun polarFtpFeatureReady(identifier: String) {}
    @Deprecated("upstream")
    override fun sdkModeFeatureAvailable(identifier: String) {}
    @Deprecated("upstream")
    override fun streamingFeaturesReady(identifier: String,  features: Set<PolarBleApi.PolarDeviceDataType>) {}
}
