package top.renci.metrofp

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置分组标题 */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp, color = Palette.textSub,
        modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 6.dp)
    )
}

/** 一行条目 */
@Composable
private fun RowItem(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                color = if (danger) Color(0xFFE05252) else Palette.textMain
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 10.sp, color = Palette.textSub)
            }
        }
        if (trailing != null) Text(trailing, fontSize = 12.sp, color = Palette.textSub)
        Spacer(Modifier.width(6.dp))
        Text("›", fontSize = 16.sp, color = Palette.textSub)
    }
}

/** 圆角分组容器 */
@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .glassPanel(16.dp)
    ) { content() }
}

/** 账号页（对齐参考图的信息分组） */
@Composable
fun AccountPage(
    store: RecordStore,
    cfg: AppCfg,
    refresh: Int,
    light: Boolean,
    onTheme: (Boolean) -> Unit,
    onOpenCheckIn: () -> Unit,
    onOpenWallet: () -> Unit,
    onClearRecords: () -> Unit,
    onChanged: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val acc = remember { AccountStore(ctx) }
    var base by remember { mutableStateOf(acc.baseUrl) }
    var email by remember { mutableStateOf(acc.email) }
    var pw by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var inviteRequired by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var showForm by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val visited = remember(refresh) { store.totalVisited() }
    val host = acc.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')

    // 打开注册表单时问一次服务器：注册是否需要邀请码
    androidx.compose.runtime.LaunchedEffect(showForm) {
        if (showForm) {
            runCatching {
                val h = MetroApi.health(acc.baseUrl)
                inviteRequired = h.optBoolean("invite", true)
            }
        }
    }

    fun run(block: () -> String) {
        busy = true
        msg = ""
        Thread {
            val text = runCatching { block() }.getOrElse { "失败：" + (it.message ?: "网络错误") }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                msg = text; busy = false; onChanged()
            }
        }.start()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("账号", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.textMain)
        Spacer(Modifier.height(14.dp))

        // ---------- 账号卡 ----------
        Column(
            Modifier
                .fillMaxWidth()
                .glassPanel(18.dp)
                .clickable { if (!acc.loggedIn) showForm = !showForm }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).background(Palette.accent.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (acc.loggedIn) acc.email.take(1).uppercase() else "?",
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.accent
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (acc.loggedIn) acc.email.substringBefore("@") else "未登录",
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.textMain
                    )
                    if (acc.loggedIn) {
                        Text(acc.email, fontSize = 11.sp, color = Palette.textSub)
                        Text("通过邮箱登录", fontSize = 10.sp, color = Palette.textSub)
                    } else {
                        Text("点此登录或注册", fontSize = 11.sp, color = Palette.accent)
                    }
                }
                if (acc.loggedIn && acc.lastSync > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("上次同步", fontSize = 9.sp, color = Palette.textSub)
                        Text(fmtTime(acc.lastSync).takeLast(5), fontSize = 11.sp, color = Palette.textSub)
                    }
                }
            }

            if (showForm && !acc.loggedIn) {
                Spacer(Modifier.height(12.dp))
                Field("邮箱", email) { email = it }
                Spacer(Modifier.height(8.dp))
                Field("密码（至少 6 位）", pw, secret = true) { pw = it }
                Spacer(Modifier.height(8.dp))
                Field(
                    if (inviteRequired) "邀请码（必填）" else "邀请码（选填）",
                    invite
                ) { invite = it }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (inviteRequired && invite.isBlank()) {
                                msg = "该服务器需要邀请码"
                            } else {
                            acc.baseUrl = base
                            run {
                                val r = MetroApi.register(acc.baseUrl, email, pw, invite)
                                acc.token = r.optString("token"); acc.email = email
                                showForm = false
                                "注册成功：" + email
                            }
                            }
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.accent)
                    ) { Text(if (busy) "…" else "注册", fontSize = 12.sp) }
                    Button(
                        onClick = {
                            acc.baseUrl = base
                            run {
                                val r = MetroApi.login(acc.baseUrl, email, pw)
                                acc.token = r.optString("token"); acc.email = email
                                showForm = false
                                "登录成功：" + email
                            }
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.chip)
                    ) { Text("登录", fontSize = 12.sp, color = Palette.textMain) }
                }
            }

            if (acc.loggedIn) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { run { SyncEngine.syncNow(ctx, store, cfg, acc) } },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.accent)
                    ) { Text(if (busy) "同步中…" else "立即同步", fontSize = 12.sp) }
                }
            }

            if (msg.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(msg, fontSize = 10.sp, color = Palette.textSub)
            }
        }

        // ---------- 账号绑定 ----------
        SectionLabel("账号绑定")
        Group {
            RowItem(
                "服务器", subtitle = if (host.isBlank()) "未设置" else host,
                trailing = if (editing) "收起" else "修改"
            ) { editing = !editing }
            if (editing) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    Field("服务器地址", base) { base = it }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { acc.baseUrl = base; base = acc.baseUrl; editing = false; msg = "服务器地址已保存" },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.chip)
                    ) { Text("保存", fontSize = 12.sp, color = Palette.textMain) }
                }
            }
        }

        // ---------- 工具 ----------
        SectionLabel("工具")
        Group {
            RowItem("卡包", subtitle = "交通卡与余额", onClick = onOpenWallet)
            RowItem("打卡列表", subtitle = "已打卡 $visited 站", onClick = onOpenCheckIn)
            RowItem(
                "主题",
                subtitle = if (light) "浅色（对齐官方线路图）" else "深色（夜间）",
                trailing = if (light) "切到深色" else "切到浅色"
            ) { onTheme(!light) }
            RowItem(
                "清除本机打卡",
                subtitle = if (confirmClear) "再点一次确认" else "只清本机，不影响云端",
                danger = true
            ) {
                if (confirmClear) { onClearRecords(); confirmClear = false } else confirmClear = true
            }
        }

        // ---------- 危险操作 ----------
        if (acc.loggedIn) {
            Spacer(Modifier.height(18.dp))
            Group {
                RowItem("退出登录", danger = true) {
                    MetroApi.logout(acc.baseUrl, acc.token)
                    acc.token = ""
                    msg = "已退出"
                    onChanged()
                }
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .height(1.dp).background(Palette.outline.copy(alpha = 0.18f))
                )
                RowItem("删除账号", danger = true) { msg = "删除账号暂未开放，需要服务端支持" }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            "退出登录只清除本机缓存的打卡记录与设置，不会删除服务器上的数据。" +
                "　版本 6.7",
            fontSize = 9.sp, color = Palette.textSub,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Spacer(Modifier.height(150.dp))
    }
}

@Composable
private fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    Column {
        Text(label, fontSize = 10.sp, color = Palette.textSub)
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier.fillMaxWidth()
                .background(Palette.chip, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.sp, color = Palette.textMain),
                visualTransformation = if (secret) {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                } else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
