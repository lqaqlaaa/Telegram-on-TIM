package io.github.lqaqlaaa.tot; // 将气泡主题放入模块主包，供绘制端直接调用。

public final class BubbleTheme { // 提供 Telegram Android 预设常量与当前圆角，不持有 Android 控件。
    private BubbleTheme() {} // 禁止实例化，调用方只需传入当前气泡的参数。

    public static int color(boolean outgoing, boolean night) { // 按发送方向和夜间标志返回不透明 ARGB 底色。
        if (night) { // 取官方 darkblue.attheme 的 chat_outBubble 和 chat_inBubble。
            return outgoing ? 0xFF3E618A : 0xFF232E3B; // 发送用深蓝，接收用更暗的蓝灰。
        }
        return outgoing ? 0xFFEFFFDE : 0xFFFFFFFF; // 取官方 ThemeColors.java 的默认发送浅绿和接收白色。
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

    public static float radiusPx(float density) { // 每次创建气泡按当前设置和窗口密度重算，不缓存旧半径。
        int dp = Appearance.current().radius; // 与设置预览共用 0 至 24 dp 的范围。
        if (dp == 0 || !(density > 0f) || density > Float.MAX_VALUE / dp) return 0f; // 直角、非法密度及乘法溢出时返回零。
        return dp * density; // 保留分数像素，交给实际路径按控件尺寸裁限。
    }
}
