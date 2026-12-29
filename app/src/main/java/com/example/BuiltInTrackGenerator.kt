package com.example

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Menghasilkan 3 lagu instrumental WAV asli secara offline di perangkat (tanpa hak cipta,
 * tanpa file kosong) agar pemain bisa langsung bermain dan mencoba analisis beat otomatis
 * tepat saat aplikasi dibuka, di samping fitur Pilih MP3 dari penyimpanan HP.
 */
object BuiltInTrackGenerator {
    private const val SAMPLE_RATE = 22050 // Cepat dibuat, ukuran kecil, suara tetap jernih

    private data class BuiltInSpec(
        val id: String,
        val title: String,
        val artist: String,
        val bpm: Float,
        val bars: Int,
        val style: Int,
        val accentIndex: Int,
    )

    private val SPECS = listOf(
        BuiltInSpec(
            id = "builtin_neon_pulse",
            title = "Neon Pulse",
            artist = "Cyberstage Synth • Bawaan",
            bpm = 128f,
            bars = 24,
            style = 0,
            accentIndex = 3, // Blue
        ),
        BuiltInSpec(
            id = "builtin_overdrive_riff",
            title = "Overdrive Riff",
            artist = "Voltage Guitar • Bawaan",
            bpm = 140f,
            bars = 26,
            style = 1,
            accentIndex = 1, // Red
        ),
        BuiltInSpec(
            id = "builtin_midnight_synth",
            title = "Midnight Groove",
            artist = "Arcade Bass • Bawaan",
            bpm = 104f,
            bars = 20,
            style = 2,
            accentIndex = 0, // Green
        ),
    )

    fun ensureBuiltInTracks(context: Context): List<TrackInfo> {
        val dir = File(context.filesDir, "tracks").apply { if (!exists()) mkdirs() }
        return SPECS.map { spec ->
            val file = File(dir, "${spec.id}.wav")
            val durationMs = ((spec.bars * 4f * 60_000f) / spec.bpm).toLong()
            if (!file.exists() || file.length() < 4096L) {
                synthesizeTrack(file, spec)
            }
            TrackInfo(
                id = spec.id,
                title = spec.title,
                artist = spec.artist,
                filePath = file.absolutePath,
                isBuiltIn = true,
                durationMs = durationMs,
                bpm = spec.bpm,
                accentColorIndex = spec.accentIndex,
            )
        }
    }

    private fun synthesizeTrack(target: File, spec: BuiltInSpec) {
        val beatSec = 60.0 / spec.bpm
        val sixteenthSec = beatSec / 4.0
        val totalSixteenths = spec.bars * 16
        val totalSamples = (totalSixteenths * sixteenthSec * SAMPLE_RATE).toInt()
        val pcm = ShortArray(totalSamples)

        // Skala minor pentatonik / power-chord frekuensi Hz
        val roots = when (spec.style) {
            0 -> doubleArrayOf(110.0, 110.0, 130.81, 98.0, 110.0, 146.83, 130.81, 98.0) // A minor synth
            1 -> doubleArrayOf(82.41, 82.41, 98.0, 110.0, 82.41, 123.47, 110.0, 98.0)  // E rock riff
            else -> doubleArrayOf(98.0, 98.0, 116.54, 130.81, 87.31, 87.31, 116.54, 130.81) // G groove
        }
        val leadOffsets = intArrayOf(0, 3, 5, 7, 10, 12, 7, 5, 3, 0, 7, 12, 10, 7, 5, 3)

        var kickEnv = 0.0
        var kickPhase = 0.0
        var snareEnv = 0.0
        var hatEnv = 0.0
        var leadEnv = 0.0
        var leadFreq = 220.0
        var leadPhase = 0.0
        var bassEnv = 0.0
        var bassFreq = 110.0
        var bassPhase = 0.0
        var rng = 1337L

        val samplesPerStep = (sixteenthSec * SAMPLE_RATE).toInt().coerceAtLeast(1)

        for (i in 0 until totalSamples) {
            val step = i / samplesPerStep
            val stepOffset = i % samplesPerStep
            val bar = step / 16
            val beatStep = step % 16

            // Trigger instrumen pada awal setiap 1/16 note
            if (stepOffset == 0) {
                val root = roots[bar % roots.size]
                val isKick = when (spec.style) {
                    0 -> beatStep % 4 == 0
                    1 -> beatStep == 0 || beatStep == 3 || beatStep == 6 || beatStep == 8 || beatStep == 12 || beatStep == 14
                    else -> beatStep == 0 || beatStep == 6 || beatStep == 10
                }
                if (isKick) {
                    kickEnv = 1.0
                    kickPhase = 0.0
                }

                val isSnare = beatStep == 4 || beatStep == 12
                if (isSnare) {
                    snareEnv = 0.9
                }

                val isHat = when (spec.style) {
                    0 -> beatStep % 2 == 0 || beatStep == 15
                    1 -> beatStep % 2 == 0
                    else -> beatStep % 2 == 1 || beatStep % 4 == 0
                }
                if (isHat) hatEnv = 0.45

                val isBass = when (spec.style) {
                    0 -> beatStep % 2 == 0
                    1 -> beatStep % 2 == 0 || beatStep == 11
                    else -> beatStep == 0 || beatStep == 3 || beatStep == 6 || beatStep == 8 || beatStep == 14
                }
                if (isBass) {
                    val oct = if (beatStep == 10 || beatStep == 14) 2.0 else 1.0
                    bassFreq = root * oct
                    bassEnv = 0.85
                }

                val playLead = when (spec.style) {
                    0 -> bar >= 2 && (beatStep % 2 == 0 || (bar % 4 == 3 && beatStep % 3 == 0))
                    1 -> bar >= 1 && (beatStep == 0 || beatStep == 2 || beatStep == 4 || beatStep == 7 || beatStep == 8 || beatStep == 11 || beatStep == 12 || beatStep == 14)
                    else -> bar >= 2 && (beatStep == 0 || beatStep == 4 || beatStep == 7 || beatStep == 10 || beatStep == 12)
                }
                if (playLead) {
                    val semi = leadOffsets[(step + bar * 2) % leadOffsets.size]
                    leadFreq = root * 2.0 * Math.pow(2.0, semi / 12.0)
                    leadEnv = 0.65
                }
            }

            // Pseudo-random noise generator cepat (deterministik)
            rng = (rng * 1664525L + 1013904223L) and 0xFFFFFFFFL
            val noise = ((rng and 0xFFFF).toDouble() / 32768.0) - 1.0

            // Kick drum (pitch drop sine)
            var sample = 0.0
            if (kickEnv > 0.001) {
                val kFreq = 48.0 + kickEnv * kickEnv * 145.0
                kickPhase += 2.0 * PI * kFreq / SAMPLE_RATE
                sample += sin(kickPhase) * kickEnv * 0.68
                kickEnv *= 0.9986
            }

            // Snare drum (tone + noise burst)
            if (snareEnv > 0.001) {
                sample += noise * snareEnv * 0.34
                sample += sin(2.0 * PI * 190.0 * i / SAMPLE_RATE) * snareEnv * 0.16
                snareEnv *= 0.9974
            }

            // Hi-hat (crisp short noise)
            if (hatEnv > 0.001) {
                sample += noise * hatEnv * 0.14
                hatEnv *= 0.991
            }

            // Synth/Rock bassline
            if (bassEnv > 0.001) {
                bassPhase += bassFreq / SAMPLE_RATE
                val saw = (bassPhase % 1.0) * 2.0 - 1.0
                val sq = if ((bassPhase % 1.0) < 0.5) 1.0 else -1.0
                val rawBass = if (spec.style == 1) tanh(saw * 2.4) else (saw * 0.6 + sq * 0.4)
                sample += rawBass * bassEnv * 0.28
                bassEnv *= 0.9990
            }

            // Lead / Guitar riff (overdriven harmonic saw)
            if (leadEnv > 0.001) {
                leadPhase += leadFreq / SAMPLE_RATE
                val s1 = (leadPhase % 1.0) * 2.0 - 1.0
                val s2 = sin(2.0 * PI * (leadPhase % 1.0))
                val fifth = sin(2.0 * PI * ((leadPhase * 1.498) % 1.0))
                val tone = if (spec.style == 1) {
                    tanh((s1 * 0.75 + fifth * 0.55) * 2.2)
                } else {
                    s1 * 0.45 + s2 * 0.45 + fifth * 0.15
                }
                sample += tone * leadEnv * 0.22
                leadEnv *= if (spec.style == 1) 0.9991 else 0.99935
            }

            // Fade-out lembut di 1 detik terakhir
            val remaining = totalSamples - i
            if (remaining < SAMPLE_RATE) {
                sample *= remaining.toDouble() / SAMPLE_RATE
            }

            val softClip = tanh(sample * 1.15)
            pcm[i] = (softClip * 30000.0).toInt().coerceIn(-32767, 32767).toShort()
        }

        writeWav(target, pcm, SAMPLE_RATE)
    }

    private fun writeWav(file: File, pcm: ShortArray, sampleRate: Int) {
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)            // PCM chunk size
            putShort(1)           // PCM format
            putShort(1)           // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)           // Block align
            putShort(16)          // Bits per sample
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()

        BufferedOutputStream(FileOutputStream(file)).use { out ->
            out.write(header)
            val buf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < pcm.size) {
                buf.clear()
                while (idx < pcm.size && buf.remaining() >= 2) {
                    buf.putShort(pcm[idx++])
                }
                out.write(buf.array(), 0, buf.position())
            }
        }
    }
}
