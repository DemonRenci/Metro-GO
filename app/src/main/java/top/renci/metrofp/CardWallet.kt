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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 卡包列表页 */
@Composable
fun CardWalletScreen(
    ctx: android.content.Context,
    cards: List<CardStore.BoundCard>,
    onBack: () -> Unit,
    onOpen: (CardStore.BoundCard) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹ 返回", fontSize = 14.sp, color = Palette.accent, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.width(12.dp))
            Text("卡包", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
        }
        Spacer(Modifier.height(16.dp))

        Row(
            Modifier.fillMaxWidth()
                .background(Palette.accent.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("我的卡片", fontSize = 15.sp, color = Palette.textMain, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("${cards.size} 张", fontSize = 14.sp, color = Palette.accent)
        }
        Spacer(Modifier.height(14.dp))

        if (cards.isEmpty()) {
            Text(
                "还没有卡片。到「卡片」页贴一张卡，读数后点「绑定这张卡」就会出现在这里。",
                fontSize = 11.sp, color = Palette.textSub
            )
            Spacer(Modifier.height(20.dp))
            return@Column
        }

        cards.forEach { c ->
            Column(
                Modifier.fillMaxWidth()
                    .background(Palette.panel, RoundedCornerShape(18.dp))
                    .border(1.dp, Palette.outline.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                    .clickable { onOpen(c) }
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardThumb(Palette.accent, 54, 36)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.nickname.ifBlank { c.kind },
                            fontSize = 16.sp, color = Palette.textMain, fontWeight = FontWeight.Bold
                        )
                        Text(
                            money(c.balance, c.currency),
                            fontSize = 15.sp, color = Palette.textMain
                        )
                    }
                    Text("›", fontSize = 18.sp, color = Palette.textSub)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.outline.copy(alpha = 0.14f)))
                Spacer(Modifier.height(10.dp))
                Row {
                    Text(
                        listOf(c.city, if (c.validUntil.isNotBlank()) "有效期至 ${c.validUntil}" else "")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 10.sp, color = Palette.textSub, modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (c.lastRead > 0) "最近读取 " + fmtDay(c.lastRead) else "UID " + c.uid,
                        fontSize = 10.sp, color = Palette.textSub
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 卡片详情页 */
@Composable
fun CardDetailScreen(
    card: CardStore.BoundCard,
    onBack: () -> Unit,
    onRemove: () -> Unit
) {
    var confirmRemove by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹ 卡包", fontSize = 14.sp, color = Palette.accent, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.weight(1f))
            Text("删除", fontSize = 13.sp, color = Color(0xFFE05252), modifier = Modifier.clickable {
                if (confirmRemove) { onRemove() } else confirmRemove = true
            })
        }
        Spacer(Modifier.height(14.dp))

        // 卡面
        Box(
            Modifier.fillMaxWidth().height(172.dp)
                .background(Palette.accent, RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(card.nickname.ifBlank { card.kind }, fontSize = 17.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(card.currency, fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                }
                Spacer(Modifier.height(4.dp))
                Text(card.kind, fontSize = 10.sp, color = Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.weight(1f))
                Text(
                    money(card.balance, card.currency),
                    fontSize = 30.sp, color = Color.White, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (card.fullNumber.isNotBlank()) groupNumber(card.fullNumber) else card.uid,
                    fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionTitle("卡片信息")
        InfoCard {
            InfoRow("卡名", card.nickname.ifBlank { "—" })
            InfoRow("类型", card.kind)
            InfoRow("城市", card.city.ifBlank { "—" })
            InfoRow("完整卡号", if (card.fullNumber.isNotBlank()) groupNumber(card.fullNumber) else "该卡未开放")
            InfoRow("芯片 UID", card.uid)
            InfoRow("有效期", if (card.validUntil.isNotBlank()) card.validUntil else "该卡未开放")
            InfoRow("币种", card.currency)
            InfoRow("最近读取", if (card.lastRead > 0) fmtDay(card.lastRead) else "—")
        }

        Spacer(Modifier.height(16.dp))
        SectionTitle("乘车记录")
        InfoCard {
            if (card.tradeInfo.isBlank()) {
                Text(
                    "还没有读取过交易记录。回「卡片」页重新扫一次这张卡即可尝试读取。",
                    fontSize = 11.sp, color = Palette.textSub, modifier = Modifier.padding(16.dp)
                )
            } else {
                Text(
                    card.tradeInfo,
                    fontSize = 11.sp, color = Palette.textMain,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        val ctx0 = androidx.compose.ui.platform.LocalContext.current
        var showMark by remember { mutableStateOf(false) }
        InfoCard {
            Row(
                Modifier.fillMaxWidth().clickable { showMark = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("标注未知站点", fontSize = 12.sp, color = Palette.textMain)
                Spacer(Modifier.weight(1f))
                Text("›", fontSize = 16.sp, color = Palette.textSub)
            }
        }
        if (showMark) {
            MarkStationDialog(
                ctx = ctx0,
                onDismiss = { showMark = false },
                onSaved = { showMark = false }
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionTitle("消费统计")
        InfoCard {
            Row(Modifier.fillMaxWidth().padding(16.dp)) {
                StatCell("余额", money(card.balance, card.currency), Modifier.weight(1f))
                StatCell("有效期至", if (card.validUntil.isNotBlank()) card.validUntil else "—", Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Palette.outline.copy(alpha = 0.14f)))
            Text(
                "消费统计需要交易记录支持；当前卡片不提供，故暂只显示余额与有效期。",
                fontSize = 10.sp, color = Palette.textSub,
                modifier = Modifier.padding(16.dp)
            )
        }
        Spacer(Modifier.height(120.dp))
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, fontSize = 11.sp, color = Palette.textSub, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Palette.panel, RoundedCornerShape(16.dp))
            .border(1.dp, Palette.outline.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
    ) { content() }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp)) {
        Text(label, fontSize = 11.sp, color = Palette.textSub, modifier = Modifier.width(76.dp))
        Text(value, fontSize = 12.sp, color = Palette.textMain)
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, fontSize = 10.sp, color = Palette.textSub)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 15.sp, color = Palette.textMain, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CardThumb(accent: Color, w: Int = 58, h: Int = 38) {
    androidx.compose.foundation.Canvas(Modifier.size(width = w.dp, height = h.dp)) {
        val cw = size.width
        val ch = size.height
        drawRoundRect(
            color = accent.copy(alpha = 0.9f),
            topLeft = androidx.compose.ui.geometry.Offset(0f, 0f),
            size = androidx.compose.ui.geometry.Size(cw, ch),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx(), 7.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFFF5E6A8),
            topLeft = androidx.compose.ui.geometry.Offset(cw * 0.12f, ch * 0.28f),
            size = androidx.compose.ui.geometry.Size(cw * 0.2f, ch * 0.24f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        repeat(2) { i ->
            val y = ch * (0.66f + i * 0.16f)
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = androidx.compose.ui.geometry.Offset(cw * 0.42f, y),
                end = androidx.compose.ui.geometry.Offset(cw * 0.86f, y),
                strokeWidth = 1.6.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
    }
}

fun money(fen: Int, currency: String): String {
    val sym = CityMap.symbolOf(currency)
    return if (fen >= 0) "%s%.2f".format(sym, fen / 100f) else "—"
}

fun groupNumber(n: String): String {
    if (n.length <= 16) return n.chunked(4).joinToString(" ")
    // 19 位：4-4-4-4-3
    val head = n.take(16).chunked(4).joinToString(" ")
    return head + " " + n.drop(16)
}

private fun fmtDay(ts: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ts }
    return "%04d-%02d-%02d".format(
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )
}

/** 未知站点标注对话框 */
@Composable
private fun MarkStationDialog(
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标注站点", fontSize = 15.sp, color = Palette.textMain) },
        text = {
            Column {
                Text(
                    "输入记录里的编码（形如 305000040086）和你认识的站名，下次读卡就会显示。",
                    fontSize = 10.sp, color = Palette.textSub
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter { ch -> ch.isDigit() } },
                    label = { Text("站点编码", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("站名", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Text(
                "保存", fontSize = 13.sp, color = Palette.accent,
                modifier = Modifier.clickable {
                    if (code.length == 12 && name.isNotBlank()) {
                        StationIndex.saveOverride(ctx, code, name)
                        onSaved()
                    }
                }.padding(8.dp)
            )
        },
        dismissButton = {
            Text("取消", fontSize = 13.sp, color = Palette.textSub,
                modifier = Modifier.clickable { onDismiss() }.padding(8.dp))
        }
    )
}
