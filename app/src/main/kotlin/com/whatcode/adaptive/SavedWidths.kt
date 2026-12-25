package com.whatcode.adaptive

import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks

/** The layout widths as saved; [WindowSize] itself has no Android in it. */
fun savedWidths(saved: TweakSettings) = WindowSize.Widths(
    splitFrom = saved[Tweaks.SPLIT_FROM],
    dockFrom = saved[Tweaks.DOCK_FROM],
    dockMin = saved[Tweaks.DOCK_MIN],
    dockMax = saved[Tweaks.DOCK_MAX],
    dockPercent = saved[Tweaks.DOCK_SHARE],
)
