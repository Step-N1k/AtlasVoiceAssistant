package com.example.voiceapp3.media

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.util.Log
import com.example.voiceapp3.car.MediaCenterBridge

class MediaControllerCallbackHandler(
    private val controller: MediaController,
    private val gateway: MediaCenterBridge,
    private val onSessionDestroyed: () -> Unit
) : MediaController.Callback() {

    private var isPlaying = false
    private var lastPlaybackStatus: Int = -1

    override fun onMetadataChanged(metadata: MediaMetadata?) {
        Log.i("MediaControllerCallback", "Metadata changed: ${metadata?.description?.title}")

        metadata?.let {
            val playbackStatus = androidStateToXsfStatus(controller.playbackState?.state)
            updateBridgeWithMetadata(
                playbackStatus = playbackStatus,
                reason = "metadata changed"
            )
        }
    }

    override fun onPlaybackStateChanged(state: PlaybackState?) {
        Log.d("MediaControllerCallback", "PlaybackState changed: ${state?.state}")

        state ?: return

        val playbackStatus = androidStateToXsfStatus(state.state)
        isPlaying = playbackStatus == 1

        /*
         * Важно:
         * отправляем состояние в XSFMediaCenter не только при смене isPlaying,
         * а при каждом явном PLAYING/PAUSED/STOPPED.
         * Иначе UI MediaCenter может не получить paused-состояние и оставить старую иконку.
         */
        val shouldPublish =
            playbackStatus != lastPlaybackStatus ||
                    state.state == PlaybackState.STATE_PLAYING ||
                    state.state == PlaybackState.STATE_PAUSED ||
                    state.state == PlaybackState.STATE_STOPPED

        if (shouldPublish) {
            lastPlaybackStatus = playbackStatus

            updateBridgeWithMetadata(
                playbackStatus = playbackStatus,
                reason = "playback state changed"
            )
        }

        if (isPlaying) {
            gateway.updateProgress(state.position)
        }
    }

    override fun onSessionDestroyed() {
        Log.i("MediaControllerCallback", "Session destroyed")

        updateBridgeWithMetadata(
            playbackStatus = 2,
            reason = "session destroyed"
        )

        onSessionDestroyed.invoke()
    }

    private fun androidStateToXsfStatus(androidState: Int?): Int {
        return when (androidState) {
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING -> 1 // XSF STATE_PLAYING

            PlaybackState.STATE_PAUSED -> 0 // XSF STATE_PAUSED

            PlaybackState.STATE_STOPPED,
            PlaybackState.STATE_ERROR,
            PlaybackState.STATE_NONE -> 2 // условно stopped / inactive

            else -> if (isPlaying) 1 else 0
        }
    }

    private fun updateBridgeWithMetadata(
        playbackStatus: Int,
        reason: String
    ) {
        controller.metadata?.let {
            val info = MetadataAdapter.toPlaybackInfo(controller, gateway.context)

            info.playbackStatus = playbackStatus

            Log.d(
                "MediaControllerCallback",
                "updateBridgeWithMetadata: reason=$reason, pkg=${controller.packageName}, " +
                        "androidState=${controller.playbackState?.state}, xsfStatus=$playbackStatus, " +
                        "title=${info.title}"
            )

            gateway.updateWithPlaybackInfo(info)
        } ?: run {
            Log.w(
                "MediaControllerCallback",
                "Skip updateBridgeWithMetadata: metadata is null, reason=$reason, " +
                        "pkg=${controller.packageName}, xsfStatus=$playbackStatus"
            )
        }
    }
}
