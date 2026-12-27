package io.github.lqaqlaaa.tot; // 仅引用同包的纯几何类型，测试无需 Android 运行环境。

import org.junit.Test; // 复用工程已有的 JUnit 4 测试入口。

import static org.junit.Assert.assertEquals; // 逐项比较手算的行框、控件总高和可见高度。
import static org.junit.Assert.assertNotNull; // 有效布局和字号必须生成尺寸。
import static org.junit.Assert.assertNull; // 非法输入和高度溢出必须整体拒绝。
import static org.junit.Assert.assertThrows; // 字体度量失效时应触发撤回而不是使用猜测值。

public class LineBoxTest { // 用独立期望重现固定下限使分组气泡高低不一的问题。
    @Test // 标准密度下每个密度像素等于一个物理像素。
    public void replacesLegacy42dpFloorRatherThanTakingItsMaximum() { // 分别断言旧可见高度和新总高度，防止两套公式一起算错。
        checkLegacy(BubblePosition.SINGLE, 36, 46); // 独立行自然总高已经超过旧下限，外间隙共十像素。
        checkLegacy(BubblePosition.HEAD, 36, 42); // 首行上五下一，旧下限刚好等于所需高度。
        checkLegacy(BubblePosition.MID, 40, 38); // 中行上下一，旧下限让可见部分多出四像素。
        checkLegacy(BubblePosition.TAIL, 36, 42); // 末行上一下五，恢复与首行相同的总高度。
    }

    private static void checkLegacy(BubblePosition position, int legacyVisible, int expectedHeight) { // 让相同的回归用例覆盖两个收发方向。
        for (boolean outgoing : new boolean[]{false, true}) { // 镜像左右留白不应影响纵向测量。
            BubbleLayout box = BubbleLayout.of(outgoing, position, 1f); // 使用实际气泡内距，避免手写一份布局替身。
            int gaps = box.insetTop + box.insetBottom; // 只有上下外间隙不属于可见背景。
            int legacy = Math.max(42, 20 + box.top + box.bottom); // 单独复现旧控件以四十二像素托底的测量结果。
            assertEquals(legacyVisible, legacy - gaps); // 证明旧中行比首尾更高，不能只比较控件总高。
            LineBox frame = LineBox.of(box, 16f); // 传入正常缩放下的十六像素字号。
            assertNotNull(frame); // 四种位置都应得到可用的行框。
            assertEquals(20, frame.line); // 中间容器中的文字层只需要一个行框，不重复计算容器内距。
            assertEquals(expectedHeight, frame.minimum); // 承载背景的控件随外间隙变化而改变下限。
            assertEquals(36, frame.minimum - gaps); // 所有气泡都应露出二十像素行框和两侧各八像素的基础内距。
        }
    }

    @Test // 保持密度不变，单独放大系统换算后的字体。
    public void enlargedTextDoesNotScalePaddingOrReintroduceTheFloor() { // 大字号的可见高度仍与分组位置无关。
        for (BubblePosition position : BubblePosition.values()) { // 检查独立、首、中、末四种接缝组合。
            BubbleLayout box = BubbleLayout.of(false, position, 1f); // 固定每侧基础内距为八像素。
            LineBox frame = LineBox.of(box, 32f); // 使用放大后的像素值，不假设设备的缩放曲线。
            assertEquals(40, frame.line); // 行框与字号一起增长，不锁死为二十像素。
            assertEquals(56, frame.minimum - box.insetTop - box.insetBottom); // 只扩大行框，基础内距仍共十六像素。
        }
    }

    @Test // 字号的小数部分应保留到最终行框取整。
    public void fractionalSizeAndNaturalSpacingKeepTallLinesIntact() { // 同时核对分数密度和多行文字的行间距补偿。
        LineBox frame = LineBox.of(BubbleLayout.of(true, BubblePosition.MID, 1.5f), 24.5f); // 每侧基础十二像素与接缝两像素已经分开取整。
        assertEquals(31, frame.line); // 三十点六二五像素舍入为三十一。
        assertEquals(59, frame.minimum); // 两侧各十四像素只计入承载背景的层一次。
        assertEquals(3, frame.extra(28)); // 较矮的自然行距只补足差额。
        assertEquals(0, frame.extra(31)); // 自然高度正好足够时不再额外加距。
        assertEquals(0, frame.extra(37)); // 较高的字体不能使用负行距强制压缩。
        assertThrows(IllegalArgumentException.class, () -> frame.extra(0)); // 零行距不是可用字体度量。
        assertThrows(IllegalArgumentException.class, () -> frame.extra(-1)); // 负度量不能转为正补偿。
    }

    @Test // 失败时不能把饱和整数交给视图。
    public void rejectsMissingInvalidAndOverflowingDimensions() { // 区分字号自身无效和仅在叠加内外间距时越界。
        BubbleLayout box = BubbleLayout.of(false, BubblePosition.HEAD, 1f); // 固定合法的布局以隔离字号错误。
        assertNull(LineBox.of(null, 16f)); // 缺失布局不能猜测上下外间隙。
        for (float size : new float[]{-1f, 0f, Float.MIN_VALUE, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.MAX_VALUE}) { // 覆盖非正、舍入为零、非有限及超大字号。
            assertNull(LineBox.of(box, size)); // 无效行框不能被基础内距掩盖。
        }
        float large = 1_717_986_816f; // 行框精确为二十一亿四千七百四十八万三千五百二十像素。
        LineBox safe = LineBox.of(BubbleLayout.of(true, BubblePosition.HEAD, 5f), large); // 首行内外间距共一百一十像素，尚未越界。
        assertEquals(2_147_483_630, safe.minimum); // 临近上限的合法高度不得被截断或误拒。
        assertNull(LineBox.of(BubbleLayout.of(true, BubblePosition.SINGLE, 5f), large)); // 改为独立行后内外间距共一百三十像素，总高越界。
    }
}
