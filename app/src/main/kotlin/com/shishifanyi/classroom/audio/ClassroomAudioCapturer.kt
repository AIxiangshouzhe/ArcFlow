package com.shishifanyi.classroom.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Thread-safe ring buffer holding only unsent PCM frames captured while the
 * WebSocket is disconnected or unable to send.
 */
class UnsentAudioRingBuffer(private val capacityBytes: Int) {
    private val buffer = ByteArray(capacityBytes)
    private var writePos = 0
    private var filled = false
    private val lock = Any()

    fun append(data: ByteArray, length: Int = data.size) {
        if (length <= 0 || capacityBytes <= 0) return
        synchronized(lock) {
            var offset = 0
            var remaining = length
            while (remaining > 0) {
                val space = buffer.size - writePos
                val toCopy = minOf(space, remaining)
                System.arraycopy(data, offset, buffer, writePos, toCopy)
                writePos += toCopy
                if (writePos >= buffer.size) {
                    writePos = 0
                    filled = true
                }
                offset += toCopy
                remaining -= toCopy
            }
        }
    }

    fun drain(): ByteArray {
        synchronized(lock) {
            val available = if (filled) buffer.size else writePos
            if (available == 0) return ByteArray(0)
            val result = ByteArray(available)
            val start = if (filled) writePos else 0
            val firstPart = minOf(available, buffer.size - start)
            System.arraycopy(buffer, start, result, 0, firstPart)
            if (firstPart < available) {
                System.arraycopy(buffer, 0, result, firstPart, available - firstPart)
            }
            writePos = 0
            filled = false
            return result
        }
    }

    fun clear() {
        synchronized(lock) {
            writePos = 0
            filled = false
        }
    }

    fun sizeBytes(): Int = synchronized(lock) { if (filled) buffer.size else writePos }
}

/**
 * Captures 16kHz mono 16-bit PCM frames (100ms = 3200 bytes) with optional
 * hardware + software AGC for far-field classroom audio, plus a ~10s ring buffer
 * for unsent audio replay across WebSocket reconnects.
 */
class ClassroomAudioCapturer(
    private val sampleRateHz: Int = SAMPLE_RATE_HZ,
    private val frameBytes: Int = FRAME_BYTES_100MS
) {
    private val unsentBuffer = UnsentAudioRingBuffer(RING_BUFFER_BYTES)

    @Volatile
    private var softwareGain = 1.0

    @Volatile
    var agcEnabled: Boolean = true

    @Volatile
    var isPaused: Boolean = false

    fun clearUnsentBuffer() = unsentBuffer.clear()

    fun bufferUnsentFrame(pcm: ByteArray) {
        if (pcm.isNotEmpty()) unsentBuffer.append(pcm, pcm.size)
    }

    /** Returns buffered unsent PCM audio in chronological order and clears the buffer. */
    fun drainUnsentAudio(): ByteArray = unsentBuffer.drain()

    @SuppressLint("MissingPermission")
    suspend fun captureLoop(
        onFrame: (pcm: ByteArray, rmsLevel: Float) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val minBufSize = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufSize <= 0) {
            onError("无法初始化麦克风缓冲区")
            return@withContext
        }
        val bufferSize = maxOf(minBufSize * 2, frameBytes * 4)

        val record = tryCreateAudioRecord(bufferSize)
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            onError("无法打开麦克风，请检查录音权限或是否有其他应用占用")
            return@withContext
        }

        val hwAgc = runCatching {
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(record.audioSessionId)?.apply { enabled = agcEnabled }
            } else null
        }.getOrNull()

        val hwNs = runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        val readBuffer = ByteArray(frameBytes)
        try {
            record.startRecording()
            while (isActive && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                var filled = 0
                while (filled < frameBytes && isActive) {
                    val read = record.read(readBuffer, filled, frameBytes - filled)
                    if (read < 0) {
                        onError("麦克风读取异常 ($read)")
                        return@withContext
                    }
                    if (read == 0) continue
                    filled += read
                }
                if (filled < frameBytes) break

                runCatching { hwAgc?.enabled = agcEnabled }

                if (isPaused) {
                    onFrame(ByteArray(0), 0f)
                    continue
                }

                val outFrame = readBuffer.copyOf(filled)
                val rms = processPcmInPlace(outFrame, agcEnabled)
                onFrame(outFrame, rms)
            }
        } catch (t: Throwable) {
            if (isActive) {
                onError("录音线程异常: ${t.message ?: t.javaClass.simpleName}")
            }
        } finally {
            runCatching { hwAgc?.release() }
            runCatching { hwNs?.release() }
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryCreateAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    sampleRateHz,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            candidate?.release()
        }
        return null
    }

    /**
     * Applies gentle software AGC with soft tanh limiting when [applyAgc] is true.
     * Returns normalized RMS amplitude in [0f, 1f].
     */
    private fun processPcmInPlace(pcm: ByteArray, applyAgc: Boolean): Float {
        val sampleCount = pcm.size / 2
        if (sampleCount == 0) return 0f

        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
        }
        val rawRms = sqrt(sumSq / sampleCount)

        if (applyAgc && rawRms > NOISE_FLOOR_RMS) {
            val targetRms = 0.14
            val desiredGain = (targetRms / rawRms).coerceIn(1.0, MAX_SW_GAIN)
            val alpha = if (desiredGain < softwareGain) 0.35 else 0.08
            softwareGain += (desiredGain - softwareGain) * alpha
        } else if (!applyAgc) {
            softwareGain = 1.0
        }

        val gain = softwareGain
        var outSumSq = 0.0
        if (abs(gain - 1.0) > 0.02) {
            for (i in 0 until sampleCount) {
                val lo = pcm[i * 2].toInt() and 0xFF
                val hi = pcm[i * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                val boosted = (sample / 32768.0) * gain
                // Soft limiter to prevent hard digital clipping on sudden coughs or desk knocks
                val limited = if (abs(boosted) > 0.85) tanh(boosted) else boosted
                val outSample = (limited * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                pcm[i * 2] = (outSample and 0xFF).toByte()
                pcm[i * 2 + 1] = ((outSample shr 8) and 0xFF).toByte()
                outSumSq += limited * limited
            }
            return (sqrt(outSumSq / sampleCount) * 3.2).toFloat().coerceIn(0f, 1f)
        }

        return (rawRms * 3.2).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16000
        const val FRAME_BYTES_100MS = 3200 // 16000 * 2 bytes * 0.1s
        const val RING_BUFFER_BYTES = SAMPLE_RATE_HZ * 2 * 10 // 10 seconds
        private const val NOISE_FLOOR_RMS = 0.008
        private const val MAX_SW_GAIN = 4.5
    }
}
