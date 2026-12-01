package com.carteltv.tv.engine.playback

/** Decides which stream links may be hit with extra requests besides playback itself. */
object StreamLinkCheck {
    /**
     * Whether a link is worth probing before playback. Live and recorded items and the provider's own host are not:
     * a request there can use up the account's connection slot or means nothing.
     */
    fun shouldProbe(url: String, refId: String, providerBase: String?): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        if (refId.startsWith("live:") || refId.startsWith("recording:")) return false
        return providerBase.isNullOrBlank() || !url.startsWith(providerBase)
    }
}
