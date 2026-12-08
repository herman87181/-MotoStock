package com.motostock.mobile.escaner

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Señal de lectura confirmada por la PC: vibración corta y tono (el volumen lo manda el SO). */
class Retroalimentacion(private val context: Context) {
    fun confirmada() {
        val modo = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode
        if (modo == AudioManager.RINGER_MODE_SILENT) return // modo silencio: ni sonido ni vibración
        runCatching {
            val vibrador = if (Build.VERSION.SDK_INT >= 31) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrador.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (modo == AudioManager.RINGER_MODE_VIBRATE) return
        runCatching {
            val tono = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            tono.startTone(ToneGenerator.TONE_PROP_ACK, 120)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tono.release() }, 400)
        }
    }
}
