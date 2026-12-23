package com.lin0721.linmusic.core.player

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.audiofx.AudioEffect

object SystemAudioEffectHelper {
    @Volatile
    var currentAudioSessionId: Int = AudioManager.ERROR
        internal set

    fun buildSystemAudioEffectIntent(
        audioSessionId: Int = currentAudioSessionId,
        packageName: String
    ): Intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    }

    fun isSystemAudioEffectAvailable(context: Context): Boolean {
        val intent = buildSystemAudioEffectIntent(
            audioSessionId = currentAudioSessionId,
            packageName = context.packageName
        )
        return intent.resolveActivity(context.packageManager) != null
    }

    internal fun sendAudioEffectControlSession(
        context: Context,
        open: Boolean,
        audioSessionId: Int
    ) {
        if (audioSessionId == AudioManager.ERROR || audioSessionId == 0) return
        val action = if (open) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
        } else {
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
        }
        val intent = Intent(action).apply {
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        }
        context.sendBroadcast(intent)
    }
}
