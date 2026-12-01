package com.carteltv.tv.voice

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.carteltv.tv.MainActivity

class CartelVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = CartelVoiceSession(this)
}

/**
 * The remote's mic is already streaming by the time the session shows, so hand straight to the
 * listening mic in the activity and close the (invisible) session.
 */
private class CartelVoiceSession(
    service: VoiceInteractionSessionService,
) : VoiceInteractionSession(service) {
    override fun onShow(
        args: Bundle?,
        showFlags: Int,
    ) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
