package top.renci.metrofp

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.NfcF
import android.nfc.tech.NfcA

/** 扫描结果（含诊断原始数据，便于定位解析问题） */
data class ScannedCard(
    val uid: String,
    val tech: String,
    val atqa: String,
    val sak: String,
    val kind: String,
    val city: String = "",
    val orgCode: String = "",
    val diag: String = "",
    val balanceFen: Int = -1,
    val issuerCode: String = "",
    val digits: String = "",
    val currency: String = "CNY",
    val fullNumber: String = "",
    val validFrom: String = "",
    val validUntil: String = "",
    val tradeInfo: String = "",
    val ts: Long = System.currentTimeMillis()
)

/** 全局 Context（供城市表读取用） */
object AppHolder {
    var ctx: android.content.Context? = null
}

object NfcCardReader {

    /** 交通联合机构代码（前两位省，中间两位市）→ 城市名 */
    private val ORG_CITY = mapOf(
        "3100" to "上海",
        "3205" to "苏州",
        "3202" to "无锡",
        "3201" to "南京",
        "3204" to "常州",
        "3206" to "南通",
        "3203" to "徐州",
        "3210" to "扬州",
        "3301" to "杭州",
        "3302" to "宁波",
        "8100" to "香港",
        "1100" to "北京",
        "4401" to "广州",
        "4403" to "深圳"
    )

    /** 交通联合 AID 列表（不同发卡方略有差异） */
    private val AIDS = listOf(
        "A000000632010105",   // 交通联合标准
        "A000000632010106",   // 交通联合（第二应用，交易记录常在此）
        "A0000006320101",     // 部分早期卡
        "A00000000386980701"  // PBOC 电子现金
    )

    fun parse(tag: Tag): ScannedCard {
        val techs = tag.techList.map { it.substringAfterLast('.') }.filter { it.isNotEmpty() }
        val uid = (tag.id ?: ByteArray(0)).joinToString("") { "%02X".format(it) }

        var atqa = ""
        var sak = ""
        runCatching {
            NfcA.get(tag)?.let {
                atqa = it.atqa.joinToString("") { b -> "%02X".format(b) }
                sak = "%02X".format(it.sak)
            }
        }

        val appCtx = AppHolder.ctx
        var fciIssue = "" to ""
        var currency = "CNY"
        var fullNumber = ""
        var validFrom = ""
        var validUntil = ""
        var tradeInfo = ""

        val diag = StringBuilder()
        var kind = "未知卡类型"
        var city = ""
        var orgCode = ""

        // ① ISO 14443-4：交通联合 / PBOC
        if (techs.contains("IsoDep")) {
            kind = "交通联合 / CPU 卡"
            runCatching {
                val iso = IsoDep.get(tag)
                iso.connect()
                iso.timeout = 5000
                // 先选 PPSE 目录，再选 MF，最后按 AID 选应用
                listOf(
                    "2PAY.SYS.DDF01" to "PPSE",
                    "1PAY.SYS.DDF01" to "PSE",
                    "" to "MF"
                ).forEach { (name, tag) ->
                    val payload = if (name.isEmpty()) byteArrayOf(0x3F, 0x00) else name.toByteArray()
                    val cmd = if (name.isEmpty())
                        byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x00, 0x02) + payload + byteArrayOf(0x00)
                    else
                        byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, payload.size.toByte()) + payload + byteArrayOf(0x00)
                    val r = transceive(iso, cmd)
                    if (r != null && r.size >= 2) {
                        diag.append("SELECT " + tag + " → " + "%02X%02X".format(r[r.size - 2], r[r.size - 1]))
                        diag.append(System.lineSeparator())
                    }
                }
                // 读 PPSE 目录（列出卡片支持的所有 AID）
                runCatching {
                    for (rec in 1..3) {
                        var rd = transceive(
                            iso,
                            byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), 0x0C, 0x00)
                        )
                        val sw0 = rd?.let { if (it.size >= 2) "%02X%02X".format(it[it.size - 2], it[it.size - 1]) else "" } ?: ""
                        if (sw0 != "9000") {
                            rd = transceive(iso, byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), 0x04, 0x00))
                        }
                        if (rd != null && rd.size >= 2) {
                            val sw = "%02X%02X".format(rd[rd.size - 2], rd[rd.size - 1])
                            if (sw == "9000") {
                                val data = rd.copyOfRange(0, rd.size - 2)
                                diag.append("PPSE REC$rec (${data.size}B) → ")
                                diag.append(data.joinToString("") { "%02X".format(it) })
                                diag.append(System.lineSeparator())
                                // 尝试从 FCI 里提取 AID（tag 4F）
                                var i = 0
                                while (i < data.size - 1) {
                                    if ((data[i].toInt() and 0xFF) == 0x4F) {
                                        val len = data[i + 1].toInt() and 0xFF
                                        if (i + 2 + len <= data.size) {
                                            val aid = data.copyOfRange(i + 2, i + 2 + len)
                                                .joinToString("") { "%02X".format(it) }
                                            diag.append("  发现 AID: $aid")
                                            diag.append(System.lineSeparator())
                                            val sel = transceive(
                                                iso,
                                                byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, len.toByte()) +
                                                    data.copyOfRange(i + 2, i + 2 + len) +
                                                    byteArrayOf(0x00)
                                            )
                                            if (sel != null && sel.size >= 2) {
                                                diag.append("    SELECT 该AID → %02X%02X".format(sel[sel.size - 2], sel[sel.size - 1]))
                                                diag.append(System.lineSeparator())
                                            }
                                        }
                                    }
                                    i++
                                }
                            } else {
                                diag.append("PPSE REC$rec → $sw")
                                diag.append(System.lineSeparator())
                                break
                            }
                        }
                    }
                }.onFailure { diag.append("PPSE 读取异常: ${it.message}") }

                for (aid in AIDS) {
                    val aidBytes = hex(aid)
                    // 先 case 3（无 Le），再 case 4（Le=00）
                    val sel3 = transceive(iso, byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aidBytes.size.toByte()) + aidBytes)
                    val sw3 = sel3?.let { if (it.size >= 2) "%02X%02X".format(it[it.size - 2], it[it.size - 1]) else "" } ?: ""
                    diag.append("SELECT3 $aid → $sw3")
                    diag.append(System.lineSeparator())
                    if (sw3 == "9000") {
                        // FCI 数据
                        val fci = sel3!!.copyOfRange(0, sel3.size - 2)
                        diag.append("  FCI (${fci.size}B) → ")
                        diag.append(fci.joinToString("") { "%02X".format(it) })
                        diag.append(System.lineSeparator())
                        // READ RECORD：SFI 1..10，记录 1..2
                        for (sfi in 1..6) {
                            for (rec in 1..1) {
                                val p2 = ((sfi shl 3) or 0x04).toByte()
                                val r = runCatching {
                                    transceive(iso, byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), p2, 0x00))
                                }.getOrNull()
                                if (r != null && r.size >= 2) {
                                    val rsw = "%02X%02X".format(r[r.size - 2], r[r.size - 1])
                                    if (rsw == "9000") {
                                        val d = r.copyOfRange(0, r.size - 2)
                                        diag.append("  REC sfi$sfi/$rec (${d.size}B) → ")
                                        diag.append(d.joinToString("") { "%02X".format(it) })
                                        diag.append(System.lineSeparator())
                                    }
                                }
                            }
                        }
                    }
                    val sel = transceive(iso, (byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00) + hex(aid) + byteArrayOf(0x00)))
                    if (sel != null && sel.size >= 2) {
                        val sw = "%02X%02X".format(sel[sel.size - 2], sel[sel.size - 1])
                        diag.append("SELECT $aid → $sw\n")
                        if (sw != "9000") {
                            val gd = transceive(iso, byteArrayOf(0x80.toByte(), 0xCA.toByte(), 0x00, 0x00, 0x00))
                            if (gd != null && gd.size >= 2) {
                                diag.append("  GET DATA → %02X%02X\n".format(gd[gd.size - 2], gd[gd.size - 1]))
                            }
                        }
                        if (sw == "9000") {
                            // 尝试读二进制（发卡机构信息常在 SFI 内）
                            for (sfi in 1..6) {
                                val p1 = (sfi shl 3) or 0x04
                                val rd = transceive(iso, byteArrayOf(0x00, 0xB0.toByte(), p1.toByte(), 0x00, 0x00))
                                if (rd != null && rd.size >= 2) {
                                    val rsw = "%02X%02X".format(rd[rd.size - 2], rd[rd.size - 1])
                                    if (rsw == "9000") {
                                        val data = rd.copyOfRange(0, rd.size - 2)
                                        diag.append("READ SFI$sfi (${data.size}B) → ${hexStr(data)}\n")
                                        if (orgCode.isEmpty() && data.size >= 8) {
                                            orgCode = orgCodeFrom(data)
                                        }
                                    } else {
                                        diag.append("READ SFI$sfi → $rsw\n")
                                    }
                                }
                            }
                            break
                        }
                    }
                }
                // 取 FCI 里的发卡方数据，用于城市/币种识别（必须在 close 之前）
                runCatching {
                    for (aid in AIDS) {
                        val sel = transceive(
                            iso,
                            byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, (aid.length / 2).toByte()) + hex(aid) + byteArrayOf(0x00)
                        ) ?: continue
                        if (sel.size < 4) continue
                        val body = sel.copyOfRange(0, sel.size - 2)
                        val tlv = parseTlvFlat(body)
                        val f0c = tlv["9F0C"] ?: continue
                        var digits = ""
                        for (b in f0c) {
                            val hi = (b.toInt() shr 4) and 0x0F
                            val lo = b.toInt() and 0x0F
                            if (hi < 10) digits += hi.toString()
                            if (lo < 10) digits += lo.toString()
                        }
                        if (digits.length >= 8) {
                            fciIssue = digits.substring(0, 8) to digits
                            currency = appCtx?.let { CityMap.currencyOf(it, digits) } ?: "CNY"
                            // 从数字串里找 20YYMMDD 日期：第一个通常是发卡日，第二个是有效期
                            val dates = findDates(digits)
                            if (dates.size >= 1) validFrom = dates[0]
                            if (dates.size >= 2) validUntil = dates[1]
                            // 卡号：用前缀表定位起点，再按规则截取
                            val cut = if (dates.isNotEmpty()) digits.indexOf(dates[0].replace("-", "")) else digits.length
                            val head = digits.take(if (cut > 0) cut else digits.length)
                            val startAt = appCtx?.let { CityMap.prefixStart(it, head) } ?: -1
                            // 交通联合卡号 19 位，PBOC 常见 16~19；优先取 19，不足退回 16
                            fullNumber = when {
                                startAt >= 0 && head.length - startAt >= 19 -> head.substring(startAt, startAt + 19)
                                startAt >= 0 && head.length - startAt >= 16 -> head.substring(startAt, startAt + 16)
                                head.length >= 19 -> head.take(19)
                                head.length >= 16 -> head.take(16)
                                else -> ""
                            }
                            break
                        }
                    }
                }
                iso.close()
            }.onFailure { diag.append("IsoDep 异常: ${it.message}\n") }
        }

        // ② FeliCa：八达通
        if (techs.contains("NfcF")) {
            val nfcF = runCatching { NfcF.get(tag) }.getOrNull()
            if (nfcF != null) {
                kind = if (techs.contains("IsoDep")) "八达通（FeliCa + 交通联合）" else "八达通（FeliCa）"
                if (city.isEmpty()) city = "香港"
                runCatching {
                    nfcF.connect()
                    diag.append("FeliCa IDm: ${nfcF.manufacturer?.joinToString("") { "%02X".format(it) }}\n")
                    nfcF.close()
                }.onFailure { diag.append("NfcF 异常: ${it.message}\n") }
            }
        }

        if (techs.contains("MifareClassic")) {
            val mc = runCatching { MifareClassic.get(tag) }.getOrNull()
            kind = if (mc != null) "MIFARE Classic ${mc.size / 1024}K" else "MIFARE Classic"
        }

        if (appCtx != null) {
            val mapped = CityMap.lookup(appCtx, fciIssue.first, fciIssue.second)
            if (mapped != null) city = mapped
        }
        if (city.isEmpty() && orgCode.isNotEmpty()) {
            city = ORG_CITY[orgCode.take(4)] ?: ""
        }
        // 交通联合 AID 已选中但没有解析出机构码 → 归属地需手动
        if (city.isEmpty() && diag.contains("SELECT3 A000000632010105 → 9000")) {
            kind = "交通联合（归属地待确认）"
        }

        return ScannedCard(
            uid = uid,
            tech = techs.joinToString("/"),
            atqa = atqa,
            sak = sak,
            kind = kind,
            city = city,
            orgCode = orgCode,
            balanceFen = readBalanceFen(tag),
            issuerCode = fciIssue.first,
            digits = fciIssue.second,
            currency = currency,
            fullNumber = fullNumber,
            validFrom = validFrom,
            validUntil = validUntil,
            tradeInfo = readTradeRecords(tag),
            diag = diag.toString().trim()
        )
    }

    /** 从数据里找 8 字节机构代码（试探：找形如 XX00 的 4 位十进制 ASCII 或 BCD） */
    /** 读交易记录：SFI 0x18 出金额与时间，SFI 0x1E 出站点编码，按时间配对 */
    private fun readTradeRecords(tag: Tag): String {
        val iso = IsoDep.get(tag) ?: return ""
        val ctx = AppHolder.ctx
        return runCatching {
            iso.connect()
            iso.timeout = 2000
            try {
                var selected = false
                for (aid in AIDS) {
                    val sel = transceive(
                        iso,
                        byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, (aid.length / 2).toByte()) + hex(aid) + byteArrayOf(0x00)
                    ) ?: continue
                    if (sel.size >= 2) {
                        val sw = "%02X%02X".format(sel[sel.size - 2], sel[sel.size - 1])
                        if (sw == "9000") { selected = true; break }
                    }
                }
                if (!selected) return ""

                // ① 金额记录（SFI 0x18）
                val amounts = ArrayList<Triple<String, Int, String>>()   // 时间 → 金额(分), 进/出
                for (rec in 1..10) {
                    val r = readRec(iso, 0x18, rec) ?: continue
                    val parsed = parseTradeBody2(r) ?: continue
                    amounts.add(parsed)
                }

                // ② 站点记录（SFI 0x1E）
                val stations = HashMap<String, String>()
                for (rec in 1..10) {
                    val r = readRec(iso, 0x1E, rec) ?: continue
                    val parsed = parseStationRecord(ctx, r) ?: continue
                    stations[parsed.first] = parsed.second
                }

                if (amounts.isEmpty()) return "该卡未提供可读的交易明细"

                val sb = StringBuilder()
                for (a in amounts.sortedByDescending { it.first }) {
                    // 站点记录与金额记录的时间可能差几秒，取最近的一条（±120 秒内）
                    val station = stations[a.first] ?: run {
                        val t0 = tsToMillis(a.first)
                        stations.entries
                            .map { e -> Triple(e.value, tsToMillis(e.key), Math.abs(tsToMillis(e.key) - t0)) }
                            .filter { it.third <= 120_000L }
                            .minByOrNull { it.third }?.first
                    }
                    val kind = if (a.second == 0) "进站" else "出站"
                    val money = if (a.second == 0) "—" else "¥%.2f".format(a.second / 100f)
                    sb.append(fmtTs(a.first)).append("  ").append(kind).append("  ")
                        .append(station ?: "未知站点").append("  ").append(money).append("\n")
                }
                if (stations.isEmpty()) sb.append("（该卡未提供站点编码，仅显示时间与金额）\n")
                sb.toString().trimEnd()
            } finally {
                runCatching { iso.close() }
            }
        }.getOrDefault("")
    }

    /** 读一条记录，P2 低三位 4/5 都试 */
    private fun readRec(iso: IsoDep, sfi: Int, rec: Int): ByteArray? {
        for (low in intArrayOf(4, 5)) {
            val p2 = (sfi shl 3) or low
            val r = transceive(iso, byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), p2.toByte(), 0x00)) ?: continue
            if (r.size < 3) continue
            val sw = "%02X%02X".format(r[r.size - 2], r[r.size - 1])
            if (sw != "9000") continue
            val body = r.copyOfRange(0, r.size - 2)
            if (body.isEmpty() || body.all { it == 0.toByte() }) continue
            return body
        }
        return null
    }

    /** 0x18 记录：返回 (时间键 yyyyMMddHHmmss, 金额分, 进/出) */
    private fun parseTradeBody2(body: ByteArray): Triple<String, Int, String>? {
        var t = -1
        for (i in 2 until body.size - 13) {
            if (body[i] == 0x09.toByte() && body[i + 1] == 0x41.toByte() && body[i + 2] == 0x31.toByte()) {
                t = i; break
            }
        }
        if (t < 2) return null
        val amount = ((body[t - 2].toInt() and 0xFF) shl 8) or (body[t - 1].toInt() and 0xFF)
        val date = bcd(body, t + 7, 4)
        val time = bcd(body, t + 11, 3)
        if (date.length != 8 || time.length != 6) return null
        return Triple(date + time, amount, if (amount == 0) "进站" else "出站")
    }

    /** 0x1E 记录：返回 (时间键, 站点名)；站点编码在记录中的位置不固定，逐个偏移试 */
    private fun parseStationRecord(ctx: android.content.Context?, body: ByteArray): Pair<String, String>? {
        if (body.size < 12) return null

        var best: Pair<String, String>? = null
        for (i in 0..(body.size - 8)) {
            val region = bcd(body, i, 2)
            if (region.length != 4) continue
            if (!StationIndex.hasRegion(ctx, region)) continue
            val line = body[i + 4].toInt() and 0xFF
            if (line !in 1..30) continue
            val stB = body[i + 5].toInt() and 0xFF
            val station = (stB shr 4) * 10 + (stB and 0x0F)
            if (station !in 1..99) continue
            val key = region + "%04d".format(line) + "%04d".format(station)
            val name = StationIndex.lookup(ctx, key)
            if (!name.startsWith("未知站点")) {
                val ts = findTs(body) ?: return null
                return ts to name
            }
            if (best == null) {
                val ts = findTs(body) ?: continue
                best = ts to name
            }
        }
        return best
    }

    /** 在记录里找 20YYMMDD + HHmmss */
    private fun findTs(body: ByteArray): String? {
        for (i in 0..(body.size - 7)) {
            val d = bcd(body, i, 4)
            if (d.length != 8 || !d.startsWith("20")) continue
            val mm = d.substring(4, 6).toIntOrNull() ?: continue
            val dd = d.substring(6, 8).toIntOrNull() ?: continue
            if (mm !in 1..12 || dd !in 1..31) continue
            val t = bcd(body, i + 4, 3)
            if (t.length == 6 && t.substring(0, 2).toInt() < 24 && t.substring(2, 4).toInt() < 60) {
                return d + t
            }
        }
        return null
    }

    /** yyyyMMddHHmmss → 毫秒 */
    private fun tsToMillis(ts: String): Long {
        if (ts.length < 14) return Long.MAX_VALUE / 2
        return runCatching {
            val cal = java.util.Calendar.getInstance()
            cal.set(
                ts.substring(0, 4).toInt(), ts.substring(4, 6).toInt() - 1, ts.substring(6, 8).toInt(),
                ts.substring(8, 10).toInt(), ts.substring(10, 12).toInt(), ts.substring(12, 14).toInt()
            )
            cal.timeInMillis
        }.getOrDefault(Long.MAX_VALUE / 2)
    }

    private fun fmtTs(ts: String): String =
        if (ts.length >= 12) ts.substring(4, 6) + "-" + ts.substring(6, 8) + " " +
            ts.substring(8, 10) + ":" + ts.substring(10, 12) else ts

    /**
     * 解析 0x18 交易明细记录。
     * 结构（实测）：
     *   00 | 序号 | 若干 00 | 金额(2 字节 BE, 分) | 09 | 终端号(6 字节 BCD=12 位) | 日期(4 字节 BCD) | 时间(3 字节 BCD)
     */
    private fun parseTradeBody(body: ByteArray): String? {
        var t = -1
        for (i in 2 until body.size - 13) {
            if (body[i] == 0x09.toByte() &&
                body[i + 1] == 0x41.toByte() && body[i + 2] == 0x31.toByte()
            ) { t = i; break }
        }
        if (t < 2) return null

        val amount = ((body[t - 2].toInt() and 0xFF) shl 8) or (body[t - 1].toInt() and 0xFF)
        val terminal = bcd(body, t + 1, 6)
        val date = bcd(body, t + 7, 4)
        val time = bcd(body, t + 11, 3)

        val d = if (date.length == 8) date.substring(4, 6) + "-" + date.substring(6, 8) else date
        val hh = if (time.length == 6) time.substring(0, 2) + ":" + time.substring(2, 4) else time
        val kind = if (amount == 0) "进站" else "出站"
        val moneyStr = if (amount == 0) "—" else "¥%.2f".format(amount / 100f)
        return "$d $hh · $kind · 终端 $terminal · $moneyStr"
    }

    /** 取 BCD 数字串 */
    private fun bcd(b: ByteArray, from: Int, len: Int): String {
        if (from < 0 || from + len > b.size) return ""
        val sb = StringBuilder()
        for (i in from until from + len) sb.append("%02X".format(b[i]))
        return sb.toString()
    }

    /** 从 BCD 数字串里找 20YYMMDD 日期 */
    private fun findDates(digits: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i + 8 <= digits.length) {
            val w = digits.substring(i, i + 8)
            val y = w.substring(0, 4).toIntOrNull()
            val m = w.substring(4, 6).toIntOrNull()
            val d = w.substring(6, 8).toIntOrNull()
            if (y != null && m != null && d != null && y in 2000..2060 && m in 1..12 && d in 1..31) {
                out.add("%04d-%02d-%02d".format(y, m, d))
                i += 8
            } else i++
        }
        return out
    }

    /** 极简 TLV：返回 标签HEX → 值 */
    private fun parseTlvFlat(data: ByteArray): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        var i = 0
        while (i + 1 < data.size) {
            val tagStart = i
            var first = data[i].toInt() and 0xFF
            i++
            if ((first and 0x1F) == 0x1F) {
                while (i < data.size && (data[i].toInt() and 0x80) != 0) i++
                i++
            }
            if (i >= data.size) break
            val tag = data.copyOfRange(tagStart, i).joinToString("") { "%02X".format(it) }
            var len = data[i].toInt() and 0xFF; i++
            if (len == 0x81) { if (i >= data.size) break; len = data[i].toInt() and 0xFF; i++ }
            else if (len == 0x82) {
                if (i + 1 >= data.size) break
                len = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF); i += 2
            }
            if (i + len > data.size) break
            out[tag] = data.copyOfRange(i, i + len)
            if ((first and 0x20) != 0) {
                out.putAll(parseTlvFlat(data.copyOfRange(i, i + len)))
            }
            i += len
        }
        return out
    }

    /** 读交通卡余额（分）；失败返回 -1 */
    private fun readBalanceFen(tag: Tag): Int {
        val iso = IsoDep.get(tag) ?: return -1
        return runCatching {
            iso.connect()
            iso.timeout = 2000
            try {
                for (aid in AIDS) {
                    val sel = transceive(
                        iso,
                        byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, (aid.length / 2).toByte()) + hex(aid) + byteArrayOf(0x00)
                    ) ?: continue
                    if (sel.size < 2) continue
                    val sw = "%02X%02X".format(sel[sel.size - 2], sel[sel.size - 1])
                    if (sw != "9000") continue
                    val r = transceive(iso, byteArrayOf(0x80.toByte(), 0x5C, 0x00, 0x02, 0x04)) ?: continue
                    if (r.size >= 6) {
                        val b = r.copyOfRange(r.size - 6, r.size - 2)
                        return ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or
                            ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
                    }
                }
                -1
            } finally {
                runCatching { iso.close() }
            }
        }.getOrDefault(-1)
    }

    private fun orgCodeFrom(data: ByteArray): String {
        // BCD：每两位十进制压一个字节，机构代码为 4 位属地码 → 2 字节 BCD
        for (i in 0 until data.size - 1) {
            val a = data[i].toInt() and 0xFF
            val b = data[i + 1].toInt() and 0xFF
            val s = "%02X%02X".format(a, b)
            if (s.all { it in '0'..'9' } && s.take(4) in ORG_CITY) return s
        }
        return ""
    }

    private fun transceive(iso: IsoDep, cmd: ByteArray): ByteArray? =
        runCatching { iso.transceive(cmd) }.getOrNull()

    private fun hex(s: String): ByteArray {
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(s[i * 2], 16) shl 4) or Character.digit(s[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    private fun hexStr(b: ByteArray): String = b.joinToString("") { "%02X".format(it) }
}

/** 卡包存储（本地；将来换成云端同步） */
class CardStore(ctx: android.content.Context) {

    private val sp = ctx.getSharedPreferences("metro_cards", android.content.Context.MODE_PRIVATE)

    data class BoundCard(
        val uid: String,
        val kind: String,
        val nickname: String,
        val balance: Int,
        val city: String,
        val currency: String = "CNY",
        val fullNumber: String = "",
        val validUntil: String = "",
        val lastRead: Long = 0L,
        val tradeInfo: String = ""
    )

    fun list(): List<BoundCard> {
        val raw = sp.getString("cards", "[]") ?: "[]"
        val out = ArrayList<BoundCard>()
        runCatching {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    BoundCard(
                        o.optString("uid"), o.optString("kind"), o.optString("nickname"),
                        o.optInt("balance", 0), o.optString("city", ""),
                        o.optString("currency", "CNY"), o.optString("fullNumber", ""),
                        o.optString("validUntil", ""), o.optLong("lastRead", 0L),
                        o.optString("tradeInfo", "")
                    )
                )
            }
        }
        return out
    }

    fun add(c: BoundCard) {
        val all = list().toMutableList()
        if (all.any { it.uid == c.uid }) return
        all.add(c)
        save(all)
    }

    /** 同 UID 覆盖，没有则新增 */
    fun upsert(c: BoundCard) {
        val all = list().toMutableList()
        val i = all.indexOfFirst { it.uid == c.uid }
        if (i >= 0) all[i] = c else all.add(c)
        save(all)
    }

    fun update(c: BoundCard) {
        save(list().map { if (it.uid == c.uid) c else it })
    }

    fun remove(uid: String) {
        save(list().filter { it.uid != uid })
    }

    private fun save(items: List<BoundCard>) {
        val arr = org.json.JSONArray()
        items.forEach {
            val o = org.json.JSONObject()
            o.put("uid", it.uid); o.put("kind", it.kind); o.put("nickname", it.nickname)
            o.put("balance", it.balance); o.put("city", it.city)
            o.put("currency", it.currency); o.put("fullNumber", it.fullNumber)
            o.put("validUntil", it.validUntil); o.put("lastRead", it.lastRead)
            o.put("tradeInfo", it.tradeInfo)
            arr.put(o)
        }
        sp.edit().putString("cards", arr.toString()).apply()
    }
}
