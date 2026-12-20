package de.rpjosh.rpout.android.complication

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.caverock.androidsvg.SVG
import de.rpjosh.rpout.android.R
import de.rpjosh.rpout.android.Singleton
import de.rpjosh.rpout.android.activities.main.workouttracking.ExternalWorkoutActivity
import de.rpjosh.rpout.android.helper.VersionHelper
import de.rpjosh.rpout.android.shared.controller.WorkoutController
import de.rpjosh.rpout.android.shared.services.Tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExternalWorkoutComplication : SuspendingComplicationDataSourceService() {

    companion object {
        private const val TAG = "RPout-Logger"

        fun requestUpdate(context: Context) {
            try {
                ComplicationDataSourceUpdateRequester.create(
                    context,
                    ComponentName(context, ExternalWorkoutComplication::class.java)
                ).requestUpdateAll()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update external workout complication", e)
            }
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val icon = Icon.createWithResource(this, R.drawable.baseline_airplanemode_active_24)
        val text = PlainComplicationText.Builder(text = "External").build()
        val desc = PlainComplicationText.Builder(text = "External Workout").build()

        return when (type) {
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(
                    monochromaticImage = MonochromaticImage.Builder(icon).build(),
                    contentDescription = desc
                ).build()
            ComplicationType.SMALL_IMAGE ->
                SmallImageComplicationData.Builder(
                    smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build(),
                    contentDescription = desc
                ).build()
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(
                    text = text,
                    contentDescription = desc
                ).setMonochromaticImage(MonochromaticImage.Builder(icon).build()).build()
            else -> null
        }
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? = withContext(Dispatchers.IO) {
        val app = Singleton.getAppSec(this@ExternalWorkoutComplication)
        val workoutController = app.injection.inject(WorkoutController::class.java, null, false)

        val runningWorkout = workoutController.dao().getUnfinishedExternalWorkouts().lastOrNull() 
            ?: return@withContext NoDataComplicationData()

        val workoutTypes = workoutController.getWorkoutTypes(VersionHelper.getVersionName())
        val workoutType = workoutTypes.find { it.id == runningWorkout.type }

        val icon = renderTypeIcon(workoutType?.icon, workoutType?.tagDark)
            ?: Icon.createWithResource(this@ExternalWorkoutComplication, R.drawable.baseline_airplanemode_active_24)

        val typeName = workoutType?.getName(Tr.getUsedLanguage()) ?: "Workout"
        val desc = PlainComplicationText.Builder(text = typeName).build()

        val intent = Intent(applicationContext, ExternalWorkoutActivity::class.java).apply {
            putExtra(ExternalWorkoutActivity.KEY_WORKOUT_ID, runningWorkout.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            runningWorkout.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        when (request.complicationType) {
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(
                    monochromaticImage = MonochromaticImage.Builder(icon).build(),
                    contentDescription = desc
                ).setTapAction(pendingIntent).build()

            ComplicationType.SMALL_IMAGE ->
                SmallImageComplicationData.Builder(
                    smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build(),
                    contentDescription = desc
                ).setTapAction(pendingIntent).build()

            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(text = typeName).build(),
                    contentDescription = desc
                )
                .setMonochromaticImage(MonochromaticImage.Builder(icon).build())
                .setTapAction(pendingIntent)
                .build()

            else -> NoDataComplicationData()
        }
    }

    private fun renderTypeIcon(svgString: String?, hexTint: String?): Icon? {
        if (svgString.isNullOrEmpty()) return null

        try {
            val replacedSvg = if (hexTint != null) {
                svgString.replace("\"currentColor\"", "\"$hexTint\"")
            } else {
                svgString.replace("\"currentColor\"", "\"#FFFFFF\"")
            }

            val svg = SVG.getFromString(replacedSvg)
            val sizePx = 72f
            svg.documentWidth = sizePx
            svg.documentHeight = sizePx

            val bitmap = createBitmap(sizePx.toInt(), sizePx.toInt())
            val canvas = Canvas(bitmap)
            svg.renderToCanvas(canvas)

            return Icon.createWithBitmap(bitmap)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to render SVG for complication", e)
            return null
        }
    }
}
