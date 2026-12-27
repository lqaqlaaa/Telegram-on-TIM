package io.github.lqaqlaaa.tot; // 在同包验证头像坐标，不启动 Android 或加载宿主。

import org.junit.Test; // 用 JUnit 4 独立运行各组几何边界用例。

import static org.junit.Assert.assertEquals; // 使用手算的长整数期望，避免比较时截断无效标记。

public class AvatarBoundsTest { // 所有输入均使用列表局部的整像素坐标。
    @Test // 组尾从屏幕下方进入时，头像先停靠再随之移动。
    public void followsTailAcrossVisibleBottom() { // 视口上下都有裁剪，不能把窗口高度当下边界。
        assertEquals(140L, AvatarBounds.top(40, 300, 20, 180, 40)); // 真实尾部还在屏幕外，底边停在一百八十。
        assertEquals(140L, AvatarBounds.top(40, 180, 20, 180, 40)); // 交接点与上一帧同高，不应跳动。
        assertEquals(139L, AvatarBounds.top(40, 179, 20, 180, 40)); // 尾部向上移动一像素，头像跟随一像素。
        assertEquals(70L, AvatarBounds.top(40, 110, 20, 180, 40)); // 组尾完全露出时不再停靠视口底部。
    }

    @Test // 上方已经滚出时不能反过来把头像固定在视口顶端。
    public void leavesThroughVisibleTop() { // 检验部分可见和完全离开的临界位置。
        assertEquals(100L, AvatarBounds.top(-200, 200, 10, 140, 40)); // 组首滚出但组尾未进，仍然贴住可视底。
        assertEquals(-29L, AvatarBounds.top(-90, 11, 10, 140, 40)); // 剩最后一像素时，完整头像起点应在视口上方。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(-90, 10, 10, 140, 40)); // 组尾与可视顶相接时交集为空。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(140, 190, 10, 140, 40)); // 组首恰在可视底时同样不应绘制。
    }

    @Test // 组顶是硬限制，空间不足时宁可裁剪也不能侵入上一组。
    public void neverCrossesGroupTop() { // 对比短组、刚进入视口的长组和刚好放得下的组。
        assertEquals(70L, AvatarBounds.top(70, 80, 10, 140, 40)); // 十像素高的短组只从自身顶部开始画。
        assertEquals(139L, AvatarBounds.top(139, 230, 10, 140, 40)); // 视口最下一像素刚露出新组时不向上跳。
        assertEquals(70L, AvatarBounds.top(70, 110, 10, 140, 40)); // 恰好容纳头像时，组顶与底部对齐的结果相同。
    }

    @Test // 准备布局或临时折叠时没有可用高度，不能沿用前一帧位置。
    public void rejectsEmptyAndReversedIntervals() { // 逐个构造无效参数，其他参数保持有效。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(40, 40, 0, 100, 20)); // 组高为零。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(50, 40, 0, 100, 20)); // 组底在组顶上方。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(10, 90, 30, 30, 20)); // 视口已完全折叠。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(10, 90, 40, 30, 20)); // 视口裁剪方向反转。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(10, 90, 0, 100, 0)); // 头像尚未测量。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.top(10, 90, 0, 100, -1)); // 负高度不能把坐标推过组尾。
    }

    @Test // 大跨度输入不应产生整数回绕或与隐藏标记冲突。
    public void handlesExtremeCoordinates() { // 直接检查坐标最小值和最大值附近的运算。
        int min = Integer.MIN_VALUE; // 最小整数也能作为合法组顶。
        int max = Integer.MAX_VALUE; // 用最大高度暴露先做整型减法的错误。
        assertEquals((long) min, AvatarBounds.top(min, min + 1, min, max, max)); // 差值小于整型下限时仍应限制在组顶。
        assertEquals(0L, AvatarBounds.top(min, max, min, max, max)); // 整个坐标范围参与裁剪时不需要计算会溢出的区间长度。
        assertEquals(max - 1L, AvatarBounds.top(max - 1, max, min, max, 1)); // 最后一像素仍然可见。
    }
}
