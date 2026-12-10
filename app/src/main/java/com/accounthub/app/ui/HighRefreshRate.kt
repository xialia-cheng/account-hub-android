package com.accounthub.app.ui

import android.app.Activity
import android.os.Build
import android.os.PowerManager

internal data class DisplayModeCandidate(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

internal fun selectBestDisplayMode(
    modes: List<DisplayModeCandidate>,
    currentWidth: Int,
    currentHeight: Int,
): DisplayModeCandidate? {
    if (modes.isEmpty()) return null
    val sameResolution = modes.filter { it.width == currentWidth && it.height == currentHeight }
    val pool = sameResolution.ifEmpty { modes }
    return pool.maxByOrNull { it.refreshRate }
}

fun Activity.enableHighRefreshRate() {
    runCatching {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager?.isPowerSaveMode == true) return
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return

        val activeMode = currentDisplay.mode ?: return
        val candidates = currentDisplay.supportedModes.map { mode ->
            DisplayModeCandidate(
                modeId = mode.modeId,
                width = mode.physicalWidth,
                height = mode.physicalHeight,
                refreshRate = mode.refreshRate,
            )
        }
        val best = selectBestDisplayMode(
            modes = candidates,
            currentWidth = activeMode.physicalWidth,
            currentHeight = activeMode.physicalHeight,
        ) ?: return

        val attrs = window.attributes
        if (best.refreshRate > 60.5f && attrs.preferredRefreshRate < best.refreshRate) {
            attrs.preferredRefreshRate = best.refreshRate
            window.attributes = attrs
        }
    }
}
