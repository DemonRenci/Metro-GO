package top.renci.metrofp

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CardScreenV2(data: MetroData, store: RecordStore, refresh: Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cardStore = remember { CardStore(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    val cards = remember(tick) { cardStore.list() }
    val scanned = MainActivity.scanned.value

    val all = remember(data) { data.lines.flatMap { l -> l.stations.map { it.id } } }
    val done = remember(refresh) { store.visitedCount(all) }
    var scanning by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // 结果阶段：0 待机 1 成功 2 非交通卡 3 失败
    var phase by remember { mutableStateOf(0) }
    var refreshUid by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf("") }

    // 超时未读到卡 → 失败
    androidx.compose.runtime.LaunchedEffect(scanning) {
        if (scanning) {
            failed = false
            kotlinx.coroutines.delay(15_000)
            if (scanning && scanned == null) {
                scanning = false
                MainActivity.scanArmed.value = false
                failed = true
                phase = 3
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(scanned) {
        val s = scanned
        if (s != null) {
            val isTransit = s.tech.contains("IsoDep") ||
                s.kind.contains("交通联合") || s.kind.contains("PBOC") ||
                s.kind.contains("八达通") || s.balanceFen >= 0
            phase = if (isTransit) 1 else 2
        }
    }

    androidx.compose.runtime.LaunchedEffect(MainActivity.diagText.value) {
        if (MainActivity.diagText.value != null) hint = ""
    }

    // 扫到卡后停止动画；若在等刷新余额，则写回该卡
    androidx.compose.runtime.LaunchedEffect(scanned) {
        val s = scanned
        if (s != null) {
            scanning = false
            val ru = refreshUid
            if (ru != null && ru == s.uid && s.balanceFen >= 0) {
                cards.firstOrNull { it.uid == ru }?.let { old ->
                    cardStore.update(
                        old.copy(
                            balance = s.balanceFen.coerceAtLeast(0),
                            fullNumber = s.fullNumber.ifBlank { old.fullNumber },
                            validUntil = s.validUntil.ifBlank { old.validUntil },
                            currency = CityMap.currencyOf(
                                ctx,
                                s.fullNumber.ifBlank { s.digits }
                            ),
                            lastRead = System.currentTimeMillis(),
                            tradeInfo = s.tradeInfo.ifBlank { old.tradeInfo }
                        )
                    )
                }
                tick++
                refreshUid = null
                hint = "余额已刷新"
            }
        }
    }

    GlassPage(data) { haze ->


    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 110.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Text("我的卡", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
            Text("城铁GO · 交通卡包", fontSize = 11.sp, color = Palette.textSub)
        }

        // 首页式引导
        item {
            Card(
                modifier = Modifier.glassPanel(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ScanArt(phase = if (scanning) 0 else phase, scanning = scanning, accent = Palette.accent)

                    Spacer(Modifier.height(16.dp))
                    Text(
                        when {
                            scanning -> "正在等待贴卡…"
                            phase == 1 -> "读取成功"
                            phase == 2 -> "这不是交通卡"
                            phase == 3 -> "没读到卡"
                            else -> "贴卡，绑定你的交通卡"
                        },
                        fontSize = 19.sp, fontWeight = FontWeight.Bold,
                        color = when (phase) {
                            1 -> if (!scanning) Color(0xFF2EA043) else Palette.textMain
                            2 -> if (!scanning) Color(0xFFE0A030) else Palette.textMain
                            3 -> if (!scanning) Color(0xFFE05252) else Palette.textMain
                            else -> Palette.textMain
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            scanning -> "把卡片贴在手机背面 NFC 区域，保持 2 秒"
                            phase == 1 -> (scanned?.kind ?: "") + "　余额 " + (scanned?.let { money(it.balanceFen.coerceAtLeast(0), it.currency) } ?: "")
                            phase == 2 -> "读到的是 " + (scanned?.kind ?: "非交通类卡片") + "，没有交通应用"
                            phase == 3 -> "请把卡片贴紧手机背面再试一次"
                            else -> "支持交通联合、城市一卡通\n以及部分 FeliCa 卡片"
                        },
                        fontSize = 12.sp, color = Palette.textSub,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))

                    if (scanning) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                scanning = false
                                phase = 0
                                failed = false
                                MainActivity.scanArmed.value = false
                                hint = "已取消"
                            },
                            modifier = Modifier.fillMaxWidth(0.78f).height(46.dp),
                            shape = RoundedCornerShape(23.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Palette.textSub.copy(alpha = 0.5f))
                        ) {
                            Text("取消扫卡", fontSize = 14.sp, color = Palette.textSub)
                        }
                    } else {
                        androidx.compose.material3.Button(
                            onClick = {
                                MainActivity.scanned.value = null
                                MainActivity.diagText.value = null
                                hint = ""
                                failed = false
                                phase = 0
                                scanning = true
                                MainActivity.scanArmed.value = true
                            },
                            modifier = Modifier.fillMaxWidth(0.78f).height(46.dp),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Palette.accent),
                            shape = RoundedCornerShape(23.dp)
                        ) {
                            Text(
                                if (phase == 0) "开始扫卡" else "重新扫卡",
                                fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        "读不到交易记录？点这里诊断卡的 AID 与文件",
                        fontSize = 9.sp, color = Palette.textSub,
                        modifier = Modifier.clickable {
                            MainActivity.diagRequested.value = true
                            MainActivity.diagText.value = null
                            hint = "请贴卡，正在诊断…"
                        }
                    )
                    if (hint.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(hint, fontSize = 10.sp, color = Palette.accent)
                    }
                }
            }
        }

        // 读到的卡
        if (scanned != null) {
            item {
                var showDiag by remember { mutableStateOf(false) }
                val existing = cards.firstOrNull { it.uid == scanned.uid }
                var askOverwrite by remember { mutableStateOf(false) }
                val name = scanned.city.ifBlank { scanned.kind }
                val sym = CityMap.symbolOf(scanned.currency)

                Card(
                    modifier = Modifier.glassPanel(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        // 标题 + 类型标签
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("识别结果", fontSize = 13.sp, color = Palette.textSub)
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.background(Palette.accent.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(scanned.kind.take(14), fontSize = 10.sp, color = Palette.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(14.dp))

                        // 卡面 + 名称 + 余额
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CardThumb(Palette.accent)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, fontSize = 16.sp, color = Palette.textMain, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    scanned.uid,
                                    fontSize = 10.sp, color = Palette.textSub,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                )
                            }
                            Text(
                                if (scanned.balanceFen >= 0) "%s%.2f".format(sym, scanned.balanceFen / 100f) else "—",
                                fontSize = 22.sp, color = Palette.textMain, fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.outline.copy(alpha = 0.16f)))
                        Spacer(Modifier.height(12.dp))

                        MetaRow("类型", scanned.kind)
                        if (scanned.city.isNotBlank()) MetaRow("城市", scanned.city)
                        if (scanned.orgCode.isNotBlank()) MetaRow("机构码", scanned.orgCode)
                        MetaRow("技术", scanned.tech)
                        MetaRow("射频", "ATQA ${scanned.atqa} · SAK ${scanned.sak}")

                        if (existing != null) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                Modifier.fillMaxWidth()
                                    .background(Palette.accent.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    "这张卡已绑定过（上次余额 " + money(existing.balance, existing.currency) + "）\n绑定会刷新并覆盖旧数据",
                                    fontSize = 10.sp, color = Palette.accent
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.weight(1f).height(44.dp)
                                    .background(Palette.accent, RoundedCornerShape(22.dp))
                                    .clickable {
                                        cardStore.upsert(
                                            CardStore.BoundCard(
                                                uid = scanned.uid,
                                                kind = scanned.kind,
                                                nickname = when {
                                                    scanned.kind.contains("八达通") -> "八达通"
                                                    scanned.city.isNotBlank() -> scanned.city.substringBefore(" · ")
                                                    else -> "我的卡"
                                                },
                                                balance = scanned.balanceFen.coerceAtLeast(0),
                                                city = scanned.city.ifBlank { "归属地待确认" },
                                                currency = CityMap.currencyOf(
                                                    ctx,
                                                    scanned.fullNumber.ifBlank { scanned.digits }
                                                ),
                                                fullNumber = scanned.fullNumber,
                                                validUntil = scanned.validUntil,
                                                lastRead = System.currentTimeMillis(),
                                                tradeInfo = scanned.tradeInfo
                                            )
                                        )
                                        tick++
                                        MainActivity.scanned.value = null
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (existing != null) "覆盖刷新" else "绑定这张卡",
                                    fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold
                                )
                            }

                            Box(
                                Modifier.height(44.dp)
                                    .background(Palette.chip, RoundedCornerShape(22.dp))
                                    .clickable { MainActivity.scanned.value = null }
                                    .padding(horizontal = 20.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("忽略", fontSize = 13.sp, color = Palette.textMain) }
                        }

                        if (scanned.diag.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth().clickable { showDiag = !showDiag },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (showDiag) "收起诊断" else "查看诊断", fontSize = 10.sp, color = Palette.accent)
                                Spacer(Modifier.weight(1f))
                                Text(if (showDiag) "▴" else "▾", fontSize = 10.sp, color = Palette.accent)
                            }
                            if (showDiag) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    scanned.diag,
                                    fontSize = 9.sp, color = Palette.textSub,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }

        // 诊断结果
        val dtext = MainActivity.diagText.value
        if (dtext != null) {
            item {
                Card(
                    modifier = Modifier.glassPanel(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("记录诊断", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
                            Spacer(Modifier.weight(1f))
                            Text("关闭", fontSize = 11.sp, color = Palette.accent,
                                modifier = Modifier.clickable { MainActivity.diagText.value = null })
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(dtext, fontSize = 9.sp, color = Palette.textSub,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        }

        // 已绑定卡片（默认折叠）
        if (cards.isNotEmpty()) {
            item {
                var expanded by remember { mutableStateOf(false) }
                Column(
                    Modifier.fillMaxWidth()
                        .background(Palette.panel, RoundedCornerShape(16.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("已绑定卡片", fontSize = 13.sp, color = Palette.textMain, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(6.dp))
                        Text("${cards.size} 张", fontSize = 11.sp, color = Palette.textSub)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "合计 " + money(cards.sumOf { it.balance }, cards.firstOrNull()?.currency ?: "CNY"),
                            fontSize = 11.sp, color = Palette.textSub
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (expanded) "收起 ›" else "展开 ›", fontSize = 11.sp, color = Palette.accent)
                    }
                    if (expanded) {
                        Spacer(Modifier.height(10.dp))
                        cards.forEach { c ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CardThumb(Palette.accent, 40, 26)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    if (c.city.startsWith(c.nickname)) c.city else c.nickname,
                                    fontSize = 12.sp, color = Palette.textMain, modifier = Modifier.weight(1f)
                                )
                                Text(money(c.balance, c.currency), fontSize = 12.sp, color = Palette.textMain)
                            }
                        }
                    }
                }
            }
        }

        if (false) {
            items(cards) { c ->
                Card(
                    modifier = Modifier.glassPanel(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(36.dp)
                                    .background(Palette.accent.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) { Text(c.nickname.take(1), fontSize = 16.sp, color = Palette.accent, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (c.city.startsWith(c.nickname)) c.city
                                    else listOf(c.nickname, c.city).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 14.sp, color = Palette.textMain, fontWeight = FontWeight.Bold
                                )
                                Text(c.uid, fontSize = 10.sp, color = Palette.textSub)
                            }
                            Text(
                                if (c.balance in 0..1_000_000) "¥%.2f".format(c.balance / 100f) else "—",
                                fontSize = 16.sp, color = Palette.textMain, fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(c.kind, fontSize = 10.sp, color = Palette.textSub)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier.background(Palette.chip, RoundedCornerShape(10.dp))
                                    .clickable {
                                        refreshUid = c.uid
                                        hint = "请贴这张卡刷新余额"
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("刷新余额", fontSize = 11.sp, color = Palette.textMain) }
                            Box(
                                Modifier.background(Palette.chip, RoundedCornerShape(10.dp))
                                    .clickable { cardStore.remove(c.uid); tick++ }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("解绑", fontSize = 11.sp, color = Palette.textSub) }
                        }
                    }
                }
            }
        }

        // 打卡进度（保留原有卡片页内容）
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Palette.panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("打卡进度", fontSize = 12.sp, color = Palette.textSub)
                    Spacer(Modifier.height(6.dp))
                    Text("$done / ${all.size}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        data.lines.forEach { l ->
                            Box(Modifier.size(5.dp).background(Color(android.graphics.Color.parseColor(l.color)), CircleShape))
                        }
                    }
                }
            }
        }
    }
}
}

/** 扫卡动画：待机 / 扫描中 / 成功 / 非交通卡 / 失败 */
@Composable
private fun ScanArt(phase: Int, scanning: Boolean, accent: Color) {
    val inf = rememberInfiniteTransition(label = "scan")
    val p by inf.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "p"
    )
    val breath by inf.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )

    // 结果阶段的入场动画
    val pop = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (phase == 0) 0f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.55f, stiffness = 380f
        ),
        label = "pop"
    )
    // 失败抖动
    val shake by inf.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shake"
    )

    Box(Modifier.size(width = 210.dp, height = 140.dp), contentAlignment = Alignment.Center) {
        if (phase == 0) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val phoneW = w * 0.40f
                val phoneH = h * 0.92f
                val phoneX = 0f
                val phoneY = (h - phoneH) / 2f
                val radius = CornerRadius(16.dp.toPx(), 16.dp.toPx())

                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(phoneX, phoneY),
                    size = Size(phoneW, phoneH),
                    cornerRadius = radius,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.06f),
                    topLeft = Offset(phoneX + 5.dp.toPx(), phoneY + 8.dp.toPx()),
                    size = Size(phoneW - 10.dp.toPx(), phoneH - 16.dp.toPx()),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                )

                val cardW = w * 0.52f
                val cardH = cardW * 0.63f
                val sine = kotlin.math.sin(p * 2 * Math.PI).toFloat()
                val wave = if (scanning) (sine * 6.dp.toPx()) + (breath * 2.dp.toPx()) else 0f
                val cardX = w * 0.46f - wave
                val cardY = (h - cardH) / 2f

                drawRoundRect(
                    color = accent.copy(alpha = 0.92f),
                    topLeft = Offset(cardX, cardY),
                    size = Size(cardW, cardH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFFF5E6A8),
                    topLeft = Offset(cardX + cardW * 0.10f, cardY + cardH * 0.30f),
                    size = Size(cardW * 0.20f, cardH * 0.22f),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                repeat(2) { i ->
                    val ly = cardY + cardH * (0.68f + i * 0.13f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.55f),
                        start = Offset(cardX + cardW * 0.10f, ly),
                        end = Offset(cardX + cardW * 0.55f, ly),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                if (scanning) {
                    for (i in 0..3) {
                        val t = ((p + i / 4f) % 1f)
                        val ease = t * t
                        val rr = phoneW * 0.5f + ease * (w * 0.34f)
                        val alpha = (1f - t) * (1f - t) * 0.6f
                        drawArc(
                            color = accent.copy(alpha = alpha),
                            startAngle = -52f, sweepAngle = 104f,
                            useCenter = false,
                            topLeft = Offset(phoneX + phoneW * 0.5f - rr, phoneY + phoneH * 0.5f - rr),
                            size = Size(rr * 2, rr * 2),
                            style = Stroke(width = (2.6f - t * 1.2f).dp.toPx())
                        )
                    }
                }
            }
        } else {
            val tint = when (phase) {
                1 -> Color(0xFF2EA043)
                2 -> Color(0xFFE0A030)
                else -> Color(0xFFE05252)
            }
            val scale = 0.6f + 0.4f * pop.value
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                // 光晕
                androidx.compose.foundation.Canvas(Modifier.size(96.dp)) {
                    drawCircle(color = tint.copy(alpha = 0.16f), radius = size.minDimension / 2f)
                }
                // 成功：一圈扩散
                if (phase == 1) {
                    androidx.compose.foundation.Canvas(Modifier.size(96.dp)) {
                        val t = p
                        drawCircle(
                            color = tint.copy(alpha = (1f - t) * 0.35f),
                            radius = (size.minDimension / 2f) * (0.8f + t * 0.6f),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
                Box(
                    Modifier.size(64.dp * scale)
                        .background(tint, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when (phase) {
                            1 -> "✓"
                            2 -> "!"
                            else -> "×"
                        },
                        fontSize = 30.sp, color = Color.White, fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** 左标签右值的元信息行 */
@Composable
private fun MetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 10.sp, color = Palette.textSub, modifier = Modifier.width(44.dp))
        Text(value, fontSize = 11.sp, color = Palette.textMain)
    }
}

/** 小卡面缩略图 */
@Composable
private fun CardThumb(accent: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(width = 58.dp, height = 38.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = accent.copy(alpha = 0.9f),
            topLeft = Offset(0f, 0f),
            size = Size(w, h),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFFF5E6A8),
            topLeft = Offset(w * 0.12f, h * 0.28f),
            size = Size(w * 0.20f, h * 0.24f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        repeat(2) { i ->
            val y = h * (0.66f + i * 0.16f)
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(w * 0.42f, y),
                end = Offset(w * 0.86f, y),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}
