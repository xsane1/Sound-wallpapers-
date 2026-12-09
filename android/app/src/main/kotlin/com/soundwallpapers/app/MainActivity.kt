package com.soundwallpapers.app

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "wallpapers/native").setMethodCallHandler { call, result ->
            val path = call.argument<String>("path")
            when (call.method) {
                "setLive", "setStatic" -> {
                    if (path == null || !File(path).isFile) {
                        result.error("FILE", "Wallpaper file missing", null)
                    } else if (call.method == "setLive") {
                        Thread {
                            try {
                                val file = File(filesDir, "selected_wallpaper.mp4")
                                val temp = File(filesDir, "selected_wallpaper.tmp")
                                File(path).copyTo(temp, overwrite = true)
                                if (!temp.renameTo(file)) throw java.io.IOException("Cannot save wallpaper")
                                runOnUiThread {
                                    try {
                                        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                                        intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, VideoWallpaperService::class.java))
                                        startActivity(intent)
                                        result.success(null)
                                    } catch (e: Exception) { result.error("LIVE", e.message, null) }
                                }
                            } catch (e: Exception) { runOnUiThread { result.error("LIVE", e.message, null) } }
                        }.start()
                    } else {
                        Thread {
                            try {
                                File(path).inputStream().use { WallpaperManager.getInstance(this).setStream(it) }
                                runOnUiThread { result.success(null) }
                            } catch (e: Exception) { runOnUiThread { result.error("STATIC", e.message, null) } }
                        }.start()
                    }
                }
                else -> result.notImplemented()
            }
        }
    }
}
