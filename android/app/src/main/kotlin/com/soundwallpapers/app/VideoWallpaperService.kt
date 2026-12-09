package com.soundwallpapers.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File

class VideoWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = VideoEngine()
    inner class VideoEngine : Engine() {
        private var player: MediaPlayer? = null
        private var ready = false
        private var resumePosition = 0
        private var loadedVersion = -1L
        private var visible = false
        private var holder: SurfaceHolder? = null
        private var destroyed = false
        private var registered = false
        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_SCREEN_OFF) releasePlayer()
                else updatePlayback()
            }
        }
        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, filter)
            registered = true
        }
        private fun interactive(): Boolean = getSystemService(PowerManager::class.java).isInteractive
        private fun updatePlayback() {
            if (!visible || !interactive() || destroyed) {
                releasePlayer()
                return
            }
            val currentVersion = File(filesDir, "selected_wallpaper.mp4").lastModified()
            if (loadedVersion != currentVersion) {
                releasePlayer()
                resumePosition = 0
                loadedVersion = currentVersion
            }
            if (player == null) prepare()
            val p = player ?: return
            if (!ready) return
            try {
                if (!p.isPlaying) p.start()
            } catch (_: IllegalStateException) { releasePlayer() }
        }
        private fun prepare() {
            val h = holder ?: return
            if (!h.surface.isValid || player != null || destroyed) return
            val file = File(filesDir, "selected_wallpaper.mp4")
            if (!file.isFile) return
            val p = MediaPlayer()
            player = p
            try {
                p.setDataSource(file.absolutePath)
                p.setSurface(h.surface)
                p.isLooping = true
                p.setVolume(0f, 0f)
                p.setOnPreparedListener { mp ->
                    if (player === mp) {
                        ready = true
                        try {
                            mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                            if (resumePosition > 0 && resumePosition < mp.duration) mp.seekTo(resumePosition)
                            updatePlayback()
                        } catch (_: Exception) { releasePlayer() }
                    }
                }
                p.setOnErrorListener { mp, _, _ -> if (player === mp) releasePlayer(); true }
                p.prepareAsync()
            } catch (_: Exception) { releasePlayer() }
        }
        private fun releasePlayer() {
            val old = player
            player = null
            if (ready && old != null) {
                try { resumePosition = old.currentPosition } catch (_: IllegalStateException) { }
            }
            ready = false
            old?.release()
        }
        override fun onSurfaceCreated(surfaceHolder: SurfaceHolder) {
            super.onSurfaceCreated(surfaceHolder)
            holder = surfaceHolder
            updatePlayback()
        }
        override fun onVisibilityChanged(isVisible: Boolean) {
            super.onVisibilityChanged(isVisible)
            visible = isVisible
            updatePlayback()
        }
        override fun onSurfaceDestroyed(surfaceHolder: SurfaceHolder) {
            holder = null
            releasePlayer()
            super.onSurfaceDestroyed(surfaceHolder)
        }
        override fun onDestroy() {
            destroyed = true
            if (registered) { unregisterReceiver(screenReceiver); registered = false }
            releasePlayer()
            super.onDestroy()
        }
    }
}
