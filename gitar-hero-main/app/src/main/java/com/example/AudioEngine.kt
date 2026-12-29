package com.example

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Audio Engine stabil berbasis MediaPlayer + interpolasi jam monotonik presisi tinggi
 * (SystemClock.elapsedRealtimeNanos) sehingga scrolling note highway halus pada 60/120 Hz.
 * Dilengkapi proteksi state agar tidak crash ketika lagu dihentikan, dijeda, atau diganti.
 */
class AudioEngine(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var isPrepared = false
    private var isPreparing = false
    private var isPlayingFlag = false
    private var durationCacheMs = 0L

    // High-precision Double clock anchor (bebas kehilangan pecahan nanodetik & bebas drift!)
    private var anchorPositionMs = 0.0
    private var anchorNanoTime = 0L
    private var onCompletionCallback: (() -> Unit)? = null

    // Efek suara khusus kalibrasi offset di layar Pengaturan (TIDAK ada SFX hit/miss di gameplay)
    private var soundPool: SoundPool? = null
    private var sfxTickId = 0

    init {
        initSoundPool()
    }

    private fun initSoundPool() {
        try {
            val sfxDir = File(context.cacheDir, "sfx").apply { if (!exists()) mkdirs() }
            // Hapus file SFX hit/miss lama bila tersisa di cache perangkat
            File(sfxDir, "hit_neon.wav").takeIf { it.exists() }?.delete()
            File(sfxDir, "miss_thud.wav").takeIf { it.exists() }?.delete()

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            soundPool = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(attrs)
                .build()

            val tickFile = File(sfxDir, "sync_tick.wav")
            if (!tickFile.exists()) writeToneWav(tickFile, freqStart = 1240.0, freqEnd = 1040.0, ms = 42, amp = 0.72)
            sfxTickId = soundPool?.load(tickFile.absolutePath, 1) ?: 0
        } catch (_: Exception) {
        }
    }

    fun playCalibrateTick() {
        if (sfxTickId == 0) return
        soundPool?.play(sfxTickId, 0.85f, 0.85f, 2, 0, 1.0f)
    }

    fun prepare(
        track: TrackInfo,
        onPrepared: (Long) -> Unit,
        onError: (String) -> Unit,
        onCompleted: () -> Unit,
    ) {
        stopAndRelease()
        onCompletionCallback = onCompleted
        isPreparing = true

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
            }

            val filePath = track.filePath
            val uriString = track.uriString
            when {
                filePath != null && File(filePath).exists() -> {
                    mp.setDataSource(filePath)
                }
                uriString != null -> {
                    val uri = Uri.parse(uriString)
                    val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                        ?: throw IllegalStateException("File audio tidak dapat diakses.")
                    pfd.use {
                        mp.setDataSource(it.fileDescriptor)
                    }
                }
                else -> throw IllegalStateException("Sumber audio tidak ditemukan.")
            }

            mp.setOnPreparedListener { player ->
                if (mediaPlayer !== player) return@setOnPreparedListener
                isPreparing = false
                isPrepared = true
                durationCacheMs = try {
                    player.duration.toLong().coerceAtLeast(track.durationMs)
                } catch (_: Exception) {
                    track.durationMs
                }
                anchorPositionMs = 0.0
                anchorNanoTime = SystemClock.elapsedRealtimeNanos()
                onPrepared(durationCacheMs)
            }

            mp.setOnCompletionListener { player ->
                if (mediaPlayer !== player) return@setOnCompletionListener
                isPlayingFlag = false
                onCompletionCallback?.invoke()
            }

            mp.setOnErrorListener { player, _, _ ->
                if (mediaPlayer !== player) return@setOnErrorListener true
                isPreparing = false
                isPrepared = false
                isPlayingFlag = false
                onError("Pemutar audio mengalami kendala.")
                true
            }

            mediaPlayer = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            isPreparing = false
            isPrepared = false
            stopAndRelease()
            onError(e.message ?: "Gagal membuka file audio.")
        }
    }

    fun play() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        try {
            if (!mp.isPlaying) {
                mp.start()
            }
            anchorPositionMs = mp.currentPosition.toDouble()
            anchorNanoTime = SystemClock.elapsedRealtimeNanos()
            isPlayingFlag = true
        } catch (_: Exception) {
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        try {
            if (mp.isPlaying) {
                mp.pause()
            }
            anchorPositionMs = mp.currentPosition.toDouble()
            anchorNanoTime = SystemClock.elapsedRealtimeNanos()
            isPlayingFlag = false
        } catch (_: Exception) {
        }
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        val clamped = positionMs.coerceIn(0L, durationCacheMs.coerceAtLeast(0L))
        try {
            mp.seekTo(clamped.toInt())
            anchorPositionMs = clamped.toDouble()
            anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        } catch (_: Exception) {
        }
    }

    fun getDurationMs(): Long = durationCacheMs

    fun isPlaying(): Boolean = isPlayingFlag && isPrepared

    /**
     * Mengembalikan posisi lagu saat ini dalam milidetik menggunakan jam monotonik Double
     * + phase-locked loop (PLL) halus terhadap MediaPlayer sehingga nol truncation-drift
     * dan bebas jitter di 60/120 Hz.
     */
    fun getPositionMs(): Long {
        val mp = mediaPlayer ?: return 0L
        if (!isPrepared) return 0L
        return try {
            val mpPos = mp.currentPosition.toDouble()
            if (!isPlayingFlag) {
                anchorPositionMs = mpPos
                anchorNanoTime = SystemClock.elapsedRealtimeNanos()
                mpPos.toLong()
            } else {
                val nowNano = SystemClock.elapsedRealtimeNanos()
                val elapsedMs = ((nowNano - anchorNanoTime) / 1_000_000.0).coerceIn(0.0, 250.0)
                val estimated = anchorPositionMs + elapsedMs
                val drift = mpPos - estimated
                val nextMs = when {
                    // Cegah note lari mendahului lagu saat AudioFlinger masih memanaskan buffer di 0ms
                    mpPos <= 0.0 && estimated > 10.0 -> 0.0
                    abs(drift) > 45.0 -> mpPos // Resinkronisasi cepat bila seek / stall / startup
                    abs(drift) > 3.0 -> estimated + (drift * 0.12).coerceIn(-6.0, 6.0)
                    else -> estimated
                }
                anchorPositionMs = nextMs.coerceAtLeast(0.0)
                anchorNanoTime = nowNano
                anchorPositionMs.toLong()
            }
        } catch (_: Exception) {
            anchorPositionMs.toLong().coerceAtLeast(0L)
        }
    }

    fun stopAndRelease() {
        isPlayingFlag = false
        isPrepared = false
        isPreparing = false
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            try {
                mp.setOnPreparedListener(null)
                mp.setOnCompletionListener(null)
                mp.setOnErrorListener(null)
                if (mp.isPlaying) mp.stop()
            } catch (_: Exception) {
            }
            try {
                mp.release()
            } catch (_: Exception) {
            }
        }
    }

    fun releaseAll() {
        stopAndRelease()
        try {
            soundPool?.release()
        } catch (_: Exception) {
        }
        soundPool = null
    }

    private fun writeToneWav(file: File, freqStart: Double, freqEnd: Double, ms: Int, amp: Double) {
        val sr = 22050
        val samples = (sr * ms) / 1000
        val pcm = ShortArray(samples)
        var phase = 0.0
        for (i in 0 until samples) {
            val t = i.toDouble() / samples
            val freq = freqStart + (freqEnd - freqStart) * t
            phase += 2.0 * PI * freq / sr
            val env = exp(-t * 5.2)
            val v = sin(phase) * env * amp
            pcm[i] = (v * 32000).toInt().coerceIn(-32767, 32767).toShort()
        }
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sr)
            putInt(sr * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { out ->
            out.write(header)
            val buf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (s in pcm) buf.putShort(s)
            out.write(buf.array())
        }
    }
}
