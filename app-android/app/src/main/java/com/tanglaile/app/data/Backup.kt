package com.tanglaile.app.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// 备份文件 = 明文头（版本 / 密码提示 / 盐 / IV）+ AES-256-GCM 密文。
// 头里没有任何健康信息；密码只存在用户脑子里，忘了就解不开。
object Backup {
    private const val APP_TAG = "tanglaile"
    private const val ITERATIONS = 200_000
    private const val KEY_BITS = 256

    data class Payload(
        val startDate: String,
        val records: List<DoseRecord>,
        val regimens: List<Regimen> = emptyList(),
    )

    // 只读明文头里的提示；不是糖来了的备份则返回 null
    fun hint(file: String): String? = try {
        val o = JSONObject(file)
        if (o.optString("app") != APP_TAG) null else o.optString("hint")
    } catch (e: Exception) {
        null
    }

    fun encrypt(
        startDate: String,
        exportedAt: String,
        records: List<DoseRecord>,
        regimens: List<Regimen>,
        hint: String,
        password: CharArray
    ): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val payload = JSONObject()
            .put("version", 2)
            .put("startDate", startDate)
            .put("exportedAt", exportedAt)
            .put("records", JSONArray().apply {
                records.forEach { r ->
                    put(
                        JSONObject()
                            .put("date", r.date)
                            .put("slot", r.slot)
                            .put("status", r.status)
                            .put("minute", r.takenMinuteOfDay ?: JSONObject.NULL)
                            .put("reason", r.reason ?: JSONObject.NULL)
                    )
                }
            })
            .put("regimens", JSONArray().apply {
                regimens.forEach { r ->
                    put(
                        JSONObject()
                            .put("effectiveFrom", r.effectiveFrom)
                            .put("drugName", r.drugName)
                            .put("pills", r.pills)
                            .put("slotTimes", r.slotTimes)
                            .put("presetKey", r.presetKey)
                            .put("components", r.components)
                            .put("slotPills", r.slotPills)
                    )
                }
            })
            .toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(derive(password, salt, ITERATIONS), "AES"),
            GCMParameterSpec(128, iv)
        )
        val ct = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", APP_TAG)
            .put("version", 1)
            .put("hint", hint)
            .put("kdf", "PBKDF2-SHA256")
            .put("iterations", ITERATIONS)
            .put("salt", b64(salt))
            .put("iv", b64(iv))
            .put("data", b64(ct))
            .toString()
    }

    // 密码错 / 文件损坏都返回 null（GCM 校验失败即视为解不开）
    fun decrypt(file: String, password: CharArray): Payload? = try {
        val o = JSONObject(file)
        if (o.optString("app") != APP_TAG) null else {
            val salt = Base64.decode(o.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(o.getString("iv"), Base64.NO_WRAP)
            val iterations = o.optInt("iterations", ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(derive(password, salt, iterations), "AES"),
                GCMParameterSpec(128, iv)
            )
            val pt = cipher.doFinal(Base64.decode(o.getString("data"), Base64.NO_WRAP))
            val p = JSONObject(String(pt, Charsets.UTF_8))
            val arr = p.optJSONArray("records") ?: JSONArray()
            val records = buildList {
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    add(
                        DoseRecord(
                            date = r.getString("date"),
                            // 旧备份（v1）一天一剂：读成第 1 剂
                            slot = r.optInt("slot", 0),
                            status = r.optString("status", "TAKEN"),
                            takenMinuteOfDay = if (r.has("minute") && !r.isNull("minute")) r.getInt("minute") else null,
                            // 旧备份没有 reason 字段：读成空，不替用户补
                            reason = if (r.has("reason") && !r.isNull("reason")) r.getString("reason") else null
                        )
                    )
                }
            }
            val regs = p.optJSONArray("regimens") ?: JSONArray()
            val regimens = buildList {
                for (i in 0 until regs.length()) {
                    val r = regs.getJSONObject(i)
                    add(
                        Regimen(
                            effectiveFrom = r.getString("effectiveFrom"),
                            drugName = r.optString("drugName", "替拉依"),
                            pills = r.optInt("pills", 3),
                            slotTimes = r.optString("slotTimes", (22 * 60).toString()),
                            presetKey = r.optString("presetKey", ""),
                            components = r.optString("components", ""),
                            slotPills = r.optString("slotPills", ""),
                        )
                    )
                }
            }
            Payload(p.optString("startDate"), records, regimens)
        }
    } catch (e: Exception) {
        null
    }

    // 密码不限字符（汉字、emoji 都行）。首尾空格忽略、全角按半角算（NFKC），
    // 换机重输时不至于因为输入法差异解不开；导出和导入用同一套归一化。
    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val normalized = Normalizer.normalize(String(password).trim(), Normalizer.Form.NFKC).toCharArray()
        val spec = PBEKeySpec(normalized, salt, iterations, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
}
