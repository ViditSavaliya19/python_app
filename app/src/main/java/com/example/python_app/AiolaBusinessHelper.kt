package com.example.python_app

import android.content.Context
import android.util.Log
import com.chaquo.python.Python
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import androidx.core.content.edit

/**
 * Business Logic Helper for Aiola SDK Operations
 * Handles authentication, STT, TTS, and session management
 */
class AiolaBusinessHelper private constructor(private val context: Context) {

    companion object {
        private const val TAG = "AiolaBusinessHelper"
        private const val PREFS_NAME = "aiola_prefs"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_SESSION_ID = "session_id"

        @Volatile
        private var INSTANCE: AiolaBusinessHelper? = null

        fun getInstance(context: Context): AiolaBusinessHelper {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AiolaBusinessHelper(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var currentAccessToken: String = ""
    private var currentSessionId: String = ""

    init {
        // Load saved credentials
        currentAccessToken = sharedPrefs.getString(KEY_ACCESS_TOKEN, "") ?: ""
        currentSessionId = sharedPrefs.getString(KEY_SESSION_ID, "") ?: ""
    }

    /**
     * Data classes for responses
     */
    data class AiolaResponse<T>(
        val success: Boolean, val data: T? = null, val message: String, val error: String? = null
    )

    data class AuthData(
        val accessToken: String, val sessionId: String
    )

    data class TranscriptionData(
        val transcript: String, val confidence: Double? = null, val language: String
    )

    data class TTSData(
        val audioFilePath: String, val duration: Double? = null, val text: String
    )

    data class StreamingData(
        val isConnected: Boolean, val connectionId: String? = null, val status: String
    )

    /**
     * Authentication Methods
     */

    suspend fun authenticate(apiKey: String): AiolaResponse<AuthData> =
        withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Starting authentication process")

                val python = Python.getInstance()
                val pythonCode = """
import traceback
from aiola import AiolaClient

def authenticate_user(api_key):
    try:
        result = AiolaClient.grant_token(api_key=api_key)
        return {
            'success': True,
            'access_token': result.access_token,
            'session_id': result.session_id,
            'message': 'Authentication successful'
        }
    except Exception as e:
        return {
            'success': False,
            'access_token': '',
            'session_id': '',
            'message': f'Authentication failed: {str(e)}',
            'error': traceback.format_exc()
        }

auth_result = authenticate_user('$apiKey')
            """

                python.getModule("__main__").callAttr("exec", pythonCode)
                val result = python.getModule("__main__").get("auth_result")

                val success = result?.get("success")?.toBoolean()
                val message = result?.get("message").toString()

                if (success != null && success) {
                    val accessToken = result.get("access_token").toString()
                    val sessionId = result.get("session_id").toString()

                    // Store credentials
                    currentAccessToken = accessToken
                    currentSessionId = sessionId
                    saveCredentials(apiKey, accessToken, sessionId)

                    Log.d(TAG, "Authentication successful")
                    AiolaResponse(
                        success = true, data = AuthData(accessToken, sessionId), message = message
                    )
                } else {
                    val error = result?.get("error")?.toString()
                    Log.e(TAG, "Authentication failed: $message")
                    AiolaResponse(
                        success = false, message = message, error = error
                    )
                }

            } catch (e: Exception) {
                Log.e(TAG, "Authentication error", e)
                AiolaResponse(
                    success = false, message = "Authentication failed", error = e.message
                )
            }
        }

    suspend fun closeSession(): AiolaResponse<String> = withContext(Dispatchers.IO) {
        try {
            if (currentAccessToken.isEmpty()) {
                return@withContext AiolaResponse(
                    success = false, message = "No active session to close"
                )
            }

            val python = Python.getInstance()
            val pythonCode = """
from aiola import AiolaClient
import traceback

def close_user_session(access_token):
    try:
        result = AiolaClient.close_session(access_token)
        return {
            'success': True,
            'message': f'Session closed at: {result.deleted_at}',
            'deleted_at': str(result.deleted_at)
        }
    except Exception as e:
        return {
            'success': False,
            'message': f'Failed to close session: {str(e)}',
            'error': traceback.format_exc()
        }

close_result = close_user_session('$currentAccessToken')
            """

            python.getModule("__main__").callAttr("exec", pythonCode)
            val result = python.getModule("__main__").get("close_result")

            val success = result?.get("success")?.toBoolean()
            val message = result?.get("message").toString()

            if (success != null && success) {
                clearCredentials()
                Log.d(TAG, "Session closed successfully")
                AiolaResponse(
                    success = true,
                    data = result.get("deleted_at")?.toString() ?: "",
                    message = message
                )
            } else {
                val error = result?.get("error")?.toString()
                Log.e(TAG, "Failed to close session: $message")
                AiolaResponse(
                    success = false, message = message, error = error
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "Session close error", e)
            AiolaResponse(
                success = false, message = "Failed to close session", error = e.message
            )
        }
    }

    /**
     * Speech-to-Text Methods
     */

    suspend fun transcribeFile(
        audioFilePath: String, language: String = "en"
    ): AiolaResponse<TranscriptionData> = withContext(Dispatchers.IO) {
        try {
            if (currentAccessToken.isEmpty()) {
                return@withContext AiolaResponse(
                    success = false, message = "Authentication required. Please authenticate first."
                )
            }

            if (!File(audioFilePath).exists()) {
                return@withContext AiolaResponse(
                    success = false, message = "Audio file not found: $audioFilePath"
                )
            }

            val python = Python.getInstance()
            val pythonCode = """
from aiola import AiolaClient
import traceback

def transcribe_audio_file(access_token, file_path, lang):
    try:
        client = AiolaClient(access_token=access_token)
        
        with open(file_path, 'rb') as audio_file:
            transcript = client.stt.transcribe_file(
                file=audio_file,
                language=lang
            )
            
        return {
            'success': True,
            'transcript': str(transcript),
            'language': lang,
            'message': 'Transcription completed successfully'
        }
    except Exception as e:
        return {
            'success': False,
            'transcript': '',
            'message': f'Transcription failed: {str(e)}',
            'error': traceback.format_exc()
        }

transcribe_result = transcribe_audio_file('$currentAccessToken', '$audioFilePath', '$language')
            """

            python.getModule("__main__").callAttr("exec", pythonCode)
            val result = python.getModule("__main__").get("transcribe_result")

            val success = result?.get("success")?.toBoolean()
            val message = result?.get("message").toString()

            if (success != null && success) {
                val transcript = result.get("transcript").toString()
                Log.d(TAG, "Transcription successful")
                AiolaResponse(
                    success = true,
                    data = TranscriptionData(transcript, null, language),
                    message = message
                )
            } else {
                val error = result?.get("error")?.toString()
                Log.e(TAG, "Transcription failed: $message")
                AiolaResponse(
                    success = false, message = message, error = error
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "Transcription error", e)
            AiolaResponse(
                success = false, message = "Transcription failed", error = e.message
            )
        }
    }

    suspend fun setupStreamingSTT(language: String = "en"): AiolaResponse<StreamingData> =
        withContext(Dispatchers.IO) {
            try {
                if (currentAccessToken.isEmpty()) {
                    return@withContext AiolaResponse(
                        success = false, message = "Authentication required"
                    )
                }

                val python = Python.getInstance()
                val pythonCode = """
from aiola import AiolaClient
import traceback

def setup_streaming_stt(access_token, lang):
    try:
        client = AiolaClient(access_token=access_token)
        connection = client.stt.stream(lang_code=lang)
        
        return {
            'success': True,
            'connection_id': str(id(connection)),
            'language': lang,
            'message': 'Streaming STT connection established',
            'status': 'ready'
        }
    except Exception as e:
        return {
            'success': False,
            'message': f'Streaming setup failed: {str(e)}',
            'error': traceback.format_exc(),
            'status': 'failed'
        }

streaming_result = setup_streaming_stt('$currentAccessToken', '$language')
            """

                python.getModule("__main__").callAttr("exec", pythonCode)
                val result = python.getModule("__main__").get("streaming_result")

                val success = result?.get("success")?.toBoolean()
                val message = result?.get("message").toString()
                val status = result?.get("status").toString()

                if (success != null && success) {
                    val connectionId = result.get("connection_id")?.toString()
                    Log.d(TAG, "Streaming STT setup successful")
                    AiolaResponse(
                        success = true,
                        data = StreamingData(true, connectionId, status),
                        message = message
                    )
                } else {
                    val error = result?.get("error")?.toString()
                    Log.e(TAG, "Streaming setup failed: $message")
                    AiolaResponse(
                        success = false,
                        data = StreamingData(false, null, status),
                        message = message,
                        error = error
                    )
                }

            } catch (e: Exception) {
                Log.e(TAG, "Streaming setup error", e)
                AiolaResponse(
                    success = false,
                    data = StreamingData(false, null, "error"),
                    message = "Streaming setup failed",
                    error = e.message
                )
            }
        }

    /**
     * Text-to-Speech Methods
     */

    suspend fun synthesizeSpeech(
        text: String,
        voice: String = "jess",
        language: String = "en",
        outputFileName: String? = null
    ): AiolaResponse<TTSData> = withContext(Dispatchers.IO) {
        try {
            if (currentAccessToken.isEmpty()) {
                return@withContext AiolaResponse(
                    success = false, message = "Authentication required"
                )
            }

            val fileName = outputFileName ?: "aiola_tts_${System.currentTimeMillis()}.wav"
            val audioFile = File(context.filesDir, fileName)

            val python = Python.getInstance()
            val pythonCode = """
from aiola import AiolaClient
import traceback

def synthesize_text_to_speech(access_token, text, voice, lang, output_path):
    try:
        client = AiolaClient(access_token=access_token)
        
        audio = client.tts.synthesize(
            text=text,
            voice=voice,
            language=lang
        )
        
        with open(output_path, 'wb') as f:
            for chunk in audio:
                f.write(chunk)
        
        return {
            'success': True,
            'output_path': output_path,
            'text': text,
            'voice': voice,
            'language': lang,
            'message': 'Speech synthesis completed successfully'
        }
    except Exception as e:
        return {
            'success': False,
            'message': f'Speech synthesis failed: {str(e)}',
            'error': traceback.format_exc()
        }

tts_result = synthesize_text_to_speech('$currentAccessToken', '''$text''', '$voice', '$language', '${audioFile.absolutePath}')
            """

            python.getModule("__main__").callAttr("exec", pythonCode)
            val result = python.getModule("__main__").get("tts_result")

            val success = result?.get("success")?.toBoolean()
            val message = result?.get("message").toString()

            if (success != null && success) {
                val outputPath = result?.get("output_path").toString()
                Log.d(TAG, "TTS synthesis successful: $outputPath")
                AiolaResponse(
                    success = true, data = TTSData(outputPath, null, text), message = message
                )
            } else {
                val error = result?.get("error")?.toString()
                Log.e(TAG, "TTS synthesis failed: $message")
                AiolaResponse(
                    success = false, message = message, error = error
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "TTS synthesis error", e)
            AiolaResponse(
                success = false, message = "Speech synthesis failed", error = e.message
            )
        }
    }

    suspend fun streamTTS(
        text: String, voice: String = "jess", language: String = "en"
    ): AiolaResponse<String> = withContext(Dispatchers.IO) {
        try {
            if (currentAccessToken.isEmpty()) {
                return@withContext AiolaResponse(
                    success = false, message = "Authentication required"
                )
            }

            val python = Python.getInstance()
            val pythonCode = """
from aiola import AiolaClient
import traceback

def stream_text_to_speech(access_token, text, voice, lang):
    try:
        client = AiolaClient(access_token=access_token)
        
        stream = client.tts.stream(
            text=text,
            voice=voice,
            language=lang
        )
        
        chunk_count = 0
        for chunk in stream:
            chunk_count += 1
            # In real implementation, you'd handle chunks here
            if chunk_count >= 10:  # Limit for demo
                break
        
        return {
            'success': True,
            'chunks_received': chunk_count,
            'text': text,
            'message': f'TTS streaming completed. Received {chunk_count} audio chunks'
        }
    except Exception as e:
        return {
            'success': False,
            'message': f'TTS streaming failed: {str(e)}',
            'error': traceback.format_exc()
        }

stream_tts_result = stream_text_to_speech('$currentAccessToken', '''$text''', '$voice', '$language')
            """

            python.getModule("__main__").callAttr("exec", pythonCode)
            val result = python.getModule("__main__").get("stream_tts_result")

            val success = result?.get("success")?.toBoolean()
            val message = result?.get("message").toString()

            if (success != null && success) {
                val chunksReceived = result?.get("chunks_received")?.toString() ?: "0"
                Log.d(TAG, "TTS streaming successful: $chunksReceived chunks")
                AiolaResponse(
                    success = true, data = chunksReceived, message = message
                )
            } else {
                val error = result?.get("error")?.toString()
                Log.e(TAG, "TTS streaming failed: $message")
                AiolaResponse(
                    success = false, message = message, error = error
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "TTS streaming error", e)
            AiolaResponse(
                success = false, message = "TTS streaming failed", error = e.message
            )
        }
    }

    /**
     * Utility Methods
     */

    fun isAuthenticated(): Boolean = currentAccessToken.isNotEmpty()

    fun getCurrentSessionId(): String = currentSessionId

    fun getSupportedLanguages(): List<String> =
        listOf("en", "de", "fr", "es", "pt", "zh", "ja", "it")

    fun getSupportedVoices(): List<String> =
        listOf("jess", "male", "female") // Add more as available

    fun getAudioFilesDir(): File = File(context.filesDir, "aiola_audio").apply {
        if (!exists()) mkdirs()
    }

    fun deleteAudioFile(filePath: String): Boolean {
        return try {
            File(filePath).delete()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete audio file: $filePath", e)
            false
        }
    }

    fun clearAllAudioFiles(): Int {
        var deletedCount = 0
        try {
            getAudioFilesDir().listFiles()?.forEach { file ->
                if (file.delete()) deletedCount++
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear audio files", e)
        }
        return deletedCount
    }

    /**
     * Private helper methods
     */

    private fun saveCredentials(apiKey: String, accessToken: String, sessionId: String) {
        sharedPrefs.edit {
            putString(KEY_API_KEY, apiKey).putString(KEY_ACCESS_TOKEN, accessToken)
                .putString(KEY_SESSION_ID, sessionId)
        }
    }

    private fun clearCredentials() {
        currentAccessToken = ""
        currentSessionId = ""
        sharedPrefs.edit { remove(KEY_ACCESS_TOKEN).remove(KEY_SESSION_ID) }
    }

    fun getSavedApiKey(): String = sharedPrefs.getString(KEY_API_KEY, "") ?: ""

    /**
     * Create sample audio file for testing
     */
    suspend fun createSampleAudioFile(): String = withContext(Dispatchers.IO) {
        try {
            val sampleFile = File(context.filesDir, "sample_audio.txt")
            sampleFile.writeText("This is a sample text file for testing. Replace with actual audio file.")
            sampleFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create sample file", e)
            ""
        }
    }
}