package de.rpjosh.rpout.android.activities.main.workouttracking

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.minimumInteractiveComponentSize
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureConfiguration
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import de.rpjosh.rpout.android.activities.WearPreview
import de.rpjosh.rpout.android.shared.R as SharedR
import de.rpjosh.rpout.android.shared.music.MediaController
import de.rpjosh.rpout.android.shared.music.PlayInfo
import de.rpjosh.rpout.android.shared.music.SongColorScheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

fun Color.ensureHighContrastOnDark(minLightness: Float = 0.68f, minSaturation: Float = 0.70f): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(this.toArgb(), hsl)
    var changed = false
    if (hsl[2] < minLightness) {
        hsl[2] = minLightness
        changed = true
    }
    if (hsl[1] < minSaturation) {
        hsl[1] = minSaturation
        changed = true
    }
    return if (changed) Color(ColorUtils.HSLToColor(hsl)) else this
}

@Composable
fun rememberSongColorScheme(artworkData: ByteArray?, title: String, artist: String): SongColorScheme {
    return remember(artworkData, title, artist) {
        if (artworkData != null && artworkData.isNotEmpty()) {
            try {
                val bitmap = BitmapFactory.decodeByteArray(artworkData, 0, artworkData.size)
                if (bitmap != null) {
                    val palette = Palette.from(bitmap).generate()
                    val vibrant = palette.getVibrantColor(0)
                    val dominant = palette.getDominantColor(0)
                    val lightVibrant = palette.getLightVibrantColor(0)
                    val darkVibrant = palette.getDarkVibrantColor(0)

                    val primaryInt = if (vibrant != 0) vibrant else if (dominant != 0) dominant else 0xFF04DFE5.toInt()
                    val secondaryInt = if (lightVibrant != 0) lightVibrant else if (darkVibrant != 0) darkVibrant else primaryInt

                    val primary = Color(primaryInt).ensureHighContrastOnDark(0.68f, 0.70f)
                    val secondary = Color(secondaryInt).ensureHighContrastOnDark(0.60f, 0.65f)

                    return@remember SongColorScheme(
                        primary = primary,
                        secondary = secondary,
                        backgroundTint = primary.copy(alpha = 0.25f),
                    )
                }
            } catch (ex: Exception) {
                Log.e("MediaPlayer", "Palette extraction failed", ex)
            }
        }

        // Generate dynamic, vibrant colors deterministically based on title & artist hash
        val hash = abs(("$title - $artist").hashCode())
        val hue = (hash % 360).toFloat()
        val primary = Color.hsl(hue = hue, saturation = 0.85f, lightness = 0.68f).ensureHighContrastOnDark(0.68f, 0.70f)
        val secondary = Color.hsl(hue = (hue + 45f) % 360f, saturation = 0.80f, lightness = 0.60f).ensureHighContrastOnDark(0.60f, 0.65f)

        SongColorScheme(
            primary = primary,
            secondary = secondary,
            backgroundTint = primary.copy(alpha = 0.2f),
        )
    }
}

@Composable
fun MediaPlayerScreen(
    playInfo: PlayInfo?,
    player: MediaController?,
    isAmbient: Boolean = false,
    isPageActive: Boolean = true,
) {
    val focusRequester = remember { FocusRequester() }

    val playPauseInteractionSource = remember { MutableInteractionSource() }
    val playPauseGestureConfig = rememberOneHandedGestureConfiguration(action = OneHandedGestureAction.Primary)

    val isPlaying = playInfo?.isPlaying == true

    val onPlayPause: () -> Unit = remember(player, isPlaying) {
        {
            if (isPlaying) player?.pause()
            else player?.play()
        }
    }

    val title = playInfo?.title?.ifBlank { "Unbekannter Titel" } ?: "Keine Wiedergabe"
    val artist = playInfo?.artist?.ifBlank { "Unbekannter Künstler" } ?: "Keine Musik aktiv"

    // Extract dynamic song color scheme from artwork or title/artist
    val songColors = rememberSongColorScheme(
        artworkData = playInfo?.artworkData,
        title = title,
        artist = artist,
    )

    // Decode artwork bitmap if available
    val artworkBitmap = remember(playInfo?.artworkData) {
        val bytes = playInfo?.artworkData
        if (bytes != null && bytes.isNotEmpty()) {
            try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (_: Exception) {
                null
            }
        } else null
    }

    val scale = LocalConfiguration.current.screenScale()

    ScreenScaffold(
        modifier = Modifier.rotaryVolumeControl(
            mediaController = player,
            focusRequester = focusRequester,
            isPageActive = isPageActive,
        ),
    ) { contentPadding ->
        if (!isAmbient) {
            BackgroundBrush(artworkBitmap, songColors)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Box with min height so the center elements doesn't jump that much
            // when song with two lines is displayed
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 26.dp * scale)
                    .padding(horizontal = 8.dp),
            ) {
                Text(
                    title,
                    fontSize = if (scale > 1.1f) 16.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isAmbient) Color.White else songColors.primary,
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .align(Alignment.BottomCenter),
                )
            }

            Text(
                artist,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isAmbient) Color.LightGray else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            // Central Action buttons
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp * scale),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                SimpleMediaButton(
                    size = 46.dp, songColors = songColors, isAmbient = isAmbient,
                    contentDescription = "Previous",
                    icon = SharedR.drawable.baseline_skip_previous_24
                ) {
                    player?.previous()
                }

                PlayPauseButton(
                    60.dp, playInfo, isAmbient, songColors,
                    onClick = onPlayPause,
                    interactionSource = playPauseInteractionSource,
                    gestureConfiguration = playPauseGestureConfig,
                )

                SimpleMediaButton(
                    size = 46.dp, songColors = songColors, isAmbient = isAmbient,
                    contentDescription = "Next",
                    icon = SharedR.drawable.baseline_skip_next_24
                ) {
                    player?.next()
                }
            }
        }
    }
}

@Composable
fun PlayPauseButton(
    size: Dp,
    playInfo: PlayInfo?, isAmbient: Boolean, songColors: SongColorScheme,
    onClick: () -> Unit,
    interactionSource: MutableInteractionSource? = null,
    gestureConfiguration: OneHandedGestureConfiguration? = null,
) {
    val isPlaying = playInfo?.isPlaying == true
    val scale = LocalConfiguration.current.screenScale()

    var currentPositionMs by remember {
        mutableLongStateOf(0L)
    }

    LaunchedEffect(playInfo?.currentDuration, playInfo?.currentDurationTimestamp, playInfo?.totalDuration, playInfo?.isPlaying) {
        if (playInfo == null) {
            currentPositionMs = 0L
            return@LaunchedEffect
        }

        fun calculatePosition(): Long {
            val elapsedMs = if (playInfo.isPlaying) {
                (System.currentTimeMillis() - playInfo.currentDurationTimestamp)
                    .coerceAtLeast(0L)
            } else {
                0L
            }

            val position = (playInfo.currentDuration + elapsedMs).coerceAtLeast(0L)

            return if (playInfo.totalDuration > 0L) {
                position.coerceAtMost(playInfo.totalDuration)
            } else {
                position
            }
        }

        currentPositionMs = calculatePosition()

        if (playInfo.isPlaying) {
            while (isActive) {
                delay(250.milliseconds)
                currentPositionMs = calculatePosition()
            }
        }
    }

    val totalDurationMs = playInfo?.totalDuration ?: 0L

    Box(
        modifier = Modifier.size(size * scale),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = {
                if (totalDurationMs > 0L) {
                    (currentPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
            },
            modifier = Modifier.fillMaxSize(),
            colors = ProgressIndicatorDefaults.colors(
                indicatorColor = if (isAmbient) Color.White.copy(alpha = 0.8f) else songColors.primary,
                trackColor = if (isAmbient) Color.White.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.18f),
            ),
            strokeWidth = 3.dp * scale,
        )
        IconButton(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier = Modifier
                .size(size * 0.8f * scale)
                .then(
                    if (gestureConfiguration != null) {
                        Modifier.oneHandedGesture(
                            gestureConfiguration = gestureConfiguration,
                            interactionSource = interactionSource,
                            enabledInAmbient = false,
                            onGestureLabel = "play or pause music",
                            onGesture = onClick,
                        )
                    } else Modifier
                ),
            colors = if (isAmbient) {
                IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White,
                )
            } else {
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.4f).compositeOver(songColors.primary.copy(alpha = 0.6f)),
                    contentColor = songColors.primary,
                )
            },
        ) {
            Icon(
                painter = painterResource(
                    if (isPlaying) SharedR.drawable.baseline_pause else SharedR.drawable.baseline_play_arrow
                ),
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(size * 0.65f * scale),
            )
        }
    }
}

@Composable
fun SimpleMediaButton(
    size: Dp, icon: Int,
    contentDescription: String,
    isAmbient: Boolean, songColors: SongColorScheme,
    onClick: () -> Unit,
) {
    val scale = LocalConfiguration.current.screenScale()

    // No icon button because of min size enforcement
    Box(
        modifier = Modifier
            .size(size * scale)
            .border(
                2.dp,
                songColors.secondary.copy(alpha = 0.3f),
                CircleShape
            )
            .clip(CircleShape)
            .background(
                if (isAmbient) Color.Transparent
                else songColors.secondary.copy(alpha = 0.4f)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = if (isAmbient) Color.White else songColors.primary,
            modifier = Modifier.size(size * 0.65f * scale)
        )
    }


}

@Composable
fun BackgroundBrush(artworkBitmap: Bitmap?, songColors: SongColorScheme) {
    if (artworkBitmap != null) {
        Image(
            bitmap = artworkBitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.35f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f)),
        )

        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                // Bottom glow behind media buttons
                val bottomGlow = Brush.radialGradient(
                    colors = listOf(
                        songColors.secondary.copy(alpha = 0.22f),
                        Color.Black,
                    ),
                    center = Offset(size.width / 2f, size.height * 0.58f),
                    radius = size.width * 0.75f,
                )
                // Top glow behind title & artist
                val topGlow = Brush.radialGradient(
                    colors = listOf(
                        songColors.primary.copy(alpha = 0.18f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, size.height * 0.28f),
                    radius = size.width * 0.65f,
                )

                drawRect(bottomGlow)
                drawRect(topGlow)
            },
    )
}

@Composable
fun Modifier.rotaryVolumeControl(
    mediaController: MediaController?,
    focusRequester: FocusRequester = remember { FocusRequester() },
    isPageActive: Boolean = true,
): Modifier {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }

    val offsetCountStrike = remember { mutableFloatStateOf(0f) }
    val offsetResetter = remember { mutableStateOf<Job?>(null) }

    // Request focus automatically whenever the page becomes active / focused
    LaunchedEffect(isPageActive) {
        if (isPageActive) {
            focusRequester.requestFocus()
        }
    }

    return this
        .onRotaryScrollEvent {
            if (!isPageActive) return@onRotaryScrollEvent false

            offsetResetter.value?.cancel("Canceled")
            offsetResetter.value = scope.launch {
                delay(450.milliseconds)
                offsetCountStrike.floatValue = 0f
            }

            offsetCountStrike.floatValue += it.verticalScrollPixels / 4

            if (offsetCountStrike.floatValue > 50f) {
                mediaController?.changeVolume(1)
            } else if (offsetCountStrike.floatValue < -50f) {
                mediaController?.changeVolume(-1)
            }

            if (abs(offsetCountStrike.floatValue) > 50f) {
                offsetCountStrike.floatValue = 0f
                vibrator?.vibrate(VibrationEffect.createOneShot(90, 200))
            }

            true
        }
        .focusRequester(focusRequester)
        .focusable()
}

@WearPreview
@Composable
fun MediaPlayerScreenPreview() {
    val data = dummyPlayInfo()

    MediaPlayerScreen(
        playInfo = data,
        player = null,
        isAmbient = false,
    )
}

fun dummyPlayInfo() = PlayInfo("Running up that hill", "Kate Bush", isPlaying = true, totalDuration = 200000L, currentDuration = 45000L)

class DummyMediaController : MediaController {
    override fun register(onPlayInfoChanged: (PlayInfo?) -> Unit) {}
    override fun unregister() {}

    override fun play() {}
    override fun pause() {}
    override fun next() {}
    override fun previous() {}
    override fun changeVolume(offset: Int) {}
}
