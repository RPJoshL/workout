package de.rpjosh.rpout.android.shared.controller

import de.rpjosh.rpout.android.shared.api.RPoutAPI
import de.rpjosh.rpout.android.shared.exceptions.ServerException
import de.rpjosh.rpout.android.shared.helper.TimeHelper
import de.rpjosh.rpout.android.shared.inject.Inject
import de.rpjosh.rpout.android.shared.models.GpsWorkout
import de.rpjosh.rpout.android.shared.models.GpsWorkoutPoint
import de.rpjosh.rpout.android.shared.models.OngoingWorkout
import de.rpjosh.rpout.android.shared.models.Version
import de.rpjosh.rpout.android.shared.models.WorkoutSummary
import de.rpjosh.rpout.android.shared.models.WorkoutType
import de.rpjosh.rpout.android.shared.persistence.Database
import de.rpjosh.rpout.android.shared.persistence.WorkoutDao
import de.rpjosh.rpout.android.shared.services.Logger
import de.rpjosh.rpout.android.shared.services.Tr
import java.time.Instant
import java.time.LocalDateTime
import java.util.TimeZone

class WorkoutController: BaseDataController() {

    companion object {
        /** Number of points that can be uploaded in a single row. If this limit is exceeded, the
         * workout should be uploaded in parts via an ongoing workout
         */
        const val UPLOAD_THRESHOLD_SINGLE = 1_000
    }

    @Inject( parameters = ["WorkoutController"])
    private lateinit var logger: Logger

    @Inject private lateinit var db: Database

    fun dao(): WorkoutDao {
        return db.WorkoutDao()
    }

    fun deviceDao(): de.rpjosh.rpout.android.shared.persistence.DeviceDao {
        return db.deviceDao()
    }

    /**
     * Returns all available workout types of RPout.
     *
     * The provided version name (like '1.0.3') is used to identify
     * if the workout types has to be fetched again from the server to
     * add new ones
     */
    fun getWorkoutTypes(versionName: String, forceUpdate: Boolean = false): List<WorkoutType> {
        // Get existing types / version code
        val existingTypes = db.WorkoutDao().getAllTypes()
        val existingVersion = db.WorkoutDao().getVersions()

        // Check if new workout types has to be fetched
        if (existingVersion == null || existingTypes.isEmpty() || existingVersion.typeVersion != versionName || forceUpdate) {
            logger.log("i", "Downloading new workout types from API")

            try {
                val call = apiClient.getRetrofitService(RPoutAPI::class.java).getWorkoutTypes()
                val response = getResponse(call)
                val result = response.body()

                // Copy settings from existing types
                if (existingTypes.isNotEmpty()) {
                    result?.forEach { newType ->
                        val oldSettings = existingTypes.find { it.id == newType.id }
                        oldSettings?.copySettingsTo(newType)
                    }
                }

                // Update types in db
                db.WorkoutDao().deleteAllTypes()
                db.WorkoutDao().insertTypes(result ?: emptyList())

                // Update version
                val version = existingVersion ?: Version(typeVersion = versionName)
                version.typeVersion = versionName
                db.WorkoutDao().insertTypeVersion(version)

                return result ?: emptyList()
            } catch (ex: Exception) {
                logger.log("d", ex, "Failed to get workout types")
                if (existingTypes.isEmpty()) {
                    responseView.displayStatic(Tr.get("workout_noTypesAvailable"))
                } else {
                    responseView.displayError(Tr.get("workout_noTypesAvailable"))
                }

                return emptyList()
            }
        }

        // Return existing types
        return existingTypes
    }

    /** Synchronizes all locally cached workouts to the server */
    @Synchronized
    fun synchronizeWorkouts(): Boolean {

        // Get all unsynced workouts
        val unsyncedWorkouts = db.WorkoutDao().getUnsyncedWorkouts()
        unsyncedWorkouts.forEachIndexed{i, w ->
            unsyncedWorkouts[i].points = db.WorkoutDao().getWorkoutPoints(w.id).toMutableList()
        }
        if (unsyncedWorkouts.isEmpty()) {
            logger.log("d", "No workouts to sync are available")
            return true
        }

        // Push them to the server. We don't have a bulk endpoint because there shouldn't be so much workouts...
        var allSuccess = true
        unsyncedWorkouts.forEach {
            if (pushWorkout(it) == null) allSuccess = false
        }
        return allSuccess
    }

    /**
     * Pushes a single workout to the server and returns the calculated workout
     * summary from the server.
     *
     * If there is an error, null is returned. Otherwise, the synchronized flag within the db is updated
     */
    fun pushWorkout(workout: GpsWorkout): WorkoutSummary? {
        logger.log("d", "Starting to push workout (#${workout.id} / #${workout.serverId}) with ${workout.points.size} points")

        // Set tracking device name
        if (workout.device.isNullOrEmpty()) {
            workout.device = android.os.Build.MODEL
        }

        // Set device name for external Sensor (like Polar H10) if available
        if (workout.externalDevice.isNullOrEmpty() && workout.deviceId != null) {
            val linkedDevice = db.deviceDao().getDeviceById(workout.deviceId!!)

            if (linkedDevice != null) {
                workout.externalDevice = linkedDevice.name
            }
        }

        val setWorkoutSynced = { serverId: Long ->
            workout.wasSynchronized = true
            workout.serverId = serverId
            db.WorkoutDao().updateWorkout(workout)
        }

        try {
            ensureConnection(false)

            // It's fine to ignore errors while pushing ongoing workouts.
            // We then try to push the whole workout again
            val ongoingSummary = finishOngoingWorkout(workout)
            if (ongoingSummary != null) return ongoingSummary

            // 3 Points are at least required for the server
            if (workout.points.size <= 3) {
                logger.log("w", "Received a workout with less than 3 GPS points. Deleting it")
                db.WorkoutDao().deleteWorkout(workout.id)
                return WorkoutSummary()
            }

            // If point count exceeds upload threshold, upload via ongoing workout in chunks
            if (workout.points.size > getEffectiveUploadThreshold(workout.points)) {
                logger.log("i", "Workout #${workout.id} has ${workout.points.size} points exceeding threshold. Uploading via ongoing workout...")

                if (pushForOngoingWorkout(workout)) {
                    val summaryFromOngoing = finishOngoingWorkout(workout)
                    // When pushing of ongoing workout fails, try to upload the workout with default flow
                    if(summaryFromOngoing != null) return summaryFromOngoing
                }
            }

            val call = apiClient.getRetrofitService(RPoutAPI::class.java).postWorkout(workout)
            val response = getResponse(call)
            val result = response.body()

            // Update synchronized flag
            if (result != null) {
                logger.log("d", "Pushed workout (${workout.id} -> ${result.id})")
                setWorkoutSynced(result.id)
            } else {
                logger.log("d", "Failed to push workout ${workout.id}. Received no response")
            }

            return result
        } catch (ex: ServerException) {
            logger.log("e", ex, "Failed to push workout (internal id = ${workout.id})")

            // Also mark already synced workouts as "synced"
            if (ex.response.code == 409) {
                ex.response.headers["Existing-Workout-Id"]?.let {
                    try {
                        val serverId = it.toLong()
                        logger.log("d", "Workout with internal id ${workout.id} was already synced as $serverId")

                        // Don't mark it as an error
                        setWorkoutSynced(serverId)
                        return WorkoutSummary()
                    } catch (ex: Exception) {
                        logger.log("e", ex, "Failed to convert '$it' to a number")
                    }
                }
            }

            return null
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to push workout (internal id = ${workout.id})")
            return null
        }
    }

    @Synchronized
    private fun startOngoingWorkout(workout: GpsWorkout): Int? {
        try {
            ensureConnection(false)

            val dateTime = LocalDateTime.ofInstant(Instant.ofEpochSecond(workout.startTime), TimeZone.getDefault().toZoneId())
            val ongoingWorkout = OngoingWorkout(
                type = workout.type,
                startTime = TimeHelper.fromClientToServer(dateTime)
            )

            val call = apiClient.getRetrofitService(RPoutAPI::class.java).createOngoingWorkout(ongoingWorkout)
            val response = getResponse(call)
            val serverId = response?.body()

            if (serverId != null && serverId > 0) {
                logger.log("d", "Initialized ongoing workout (${workout.id} -> $serverId)")

                workout.serverId = serverId.toLong()
                db.WorkoutDao().updateWorkout(workout)

                return serverId
            }

            logger.log("w", "Failed to start ongoing workout: received no serverId")
            return null
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to start ongoing workout for internal id #${workout.id}")
            return null
        }
    }

    @Synchronized
    fun pushForOngoingWorkout(workout: GpsWorkout): Boolean {
        try {
            ensureConnection(false)

            if (workout.serverId == 0L) {
                if (startOngoingWorkout(workout) == null) {
                    return false
                }
            }

            val pendingPoints = db.WorkoutDao().getUnuploadedWorkoutPoints(workout.id)
            if (pendingPoints.isEmpty()) {
                return true
            }

            pendingPoints.chunked(getEffectiveUploadThreshold(pendingPoints)).forEach {
                pushOngoingPoints(it, workout.serverId)
            }

            return true
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to push points for ongoing workout #${workout.id}")
            return false
        }
    }

    /**
     * Returns the effective count of workout points that can be uploaded in a single row.
     * More points cannot be uploaded because of timeouts or a slow bluetooth connection
     */
    fun getEffectiveUploadThreshold(points: List<GpsWorkoutPoint>): Int {
        return if(points.find { it.acceleration != null } != null) (UPLOAD_THRESHOLD_SINGLE / 2)
        else UPLOAD_THRESHOLD_SINGLE
    }

    private fun pushOngoingPoints(points: List<GpsWorkoutPoint>, serverId: Long) {
        logger.log("d", "Uploading ${points.size} points for ongoing workout (to server ID ${serverId})")

        val call = apiClient.getRetrofitService(RPoutAPI::class.java).addPointsToOngoingWorkout(points, serverId)
        val response = getResponse(call)

        if(response == null || !response.isSuccessful) {
            throw Exception("Failed to upload #" + points.size + " points for ongoing workout (starting at: " + points.firstOrNull()?.unixTime + ")")
        }

        db.WorkoutDao().setWorkoutPointsUploaded(points.map { it.id })
        logger.log("d", "Successfully uploaded ${points.size} points for ongoing workout #$serverId")
    }

    /**
     * Finishes a previously started workout
     */
    private fun finishOngoingWorkout(workout: GpsWorkout): WorkoutSummary? {
        if (workout.serverId == 0L) {
            return null
        }

        ensureConnection(false)

        // Upload all pending points
        if (!pushForOngoingWorkout(workout)) {
            return null
        }

        try {
            val call = apiClient.getRetrofitService(RPoutAPI::class.java).finishOngoingWorkout(
                workout.serverId, workout.withoutPoints()
            )
            val response = getResponse(call)
            val result = response?.body()

            if (result != null) {
                logger.log("d", "Finished ongoing workout (${workout.id} -> serverId ${workout.serverId})")

                workout.wasSynchronized = true
                db.WorkoutDao().updateWorkout(workout)
            } else {
                logger.log("w", "Failed to finish ongoing workout #${workout.id}: received no response")
            }

            return result
        } catch (ex: ServerException) {
            if(ex.response.code == 404) {
                logger.log("w", "Workout with ids ${workout.id} and ${workout.serverId} not found. It was probably already cleaned up by server")
                return null
            }

            throw ex
        }
    }

    /**
     * Merges two separate workouts into a single one. The baseID has to be before
     * newId in time
     */
    fun mergeWorkout(baseId: Long, newId: Long): Boolean {
        try {
            val call = apiClient.getRetrofitService(RPoutAPI::class.java, false).mergeWorkouts(baseId, newId)
            getResponse(call)

            // Update server ID within internal database so it's correct if the user
            // want's to merge more workouts
            val existing = dao().getWorkoutByServerId(newId)
            existing.serverId = baseId
            dao().updateWorkout(existing)

            return true
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to merge workouts ($baseId with $newId)")
            return false
        }
    }

    fun uploadWorkoutToExternalApi(typ: String, workoutId: Long): Boolean {
        try {
            val call = apiClient.getRetrofitService(RPoutAPI::class.java, false).uploadWorkoutToExternalApi(workoutId, typ)
            val res = getResponse(call)

            return res.code() == 200
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to upload workout $workoutId to $typ")
            return false
        }
    }

}