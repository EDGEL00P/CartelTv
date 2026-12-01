package com.carteltv.tv.ui.settings
import com.carteltv.tv.R
import com.carteltv.tv.companion.SigninRelay
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.data.trakt.TraktHttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class PairStage { REQUESTING, AWAITING_CODE, LINKED, FAILED }

data class PairState(
    val stage: PairStage,
    val device: TraktClient.DeviceCode? = null,
    val user: String? = null,
    val error: String? = null,
)

/** Device-code pairing state machine, free of Compose so the UI only renders [state]. */
class TraktPairing(
    initial: PairState,
    private val text: (Int) -> String,
) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<PairState> = _state

    private val trakt = TraktClient()

    /** Persists the tokens and returns the linked account name, if known. */
    private suspend fun complete(tokens: TraktClient.Tokens): String? {
        TraktAuth.completePairing(tokens)
        TraktAuth.refreshAccount()
        return TraktAuth.userName
    }

    private fun pollFailure(code: Int) =
        when (code) {
            410 -> text(R.string.settings_the_code_has_expired_start_again)
            418 -> text(R.string.settings_trakt_access_was_denied_start_again)
            409 -> text(R.string.settings_that_code_was_already_used_start)
            else -> text(R.string.settings_trakt_did_not_recognise_the_code)
        }

    /** A failed code is dead: it leaves the screen with the reason, and [authorize] asks for a new one. */
    private fun fail(reason: String) {
        SigninRelay.failed("Trakt")
        _state.update { it.copy(stage = PairStage.FAILED, device = null, error = reason) }
    }

    fun authorize() = _state.update { it.copy(stage = PairStage.REQUESTING, device = null, error = null) }

    suspend fun request() {
        try {
            val device = trakt.beginPairing()
            SigninRelay.awaiting("Trakt", device.userCode, device.verificationUrl, System.currentTimeMillis() + device.expiresIn * 1000L)
            _state.update { it.copy(device = device, stage = PairStage.AWAITING_CODE) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(text(R.string.trakt_could_not_start))
        }
    }

    suspend fun awaitConfirmation() {
        var device = _state.value.device ?: return
        // Each time a code nears its end a fresh one takes its place on screen, so nobody is left
        // scanning or typing a code with seconds left (the 2026 device-flow pattern).
        while (true) {
            val expiresAt = System.currentTimeMillis() + device.expiresIn * 1000L
            var intervalMs = maxOf(device.intervalSec, 1) * 1000L
            while (System.currentTimeMillis() < expiresAt - REFRESH_AHEAD_MS) {
                delay(intervalMs)
                if (System.currentTimeMillis() >= expiresAt - REFRESH_AHEAD_MS) break
                val tokens =
                    try {
                        trakt.pollToken(device)
                    } catch (e: TraktHttpException) {
                        if (e.code != 429) return fail(pollFailure(e.code))
                        // Trakt asks for slower polling; the longer interval holds for the rest of this code's life.
                        intervalMs += SLOW_DOWN_MS
                        continue
                    } ?: continue
                val user = complete(tokens)
                SigninRelay.linked("Trakt")
                _state.update { it.copy(user = user, stage = PairStage.LINKED) }
                return
            }
            device =
                try {
                    trakt.beginPairing()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SigninRelay.failed("Trakt")
                    return fail(text(R.string.settings_the_code_has_expired_start_again))
                }
            SigninRelay.awaiting("Trakt", device.userCode, device.verificationUrl, System.currentTimeMillis() + device.expiresIn * 1000L)
            _state.update { it.copy(device = device) }
        }
    }

    private companion object {
        /** The step RFC 8628 gives for a `slow_down` answer. */
        const val SLOW_DOWN_MS = 5_000L

        /** How long before a code dies a fresh one is requested. */
        const val REFRESH_AHEAD_MS = 60_000L
    }
}
