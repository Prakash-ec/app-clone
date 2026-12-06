package com.wavechord.player.youtube

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational

object PictureInPictureHelper {

    const val ACTION_PIP_TOGGLE_PLAY = "com.wavechord.app.ACTION_PIP_TOGGLE_PLAY"

    fun isSupported(activity: Activity): Boolean =
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun buildParams(
        activity: Activity,
        isPlaying: Boolean,
        autoEnter: Boolean,
    ): PictureInPictureParams {
        val actionIntent = PendingIntent.getBroadcast(
            activity,
            101,
            Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(activity.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val iconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val title = if (isPlaying) "Pause" else "Play"
        val action = RemoteAction(
            Icon.createWithResource(activity, iconRes),
            title,
            title,
            actionIntent,
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(action))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun updateParams(activity: Activity, isPlaying: Boolean, autoEnter: Boolean) {
        if (!isSupported(activity)) return
        runCatching {
            activity.setPictureInPictureParams(buildParams(activity, isPlaying, autoEnter))
        }
    }

    fun enterPip(activity: Activity, isPlaying: Boolean): Boolean {
        if (!isSupported(activity)) return false
        return runCatching {
            activity.enterPictureInPictureMode(buildParams(activity, isPlaying, autoEnter = true))
        }.getOrDefault(false)
    }
}
