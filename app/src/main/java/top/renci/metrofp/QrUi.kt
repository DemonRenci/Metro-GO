package top.renci.metrofp

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 官方乘车码入口（跳转外部 App，不代管支付） */
private data class RideEntry(
    val name: String,
    val hint: String,
    val color: Long,
    val packages: List<String>,
    val schemes: List<String>,
    val marketQuery: String
)

@Composable
fun QrScreenV2(data: MetroData, store: RecordStore, refresh: Int) {
    val ctx = LocalContext.current
    val done = remember(refresh) { store.visitedCount(data.lines.flatMap { l -> l.stations.map { it.id } }) }
    var msg by remember { mutableStateOf("") }

    val entries = remember {
        listOf(
            RideEntry(
                "支付宝乘车码", "支付宝 · 出行",
                0xFF1677FF,
                listOf("com.eg.android.AlipayGphone"),
                listOf(
                    "alipays://platformapi/startapp?appId=200011235&appClearTop=false&startMultApp=YES",
                    "alipays://platformapi/startapp?appId=200011235",
                    "alipays://platformapi/startapp?appId=20000067",
                    "alipays://platformapi/startapp?appId=68687564"
                ),
                "支付宝"
            ),
            RideEntry(
                "苏e行", "苏州地铁官方",
                0xFF2E7D5B,
                listOf("com.bwton.szfreego", "com.szgdjt.suexing", "com.szmetro.suexing"),
                listOf("szfreego://", "suexing://", "szmetro://"),
                "苏e行"
            ),
            RideEntry(
                "微信乘车码", "微信 · 我→服务→出行服务",
                0xFF07C160,
                listOf("com.tencent.mm"),
                listOf("weixin://"),
                "微信"
            ),
            RideEntry(
                "Metro大都会", "上海申通地铁",
                0xFFE31C23,
                listOf("com.shtel.metro", "com.dianping.metro", "com.metropolis.android"),
                listOf("metropolis://", "metro://"),
                "Metro大都会"
            )
        )
    }

    fun tryOpen(e: RideEntry): Boolean {
        // 1) 先试深链（直达乘车码页面）
        e.schemes.forEach { s ->
            runCatching {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(s))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
            }.onSuccess { return true }
        }
        // 2) 深链失败再打开 App 首页
        e.packages.forEach { pkg ->
            runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()?.let { it ->
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(it) }.onSuccess { return true }
            }
        }
        return false
    }

    fun installed(e: RideEntry): Boolean {
        // ① 包名可见
        if (e.packages.any { pkg -> runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess }) return true
        // ② scheme 能解析到 App
        return e.schemes.any { s ->
            runCatching {
                ctx.packageManager.resolveActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(s)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0
                ) != null
            }.getOrDefault(false)
        }
    }

    GlassPage(data) { haze ->
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, bottom = 120.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("二维码", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
        Text("官方乘车码入口 · 本应用不代管支付", fontSize = 11.sp, color = Palette.textSub)

        Spacer(Modifier.height(14.dp))
        Card(modifier = Modifier.glassPanel(20.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我的足迹码", fontSize = 13.sp, color = Palette.textSub)
                    Spacer(Modifier.weight(1f))
                    Text("已打卡 $done 站", fontSize = 11.sp, color = Palette.accent)
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().height(150.dp)
                        .background(Palette.chip, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("打卡分享码（待接入分享链接）", fontSize = 11.sp, color = Palette.textSub)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("官方乘车码", fontSize = 12.sp, color = Palette.textSub)
        Spacer(Modifier.height(8.dp))

        entries.forEach { e ->
            val ok = installed(e)
            Card(
                colors = CardDefaults.cardColors(containerColor = Palette.panel),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            if (!ok) {
                                val q = Uri.encode(e.marketQuery)
                                val shopIntents = listOf(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + q)),
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://appgallery.huawei.com/search/" + q)),
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://sj.qq.com/search?q=" + q))
                                )
                                var launched = false
                                for (si in shopIntents) {
                                    si.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { ctx.startActivity(si) }.onSuccess { launched = true }
                                    if (launched) break
                                }
                                msg = if (launched) "未安装「${e.name}」，已打开应用商店搜索"
                                      else "未安装「${e.name}」，请手动安装"
                            } else {
                                val opened = tryOpen(e)
                                msg = if (opened) "已跳转到 ${e.name}" else "打开失败，请手动启动 ${e.name}"
                            }
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(34.dp).background(Color(e.color), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(e.name.take(1), fontSize = 15.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, fontSize = 14.sp, color = Palette.textMain, fontWeight = FontWeight.Bold)
                        Text(e.hint, fontSize = 10.sp, color = Palette.textSub)
                    }
                    Text(
                        if (ok) "打开 ›" else "未安装",
                        fontSize = 12.sp,
                        color = if (ok) Palette.accent else Palette.textSub
                    )
                }
            }
        }

        if (msg.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(msg, fontSize = 10.sp, color = Palette.textSub)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "乘车码由各地运营方 App 发行，本应用只做跳转入口；\n"
                + "如需在应用内直接乘车，需与地铁/交通卡公司签约接入官方 SDK。",
            fontSize = 9.sp, color = Palette.textSub
        )
        Spacer(Modifier.height(110.dp))
    }

    // 未安装时打开应用商店搜索
    if (msg.startsWith("未检测到")) {
        // 留空：仅提示，不自动跳商店
    }
}
}
