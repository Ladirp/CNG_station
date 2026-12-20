package cz.cng.stanice.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager

/** Short buzz when digits were read, so the phone can be put down without looking. */
fun buzz(context: Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator ?: return
    }
    if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
}
