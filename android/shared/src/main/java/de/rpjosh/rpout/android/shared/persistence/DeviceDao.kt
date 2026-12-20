package de.rpjosh.rpout.android.shared.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import de.rpjosh.rpout.android.shared.devices.Device

@Dao
interface DeviceDao {
    @Query("SELECT * FROM device")
    fun getAllDevices(): List<Device>

    @Query("SELECT * FROM device WHERE id = :id")
    fun getDeviceById(id: Long): Device?

    @Query("DELETE FROM device WHERE id = :id")
    fun deleteDeviceById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertDevice(device: Device): Long
}
