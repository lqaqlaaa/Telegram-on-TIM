package io.github.lqaqlaaa.tot; // 与生产几何方法同包，不加载 TIM 或创建 Android 控件。

import org.junit.Test; // 按 JUnit 4 约定执行尺寸边界测试。

import static org.junit.Assert.assertEquals; // 核对整数像素和等比缩放系数。
import static org.junit.Assert.assertNotNull; // 正常输入必须产生可用尺寸。
import static org.junit.Assert.assertNull; // 不合法或尚未测量的输入应拒绝排版。
import static org.junit.Assert.assertTrue; // 检查居中补偿后每个边界都在方框内部。

public class MediaSizeTest { // 使用合成的尺寸数据，不接触图片、表情内容和消息。
    private static void check(int expectedW, int expectedH, MediaSize.Box box) { // 同时验证预期两边，避免只核长边而漏掉变形。
        assertNotNull(box); // 有效输入必须产生非空外框。
        assertEquals(expectedW, box.width); // 宽度对应可绘制区域，不含时间边距。
        assertEquals(expectedH, box.height); // 高度应按相同倍率取整。
    }

    @Test // 默认值由主线提供，这里只验证尺寸配置到物理像素的转换。
    public void configBoundariesAndDensity() { // 验证原始档、默认档、上下端点和非法密度。
        assertEquals(0, MediaSize.pixels(0, 3f)); // 原始档不能被最小值强制放大。
        assertEquals(0, MediaSize.pixels(71, 1f)); // 小于可选下限时不接管。
        assertEquals(72, MediaSize.pixels(72, 1f)); // 下限本身有效。
        assertEquals(378, MediaSize.pixels(144, 2.625f)); // 默认档按窗口的实际密度换算。
        assertEquals(189, MediaSize.pixels(145, 1.3f)); // 半像素边界按最近像素向上取整。
        assertEquals(720, MediaSize.pixels(240, 3f)); // 上限本身有效。
        assertEquals(0, MediaSize.pixels(241, 1f)); // 超出配置范围不写入布局。
        assertEquals(0, MediaSize.pixels(144, Float.NaN)); // 无效浮点必须拒绝。
        assertEquals(0, MediaSize.pixels(144, Float.POSITIVE_INFINITY)); // 无穷不能变成巨大外框。
        assertEquals(0, MediaSize.pixels(144, 0f)); // 未取得显示密度时不改动宿主。
        assertEquals(0, MediaSize.pixels(144, Float.MAX_VALUE)); // 有限但乘法溢出的异常密度也不能通过。
    }

    @Test // 不区分过小或过大，统一按长边缩放。
    public void enlargeAndReduce() { // 分别检查横图、竖图、奇数短边以及表情方框。
        check(144, 72, MediaSize.fit(12, 6, 144, 320, 400)); // 过小横图允许放大。
        check(96, 144, MediaSize.fit(2000, 3000, 144, 320, 400)); // 过大竖图按原始比例缩小。
        check(145, 73, MediaSize.fit(2, 1, 145, 320, 400)); // 半像素短边取整不丢失一整行。
        check(144, 144, MediaSize.fit(1, 1, 144, 320, 400)); // 动画和单系统表情使用同一方框。
    }

    @Test // 宽度限制只影响实际超宽的内容，独立的限高也要保持比例。
    public void narrowColumnAndHeightLimit() { // 模拟分屏收窄、旋转恢复以及固定父框。
        check(90, 45, MediaSize.fit(8, 4, 240, 90, 500)); // 横图受限后高度同步缩小。
        check(60, 240, MediaSize.fit(1, 4, 240, 90, 500)); // 窄列仍能容纳细长竖图的完整长边。
        check(30, 120, MediaSize.fit(1, 4, 240, 30, 500)); // 真正超宽的竖图按列宽缩小。
        check(80, 80, MediaSize.fit(1, 1, 144, 200, 80)); // 固定高度更小时方框不能挤出父层。
        check(100, 50, MediaSize.fit(8, 4, 240, 160, 50)); // 高度约束比横向更紧，仍按同比例收缩。
        check(240, 120, MediaSize.fit(8, 4, 240, 320, 500)); // 列宽恢复后再次计算可回到指定长边。
    }

    @Test // 预绑定和异常图片都不能生成非法布局值。
    public void rejectsEmptyAndHandlesExtremeInputs() { // 覆盖零尺寸、负内容区与大整数乘法。
        assertNull(MediaSize.fit(0, 1, 144, 100, 100)); // 尚无源宽度。
        assertNull(MediaSize.fit(1, -1, 144, 100, 100)); // 绘制对象未提供有效高度。
        assertNull(MediaSize.fit(1, 1, 0, 100, 100)); // 原始档无目标像素。
        assertNull(MediaSize.fit(1, 1, 144, -1, 100)); // 内距超过列宽。
        assertNull(MediaSize.fit(1, 1, 144, 100, 0)); // 父框没有剩余高度。
        check(240, 1, MediaSize.fit(Integer.MAX_VALUE, 1, 240, 500, 500)); // 极宽图片的最短边不会变成零。
        check(1, 240, MediaSize.fit(1, Integer.MAX_VALUE, 240, 500, 500)); // 极高图片也保留至少一像素。
        check(240, 240, MediaSize.fit(Integer.MAX_VALUE, Integer.MAX_VALUE, 240, 500, 500)); // 两边都很大时仍得到准确方框。
    }

    @Test // 表情绘制面只有统一倍率，父层以整数外距补齐显示面积。
    public void faceScaleAndCenteredMargins() { // 用放大、缩小和奇偶尺寸的组合检查两边不越界。
        assertEquals(0f, MediaSize.faceScale(0, 80, 144), 0f); // 没有原始尺寸不应用变换。
        assertEquals(3f, MediaSize.faceScale(48, 32, 144), 0f); // 非正方形表情按原长边放大。
        assertEquals(.5f, MediaSize.faceScale(288, 192, 144), 0f); // 原长边过大时允许缩小。
        int[] sides = {72, 73, 144, 239, 240}; // 包含奇偶边长和两个配置端点。
        int[] sizes = {19, 40, 71, 72, 73, 143, 144, 201, 320}; // 混合原生宽高，覆盖向内和向外补偿。
        for (int side : sides) { // 每个目标方框分别验算。
            for (int w : sizes) { // 改变原始横向测量宽度。
                for (int h : sizes) { // 同时覆盖原始高度与宽度不同的情况。
                    float scale = MediaSize.faceScale(w, h, side); // 只调用生产函数计算一个统一比例。
                    assertTrue(scale > 0f && scale * Math.max(w, h) >= side - 1.001f); // 不能为了避免溢出而无故缩小表情。
                    inside(w, side, scale); // 核对水平方向的两侧净空。
                    inside(h, side, scale); // 核对垂直方向的两侧净空。
                }
            }
        }
    }

    private static void inside(int raw, int side, float scale) { // 独立推导居中缩放后的真实起止位置。
        double center = (side - raw) / 2 + raw * .5; // 布局外距采用整除，绘制层的枢轴在原生盒子中心。
        double radius = raw * scale * .5; // 保留浮点精度，不通过整型截断掩盖越界。
        assertTrue(center - radius >= -.001); // 首边不能溢出，误差仅容许浮点舍入。
        assertTrue(center + radius <= side + .001); // 末边不能被父层裁剪。
    }
}
