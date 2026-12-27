package io.github.lqaqlaaa.tot; // 与布局类同包，直接核对六个包内像素字段。

import org.junit.Test; // 使用 JUnit 4 在普通 JVM 上测试布局，不加载 Android 控件。

import static org.junit.Assert.assertEquals; // 对每个字段分别比较独立给出的像素期望。
import static org.junit.Assert.assertNotNull; // 有效输入必须生成可用布局。
import static org.junit.Assert.assertNull; // 非法输入必须拒绝整个布局，不能只将单侧归零。

public class BubbleLayoutTest { // 用手算期望独立检查布局，不借用生产环境的边距或连接函数。
    @Test // 以标准密度区分四种位置及其上下接边。
    public void bothDirectionsKeepTextAlignedAcrossAllPositions() { // 每个位置都验证发送与接收，去尾时也要保留尾侧空间。
        checkBoth(BubblePosition.SINGLE, 1f, 12, 18, 13, 13, 5, 5); // 独立气泡上下均不接，正文各留八加五像素。
        checkBoth(BubblePosition.HEAD, 1f, 12, 18, 13, 9, 5, 1); // 首条仅下接，底部内缩降为一像素。
        checkBoth(BubblePosition.MID, 1f, 12, 18, 9, 9, 1, 1); // 中间条同时连接上下两边，左右留位保持不变。
        checkBoth(BubblePosition.TAIL, 1f, 12, 18, 9, 13, 1, 5); // 末条仅上接，底部恢复完整间隔。
    }

    @Test // 用能区分先加后舍与先舍后加的密度检查取整次序。
    public void roundsEachInsetSeparatelyFromVerticalPadding() { // 横向整侧换算，纵向基础值与内缩量各自换算。
        checkBoth(BubblePosition.SINGLE, 1.125f, 14, 20, 15, 15, 6, 6); // 尾侧整体为二十像素，拆成两段取整会误得二十一。
        checkBoth(BubblePosition.HEAD, 1.28125f, 15, 23, 16, 11, 6, 1); // 基础十像素另加六或一，合并取整会误得十七和十二。
        checkBoth(BubblePosition.TAIL, 1.3125f, 16, 24, 12, 18, 1, 7); // 基础十点五进为十一，再给底部加七而不是合并为十七。
        checkBoth(BubblePosition.MID, 1.5f, 18, 27, 14, 14, 2, 2); // 接边一点五像素向上取整为二，上下均加到十二像素上。
        checkBoth(BubblePosition.HEAD, 0.5f, 6, 9, 7, 5, 3, 1); // 半密度下两类内缩均恰逢半像素，不能截断。
    }

    @Test // 连续重绑定时新结果不能沿用旧方向、密度或上下接缝。
    public void rebindDoesNotLeakOrMutateEarlierLayout() { // 保留首个返回值，以便发现共享可变布局造成的串行污染。
        BubbleLayout first = BubbleLayout.of(true, BubblePosition.HEAD, 1f); // 建立发送首条，只有底部接边。
        check(first, 12, 13, 18, 9, 5, 1); // 先确认保留的布局具有预期初值。
        check(BubbleLayout.of(false, BubblePosition.TAIL, 2f), 36, 18, 24, 26, 2, 10); // 切换为双倍密度的接收末条，方向和接边一起反转。
        assertNull(BubbleLayout.of(false, null, 2f)); // 空位置不能复用上一条成功结果。
        check(BubbleLayout.of(false, BubblePosition.SINGLE, 1f), 18, 13, 12, 13, 5, 5); // 失败后重绑独立条，清除两端连接。
        check(first, 12, 13, 18, 9, 5, 1); // 再核对首次返回值，防止后续调用改写原对象。
    }

    @Test // 分别检查缺少位置、非法浮点数以及基础边距取整为零的情况。
    public void invalidInputRejectsWholeLayout() { // 在两个方向和所有位置验证失败路径。
        for (boolean outgoing : new boolean[]{false, true}) { // 依次核对接收和发送，避免只防护物理左侧。
            assertNull(BubbleLayout.of(outgoing, null, 1f)); // 即使密度正常，空位置也不能自动降级成独立条。
            for (BubblePosition position : BubblePosition.values()) { // 每种接边组合均必须执行输入检查。
                for (float density : new float[]{0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE, Float.MAX_VALUE}) { // 覆盖非正、非有限、极小及极大密度。
                    assertNull(BubbleLayout.of(outgoing, position, density)); // 不能返回带零边距或饱和整数的半有效布局。
                }
                assertNull(BubbleLayout.of(outgoing, position, 0.05f)); // 左右各取整为一而纵向基础值为零，仍须整体拒绝。
            }
        }
    }

    @Test // 以相邻的两个浮点数夹住十八倍密度的整数上限。
    public void overflowOnTailSideAloneRejectsBothDirections() { // 让普通侧和纵向仍然有效，专门检测尾侧越界。
        float lastSafe = 119_304_640f; // 该密度乘十八为二十一亿四千七百四十八万三千五百二十，仍在整数范围内。
        checkBoth(BubblePosition.HEAD, lastSafe, 1_431_655_680, 2_147_483_520, 1_550_960_320, 1_073_741_760, 596_523_200, 119_304_640); // 最大安全密度仍要正确生成上下不对称的布局。
        float overflow = Math.nextUp(lastSafe); // 下一个浮点数增加八，尾侧精确乘积达到二十一亿四千七百四十八万三千六百六十四。
        for (BubblePosition position : BubblePosition.values()) { // 无尾位置同样预留十八个密度单位，不能绕过上限检查。
            assertNull(BubbleLayout.of(false, position, overflow)); // 接收侧只有左边距越界也必须拒绝全部字段。
            assertNull(BubbleLayout.of(true, position, overflow)); // 发送侧只有右边距越界也必须拒绝全部字段。
        }
    }

    private static void checkBoth(BubblePosition position, float density, int side, int tail, int top, int bottom, int insetTop, int insetBottom) { // 只镜像物理左右，保持上下期望不变。
        check(BubbleLayout.of(true, position, density), side, top, tail, bottom, insetTop, insetBottom); // 发送时右侧额外留出尾部空间。
        check(BubbleLayout.of(false, position, density), tail, top, side, bottom, insetTop, insetBottom); // 接收时尾部空间移至左侧。
    }

    private static void check(BubbleLayout actual, int left, int top, int right, int bottom, int insetTop, int insetBottom) { // 用独立的六项整数期望检查一次工厂调用。
        assertNotNull("有效输入应返回布局", actual); // 先报告意外拒绝，再安全读取字段。
        assertEquals("左边距", left, actual.left); // 核对正文距物理左边的总像素数。
        assertEquals("上边距", top, actual.top); // 核对顶部基础边距与上内缩的和。
        assertEquals("右边距", right, actual.right); // 核对正文距物理右边的总像素数。
        assertEquals("下边距", bottom, actual.bottom); // 核对底部基础边距与下内缩的和。
        assertEquals("上内缩", insetTop, actual.insetTop); // 单独检查上接缝，避免总边距正确而图层内缩错误。
        assertEquals("下内缩", insetBottom, actual.insetBottom); // 单独检查下接缝，避免首末方向互换。
    }
}
