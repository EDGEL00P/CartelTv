package com.carteltv.tv.companion

/**
 * What the phone dashboard shows about the TV's sign-in in real time: the code on screen, the link to
 * approve it, and the last finished attempt. The device-code panels publish here as they run, and the
 * companion page picks it up on its next state poll, so approving on the phone needs no QR and no typing.
 */
object SigninRelay {
    data class Pending(
        val provider: String,
        val userCode: String,
        val verifyUrl: String,
        val expiresAtMs: Long,
    )

    data class Result(
        val provider: String,
        val linked: Boolean,
        val atMs: Long,
    )

    @Volatile
    private var pendingState: Pending? = null

    @Volatile
    private var lastResult: Result? = null

    /** A code is on screen; the phone can open [verifyUrl] and approve it. */
    fun awaiting(
        provider: String,
        userCode: String,
        verifyUrl: String,
        expiresAtMs: Long,
    ) {
        pendingState = Pending(provider, userCode, verifyUrl, expiresAtMs)
        CompanionBus.bump()
    }

    fun linked(provider: String) {
        pendingState = null
        lastResult = Result(provider, linked = true, atMs = System.currentTimeMillis())
        CompanionBus.bump()
    }

    fun failed(provider: String) {
        pendingState = null
        lastResult = Result(provider, linked = false, atMs = System.currentTimeMillis())
        CompanionBus.bump()
    }

    fun clear() {
        pendingState = null
        CompanionBus.bump()
    }

    fun pending(): Pending? = pendingState?.takeIf { it.expiresAtMs > System.currentTimeMillis() }

    fun last(): Result? = lastResult?.takeIf { System.currentTimeMillis() - it.atMs < 10 * 60_000L }
}
