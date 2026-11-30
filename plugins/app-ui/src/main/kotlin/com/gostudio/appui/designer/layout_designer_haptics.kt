package com.gostudio.appui.designer

import android.view.HapticFeedbackConstants
import android.view.View

internal fun View.designer_haptic(constant: Int) {
    performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
}
