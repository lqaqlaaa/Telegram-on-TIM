package io.github.lqaqlaaa.tot; // 与包内枚举同包，在普通 JVM 上直接验证规则。

import org.junit.Test; // 使用 JUnit 4 标记独立用例。

import static org.junit.Assert.assertEquals; // 核对连接方向、尾巴和整像素内边距。
import static org.junit.Assert.assertSame; // 按枚举实例核对位置映射，不依赖显示文本。

public class BubblePositionTest { // 只测试纯 Java 规则，不加载 Android 或宿主类。
    private enum Style { // 用本地测试枚举模拟宿主声明名，故意打乱排列顺序。
        STYLE_MERGE_MSG_MID, // 模拟三条分组的中间条。
        STYLE_SINGLE_MSG_BUBBLE, // 模拟独立气泡。
        STYLE_MERGE_MSG_TAIL, // 模拟分组末条。
        STYLE_MERGE_MSG_HEAD, // 模拟分组首条。
        UNKNOWN; // 模拟未来新增的未知样式。

        @Override // 故意让显示文本与多数声明名不一致。
        public String toString() { // 模拟宿主改写枚举显示文本的情况。
            return "STYLE_MERGE_MSG_HEAD"; // 若误用显示文本，所有样式都会被错认成首条。
        }
    }

    @Test // 验证独立气泡不连接任何邻居。
    public void singleKeepsTail() { // 单独绑定一条明确的单条样式。
        assertShape(Style.STYLE_SINGLE_MSG_BUBBLE, BubblePosition.SINGLE, false, false, true); // 上下均断开且带尾。
    }

    @Test // 验证两条一组时只有一个接缝和一个尾巴。
    public void pairJoinsOnlyAtInnerEdges() { // 按首条、末条顺序模拟两次绑定。
        assertShape(Style.STYLE_MERGE_MSG_HEAD, BubblePosition.HEAD, false, true, false); // 首条只向下连接，不带尾。
        assertShape(Style.STYLE_MERGE_MSG_TAIL, BubblePosition.TAIL, true, false, true); // 末条向上连接并带尾。
    }

    @Test // 验证三条一组时中间条连接上下两侧。
    public void tripleKeepsOnlyLastTail() { // 依次核对三条轮廓，避免中间条重复带尾。
        assertShape(Style.STYLE_MERGE_MSG_HEAD, BubblePosition.HEAD, false, true, false); // 组首只连接中间条。
        assertShape(Style.STYLE_MERGE_MSG_MID, BubblePosition.MID, true, true, false); // 中间条两侧均连接且不带尾。
        assertShape(Style.STYLE_MERGE_MSG_TAIL, BubblePosition.TAIL, true, false, true); // 组末结束连接并显示唯一尾巴。
    }

    @Test // 用连续解析模拟回收后重新绑定，不声称执行真实控件回收。
    public void rebindSingleAfterGroupedRow() { // 分别从三个旧位置切回独立样式。
        for (Style old : new Style[]{Style.STYLE_MERGE_MSG_HEAD, Style.STYLE_MERGE_MSG_MID, Style.STYLE_MERGE_MSG_TAIL}) { // 覆盖所有旧连接方向。
            BubblePosition previous = BubblePosition.from(old); // 先解析被回收行的组内位置。
            assertEquals(true, previous.joinTop() || previous.joinBottom()); // 确认前一次绑定确实存在接缝。
            assertShape(Style.STYLE_SINGLE_MSG_BUBBLE, BubblePosition.SINGLE, false, false, true); // 新单条清除两端连接并恢复尾巴。
        }
    }

    @Test // 检查异常输入不能冒充宿主的合并样式。
    public void invalidStylesFallBackToSingle() { // 分别覆盖空值、未知枚举、同名字符串和普通对象。
        for (Object raw : new Object[]{null, Style.UNKNOWN, "STYLE_MERGE_MSG_HEAD", new Object()}) { // 同名字符串不是枚举，也必须拒绝。
            assertShape(raw, BubblePosition.SINGLE, false, false, true); // 所有异常输入都按独立气泡处理。
        }
    }

    @Test // 检查收发两侧镜像、整组固定留位和分数密度取整。
    public void paddingIsFixedAcrossPositions() { // 在每次解析不同位置后重新计算相同方向的边距。
        for (Style style : Style.values()) { // 涵盖单条、各分组位置和未知样式。
            BubblePosition.from(style); // 模拟当前行解析，确保边距不受上次分组结果影响。
            assertPadding(1f, 12, 18, 8); // 标准密度下尾侧比普通侧多 6 像素。
            assertPadding(2f, 24, 36, 16); // 双倍密度下每个方向的边距都应翻倍。
            assertPadding(1.125f, 14, 20, 9); // 尾侧合计 20.25 像素，不能把两段分别取整后加成 21。
            assertPadding(1.25f, 15, 23, 10); // 尾侧恰为 22.5 像素时应向上取整。
        }
    }

    @Test // 检查无效密度和溢出密度的安全回退。
    public void invalidDensitiesReturnZero() { // 覆盖非正数、非有限值与有限但换算越界的值。
        for (float density : new float[]{0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 300_000_000f, Float.MAX_VALUE}) { // 末两项连 8 dp 都超出整数范围。
            assertPadding(density, 0, 0, 0); // 所有物理方向均不得产生负数或溢出的边距。
        }
    }

    private static void assertShape(Object raw, BubblePosition expected, boolean top, boolean bottom, boolean tail) { // 同时校验位置与三项独立轮廓属性。
        BubblePosition actual = BubblePosition.from(raw); // 每次都从当前输入重新解析位置。
        assertSame(expected, actual); // 确认映射到指定枚举常量。
        assertEquals(expected + " 上接", top, actual.joinTop()); // 核对上接缝是否存在。
        assertEquals(expected + " 下接", bottom, actual.joinBottom()); // 核对下接缝是否存在。
        assertEquals(expected + " 尾巴", tail, actual.hasTail()); // 核对是否绘制尾巴。
    }

    private static void assertPadding(float density, int side, int tail, int vertical) { // 用同一组期望值核对左右镜像和上下留白。
        assertEquals(side, BubblePosition.leftPx(true, density)); // 发送气泡左侧只保留普通边距。
        assertEquals(tail, BubblePosition.rightPx(true, density)); // 发送气泡右侧始终留出尾巴空间。
        assertEquals(tail, BubblePosition.leftPx(false, density)); // 接收气泡左侧始终留出尾巴空间。
        assertEquals(side, BubblePosition.rightPx(false, density)); // 接收气泡右侧只保留普通边距。
        assertEquals(vertical, BubblePosition.verticalPx(density)); // 上下两边各使用同一垂直边距。
    }
}
