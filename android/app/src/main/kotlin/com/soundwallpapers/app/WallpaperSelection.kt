package com.soundwallpapers.app

import android.content.Context
import android.content.SharedPreferences
import java.io.File

internal data class VideoSettings(
    val speed: Float = 1f, val brightness: Float = 1f,
    val fit: Boolean = false, val darkDim: Boolean = false, val rotation: Int = 0
)
internal data class VideoSelection(val file: File, val settings: VideoSettings)

internal object WallpaperSelection {
    const val PREFS = "live_wallpaper_settings"
    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun read(p: SharedPreferences, prefix: String): VideoSettings = VideoSettings(
        p.getFloat(prefix+"speed",1f).coerceIn(0.5f,2f),
        p.getFloat(prefix+"brightness",1f).coerceIn(0.25f,1f),
        p.getBoolean(prefix+"fit",false), p.getBoolean(prefix+"darkDim",false),
        p.getInt(prefix+"rotation",0).coerceIn(0,3)
    )
    private fun write(e: SharedPreferences.Editor, prefix: String, name: String, s: VideoSettings): SharedPreferences.Editor =
        e.putString(prefix+"file",name).putFloat(prefix+"speed",s.speed)
            .putFloat(prefix+"brightness",s.brightness).putBoolean(prefix+"fit",s.fit)
            .putBoolean(prefix+"darkDim",s.darkDim).putInt(prefix+"rotation",s.rotation)

    @Synchronized fun stage(context: Context, name: String, settings: VideoSettings) {
        val p=prefs(context)
        val old=p.getString("pending_file",null)
        check(write(p.edit(),"pending_",name,settings).commit()) { "Cannot save preview settings" }
        if(old!=null && old!=p.getString("active_file",null) && old!=name) File(context.filesDir,old).delete()
        cleanup(context)
    }
    @Synchronized fun finish(context: Context, accepted: Boolean) {
        val p=prefs(context)
        val pending=p.getString("pending_file",null) ?: return
        val editor=p.edit().remove("pending_file")
        if(accepted) write(editor,"active_",pending,read(p,"pending_"))
        check(editor.commit()) { "Cannot save wallpaper selection" }
        // Keep recently used files so engines that are shutting down can finish reading.
        cleanup(context)
    }
    private fun cleanup(context: Context) {
        val p=prefs(context)
        val keep=setOf(p.getString("active_file",null),p.getString("pending_file",null))
        val cutoff=System.currentTimeMillis()-24*60*60*1000L
        context.filesDir.listFiles()?.filter{it.name.startsWith("live_") && it.name.endsWith(".mp4") && it.name !in keep && it.lastModified()<cutoff}?.forEach{it.delete()}
    }
    fun get(context: Context, preview: Boolean): VideoSelection? {
        val p=prefs(context)
        val prefix=if(preview && p.contains("pending_file")) "pending_" else "active_"
        val name=p.getString(prefix+"file",null) ?: "selected_wallpaper.mp4"
        val file=File(context.filesDir,name)
        return if(file.isFile) VideoSelection(file,read(p,prefix)) else null
    }
}
