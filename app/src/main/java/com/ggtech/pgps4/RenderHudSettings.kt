package com.ggtech.pgps4

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

enum class RenderHudMetric(val label: String, val initiallyShown: Boolean = true) {
    FPS("FPS"),
    FRAME_TIME("Frame time (ms)"),
    VBLANK("VBlank target"),
    SURFACE("Surface resolution"),
    FRAME_GEN("Frame generation"),
    BATTERY("Battery temperature (°C)", false),
}

object RenderHudSettings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ggps4_game_configs", Context.MODE_PRIVATE)
    fun visible(ctx: Context): Set<RenderHudMetric> = RenderHudMetric.entries
        .filter { prefs(ctx).getBoolean("render_hud_${it.name}", it.initiallyShown) }.toSet()
    fun setVisible(ctx: Context, metric: RenderHudMetric, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("render_hud_${metric.name}", enabled).apply()
    }
    fun recordDiagnostics(ctx: Context) = prefs(ctx).getBoolean("record_render_fps_diagnostics", false)
    fun setRecordDiagnostics(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("record_render_fps_diagnostics", enabled).apply()
    }
    fun batteryCelsius(ctx: Context): Float? {
        val tenths = try {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        } catch (_: IllegalArgumentException) { null }
          catch (_: SecurityException) { null }
        return tenths?.takeIf { it in -500..1500 }?.div(10f)
    }
}
