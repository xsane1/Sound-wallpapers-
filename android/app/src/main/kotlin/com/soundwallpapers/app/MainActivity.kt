package com.soundwallpapers.app

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.util.UUID

class MainActivity : FlutterActivity() {
    private var pendingResult: MethodChannel.Result? = null
    private var preparing = false
    private val pickerRequest = 7701

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "wallpapers/native").setMethodCallHandler { call, result ->
            if (call.method != "setLive" && call.method != "setStatic") {
                result.notImplemented()
                return@setMethodCallHandler
            }
            if (preparing || pendingResult != null) {
                result.error("BUSY", "Wallpaper selection already in progress", null)
                return@setMethodCallHandler
            }
            val path = call.argument<String>("path")
            if (path == null || !File(path).isFile) {
                result.error("FILE", "Wallpaper file missing", null)
                return@setMethodCallHandler
            }
            preparing = true
            if (call.method == "setLive") {
                val settings = VideoSettings(
                    speed = (call.argument<Number>("speed")?.toFloat() ?: 1f).coerceIn(0.5f, 2f),
                    brightness = (call.argument<Number>("brightness")?.toFloat() ?: 1f).coerceIn(0.25f, 1f),
                    fit = call.argument<Boolean>("fit") ?: false,
                    darkDim = call.argument<Boolean>("darkDim") ?: false,
                    rotation = (call.argument<Number>("rotation")?.toInt() ?: 0).coerceIn(0,3)
                )
                Thread {
                    val dest = File(filesDir, "live_" + UUID.randomUUID() + ".mp4")
                    try {
                        File(path).copyTo(dest)
                        WallpaperSelection.stage(this, dest.name, settings)
                        runOnUiThread {
                            preparing = false
                            try {
                                pendingResult = result
                                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                                intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, VideoWallpaperService::class.java))
                                startActivityForResult(intent, pickerRequest)
                            } catch (e: Exception) {
                                pendingResult = null
                                WallpaperSelection.finish(this, false)
                                result.error("LIVE", e.message, null)
                            }
                        }
                    } catch (e: Exception) {
                        dest.delete()
                        runOnUiThread { preparing = false; result.error("LIVE", e.message, null) }
                    }
                }.start()
            } else {
                Thread {
                    try {
                        File(path).inputStream().use { WallpaperManager.getInstance(this).setStream(it) }
                        runOnUiThread { preparing = false; result.success(true) }
                    } catch (e: Exception) { runOnUiThread { preparing = false; result.error("STATIC", e.message, null) } }
                }.start()
            }
        }
    }

    @Deprecated("Android wallpaper picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickerRequest) return
        val accepted = resultCode == Activity.RESULT_OK
        try {
            WallpaperSelection.finish(this, accepted)
            pendingResult?.success(accepted)
        } catch (e: Exception) {
            pendingResult?.error("LIVE", e.message, null)
        } finally { pendingResult = null }
    }
}
