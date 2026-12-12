package de.rpjosh.rpout.android.activities.components

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.rpjosh.rpout.android.activities.theme.backgroundWork1
import de.rpjosh.rpout.android.activities.theme.backgroundWork2
import de.rpjosh.rpout.android.activities.theme.error
import de.rpjosh.rpout.android.activities.theme.success
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/**
 * Simple data class that is used to display a success / error indicated by a circle
 * around the smartwatch display
 */
data class OperationState(

    /** Whether an error or success should be displayed */
    var isError: Boolean = false,

    /** Whether a work animation should be displayed */
    var isWork: Boolean = false,

    /** Duration of the work animation in seconds */
    var workTimeout: Long = 60,

    /** State to indicate a recomposition of the animation */
    val trigger: MutableState<Boolean> = mutableStateOf(false),

    /** Whether the animation should really be displayed */
    var showAnimation: Boolean = false
) {

    /** Starts the animation for the provided error / success */
    fun animate(isError: Boolean) {
        this.isError = isError
        this.isWork = false
        showAnimation = true
        trigger.value = !trigger.value
    }

    /** Starts the work animation */
    fun displayWork(workTimeout: Long = 2000) {
        this.isWork = true
        this.isError = false
        this.workTimeout = workTimeout
        showAnimation = true
        trigger.value = !trigger.value
    }

    /**
     * Returns a reactive State boolean indicating whether the operation is currently working
     */
    @Composable
    fun isWorking(): Boolean {
        return remember(trigger.value) { isWork }
    }

}

@Composable
fun PulsatingCircle(
    state: OperationState,
    showSuccess: Boolean = true,
    ignoreInitialValue: Boolean = true,
    delayMillis: Long = 2000,
    showPermanent: Boolean = false
) {

    /* The current animation state. 0 = gone, 1 = visible */
    val animationState = remember { mutableIntStateOf(0) }
    val initialRender = remember { mutableStateOf(ignoreInitialValue) }

    // Animate the alpha from 0 to 1 and then back to 0 when the variable changes
    val animatedAlpha by animateFloatAsState(
        targetValue = if (animationState.intValue == 1) 1f else 0f,
        animationSpec = tween(
            durationMillis = 400,
            easing = LinearEasing
        ), label = "errorSuccessIndicator"
    )

    val context = LocalContext.current

    /** Alpha animation cannot be used for work */
    val workColor = remember { Animatable(backgroundWork1.copy(alpha = 0.0f)) }
    val mutex = Mutex()

    val isWork = remember { mutableStateOf(state.isWork) }

    LaunchedEffect(state.trigger.value) {
        isWork.value = state.isWork

        mutex.withLock {
            // Do not show animation for initial render
            if (initialRender.value) { initialRender.value = false; return@LaunchedEffect }
            if (!state.showAnimation) return@LaunchedEffect

            // Handle do work
            if (state.isWork) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                val vib = vibratorManager?.defaultVibrator

                var i = 0
                outer@ while (state.isWork && i++ < (state.workTimeout / 1.5)) {
                    vib?.vibrate(VibrationEffect.createOneShot(50, 200))
                    workColor.animateTo(backgroundWork1, tween(200))
                    for (step in 0..5) { if (!state.isWork) break@outer; delay(100.milliseconds) }

                    vib?.vibrate(VibrationEffect.createOneShot(50, 200))
                    workColor.animateTo(backgroundWork2, tween(200))
                    for (step in 0..5) { if (!state.isWork) break@outer; delay(100.milliseconds) }
                }

                state.isWork = false
                isWork.value = false

                delay(100.milliseconds)
            } else {
                // Make circle visible whenever variable was changed
                animationState.intValue = 1

                // Reset color after 2 seconds
                delay(delayMillis.milliseconds)
            }

            if (!showPermanent) animationState.intValue = 0
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        // Draw a circle around the edge of the screen (for a round watch face)
        drawCircle(
            color = if (isWork.value) workColor.value else if (state.isError) error.copy(alpha = animatedAlpha) else if (!showSuccess) success.copy(alpha = 0f) else success.copy(alpha = animatedAlpha),
            style = Stroke(
                width = 3.dp.toPx(),
                cap = StrokeCap.Round
            ),
            radius = size.minDimension / 2 - 2.dp.toPx(),
        )
    }
}