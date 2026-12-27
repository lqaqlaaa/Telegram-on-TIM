package io.github.lqaqlaaa.tot; // 让本地单测与被测主题使用同一包名。

import org.junit.Test; // 用 JUnit 4 标记可独立运行的测试方法。

import static org.junit.Assert.assertEquals; // 精确核对 ARGB 整数和可精确表示的像素值。
import static org.junit.Assert.assertTrue; // 直接按未舍入的对比度判断可读性。

public class BubbleThemeTest { // 仅用 JVM 验证主题，不加载 Android 或消息对象。
    private static final int ORIGINAL = 0xFF56789A; // 选用不在目标色板内的不透明原色，使换色与保留原色可区分。

    @Test // 将日夜与收发的四种组合列为配色回归用例。
    public void colorsMatchDirectionAndMode() { // 逐个比较完整 ARGB，连同不透明度一起检查。
        assertEquals(0xFFE1FFC7, BubbleTheme.color(true, false)); // 日间发送应为浅绿，配黑字。
        assertEquals(0xFFFFFFFF, BubbleTheme.color(false, false)); // 日间接收应为纯白，配黑字。
        assertEquals(0xFF2B5278, BubbleTheme.color(true, true)); // 夜间发送应为深蓝。
        assertEquals(0xFF182533, BubbleTheme.color(false, true)); // 夜间接收应为暗蓝灰。
    }

    @Test // 用交错调用检查上次输入是否污染后续结果。
    public void callsDoNotRetainPreviousInputs() { // 在同一测试中切换方向、模式和密度再切回。
        int firstColor = BubbleTheme.color(false, false); // 保存日间接收底色作为返回原场景时的基准。
        float firstRadius = BubbleTheme.radiusPx(1f); // 保存标准密度下的半径作为复查基准。
        assertEquals(0xFF2B5278, BubbleTheme.color(true, true)); // 切到夜间发送时必须使用新底色。
        assertEquals(36f, BubbleTheme.radiusPx(3f), 0f); // 切到三倍密度时，12 dp 应重算为 36 px。
        assertEquals(firstColor, BubbleTheme.color(false, false)); // 返回日间接收时不应沿用夜间发送色。
        assertEquals(firstRadius, BubbleTheme.radiusPx(1f), 0f); // 恢复标准密度后不得保留三倍半径。
    }

    @Test // 检查正常密度和乘法可表示范围的两端。
    public void validDensitiesScaleTwelveDp() { // 对可精确表示的结果要求零误差。
        assertEquals(12f, BubbleTheme.radiusPx(1f), 0f); // 标准密度下 12 dp 对应 12 px。
        assertEquals(19.875f, BubbleTheme.radiusPx(1.65625f), 0f); // 保留原分数密度，验证八分之一像素精度。
        assertEquals(19.5f, BubbleTheme.radiusPx(1.625f), 0f); // 另选恰好产生半像素的密度，防止提前取整。
        assertEquals(12f * Float.MIN_VALUE, BubbleTheme.radiusPx(Float.MIN_VALUE), 0f); // 最小正密度仍应产生非零半径。
        assertEquals(Float.MAX_VALUE, BubbleTheme.radiusPx(Float.MAX_VALUE / 12f), 0f); // 此商能精确表示，乘回 12 应恰好得到最大有限值。
    }

    @Test // 覆盖非法输入和紧邻安全上界的溢出输入。
    public void invalidOrOverflowingDensitiesReturnZero() { // 所有异常密度都应得到零而非负值、NaN 或无穷大。
        assertEquals(0f, BubbleTheme.radiusPx(0f), 0f); // 零密度不得生成圆角。
        assertEquals(0f, BubbleTheme.radiusPx(-1f), 0f); // 负密度不得生成负半径。
        assertEquals(0f, BubbleTheme.radiusPx(Float.NaN), 0f); // 非数值不得传入绘制结果。
        assertEquals(0f, BubbleTheme.radiusPx(Float.POSITIVE_INFINITY), 0f); // 正无穷必须回退为零。
        assertEquals(0f, BubbleTheme.radiusPx(Float.NEGATIVE_INFINITY), 0f); // 负无穷也必须回退为零。
        float overflow = Math.nextUp(Float.MAX_VALUE / 12f); // 取乘以 12 后首次溢出的相邻密度。
        assertEquals(0f, BubbleTheme.radiusPx(overflow), 0f); // 第一个乘法溢出点必须回退为零。
        assertEquals(0f, BubbleTheme.radiusPx(Float.MAX_VALUE), 0f); // 最大有限密度也不能生成无限半径。
    }

    @Test // 以假设的纯白或纯黑正文核对四种常规底色及深绿兼容色。
    public void assumedTextContrastMeetsMinimum() { // 普通正文的对比度必须至少为 4.5 比 1。
        assertTrue(contrast(BubbleTheme.color(true, false), 0.0) >= 4.5); // 日间浅绿发送底色假设黑字，亮度为 0。
        assertTrue(contrast(BubbleTheme.color(false, false), 0.0) >= 4.5); // 日间接收假设黑字，亮度为 0。
        assertTrue(contrast(BubbleTheme.color(true, true), 1.0) >= 4.5); // 夜间发送假设白字。
        assertTrue(contrast(BubbleTheme.color(false, true), 1.0) >= 4.5); // 夜间接收也假设白字。
        int darkGreen = BubbleTheme.forSurface(true, false, ORIGINAL, 0.40f); // 从日间深色发送分支取得实际兼容底色。
        assertTrue(contrast(darkGreen, 1.0) >= 4.5); // 深绿底需保证原有白字的对比度。
    }

    @Test // 验证亮色阈值本身、右邻值及最大有效亮度。
    public void lightSurfacesUseDayColorsOnlyByDay() { // 亮色原底只允许日间两侧换色。
        for (float y : new float[]{0.70f, Math.nextUp(0.70f), 1f}) { // 用相邻浮点值区分包含阈值与严格大于。
            assertSurfaces(ORIGINAL, y, 0xFFFFFFFF, 0xFFE1FFC7, ORIGINAL, ORIGINAL); // 日收白、日发浅绿，夜间均保留原色。
        }
    }

    @Test // 验证最低亮度、暗色阈值的左邻值及阈值本身。
    public void darkSurfacesPreserveDayIncomingAndSupportWhiteText() { // 暗底日间仅发送改深绿，夜间按方向换色。
        for (float y : new float[]{0f, Math.nextDown(0.40f), 0.40f}) { // 确保零和暗色上界都属于可换色范围。
            assertSurfaces(ORIGINAL, y, ORIGINAL, 0xFF23734B, 0xFF182533, 0xFF2B5278); // 顺序为日收、日发、夜收、夜发。
        }
    }

    @Test // 确认两个阈值之间的开区间没有换色分支。
    public void intermediateLuminancePreservesOriginal() { // 不确定文字明暗时所有方向和模式都应保留原色。
        for (float y : new float[]{Math.nextUp(0.40f), 0.55f, Math.nextDown(0.70f)}) { // 覆盖区间内两端最近的浮点值及中间值。
            assertSurfaces(ORIGINAL, y, ORIGINAL, ORIGINAL, ORIGINAL, ORIGINAL); // 逐项核对四种场景的完整原色。
        }
    }

    @Test // 拒绝非有限亮度以及紧邻合法范围的越界值。
    public void invalidLuminancePreservesOriginal() { // 越界时不得将亮度截到零或一再换色。
        for (float y : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, -Float.MIN_VALUE, Math.nextUp(1f)}) { // 区分非数、两端无穷和两端有限越界。
            assertSurfaces(ORIGINAL, y, ORIGINAL, ORIGINAL, ORIGINAL, ORIGINAL); // 任一模式和方向都应返回原色。
        }
    }

    @Test // 验证非不透明原色的优先回退规则。
    public void nonOpaqueSurfacesPreserveEveryChannel() { // 透明度不足时不得改动透明度或任何颜色通道。
        for (int original : new int[]{0x0056789A, 0x8056789A, 0xFE56789A}) { // 分别传入全透明、半透明和仅差一级即不透明的颜色。
            for (float y : new float[]{0.40f, 0.55f, 0.70f}) { // 覆盖通常会触发换色的两端阈值及中间区间。
                assertSurfaces(original, y, original, original, original, original); // 核对各组合返回的 ARGB 与输入逐位一致。
            }
        }
    }

    private static void assertSurfaces(int original, float y, int dayIn, int dayOut, int nightIn, int nightOut) { // 为同一原色和亮度逐项核对四个独立预期值。
        String context = "原色 0x" + Integer.toHexString(original) + "，亮度 " + y; // 让失败信息能定位到具体样本。
        assertEquals(context + "，日间接收", dayIn, BubbleTheme.forSurface(false, false, original, y)); // 检查日间接收分支。
        assertEquals(context + "，日间发送", dayOut, BubbleTheme.forSurface(true, false, original, y)); // 检查日间发送分支。
        assertEquals(context + "，夜间接收", nightIn, BubbleTheme.forSurface(false, true, original, y)); // 检查夜间接收分支。
        assertEquals(context + "，夜间发送", nightOut, BubbleTheme.forSurface(true, true, original, y)); // 检查夜间发送分支。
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
