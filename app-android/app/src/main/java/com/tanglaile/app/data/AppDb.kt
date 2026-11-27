package com.tanglaile.app.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.KeyStore
import java.security.SecureRandom
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Database(
    entities = [DoseRecord::class, Regimen::class, CheckupRecord::class, CheckupValue::class],
    version = 5,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun doseDao(): DoseDao
    abstract fun regimenDao(): RegimenDao
    abstract fun checkupDao(): CheckupDao

    companion object {
        @Volatile private var instance: AppDb? = null

        fun get(context: Context): AppDb = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

        // v2：体检归档与指标行；不删任何既有服药记录
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `checkup_records` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`date` TEXT NOT NULL, `institution` TEXT NOT NULL, `note` TEXT NOT NULL, " +
                        "`photoPath` TEXT, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `checkup_values` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`recordId` INTEGER NOT NULL, `metricKey` TEXT NOT NULL, " +
                        "`valueNum` REAL, `valueText` TEXT NOT NULL, `unit` TEXT NOT NULL, " +
                        "`refLow` REAL, `refHigh` REAL, `refText` TEXT NOT NULL, " +
                        "`abnormal` INTEGER NOT NULL, `pending` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`recordId`) REFERENCES `checkup_records`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_checkup_values_recordId` ON `checkup_values` (`recordId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_checkup_values_metricKey` ON `checkup_values` (`metricKey`)")
            }
        }

        // v3：漏服 / 延迟的原因；只加一列，旧记录原因空着，状态与时间戳原样保留
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `dose_records` ADD COLUMN `reason` TEXT")
            }
        }

        // v4：一天多剂——dose_records 主键改为 (date, slot)，旧记录一律记为第 1 剂；
        // 新增 regimens（方案历史，带生效日）。旧记录的状态 / 时间 / 原因原样保留
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_records_new` (" +
                        "`date` TEXT NOT NULL, `slot` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                        "`takenMinuteOfDay` INTEGER, `reason` TEXT, PRIMARY KEY(`date`, `slot`))"
                )
                db.execSQL(
                    "INSERT INTO `dose_records_new` (`date`,`slot`,`status`,`takenMinuteOfDay`,`reason`) " +
                        "SELECT `date`, 0, `status`, `takenMinuteOfDay`, `reason` FROM `dose_records`"
                )
                db.execSQL("DROP TABLE `dose_records`")
                db.execSQL("ALTER TABLE `dose_records_new` RENAME TO `dose_records`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `regimens` (" +
                        "`effectiveFrom` TEXT NOT NULL, `drugName` TEXT NOT NULL, " +
                        "`pills` INTEGER NOT NULL, `slotTimes` TEXT NOT NULL, PRIMARY KEY(`effectiveFrom`))"
                )
            }
        }

        // v5：方案加预设键、成分、每剂片数；旧行留空，读取时按名字精确回填或当自定义
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `regimens` ADD COLUMN `presetKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `regimens` ADD COLUMN `components` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `regimens` ADD COLUMN `slotPills` TEXT NOT NULL DEFAULT ''")
            }
        }

        private fun build(context: Context): AppDb {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, AppDb::class.java, "tanglaile.db")
                .openHelperFactory(SupportOpenHelperFactory(DbKey.get(context)))
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
        }
    }
}

// 数据库口令：随机 32 字节，用 Android Keystore 里的 AES 密钥包好后存偏好；换机/清数据即不可解
object DbKey {
    private const val PREFS = "meta"
    private const val KEY_WRAPPED = "db_key"
    private const val KEY_IV = "db_iv"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "db_kek"

    fun get(context: Context): ByteArray {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wrapped = p.getString(KEY_WRAPPED, null)
        if (wrapped == null) {
            val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, kek())
            p.edit()
                .putString(KEY_WRAPPED, Base64.encodeToString(cipher.doFinal(raw), Base64.NO_WRAP))
                .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .apply()
            return raw
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = Base64.decode(p.getString(KEY_IV, "").orEmpty(), Base64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, kek(), GCMParameterSpec(128, iv))
        return cipher.doFinal(Base64.decode(wrapped, Base64.NO_WRAP))
    }

    private fun kek(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}

// 开始使用日：首次启动写入当天，月历下界与统计分母都从这天算起
// 计划服药时间（分钟）：提醒调度、按时窗口、页面文案都只读这一处
object Meta {
    private const val PREFS = "meta"
    private const val KEY_START = "start_date"
    private const val KEY_PLAN = "plan_minute"

    const val DEFAULT_PLAN_MINUTE = 22 * 60

    fun startDate(context: Context): LocalDate {
        val p: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = p.getString(KEY_START, null)
        if (s != null) return LocalDate.parse(s)
        val today = LocalDate.now()
        p.edit().putString(KEY_START, today.toString()).apply()
        return today
    }

    fun setStartDate(context: Context, date: LocalDate) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_START, date.toString())
            .apply()
    }

    fun planMinute(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_PLAN, DEFAULT_PLAN_MINUTE)

    fun setPlanMinute(context: Context, minute: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_PLAN, minute)
            .apply()
    }

    fun planText(context: Context): String {
        val m = planMinute(context)
        return "%02d:%02d".format(m / 60, m % 60)
    }
}
