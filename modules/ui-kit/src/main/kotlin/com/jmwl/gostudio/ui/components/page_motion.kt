package com.jmwl.gostudio.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.jmwl.gostudio.ui.theme.motion

/** iOS 风格的页面推入 / 返回转场:推入时新页整页从右侧滑入、旧页向左让位 30%,返回时反向;转场不带淡入淡出,使用它的页面必须自己有不透明底色;时长与缓动取 motion.PAGE / motion.push。 */
object page_motion {
    /** 旧页让位比例的分子,与 PARALLAX_DENOMINATOR 合成 3/10,即旧页随转场滑走自身宽度的 30%。 */
    const val PARALLAX_NUMERATOR = 3
    /** 旧页让位比例的分母,见 PARALLAX_NUMERATOR。 */
    const val PARALLAX_DENOMINATOR = 10

    /** 推入时新页的入场:整页从右侧滑入。 */
    fun push_enter(): EnterTransition =
        slideInHorizontally(tween(motion.PAGE, easing = motion.push)) { it }

    /** 推入时旧页的退场:向左让位 30%,不全滑出。 */
    fun push_exit(): ExitTransition =
        slideOutHorizontally(tween(motion.PAGE, easing = motion.push)) {
            -it * PARALLAX_NUMERATOR / PARALLAX_DENOMINATOR
        }

    /** 返回时旧页的入场:从左侧让位 30% 处滑回原位。 */
    fun pop_enter(): EnterTransition =
        slideInHorizontally(tween(motion.PAGE, easing = motion.push)) {
            -it * PARALLAX_NUMERATOR / PARALLAX_DENOMINATOR
        }

    /** 返回时新页的退场:整页向右滑出。 */
    fun pop_exit(): ExitTransition =
        slideOutHorizontally(tween(motion.PAGE, easing = motion.push)) { it }
}
