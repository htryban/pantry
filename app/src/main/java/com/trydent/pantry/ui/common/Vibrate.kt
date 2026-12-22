package com.trydent.pantry.ui.common

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** The phone's vibration motor, or null when it has none. */
fun Context.vibrator(): Vibrator? {
    val v = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    return v?.takeIf { it.hasVibrator() }
}

/**
 * One firm buzz, "got it, move on". Drives the motor itself: phones may leave out the named haptic effects
 * (a Razr drops TEXT_HANDLE_MOVE without a word). Follows the system's touch feedback switch where it can.
 */
fun Context.buzz(ms: Long = 90) {
    val v = vibrator() ?: return
    val effect = VibrationEffect.createOneShot(ms, if (v.hasAmplitudeControl()) 255 else VibrationEffect.DEFAULT_AMPLITUDE)
    if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)) else v.vibrate(effect)
}
