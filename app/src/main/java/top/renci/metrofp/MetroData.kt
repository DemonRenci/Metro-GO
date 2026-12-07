package top.renci.metrofp

import android.content.Context
import org.json.JSONArray
import androidx.compose.ui.graphics.Color
import org.json.JSONObject

data class Station(
    val id: String,
    val name: String,
    val x: Float,
    val y: Float,
    val g: Int            // 换乘组索引，-1 = 普通站
)

data class MetroLine(
    val line: String,
    val code: String,
    val color: String,
    val ring: Boolean = false,
    val nodes: List<FloatArray>,
    val stations: List<Station>
)

/** 换乘站（同一物理站点的多条线路合并） */
data class TransferGroup(
    val name: String,
    val x: Float,
    val y: Float,
    val codes: List<String>,
    val colors: List<String>,
    val shape: String,     // circle / capsule
    val multi: Boolean,    // 3 线及以上
    val ax: Float,         // 胶囊轴向
    val ay: Float,
    val len: Float         // 胶囊总长（数据单位）
)

data class TtRec(
    val line: String,
    val firstDown: String,
    val lastDown: String,
    val firstUp: String,
    val lastUp: String,
    val desc: String = ""
)

data class MetroData(
    val lines: List<MetroLine>,
    val groups: List<TransferGroup>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val scales: Map<String, Float> = emptyMap(),
    val timetable: Map<String, List<TtRec>> = emptyMap(),
    val city: String = ""
)

object MetroRepo {
    fun load(ctx: Context, asset: String = "suzhou_metro.json"): MetroData {
        val text = ctx.assets.open(asset).bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val b = root.optJSONObject("bounds")
        val minX = b?.optDouble("minX", 0.0)?.toFloat() ?: 0f
        val minY = b?.optDouble("minY", 0.0)?.toFloat() ?: 0f
        val maxX = b?.optDouble("maxX", 1.0)?.toFloat() ?: 1f
        val maxY = b?.optDouble("maxY", 1.0)?.toFloat() ?: 1f

        val arr = root.getJSONArray("lines")
        val lines = ArrayList<MetroLine>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val nodesArr: JSONArray = o.optJSONArray("nodes") ?: JSONArray()
            val nodes = ArrayList<FloatArray>(nodesArr.length())
            for (j in 0 until nodesArr.length()) {
                val p = nodesArr.getJSONArray(j)
                nodes.add(floatArrayOf(p.getDouble(0).toFloat(), p.getDouble(1).toFloat()))
            }
            val stArr = o.getJSONArray("stations")
            val st = ArrayList<Station>(stArr.length())
            for (j in 0 until stArr.length()) {
                val s = stArr.getJSONObject(j)
                st.add(
                    Station(
                        id = s.getString("id"),
                        name = s.getString("name"),
                        x = s.optDouble("x", 0.0).toFloat(),
                        y = s.optDouble("y", 0.0).toFloat(),
                        g = s.optInt("g", -1)
                    )
                )
            }
            lines.add(
                MetroLine(
                    line = o.getString("line"),
                    code = o.optString("code", ""),
                    color = o.optString("color", "#888888"),
                    ring = o.optBoolean("ring", false),
                    nodes = nodes,
                    stations = st
                )
            )
        }

        val groups = ArrayList<TransferGroup>()
        val gArr = root.optJSONArray("groups")
        if (gArr != null) {
            for (i in 0 until gArr.length()) {
                val g = gArr.getJSONObject(i)
                val codesArr = g.optJSONArray("codes") ?: JSONArray()
                val colorsArr = g.optJSONArray("colors") ?: JSONArray()
                val codes = ArrayList<String>(codesArr.length())
                val colors = ArrayList<String>(colorsArr.length())
                for (k in 0 until codesArr.length()) codes.add(codesArr.getString(k))
                for (k in 0 until colorsArr.length()) colors.add(colorsArr.getString(k))
                groups.add(
                    TransferGroup(
                        name = g.getString("name"),
                        x = g.optDouble("x", 0.0).toFloat(),
                        y = g.optDouble("y", 0.0).toFloat(),
                        codes = codes,
                        colors = colors,
                        shape = g.optString("shape", "circle"),
                        multi = g.optBoolean("multi", false),
                        ax = g.optDouble("ax", 1.0).toFloat(),
                        ay = g.optDouble("ay", 0.0).toFloat(),
                        len = g.optDouble("len", 70.0).toFloat()
                    )
                )
            }
        }

        // 里程系数（每条线 km/单位）
        val scales = HashMap<String, Float>()
        root.optJSONObject("fare")?.optJSONObject("scales_km_per_unit")?.let { sc ->
            val it = sc.keys()
            while (it.hasNext()) {
                val k = it.next()
                scales[k] = sc.optDouble(k, 0.0).toFloat()
            }
        }

        // 首末班车
        val tt = HashMap<String, List<TtRec>>()
        root.optJSONObject("timetable")?.let { t ->
            val it = t.keys()
            while (it.hasNext()) {
                val sid = it.next()
                val arr = t.optJSONArray(sid) ?: continue
                val list = ArrayList<TtRec>(arr.length())
                for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k) ?: continue
                    list.add(
                        TtRec(
                            line = o.optString("line", ""),
                            firstDown = o.optString("firstDown", ""),
                            lastDown = o.optString("lastDown", ""),
                            firstUp = o.optString("firstUp", ""),
                            lastUp = o.optString("lastUp", ""),
                            desc = o.optString("desc", "")
                        )
                    )
                }
                tt[sid] = list
            }
        }

        return MetroData(lines, groups, minX, minY, maxX, maxY, scales, tt, root.optString("city", ""))
    }
}


/** 主题调色板：浅色对齐官方图，深色保留原夜间风格。 */
object Palette {
    var light: Boolean = true

    val bg: Color get() = if (light) Color(0xFFF6F8FA) else Color(0xFF0B0F14)
    val panel: Color get() = if (light) Color(0xFFFFFFFF) else Color(0xFF151C26)
    val textMain: Color get() = if (light) Color(0xFF1F2833) else Color(0xFFE8EEF6)
    val textSub: Color get() = if (light) Color(0xFF6B7683) else Color(0xFF93A2B5)
    val accent: Color get() = if (light) Color(0xFF2E7DD1) else Color(0xFF3AA9F5)
    val dotFill: Color get() = if (light) Color(0xFFFFFFFF) else Color(0xFFEAF2FB)
    val outline: Color get() = if (light) Color(0xFF4A4A4A) else Color(0xFF5C6673)
    val hairline: Color get() = if (light) Color(0xFFD5DBE1) else Color(0xFF22303F)
    val label: Color get() = if (light) Color(0xFF2E3742) else Color(0xFFD3DEEC)
    val leader: Color get() = if (light) Color(0xFFAAB3BD) else Color(0xFF44515F)
    val chip: Color get() = if (light) Color(0xFFEDF1F5) else Color(0xFF1B2431)
}

/** 简单配置：主题。 */
class AppCfg(ctx: android.content.Context) {
    private val sp = ctx.getSharedPreferences("metro_cfg", android.content.Context.MODE_PRIVATE)
    var city: String
        get() = sp.getString("city", "苏州") ?: "苏州"
        set(v) = sp.edit().putString("city", v).apply()

    var isLight: Boolean
        get() = sp.getBoolean("light", true)
        set(v) { sp.edit().putBoolean("light", v).apply() }
}

/** 打卡记录：标记键 -> 打卡时间戳。 */
class RecordStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences("metro_records", Context.MODE_PRIVATE)
    private val data: MutableMap<String, Long> = load()

    private fun load(): MutableMap<String, Long> {
        val map = HashMap<String, Long>()
        val raw = sp.getString("visited", "{}") ?: "{}"
        runCatching {
            val o = JSONObject(raw)
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                map[k] = o.optLong(k, 0L)
            }
        }
        return map
    }

    fun isVisited(key: String): Boolean = data.containsKey(key)

    fun timestamp(key: String): Long = data[key] ?: 0L

    fun toggle(key: String): Boolean {
        val now: Boolean
        if (data.containsKey(key)) {
            data.remove(key)
            now = false
        } else {
            data[key] = System.currentTimeMillis()
            now = true
        }
        save()
        return now
    }

    fun clear() {
        data.clear()
        save()
    }

    fun visitedCount(keys: List<String>): Int = keys.count { data.containsKey(it) }

    fun totalVisited(): Int = data.size

    /** 全量快照，供同步使用 */
    fun snapshot(): Map<String, Long> = HashMap(data)

    /** 用合并结果覆盖本地 */
    fun restore(map: Map<String, Long>) {
        data.clear()
        data.putAll(map)
        save()
    }

    private fun save() {
        val o = JSONObject()
        data.forEach { (k, v) -> o.put(k, v) }
        sp.edit().putString("visited", o.toString()).apply()
    }
}
