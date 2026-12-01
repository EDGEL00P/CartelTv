package com.carteltv.tv.data.cleaner

import android.content.Context
import android.util.Log
import dadb.AdbAuthException
import dadb.AdbConnectException
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException

/** Where the cleaner stands with the system shell. */
enum class ShellStatus {
    /** Never turned on, or turned off: the cleaner has not tried to connect. */
    OFF,
    READY,

    /** Nothing answers on the adb port: network debugging is off. */
    DEBUGGING_OFF,

    /** adbd answered, but the "Allow debugging?" prompt was declined or left unanswered. */
    NOT_ALLOWED,
    FAILED,
}

internal class ShellOutput(val out: String, val exitCode: Int)

internal fun interface Shell {
    @Throws(IOException::class)
    fun run(command: String): ShellOutput
}

internal sealed interface ShellResult<out T> {
    class Ok<T>(val value: T) : ShellResult<T>

    class NoShell(val why: ShellStatus) : ShellResult<Nothing>
}

/**
 * A shell as uid 2000, reached by speaking the adb protocol to the box's own adbd over loopback.
 *
 * An ordinary app cannot force-stop another app, clear another app's cache or delete files on shared
 * storage; the shell user can do all three. This needs network debugging on (the classic TCP port,
 * not Android 11's TLS "wireless debugging") and a one-time "Always allow" for the key kept here.
 */
internal object AdbShell {
    private const val HOST = "127.0.0.1"
    private const val PORT = 5555
    private const val CONNECT_TIMEOUT_MS = 3_000

    /** Bounds every read, including the wait for someone to answer the "Allow debugging?" prompt. */
    private const val SOCKET_TIMEOUT_MS = 45_000
    private const val TAG = "CleanerShell"

    private val lock = Any()

    /** Runs [block] against one connection. Blocking: call from a worker thread. */
    fun <T> session(ctx: Context, block: (Shell) -> T): ShellResult<T> =
        synchronized(lock) {
            try {
                Dadb.create(HOST, PORT, keyPair(ctx), CONNECT_TIMEOUT_MS, SOCKET_TIMEOUT_MS).use { dadb ->
                    ShellResult.Ok(
                        block { command ->
                            val response = dadb.shell(command)
                            ShellOutput(response.output, response.exitCode)
                        },
                    )
                }
            } catch (e: AdbAuthException) {
                ShellResult.NoShell(ShellStatus.NOT_ALLOWED)
            } catch (e: AdbConnectException) {
                ShellResult.NoShell(
                    when (e.cause) {
                        is ConnectException -> ShellStatus.DEBUGGING_OFF
                        // The handshake read ran out the clock with the prompt still on screen.
                        is SocketTimeoutException -> ShellStatus.NOT_ALLOWED
                        else -> failed(e)
                    },
                )
            } catch (e: IOException) {
                ShellResult.NoShell(failed(e))
            } catch (e: GeneralSecurityException) {
                ShellResult.NoShell(failed(e))
            }
        }

    private fun failed(e: Exception): ShellStatus {
        Log.w(TAG, "shell session failed: ${e.javaClass.simpleName}: ${e.message}")
        return ShellStatus.FAILED
    }

    /** The key adbd is asked to trust. Generated once and kept out of backups, since it unlocks a shell. */
    private fun keyPair(ctx: Context): AdbKeyPair {
        val private = File(ctx.noBackupFilesDir, "cleaner_adbkey")
        val public = File(ctx.noBackupFilesDir, "cleaner_adbkey.pub")
        if (!private.isFile || !public.isFile) AdbKeyPair.generate(private, public)
        return AdbKeyPair.read(private, public)
    }
}
