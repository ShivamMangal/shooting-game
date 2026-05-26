package com.example.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.sin

object SoundEngine {
    private const val TAG = "SoundEngine"
    private const val SAMPLE_RATE = 22050
    private val scope = CoroutineScope(Dispatchers.Default)
    private var isMuted = false

    fun toggleMute(): Boolean {
        isMuted = !isMuted
        return isMuted
    }

    fun isMuted() = isMuted

    // Sound 1: Laser Shoot (Downward Frequency sweep)
    fun playLaserShoot(type: WeaponType = WeaponType.PLASMA) {
        if (isMuted) return
        scope.launch {
            try {
                val durationSec = when(type) {
                    WeaponType.PLASMA -> 0.12f
                    WeaponType.BURST -> 0.08f
                    WeaponType.SHOTGUN -> 0.15f
                    WeaponType.RAILGUN -> 0.25f
                    WeaponType.ROCKET -> 0.20f
                }
                
                val startFreq = when(type) {
                    WeaponType.PLASMA -> 900.0
                    WeaponType.BURST -> 1200.0
                    WeaponType.SHOTGUN -> 400.0
                    WeaponType.RAILGUN -> 1800.0
                    WeaponType.ROCKET -> 500.0
                }
                
                val endFreq = when(type) {
                    WeaponType.PLASMA -> 300.0
                    WeaponType.BURST -> 600.0
                    WeaponType.SHOTGUN -> 150.0
                    WeaponType.RAILGUN -> 100.0
                    WeaponType.ROCKET -> 80.0
                }

                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val buffer = ShortArray(numSamples)

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val progress = t / durationSec
                    // Exponential or linear frequency slide
                    val currentFreq = startFreq + (endFreq - startFreq) * progress
                    // Sweep phase integration
                    // For static frequency, it's sin(2 * pi * f * t). 
                    // For sweep, we integrate frequency: phase = 2 * pi * integral(f(t)) dt
                    val phase = 2.0 * Math.PI * (startFreq * t + 0.5 * (endFreq - startFreq) * t * t / durationSec)
                    
                    var sample = sin(phase)
                    
                    // Add some harmonics for specific weapons
                    if (type == WeaponType.RAILGUN) {
                        sample += 0.5 * sin(2.0 * phase) + 0.25 * sin(3.0 * phase)
                        sample = sample.coerceIn(-1.0, 1.0)
                    } else if (type == WeaponType.SHOTGUN) {
                        // Distort Shotgun for gritty feel over mono
                        sample = if (sample > 0.0) 0.8 else -0.8
                    }

                    // Apply amplitude envelope (fade out at the end)
                    val envelope = if (progress > 0.8f) (1.0 - progress) / 0.2 else 1.0
                    buffer[i] = (sample * 25000.0 * envelope).toInt().toShort()
                }

                playPCMBytes(buffer)
            } catch (e: Exception) {
                Log.e(TAG, "Laser sound synthesis failed", e)
            }
        }
    }

    // Sound 2: Hit Sound (Very short high metallic chirp)
    fun playHitBeep() {
        if (isMuted) return
        scope.launch {
            try {
                val durationSec = 0.05f
                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val progress = t / durationSec
                    val freq = 1600.0 - 600.0 * progress
                    val sample = sin(2.0 * Math.PI * freq * t)
                    val envelope = 1.0 - progress
                    buffer[i] = (sample * 18000.0 * envelope).toInt().toShort()
                }
                
                playPCMBytes(buffer)
            } catch (e: Exception) {
                Log.e(TAG, "Hit beep sound failed", e)
            }
        }
    }

    // Sound 3: Explosion (White noise with low-frequency overlay, decaying)
    fun playExplosion() {
        if (isMuted) return
        scope.launch {
            try {
                val durationSec = 0.45f
                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                
                var lowFreqPhase = 0.0
                
                for (i in 0 until numSamples) {
                    val progress = i.toFloat() / numSamples
                    
                    // Generate pseudo-random white noise [-1.0, 1.0]
                    val whiteNoise = (Math.random() * 2.0 - 1.0)
                    
                    // Generate a low rumble sine wave
                    val rumbleFreq = 80.0 * (1.0 - progress)
                    lowFreqPhase += 2.0 * Math.PI * rumbleFreq / SAMPLE_RATE
                    val rumble = sin(lowFreqPhase)
                    
                    // Mix white noise and low rumble
                    var mixed = whiteNoise * 0.4 + rumble * 0.6
                    
                    // Envelope: fast attack, logarithmic decay
                    val envelope = (1.0 - progress) * (1.0 - progress)
                    
                    buffer[i] = (mixed * 22000.0 * envelope).toInt().toShort()
                }
                
                playPCMBytes(buffer)
            } catch (e: Exception) {
                Log.e(TAG, "Explosion synthesis failed", e)
            }
        }
    }

    // Sound 4: Power-up Booster Pickup (Ascending Arpeggio)
    fun playPickup(type: PickupType) {
        if (isMuted) return
        scope.launch {
            try {
                val durationSec = 0.25f
                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                
                // Arpeggio notes depending on pickup type
                val baseFreq = when (type) {
                    PickupType.HEALTH -> 523.25 // C5
                    PickupType.SHIELD -> 587.33 // D5
                    PickupType.QUAD_DAMAGE -> 659.25 // E5
                    PickupType.MEGA_STATS -> 783.99 // G5
                }
                
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val progress = t / durationSec
                    
                    // Cycle through chord notes: Base -> Third -> Fifth -> Octave
                    val currentFreq = when {
                        progress < 0.25f -> baseFreq
                        progress < 0.50f -> baseFreq * 1.25 // Major Third
                        progress < 0.75f -> baseFreq * 1.50 // Perfect Fifth
                        else -> baseFreq * 2.0 // Octave
                    }
                    
                    val sample = sin(2.0 * Math.PI * currentFreq * t)
                    val envelope = if (progress > 0.8) (1.0 - progress) / 0.2 else 1.0
                    
                    buffer[i] = (sample * 16000.0 * envelope).toInt().toShort()
                }
                
                playPCMBytes(buffer)
            } catch (e: Exception) {
                Log.e(TAG, "Pickup synthesis failed", e)
            }
        }
    }

    // Sound 5: Weapon Reload (Mechanical quick double-clicks)
    fun playReload() {
        if (isMuted) return
        scope.launch {
            try {
                val durationSec = 0.30f
                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val buffer = ShortArray(numSamples)
                
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val progress = t / durationSec
                    
                    // Construct 2 mechanical sounds at 0.05s and 0.18s
                    var sample = 0.0
                    if (t in 0.02..0.06) {
                        val localT = t - 0.02
                        sample = sin(2.0 * Math.PI * 1100.0 * localT) * (1.0 - (localT / 0.04))
                    } else if (t in 0.16..0.22) {
                        val localT = t - 0.16
                        sample = sin(2.0 * Math.PI * 850.0 * localT) * (1.0 - (localT / 0.06))
                    }
                    
                    buffer[i] = (sample * 18000.0).toInt().toShort()
                }
                
                playPCMBytes(buffer)
            } catch (e: Exception) {
                Log.e(TAG, "Reload sound failed", e)
            }
        }
    }

    // Synchronous local playback helper using native AudioTrack API
    private fun playPCMBytes(pcmData: ShortArray) {
        val minBufferSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        
        val bufferSize = pcmData.size.coerceAtLeast(minBufferSize)
        
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize * 2) // short is 2 bytes
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
            
        try {
            audioTrack.write(pcmData, 0, pcmData.size)
            audioTrack.play()
            
            // Release resources after playback
            // Standard static playback plays asynchronously, we monitor it or release manually
            scope.launch {
                val playDurationMs = (pcmData.size.toFloat() / SAMPLE_RATE * 1000).toLong()
                kotlinx.coroutines.delay(playDurationMs + 200)
                try {
                    audioTrack.stop()
                    audioTrack.release()
                } catch (ignored: Exception) {}
            }
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack play failed", e)
            try { audioTrack.release() } catch (ignored: Exception) {}
        }
    }
}
