package io.github.lqaqlaaa.tot; // 将气泡主题放入模块主包，供绘制端直接调用。

public final class BubbleTheme { // 固定无状态的气泡配色与圆角规则，不依赖 Android 控件。
    private BubbleTheme() {} // 禁止实例化，调用方只需传入当前气泡的参数。

    public static int color(boolean outgoing, boolean night) { // 按发送方向和夜间标志返回不透明 ARGB 底色。
        if (night) { // 夜间两侧都按白字选择深色背景。
            return outgoing ? 0xFF2B5278 : 0xFF182533; // 发送用深蓝，接收用更暗的蓝灰。
        }
        return outgoing ? 0xFF176CA5 : 0xFFF3F8FC; // 日间发送用蓝底配白字，接收用浅底配黑字。
    }

    public static float radiusPx(float density) { // 将固定的 16 dp 圆角换算为当前显示密度下的像素值。
        if (density > 0f && density <= Float.MAX_VALUE / 16f) { // 只允许正数且乘以 16 不溢出，NaN 也无法通过。
            return 16f * density; // 保留小数像素，不提前取整。
        }
        return 0f; // 密度无效或换算会溢出时返回零半径。
    }
}
