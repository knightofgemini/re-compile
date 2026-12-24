package io.github.knightofgemini.recompile.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import io.github.knightofgemini.recompile.data.Store

// Short vibrations (Settings > Vibration): a tick when a card is over a place it can go or a target is picked,
// a firm one when a move is made, a double buzz when a move isn't allowed, a long one when a line is compiled.
object Haptics {
    private fun go(v: View?, k: Int) { if (Store.haptics) v?.performHapticFeedback(k) }
    fun tick(v: View?) = go(v, HapticFeedbackConstants.CLOCK_TICK)
    fun confirm(v: View?) = go(v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    fun reject(v: View?) = go(v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
    fun heavy(v: View?) = go(v, HapticFeedbackConstants.LONG_PRESS)
}
