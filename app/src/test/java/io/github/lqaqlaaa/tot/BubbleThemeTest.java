package io.github.lqaqlaaa.tot; // 让本地单测与被测主题使用同一包名。

import org.junit.Test; // 用 JUnit 4 标记可独立运行的测试方法。

import static org.junit.Assert.assertEquals; // 精确核对 ARGB 整数和可精确表示的像素值。
import static org.junit.Assert.assertTrue; // 直接按未舍入的对比度判断可读性。

public class BubbleThemeTest { // 仅用 JVM 验证主题，不加载 Android 或消息对象。
    @Test // 将日夜与收发的四种组合列为配色回归用例。
    public void colorsMatchDirectionAndMode() { // 逐个比较完整 ARGB，连同不透明度一起检查。
        assertEquals(0xFF176CA5, BubbleTheme.color(true, false)); // 日间发送应为深天蓝。
        assertEquals(0xFFF3F8FC, BubbleTheme.color(false, false)); // 日间接收应为浅蓝白。
        assertEquals(0xFF2B5278, BubbleTheme.color(true, true)); // 夜间发送应为深蓝。
        assertEquals(0xFF182533, BubbleTheme.color(false, true)); // 夜间接收应为暗蓝灰。
    }

    @Test // 用交错调用检查上次输入是否污染后续结果。
    public void callsDoNotRetainPreviousInputs() { // 在同一测试中切换方向、模式和密度再切回。
        int firstColor = BubbleTheme.color(false, false); // 保存日间接收底色作为返回原场景时的基准。
        float firstRadius = BubbleTheme.radiusPx(1f); // 保存标准密度下的半径作为复查基准。
        assertEquals(0xFF2B5278, BubbleTheme.color(true, true)); // 切到夜间发送时必须使用新底色。
        assertEquals(48f, BubbleTheme.radiusPx(3f), 0f); // 切到三倍密度时必须重算半径。
        assertEquals(firstColor, BubbleTheme.color(false, false)); // 返回日间接收时不应沿用夜间发送色。
        assertEquals(firstRadius, BubbleTheme.radiusPx(1f), 0f); // 恢复标准密度后不得保留三倍半径。
    }

    @Test // 检查正常密度和乘法可表示范围的两端。
    public void validDensitiesScaleSixteenDp() { // 对可精确表示的结果要求零误差。
        assertEquals(16f, BubbleTheme.radiusPx(1f), 0f); // 标准密度下 16 dp 对应 16 px。
        assertEquals(26.5f, BubbleTheme.radiusPx(1.65625f), 0f); // 分数密度应保留半像素，不能截断。
        assertEquals(16f * Float.MIN_VALUE, BubbleTheme.radiusPx(Float.MIN_VALUE), 0f); // 最小正密度仍应产生非零半径。
        assertEquals(Float.MAX_VALUE, BubbleTheme.radiusPx(Float.MAX_VALUE / 16f), 0f); // 恰好可换算的上界仍然有效。
    }

    @Test // 覆盖非法输入和紧邻安全上界的溢出输入。
    public void invalidOrOverflowingDensitiesReturnZero() { // 所有异常密度都应得到零而非负值、NaN 或无穷大。
        assertEquals(0f, BubbleTheme.radiusPx(0f), 0f); // 零密度不得生成圆角。
        assertEquals(0f, BubbleTheme.radiusPx(-1f), 0f); // 负密度不得生成负半径。
        assertEquals(0f, BubbleTheme.radiusPx(Float.NaN), 0f); // 非数值不得传入绘制结果。
        assertEquals(0f, BubbleTheme.radiusPx(Float.POSITIVE_INFINITY), 0f); // 正无穷必须回退为零。
        assertEquals(0f, BubbleTheme.radiusPx(Float.NEGATIVE_INFINITY), 0f); // 负无穷也必须回退为零。
        float overflow = Math.nextUp(Float.MAX_VALUE / 16f); // 取刚超过安全上界的第一个可表示密度。
        assertEquals(0f, BubbleTheme.radiusPx(overflow), 0f); // 第一个乘法溢出点必须回退为零。
        assertEquals(0f, BubbleTheme.radiusPx(Float.MAX_VALUE), 0f); // 最大有限密度也不能生成无限半径。
    }

    @Test // 以假设的纯白或纯黑正文核对四种气泡底色。
    public void assumedTextContrastMeetsMinimum() { // 普通正文的对比度必须至少为 4.5 比 1。
        assertTrue(contrast(BubbleTheme.color(true, false), 1.0) >= 4.5); // 日间发送假设白字，亮度为 1。
        assertTrue(contrast(BubbleTheme.color(false, false), 0.0) >= 4.5); // 日间接收假设黑字，亮度为 0。
        assertTrue(contrast(BubbleTheme.color(true, true), 1.0) >= 4.5); // 夜间发送假设白字。
        assertTrue(contrast(BubbleTheme.color(false, true), 1.0) >= 4.5); // 夜间接收也假设白字。
    }

    private static double contrast(int argb, double textY) { // 用气泡的不透明底色和假设的文字亮度计算 WCAG 对比度。
        double red = linear((argb >>> 16) & 0xFF); // 去除透明度等高位，仅线性化红通道。
        double green = linear((argb >>> 8) & 0xFF); // 提取并线性化绿通道。
        double blue = linear(argb & 0xFF); // 提取并线性化最低八位的蓝通道。
        double y = 0.2126 * red + 0.7152 * green + 0.0722 * blue; // 按各通道的亮度权重合成背景相对亮度。
        return (Math.max(y, textY) + 0.05) / (Math.min(y, textY) + 0.05); // 较亮一侧作分子，两侧均加标准偏移量。
    }

    private static double linear(int channel) { // 将一个八位 sRGB 通道转换为线性光强。
        double s = channel / 255.0; // 用浮点除法把通道值归一到零至一。
        if (s <= 0.04045) { // 低于或等于 sRGB 分段阈值时采用线性段。
            return s / 12.92; // 消除暗部编码的线性增益。
        }
        return Math.pow((s + 0.055) / 1.055, 2.4); // 其余通道值按 sRGB 幂函数解码。
    }
}
