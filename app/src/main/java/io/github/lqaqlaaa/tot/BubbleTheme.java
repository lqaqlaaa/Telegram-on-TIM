package io.github.lqaqlaaa.tot; // 将气泡主题放入模块主包，供绘制端直接调用。

public final class BubbleTheme { // 固定无状态的气泡配色与圆角规则，不依赖 Android 控件。
    private BubbleTheme() {} // 禁止实例化，调用方只需传入当前气泡的参数。

    public static int color(boolean outgoing, boolean night) { // 按发送方向和夜间标志返回不透明 ARGB 底色。
        if (night) { // 夜间沿用原有的两侧深色底板，不推断正文颜色。
            return outgoing ? 0xFF2B5278 : 0xFF182533; // 发送用深蓝，接收用更暗的蓝灰。
        }
        return outgoing ? 0xFFE1FFC7 : 0xFFFFFFFF; // 日间发送用浅绿，接收用纯白。
    }

    public static int forSurface(boolean outgoing, boolean night, int original, float luminance) { // 使用调用方传入的原底 ARGB 和相对亮度选色，不依赖 Android API。
        if ((original >>> 24) != 0xFF || !Float.isFinite(luminance) || luminance < 0f || luminance > 1f) { // 排除非不透明底色、非有限亮度及越界值。
            return original; // 输入不符合选色条件时连同原透明度一起保留。
        }
        if (!night && luminance >= 0.70f) { // 日间仅对亮度达到 0.70 的浅底应用浅色方案。
            return color(outgoing, false); // 按收发方向选取日间底色。
        }
        if (luminance <= 0.40f) { // 将亮度恰为 0.40 的原底也归入深色分支。
            if (night) { // 夜间只替换深色原底。
                return color(outgoing, true); // 按收发方向复用夜间配色。
            }
            return outgoing ? 0xFF23734B : original; // 日间深底发送改用深绿，深底接收保持原色。
        }
        return original; // 中间亮度或夜间浅底均不改色。
    }

    public static float radiusPx(float density) { // 将固定的 12 dp 圆角换算为当前显示密度下的像素值。
        if (density > 0f && density <= Float.MAX_VALUE / 12f) { // 仅允许乘以 12 不溢出的正密度，排除 NaN 和无穷大。
            return 12f * density; // 保留小数像素，不提前取整。
        }
        return 0f; // 密度无效或换算会溢出时返回零半径。
    }
}
