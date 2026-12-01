package com.carteltv.tv.data.badges

import android.util.AtomicFile
import android.util.Log
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.isHttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** The imported packs and the one in use. Badges come only from [active]. */
class BadgeShelf(
    val packs: List<BadgePack>,
    activeUrl: String?,
) {
    val active: BadgePack? = packs.firstOrNull { it.sourceUrl == activeUrl } ?: packs.firstOrNull()

    /** Compiled once per shelf; a shelf is replaced, never changed, so this never goes stale. */
    val matcher: BadgeMatcher by lazy { active?.let { BadgeMatcher(it.filters) } ?: BadgeMatcher.EMPTY }

    val isFull: Boolean get() = packs.size >= BadgePacks.LIMIT
}

sealed interface BadgeImport {
    data class Imported(val pack: BadgePack) : BadgeImport

    data class Failed(val reason: Reason) : BadgeImport

    enum class Reason { NOT_A_LINK, UNREACHABLE, NOT_A_PACK, NO_FILTERS, LIMIT_REACHED, NOT_SAVED }
}

/**
 * Badge packs imported by link, kept in one file so they work offline and from the first frame. Packs are large
 * (NardBadges is over 200 KB), which is why they live in a file and not in SharedPreferences.
 */
object BadgePacks {
    /** Nuvio's limit: three imported packs, one of them active. */
    const val LIMIT = 3

    private const val FORMAT_VERSION = 1
    private const val FILE_NAME = "badge-packs.json"
    private const val TAG = "BadgePacks"

    @Serializable
    private data class Stored(
        val version: Int,
        val activeUrl: String?,
        val packs: List<BadgePack>,
    )

    @Volatile var dir: File? = null

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var loaded = false
    private val state = MutableStateFlow(BadgeShelf(emptyList(), null))
    val shelf: StateFlow<BadgeShelf> = state.asStateFlow()

    /** The shelf, read from disk on first use. */
    suspend fun current(): BadgeShelf = lock.withLock { loadedShelf() }

    /** Downloads [rawUrl] and adds it as the active pack; importing a link already on the shelf refreshes it. */
    suspend fun import(rawUrl: String): BadgeImport {
        val url = rawUrl.trim()
        if (!url.isHttpUrl()) return BadgeImport.Failed(BadgeImport.Reason.NOT_A_LINK)
        val before = current()
        if (before.isFull && before.packs.none { it.sourceUrl.equals(url, ignoreCase = true) }) {
            return BadgeImport.Failed(BadgeImport.Reason.LIMIT_REACHED)
        }
        val body =
            try {
                HttpSupport.get(url, headers = mapOf("Accept" to "application/json"), connectMs = 10_000, readMs = 20_000)
            } catch (e: IOException) {
                Log.w(TAG, "badge_pack_download_failed", e)
                return BadgeImport.Failed(BadgeImport.Reason.UNREACHABLE)
            }
        val pack =
            when (val parsed = withContext(Dispatchers.Default) { BadgePackFormat.parse(url, body) }) {
                is BadgePackFormat.Parsed.Pack -> parsed.pack
                BadgePackFormat.Parsed.NotAPack -> return BadgeImport.Failed(BadgeImport.Reason.NOT_A_PACK)
                BadgePackFormat.Parsed.NoFilters -> return BadgeImport.Failed(BadgeImport.Reason.NO_FILTERS)
            }
        return lock.withLock {
            val shelf = loadedShelf()
            val others = shelf.packs.filterNot { it.sourceUrl.equals(url, ignoreCase = true) }
            when {
                others.size >= LIMIT -> BadgeImport.Failed(BadgeImport.Reason.LIMIT_REACHED)
                save(BadgeShelf(others + pack, pack.sourceUrl)) -> BadgeImport.Imported(pack)
                else -> BadgeImport.Failed(BadgeImport.Reason.NOT_SAVED)
            }
        }
    }

    suspend fun activate(sourceUrl: String) {
        lock.withLock {
            val shelf = loadedShelf()
            if (shelf.packs.any { it.sourceUrl == sourceUrl }) save(BadgeShelf(shelf.packs, sourceUrl))
        }
    }

    suspend fun remove(sourceUrl: String) {
        lock.withLock {
            val shelf = loadedShelf()
            save(BadgeShelf(shelf.packs.filterNot { it.sourceUrl == sourceUrl }, shelf.active?.sourceUrl))
        }
    }

    private fun file(): AtomicFile = AtomicFile(File(checkNotNull(dir) { "BadgePacks.dir is set in CartelApp.onCreate" }, FILE_NAME))

    /** Must hold [lock]. */
    private suspend fun loadedShelf(): BadgeShelf {
        if (!loaded) {
            state.value = withContext(Dispatchers.IO) { read() }
            loaded = true
        }
        return state.value
    }

    /** A missing, unreadable or older-format file is an empty shelf: packs are re-imported, nothing else depends on them. */
    private fun read(): BadgeShelf {
        val target = file()
        if (!target.baseFile.exists()) return BadgeShelf(emptyList(), null)
        return try {
            val stored = json.decodeFromString<Stored>(target.readFully().decodeToString())
            if (stored.version == FORMAT_VERSION) BadgeShelf(stored.packs.take(LIMIT), stored.activeUrl) else BadgeShelf(emptyList(), null)
        } catch (e: IOException) {
            Log.w(TAG, "badge_packs_read_failed", e)
            BadgeShelf(emptyList(), null)
        } catch (e: SerializationException) {
            Log.w(TAG, "badge_packs_corrupt", e)
            BadgeShelf(emptyList(), null)
        }
    }

    /**
     * Must hold [lock]. The new shelf is published only once it is on disk, so a failed write leaves the shelf as it
     * was, on screen and in the file.
     */
    private suspend fun save(shelf: BadgeShelf): Boolean {
        val bytes = json.encodeToString(Stored.serializer(), Stored(FORMAT_VERSION, shelf.active?.sourceUrl, shelf.packs)).encodeToByteArray()
        val written =
            withContext(Dispatchers.IO) {
                val target = file()
                try {
                    val out = target.startWrite()
                    try {
                        out.write(bytes)
                        target.finishWrite(out)
                        true
                    } catch (e: IOException) {
                        target.failWrite(out)
                        throw e
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "badge_packs_write_failed", e)
                    false
                }
            }
        if (written) state.value = shelf
        return written
    }
}
