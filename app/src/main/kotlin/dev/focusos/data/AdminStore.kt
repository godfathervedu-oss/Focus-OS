package dev.focusos.data

import android.content.Context
import dev.focusos.config.AdminRecord
import dev.focusos.config.AdminSecurity
import dev.focusos.config.AuthResult
import dev.focusos.engine.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Stores only salted hashes and rate-limit counters, in a private file excluded from backup. */
class AdminStore(private val context: Context) : AdministratorSecurityRepository {
    private val file = context.getSharedPreferences("focusos_admin", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    private val mutex = Mutex()
    override val record: StateFlow<AdminRecord> = state

    private fun load(): AdminRecord {
        val old = context.getSharedPreferences("focusos_settings", Context.MODE_PRIVATE)   // v0.2 PIN, if any
        fun s(k: String) = file.getString(k, null) ?: old.getString(k, "") ?: ""
        return AdminRecord(
            s("pinSalt"), s("pinHash"), s("recoverySalt"), s("recoveryHash"), file.getInt("fails", 0),
            file.getLong("lockMs", 0), file.getLong("lockWallMs", 0), file.getLong("lockElapsedMs", 0), file.getInt("lockBootId", 0),
        )
    }

    private fun save(r: AdminRecord) {
        // commit(): a failed attempt must be on disk before the app can be killed, or the rate limit could be skipped.
        file.edit().putString("pinSalt", r.pinSalt).putString("pinHash", r.pinHash)
            .putString("recoverySalt", r.recoverySalt).putString("recoveryHash", r.recoveryHash)
            .putInt("fails", r.fails).putLong("lockMs", r.lockMs).putLong("lockWallMs", r.lockWallMs)
            .putLong("lockElapsedMs", r.lockElapsedMs).putInt("lockBootId", r.lockBootId).commit()
        state.value = r
    }

    private suspend fun run(op: (AdminRecord) -> Pair<AdminRecord, AuthResult>): AuthResult =
        withContext(Dispatchers.Default) { mutex.withLock { val (r, res) = op(state.value); save(r); res } }

    override suspend fun create(pin: String, confirm: String): Pair<AuthResult, String?> = withContext(Dispatchers.Default) {
        mutex.withLock { val (r, out) = AdminSecurity.create(state.value, pin, confirm); save(r); out }
    }
    override suspend fun verify(pin: String) = run { AdminSecurity.verify(it, pin, Platform.clock(context)) }
    override suspend fun change(current: String, pin: String, confirm: String) =
        run { AdminSecurity.change(it, current, pin, confirm, Platform.clock(context)) }
    override suspend fun recover(code: String, pin: String, confirm: String) =
        run { AdminSecurity.recover(it, code, pin, confirm, Platform.clock(context)) }
    override suspend fun remove(current: String) = run {
        val (r, res) = AdminSecurity.verify(it, current, Platform.clock(context))
        (if (res == AuthResult.Ok) AdminRecord() else r) to res
    }
}
