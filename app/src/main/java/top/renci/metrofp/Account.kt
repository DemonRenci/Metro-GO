package top.renci.metrofp

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 账号本地存储：服务器地址、token、邮箱。 */
class AccountStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("metro_account", Context.MODE_PRIVATE)

    /** 默认服务器（用户可改） */
    var baseUrl: String
        get() = sp.getString("base", DEFAULT_BASE) ?: DEFAULT_BASE
        set(v) = sp.edit().putString("base", v.trim().trimEnd('/')).apply()

    companion object {
        const val DEFAULT_BASE = "https://metro.renciofficial.top"
    }

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) = sp.edit().putString("token", v).apply()

    var email: String
        get() = sp.getString("email", "") ?: ""
        set(v) = sp.edit().putString("email", v).apply()

    var lastSync: Long
        get() = sp.getLong("last_sync", 0L)
        set(v) = sp.edit().putLong("last_sync", v).apply()

    val loggedIn: Boolean get() = token.isNotBlank()
}

/** 极简 HTTP 客户端（HttpURLConnection + org.json）。 */
object MetroApi {

    class ApiError(val code: Int, msg: String) : Exception(msg)

    private fun call(base: String, path: String, body: JSONObject?, token: String): JSONObject {
        if (base.isBlank()) throw ApiError(0, "还没填服务器地址")
        val url = URL(base + path)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = if (body == null) "GET" else "POST"
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                doOutput = true
            }
        }
        if (body != null) {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        conn.disconnect()
        val obj = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        if (code !in 200..299) throw ApiError(code, obj.optString("error", "HTTP $code"))
        return obj
    }

    /** 服务器状态：invite=true 表示注册需要邀请码 */
    fun health(base: String): JSONObject =
        call(base, "/api/metro/health", null, "")

    fun register(base: String, email: String, pw: String, invite: String): JSONObject =
        call(base, "/api/metro/register",
            JSONObject().put("email", email).put("password", pw).put("invite", invite), "")

    fun login(base: String, email: String, pw: String): JSONObject =
        call(base, "/api/metro/login",
            JSONObject().put("email", email).put("password", pw), "")

    fun sync(base: String, token: String, visited: JSONObject, cards: JSONArray, cfg: JSONObject): JSONObject =
        call(base, "/api/metro/sync",
            JSONObject().put("visited", visited).put("cards", cards).put("cfg", cfg), token)

    fun logout(base: String, token: String) {
        runCatching { call(base, "/api/metro/logout", JSONObject(), token) }
    }
}

/** 同步：把本地全量推上去，服务端合并后把结果写回本地。 */
object SyncEngine {

    fun syncNow(ctx: Context, store: RecordStore, cfg: AppCfg, acc: AccountStore): String {
        if (!acc.loggedIn) return "未登录"
        val visited = JSONObject()
        store.snapshot().forEach { (k, v) -> visited.put(k, v) }
        val cfgObj = JSONObject().put("theme", if (Palette.light) "light" else "dark")
            .put("city", cfg.city)
        // 卡包：本地列表序列化上传
        val cardStore = CardStore(ctx)
        val localCards = cardStore.list()
        val cardsArr = JSONArray()
        localCards.forEach { c ->
            cardsArr.put(
                JSONObject().put("uid", c.uid).put("kind", c.kind).put("nickname", c.nickname)
                    .put("balance", c.balance).put("city", c.city)
            )
        }
        val res = MetroApi.sync(acc.baseUrl, acc.token, visited, cardsArr, cfgObj)
        val merged = res.optJSONObject("visited") ?: JSONObject()
        val map = HashMap<String, Long>()
        val it = merged.keys()
        while (it.hasNext()) {
            val k = it.next()
            map[k] = merged.optLong(k, 0L)
        }
        store.restore(map)
        // 云端卡包里本地没有的，补进本地
        res.optJSONArray("cards")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uid = o.optString("uid")
                if (uid.isBlank() || localCards.any { it.uid == uid }) continue
                cardStore.add(
                    CardStore.BoundCard(
                        uid, o.optString("kind"), o.optString("nickname"),
                        o.optInt("balance", 0), o.optString("city", "")
                    )
                )
            }
        }
        val c = res.optJSONObject("cfg")
        if (c != null) {
            c.optString("city", "").takeIf { it.isNotBlank() }?.let { cfg.city = it }
            c.optString("theme", "").takeIf { it.isNotBlank() }?.let { Palette.light = it == "light" }
        }
        acc.lastSync = System.currentTimeMillis()
        return "已同步 ${map.size} 条打卡 · ${localCards.size} 张卡"
    }
}

/** 账号区块（放在账号页顶部）。 */
@Composable
fun AccountSection(store: RecordStore, cfg: AppCfg, refresh: Int, onChanged: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val acc = remember { AccountStore(ctx) }
    var base by remember { mutableStateOf(acc.baseUrl) }
    var email by remember { mutableStateOf(acc.email) }
    var pw by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }

    fun run(block: () -> String) {
        busy = true
        msg = ""
        Thread {
            val text = runCatching { block() }.getOrElse { "失败：" + (it.message ?: "网络错误") }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                msg = text
                busy = false
                tick++
                onChanged()
            }
        }.start()
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("账号", fontSize = 12.sp, color = Palette.textSub)

        Field("服务器地址", base) { base = it }

        if (!acc.loggedIn) {
            Field("邮箱", email) { email = it }
            Field("密码（至少 6 位）", pw, secret = true) { pw = it }
            Field("邀请码（注册时填写）", invite) { invite = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        acc.baseUrl = base
                        run {
                            val r = MetroApi.register(acc.baseUrl, email, pw, invite)
                            acc.token = r.optString("token")
                            acc.email = email
                            "注册成功：" + email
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
                            acc.token = r.optString("token")
                            acc.email = email
                            "登录成功：" + email
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.chip)
                ) { Text("登录", fontSize = 12.sp, color = Palette.textMain) }
            }
        } else {
            Text("已登录：" + acc.email, fontSize = 12.sp, color = Palette.textMain)
            Text(
                if (acc.lastSync > 0) "上次同步 " + fmtTime(acc.lastSync) else "还没同步过",
                fontSize = 10.sp, color = Palette.textSub
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { run { SyncEngine.syncNow(ctx, store, cfg, acc) } },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.accent)
                ) { Text(if (busy) "同步中…" else "立即同步", fontSize = 12.sp) }
                Button(
                    onClick = {
                        acc.baseUrl = base
                        run {
                            MetroApi.logout(acc.baseUrl, acc.token)
                            acc.token = ""
                            "已退出"
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.chip)
                ) { Text("退出", fontSize = 12.sp, color = Palette.textMain) }
            }
        }

        if (msg.isNotBlank()) Text(msg, fontSize = 10.sp, color = Palette.textSub)
        Text(
            "同步内容：打卡记录 · 设置（主题/城市）",
            fontSize = 9.sp, color = Palette.textSub
        )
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
                .border(1.dp, Palette.outline.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (value.isBlank()) Text(" ", fontSize = 13.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 13.sp, color = Palette.textMain,
                    // 密码框用圆点显示
                ),
                visualTransformation = if (secret) {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                } else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
