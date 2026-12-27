package io.github.lqaqlaaa.tot; // 在同一包内直接验证排版边界，无需 Android 运行环境。

import org.junit.Test; // 让 JUnit 4 独立执行每个几何场景。

import static org.junit.Assert.assertEquals; // 对照手算的物理坐标和尺寸。
import static org.junit.Assert.assertFalse; // 验证危险位置不会被误判为可绘制。
import static org.junit.Assert.assertNull; // 非法尺寸应当拒绝生成排版参数。
import static org.junit.Assert.assertTrue; // 验证边界刚好足够时仍能显示。

public class StampFitTest { // 所有输入均为人工构造的像素，不需要样本文字。
    private final StampFit fit = StampFit.of(12, 18, 9, 30, 14, 6, 2); // 固定发送侧的内距、图形大小和两种间隔。

    @Test // 只给极窄短句补齐独立行所需宽度，不将正文和时间并排撑开。
    public void shortBubbleNeedsBothInsetsAndFullStamp() { // 同时检查先前给昵称留出的顶部空间。
        assertEquals(60, fit.minWidth); // 左十二、图形三十、右十八总计六十。
        assertFalse(fit.inside(59, 100, 13)); // 还差一像素不能侵入尾部。
        assertFalse(fit.inside(60, 52, 30)); // 留足昵称高度后还差一像素。
        assertTrue(fit.inside(60, 53, 30)); // 左上角恰好落在两条允许边界上。
        assertEquals(12, fit.x(60)); // 右对齐不能误用左内距或文字方向。
        assertEquals(30, fit.y(53)); // 底部九像素预留只扣除一次。
    }

    @Test // 检查末行水平空隙的亚像素临界点。
    public void inlineRequiresRealLastLineGap() { // 图形左边为一百五十二，顶边为七十七，底边为九十一。
        assertTrue(fit.clearsLine(200, 100, 146, 70, 87, false)); // 末行右端与图形间恰好间隔六像素。
        assertFalse(fit.clearsLine(200, 100, 146.25, 70, 87, false)); // 不能截去多出的四分之一像素。
        assertFalse(fit.clearsLine(200, 100, 42, 78, 87, false)); // 即使横向富余，时间也不能盖住上一行。
        assertFalse(fit.clearsLine(200, 100, 42, 70, 92, false)); // 末行被底部截断时不共行。
    }

    @Test // 正文向左排版时只能使用完整的独立底部区域。
    public void rtlUsesExistingBottomRoomOnly() { // 与同行判定分开检查纵向两像素净距。
        assertFalse(fit.clearsLine(200, 100, 24, 70, 87, true)); // 横向看似足够也不能将时间放到起笔侧。
        assertFalse(fit.clearsLine(200, 100, 24, 50, 75.5, true)); // 底部空间差半个像素仍需增加下内距。
        assertTrue(fit.clearsLine(200, 100, 182, 50, 75, true)); // 已经空出整行时不必再次请求布局。
    }

    @Test // 无正文几何时验证独立时间行使用绝对内距。
    public void unknownBodyRequiresActualBand() { // 顶部三十像素由调用方事先占用。
        assertEquals(25, fit.rowBottom); // 底部九加图形十四加纵向净距二。
        assertFalse(fit.reserved(120, 30, 24)); // 控件很高也不能假定未知正文在底部没有内容。
        assertFalse(fit.reserved(54, 30, 25)); // 父容器强制压扁时内距数值本身不足为证。
        assertTrue(fit.reserved(55, 30, 25)); // 一次留行后即可稳定通过。
        assertTrue(fit.reserved(100, 30, 32)); // 更大的既有内距不需要收缩。
    }

    @Test // 使用很大的末行纵坐标和长行右界模拟长消息。
    public void longLineSettlesAfterOneReservation() { // 原下内距十三改成二十五，总高只多十二。
        assertFalse(fit.clearsLine(200, 1_000_000, 2_000_000, 999_968, 999_987, false)); // 第一轮末行已占满可用宽度。
        assertTrue(fit.clearsLine(200, 1_000_012, 2_000_000, 999_968, 999_987, false)); // 下一轮只依据真实底部空间放行。
        assertEquals(999_989, fit.y(1_000_012)); // 末行底到时间顶刚好还剩两个像素。
    }

    @Test // 使用放大后的时间图形而非固定字号估算。
    public void largerFontMustNotCrossPreviousLine() { // 接收侧与发送侧的物理内距相反。
        StampFit large = StampFit.of(18, 12, 9, 61, 30, 6, 2); // 字号放大到高于普通末行的情形。
        assertEquals(91, large.minWidth); // 仍然为两侧留足空间。
        assertFalse(large.clearsLine(200, 100, 65, 67, 87, false)); // 新顶边为六十一，已经越过末行顶边。
        assertTrue(large.clearsLine(200, 128, 65, 67, 87, false)); // 下方完整空出四十一像素后可以显示。
    }

    @Test // 媒体的图形尺寸已经包含圆底，不再套普通气泡内距。
    public void mediaPillStaysAtPhysicalCorner() { // 四边最少各留六像素。
        StampFit media = StampFit.of(6, 6, 6, 40, 18, 0, 0); // 模拟白字与圆底的整体尺寸。
        assertTrue(media.inside(52, 30, 6)); // 实际尺寸刚好能画下整个圆底。
        assertFalse(media.inside(51, 30, 6)); // 极窄缩略图不能切掉圆底。
        assertEquals(154, media.x(200)); // 右边界离控件物理右侧六像素。
        assertEquals(76, media.y(100)); // 底部边界离控件底边六像素。
    }

    @Test // 验证异常尺寸和无效行几何不会被误当作空白。
    public void invalidDimensionsAndUnstableLinesFailClosed() { // 用整数极值检查相加后回绕的情况。
        assertNull(StampFit.of(-1, 1, 1, 30, 14, 6, 2)); // 负内距无效。
        assertNull(StampFit.of(1, 1, 1, 0, 14, 6, 2)); // 未测量的图形宽度无效。
        assertNull(StampFit.of(1, Integer.MAX_VALUE, 1, 30, 14, 6, 2)); // 宽度相加不得回绕。
        assertNull(StampFit.of(1, 1, 1, 30, 0x00FFFFFF, 6, 2)); // 单项合法而总高超过测量上限也要拒绝。
        assertFalse(fit.inside(200, 100, Integer.MAX_VALUE)); // 极大的顶部留白不能绕过空间检查。
        assertFalse(fit.clearsLine(200, 100, Double.NaN, 70, 87, false)); // 未知右边界不能用于同行。
        assertFalse(fit.clearsLine(200, 100, 42, 75, 75, false)); // 零高行不能冒充底部余量。
    }

    @Test // 区分原先只测独立时间带的条件与正文实际可见的条件。
    public void completeBandCannotConsumeUnknownBody() { // 使用原测试相同的顶部三十像素和底部二十五像素。
        assertTrue(fit.reserved(55, 30, 25)); // 原判定只回答时间带本身能否容纳。
        assertFalse(fit.reservedForBody(55, 30, 25, 0)); // 原反例的有效正文高度为零，不能显示标记。
        assertFalse(fit.reservedForBody(68, 30, 25, 0)); // 未知正文只剩十三像素，少于一个十四像素字框。
        assertTrue(fit.reservedForBody(69, 30, 25, 0)); // 既有底带上方恰好还容得下一个字框。
        assertFalse(fit.reservedForBody(120, 30, 24, 20)); // 正文再高也不能补偿缺失的一像素底带。
    }

    @Test // 分别模拟父级拒绝增高、仅接收部分增量及完全接收留位。
    public void remeasureMustPreserveUnknownContentHeight() { // 原有正文二十像素，新增下内距十二像素。
        int before = StampFit.bodyHeight(63, 30, 13); // 在任何时间尺寸写入前扣除原始内距。
        assertEquals(20, before); // 原可用正文高度是独立的比较基准。
        assertFalse(fit.reservedForBody(63, 30, 25, before)); // 父级保持原高时正文只剩八像素，必须撤销留位。
        assertFalse(fit.reservedForBody(74, 30, 25, before)); // 即使超过字框高度也不能吞掉原正文的一像素。
        assertTrue(fit.reservedForBody(75, 30, 25, before)); // 完整增高十二像素后正文正好保留。
        assertFalse(fit.reservedForBody(75, 31, 25, before)); // 昵称后续多占一像素时也应重新判定。
        assertFalse(fit.reservedForBody(75, 30, 26, before)); // 须扣除实际下内距而非仅扣时间带下限。
    }

    @Test // 已知真实行框时不把自然减少的行数当作挤压。
    public void reflowMustKeepBothTextEdgesVisible() { // 可见正文从第三十像素到第五十像素边界。
        assertTrue(StampFit.containsBody(75, 30, 25, 30, 50)); // 增宽重排后只需二十像素的完整正文可以保留。
        assertFalse(StampFit.containsBody(75, 30, 25, 29.5, 50)); // 顶部半像素侵入昵称区也要拒绝。
        assertFalse(StampFit.containsBody(75, 30, 25, 30, 50.5)); // 下边越过有效正文区时不能只看同行右侧余量。
        assertFalse(StampFit.containsBody(75, 30, 25, 30, 30)); // 不拿零高行框充当有效正文。
        assertFalse(StampFit.containsBody(75, 30, 25, Double.NaN, 50)); // 不能判断的首行坐标不能用于放行。
    }

    @Test // 校验上下内距非法或累加溢出的保护路径。
    public void invalidBodyBoundsNeverCreateRoom() { // 异常测量不得伪造可用高度。
        assertEquals(0, StampFit.bodyHeight(Integer.MAX_VALUE, Integer.MAX_VALUE, 25)); // 两个内距相加超出整数上限也不得回绕。
        assertEquals(0, StampFit.bodyHeight(75, -1, 25)); // 负顶部不能扩大正文区。
        assertEquals(0, StampFit.bodyHeight(75, 30, -1)); // 负底部不能扩大正文区。
        assertFalse(fit.reservedForBody(75, 30, 25, -1)); // 不接受负的正文高度要求。
        assertFalse(fit.reservedForBody(Integer.MAX_VALUE, 30, 25, Integer.MAX_VALUE)); // 最大需求也不能和留白相加回绕后误通过。
    }
}
