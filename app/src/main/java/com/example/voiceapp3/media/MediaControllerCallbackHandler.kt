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
         * а при каждом явном PLAYING/PAUSED/STOPPED/BUFFERING/CONNECTING/ERROR/NONE.
         * Иначе UI MediaCenter может не получить paused-состояние и оставить старую иконку.
         */
        val shouldPublish = when (state.state) {
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_PAUSED,
            PlaybackState.STATE_STOPPED,
            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_ERROR,
            PlaybackState.STATE_NONE -> true

            else -> playbackStatus != lastPlaybackStatus
        }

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
            PlaybackState.STATE_PLAYING -> 1 // XSF STATE_PLAYING

            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING -> 3 // XSF STATE_BUFFERING

            PlaybackState.STATE_PAUSED -> 0 // XSF STATE_PAUSED

            PlaybackState.STATE_STOPPED,
            PlaybackState.STATE_ERROR -> 2 // XSF STATE_INTERRUPT / inactive

            PlaybackState.STATE_NONE -> -1 // XSF STATE_NONE

            else -> if (isPlaying) 1 else 0
        }
    }

    private fun updateBridgeWithMetadata(
        playbackStatus: Int,
        reason: String
    ) {
        try {
            val info = MetadataAdapter.toPlaybackInfo(controller, gateway.context)

            info.playbackStatus = playbackStatus

            if (info.packageName.isNullOrEmpty()) {
                info.packageName = controller.packageName
            }

            if (info.appName.isNullOrEmpty()) {
                info.appName = controller.packageName
            }

            Log.d(
                "MediaControllerCallback",
                "updateBridgeWithMetadata: reason=$reason, pkg=${controller.packageName}, " +
                        "androidState=${controller.playbackState?.state}, xsfStatus=$playbackStatus, " +
                        "title=${info.title}, metadataNull=${controller.metadata == null}"
            )

            gateway.updateWithPlaybackInfo(info)
        } catch (e: Exception) {
            Log.e(
                "MediaControllerCallback",
                "Failed to update bridge: reason=$reason, pkg=${controller.packageName}, xsfStatus=$playbackStatus",
                e
            )
        }
    }
}
