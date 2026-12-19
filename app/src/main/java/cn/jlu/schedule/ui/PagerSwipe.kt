package cn.jlu.schedule.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** 页面内控件（如座位图）可在手势期间锁定底部横向分页，避免滑动误触发页面切换。 */
val LocalPagerSwipeController = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }