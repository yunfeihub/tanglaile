package com.tanglaile.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// 备份格式的兼容性：新格式带体检，旧格式没有；照片永远不进备份
class BackupTest {

    private val password = "药盒里的密码".toCharArray()

    private val records = listOf(
        DoseRecord("2026-11-30", 0, "LATE", 1355, "FORGOT"),
        DoseRecord("2026-12-01", 1, "TAKEN", 1320, null),
    )

    private val regimens = listOf(
        Regimen("2026-11-25", "替拉依", 3, "1320", "tly", "TDF,3TC,EFV", "3")
    )

    private val checkups = listOf(
        Backup.CheckupBackup(
            date = "2026-11-02",
            institution = "市三院",
            note = "换药后第一次",
            createdAt = 1730500000000L,
            values = listOf(
                Backup.ValueBackup("viral_load", 19.0, "19", "拷贝/mL", null, null, "< 20", false, false),
                Backup.ValueBackup("urine_protein", null, "阴性", "", null, null, "阴性", false, true),
            ),
        )
    )

    @Test
    fun roundtripKeepsCheckupsAndNextVisit() {
        val file = Backup.encrypt(
            startDate = "2026-11-01",
            exportedAt = "2026-12-01 10:00",
            records = records,
            regimens = regimens,
            checkups = checkups,
            nextCheckupDate = "2026-12-15",
            nextCheckupItems = "病载 + CD4",
            hint = "家里的老地方",
            password = password,
        )
        val p = Backup.decrypt(file, password)!!
        assertEquals(
            Backup.Payload(
                startDate = "2026-11-01",
                records = records,
                regimens = regimens,
                checkups = checkups,
                nextCheckupDate = "2026-12-15",
                nextCheckupItems = "病载 + CD4",
            ),
            p
        )
    }

    // v2 及更早的备份没有体检字段：解出来是空的，导入时就不动本机体检
    @Test
    fun oldBackupWithoutCheckupsDecryptsToEmpty() {
        val old = """
            {"version":2,"startDate":"2026-01-01","records":[
              {"date":"2026-01-02","slot":0,"status":"TAKEN","minute":1320,"reason":null}
            ],"regimens":[]}
        """.trimIndent()
        val p = Backup.decrypt(seal(old), password)!!
        assertEquals(1, p.records.size)
        assertTrue(p.checkups.isEmpty())
        assertNull(p.nextCheckupDate)
        assertEquals("", p.nextCheckupItems)
    }

    @Test
    fun wrongPasswordReturnsNull() {
        val file = Backup.encrypt(
            "2026-11-01", "2026-12-01 10:00", records, regimens, checkups,
            "2026-12-15", "病载 + CD4", "提示", password
        )
        assertNull(Backup.decrypt(file, "另一组密码".toCharArray()))
    }

    // 测试侧用同一套 KDF 造一份旧版信封
    private fun seal(payloadJson: String): String {
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 1).toByte() }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password, salt, 200_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(payloadJson.toByteArray(Charsets.UTF_8))
        val b64 = Base64.getEncoder()
        return JSONObject()
            .put("app", "tanglaile")
            .put("version", 1)
            .put("hint", "老备份")
            .put("iterations", 200_000)
            .put("salt", b64.encodeToString(salt))
            .put("iv", b64.encodeToString(iv))
            .put("data", b64.encodeToString(ct))
            .toString()
    }
}
