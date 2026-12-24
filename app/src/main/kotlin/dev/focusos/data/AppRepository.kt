package dev.focusos.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import dev.focusos.core.AppPolicy
import dev.focusos.core.SeedCatalog
import dev.focusos.policy.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class DiscoveredApp(val packageName: String, val label: String)

class AppRepository(private val context: Context, private val dao: FocusDao) {

    fun observeApps(): Flow<List<AppPolicy>> = dao.observePolicies().map { l -> l.map { it.toModel() } }

    /**
     * Discovers launchable apps. New apps get the seed suggestion or are stored UNCLASSIFIED (pending → blocked in Study).
     * After the first run, newly seen apps are written to the install history. User choices are never overwritten.
     */
    suspend fun syncInstalledApps() = withContext(Dispatchers.IO) {
        val installed = discover()
        val known = dao.knownPackages().toSet()
        val fresh = installed.filter { it.packageName !in known }
        dao.insertPoliciesIfAbsent(fresh.map { (SeedCatalog.suggest(it.packageName, it.label) ?: AppPolicy(it.packageName, it.label)).toEntity() })
        if (known.isNotEmpty()) fresh.forEach { dao.insertInstall(InstallEventEntity(timeMs = System.currentTimeMillis(), packageName = it.packageName, label = it.label, kind = "INSTALLED")) }
        val gone = known - installed.map { it.packageName }.toSet()
        if (gone.isNotEmpty()) dao.deletePolicies(gone.toList())
    }

    /** Called by the live PACKAGE_ADDED / REPLACED / REMOVED receiver. */
    suspend fun onPackageEvent(pkg: String, kind: String) = withContext(Dispatchers.IO) {
        if (pkg == context.packageName) return@withContext
        val label = discover().firstOrNull { it.packageName == pkg }?.label ?: pkg
        dao.insertInstall(InstallEventEntity(timeMs = System.currentTimeMillis(), packageName = pkg, label = label, kind = kind))
        if (kind == "REMOVED") dao.deletePolicies(listOf(pkg)) else syncInstalledApps()
    }

    /** Applies the edit rules (lock, cooldown for loosening, change log). */
    suspend fun applyEdit(old: AppPolicy, new: AppPolicy, cfg: Cfg, locked: Boolean): EditResult {
        val now = System.currentTimeMillis()
        val r = LimitEditEngine.propose(old, new, now, LimitEditConfig(cfg.looseningCooldownMin * 60_000L), locked)
        when (r) {
            is EditResult.Applied -> {
                dao.upsertPolicy(r.policy.toEntity()); dao.deletePending(old.packageName)
                dao.insertLog(ChangeLogEntity(timeMs = now, packageName = old.packageName, summary = "${new.label}: ${r.record.summary}", outcome = r.record.outcome.name))
            }
            is EditResult.Scheduled -> {
                dao.upsertPending(PendingChangeEntity(old.packageName, r.applyAtMs, PolicyCodec.encode(r.policy)))
                dao.insertLog(ChangeLogEntity(timeMs = now, packageName = old.packageName, summary = "${new.label}: ${r.record.summary}", outcome = r.record.outcome.name))
            }
            else -> {}
        }
        return r
    }

    suspend fun applyDuePending(locked: Boolean) {
        if (locked) return
        val now = System.currentTimeMillis()
        val due = LimitEditEngine.dueChanges(dao.pending().map { PendingChange(it.packageName, it.applyAtMs, PolicyCodec.decode(it.policyJson)) }, now)
        for (c in due) {
            dao.upsertPolicy(c.policy.toEntity()); dao.deletePending(c.packageName)
            dao.insertLog(ChangeLogEntity(timeMs = now, packageName = c.packageName, summary = "${c.policy.label}: cooldown finished, change applied", outcome = Outcome.APPLIED.name))
        }
    }

    suspend fun cancelPending(pkg: String, label: String) {
        dao.deletePending(pkg)
        dao.insertLog(ChangeLogEntity(timeMs = System.currentTimeMillis(), packageName = pkg, summary = "$label: scheduled change cancelled", outcome = Outcome.CANCELLED.name))
    }

    /** Safe policy reset: drops every classification/limit and re-seeds the suggestions. */
    suspend fun resetToDefaults() {
        dao.clearPolicies()
        syncInstalledApps()
        dao.insertLog(ChangeLogEntity(timeMs = System.currentTimeMillis(), packageName = "*", summary = "All app policies reset to defaults", outcome = Outcome.APPLIED.name))
    }

    @Suppress("DEPRECATION")
    private fun discover(): List<DiscoveredApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val results: List<ResolveInfo> =
            if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            else pm.queryIntentActivities(intent, 0)
        return results.filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { DiscoveredApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
    }
}
