package top.renci.metrofp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.abs
import kotlin.math.hypot

/** 把 "22:35" / "次日 00:37" 解析成当天分钟数（次日加 24h） */
private fun parseHm(raw: String): Int? {
    val s = raw.trim()
    if (s.isBlank()) return null
    val next = s.contains("次日") || s.contains("次日")
    val hm = Regex("""(\d{1,2}):(\d{2})""").find(s) ?: return null
    val h = hm.groupValues[1].toIntOrNull() ?: return null
    val m = hm.groupValues[2].toIntOrNull() ?: return null
    return h * 60 + m + if (next) 24 * 60 else 0
}

/** 当前分钟数 */
private fun nowMinutes(): Int {
    val cal = java.util.Calendar.getInstance()
    return cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
}

/** 一条换乘方案 */
data class FareRoute(
    val lines: List<String>,      // 途经线路（按顺序）
    val km: Float,
    val stops: Int,
    val transfers: Int,
    val transfersAt: List<String>, // 换乘站名
    val transferKeys: List<String> // 换乘站节点键
) {
    val fare: Int get() {
        for ((lim, f) in FareEngine.BANDS) if (km <= lim) return f
        return 12
    }
}

object FareEngine {

    val BANDS = listOf(
        6f to 2, 11f to 3, 16f to 4, 23f to 5, 30f to 6,
        39f to 7, 48f to 8, 57f to 9, 66f to 10, 75f to 11, 84f to 12
    )

    /** 某条线上两站之间的站名（含两端） */
    fun segmentStations(data: MetroData, line: String, fromKey: String, toKey: String): List<String> {
        val ld = lineData(data)[line] ?: return emptyList()
        val a = ld.idxOf(fromKey)
        val b = ld.idxOf(toKey)
        if (a < 0 || b < 0) return emptyList()
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        val list = ArrayList<String>(hi - lo + 1)
        for (i in lo..hi) list.add(ld.names[i])
        if (a > b) list.reverse()
        return list
    }

    /** 站点键 → 所在线路 */
    private fun lineIndex(data: MetroData): Map<String, List<String>> {
        val m = HashMap<String, MutableList<String>>()
        data.lines.forEach { l ->
            l.stations.forEach { s ->
                val k = if (s.g >= 0) "G${s.g}" else s.id
                m.getOrPut(k) { ArrayList() }.add(l.line)
            }
        }
        return m
    }

    /** 每条线：站点键列表 + 从首站累加的公里 */
    private class LineData(
        val keys: List<String>,
        val cum: List<Float>,
        val names: List<String>,
        val ring: Boolean = false
    ) {
        val total: Float get() = if (cum.isEmpty()) 0f else cum.last()
        fun idxOf(key: String) = keys.indexOf(key)
        /** 环线上取近的一侧 */
        fun dist(a: Int, b: Int): Float {
            val d = kotlin.math.abs(cum[a] - cum[b])
            return if (ring && total > 0f) kotlin.math.min(d, total - d) else d
        }
        fun hops(a: Int, b: Int): Int {
            val d = kotlin.math.abs(a - b)
            return if (ring && keys.isNotEmpty()) kotlin.math.min(d, keys.size - d) else d
        }
    }

    private fun lineData(data: MetroData): Map<String, LineData> {
        val out = HashMap<String, LineData>()
        data.lines.forEach { l ->
            val k = data.scales[l.line] ?: 0.006f
            val keys = ArrayList<String>()
            val names = ArrayList<String>()
            val cum = ArrayList<Float>()
            var acc = 0f
            l.stations.forEachIndexed { i, s ->
                if (i > 0) {
                    val p = l.stations[i - 1]
                    acc += hypot(s.x - p.x, s.y - p.y) * k
                }
                keys.add(if (s.g >= 0) "G${s.g}" else s.id)
                names.add(s.name.replace("/", ""))
                cum.add(acc)
            }
            out[l.line] = LineData(keys, cum, names, l.ring)
        }
        return out
    }

    /**
     * 列出所有可行换乘方案（最多 3 条线 / 2 次换乘），
     * 不做"唯一最优"，而是把能走的组合都给你。
     */
    fun alternatives(data: MetroData, fromKey: String, toKey: String, maxLines: Int = 3): List<FareRoute> {
        if (fromKey == toKey) return emptyList()
        val byLine = lineData(data)
        val stationLines = lineIndex(data)
        val fromLines = stationLines[fromKey] ?: return emptyList()
        val toLines = stationLines[toKey] ?: return emptyList()

        val results = LinkedHashMap<String, FareRoute>()

        fun walk(
            seq: List<String>,
            curLine: String,
            curIdx: Int,
            km: Float,
            stops: Int,
            xfers: MutableList<String>,
            xferKeys: MutableList<String>
        ) {
            val ld = byLine[curLine] ?: return

            // 能直达终点
            if (curLine in toLines) {
                val ti = ld.idxOf(toKey)
                if (ti >= 0) {
                    val nk = km + ld.dist(curIdx, ti)
                    val ns = stops + ld.hops(curIdx, ti)
                    val key = seq.joinToString(">")
                    val r = FareRoute(seq.toList(), nk, ns, seq.size - 1, xfers.toList(), xferKeys.toList())
                    val old = results[key]
                    if (old == null || r.km < old.km) results[key] = r
                }
            }
            if (seq.size >= maxLines) return

            // 换乘
            val otherLines = ld.keys.mapNotNull { k -> stationLines[k] }.flatten().distinct()
            otherLines.forEach { next ->
                if (next in seq) return@forEach
                val nd = byLine[next] ?: return@forEach
                // 共享的换乘站
                val shared = ld.keys.filter { k -> k.startsWith("G") && nd.keys.contains(k) }
                shared.forEach { g ->
                    val i1 = ld.idxOf(g)
                    val i2 = nd.idxOf(g)
                    if (i1 < 0 || i2 < 0) return@forEach
                    val nk = km + ld.dist(curIdx, i1)
                    val ns = stops + ld.hops(curIdx, i1)
                    val name = ld.names[i1]
                    xfers.add(name)
                    xferKeys.add(g)
                    walk(seq + next, next, i2, nk, ns, xfers, xferKeys)
                    xfers.removeAt(xfers.size - 1)
                    xferKeys.removeAt(xferKeys.size - 1)
                }
            }
        }

        fromLines.forEach { l ->
            val ld = byLine[l] ?: return@forEach
            val i = ld.idxOf(fromKey)
            if (i >= 0) walk(listOf(l), l, i, 0f, 0, ArrayList(), ArrayList())
        }

        return results.values
            .sortedWith(compareBy({ it.transfers }, { it.stops }))
            .take(6)
    }
}

/** 一个站点（换乘组算一个） */
data class PickStation(val key: String, val name: String, val group: Int, val line: String)

fun allPickStations(data: MetroData): List<PickStation> {
    val m = LinkedHashMap<String, PickStation>()
    data.lines.forEach { l ->
        l.stations.forEach { s ->
            val key = if (s.g >= 0) "G${s.g}" else s.id
            if (!m.containsKey(key)) m[key] = PickStation(key, s.name.replace("/", ""), s.g, l.line)
        }
    }
    return m.values.toList()
}

@Composable
fun StationPicker(
    title: String,
    items: List<PickStation>,
    lines: List<MetroLine>? = null,
    onPick: (PickStation) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var lineSel by remember { mutableStateOf<MetroLine?>(null) }
    val source = remember(lineSel) {
        val l = lineSel
        if (l == null) items else l.stations.map {
            PickStation(if (it.g >= 0) "G${it.g}" else it.id, it.name.replace("/", ""), it.g, l.line)
        }.distinctBy { it.key }
    }
    val shown = remember(q, source) {
        if (q.isBlank()) source else source.filter { it.name.contains(q.trim()) }
    }
    Dialog(onDismissRequest = onDismiss) {
        val h = LocalHaze.current
        val shape = RoundedCornerShape(20.dp)
        Card(
            modifier = Modifier
                .clip(shape)
                .then(
                    if (h != null) Modifier.hazeEffect(h) {
                        blurRadius = 26.dp
                        backgroundColor = Palette.panel.copy(alpha = 0.98f)
                        noiseFactor = 0.05f
                    } else Modifier.background(Palette.panel.copy(alpha = 0.96f), shape)
                )
                .border(1.dp, Palette.outline.copy(alpha = 0.20f), shape),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            shape = shape
        ) {
            Column(Modifier.padding(16.dp).fillMaxWidth().imePadding()) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().background(Palette.chip, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (q.isBlank()) Text("搜索站名", fontSize = 13.sp, color = Palette.textSub)
                        androidx.compose.foundation.text.BasicTextField(
                            value = q, onValueChange = { q = it }, singleLine = true,
                            textStyle = TextStyle(fontSize = 14.sp, color = Palette.textMain),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (lines != null) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Row(
                                Modifier.background(
                                    if (lineSel == null) Palette.accent else Palette.chip,
                                    RoundedCornerShape(12.dp)
                                ).clickable { lineSel = null; q = "" }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) { Text("全部", fontSize = 11.sp, color = if (lineSel == null) Color.White else Palette.textMain) }
                        }
                        items(lines) { l ->
                            val on = lineSel?.code == l.code
                            Row(
                                Modifier.background(if (on) Palette.accent else Palette.chip, RoundedCornerShape(12.dp))
                                    .clickable { lineSel = l; q = "" }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(6.dp).background(Color(android.graphics.Color.parseColor(l.color)), CircleShape))
                                Spacer(Modifier.width(5.dp))
                                Text(l.line, fontSize = 11.sp, color = if (on) Color.White else Palette.textMain)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown) { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(s) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(6.dp).background(Palette.accent, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(s.name, fontSize = 15.sp, color = Palette.textMain)
                            Spacer(Modifier.weight(1f))
                            Text(s.line, fontSize = 10.sp, color = Palette.textSub)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FieldRow(label: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.panel.copy(alpha = 0.74f), RoundedCornerShape(22.dp))
            .clickable { onClick() }.padding(horizontal = 18.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 15.sp, color = Palette.textMain)
        Spacer(Modifier.weight(1f))
        Text(
            value ?: "选择", fontSize = 15.sp,
            color = if (value == null) Palette.textSub else Palette.textMain,
            fontWeight = if (value == null) FontWeight.Normal else FontWeight.Bold
        )
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 16.sp, color = Palette.textSub)
    }
}

@Composable
private fun ChipBlock(text: String) {
    Box(
        Modifier.background(Palette.chip, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) { Text(text, fontSize = 14.sp, color = Palette.textMain, fontWeight = FontWeight.Medium) }
}

@Composable
fun FareScreenV2(data: MetroData, city: String = "苏州", onCity: (String) -> Unit = {}) {
    val all = remember(data) { allPickStations(data) }
    // 默认示例（打开就能看到方案；用户重新选站会覆盖）
    var from by remember(all) { mutableStateOf<PickStation?>(all.firstOrNull { it.name == "木渎" }) }
    var to by remember(all) { mutableStateOf<PickStation?>(all.firstOrNull { it.name == "龙道浜" }) }
    var picking by remember { mutableStateOf(0) }

    val options = remember(from, to) {
        if (from != null && to != null) FareEngine.alternatives(data, from!!.key, to!!.key) else emptyList()
    }

    val kmMin = remember(options) { options.minOfOrNull { it.km } ?: 0f }
    val kmMax = remember(options) { options.maxOfOrNull { it.km } ?: 0f }

    // 该方案从出发站坐第一条线路的末班车
    fun lastTrainOf(r: FareRoute): String {
        val f = from ?: return ""
        var recs: List<TtRec> = emptyList()
        if (f.group >= 0) {
            data.lines.forEach { l ->
                l.stations.forEach { s -> if (s.g == f.group) recs = recs + (data.timetable[s.id] ?: emptyList()) }
            }
        } else {
            recs = data.timetable[f.key] ?: emptyList()
        }
        val want = r.lines.firstOrNull()
        val pick = recs.firstOrNull { it.line == want } ?: recs.firstOrNull() ?: return ""
        return "末班 " + pick.lastDown.ifBlank { pick.lastUp }.split("#").first()
    }

    GlassPage(data) { haze ->
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("票价查询", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
            Spacer(Modifier.width(10.dp))
            CitySwitch(city, haze, onCity = onCity)
        }
        Spacer(Modifier.height(12.dp))

        FieldRow("出发站", from?.name) { picking = 1 }
        Spacer(Modifier.height(10.dp))
        FieldRow("到达站", to?.name) { picking = 2 }

        if (from != null || to != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                from?.let { ChipBlock(it.name) }
                to?.let { ChipBlock(it.name) }
            }
        }

        Spacer(Modifier.height(14.dp))
        if (options.isEmpty()) {
            Text(
                when {
                    from == null && to == null -> "选择出发站和到达站"
                    from == null -> "还缺出发站"
                    to == null -> "还缺到达站"
                    else -> "没有找到可行路线（${from!!.name} → ${to!!.name}）"
                },
                fontSize = 12.sp, color = Palette.textSub
            )
        } else {
            Text("换乘方案（${options.size} 条）", fontSize = 12.sp, color = Palette.textSub)
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 120.dp)
            ) {
                items(options) { r ->
                    var open by remember(r) { mutableStateOf(false) }
                    val worst = kmMax > kmMin * 1.4f && r.km >= kmMax - 0.01f
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Palette.panel),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.clickable { open = !open }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            // 折叠头
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                r.lines.forEachIndexed { i, ln ->
                                    val col = data.lines.firstOrNull { it.line == ln }?.color ?: "#888888"
                                    Box(
                                        Modifier.background(Color(android.graphics.Color.parseColor(col)), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text(ln.replace("号线", ""), fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(3.dp))
                                    if (i < r.lines.size - 1) {
                                        Text("›", fontSize = 12.sp, color = Palette.textSub)
                                        Spacer(Modifier.width(3.dp))
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Text("¥${r.fare}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "%.1f km · %d 站 · 换乘 %d 次".format(r.km, r.stops, r.transfers),
                                    fontSize = 11.sp, color = Palette.textSub
                                )
                                Spacer(Modifier.weight(1f))
                                if (worst) {
                                    Box(
                                        Modifier.background(Color(0xFFB03A2E), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("慎重选择", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(if (open) "收起 ▴" else "展开 ▾", fontSize = 10.sp, color = Palette.accent)
                                }
                            }
                            val lt = lastTrainOf(r)
                            if (lt.isNotBlank()) {
                                val lastMin = parseHm(lt)
                                val nowM = nowMinutes()
                                val left = if (lastMin == null) null else lastMin - nowM
                                val (statusText, statusColor) = when {
                                    left == null -> "" to Palette.textSub
                                    left < 0 -> "已过末班" to Color(0xFFE05252)
                                    left <= 30 -> "末班还剩 %d 分".format(left) to Color(0xFFE0A030)
                                    else -> "末班还剩 %d 分".format(left) to Palette.textSub
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(lt + "（出发站首条线路）", fontSize = 10.sp, color = Palette.textSub)
                                    if (statusText.isNotBlank()) {
                                        Spacer(Modifier.width(8.dp))
                                        Box(
                                            Modifier.background(statusColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(statusText, fontSize = 9.sp, color = statusColor, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            if (open) {
                                Spacer(Modifier.height(10.dp))
                                var prevKey = from?.key ?: ""
                                r.lines.forEachIndexed { idx, ln ->
                                    val endKey = if (idx < r.transferKeys.size) r.transferKeys[idx] else (to?.key ?: "")
                                    val names = FareEngine.segmentStations(data, ln, prevKey, endKey)
                                    val col = data.lines.firstOrNull { it.line == ln }?.color ?: "#888888"
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(6.dp).background(Color(android.graphics.Color.parseColor(col)), CircleShape))
                                        Spacer(Modifier.width(6.dp))
                                        Text(ln, fontSize = 11.sp, color = Color(android.graphics.Color.parseColor(col)), fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.width(6.dp))
                                        Text("${names.size} 站", fontSize = 10.sp, color = Palette.textSub)
                                    }
                                    names.forEachIndexed { ni, nm ->
                                        val isFirst = ni == 0 && idx == 0
                                        val isLast = ni == names.size - 1
                                        Row(Modifier.padding(start = 4.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier.size(4.dp).background(
                                                    if (isLast && idx < r.lines.size - 1) Palette.accent else Palette.hairline,
                                                    CircleShape
                                                )
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                nm + (if (isFirst) "（上车）" else if (isLast && idx < r.lines.size - 1) "（换乘）" else if (isLast) "（到达）" else ""),
                                                fontSize = 12.sp,
                                                color = if (isLast && idx < r.lines.size - 1) Palette.accent else Palette.textMain
                                            )
                                        }
                                    }
                                    prevKey = endKey
                                    if (idx < r.lines.size - 1) Spacer(Modifier.height(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (picking == 1) StationPicker("选择出发站", all, data.lines, { from = it; picking = 0 }) { picking = 0 }
    if (picking == 2) StationPicker("选择到达站", all, data.lines, { to = it; picking = 0 }) { picking = 0 }
}
}
