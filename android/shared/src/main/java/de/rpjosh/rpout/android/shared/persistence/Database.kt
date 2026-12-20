package de.rpjosh.rpout.android.shared.persistence

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import de.rpjosh.rpout.android.shared.devices.Device
import de.rpjosh.rpout.android.shared.models.GpsWorkout
import de.rpjosh.rpout.android.shared.models.GpsWorkoutPoint
import de.rpjosh.rpout.android.shared.models.PaiDay
import de.rpjosh.rpout.android.shared.models.ShortArrayConverter
import de.rpjosh.rpout.android.shared.models.Step
import de.rpjosh.rpout.android.shared.models.User
import de.rpjosh.rpout.android.shared.models.Version
import de.rpjosh.rpout.android.shared.models.WorkoutType

@Database(
    entities = [
        User::class, Step::class, WorkoutType::class, Version::class,
        GpsWorkout::class, GpsWorkoutPoint::class, PaiDay::class,
        Device::class
    ],
    version = 17,
    autoMigrations = [
        AutoMigration (from = 1, to = 2),
        AutoMigration (from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = DeletePrefGpsColumnMigration::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13, spec = DeleteGpsColumnsMigration12To13::class),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
    ],
    exportSchema = true
)
@TypeConverters(ShortArrayConverter::class)
abstract class Database: RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun metricDao(): MetricDao
    abstract fun WorkoutDao(): WorkoutDao
    abstract fun deviceDao(): DeviceDao
}

@DeleteColumn.Entries(
    DeleteColumn(
        tableName = "workout_type",
        columnName = "preferSmartphoneGps"
    )
)
class DeletePrefGpsColumnMigration: AutoMigrationSpec

@DeleteColumn.Entries(
    DeleteColumn(
        tableName = "workout_type",
        columnName = "noGPS"
    ),
    DeleteColumn(
        tableName = "workout_type",
        columnName = "usePhoneGPS"
    )
)
class DeleteGpsColumnsMigration12To13: AutoMigrationSpec