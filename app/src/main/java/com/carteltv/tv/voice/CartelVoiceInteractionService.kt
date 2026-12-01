package com.carteltv.tv.voice

import android.service.voice.VoiceInteractionService

/**
 * Makes Cartel the TV assistant. Android TV's remote service launches the assistant through
 * `SearchManager.launchAssist`, which shows a voice interaction session rather than starting the
 * ACTION_ASSIST activity, so the role holder has to be this service.
 */
class CartelVoiceInteractionService : VoiceInteractionService()
