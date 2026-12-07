package top.renci.metrofp

import android.content.Context
import org.json.JSONObject

/** 发卡方代码 / 卡号前缀 → 城市·卡名（数据随包内置） */
object CityMap {

    @Volatile private var issuers: Map<String, String> = emptyMap()
    @Volatile private var prefixes: Map<String, String> = emptyMap()
    @Volatile private var currencies: Map<String, String> = emptyMap()
    @Volatile private var loaded = false

    private fun ensure(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val text = ctx.assets.open("city_map.json").use { it.readBytes().toString(Charsets.UTF_8) }
                val o = JSONObject(text)
                issuers = toMap(o.optJSONObject("issuers"))
                prefixes = toMap(o.optJSONObject("prefixes"))
                currencies = toMap(o.optJSONObject("currencies"))
            }
            loaded = true
        }
    }

    private fun toMap(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val m = HashMap<String, String>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            m[k] = o.optString(k)
        }
        return m
    }

    /** 返回 "城市 · 卡名"，查不到 null */
    fun lookup(ctx: Context, issuer: String, digits: String): String? {
        if (issuer.isBlank() && digits.isBlank()) return null
        ensure(ctx)
        if (digits.isNotBlank()) {
            var best: String? = null
            var bestLen = 0
            for ((p, name) in prefixes) {
                if (digits.startsWith(p) && p.length > bestLen) { best = name; bestLen = p.length }
            }
            if (best == null) {
                for ((p, name) in prefixes) {
                    if (p.length >= 8 && digits.contains(p)) { best = name; bestLen = p.length }
                }
            }
            if (best != null) return best
        }
        return issuers[issuer]
    }

    /** 在数字串里找最长匹配前缀的起始位置，找不到返回 -1 */
    fun prefixStart(ctx: Context, digits: String): Int {
        ensure(ctx)
        var best = -1
        var bestLen = 0
        for ((p, _) in prefixes) {
            val i = digits.indexOf(p)
            if (i >= 0 && p.length > bestLen) { best = i; bestLen = p.length }
        }
        return best
    }

    fun currencyOf(ctx: Context, digits: String): String {
        if (digits.isBlank()) return "CNY"
        ensure(ctx)
        var best = ""
        var bestLen = 0
        for ((p, cur) in currencies) {
            if (digits.startsWith(p) && p.length > bestLen) { best = cur; bestLen = p.length }
        }
        return best.ifBlank { "CNY" }
    }

    fun symbolOf(code: String): String = when (code.uppercase()) {
        "HKD" -> "HK$"
        "MOP" -> "MOP$"
        "TWD" -> "NT$"
        else -> "¥"
    }
}
