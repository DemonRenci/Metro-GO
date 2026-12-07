package top.renci.metrofp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg: Color get() = Palette.bg
private val Panel: Color get() = Palette.panel
private val Accent: Color get() = Palette.accent
private val TextMain: Color get() = Palette.textMain
private val TextSub: Color get() = Palette.textSub

class MainActivity : ComponentActivity() {

    private var nfc: android.nfc.NfcAdapter? = null

    companion object {
        val scanned = androidx.compose.runtime.mutableStateOf<ScannedCard?>(null)
        /** 只有用户点了「开始扫卡」才会识别卡片 */
        val scanArmed = androidx.compose.runtime.mutableStateOf(false)
        val diagRequested = androidx.compose.runtime.mutableStateOf(false)
        val diagText = androidx.compose.runtime.mutableStateOf<String?>(null)
    }

    override fun onResume() {
        super.onResume()
        nfc = android.nfc.NfcAdapter.getDefaultAdapter(this)
        nfc?.enableReaderMode(
            this,
            { tag ->
                if (!scanArmed.value && !diagRequested.value) return@enableReaderMode
                if (diagRequested.value) {
                    diagRequested.value = false
                    diagText.value = TransitDiag.diagnose(tag)
                    return@enableReaderMode
                }
                scanArmed.value = false
                try {
                    scanned.value = NfcCardReader.parse(tag)
                } catch (e: Throwable) {
                    scanned.value = ScannedCard(
                        uid = (tag.id ?: ByteArray(0)).joinToString("") { "%02X".format(it) },
                        tech = tag.techList.joinToString("/") { it.substringAfterLast('.') },
                        atqa = "", sak = "",
                        kind = "读取异常", diag = (e.message ?: e.toString())
                    )
                }
            },
            android.nfc.NfcAdapter.FLAG_READER_NFC_A or
                android.nfc.NfcAdapter.FLAG_READER_NFC_B or
                android.nfc.NfcAdapter.FLAG_READER_NFC_F or
                android.nfc.NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null
        )
    }

    override fun onPause() {
        super.onPause()
        nfc?.disableReaderMode(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppHolder.ctx = applicationContext
        val dataSz = runCatching { MetroRepo.load(this) }.getOrNull()
        val dataSh = runCatching { MetroRepo.load(this, "shanghai_metro.json") }.getOrNull()
        val store = RecordStore(this)
        val cfg = AppCfg(this)
        setContent {
            var light by remember { mutableStateOf(cfg.isLight) }
            Palette.light = light
            androidx.compose.runtime.LaunchedEffect(light) {
                window.decorView.systemUiVisibility =
                    if (light) android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
            }
            MetroTheme(light) {
                if (dataSz == null) {
                    Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
                        Text("数据加载失败", color = TextSub)
                    }
                } else {
                    AppRoot(dataSz, dataSh, store, cfg, light) { v ->
                        light = v
                        cfg.isLight = v
                    }
                }
            }
        }
    }
}

@Composable
fun MetroTheme(light: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (light) lightColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Bg,
            onBackground = TextMain,
            surface = Panel,
            onSurface = TextMain
        ) else darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Bg,
            onBackground = TextMain,
            surface = Panel,
            onSurface = TextMain
        ),
        content = content
    )
}

@Composable
fun AppRoot(
    dataSz: MetroData,
    dataSh: MetroData?,
    store: RecordStore,
    cfg: AppCfg,
    light: Boolean,
    onTheme: (Boolean) -> Unit
) {
    var city by remember { mutableStateOf(if (dataSh != null) cfg.city else "苏州") }
    val data = if (city == "上海" && dataSh != null) dataSh else dataSz
    var tab by remember { mutableIntStateOf(0) }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 5 })
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) { tab = pagerState.currentPage }
    var refresh by remember { mutableIntStateOf(0) }
    var legendOpen by remember { mutableStateOf(false) }
    var filterLine by remember { mutableStateOf<String?>(null) }
    var pickedStation by remember { mutableStateOf<Marker?>(null) }

    val haze = remember { HazeState() }

    Scaffold(containerColor = Bg) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // 内容区（作为磨砂的取样源）
            Box(
                Modifier
                    .fillMaxSize()
                    .hazeSource(haze)
            ) {
                androidx.compose.foundation.pager.HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = pagerState.currentPage != 1
                ) { page ->
                    when (page) {
                        0 -> CardScreenV2(data, store, refresh)
                        1 -> MapScreen(
                            data, store, refresh, legendOpen, city,
                            onCity = { city = it },
                            filterLine = filterLine,
                            onFilter = { filterLine = it },
                            onPick = { pickedStation = it },
                            haze = haze
                        ) { refresh++ }
                        2 -> FareScreenV2(data, city, onCity = { city = it })
                        3 -> QrScreenV2(data, store, refresh)
                        else -> AccountScreen(store, data.lines, cfg, refresh, light, onTheme) { refresh++ }
                    }
                }
            }

            // 图例磨砂栏（仅地图页，可折叠）
            if (tab == 1) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 14.dp, bottom = 88.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .hazeEffect(haze) {
                            blurRadius = 24.dp
                            backgroundColor = Palette.panel.copy(alpha = 0.35f)
                            noiseFactor = 0.06f
                        }
                        .border(1.dp, Palette.outline.copy(alpha = 0.20f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { legendOpen = !legendOpen }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("图例", fontSize = 10.sp, color = TextSub, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        if (!legendOpen) {
                            data.lines.take(6).forEach { l ->
                                Box(Modifier.size(5.dp).background(parseColor(l.color), CircleShape))
                                Spacer(Modifier.width(3.dp))
                            }
                            Text("…", fontSize = 9.sp, color = TextSub)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(if (legendOpen) "收起 ▴" else "展开 ▾", fontSize = 9.sp, color = Accent)
                    }
                    if (legendOpen) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(data.lines) { l ->
                                val on = filterLine == null || filterLine == l.code
                                Row(
                                    Modifier
                                        .clickable { filterLine = if (filterLine == l.code) null else l.code }
                                        .padding(horizontal = 3.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(5.dp).background(
                                            if (on) parseColor(l.color) else Color(0xFF3A3F45),
                                            CircleShape
                                        )
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        l.line, fontSize = 8.sp,
                                        color = if (on) Palette.textSub else Color(0xFF5A6068),
                                        fontWeight = if (filterLine == l.code) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            // 圆形换乘
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(7.dp)
                                        .background(Palette.dotFill, CircleShape)
                                        .border(0.9.dp, Palette.outline, CircleShape)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("换乘（圆）", fontSize = 8.sp, color = Palette.textSub)
                            }
                            // 胶囊换乘
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .width(5.dp)
                                        .height(11.dp)
                                        .background(Palette.dotFill, RoundedCornerShape(3.dp))
                                        .border(0.9.dp, Palette.outline, RoundedCornerShape(3.dp))
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("换乘（胶囊）", fontSize = 8.sp, color = Palette.textSub)
                            }
                        }
                    }
                }
            }

            // 离开地图页时清掉选中站
            androidx.compose.runtime.LaunchedEffect(tab) {
                if (tab != 1) pickedStation = null
            }

            // 站点详情（磨砂卡，压在底栏之上，仅地图页显示）
            if (tab == 1) pickedStation?.let { m ->
                PickedStationCard(
                    m = m,
                    data = data,
                    store = store,
                    haze = haze,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 14.dp, bottom = if (legendOpen) 226.dp else 148.dp)
                ) { refresh++ }
            }

            // 浮空磨砂底栏（指示器跟手滑动）
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .hazeEffect(haze) {
                        blurRadius = 30.dp
                        backgroundColor = Palette.panel.copy(alpha = 0.30f)
                        noiseFactor = 0.06f
                    }
                    .border(1.dp, Palette.outline.copy(alpha = 0.22f), RoundedCornerShape(32.dp))
            ) {
                val titles = listOf("卡片", "地图", "票价", "二维码", "账号")
                var dragBy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
                var dragging by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.fillMaxSize().padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    val itemW = maxWidth / 5
                    // 指示器位置 = 当前页基准 + 手指位移（跟手），全部用像素算
                    val dens = androidx.compose.ui.platform.LocalDensity.current.density
                    val itemPx = itemW.value * dens
                    val indPx = (itemPx * tab + dragBy).coerceIn(0f, itemPx * 4f)
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .offset { androidx.compose.ui.unit.IntOffset((indPx + 3f * dens).toInt(), 0) }
                            .width(itemW - 6.dp)
                            .height(46.dp)
                            .background(Accent, RoundedCornerShape(16.dp))
                    )

                    Row(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { dragging = true; dragBy = 0f },
                                    onHorizontalDrag = { _, drag ->
                                        val limit = itemW.toPx() * 4f
                                        val base = itemW.toPx() * tab
                                        dragBy = (base + dragBy + drag).coerceIn(0f, limit) - base
                                    },
                                    onDragEnd = {
                                        val pageW = itemW.toPx()
                                        val target = kotlin.math.round((itemW.toPx() * tab + dragBy) / pageW).toInt().coerceIn(0, 4)
                                        dragBy = 0f
                                        dragging = false
                                        scope.launch { pagerState.animateScrollToPage(target) }
                                    }
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        titles.forEachIndexed { i, t ->
                            val sel = tab == i
                            val scale by androidx.compose.animation.core.animateFloatAsState(
                                targetValue = if (sel) 1.10f else 1f,
                                animationSpec = androidx.compose.animation.core.spring(
                                    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                                    stiffness = 600f
                                ),
                                label = "navScale"
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(i) }
                                    }
                                    .padding(vertical = 6.dp)
                                    .graphicsLayer {
                                        scaleX = if (sel) scale else 1f
                                        scaleY = if (sel) scale else 1f
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val fg by androidx.compose.animation.animateColorAsState(
                                    targetValue = if (sel) Color.White else TextSub,
                                    animationSpec = androidx.compose.animation.core.tween(180),
                                    label = "navFg"
                                )
                                NavIcon(i, fg)
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    t,
                                    fontSize = 9.sp,
                                    lineHeight = 10.sp,
                                    color = fg,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 打卡
@Composable
private fun CheckInScreen(
    lines: List<MetroLine>,
    store: RecordStore,
    refresh: Int,
    onChanged: () -> Unit
) {
    var sel by remember { mutableIntStateOf(0) }
    if (lines.isEmpty()) {
        Center("没有线路数据"); return
    }
    val line = lines[sel.coerceIn(0, lines.lastIndex)]
    val visited = remember(refresh, sel) { store.visitedCount(line.stations.map { it.id }) }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(12.dp))
        Text("打卡", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("已标记 $visited / ${line.stations.size} 站 · ${line.line}", fontSize = 12.sp, color = TextSub)
        Spacer(Modifier.height(10.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lines.size) { i ->
                val l = lines[i]
                FilterChip(
                    selected = i == sel,
                    onClick = { sel = i },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(parseColor(l.color), CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text(l.line, fontSize = 12.sp)
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Color(0xFF22303F))
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 160.dp)
        ) {
            items(line.stations) { st ->
                val done = remember(refresh, st.id) { store.isVisited(st.id) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { store.toggle(st.id); onChanged() }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(18.dp).background(if (done) Accent else Color(0xFF22303F), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.name, fontSize = 15.sp, color = if (done) TextMain else TextSub)
                        if (done) {
                            Text(fmtTime(store.timestamp(st.id)), fontSize = 10.sp, color = Color(0xFF5D7189))
                        }
                    }
                    Text(
                        if (done) "已打卡" else "未打卡",
                        fontSize = 11.sp,
                        color = if (done) Color(0xFF4F9D6A) else Color(0xFF4A5A6D)
                    )
                }
                HorizontalDivider(color = Color(0xFF151D27))
            }
        }
    }
}

// ---------------------------------------------------------------- 地图

private class Frame(val fit: Float, val baseX: Float, val baseY: Float)

private fun frameOf(data: MetroData, w: Float, h: Float): Frame {
    val core = data.lines.filter { it.code != "11" }
    val x0 = if (core.isEmpty()) data.minX else core.minOf { l -> l.nodes.minOf { it[0] } }
    val x1 = if (core.isEmpty()) data.maxX else core.maxOf { l -> l.nodes.maxOf { it[0] } }
    val y0 = if (core.isEmpty()) data.minY else core.minOf { l -> l.nodes.minOf { it[1] } }
    val y1 = if (core.isEmpty()) data.maxY else core.maxOf { l -> l.nodes.maxOf { it[1] } }
    val bw = max(1f, x1 - x0)
    val bh = max(1f, y1 - y0)
    val fit = min(w / bw, h / bh) * 0.94f
    return Frame(fit, (w - bw * fit) / 2f - x0 * fit, (h - bh * fit) / 2f - y0 * fit)
}

private fun toData(data: MetroData, pos: Offset, w: Float, h: Float, scale: Float, offset: Offset): Offset {
    val f = frameOf(data, w, h)
    val px = (pos.x - offset.x - w / 2f) / scale + w / 2f
    val py = (pos.y - offset.y - h / 2f) / scale + h / 2f
    return Offset((px - f.baseX) / f.fit, (py - f.baseY) / f.fit)
}

private fun toScreen(x: Float, y: Float, f: Frame, w: Float, h: Float, scale: Float, offset: Offset): Offset =
    Offset(
        (f.baseX + x * f.fit - w / 2f) * scale + w / 2f + offset.x,
        (f.baseY + y * f.fit - h / 2f) * scale + h / 2f + offset.y
    )

/** 限制平移范围，保证地图始终有一部分留在屏幕内。 */
private fun clampOffset(data: MetroData, raw: Offset, scale: Float, w: Float, h: Float): Offset {
    if (w <= 0f || h <= 0f) return raw
    val f = frameOf(data, w, h)
    val cx = w / 2f
    val cy = h / 2f
    val sx0 = (f.baseX + data.minX * f.fit - cx) * scale + cx
    val sx1 = (f.baseX + data.maxX * f.fit - cx) * scale + cx
    val sy0 = (f.baseY + data.minY * f.fit - cy) * scale + cy
    val sy1 = (f.baseY + data.maxY * f.fit - cy) * scale + cy
    val keep = 120f
    var loX = keep - sx1
    var hiX = w - keep - sx0
    if (loX > hiX) { val m = (loX + hiX) / 2f; loX = m; hiX = m }
    var loY = keep - sy1
    var hiY = h - keep - sy0
    if (loY > hiY) { val m = (loY + hiY) / 2f; loY = m; hiY = m }
    return Offset(raw.x.coerceIn(loX, hiX), raw.y.coerceIn(loY, hiY))
}

/** 地图上的一个标记：普通站或换乘组。 */
private data class Marker(
    val key: String,        // 打卡记录键
    val name: String,
    val x: Float,
    val y: Float,
    val color: Int,
    val color2: Int,
    val codes: List<String>,
    val cols: List<Int>,
    val shape: String,      // plain / circle / capsule / multi
    val horiz: Boolean,     // 站所在线路在这一点是否偏水平
    val ax: Float,          // 胶囊轴向
    val ay: Float,
    val len: Float,
    val dx: Float,
    val dy: Float
)

private fun colorOf(hex: String): Int =
    runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(0xFF3AA9F5.toInt())

// 个别站点的形状与标签方向覆盖（按站名）
private val FORCE_CIRCLE = setOf("西津桥", "唯亭")
private val FORCE_CAPSULE = setOf("唐庄", "金尚路", "桑田岛", "苏州新区火车站")
private val INTERCITY = "花桥"                 // 苏州 11 ↔ 上海 11
private val LABEL_RIGHT = setOf<String>()
private val LABEL_LEFT = setOf("花桥")
private val LABEL_UP = setOf("望星桥苏大")
private val NO_TRANSFER_WORD = setOf("唯亭")
// 支线分叉站：站名 → 父线编号
private val BRANCH_JUNCTION = mapOf(
    "东川路" to "5",
    "龙溪路" to "10",
    "嘉定新城" to "11"
)

private fun buildMarkers(data: MetroData): List<Marker> {
    val segs = ArrayList<FloatArray>(500)
    data.lines.forEach { l ->
        val nd = l.nodes
        for (i in 1 until nd.size) segs.add(floatArrayOf(nd[i - 1][0], nd[i - 1][1], nd[i][0], nd[i][1]))
    }

    val list = ArrayList<Marker>()
    // 普通站（g < 0）
    data.lines.forEach { l ->
        val c = colorOf(l.color)
        l.stations.forEach { st ->
            // 计算该站的走向
            val idx = l.stations.indexOf(st)
            val pv = if (idx > 0) l.stations[idx - 1] else st
            val nx = if (idx < l.stations.size - 1) l.stations[idx + 1] else st
            val horizSeg = kotlin.math.abs(nx.x - pv.x) >= kotlin.math.abs(nx.y - pv.y)

            if (st.g < 0) {
                if (st.name == INTERCITY) {
                    // 苏州 11 ↔ 上海 11：竖排跨城胶囊
                    list.add(
                        Marker(
                            "SH_" + st.id, st.name, st.x, st.y,
                            c, 0xFF7A1230.toInt(),
                            listOf("11", "沪11"), listOf(c, 0xFF7A1230.toInt()),
                            "intercity", false, 0f, 1f, 52f, 0f, -1f
                        )
                    )
                } else {
                    list.add(
                        Marker(
                            st.id, st.name, st.x, st.y, c, c,
                            listOf(l.code), listOf(c),
                            "plain", horizSeg, 0f, -1f, 0f, 0f, -1f
                        )
                    )
                }
            }
        }
    }
    // 换乘组
    data.groups.forEachIndexed { i, g ->
        val c1 = if (g.colors.isNotEmpty()) colorOf(g.colors[0]) else 0xFF3AA9F5.toInt()
        val c2 = if (g.colors.size > 1) colorOf(g.colors[1]) else c1
        val shape = when {
            g.name == INTERCITY -> "intercity"
            g.name in FORCE_CIRCLE -> "circle"
            g.name in FORCE_CAPSULE -> "capsule"
            g.multi -> "multi"
            else -> g.shape
        }
        list.add(
            Marker(
                "G$i", g.name, g.x, g.y, c1, c2,
                g.codes, g.colors.map { colorOf(it) },
                shape, true, g.ax, g.ay,
                g.len.coerceIn(30f, 46f), 0f, -1f
            )
        )
    }

    // 标签方向（避线避站）
    val dirs = arrayOf(
        floatArrayOf(0f, -1f), floatArrayOf(0f, 1f),
        floatArrayOf(-1f, 0f), floatArrayOf(1f, 0f),
        floatArrayOf(-0.7071f, -0.7071f), floatArrayOf(0.7071f, -0.7071f),
        floatArrayOf(-0.7071f, 0.7071f), floatArrayOf(0.7071f, 0.7071f)
    )

    fun distToSeg(px: Float, py: Float, s: FloatArray): Float {
        val x1 = s[0]; val y1 = s[1]; val x2 = s[2]; val y2 = s[3]
        val vx = x2 - x1; val vy = y2 - y1
        val wx = px - x1; val wy = py - y1
        val len2 = vx * vx + vy * vy
        val t = if (len2 < 0.0001f) 0f else ((wx * vx + wy * vy) / len2).coerceIn(0f, 1f)
        return hypot(px - (x1 + vx * t), py - (y1 + vy * t))
    }

    return list.map { m ->
        if (m.name == INTERCITY) {
            val left = data.city == "苏州"
            return@map m.copy(dx = if (left) -1f else 1f, dy = 0f)
        }
        if (m.name in LABEL_LEFT) return@map m.copy(dx = -1f, dy = 0f)
        if (m.name in LABEL_RIGHT) return@map m.copy(dx = 1f, dy = 0f)
        if (m.name in LABEL_UP) return@map m.copy(dx = 0f, dy = -1f)
        var bestDx = 0f
        var bestDy = -1f
        var best = Float.MAX_VALUE
        // 官方规则：横向线路 → 只在上下里选；竖向线路 → 只在左右里选
        val cand = if (m.horiz) arrayOf(
            floatArrayOf(0f, -1f), floatArrayOf(0f, 1f)
        ) else arrayOf(
            floatArrayOf(-1f, 0f), floatArrayOf(1f, 0f)
        )
        cand.forEachIndexed { idx, d ->
            val ox = m.x + d[0] * 95f
            val oy = m.y + d[1] * 95f
            var score = idx * 1.5f
            var minSeg = Float.MAX_VALUE
            segs.forEach { s -> val dd = distToSeg(ox, oy, s); if (dd < minSeg) minSeg = dd }
            if (minSeg < 60f) score += (60f - minSeg) * 3f
            var minSt = Float.MAX_VALUE
            list.forEach { q ->
                if (q.key != m.key) {
                    val dd = hypot(q.x - ox, q.y - oy)
                    if (dd < minSt) minSt = dd
                }
            }
            if (minSt < 60f) score += (60f - minSt) * 2f
            if (score < best) { best = score; bestDx = d[0]; bestDy = d[1] }
        }
        m.copy(dx = bestDx, dy = bestDy)
    }
}

/** 全局磨砂上下文：页面根节点提供，子组件读取 */
internal val LocalHaze = androidx.compose.runtime.staticCompositionLocalOf<HazeState?> { null }

/** 面板级磨砂修饰符（自动读 LocalHaze） */
@Composable
internal fun Modifier.glassPanel(corner: Dp = 18.dp): Modifier {
    val h = LocalHaze.current
    return if (h != null) glassSurface(h, corner)
    else this
        .clip(RoundedCornerShape(corner))
        .background(Palette.panel.copy(alpha = 0.72f), RoundedCornerShape(corner))
        .border(1.dp, Palette.outline.copy(alpha = 0.18f), RoundedCornerShape(corner))
}

/** 角色剪影背景（低透明度 + 单色） */
@Composable
internal fun MascotBackdrop(haze: HazeState, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp = remember {
        runCatching {
            ctx.assets.open("backdrop_mascot.png").use {
                android.graphics.BitmapFactory.decodeStream(it).asImageBitmap()
            }
        }.getOrNull()
    }
    Box(modifier.hazeSource(haze), contentAlignment = Alignment.BottomCenter) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.fillMaxHeight(0.72f).fillMaxWidth(),
                contentScale = ContentScale.Fit,
                alpha = 0.10f,
                colorFilter = ColorFilter.tint(Color(0xFF9FC4E8))
            )
        }
    }
}

/** 背景线网剪影（很淡），供各页做毛玻璃底衬 */
@Composable
internal fun GlassBackdrop(data: MetroData, haze: HazeState, modifier: Modifier = Modifier) {
    Canvas(modifier.hazeSource(haze)) {
        val f = frameOf(data, size.width, size.height)
        val w = 2.4.dp.toPx()
        data.lines.forEach { l ->
            if (l.stations.size < 2) return@forEach
            val p = androidx.compose.ui.graphics.Path()
            l.stations.forEachIndexed { i, s ->
                val x = f.baseX + s.x * f.fit
                val y = f.baseY + s.y * f.fit
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(
                p,
                Color(colorOf(l.color)).copy(alpha = 0.085f),
                style = Stroke(width = w, cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round)
            )
        }
    }
}

/** 页面玻璃容器：淡线网底 + 磨砂卡片 */
@Composable
internal fun GlassPage(
    data: MetroData?,
    mascot: Boolean = false,
    content: @Composable (HazeState) -> Unit
) {
    val haze = remember { HazeState() }
    Box(Modifier.fillMaxSize().background(Palette.bg)) {
        if (mascot) MascotBackdrop(haze, Modifier.fillMaxSize())
        else if (data != null) GlassBackdrop(data, haze, Modifier.fillMaxSize())
        androidx.compose.runtime.CompositionLocalProvider(LocalHaze provides haze) { content(haze) }
    }
}

/** 磨砂面板修饰符 */
internal fun Modifier.glassSurface(haze: HazeState, corner: Dp = 18.dp): Modifier {
    val shape = RoundedCornerShape(corner)
    return this
        .clip(shape)
        .hazeEffect(haze) {
            blurRadius = 24.dp
            backgroundColor = Palette.panel.copy(alpha = 0.46f)
            noiseFactor = 0.06f
        }
        .border(1.dp, Palette.outline.copy(alpha = 0.18f), shape)
}

/** 磨砂胶囊：有 haze 时真模糊，无 haze 时半透明 + 描边 */
@Composable
private fun GlassChip(
    haze: HazeState?,
    modifier: Modifier = Modifier,
    corner: androidx.compose.ui.unit.Dp = 10.dp,
    content: @Composable () -> Unit
) {
    val shaped = RoundedCornerShape(corner)
    val base = modifier
        .clip(shaped)
        .then(
            if (haze != null) Modifier.hazeEffect(haze) {
                blurRadius = 20.dp
                backgroundColor = Palette.panel.copy(alpha = 0.38f)
                noiseFactor = 0.05f
            } else Modifier.background(Palette.panel.copy(alpha = 0.72f), shaped)
        )
        .border(1.dp, Palette.outline.copy(alpha = 0.20f), shaped)
    Box(base) { content() }
}

@Composable
fun CitySwitch(city: String, haze: HazeState? = null, onCity: (String) -> Unit) {
    GlassChip(haze, Modifier, corner = 10.dp) {
    Row(
        Modifier.padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf("苏州", "上海").forEach { name ->
            val on = city == name
            Box(
                Modifier
                    .background(if (on) Accent else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { onCity(name) }
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    name,
                    fontSize = 10.sp,
                    color = if (on) Color.White else Palette.textSub,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
    }
}

@Composable
private fun MapScreen(
    data: MetroData,
    store: RecordStore,
    refresh: Int,
    legendOpen: Boolean,
    city: String,
    onCity: (String) -> Unit,
    filterLine: String?,
    onFilter: (String?) -> Unit,
    onPick: (Marker?) -> Unit,
    haze: HazeState,
    onChanged: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var picked by remember { mutableStateOf<Marker?>(null) }
    androidx.compose.runtime.LaunchedEffect(picked) { onPick(picked) }
    var vp by remember { mutableStateOf(IntSize.Zero) }

    val transformState = rememberTransformableState { zoom, pan, _ ->
        val ns = (scale * zoom).coerceIn(1f, 16f)
        scale = ns
        offset = clampOffset(data, offset + pan, ns, vp.width.toFloat(), vp.height.toFloat())
    }

    val markers = remember(data) { buildMarkers(data) }
    // 同一段（相邻两站）被哪些线路共用 —— 用于平行偏移
    val segLines = remember(data) {
        val m = HashMap<String, MutableList<String>>()
        data.lines.forEach { l ->
            val st = l.stations
            for (i in 0 until st.size - 1) {
                val a = st[i].id; val b = st[i + 1].id
                val key = if (a < b) "$a|$b" else "$b|$a"
                val list = m.getOrPut(key) { ArrayList() }
                if (list.none { it == l.code }) list.add(l.code)
            }
        }
        m.mapValues { (_, v) -> v.sortedWith(compareBy({ it.length }, { it })) }
    }
    val visited = remember(refresh) { store.totalVisited() }
    val density = LocalDensity.current
    val tm = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(fontSize = 10.sp, color = Palette.label, fontWeight = FontWeight.Medium)
    }

    Box(Modifier.fillMaxSize().background(Bg).onSizeChanged { vp = it }) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .transformable(transformState)
                .pointerInput(data, scale, offset) {
                    detectTapGestures(
                        onTap = { pos ->
                            picked = hitTest(
                                markers, data, pos, size.width.toFloat(), size.height.toFloat(),
                                scale, offset, density
                            )
                        },
                        onDoubleTap = { pos ->
                            val nextScale = when {
                                scale < 1.5f -> 2.6f
                                scale < 3.5f -> 6.5f
                                scale < 8f -> 11f
                                scale < 13f -> 16f
                                else -> 1f
                            }
                            if (nextScale == 1f) {
                                scale = 1f; offset = Offset.Zero
                            } else {
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val f = frameOf(data, w, h)
                                val d = toData(data, pos, w, h, scale, offset)
                                val base = Offset(f.baseX + d.x * f.fit, f.baseY + d.y * f.fit)
                                val c = Offset(w / 2f, h / 2f)
                                val scr = Offset(
                                    (base.x - c.x) * scale + c.x + offset.x,
                                    (base.y - c.y) * scale + c.y + offset.y
                                )
                                val target = nextScale
                                scale = target
                                offset = clampOffset(
                                    data,
                                    Offset(
                                        scr.x - ((base.x - c.x) * target + c.x),
                                        scr.y - ((base.y - c.y) * target + c.y)
                                    ),
                                    target, w, h
                                )
                            }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            val f = frameOf(data, w, h)
            // 屏幕尺寸恒定：任何缩放倍率下标记大小不变
            fun rad(baseDp: Float) = baseDp.dp.toPx() / scale

            withTransform({
                translate(offset.x, offset.y)
                scale(scale, scale, Offset(w / 2f, h / 2f))
            }) {
                // 线路
                data.lines.forEach { line ->
                    if (line.stations.size < 2) return@forEach
                    val on = filterLine == null || filterLine == line.code
                    val col = if (on) Color(colorOf(line.color)) else Color(0xFF3A3F45)
                    val sw = rad(if (on) 4.2f else 2.6f)
                    val st = line.stations
                    val segCount = if (line.ring && st.size > 2) st.size else st.size - 1
                    for (i in 0 until segCount) {
                        val a = st[i]; val b = st[(i + 1) % st.size]
                        val key = if (a.id < b.id) "${a.id}|${b.id}" else "${b.id}|${a.id}"
                        val grp = segLines[key] ?: listOf(line.code)
                        val idx = grp.indexOf(line.code).let { if (it < 0) 0 else it }
                        // 两线共线 → 双色带（各占一半宽度）；三线以上 → 平行错开
                        val twoTone = grp.size == 2
                        val segW = if (twoTone) sw / 2f else sw
                        val gapPx = 6.6.dp.toPx()
                        val offPx = when {
                            twoTone -> (if (idx == 0) -1f else 1f) * (sw / 4f)
                            grp.size >= 3 -> (idx - (grp.size - 1) / 2f) * gapPx / scale
                            else -> 0f
                        }
                        // 方向归一：按坐标排序（x 优先，其次 y），
                        // 让相邻线段的法线方向保持连续，双色带不会在拐点处翻转
                        val (pa, pb) = when {
                            a.x < b.x -> a to b
                            a.x > b.x -> b to a
                            a.y <= b.y -> a to b
                            else -> b to a
                        }
                        val x1 = f.baseX + pa.x * f.fit; val y1 = f.baseY + pa.y * f.fit
                        val x2 = f.baseX + pb.x * f.fit; val y2 = f.baseY + pb.y * f.fit
                        val ddx = x2 - x1; val ddy = y2 - y1
                        val ln = hypot(ddx, ddy).coerceAtLeast(0.0001f)
                        val nx = -ddy / ln; val ny = ddx / ln
                        drawLine(
                            col,
                            Offset(x1 + nx * offPx, y1 + ny * offPx),
                            Offset(x2 + nx * offPx, y2 + ny * offPx),
                            strokeWidth = segW,
                            cap = androidx.compose.ui.graphics.StrokeCap.Butt
                        )
                    }
                }

                // 标记
                markers.forEach { m ->
                    val c = Offset(f.baseX + m.x * f.fit, f.baseY + m.y * f.fit)
                    // 支线分叉站：这里只跳过，标识在屏幕空间统一画
                    if (BRANCH_JUNCTION.containsKey(m.name)) return@forEach
                    val dim = filterLine != null && m.codes.none { it == filterLine }
                    if (dim) {
                        drawCircle(Color(0xFF3A3F45), rad(1.5f), c)
                        return@forEach
                    }
                    val done = store.isVisited(m.key)
                    when {
                        // 已打卡：胶囊形状保持胶囊（只是加白圈高亮），其它保持圆
                        done && (m.shape == "capsule" || m.shape == "intercity") -> {
                            val th = rad(3.2f)
                            val hl = maxOf((m.len / 2f) * f.fit, 2.2f * th)
                            val angle = Math.toDegrees(
                                kotlin.math.atan2(m.ay.toDouble(), m.ax.toDouble())
                            ).toFloat()
                            withTransform({ rotate(angle, c) }) {
                                val cap = Path().apply {
                                    addRoundRect(
                                        androidx.compose.ui.geometry.RoundRect(
                                            c.x - hl, c.y - th, c.x + hl, c.y + th, th, th
                                        )
                                    )
                                }
                                drawPath(cap, Palette.dotFill)
                                drawPath(cap, Color.White, style = Stroke(width = rad(1.6f)))
                                drawPath(cap, Palette.outline, style = Stroke(width = rad(0.5f)))
                                val dotR = th * 0.46f
                                val off = maxOf(0f, hl - th * 0.85f)
                                drawCircle(Color(m.color), dotR, Offset(c.x - off, c.y))
                                drawCircle(Color(m.color2), dotR, Offset(c.x + off, c.y))
                            }
                        }
                        done -> {
                            drawCircle(Palette.bg, radius = rad(3.8f), center = c)
                            drawCircle(Color(m.color), radius = rad(3.1f), center = c)
                            drawCircle(Color.White, radius = rad(3.1f), center = c,
                                style = Stroke(width = rad(0.9f)))
                        }
                        m.shape == "plain" -> {
                            drawCircle(Color(m.color), radius = rad(2.4f), center = c)
                            drawCircle(Palette.dotFill, radius = rad(1.2f), center = c)
                            drawCircle(Palette.outline, radius = rad(1.2f), center = c,
                                style = Stroke(width = rad(0.4f)))
                        }
                        m.shape == "circle" || m.shape == "multi" -> {
                            val r = rad(3.2f)
                            if (m.shape == "multi") {
                                drawCircle(Palette.dotFill, radius = r, center = c)
                                drawCircle(Palette.outline, radius = r, center = c,
                                    style = Stroke(width = rad(0.7f)))
                            } else {
                                // 斜向 45° 两半
                                drawArcSector(Color(m.color), c, r, r, 45f, 180f)
                                drawArcSector(Color(m.color2), c, r, r, 225f, 180f)
                                drawCircle(Palette.outline, radius = r, center = c,
                                    style = Stroke(width = rad(0.42f)))
                            }
                        }
                        else -> {
                            // 胶囊：白底 + 深灰描边 + 两端各一颗线路色圆点（图一风格）
                            val th = rad(3.2f)
                            // 长度按两线间距，但至少 2.2 倍厚度，否则视觉上是圆点
                            val hl = maxOf((m.len / 2f) * f.fit, 2.2f * th)
                            val angle = Math.toDegrees(
                                kotlin.math.atan2(m.ay.toDouble(), m.ax.toDouble())
                            ).toFloat()
                            val intercity = m.shape == "intercity"
                            withTransform({ rotate(angle, c) }) {
                                val capsule = Path().apply {
                                    addRoundRect(
                                        androidx.compose.ui.geometry.RoundRect(
                                            c.x - hl, c.y - th, c.x + hl, c.y + th, th, th
                                        )
                                    )
                                }
                                if (false) {
                                } else {
                                    // 官方样式：白底 + 灰描边 + 两颗线路色圆点
                                    drawPath(capsule, Color.White)
                                    drawPath(capsule, Palette.outline, style = Stroke(width = rad(0.55f)))
                                    val dotR = th * 0.46f
                                    val off = max(0f, hl - th * 0.85f)
                                    drawCircle(Color(m.color), dotR, Offset(c.x - off, c.y))
                                    drawCircle(Color(m.color2), dotR, Offset(c.x + off, c.y))
                                }
                            }
                        }
                    }
                }
            }

            // 跨城换乘标注：按当前城市决定指向哪一边
            markers.firstOrNull { it.shape == "intercity" }?.let { m ->
                val sp = toScreen(m.x, m.y, f, w, h, scale, offset)
                val isSzMap = data.city == "苏州"
                val text = if (isSzMap) "上海地铁11号线" else "苏州11号线"
                val col = if (isSzMap) Color(0xFF7A1230) else Color(0xFFB07A45)

                val th2 = rad(3.2f)
                val hl2 = maxOf((m.len / 2f) * f.fit, 2.2f * th2)
                val off2 = maxOf(0f, hl2 - th2 * 0.85f)
                val ang = Math.toRadians(
                    Math.toDegrees(kotlin.math.atan2(m.ay.toDouble(), m.ax.toDouble()))
                )
                // 十字两端：+off 与 -off，取"指向对方城市"的那一端
                val sign = if (isSzMap) 1f else -1f
                val dotX = sp.x + (sign * off2 * kotlin.math.cos(ang)).toFloat()
                val dotY = sp.y + (sign * off2 * kotlin.math.sin(ang)).toFloat()

                val lay = tm.measure(
                    AnnotatedString(text),
                    TextStyle(fontSize = 9.sp, color = col, fontWeight = FontWeight.Medium)
                )
                val gapY = 14.dp.toPx()
                val lineEndY = dotY + gapY
                drawLine(col, Offset(dotX, dotY), Offset(dotX, lineEndY), 2.dp.toPx())
                if (isSzMap) {
                    val lx1 = dotX + 14.dp.toPx()
                    drawLine(col, Offset(dotX, lineEndY), Offset(lx1, lineEndY), 2.dp.toPx())
                    val tx = (lx1 + 4.dp.toPx()).coerceAtMost(w - lay.size.width - 2.dp.toPx())
                    drawText(textLayoutResult = lay, topLeft = Offset(tx, lineEndY - lay.size.height / 2f))
                } else {
                    val lx1 = dotX - 14.dp.toPx()
                    drawLine(col, Offset(dotX, lineEndY), Offset(lx1, lineEndY), 2.dp.toPx())
                    val tx = (lx1 - 4.dp.toPx() - lay.size.width).coerceAtLeast(2.dp.toPx())
                    drawText(textLayoutResult = lay, topLeft = Offset(tx, lineEndY - lay.size.height / 2f))
                }
            }

            // 首末站线路徽标
            val badgeRects = ArrayList<androidx.compose.ui.geometry.Rect>(48)
            data.lines.forEach { line ->
                if (line.stations.size < 2) return@forEach
                if (line.line.contains("支线")) return@forEach
                if (filterLine != null && filterLine != line.code) return@forEach
                val first = line.stations.first()
                val last = line.stations.last()
                val col = Color(colorOf(line.color))
                val pairs = listOf(
                    Triple(first, first.x - line.stations[1].x, first.y - line.stations[1].y),
                    Triple(last, last.x - line.stations[line.stations.size - 2].x,
                        last.y - line.stations[line.stations.size - 2].y)
                )
                pairs.forEach { (st, vx0, vy0) ->
                    if (st.name == INTERCITY) return@forEach
                    val vlen = hypot(vx0, vy0)
                    if (vlen < 0.01f) return@forEach
                    val ux = vx0 / vlen
                    val uy = vy0 / vlen
                    val sp = toScreen(st.x, st.y, f, w, h, scale, offset)
                    val gap = 30.dp.toPx()
                    val bw = 13.dp.toPx() + 5.dp.toPx() * line.code.length
                    val bh = 15.dp.toPx()
                    val bx = (sp.x + ux * gap - bw / 2f).coerceIn(4.dp.toPx(), w - bw - 4.dp.toPx())
                    val by = (sp.y + uy * gap - bh / 2f).coerceIn(4.dp.toPx(), h - bh - 4.dp.toPx())
                    drawRoundRect(
                        color = col,
                        topLeft = Offset(bx, by),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(bh / 2f, bh / 2f)
                    )
                    badgeRects.add(
                        androidx.compose.ui.geometry.Rect(bx, by, bx + bw, by + bh)
                    )
                    val lay = tm.measure(
                        AnnotatedString(line.code),
                        TextStyle(fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    )
                    drawText(
                        textLayoutResult = lay,
                        topLeft = Offset(bx + (bw - lay.size.width) / 2f, by + (bh - lay.size.height) / 2f)
                    )
                }
            }

            // 支线分叉点：屏幕空间画「支」圆标（大小恒定）
            markers.forEach { m ->
                val jCode = BRANCH_JUNCTION[m.name] ?: return@forEach
                if (filterLine != null && filterLine != jCode) return@forEach
                val sp = toScreen(m.x, m.y, f, w, h, scale, offset)
                if (sp.x < -40f || sp.x > w + 40f || sp.y < -40f || sp.y > h + 40f) return@forEach
                val jcol = Color(colorOf(data.lines.firstOrNull { it.code == jCode }?.color ?: "#888888"))
                val r = 6.5.dp.toPx()
                drawCircle(jcol, r, sp)
                drawCircle(Color.White, r, sp, style = Stroke(width = 1.dp.toPx()))
                val tl = tm.measure(
                    AnnotatedString("支"),
                    TextStyle(fontSize = 7.sp, color = Color.White, fontWeight = FontWeight.Bold)
                )
                drawText(
                    textLayoutResult = tl,
                    topLeft = Offset(sp.x - tl.size.width / 2f, sp.y - tl.size.height / 2f)
                )
            }

            // 站名（屏幕坐标，字号恒定）
            val gapPx = 10.dp.toPx()
            val placed = ArrayList<androidx.compose.ui.geometry.Rect>(128)
            placed.addAll(badgeRects)
            markers
                .sortedByDescending { it.shape != "plain" }
                .forEach { m ->
                if (scale < 1.5f && m.name != INTERCITY) return@forEach
                val sp = toScreen(m.x, m.y, f, w, h, scale, offset)
                if (sp.x < -100f || sp.x > w + 100f || sp.y < -70f || sp.y > h + 70f) return@forEach

                val parts = m.name.replace("/", "\n").split("\n")
                val layouts = parts.map { tm.measure(AnnotatedString(it), labelStyle) }
                val tw = layouts.maxOf { it.size.width }.toFloat()
                val th = layouts.sumOf { it.size.height }.toFloat()

                val dx = m.dx * (gapPx + tw / 2f)
                val dy = m.dy * (gapPx + th / 2f)
                val rect = androidx.compose.ui.geometry.Rect(
                    sp.x + dx - tw / 2f - 2f, sp.y + dy - th / 2f - 2f,
                    sp.x + dx + tw / 2f + 2f, sp.y + dy + th / 2f + 2f
                )
                if (placed.any { it.overlaps(rect) }) return@forEach
                placed.add(rect)
                var y = sp.y + dy - th / 2f
                layouts.forEach { lay ->
                    val x = sp.x + dx - lay.size.width / 2f
                    drawText(textLayoutResult = lay, topLeft = Offset(x, y))
                    y += lay.size.height
                }

                if (hypot(dx, dy) > gapPx + 34f) {
                    drawLine(
                        Color(0xFF44515F),
                        Offset(sp.x + m.dx * gapPx * 0.9f, sp.y + m.dy * gapPx * 0.9f),
                        Offset(sp.x + m.dx * (gapPx + tw / 2f) * 0.96f,
                            sp.y + m.dy * (gapPx + th / 2f) * 0.96f),
                        1.1f
                    )
                }
            }
        }

        // 顶部信息条
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Bg, Bg, Bg.copy(alpha = 0.92f), Bg.copy(alpha = 0f))))
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 34.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("线路图", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Spacer(Modifier.width(8.dp))
                    CitySwitch(city, haze, onCity)
                }
                Text("双指缩放 · 双击放大 · 点站点打卡", fontSize = 10.sp, color = TextSub)
            }
            GlassChip(haze, Modifier, corner = 9.dp) {
                Text(
                    "已打卡 $visited", fontSize = 11.sp, color = Accent,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            GlassChip(haze, Modifier.clickable { scale = 1f; offset = Offset.Zero }, corner = 9.dp) {
                Text(
                    if (scale > 1.05f) "重置 " + "%.1fx".format(scale) else "居中",
                    fontSize = 11.sp, color = TextSub,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // 选中卡片
    }
}


/** 站点详情卡（磨砂材质，可展开首末班） */
@Composable
private fun PickedStationCard(
    m: Marker,
    data: MetroData,
    store: RecordStore,
    haze: HazeState,
    modifier: Modifier = Modifier,
    onChanged: () -> Unit
) {
    val done = store.isVisited(m.key)
    val branchCode = BRANCH_JUNCTION[m.name]
    var expanded by remember(m.name) { mutableStateOf(false) }
    val typeText = when {
        branchCode != null -> "支线换乘站"
        m.shape != "plain" && m.name !in NO_TRANSFER_WORD -> "换乘站"
        else -> "普通站"
    }
    val tt = remember(m.name, data) {
        val sid = data.lines.asSequence()
            .flatMap { it.stations.asSequence() }
            .firstOrNull { it.name.replace("/", "") == m.name }?.id
        if (sid == null) emptyList() else data.timetable[sid] ?: emptyList()
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .hazeEffect(haze) {
                blurRadius = 26.dp
                backgroundColor = Palette.panel.copy(alpha = 0.42f)
                noiseFactor = 0.06f
            }
            .border(1.dp, Palette.outline.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            m.cols.forEachIndexed { i, col ->
                Box(
                    Modifier
                        .background(Color(col), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        m.codes.getOrElse(i) { "" },
                        fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    m.name.replace("/", " / "),
                    fontSize = 16.sp, color = TextMain, fontWeight = FontWeight.Bold
                )
                Text(
                    typeText + (if (done) " · 已打卡 " + fmtTime(store.timestamp(m.key)) else ""),
                    fontSize = 10.sp, color = if (branchCode != null) Accent else TextSub
                )
            }
            Button(
                onClick = { store.toggle(m.key); onChanged() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (done) Color(0xFF2A3B4A) else Accent
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) { Text(if (done) "取消" else "打卡", fontSize = 12.sp) }
        }

        if (tt.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (expanded) "收起首末班" else "首末站 / 首末班",
                    fontSize = 9.sp, color = Accent
                )
                Spacer(Modifier.weight(1f))
                Text(if (expanded) "▴" else "▾", fontSize = 10.sp, color = Accent)
            }
        }

        if (expanded) {
            m.codes.forEachIndexed { idx, code ->
                val line = data.lines.firstOrNull { it.code == code } ?: return@forEachIndexed
                val col = Color(colorOf(line.color))
                val a = line.stations.firstOrNull()?.name ?: ""
                val b = line.stations.lastOrNull()?.name ?: ""
                Text(
                    if (line.ring) "${line.line}　环线（内圈顺时针 / 外圈逆时针）"
                    else "${line.line}　$a ↔ $b",
                    fontSize = 8.5.sp, color = col, fontWeight = FontWeight.Medium
                )
                val isBranch = line.line.contains("支线")
                val branchTerm = if (isBranch) {
                    line.stations.map { it.name }.toSet() - setOfNotNull(BRANCH_JUNCTION[m.name])
                } else emptySet()
                val mainTerm = line.stations.map { it.name }.toSet()
                tt.filter {
                    (it.firstDown.ifBlank { it.firstUp }).isNotBlank() ||
                        (it.lastDown.ifBlank { it.lastUp }).isNotBlank()
                }.filter { r ->
                    val d = r.desc
                    if (isBranch) branchTerm.any { d.isNotBlank() && d.contains(it) }
                    else !data.lines.any { l2 ->
                        l2.code == code + "B" && l2.stations.any { s2 -> d.contains(s2.name) && s2.name !in mainTerm }
                    }
                }.distinctBy { it.desc }.take(4).forEach { r ->
                    val ringTag = if (line.ring) {
                        val names = line.stations.map { it.name }
                        val ci = names.indexOf(m.name)
                        val di = names.indexOfFirst { r.desc.contains(it) }
                        if (ci >= 0 && di >= 0) {
                            val n = names.size
                            val fwd = (di - ci + n) % n
                            if (fwd in 1..(n / 2)) "内圈　" else "外圈　"
                        } else ""
                    } else ""
                    val raw = r.desc
                    // 官方 desc 里自带「全程（内）」「终点：宜山路（外）」这类标记
                    val isInner = raw.contains("（内）") || raw.contains("(内)")
                    val isOuter = raw.contains("（外）") || raw.contains("(外)")
                    val ringTag2 = when {
                        !line.ring -> ""
                        isInner -> "内圈　"
                        isOuter -> "外圈　"
                        else -> ""
                    }
                    val dest = raw
                        .replace("（内）", "").replace("（外）", "")
                        .replace("(内)", "").replace("(外)", "")
                        .replace("终点：", "终点 ")
                        .let { if (it.startsWith("往")) it.removePrefix("往") else it }
                        .substringBefore("往").ifBlank { "—" }
                    Text(
                        "　${ringTag2}$dest　首 ${r.firstDown.ifBlank { r.firstUp }.ifBlank { "--" }}　末 ${r.lastDown.ifBlank { r.lastUp }.ifBlank { "--" }}",
                        fontSize = 7.5.sp, color = TextSub
                    )
                }
            }
        }
    }
}

/** 半色扇形（用于换乘站一半一半的配色）。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawArcSector(
    color: Color, center: Offset, rx: Float, ry: Float, start: Float, sweep: Float
) {
    drawArc(
        color = color,
        startAngle = start,
        sweepAngle = sweep,
        useCenter = true,
        topLeft = Offset(center.x - rx, center.y - ry),
        size = Size(rx * 2f, ry * 2f)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOvalSectorOutline(
    center: Offset, rx: Float, ry: Float
) {
    drawOval(
        color = Color.White,
        topLeft = Offset(center.x - rx, center.y - ry),
        size = Size(rx * 2f, ry * 2f),
        style = Stroke(width = rx * 0.09f)
    )
}

/** 点击最近的标记。 */
private fun hitTest(
    markers: List<Marker>,
    data: MetroData,
    pos: Offset,
    w: Float,
    h: Float,
    scale: Float,
    offset: Offset,
    density: Density
): Marker? {
    val f = frameOf(data, w, h)
    val d = toData(data, pos, w, h, scale, offset)
    var best: Marker? = null
    var bestD = Float.MAX_VALUE
    val threshold = with(density) { 24.dp.toPx() } / (f.fit * scale)
    markers.forEach { m ->
        val dist = hypot(m.x - d.x, m.y - d.y)
        if (dist < bestD) { bestD = dist; best = m }
    }
    return if (bestD <= threshold) best else null
}

// ---------------------------------------------------------------- 统计
@Composable
private fun StatsScreen(lines: List<MetroLine>, store: RecordStore, refresh: Int) {
    val allIds = remember { lines.flatMap { l -> l.stations.map { it.id } } }
    val total = remember(refresh) { store.visitedCount(allIds) }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(12.dp))
        Text("统计", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("苏州地铁 · ${lines.size} 条线路 · ${allIds.size} 站", fontSize = 12.sp, color = TextSub)
        Spacer(Modifier.height(14.dp))

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("总进度", fontSize = 13.sp, color = TextSub)
                Spacer(Modifier.height(6.dp))
                Text("$total / ${allIds.size}", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Spacer(Modifier.height(10.dp))
                val p = if (allIds.isEmpty()) 0f else total.toFloat() / allIds.size
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Accent, trackColor = Color(0xFF22303F)
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("各线路", fontSize = 13.sp, color = TextSub)
        Spacer(Modifier.height(8.dp))

        LazyColumn(Modifier.fillMaxSize()) {
            items(lines) { l ->
                val done = remember(refresh, l.line) { store.visitedCount(l.stations.map { it.id }) }
                val ratio = if (l.stations.isEmpty()) 0f else done.toFloat() / l.stations.size
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(parseColor(l.color), CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(l.line, fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f))
                        Text("$done / ${l.stations.size}", fontSize = 12.sp, color = TextSub)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = parseColor(l.color), trackColor = Color(0xFF1B2431)
                    )
                }
            }
        }
    }
}


// ---------------------------------------------------------------- 卡片
@Composable
private fun CardScreen(lines: List<MetroLine>, store: RecordStore, refresh: Int) {
    val all = remember { lines.flatMap { l -> l.stations.map { it.id } } }
    val done = remember(refresh) { store.visitedCount(all) }
    val pct = if (all.isEmpty()) 0 else done * 100 / all.size

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("我的卡", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("苏州地铁 · 足迹卡", fontSize = 11.sp, color = TextSub)
        Spacer(Modifier.height(16.dp))

        Card(modifier = Modifier.glassPanel(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("已完成站点", fontSize = 12.sp, color = TextSub)
                Spacer(Modifier.height(6.dp))
                Text("$done / ${all.size}", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { pct / 100f },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Accent, trackColor = Palette.hairline
                )
                Spacer(Modifier.height(8.dp))
                Text("完成度 $pct%", fontSize = 11.sp, color = TextSub)
            }
        }

        Spacer(Modifier.height(14.dp))
        Card(modifier = Modifier.glassPanel(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("各线路进度", fontSize = 12.sp, color = TextSub)
                Spacer(Modifier.height(10.dp))
                lines.forEach { l ->
                    val d = remember(refresh, l.line) { store.visitedCount(l.stations.map { it.id }) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).background(parseColor(l.color), CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(l.line, fontSize = 11.sp, color = TextMain, modifier = Modifier.weight(1f))
                        Text("$d/${l.stations.size}", fontSize = 11.sp, color = TextSub)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 票价
private fun distanceKm(a: Station, b: Station): Double {
    val du = kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
    return du / 180.0 * 1.25      // 坐标单位→公里，×1.25 折线路由
}

private fun fareOf(km: Double): Int {
    // 苏州：起步 2 元含 6km，之后每 5km 加 1 元
    if (km <= 6.0) return 2
    return 2 + kotlin.math.ceil((km - 6.0) / 5.0).toInt()
}

@Composable
private fun FareScreen(data: MetroData) {
    val all = remember(data) {
        data.lines.flatMap { l -> l.stations }
            .distinctBy { it.id }
            .sortedBy { it.name }
    }
    var fromIdx by remember { mutableIntStateOf(-1) }
    var toIdx by remember { mutableIntStateOf(-1) }
    val from = all.getOrNull(fromIdx)
    val to = all.getOrNull(toIdx)

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("票价查询", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))

        Card(modifier = Modifier.glassPanel(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("出发站", fontSize = 11.sp, color = TextSub)
                Spacer(Modifier.height(6.dp))
                Text(from?.name ?: "未选择", fontSize = 16.sp, color = TextMain)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(all.size) { i ->
                        val st = all[i]
                        Box(
                            Modifier
                                .background(
                                    if (i == fromIdx) Accent else Palette.chip,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { fromIdx = i }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text(st.name, fontSize = 11.sp, color = if (i == fromIdx) Color.White else TextMain) }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Card(modifier = Modifier.glassPanel(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("到达站", fontSize = 11.sp, color = TextSub)
                Spacer(Modifier.height(6.dp))
                Text(to?.name ?: "未选择", fontSize = 16.sp, color = TextMain)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(all.size) { i ->
                        val st = all[i]
                        Box(
                            Modifier
                                .background(
                                    if (i == toIdx) Accent else Palette.chip,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { toIdx = i }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text(st.name, fontSize = 11.sp, color = if (i == toIdx) Color.White else TextMain) }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(modifier = Modifier.glassPanel(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                if (from != null && to != null && from.id != to.id) {
                    val km = distanceKm(from, to)
                    Text("普通票价", fontSize = 12.sp, color = TextSub)
                    Spacer(Modifier.height(4.dp))
                    Text("¥${fareOf(km)}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Spacer(Modifier.height(6.dp))
                    Text("约 %.1f 公里（按坐标估算）".format(km), fontSize = 11.sp, color = TextSub)
                } else {
                    Text("选择出发站和到达站", fontSize = 13.sp, color = TextSub)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "票价按苏州规则估算：起步 2 元含 6 公里，之后每 5 公里加 1 元。\n实际以车站闸机为准。",
            fontSize = 10.sp, color = TextSub
        )
    }
}

// ---------------------------------------------------------------- 二维码
@Composable
private fun QrScreen(store: RecordStore, refresh: Int) {
    val done = remember(refresh) { store.totalVisited() }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("二维码", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("用于线下分享你的打卡成果", fontSize = 11.sp, color = TextSub)
        Spacer(Modifier.height(20.dp))

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(220.dp)
                    .background(Palette.dotFill, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("二维码占位", fontSize = 12.sp, color = Color(0xFF6B7683))
                    Spacer(Modifier.height(6.dp))
                    Text("已打卡 $done 站", fontSize = 14.sp, color = Color(0xFF1F2833), fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "真正的二维码需要后端生成分享链接，目前先占位。\n下一步可以做成「扫码查看打卡地图快照」。",
            fontSize = 10.sp, color = TextSub
        )
    }
}

// ---------------------------------------------------------------- 设置
@Composable
private fun AccountScreen(
    store: RecordStore,
    lines: List<MetroLine>,
    cfg: AppCfg,
    refresh: Int,
    light: Boolean,
    onTheme: (Boolean) -> Unit,
    onChanged: () -> Unit
) {
    var showCheckIn by remember { mutableStateOf(false) }
    var showWallet by remember { mutableStateOf(false) }
    var walletCard by remember { mutableStateOf<CardStore.BoundCard?>(null) }
    var clearTick by remember { mutableStateOf(0) }
    val wctx = androidx.compose.ui.platform.LocalContext.current
    val wStore = remember { CardStore(wctx) }
    var wTick by remember { mutableStateOf(0) }

    if (showCheckIn) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().clickable { showCheckIn = false }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("‹ 返回", fontSize = 14.sp, color = Accent)
                Spacer(Modifier.width(10.dp))
                Text("打卡", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
            }
            CheckInScreen(lines, store, refresh + clearTick, onChanged)
        }
        return
    }

    if (showWallet) {
        val cards = remember(wTick) { wStore.list() }
        val sel = walletCard
        if (sel != null) {
            CardDetailScreen(
                card = sel,
                onBack = { walletCard = null },
                onRemove = { wStore.remove(sel.uid); walletCard = null; wTick++ }
            )
        } else {
            CardWalletScreen(
                ctx = wctx,
                cards = cards,
                onBack = { showWallet = false },
                onOpen = { walletCard = it }
            )
        }
        return
    }

    AccountPage(
        store = store,
        cfg = cfg,
        refresh = refresh + clearTick,
        light = light,
        onTheme = onTheme,
        onOpenCheckIn = { showCheckIn = true },
        onOpenWallet = { showWallet = true },
        onClearRecords = { store.clear(); clearTick++; onChanged() },
        onChanged = onChanged
    )
}

/** 底栏图标：官方 Material 矢量图 */
@Composable
private fun NavIcon(index: Int, tint: Color) {
    val res = when (index) {
        0 -> R.drawable.ic_card
        1 -> R.drawable.ic_map
        2 -> R.drawable.ic_fare
        3 -> R.drawable.ic_qr
        else -> R.drawable.ic_user
    }
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(res),
        contentDescription = null,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
        modifier = Modifier.size(22.dp)
    )
}

@Composable
private fun Center(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = TextSub)
    }
}

private fun parseColor(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrElse { Accent }

internal fun fmtTime(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))
}
