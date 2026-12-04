package de.rpjosh.rpout.android.shared.music

import android.content.ComponentName
import androidx.compose.ui.graphics.Color

data class PlayInfo(
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val artworkData: ByteArray? = null,
    val totalDuration: Long = 0L,
    val currentDuration: Long = 0L,
    val currentDurationTimestamp: Long = 0L,
)

data class SongColorScheme(
    val primary: Color,
    val secondary: Color,
    val backgroundTint: Color
)

interface MediaController {
    fun register(
        onPlayInfoChanged: ((PlayInfo?) -> Unit),
    )
    fun unregister()

    fun play()
    fun pause()
    fun next()
    fun previous()
    fun changeVolume(offset: Int)
}
