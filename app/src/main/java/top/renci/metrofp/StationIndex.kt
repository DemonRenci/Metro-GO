package top.renci.metrofp

import android.content.Context
import org.json.JSONObject

/** 站点编码 → 线路·站名（内置表 + 用户本地标注） */
object StationIndex {

    @Volatile private var map: Map<String, Pair<String, String>> = emptyMap()
    @Volatile private var loaded = false

    private fun ensure(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val text = ctx.assets.open("station_index.json").use { it.readBytes().toString(Charsets.UTF_8) }
                val o = JSONObject(text)
                val m = HashMap<String, Pair<String, String>>(o.length() * 2)
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.optJSONObject(k) ?: continue
                    m[k] = (v.optString("l") to v.optString("n"))
                }
                map = m
            }
            loaded = true
        }
    }

    private val regions: MutableSet<String> = HashSet()

    /** 该区域码在表里是否存在 */
    fun hasRegion(ctx: Context?, region: String): Boolean {
        if (ctx == null) return false
        ensure(ctx)
        if (regions.isEmpty()) {
            synchronized(this) {
                if (regions.isEmpty()) map.keys.forEach { regions.add(it.take(4)) }
            }
        }
        return regions.contains(region)
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("station_extra", Context.MODE_PRIVATE)

    /** 用户标注：编码 → 站名 */
    fun overrideOf(ctx: Context, key: String): String? =
        prefs(ctx).getString(key, null)

    fun saveOverride(ctx: Context, key: String, name: String) {
        prefs(ctx).edit().putString(key, name).apply()
    }

    fun allOverrides(ctx: Context): Map<String, String> =
        prefs(ctx).all.entries.associate { it.key to (it.value as? String ?: "") }

    /**
     * 返回展示文本：
     *   表里有 → "4号线 石湖东路"
     *   用户标注过 → 标注名
     *   都没有 → "未知站点(编码)"
     */
    fun lookup(ctx: Context?, key: String): String {
        if (key.length != 12) return "未知站点($key)"
        if (ctx != null) {
            overrideOf(ctx, key)?.let { if (it.isNotBlank()) return it }
        }
        if (ctx != null) {
            ensure(ctx)
            val v = map[key]
            if (v != null && v.second.isNotBlank()) {
                return if (v.first.isBlank()) v.second else v.first + " " + v.second
            }
        }
        return "未知站点($key)"
    }
}
