package com.lisa.ai.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams 16-bit mono PCM chunks from Gemini Live to the speaker off the main thread.
 *
 * - Chunks are queued in order and written with blocking AudioTrack writes on a dedicated worker.
 * - [endOfTurn] waits until the buffered tail has actually played before notifying [onTurnDrained],
 *   so lip-sync stays in sync with the last audible syllable.
 * - [stop] bumps a generation counter, flushes the queue and pauses/flushes the track for
 *   immediate barge-in without waiting for blocked writes.
 */
internal class LisaPcmAudioPlayer(
    private val onTurnDrained: () -> Unit,
) {
    private data class Chunk(
        val pcm: ByteArray?,
        val sampleRate: Int,
        val generation: Int,
    )

    private val lock = Object()
    private val queue = ArrayDeque<Chunk>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "lisa-pcm-player").apply { isDaemon = true }
    }
    private val started = AtomicBoolean(false)

    @Volatile
    private var released = false

    private var generation: Int = 0
    private var track: AudioTrack? = null
    private var trackRate: Int = 0
    private var framesWrittenInTrack: Long = 0L

    fun enqueue(pcm: ByteArray, sampleRate: Int) {
        if (pcm.isEmpty() || released) return
        synchronized(lock) {
            queue.addLast(
                Chunk(
                    pcm = pcm,
                    sampleRate = sampleRate.coerceIn(MIN_SAMPLE_RATE, MAX_SAMPLE_RATE),
                    generation = generation,
                ),
            )
            lock.notifyAll()
        }
        ensureWorker()
    }

    fun endOfTurn() {
        if (released) return
        synchronized(lock) {
            queue.addLast(Chunk(pcm = null, sampleRate = 0, generation = generation))
            lock.notifyAll()
        }
        ensureWorker()
    }

    /** Immediate barge-in: drop pending chunks and silence playback. */
    fun stop() {
        synchronized(lock) {
            generation++
            queue.clear()
            framesWrittenInTrack = 0L
            track?.let { active ->
                runCatching { active.pause() }
                runCatching { active.flush() }
                runCatching { active.stop() }
            }
            lock.notifyAll()
        }
    }

    fun release() {
        released = true
        stop()
        executor.shutdownNow()
        synchronized(lock) {
            runCatching { track?.release() }
            track = null
            trackRate = 0
        }
    }

    private fun ensureWorker() {
        if (started.compareAndSet(false, true)) {
            runCatching { executor.execute { workerLoop() } }
        }
    }

    private fun workerLoop() {
        while (!released) {
            val chunk: Chunk
            synchronized(lock) {
                while (queue.isEmpty() && !released) {
                    runCatching { lock.wait(250L) }
                }
                if (released) return
                chunk = queue.removeFirst()
            }

            if (chunk.pcm == null) {
                // End-of-turn marker: wait for the AudioTrack buffer tail to play out.
                drainTail(chunk.generation)
                continue
            }

            val active = ensureTrack(chunk.sampleRate, chunk.generation) ?: continue
            var offset = 0
            while (offset < chunk.pcm.size && !released) {
                if (!isCurrent(chunk.generation)) break
                val toWrite = minOf(chunk.pcm.size - offset, WRITE_CHUNK_BYTES)
                val written = runCatching {
                    active.write(chunk.pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                }.getOrDefault(-1)
                if (written <= 0) break
                offset += written
                synchronized(lock) {
                    if (chunk.generation == generation) {
                        framesWrittenInTrack += (written / BYTES_PER_FRAME).toLong()
                    }
                }
            }
        }
    }

    private fun drainTail(expectedGeneration: Int) {
        val active = synchronized(lock) {
            if (expectedGeneration != generation) return
            track
        } ?: return
        val deadline = SystemClock.uptimeMillis() + MAX_TAIL_WAIT_MS
        while (!released && isCurrent(expectedGeneration) && SystemClock.uptimeMillis() < deadline) {
            val framesWritten = synchronized(lock) {
                if (expectedGeneration != generation) return
                framesWrittenInTrack
            }
            val head = runCatching {
                (active.playbackHeadPosition.toLong() and 0xFFFF_FFFFL)
            }.getOrDefault(0L)
            if (head >= framesWritten) break
            runCatching { Thread.sleep(20L) }
        }
        if (released || !isCurrent(expectedGeneration)) return
        onTurnDrained()
    }

    private fun isCurrent(expectedGeneration: Int): Boolean =
        synchronized(lock) { expectedGeneration == generation }

    private fun ensureTrack(sampleRate: Int, expectedGeneration: Int): AudioTrack? {
        synchronized(lock) {
            if (expectedGeneration != generation) return null
            val existing = track
            if (existing != null &&
                trackRate == sampleRate &&
                runCatching { existing.state == AudioTrack.STATE_INITIALIZED }.getOrDefault(false)
            ) {
                if (runCatching { existing.playState != AudioTrack.PLAYSTATE_PLAYING }.getOrDefault(false)) {
                    runCatching { existing.play() }
                }
                return existing
            }
            runCatching { existing?.release() }
            track = null
            trackRate = 0
            framesWrittenInTrack = 0L
            val minBuffer = runCatching {
                AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
            }.getOrDefault(0)
            if (minBuffer <= 0) return null
            val created = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(maxOf(minBuffer, sampleRate / 2 * BYTES_PER_FRAME))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return null
            if (runCatching { created.state != AudioTrack.STATE_INITIALIZED }.getOrDefault(true)) {
                runCatching { created.release() }
                return null
            }
            track = created
            trackRate = sampleRate
            framesWrittenInTrack = 0L
            runCatching { created.play() }
            return created
        }
    }

    companion object {
        private const val MIN_SAMPLE_RATE = 8000
        private const val MAX_SAMPLE_RATE = 48000
        private const val BYTES_PER_FRAME = 2 // 16-bit mono
        private const val WRITE_CHUNK_BYTES = 4096
        private const val MAX_TAIL_WAIT_MS = 1500L
    }
}
