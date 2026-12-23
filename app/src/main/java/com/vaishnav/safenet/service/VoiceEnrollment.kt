package com.vaishnav.safenet.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.domain.VoiceOwnerLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Records a short enrollment sample on-device; audio is never saved or
 * uploaded — only derived features/contour are kept in LocalStore. */
object VoiceEnrollment {
    data class Sample(val features: List<Double>, val contour: List<Double>)

    suspend fun recordSample(context: Context, durationMs: Long = 2_500): Sample? =
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED) return@withContext null
            val rate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return@withContext null
            val total = (rate * durationMs / 1000).toInt()
            val pcm = ShortArray(total)
            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, total * 2))
                if (recorder.state != AudioRecord.STATE_INITIALIZED)
                    return@withContext null
                recorder.startRecording()
                var read = 0
                while (read < total) {
                    val n = recorder.read(pcm, read, total - read)
                    if (n <= 0) break
                    read += n
                }
                val trimmed = if (read in 1 until total) pcm.copyOf(read) else pcm
                Sample(
                    VoiceOwnerLogic.extractFeatures(trimmed, rate),
                    VoiceOwnerLogic.rmsContourFromPcm(trimmed)
                )
            } catch (e: Exception) {
                null
            } finally {
                try { recorder?.stop() } catch (e: Exception) { /* ignore */ }
                try { recorder?.release() } catch (e: Exception) { /* ignore */ }
            }
        }
}
