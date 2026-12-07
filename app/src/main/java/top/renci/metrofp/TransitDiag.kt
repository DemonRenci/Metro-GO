package top.renci.metrofp

import android.nfc.Tag
import android.nfc.tech.IsoDep

/** 交易记录诊断：枚举 AID 与文件，报告返回码，用于定位"为什么读不到记录" */
object TransitDiag {

    private val AIDS = listOf(
        "A000000632010105", "A000000632010106", "A0000006320101",
        "A00000000386980701", "1PAY.SYS.DDF01"
    )

    private fun hex(s: String): ByteArray {
        val c = s.replace(" ", "")
        return ByteArray(c.length / 2) { i -> c.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun sw(r: ByteArray): String =
        if (r.size < 2) "长度不足" else "%02X%02X".format(r[r.size - 2].toInt() and 0xFF, r[r.size - 1].toInt() and 0xFF)

    private fun hexs(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it) }

    /** 极简 TLV */
    private fun tlv(data: ByteArray): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        var i = 0
        while (i + 1 < data.size) {
            val start = i
            val first = data[i].toInt() and 0xFF
            i++
            if ((first and 0x1F) == 0x1F) {
                while (i < data.size && (data[i].toInt() and 0x80) != 0) i++
                i++
            }
            if (i >= data.size) break
            val tag = data.copyOfRange(start, i).joinToString("") { "%02X".format(it) }
            var len = data[i].toInt() and 0xFF; i++
            if (len == 0x81) { if (i >= data.size) break; len = data[i].toInt() and 0xFF; i++ }
            if (i + len > data.size) break
            val v = data.copyOfRange(i, i + len)
            out[tag] = v
            if ((first and 0x20) != 0) out.putAll(tlv(v))
            i += len
        }
        return out
    }

    fun diagnose(tag: Tag): String {
        val iso = IsoDep.get(tag) ?: return "这张卡不是 CPU 卡（无 ISO-DEP），没有 AID/文件概念"
        val sb = StringBuilder()
        sb.appendLine("UID " + tag.id.joinToString("") { "%02X".format(it) })
        return runCatching {
            iso.connect()
            iso.timeout = 1500
            try {
                val aids = LinkedHashSet<String>()

                for (aid in AIDS) {
                    val r = runCatching { iso.transceive(hex("00A40400" + "%02X".format(aid.length / 2) + aid)) }.getOrNull()
                    val s = if (r == null) "无响应" else sw(r)
                    sb.appendLine("SELECT $aid → $s")
                    if (s == "9000" && aid != "1PAY.SYS.DDF01") aids.add(aid)
                }

                sb.appendLine()
                val pse = runCatching { iso.transceive(hex("00A404000E315041592E5359532E444446303100")) }.getOrNull()
                if (pse != null && sw(pse) == "9000") {
                    sb.appendLine("PSE 可选中，读目录：")
                    for (rec in 1..6) {
                        val r = runCatching { iso.transceive(hex("00B2%02X0C00".format(rec))) }.getOrNull() ?: break
                        if (sw(r) != "9000") break
                        val body = r.copyOfRange(0, r.size - 2)
                        if (body.isEmpty()) continue
                        tlv(body)["4F"]?.let {
                            val a = it.joinToString("") { b -> "%02X".format(b) }
                            aids.add(a)
                            sb.appendLine("   目录 AID: $a")
                        }
                    }
                } else {
                    sb.appendLine("PSE 不可用（" + (if (pse == null) "无响应" else sw(pse)) + "）")
                }

                sb.appendLine()
                if (aids.isEmpty()) {
                    sb.appendLine("✗ 没有可用 AID")
                    return@runCatching sb.toString().trimEnd()
                }

                for (aid in aids) {
                    sb.appendLine("=== AID $aid ===")
                    val sel = runCatching { iso.transceive(hex("00A40400" + "%02X".format(aid.length / 2) + aid)) }.getOrNull()
                    if (sel == null || sw(sel) != "9000") { sb.appendLine("  选择失败"); continue }
                    var hit = 0
                    val stat = LinkedHashMap<String, Int>()
                    for (sfi in 1..20) for (rec in 1..6) for (flag in intArrayOf(4, 0)) {
                        val p2 = (sfi shl 3) or flag
                        val r = runCatching { iso.transceive(hex("00B2%02X%02X00".format(rec, p2))) }.getOrNull() ?: continue
                        val s = sw(r)
                        stat[s] = (stat[s] ?: 0) + 1
                        if (s == "9000") {
                            val body = r.copyOfRange(0, r.size - 2)
                            if (body.isNotEmpty() && body.any { it != 0.toByte() }) {
                                hit++
                                if (hit <= 5) sb.appendLine("  REC SFI$sfi/$rec P2=${"%02X".format(p2)}: " + hexs(body.take(24).toByteArray()))
                            }
                        }
                    }
                    // READ BINARY：ISO7816-4 编码 P1 = 0x80 | SFI<<3，CLA 00 与 80 都试
                    for (sfi in 1..20) for (cla in listOf("00", "80")) {
                        val r = runCatching { iso.transceive(hex(cla + "B0%02X%02X00".format(0x80 or (sfi shl 3), 0))) }.getOrNull() ?: continue
                        val s = sw(r)
                        stat[s] = (stat[s] ?: 0) + 1
                        if (s == "9000") {
                            val body = r.copyOfRange(0, r.size - 2)
                            val nonZero = body.any { it != 0.toByte() }
                            if (nonZero) hit++
                            sb.appendLine(
                                "  BIN(CLA=$cla) SFI$sfi len=${body.size} ${if (nonZero) "" else "[全零] "}" +
                                    hexs(body.take(16).toByteArray())
                            )
                        }
                    }
                    // READ RECORD 也补 CLA=80
                    for (sfi in 1..20) for (rec in 1..6) {
                        val r = runCatching { iso.transceive(hex("80B2%02X%02X00".format(rec, (sfi shl 3) or 4))) }.getOrNull() ?: continue
                        val s = sw(r)
                        stat["80:$s"] = (stat["80:$s"] ?: 0) + 1
                        if (s == "9000") {
                            val body = r.copyOfRange(0, r.size - 2)
                            if (body.isNotEmpty() && body.any { it != 0.toByte() }) {
                                hit++
                                if (hit <= 8) sb.appendLine("  REC80 SFI$sfi/$rec: " + hexs(body.take(24).toByteArray()))
                            }
                        }
                    }
                    sb.appendLine("  非空命中: $hit")
                    sb.appendLine("  返回码: " + stat.entries.joinToString(", ") { "${it.key}×${it.value}" })
                }
                sb.toString().trimEnd()
            } finally {
                runCatching { iso.close() }
            }
        }.getOrElse { sb.appendLine("异常: ${it.message}").toString() }
    }
}
