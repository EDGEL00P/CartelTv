package com.carteltv.tv.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.provider.StreamCredentials

/**
 * All local state: session creds, favourites, recents, UX prefs. No cloud.
 *
 * One SharedPreferences file, read through one class per domain; this object opens the file once and
 * holds the domain instances.
 */
object AppPreferences {
    private lateinit var sp: SharedPreferences
    private val json get() = HttpSupport.json

    /** App context for the Watch Next publishing in [WatchHistoryPreferences]. */
    private lateinit var appContext: Context

    val provider by lazy { ProviderPreferences(sp, json) }
    val pin by lazy { PinPreferences(sp) }
    val watchHistory by lazy { WatchHistoryPreferences(appContext, sp, json, provider) { general.activeProfileId } }
    val playback by lazy { PlaybackPreferences(sp) { general.activeProfileId } }
    val weather by lazy { WeatherPreferences(sp) }
    val dns by lazy { DnsPreferences(sp) }
    val trakt by lazy { TraktPreferences(sp) }
    val youtubeMods by lazy { YouTubeModsPreferences(sp) }
    val home by lazy { HomePreferences(sp) }
    val launcher by lazy { LauncherPreferences(sp) }
    val sports by lazy { SportsPreferences(sp) }
    val epg by lazy { EpgPreferences(sp, provider) }
    val player by lazy { PlayerPreferences(sp) }
    val debrid by lazy { DebridPreferences(sp) }
    val simkl by lazy { SimklPreferences(sp) }
    val stremioAccount by lazy { StremioAccountPreferences(sp) }
    val addons by lazy { AddonPreferences(sp) }
    val peerSync by lazy { PeerSyncPreferences(sp) }
    val language by lazy { LanguagePreferences(sp) }
    val authority by lazy { AuthorityPreferences(sp) }
    // A profile switch re-scopes the alerts and the stars that follow them, so the screen knows it moved.
    val general by lazy { GeneralPreferences(sp) { KickoffAlertScheduler.switchedProfile(appContext) } }
    val library by lazy { LibraryPreferences(sp, json) { general.activeProfileId } }
    val stream by lazy { StreamPreferences(sp) }

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        sp = ctx.getSharedPreferences("carteltv", Context.MODE_PRIVATE)
        sp.edit().remove("theme_preset").apply()
        val stored = sp.getString("recents", null)
        if (stored != null) {
            val clean = StreamCredentials.redact(stored)
            if (clean != stored) sp.edit().putString("recents", clean).apply()
        }
    }
}
