package moe.yumeyuka.yumehub.data.storage.mmkv

import android.util.Log
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

enum class ThemeMode {
    System,
    Light,
    Dark,
}

const val DefaultAccentColorArgb: Int = 0xFFFF3B30.toInt()

class SettingsStore internal constructor(storage: KeyValueStorage) :
    MMKVPreference(mmkv = storage) {
    constructor(externalMmkv: MMKV) : this(RealMMKVStorage(externalMmkv))

    companion object {
        fun forTesting(storage: KeyValueStorage): SettingsStore = SettingsStore(storage)
    }

    private val pendingWrites = mutableMapOf<String, () -> Unit>()
    private val writeSignal = Channel<Unit>(Channel.CONFLATED)

    init {
        CoroutineScope(Dispatchers.IO).launch {
            for (signal in writeSignal) {
                val writes =
                    synchronized(pendingWrites) {
                        pendingWrites.values.toList().also { pendingWrites.clear() }
                    }
                for (write in writes) {
                    try {
                        write()
                    } catch (error: RuntimeException) {
                        Log.w("SettingsStore", "Unable to persist setting", error)
                    }
                }
            }
        }
    }

    override fun persistPreference(key: String, write: () -> Unit) {
        synchronized(pendingWrites) { pendingWrites[key] = write }
        writeSignal.trySend(Unit)
    }

    val themeMode by enumFlow(ThemeMode.System)
    val accentColor by intFlow(DefaultAccentColorArgb)
    val liquidGlassEnabled by boolFlow(true)
    val glassDiffusion by floatFlow(0.5f)
    val reduceTransparency by boolFlow(false)
    val keepBottomBarExpanded by boolFlow(false)
    val glassHdrEnabled by boolFlow(false)
    val exploreFeedFilters by
        stringSetFlow(
            setOf("Announcements", "Releases", "Stars", "Repositories", "Follows"),
        )
    val exploreFeedSort by strFlow("Newest")
    val homeWorkItems by
        stringListFlow(
            listOf("Issues", "PullRequests", "Repositories", "Organizations", "Starred"),
        )
    val homeWorkLayout by stringListFlow()

    /** 预读首帧及设置页所需的偏好；由应用启动任务在 IO 调度器调用。 */
    fun loadUiPreferences() {
        themeMode
        accentColor
        liquidGlassEnabled
        glassDiffusion
        reduceTransparency
        keepBottomBarExpanded
        glassHdrEnabled
        homeWorkItems
        homeWorkLayout
    }
}
