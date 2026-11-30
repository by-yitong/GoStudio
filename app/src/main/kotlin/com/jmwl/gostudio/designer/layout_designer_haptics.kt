package com.jmwl.gostudio.designer

import android.view.HapticFeedbackConstants
import android.view.View

/**
 * 设计器里的触感。
 *
 * 不看系统的「触摸时振动」开关（FLAG_IGNORE_GLOBAL_SETTING）：长按拿起组件、吸到中线上的那一下，
 * 是设计器操作手感的一部分。系统开关关着的时候别处只是少一点反馈，在这里却会是所有操作都没感觉
 * （2026-11-30 用户的手机上这个开关就是关的，长按拖组件一点震动都没有）。
 *
 * 该用多大的劲由系统按 [constant] 决定，也照常受静音、勿扰这些状态管。
 */
internal fun View.designer_haptic(constant: Int) {
    performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
}
