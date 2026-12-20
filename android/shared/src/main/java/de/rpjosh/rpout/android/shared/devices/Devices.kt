package de.rpjosh.rpout.android.shared.devices

import android.content.Context
import androidx.room.Entity
import androidx.room.PrimaryKey
import de.rpjosh.rpout.android.shared.devices.polar.H10
import de.rpjosh.rpout.android.shared.models.GpsWorkout
import de.rpjosh.rpout.android.shared.models.GpsWorkoutPoint
import de.rpjosh.rpout.android.shared.services.Logger
import de.rpjosh.rpout.android.shared.workout.Workout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

enum class DeviceType(val brand: String, val deviceName: String, val capability: Set<Capability>) {
    POLAR_H10("Polar", "H10", setOf(
        Capability.LIVE_HEARTRATE, Capability.OFFLINE_WORKOUT
    ));

    fun getManager(context: Context, stateObserver: DeviceStateObserver, logger: Logger): DeviceManager {
        return when(this) {
            POLAR_H10 -> H10(context, stateObserver, logger)
        }
    }
}

/** Describes the available capabilities of a device */
enum class Capability {
    /** Get continues live heart rate from the device when workout is started */
    LIVE_HEARTRATE,

    /** Start a workout without the watch itself. The workout can be fetched afterwards  */
    OFFLINE_WORKOUT,
}

enum class DeviceConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

enum class OfflineWorkoutStatus {
    NOT_FOUND,
    STOPPED,
    RUNNING
}

@Entity(tableName = "device")
data class Device(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identifier: String,
    val name: String,
    val type: String,
) {
    fun getDeviceType(): DeviceType? {
        return DeviceType.entries.find { it.name == type }
    }
}

interface DeviceStateObserver {
    fun onConnectionStateUpdated(state: DeviceConnectionState)
}

data class LiveData (
    /** Unix timestamp in milliseconds */
    val timestamp: Long,
    val heartRate: Int? = null,
)

interface DeviceDataObserver {
    fun onNewDeviceData(data: List<LiveData>)
}

interface DeviceManager {

    // Device connection
    suspend fun searchAvailableDevices(): Flow<Device>
    fun pairDevice(device: Device)

    // Lifecycle management
    fun shutdown()
    fun disconnect()
    fun connect(device: Device)
    fun isReady(): Boolean

    // Live tracking
    fun prepareLiveTracking(device: Device, observer: DeviceDataObserver)
    fun startLiveTracking(device: Device, observer: DeviceDataObserver)
    fun stopLiveTracking(device: Device)

    // Offline workout
    fun prepareOfflineWorkout(device: Device, observer: DeviceDataObserver)
    suspend fun startOfflineWorkout(device: Device, workout: GpsWorkout)
    suspend fun checkOfflineWorkout(device: Device, workout: GpsWorkout): OfflineWorkoutStatus
    suspend fun stopOfflineWorkout(device: Device, workout: GpsWorkout): List<GpsWorkoutPoint>

}
