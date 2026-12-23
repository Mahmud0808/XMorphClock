package com.drdisagree.xmorphclock.data.source.depth

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import com.drdisagree.xmorphclock.data.mapper.FrameAreaMapper
import com.drdisagree.xmorphclock.data.source.PrefKeys
import com.drdisagree.xmorphclock.data.source.WallpaperContract
import com.drdisagree.xmorphclock.data.source.XposedServiceSource
import com.drdisagree.xmorphclock.domain.model.DepthSettings
import com.drdisagree.xmorphclock.domain.model.DepthStatus
import com.drdisagree.xmorphclock.domain.model.DepthSubject
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class DepthStore(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PrefKeys.GROUP, Context.MODE_PRIVATE)
    private val preview = File(context.filesDir, PREVIEW_FILE)
    private val settingsState = MutableStateFlow(
        DepthSettings(
            prefs.getBoolean(PrefKeys.DEPTH_ENABLED, false),
            prefs.getFloat(PrefKeys.DEPTH_OPACITY, 1f),
            prefs.getBoolean(PrefKeys.DEPTH_WIDGETS_FRONT, true)
        )
    )
    private val subjectState = MutableStateFlow<DepthSubject?>(null)
    private val statusState = MutableStateFlow(if (settingsState.value.enabled) DepthStatus.WAITING else DepthStatus.OFF)

    val status: StateFlow<DepthStatus> = statusState.asStateFlow()

    val settings: StateFlow<DepthSettings> = settingsState.asStateFlow()
    val subject: StateFlow<DepthSubject?> = subjectState.asStateFlow()

    val key: String?
        get() = prefs.getString(PrefKeys.DEPTH_KEY, null)

    val isOutdated: Boolean
        get() = prefs.contains(PrefKeys.DEPTH_KEY) && !prefs.contains(PrefKeys.DEPTH_AREA)

    init {
        XposedServiceSource.addBindListener { pushSettings() }
    }

    fun loadPreview() {
        if (subjectState.value == null) subjectState.value = readPreview()
        if (subjectState.value != null && settingsState.value.enabled) statusState.value = DepthStatus.READY
    }

    private fun readPreview(): DepthSubject? {
        val area = FrameAreaMapper.fromText(prefs.getString(PrefKeys.DEPTH_AREA, null)) ?: return null
        if (!preview.isFile) return null
        return BitmapFactory.decodeFile(preview.path)?.let { DepthSubject(it, area) }
    }

    private fun dropLegacy() {
        if (!isOutdated) return
        XposedServiceSource.deleteFile(WallpaperContract.LEGACY_DEPTH_FILE)
        XposedServiceSource.edit { it.remove(PrefKeys.LEGACY_DEPTH_STAMP) }
    }

    fun clear() {
        dropLegacy()
        preview.delete()
        subjectState.value = null
        prefs.edit {
            remove(PrefKeys.DEPTH_KEY)
            remove(PrefKeys.DEPTH_AREA)
        }
        XposedServiceSource.deleteFile(WallpaperContract.DEPTH_FILE)
        XposedServiceSource.edit { it.remove(PrefKeys.DEPTH_STAMP) }
    }

    fun setStatus(status: DepthStatus) {
        statusState.value = if (settingsState.value.enabled) status else DepthStatus.OFF
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(PrefKeys.DEPTH_ENABLED, enabled) }
        settingsState.value = settingsState.value.copy(enabled = enabled)
        statusState.value = when {
            !enabled -> DepthStatus.OFF
            subjectState.value != null -> DepthStatus.READY
            else -> DepthStatus.WAITING
        }
        pushSettings()
    }

    fun setOpacity(opacity: Float) {
        val value = opacity.coerceIn(0f, 1f)
        prefs.edit { putFloat(PrefKeys.DEPTH_OPACITY, value) }
        settingsState.value = settingsState.value.copy(opacity = value)
        pushSettings()
    }

    fun setWidgetsFront(front: Boolean) {
        prefs.edit { putBoolean(PrefKeys.DEPTH_WIDGETS_FRONT, front) }
        settingsState.value = settingsState.value.copy(widgetsFront = front)
        pushSettings()
    }

    fun save(key: String, subject: DepthSubject, scale: Float) {
        dropLegacy()
        preview.outputStream().use { subject.bitmap.compress(Bitmap.CompressFormat.PNG, FULL_QUALITY, it) }
        val previewArea = subject.area.zoomed(scale)
        subjectState.value = DepthSubject(subject.bitmap, previewArea)
        statusState.value = DepthStatus.READY
        val written = XposedServiceSource.writeFile(WallpaperContract.DEPTH_FILE) { output ->
            preview.inputStream().use { it.copyTo(output) }
        }
        prefs.edit {
            putString(PrefKeys.DEPTH_KEY, key)
            putString(PrefKeys.DEPTH_AREA, FrameAreaMapper.toText(previewArea))
        }
        XposedServiceSource.edit {
            it.putString(PrefKeys.DEPTH_AREA, FrameAreaMapper.toText(subject.area))
            if (written) it.putLong(PrefKeys.DEPTH_STAMP, System.currentTimeMillis()) else it.remove(PrefKeys.DEPTH_STAMP)
        }
    }

    private fun pushSettings() {
        val settings = settingsState.value
        XposedServiceSource.edit {
            it.putBoolean(PrefKeys.DEPTH_ENABLED, settings.enabled)
            it.putFloat(PrefKeys.DEPTH_OPACITY, settings.opacity)
            it.putBoolean(PrefKeys.DEPTH_WIDGETS_FRONT, settings.widgetsFront)
        }
    }

    private companion object {
        const val PREVIEW_FILE = "depth_preview.png"
        const val FULL_QUALITY = 100
    }
}
