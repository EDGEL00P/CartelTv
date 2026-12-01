package com.carteltv.tv.data.provider

/** Xtream URLs embed username/password; persisted history keeps placeholders instead. */
internal object StreamCredentials {
    const val USER = "%CRED_USER%"
    const val PASS = "%CRED_PASS%"
    private val pathPattern = Regex("""(https?://[^\s|]*?)/(live|movie|series)/[^/|\s]+/[^/|\s]+/""")
    private val queryPattern =
        Regex(
            """(?i)([?&](?:username|user|password|pass|pwd|api_key|apikey|access_token|refresh_token|token|key|secret|k|t|sig|signature)=)[^&\s"'|]+""",
        )

    fun redact(text: String): String =
        queryPattern.replace(pathPattern.replace(text) { "${it.groupValues[1]}/${it.groupValues[2]}/$USER/$PASS/" }) {
            "${it.groupValues[1]}[hidden]"
        }

    fun restore(
        url: String,
        user: String,
        pass: String,
    ): String = url.replace(USER, user).replace(PASS, pass)
}
