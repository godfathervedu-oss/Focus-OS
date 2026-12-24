package dev.focusos.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.focusos.core.*
import dev.focusos.core.Mode
import dev.focusos.session.SessionSnapshot
import dev.focusos.session.SessionStatus
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(tableName = "app_policy")
data class AppPolicyEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val classified: Boolean,
    val category: String,
    val essential: Boolean,
    val essentialIgnoresNormalLimit: Boolean,
    val unrestrictedInStudy: Boolean,
    val normalLimitEnabled: Boolean,
    val normalDailyLimitMs: Long,
    val studyPermission: String,
    val studyAllowanceMs: Long,
    val guard: String,
    @ColumnInfo(defaultValue = "DEFAULT") val maximumPermission: String = "DEFAULT",
    @ColumnInfo(defaultValue = "") val customCategory: String = "",
)

/** Accountability numbers kept beside the session, so the tested session engine stays unchanged. */
@Entity(tableName = "session_stats")
data class SessionStatsEntity(
    @PrimaryKey val sessionId: String,
    val breakMs: Long = 0,
    val breakStartedAtConsumedMs: Long? = null,
    val aiMs: Long = 0,
    val commMs: Long = 0,
    val measured: Boolean = true,
)

@Entity(tableName = "temp_allowance", primaryKeys = ["dayStartMs", "packageName"])
data class TempAllowanceEntity(val dayStartMs: Long, val packageName: String, val extraMs: Long)

@Entity(tableName = "session")
data class SessionEntity(
    @PrimaryKey val id: String,
    val mode: String,
    val durationMs: Long,
    val startWallMs: Long,
    val consumedMs: Long,
    val checkpointWallMs: Long,
    val checkpointElapsedMs: Long,
    val bootId: Int,
    val status: String,
    val policyVersion: Int,
    val cancelRequestedAtConsumedMs: Long?,
    val endedWallMs: Long?,
)

@Entity(tableName = "pending_change")
data class PendingChangeEntity(@PrimaryKey val packageName: String, val applyAtMs: Long, val policyJson: String)

@Entity(tableName = "change_log")
data class ChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long, val packageName: String, val summary: String, val outcome: String,
)

@Entity(tableName = "install_event")
data class InstallEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long, val packageName: String, val label: String, val kind: String,
)

@Entity(tableName = "channel")
data class ChannelEntity(@PrimaryKey val channelKey: String, val title: String, val url: String, val enabled: Boolean)

@Entity(tableName = "blocked_attempt")
data class BlockedAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long, val packageName: String, val reason: String,
)

fun AppPolicy.toEntity() = AppPolicyEntity(
    packageName, label, classified, category.name, essential, essentialIgnoresNormalLimit,
    unrestrictedInStudy, normalLimitEnabled, normalDailyLimitMs, studyPermission.name, studyAllowanceMs, guard.name, maximumPermission.name, customCategory,
)

fun AppPolicyEntity.toModel() = AppPolicy(
    packageName, label, classified, enumValueOf<AppCategory>(category), essential, essentialIgnoresNormalLimit,
    unrestrictedInStudy, normalLimitEnabled, normalDailyLimitMs, enumValueOf<StudyPermission>(studyPermission),
    studyAllowanceMs, enumValueOf<GuardType>(guard), enumValueOf<StudyPermission>(maximumPermission), customCategory,
)

fun SessionSnapshot.toEntity() = SessionEntity(
    id, mode.name, durationMs, startWallMs, consumedMs, checkpointWallMs, checkpointElapsedMs, bootId,
    status.name, policyVersion, cancelRequestedAtConsumedMs, endedWallMs,
)

fun SessionEntity.toSnapshot() = SessionSnapshot(
    id = id, mode = enumValueOf<Mode>(mode), durationMs = durationMs, startWallMs = startWallMs,
    consumedMs = consumedMs, checkpointWallMs = checkpointWallMs, checkpointElapsedMs = checkpointElapsedMs,
    bootId = bootId, status = enumValueOf<SessionStatus>(status), policyVersion = policyVersion,
    cancelRequestedAtConsumedMs = cancelRequestedAtConsumedMs, endedWallMs = endedWallMs,
)

object PolicyCodec {
    fun encode(p: AppPolicy): String = JSONObject().apply {
        put("packageName", p.packageName); put("label", p.label); put("classified", p.classified)
        put("category", p.category.name); put("essential", p.essential)
        put("essentialIgnoresNormalLimit", p.essentialIgnoresNormalLimit)
        put("unrestrictedInStudy", p.unrestrictedInStudy); put("normalLimitEnabled", p.normalLimitEnabled)
        put("normalDailyLimitMs", p.normalDailyLimitMs); put("studyPermission", p.studyPermission.name)
        put("studyAllowanceMs", p.studyAllowanceMs); put("guard", p.guard.name)
        put("maximumPermission", p.maximumPermission.name); put("customCategory", p.customCategory)
    }.toString()

    fun decode(s: String): AppPolicy = JSONObject(s).let {
        AppPolicy(
            packageName = it.getString("packageName"), label = it.getString("label"),
            classified = it.getBoolean("classified"), category = enumValueOf<AppCategory>(it.getString("category")),
            essential = it.getBoolean("essential"),
            essentialIgnoresNormalLimit = it.getBoolean("essentialIgnoresNormalLimit"),
            unrestrictedInStudy = it.getBoolean("unrestrictedInStudy"),
            normalLimitEnabled = it.getBoolean("normalLimitEnabled"),
            normalDailyLimitMs = it.getLong("normalDailyLimitMs"),
            studyPermission = enumValueOf<StudyPermission>(it.getString("studyPermission")),
            studyAllowanceMs = it.getLong("studyAllowanceMs"), guard = enumValueOf<GuardType>(it.getString("guard")),
            maximumPermission = enumValueOf<StudyPermission>(it.optString("maximumPermission", "DEFAULT")),
            customCategory = it.optString("customCategory", ""),
        )
    }
}

@Dao
interface FocusDao {
    // --- app policies ---
    @Query("SELECT * FROM app_policy ORDER BY label COLLATE NOCASE") fun observePolicies(): Flow<List<AppPolicyEntity>>
    @Query("SELECT packageName FROM app_policy") suspend fun knownPackages(): List<String>
    @Query("SELECT * FROM app_policy WHERE packageName = :pkg") suspend fun policy(pkg: String): AppPolicyEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPoliciesIfAbsent(items: List<AppPolicyEntity>)
    @Upsert suspend fun upsertPolicy(item: AppPolicyEntity)
    @Query("DELETE FROM app_policy WHERE packageName IN (:packages)") suspend fun deletePolicies(packages: List<String>)
    @Query("DELETE FROM app_policy") suspend fun clearPolicies()

    // --- sessions ---
    @Query("SELECT * FROM session ORDER BY startWallMs DESC LIMIT 1") fun observeLatestSession(): Flow<SessionEntity?>
    @Query("SELECT * FROM session ORDER BY startWallMs DESC LIMIT 1") suspend fun latestSession(): SessionEntity?
    @Query("SELECT * FROM session ORDER BY startWallMs DESC LIMIT 500") fun observeSessions(): Flow<List<SessionEntity>>
    @Upsert suspend fun upsertSession(e: SessionEntity)

    @Query("SELECT * FROM session_stats") fun observeStats(): Flow<List<SessionStatsEntity>>
    @Query("SELECT * FROM session_stats WHERE sessionId = :id") suspend fun stats(id: String): SessionStatsEntity?
    @Upsert suspend fun upsertStats(e: SessionStatsEntity)
    @Query("DELETE FROM session WHERE status != 'ACTIVE'") suspend fun deleteEndedSessions()
    @Query("DELETE FROM session_stats WHERE sessionId NOT IN (SELECT id FROM session)") suspend fun pruneStats()
    @Query("SELECT * FROM temp_allowance") fun observeTemp(): Flow<List<TempAllowanceEntity>>
    @Query("SELECT * FROM temp_allowance WHERE dayStartMs = :day AND packageName = :pkg") suspend fun temp(day: Long, pkg: String): TempAllowanceEntity?
    @Upsert suspend fun upsertTemp(e: TempAllowanceEntity)

    // --- pending (cooldown) changes + change log ---
    @Query("SELECT * FROM pending_change ORDER BY applyAtMs") fun observePending(): Flow<List<PendingChangeEntity>>
    @Query("SELECT * FROM pending_change") suspend fun pending(): List<PendingChangeEntity>
    @Upsert suspend fun upsertPending(e: PendingChangeEntity)
    @Query("DELETE FROM pending_change WHERE packageName = :pkg") suspend fun deletePending(pkg: String)
    @Insert suspend fun insertLog(e: ChangeLogEntity)
    @Query("SELECT * FROM change_log ORDER BY timeMs DESC LIMIT 60") fun observeLog(): Flow<List<ChangeLogEntity>>

    // --- installs, channels, blocked attempts ---
    @Insert suspend fun insertInstall(e: InstallEventEntity)
    @Query("SELECT * FROM install_event ORDER BY timeMs DESC LIMIT 60") fun observeInstalls(): Flow<List<InstallEventEntity>>
    @Query("SELECT * FROM channel ORDER BY title COLLATE NOCASE") fun observeChannels(): Flow<List<ChannelEntity>>
    @Upsert suspend fun upsertChannel(e: ChannelEntity)
    @Query("DELETE FROM channel WHERE channelKey = :key") suspend fun deleteChannel(key: String)
    @Insert suspend fun insertAttempt(e: BlockedAttemptEntity)
    @Query("SELECT COUNT(*) FROM blocked_attempt WHERE timeMs >= :since") suspend fun attemptsSince(since: Long): Int
}

@Database(
    entities = [AppPolicyEntity::class, SessionEntity::class, PendingChangeEntity::class, ChangeLogEntity::class,
        InstallEventEntity::class, ChannelEntity::class, BlockedAttemptEntity::class,
        SessionStatsEntity::class, TempAllowanceEntity::class],
    version = 3, exportSchema = false,
)
abstract class FocusDatabase : RoomDatabase() { abstract fun dao(): FocusDao }

/** v2 → v3 only adds columns and tables; nothing the user configured is lost. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE app_policy ADD COLUMN maximumPermission TEXT NOT NULL DEFAULT 'DEFAULT'")
        db.execSQL("ALTER TABLE app_policy ADD COLUMN customCategory TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE TABLE IF NOT EXISTS `session_stats` (`sessionId` TEXT NOT NULL, `breakMs` INTEGER NOT NULL, `breakStartedAtConsumedMs` INTEGER, `aiMs` INTEGER NOT NULL, `commMs` INTEGER NOT NULL, `measured` INTEGER NOT NULL, PRIMARY KEY(`sessionId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `temp_allowance` (`dayStartMs` INTEGER NOT NULL, `packageName` TEXT NOT NULL, `extraMs` INTEGER NOT NULL, PRIMARY KEY(`dayStartMs`, `packageName`))")
    }
}
