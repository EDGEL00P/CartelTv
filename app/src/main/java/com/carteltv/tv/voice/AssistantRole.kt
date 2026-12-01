package com.carteltv.tv.voice

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context

/**
 * Cartel Assistant: claims the system ASSISTANT role so the remote's mic button opens Cartel
 * instead of Google Assistant. The holder is [CartelVoiceInteractionService] because Android TV
 * launches the assistant as a voice interaction session; that session starts MainActivity itself.
 */
object AssistantRole {
    const val REQUEST_CODE = 4712

    /** True when the system already routes the mic key to Cartel. */
    fun isAssistant(ctx: Context): Boolean = ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true

    /** Shows the system role dialog; returns a short status line for the settings row. */
    fun claim(activity: Activity): String {
        val rm =
            activity.getSystemService(RoleManager::class.java)
                ?: return "Assistant role is not available on this device"
        return when {
            !rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) -> {
                "Assistant role not available on this device"
            }

            rm.isRoleHeld(RoleManager.ROLE_ASSISTANT) -> {
                "Cartel is already the assistant"
            }

            else -> {
                activity.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), REQUEST_CODE)
                "Confirm the Cartel Assistant dialog"
            }
        }
    }

    fun resultMessage(
        ctx: Context,
        resultCode: Int,
    ): String =
        if (resultCode == Activity.RESULT_OK && isAssistant(ctx)) "Cartel is now the TV assistant" else "TV assistant was not changed"
}
