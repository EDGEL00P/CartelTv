package com.carteltv.tv.data.cleaner

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.carteltv.tv.AppScope
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.AppLaunchHistory
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a sweep leaves an app running. Stopping any of the first four breaks the box until someone repairs it by hand. */
enum class Guard { HOME, KEYBOARD, ACCESSIBILITY, VPN, KEPT }

data class AppEntry(
    val packageName: String,
    val label: String,
    val launcher: LauncherApp?,
    val system: Boolean,
    /** Resident memory, or null when the app is not running. Always null without the shell, which is the only way to see other apps' processes. */
    val ramBytes: Long?,
    /** Null without usage access. */
    val cacheBytes: Long?,
    val storageBytes: Long?,
    val guard: Guard?,
)

data class Snapshot(
    val shell: ShellStatus,
    val ramFree: Long,
    val ramTotal: Long,
    val diskFree: Long,
    val diskTotal: Long,
    /** Every app's cache added up, or null without usage access. */
    val cacheTotal: Long?,
    /** Package to resident bytes. Empty unless [shell] is READY. */
    val running: Map<String, Long>,
    /** What "stop running apps" would stop right now. */
    val stoppable: List<String>,
    val apps: List<AppEntry>,
    val files: List<JunkFile>,
)

/** One pass of work, done over a single shell connection. */
data class CleanPlan(
    val stop: List<String> = emptyList(),
    /** Also drop every cached background process, whoever owns it. */
    val killCached: Boolean = false,
    val trimCaches: Boolean = false,
    val delete: List<JunkFile> = emptyList(),
)

/**
 * The Cleaner's engine. With the shell ([AdbShell]) it force-stops apps, empties every app's cache
 * and deletes files on shared storage. Without it an app may only ask the system to drop another
 * app's background processes, so that is all it does, and it says so.
 */
object DeviceCleaner {
    private const val PREF_NAME = "cartel_cleaner"
    private const val KEY_SHELL = "shell_on"
    private const val KEY_KEEP = "keep"

    /**
     * Far more than the box holds: the package manager empties every cache trying to reach it,
     * then reports that it fell short. The result is measured, not read from that message.
     */
    private const val TRIM_COMMAND = "pm trim-caches 999G"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** True once the user has turned the shell on and the box accepted the key. */
    fun fullPower(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SHELL, false)

    fun kept(ctx: Context): Set<String> = sp(ctx).getStringSet(KEY_KEEP, null)?.toSet() ?: emptySet()

    fun setKept(
        ctx: Context,
        pkg: String,
        keep: Boolean,
    ) {
        val now = kept(ctx)
        sp(ctx).edit().putStringSet(KEY_KEEP, if (keep) now + pkg else now - pkg).apply()
    }

    /**
     * Connects with this app's key. The first time, the TV asks whether to allow debugging and this
     * waits for the answer, so it is only ever called because the user asked for full power.
     */
    suspend fun enableShell(ctx: Context): ShellStatus =
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            val status =
                when (val result = AdbShell.session(app) { it.run("echo ok").out.trim() }) {
                    is ShellResult.Ok -> if (result.value == "ok") ShellStatus.READY else ShellStatus.FAILED
                    is ShellResult.NoShell -> result.why
                }
            if (status == ShellStatus.READY) grantSelfPermissions(app)
            sp(app).edit().putBoolean(KEY_SHELL, status == ShellStatus.READY).apply()
            status
        }

    fun disableShell(ctx: Context) {
        sp(ctx).edit().putBoolean(KEY_SHELL, false).apply()
    }

    /**
     * Best-effort full permission override once the shell is trusted.
     *
     * Android cannot grant signature/system permissions to an ordinary app; `pm grant` only applies to
     * runtime permissions. We run `pm grant` for every permission CartelTV requests and clear the usage
     * app-op. Protected entries simply fail and are ignored. This cannot override Android's security model.
     */
    private suspend fun grantSelfPermissions(app: Context) {
        val pm = app.packageManager
        val pkg = app.packageName
        val requested =
            runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty() }
                .getOrDefault(emptyArray())
        if (requested.isEmpty()) return
        AdbShell.session(app) { sh ->
            requested.forEach { permission ->
                sh.run("pm grant $pkg $permission")
            }
            // PACKAGE_USAGE_STATS is app-op backed; pm grant alone isn't enough on stock Android.
            sh.run("appops set $pkg android:get_usage_stats allow")
        }
    }

    suspend fun scan(
        ctx: Context,
        launcherApps: List<LauncherApp>,
    ): Snapshot =
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            val pm = app.packageManager
            val self = app.packageName
            val installed = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
            val system = installed.filter { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }.mapTo(HashSet()) { it.packageName }
            val launchable = launcherApps.associateBy { it.packageName }
            val guards = guards(app)

            var shell = ShellStatus.OFF
            var running = emptyMap<String, Long>()
            var files = emptyList<JunkFile>()
            if (fullPower(app)) {
                val result =
                    AdbShell.session(app) { sh ->
                        sh.run(CleanerParsing.PS_COMMAND).out to sh.run(CleanerParsing.FIND_COMMAND).out
                    }
                when (result) {
                    is ShellResult.Ok -> {
                        shell = ShellStatus.READY
                        running = CleanerParsing.runningPackages(
                            CleanerParsing.parsePs(result.value.first),
                            installed.associate { it.packageName to it.uid },
                        ) - self
                        files =
                            CleanerParsing
                                .parseFind(result.value.second, System.currentTimeMillis() / 1000)
                                .sortedByDescending { it.bytes }
                    }

                    is ShellResult.NoShell -> {
                        shell = lost(app, result.why)
                    }
                }
            }

            val stats = if (AppLaunchHistory.hasUsageAccess(app)) app.getSystemService(StorageStatsManager::class.java) else null
            val user = Process.myUserHandle()
            val hidden = AppPreferences.home.hiddenApps()
            val apps =
                installed
                    .filter { it.packageName != self && it.packageName !in hidden }
                    .filter { it.packageName in launchable || it.packageName !in system }
                    .map { info ->
                        val pkg = info.packageName
                        val sizes =
                            stats?.let {
                                runCatching {
                                    it.queryStatsForPackage(
                                        StorageManager.UUID_DEFAULT,
                                        pkg,
                                        user,
                                    )
                                }.getOrNull()
                            }
                        AppEntry(
                            packageName = pkg,
                            label = launchable[pkg]?.label ?: pm.getApplicationLabel(info).toString(),
                            launcher = launchable[pkg],
                            system = pkg in system,
                            ramBytes = running[pkg],
                            cacheBytes = sizes?.cacheBytes,
                            storageBytes = sizes?.let { it.appBytes + it.dataBytes },
                            guard = guards[pkg],
                        )
                    }.sortedWith(
                        compareByDescending<AppEntry> { it.ramBytes ?: -1L }
                            .thenByDescending { it.storageBytes ?: 0L }
                            .thenBy { it.label.lowercase() },
                    )

            val guarded = guards.keys + self
            val memory = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
            val disk = StatFs(Environment.getDataDirectory().path)
            Snapshot(
                shell = shell,
                ramFree = memory.availMem,
                ramTotal = memory.totalMem,
                diskFree = disk.availableBytes,
                diskTotal = disk.totalBytes,
                cacheTotal = stats?.let { runCatching { it.queryStatsForUser(StorageManager.UUID_DEFAULT, user).cacheBytes }.getOrNull() },
                running = running,
                stoppable =
                    if (shell == ShellStatus.READY) {
                        CleanerParsing.stopTargets(running.keys, launchable.keys, system, guarded)
                    } else {
                        // Nothing says what is running, so every launchable app is asked; asking an idle one costs nothing.
                        launchable.keys.filter { it !in guarded }
                    },
                apps = apps,
                files = files,
            )
        }

    /** Carries out [plan]. READY means the shell did all of it; anything else means only the background-kill fallback ran. */
    suspend fun execute(
        ctx: Context,
        plan: CleanPlan,
    ): ShellStatus = withContext(Dispatchers.IO) { executeBlocking(ctx.applicationContext, plan) }

    /**
     * Stops one app from anywhere in the launcher, without waiting for the outcome: a real force-stop
     * with the shell, otherwise the background kill an ordinary app is allowed.
     */
    fun stop(
        ctx: Context,
        pkg: String,
    ) {
        val app = ctx.applicationContext
        AppScope.io.launch { executeBlocking(app, CleanPlan(stop = listOf(pkg))) }
    }

    /** Erases the app's data and cache, as "Clear storage" in system settings does. False without the shell. */
    suspend fun resetApp(
        ctx: Context,
        pkg: String,
    ): Boolean = packageCommand(ctx, "pm clear", pkg)

    suspend fun uninstall(
        ctx: Context,
        pkg: String,
    ): Boolean = packageCommand(ctx, "pm uninstall", pkg)

    private suspend fun packageCommand(
        ctx: Context,
        command: String,
        pkg: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            if (pkg == app.packageName || !CleanerParsing.isValidPackage(pkg) || !fullPower(app)) return@withContext false
            when (val result = AdbShell.session(app) { it.run("$command $pkg").out.trim() }) {
                is ShellResult.Ok -> {
                    result.value == "Success"
                }

                is ShellResult.NoShell -> {
                    lost(app, result.why)
                    false
                }
            }
        }

    private fun executeBlocking(
        app: Context,
        plan: CleanPlan,
    ): ShellStatus {
        val stop = plan.stop.filter { it != app.packageName && CleanerParsing.isValidPackage(it) }
        val status =
            if (!fullPower(app)) {
                ShellStatus.OFF
            } else {
                val result =
                    AdbShell.session(app) { sh ->
                        stop.forEach { sh.run("am force-stop $it") }
                        if (plan.killCached) sh.run("am kill-all")
                        if (plan.trimCaches) sh.run(TRIM_COMMAND)
                        CleanerParsing.rmCommands(plan.delete.map { it.path }).forEach { sh.run(it) }
                    }
                when (result) {
                    is ShellResult.Ok -> ShellStatus.READY
                    is ShellResult.NoShell -> lost(app, result.why)
                }
            }
        if (status != ShellStatus.READY) {
            val am = app.getSystemService(ActivityManager::class.java)
            stop.forEach { runCatching { am?.killBackgroundProcesses(it) } }
        }
        return status
    }

    /** A box that stopped trusting the key would raise its prompt on every later scan, so the shell goes back to off. */
    private fun lost(
        app: Context,
        why: ShellStatus,
    ): ShellStatus {
        if (why == ShellStatus.NOT_ALLOWED) disableShell(app)
        return why
    }

    private fun guards(app: Context): Map<String, Guard> {
        val out = HashMap<String, Guard>()
        kept(app).forEach { out[it] = Guard.KEPT }
        val resolver = app.contentResolver
        // Not a public key, so a newer Android may refuse the read; then there is simply no VPN guard.
        runCatching { Settings.Secure.getString(resolver, "always_on_vpn_app") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { out[it] = Guard.VPN }
        Settings.Secure
            .getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
            .forEach { out[it] = Guard.ACCESSIBILITY }
        app
            .getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.forEach { out[it.packageName] = Guard.KEYBOARD }
        app.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
            ?.let { out[it] = Guard.HOME }
        return out
    }

    /** What a pass achieved, read off the scans either side of it. [size] formats a byte count. */
    internal fun report(
        ctx: Context,
        before: Snapshot,
        after: Snapshot,
        plan: CleanPlan,
        size: (Long) -> String,
    ): String {
        if (after.shell != ShellStatus.READY) {
            return if (plan.stop.isEmpty()) {
                ctx.getString(R.string.cleaner_report_needs_power)
            } else {
                ctx.getString(
                    R.string.cleaner_report_asked_close,
                    plural(ctx, plan.stop.size, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                )
            }
        }
        val parts = ArrayList<String>()
        val wasRunning = plan.stop.filter { it in before.running }
        if (wasRunning.isNotEmpty()) {
            val stopped = wasRunning.count { it !in after.running }
            parts +=
                if (stopped == wasRunning.size) {
                    ctx.getString(
                        R.string.cleaner_report_stopped,
                        plural(ctx, stopped, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                    )
                } else {
                    ctx.getString(
                        R.string.cleaner_report_stopped_of,
                        stopped,
                        plural(ctx, wasRunning.size, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                    )
                }
        }
        if (plan.delete.isNotEmpty()) {
            val left = after.files.mapTo(HashSet()) { it.path }
            parts +=
                ctx.getString(
                    R.string.cleaner_report_deleted,
                    plural(ctx, plan.delete.count { it.path !in left }, R.string.cleaner_noun_file, R.string.cleaner_noun_files),
                )
        }
        // Both numbers drift on their own, so each is only credited to a pass that could have moved it.
        if (plan.stop.isNotEmpty() || plan.killCached) {
            (after.ramFree - before.ramFree).takeIf { it > 0 }?.let {
                parts +=
                    ctx.getString(
                        R.string.cleaner_report_memory_freed,
                        size(it),
                    )
            }
        }
        if (plan.trimCaches || plan.delete.isNotEmpty()) {
            (after.diskFree - before.diskFree).takeIf { it > 0 }?.let {
                parts +=
                    ctx.getString(R.string.cleaner_report_storage_freed, size(it))
            }
        }
        return if (parts.isEmpty()) {
            ctx.getString(
                R.string.cleaner_report_nothing,
            )
        } else {
            parts.joinToString(ctx.getString(R.string.cleaner_report_separator))
        }
    }

    private fun plural(
        ctx: Context,
        count: Int,
        singular: Int,
        plural: Int,
    ): String =
        if (count == 1) {
            ctx.getString(R.string.cleaner_one, ctx.getString(singular))
        } else {
            ctx.getString(R.string.cleaner_many, count, ctx.getString(plural))
        }
}
