package com.pixel.callreminderprototype

import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.media.AudioFocusRequest
import android.os.Handler
import android.os.Looper
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import org.json.JSONObject

/**
 * Handles a locally generated reminder-call connection.
 * Reminder announcements use Android's native TextToSpeech engine only.
 */
class ReminderConnectionService : ConnectionService() {
    companion object {
        const val EXTRA_REMINDER_TITLE = "extra_reminder_title"
        const val EXTRA_CALLER_NAME = "extra_caller_name"
        const val EXTRA_SPEECH_LANGUAGE = "extra_speech_language"
        const val EXTRA_SPOKEN_MESSAGE = "extra_spoken_message"
        const val EXTRA_FIRST_NAME = "extra_first_name"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_OCCURRENCE_TIME = "extra_occurrence_time"
        private const val TAG = "ReminderTelecomTest"
    }

    private fun getSavedFirstName(): String {
        return try {
            val raw = DurableJsonStore.read(this, "user-account", "")
            if (raw.isBlank()) "" else JSONObject(raw).optString("firstName", "").trim()
        } catch (error: Exception) {
            Log.e(TAG, "Could not read saved account first name for reminder greeting", error)
            ""
        }
    }

    private fun hasMaleVoiceHint(name: String): Boolean {
        val normalized = name.lowercase(Locale.ROOT)
        return listOf("male", "masculine", "david", "mark", "james", "daniel", "guy", "alex", "tom", "matthew")
            .any { token -> normalized.contains(token) }
    }

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle,
        request: ConnectionRequest
    ): Connection {
        val title = request.extras?.getString(EXTRA_REMINDER_TITLE) ?: "Reminder"
        val callerName = request.extras?.getString(EXTRA_CALLER_NAME)?.trim().orEmpty().ifBlank { title }
        val customSpokenMessage = request.extras?.getString(EXTRA_SPOKEN_MESSAGE)
        // Scheduled alarms and automation receivers may not carry the name in their
        // Telecom extras. Fall back to the first name saved in the Remindo account.
        val firstName = request.extras?.getString(EXTRA_FIRST_NAME)?.trim().orEmpty()
            .ifBlank { getSavedFirstName() }
        val reminderId = request.extras?.getString(EXTRA_REMINDER_ID).orEmpty()
        val occurrenceTimeMillis = request.extras?.getLong(EXTRA_OCCURRENCE_TIME, System.currentTimeMillis()) ?: System.currentTimeMillis()
        Log.i(TAG, "Local reminder alert created; titleLength=${title.length}")

        return object : Connection() {
            private val mainHandler = Handler(Looper.getMainLooper())
            private var connectionEnded = false
            private var answeredAtMs = 0L
            private var answerHandled = false
            private var reminderTts: TextToSpeech? = null
            private var reminderTtsReady = false
            private var answerDelayElapsed = false
            private var reminderSpeechStarted = false
            private val audioManager = getSystemService(AudioManager::class.java)
            private var previousAnnouncementVolume: Int? = null
            private var announcementAudioFocus: AudioFocusRequest? = null

            init {
                // Provide a local identity URI as well as the caller name so dialer surfaces
                // that require an address do not fall back to showing an unknown caller.
                setAddress(Uri.fromParts("remindo", callerName, null), TelecomManager.PRESENTATION_ALLOWED)
                setCallerDisplayName(callerName, TelecomManager.PRESENTATION_ALLOWED)
                setAudioModeIsVoip(true)
                Log.i(TAG, "Requested Telecom VoIP audio mode for reminder connection")
                // Start Android TTS initialization before exposing the incoming-call
                // UI. This gives the engine the maximum available head start.
                initializeReminderTts()
                setRinging()
            }

            override fun onAnswer() {
                if (answerHandled || connectionEnded) return
                answerHandled = true
                answeredAtMs = System.currentTimeMillis()
                Log.i(TAG, "Reminder answered; reminder speech scheduled 1000ms after answer")
                setActive()
                // Handler.postAtTime() requires SystemClock.uptimeMillis(), not
                // elapsedRealtime(). Mixing those clock domains can schedule
                // speech hours late after device sleep, leaving answered calls silent.
                mainHandler.postDelayed({
                    answerDelayElapsed = true
                    Log.i(TAG, "One-second post-answer delay elapsed; TTS ready=$reminderTtsReady")
                    startReminderSpeechIfReady()
                }, 1_000L)
            }

            private fun initializeReminderTts() {
                ReminderTtsPreloader.prepare(
                    this@ReminderConnectionService,
                    onReady = { engine -> attachReminderTts(engine) },
                    onFailure = {
                        Log.e(TAG, "Shared TTS initialization failed; creating a connection-local fallback engine")
                        initializeFallbackReminderTts()
                    }
                )
            }

            private fun initializeFallbackReminderTts() {
                try {
                    TextToSpeech(this@ReminderConnectionService.applicationContext) { status ->
                        if (connectionEnded) return@TextToSpeech
                        if (status != TextToSpeech.SUCCESS) {
                            Log.e(TAG, "Connection-local Android TTS fallback also failed: status=$status")
                            return@TextToSpeech
                        }
                        val fallback = fallbackTtsEngine
                        if (fallback == null) {
                            Log.e(TAG, "Connection-local Android TTS fallback engine was not retained")
                            return@TextToSpeech
                        }
                        try {
                            fallback.setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .setLegacyStreamType(AudioManager.STREAM_MUSIC)
                                    .build()
                            )
                            val languageResult = fallback.setLanguage(Locale("en", "IN"))
                            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                                languageResult == TextToSpeech.LANG_NOT_SUPPORTED
                            ) {
                                fallback.setLanguage(Locale.ENGLISH)
                            }
                            fallback.setPitch(0.88f)
                            fallback.setSpeechRate(0.96f)
                            attachReminderTts(fallback)
                            Log.i(TAG, "Connection-local Android TTS fallback is ready")
                        } catch (error: Exception) {
                            Log.e(TAG, "Could not configure connection-local TTS fallback", error)
                        }
                    }.also { fallbackTtsEngine = it }
                } catch (error: Exception) {
                    Log.e(TAG, "Could not create connection-local Android TTS fallback", error)
                }
            }

            private var fallbackTtsEngine: TextToSpeech? = null

            private fun attachReminderTts(engine: TextToSpeech) {
                if (connectionEnded) {
                    if (engine === fallbackTtsEngine) engine.shutdown()
                    return
                }
                reminderTts = engine
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        Log.i(TAG, "Android TextToSpeech reminder playback started")
                    }
                    override fun onDone(utteranceId: String?) {
                        Log.i(TAG, "Android TextToSpeech reminder playback completed")
                        restoreCallVolume()
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        Log.e(TAG, "Android TextToSpeech reminder playback stopped; interrupted=$interrupted")
                        restoreCallVolume()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        Log.e(TAG, "Android TextToSpeech reminder playback failed")
                        restoreCallVolume()
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.e(TAG, "Android TextToSpeech reminder playback failed: error=$errorCode")
                        restoreCallVolume()
                    }
                })
                reminderTtsReady = true
                Log.i(TAG, "Android TTS engine ready for this reminder connection")
                startReminderSpeechIfReady()
            }

            private fun startReminderSpeechIfReady() {
                if (connectionEnded || !answerDelayElapsed || !reminderTtsReady || reminderSpeechStarted) return
                val engine = reminderTts ?: return
                reminderSpeechStarted = true
                val now = java.time.LocalTime.now()
                val minuteOfDay = now.hour * 60 + now.minute
                val greeting = when (minuteOfDay) {
                    in 300..719 -> "Good morning!"
                    in 720..929 -> "Good afternoon!"
                    in 990..1229 -> "Good evening!"
                    else -> ""
                }
                val spokenBody = customSpokenMessage?.takeIf { it.isNotBlank() } ?: title
                val personalGreeting = if (firstName.isNotBlank()) "Hello $firstName." else "Hello."
                val spokenText = (listOf(personalGreeting, greeting, spokenBody))
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (spokenText.isBlank()) {
                    Log.e(TAG, "Android TextToSpeech received an empty reminder message")
                    return
                }
                raiseCallVolumeForAnnouncement()
                Log.i(TAG, "Submitting reminder speech to Android TTS; textLength=${spokenText.length}")
                val result = engine.speak(
                    spokenText,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "remindo-reminder-${System.currentTimeMillis()}"
                )
                if (result == TextToSpeech.ERROR) {
                    Log.e(TAG, "Android TextToSpeech rejected reminder announcement")
                    restoreCallVolume()
                } else {
                    Log.i(TAG, "Android TextToSpeech reminder announcement queued; textLength=${spokenText.length}")
                }
            }

            private fun raiseCallVolumeForAnnouncement() {
                try {
                    val attributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attributes)
                        .setAcceptsDelayedFocusGain(false)
                        .setOnAudioFocusChangeListener { change ->
                            Log.i(TAG, "Reminder speech audio focus changed: $change")
                        }
                        .build()
                    announcementAudioFocus = focusRequest
                    val focusResult = audioManager.requestAudioFocus(focusRequest)
                    Log.i(TAG, "Reminder speech audio focus request result=$focusResult")
                    if (previousAnnouncementVolume == null) {
                        previousAnnouncementVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    }
                    val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maximum, 0)
                    Log.i(TAG, "Telecom audio mode=${audioManager.mode}; raised media volume to $maximum")
                } catch (error: Exception) {
                    Log.w(TAG, "Could not raise in-call volume; using current phone volume", error)
                }
            }

            private fun restoreCallVolume() {
                val previous = previousAnnouncementVolume ?: return
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, previous, 0)
                    Log.i(TAG, "Restored previous call volume")
                } catch (error: Exception) {
                    Log.w(TAG, "Could not restore previous call volume", error)
                } finally {
                    previousAnnouncementVolume = null
                    announcementAudioFocus?.let { audioManager.abandonAudioFocusRequest(it) }
                    announcementAudioFocus = null
                }
            }

            private fun markReminderOccurrenceCompleted() {
                if (reminderId.isBlank()) return
                ReminderStore.markOccurrenceCompleted(
                    this@ReminderConnectionService,
                    reminderId,
                    occurrenceTimeMillis
                )
            }

            private fun releaseSpeech() {
                connectionEnded = true
                mainHandler.removeCallbacksAndMessages(null)
                reminderTts?.stop()
                reminderTts = null
                fallbackTtsEngine?.shutdown()
                fallbackTtsEngine = null
                restoreCallVolume()
            }

            override fun onReject() {
                markReminderOccurrenceCompleted()
                releaseSpeech()
                setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
                destroy()
            }

            override fun onDisconnect() {
                if (answeredAtMs > 0L) {
                    markReminderOccurrenceCompleted()
                }
                releaseSpeech()
                setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
                destroy()
            }

            override fun onAbort() {
                releaseSpeech()
                setDisconnected(DisconnectCause(DisconnectCause.CANCELED))
                destroy()
            }
        }
    }

    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle,
        request: ConnectionRequest
    ) {
        Log.e(TAG, "Android Telecom rejected local reminder-call request")
        super.onCreateIncomingConnectionFailed(connectionManagerPhoneAccount, request)
    }
}
