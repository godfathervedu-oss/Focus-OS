package dev.focusos.config

import dev.focusos.session.Clock
import dev.focusos.session.PinHasher
import java.security.SecureRandom

/** What is persisted: salted PBKDF2 hashes and the rate-limit counters. Never a PIN or recovery code. */
data class AdminRecord(
    val pinSalt: String = "", val pinHash: String = "",
    val recoverySalt: String = "", val recoveryHash: String = "",
    val fails: Int = 0,
    val lockMs: Long = 0, val lockWallMs: Long = 0, val lockElapsedMs: Long = 0, val lockBootId: Int = 0,
) {
    val hasPin get() = pinHash.isNotEmpty()
}

sealed interface AuthResult {
    data object Ok : AuthResult
    data class Wrong(val triesLeft: Int) : AuthResult
    data class LockedOut(val waitMs: Long) : AuthResult
    data class Invalid(val message: String) : AuthResult
}

/** Pure operations: each returns the record to persist together with the outcome. */
object AdminSecurity {
    const val FREE_TRIES = 5
    private const val BASE_LOCK_MS = 30_000L
    private const val MAX_LOCK_MS = 15 * 60_000L
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"   // no 0/O or 1/I

    /** Remaining lockout. Same boot uses elapsed time, so changing the phone's clock does not help. */
    fun lockRemainingMs(r: AdminRecord, now: Clock): Long {
        if (r.lockMs <= 0) return 0
        val passed = if (now.bootId == r.lockBootId && now.elapsedMs >= r.lockElapsedMs) now.elapsedMs - r.lockElapsedMs
        else maxOf(0L, now.wallMs - r.lockWallMs)
        return (r.lockMs - passed).coerceIn(0, r.lockMs)
    }

    fun newRecoveryCode(): String {
        val rnd = SecureRandom()
        return (1..12).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("").chunked(4).joinToString("-")
    }

    private fun normalizeCode(c: String) = c.uppercase().filter { it in ALPHABET }

    /** PinHasher only hashes digit PINs through verify(), so recovery codes are compared by hash directly. */
    private fun codeMatches(code: String, r: AdminRecord) =
        r.recoveryHash.isNotEmpty() && PinHasher.hashHex(normalizeCode(code).ifEmpty { "-" }, r.recoverySalt) == r.recoveryHash

    private fun problem(pin: String, confirm: String): String? = when {
        !PinHasher.isValidPin(pin) -> "Use 4 to 12 digits."
        pin != confirm -> "The two PINs don't match."
        else -> null
    }

    private fun withPin(r: AdminRecord, pin: String): AdminRecord {
        val salt = PinHasher.newSaltHex()
        return r.copy(pinSalt = salt, pinHash = PinHasher.hashHex(pin, salt), fails = 0, lockMs = 0)
    }

    /** First-time setup only. Returns the recovery code exactly once. */
    fun create(r: AdminRecord, pin: String, confirm: String): Pair<AdminRecord, Pair<AuthResult, String?>> {
        if (r.hasPin) return r to (AuthResult.Invalid("A PIN already exists. Change it with the current PIN.") to null)
        problem(pin, confirm)?.let { return r to (AuthResult.Invalid(it) to null) }
        val code = newRecoveryCode()
        val salt = PinHasher.newSaltHex()
        val next = withPin(r, pin).copy(recoverySalt = salt, recoveryHash = PinHasher.hashHex(normalizeCode(code), salt))
        return next to (AuthResult.Ok to code)
    }

    private fun attempt(r: AdminRecord, now: Clock, correct: () -> Boolean): Pair<AdminRecord, AuthResult> {
        val wait = lockRemainingMs(r, now)
        if (wait > 0) return r to AuthResult.LockedOut(wait)
        if (correct()) return r.copy(fails = 0, lockMs = 0) to AuthResult.Ok
        val fails = r.fails + 1
        if (fails < FREE_TRIES) return r.copy(fails = fails, lockMs = 0) to AuthResult.Wrong(FREE_TRIES - fails)
        val lock = minOf(MAX_LOCK_MS, BASE_LOCK_MS shl minOf(10, fails - FREE_TRIES))
        return r.copy(fails = fails, lockMs = lock, lockWallMs = now.wallMs, lockElapsedMs = now.elapsedMs, lockBootId = now.bootId) to
            AuthResult.LockedOut(lock)
    }

    fun verify(r: AdminRecord, pin: String, now: Clock): Pair<AdminRecord, AuthResult> =
        if (!r.hasPin) r to AuthResult.Invalid("No PIN is set.")
        else attempt(r, now) { PinHasher.verify(pin, r.pinSalt, r.pinHash) }

    /** Takes effect immediately after the current PIN is verified: no waiting period. */
    fun change(r: AdminRecord, current: String, pin: String, confirm: String, now: Clock): Pair<AdminRecord, AuthResult> {
        problem(pin, confirm)?.let { return r to AuthResult.Invalid(it) }
        val (next, res) = verify(r, current, now)
        return if (res == AuthResult.Ok) withPin(next, pin) to res else next to res
    }

    /** Forgotten PIN: the recovery code sets a new one. Shares the same rate limit. */
    fun recover(r: AdminRecord, code: String, pin: String, confirm: String, now: Clock): Pair<AdminRecord, AuthResult> {
        problem(pin, confirm)?.let { return r to AuthResult.Invalid(it) }
        val (next, res) = attempt(r, now) { codeMatches(code, r) }
        return if (res == AuthResult.Ok) withPin(next, pin) to res else next to res
    }
}
