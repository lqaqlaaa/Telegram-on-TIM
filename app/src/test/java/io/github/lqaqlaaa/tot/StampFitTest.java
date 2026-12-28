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

    @Test // 旧的普通媒体宽度门槛是五十二，圆底本身只有四十像素。
    public void mediaTrimsOnlySoftInsetsAndRecovers() { // 同一图形先遇未布局，再经历窄、宽两次真实测量。
        assertEquals(-1, StampFit.mediaInset(0, 40, 6, 6)); // 首帧没有尺寸时不得产生错误坐标。
        assertEquals(-1, StampFit.mediaInset(39, 40, 6, 6)); // 连图形都放不下时交给更紧凑的字框。
        assertEquals(0, StampFit.mediaInset(40, 40, 6, 6)); // 刚好放下全部五个字符及其底板。
        assertEquals(5, StampFit.mediaInset(51, 40, 6, 6)); // 只比旧门槛窄一像素也不再丢时间。
        assertEquals(6, StampFit.mediaInset(200, 40, 6, 6)); // 尺寸恢复后重新贴近右下，不沿用紧凑位置。
        assertEquals(3, StampFit.mediaInset(24, 18, 6, 6)); // 矮表情仅收紧上下软边距。
        assertEquals(1, StampFit.mediaInset(24, 22, 6, 6)); // 紧凑档按自身实际字框重新分配两侧空白。
    }

    @Test // 视频长宽变化时控制区与普通装饰边距不能同样收缩。
    public void videoControlsAndInvalidMediaStayProtected() { // 十八像素时间底板下方完整保留二十八像素。
        assertEquals(28, StampFit.mediaInset(46, 18, 6, 28)); // 可只省去上方留白，不能压低时间。
        assertEquals(-1, StampFit.mediaInset(45, 18, 6, 28)); // 少一像素须继续尝试更小的时间底板或跳过。
        assertEquals(-1, StampFit.mediaInset(46, 0, 6, 28)); // 未测量的标签不算成功。
        assertEquals(-1, StampFit.mediaInset(46, 18, -1, 28)); // 负边缘不能成为定位依据。
        assertEquals(-1, StampFit.mediaInset(46, 18, 6, Integer.MAX_VALUE)); // 极大控制区不能因加法溢出而放行。
    }

    @Test // 验证换角时只跳过与按钮真正相交的位置。
    public void mediaButtonsRejectEvenOnePixelOverlap() { // 在同一父级中横向或纵向相切均可安全画下。
        assertFalse(StampFit.overlaps(60, 12, 30, 14, 90, 10, 98, 28)); // 按钮始于时间右边界。
        assertFalse(StampFit.overlaps(60, 12, 30, 14, 61, 26, 98, 28)); // 按钮始于时间下边界。
        assertTrue(StampFit.overlaps(60, 12, 30, 14, 89, 25, 98, 28)); // 右下角重合一个像素也应换角。
        assertTrue(StampFit.overlaps(-2, -1, 30, 14, 0, 0, 12, 10)); // 嵌套视图滚动后原点可以为负。
    }

    @Test // 引用优先采用实际同行净距，只在下方确实欠缺时补差值。
    public void replyUsesExistingWhitespaceBeforePadding() { // 时间起点一百五十二，绝对底带需求二十五。
        assertTrue(fit.beside(200, 146)); // 整个子项靠左时不用预留独立时间行。
        assertFalse(fit.beside(200, 147)); // 净距少一像素仍需检查实际末行或下方净空。
        assertFalse(fit.beside(59, 1)); // 窄于完整时间时不能把右侧空间当作可用。
        assertEquals(6, fit.replyBottom(100, 6, 75)); // 已有足够底部空白不改下内距。
        assertEquals(7, fit.replyBottom(100, 6, 76)); // 只差一像素时只加一像素。
        assertEquals(7, fit.replyBottom(101, 7, 76)); // 重排后不再叠加。
        assertEquals(-1, fit.replyBottom(100, 6, 95)); // 内容已经越过原有内距时不能挤占正文。
        assertEquals(-1, fit.replyBottom(0x00FFFFFF, 0, 0x00FFFFFF)); // 接近测量极限时不得计算出更高的容器。
    }

    @Test // 不能以勉强塞下小字代替可用图内空间，整张表情保留给原生绘制。
    public void smallOrObstructedMediaNeedsSeparateSpace() { // 四十乘十八的圆底需要净宽六十、净高五十四。
        StampFit media = StampFit.of(6, 6, 6, 40, 18, 0, 0); // 下方判定复用完整字形和底板的尺寸。
        assertTrue(media.mediaCorner(72, 66, 6, 6, false)); // 正好达到两条可读性门槛。
        assertFalse(media.mediaCorner(71, 66, 6, 6, false)); // 区别于只校验圆底能否放下的旧分支。
        assertFalse(media.mediaCorner(72, 65, 6, 6, false)); // 矮图也改走下方，不缩字压住主体。
        assertFalse(media.mediaCorner(200, 87, 6, 28, false)); // 还需避开视频底部控制带。
        assertTrue(media.mediaCorner(200, 88, 6, 28, false)); // 控制带完整保留时允许按角落继续核验按钮。
        assertFalse(media.mediaCorner(200, 200, 6, 6, true)); // 单表情和动画主体不叠字。
        assertFalse(media.mediaCorner(200, 200, Integer.MAX_VALUE, 6, false)); // 极端预留不得回绕为可用空间。
    }

    @Test // 下方使用消息行的可用宽度，窄图本身不随时间增宽。
    public void floatingLabelUsesDirectionAndStaysInRow() { // 普通字框宽三十，行两侧各留八。
        assertEquals(36, fit.floatingLeft(120, 8, 8, 36, 54, false)); // 窄接收图右伸，不进入左侧头像列。
        assertEquals(24, fit.floatingLeft(120, 8, 8, 36, 54, true)); // 窄发送图仍靠物理右端。
        assertEquals(82, fit.floatingLeft(120, 8, 8, 30, 118, false)); // 原右边超出行内距时向左收回。
        assertEquals(8, fit.floatingLeft(46, 8, 8, 9, 18, true)); // 行宽只够完整一框时也不能裁掉左侧。
        assertEquals(-1, fit.floatingLeft(45, 8, 8, 9, 18, false)); // 还差一像素时直接放弃。
        assertEquals(-1, fit.floatingLeft(120, 8, 8, 0, 8, false)); // 不能借用与锚点完全错开的净空。
        assertEquals(-1, fit.floatingLeft(120, Integer.MAX_VALUE, 8, 9, 18, false)); // 无效原内距不能溢出成可用宽度。
    }

    @Test // 原行不足时只补实际差额，不能每帧再加一行。
    public void floatingBandIsBoundedAndIdempotent() { // 高十四加上下各二，共需十八像素。
        assertEquals(16, fit.floatingBottom(100, 4, 94, 2, 12)); // 已有六，补十二，原下内距四变十六。
        assertEquals(16, fit.floatingBottom(112, 16, 94, 2, 12)); // 完整重测后绝对下内距不再改变。
        assertEquals(4, fit.floatingBottom(114, 4, 94, 2, 0)); // 空间已足，即使不允许扩高也能绘制。
        assertEquals(-1, fit.floatingBottom(100, 4, 94, 2, 11)); // 不能突破单次增量上限。
        assertEquals(-1, fit.floatingBottom(100, 7, 94, 2, 32)); // 内容侵入原下内距时拒绝继续加高。
        assertEquals(-1, fit.floatingBottom(0x00FFFFFF, 0, 0x00FFFFFF, 2, 32)); // 不突破可测量高度。
        assertEquals(-1, fit.floatingBottom(100, 4, 94, Integer.MAX_VALUE, 32)); // 间隙相加不会回绕为负缺额。
        assertEquals(-1, fit.floatingBottom(100, 4, 0, 2, 32)); // 未定位到真实锚点时不得扩高。
    }

    @Test // 二次测量必须独立核验行高与媒体尺寸。
    public void partialGrowthAndMediaShrinkAreRejected() { // 上一用例的行要求完整增长十二像素。
        assertTrue(StampFit.keptExtent(100, 112, 12)); // 正好达到原行高和申请增量。
        assertFalse(StampFit.keptExtent(100, 111, 12)); // 仅部分接受需要回退。
        assertFalse(StampFit.keptExtent(100, 100, 12)); // 固定高度父容器不能挤占原有画面。
        assertTrue(StampFit.keptExtent(34, 34, 0)); // 媒体本身不承担时间带增量。
        assertFalse(StampFit.keptExtent(34, 33, 0)); // 不能靠缩小图片或表情让出空间。
        assertFalse(StampFit.keptExtent(1, 100, Integer.MAX_VALUE)); // 极值相加时仍须拒绝。
    }

    @Test // 同一尺寸的图片预览返回或列表缓存行重新可见时也要唤醒。
    public void sameBoundsVisibilityChangesWakeOnce() { // 以下模拟预绘制收到的可见性和布局信号，不代替真机绘制。
        StampFit.Recovery state = new StampFit.Recovery(); // 每行绑定独占自己的状态。
        assertFalse(state.observe(false, false, false)); // 预取未上屏时不投递任务。
        assertTrue(state.observe(true, true, false)); // 首次可见时核对一次定位。
        assertFalse(state.observe(true, true, false)); // 正常滚动不得为同一几何反复调度。
        assertTrue(state.observe(false, true, false)); // 预览遮住原图时暂停已有图形。
        assertFalse(state.observe(false, false, true)); // 隐藏期间即使回调缺失也不装回覆盖层。
        assertTrue(state.observe(true, true, false)); // 原尺寸再现，即使没有布局通知也能恢复。
        state.detached(); // 列表实际摘下缓存行，解绑与临时离窗由绘制端区分。
        assertTrue(state.observe(true, true, false)); // 同一行重挂后重新检查一次。
    }

    @Test // 宿主清空覆盖层时，挂载对象本身可能仍然存活且尺寸不变。
    public void lostOverlayDoesNotStartAPermanentLoop() { // 以是否丢失绘制回调模拟覆盖层状态。
        StampFit.Recovery state = new StampFit.Recovery(); // 只比较本次绑定前后两次采样。
        assertTrue(state.observe(true, true, false)); // 初次登记时覆盖层完整。
        assertTrue(state.observe(true, true, true)); // 只丢回调也应重挂。
        assertFalse(state.observe(true, true, true)); // 连续缺失不能逐帧重试。
        assertFalse(state.observe(true, true, false)); // 已修复不需要再主动重绘。
        assertTrue(state.observe(true, true, true)); // 后续独立的清层事件仍能被处理。
    }

    @Test // 旧路径会在两帧未稳定后永久解绑已留位的文字。
    public void laterMeasurementResumesWithoutReplenishingWrites() { // 文字延迟就绪和留位额度是两种不同的状态。
        StampFit.Recovery state = new StampFit.Recovery(); // 对照同一次绑定跨越多帧和焦点切换的行为。
        assertTrue(state.observe(true, true, false)); // 首次有效布局允许尝试定位。
        assertTrue(state.claimText()); // 初次留位由实际测量触发。
        for (int frame = 0; frame < 12; frame++) assertFalse(state.observe(true, false, false)); // 超过旧重试窗口也不能自行循环发任务。
        assertTrue(state.observe(true, true, false)); // 最终稳定但坐标不变时也能收到恢复信号。
        assertTrue(state.claimText()); // 上次已撤回且条件合适时允许纠偏一次。
        state.observe(false, false, false); // 预览隐藏没有真正离窗。
        state.observe(true, true, false); // 同一窗口重新可见可以重画，但不重置留位次数。
        assertFalse(state.claimText()); // 拒绝第三次尺寸写入，避免反复重排。
        state.detached(); // 真正离窗后才归零。
        assertTrue(state.claimText()); // 重新挂窗的一轮可再次请求空间。
    }
    @Test // 两次覆盖层移除之间没有完整预绘制，也要接受第二次失联。
    public void immediateSecondRemovalIsDetectedButRepeatedClearsStop() { // 仅成功取回绘制回调才通知已挂载。
        StampFit.Recovery state = new StampFit.Recovery(); // 从已经显示的普通行开始。
        state.observe(true, true, false); // 先取得稳定布局。
        assertTrue(state.observe(true, true, true)); // 第一次失联触发重新定位。
        state.mounted(); // 刚刚装回，宿主还未发出下一帧。
        assertTrue(state.observe(true, true, true)); // 没有中间健康帧也不会漏掉第二次清层。
        state.mounted(); // 连续补挂仍成功。
        assertTrue(state.observe(true, true, true)); // 允许有限的连续恢复。
        state.mounted(); // 已达连续恢复上限，不再逐帧互抢。
        assertFalse(state.observe(true, true, true)); // 持续清层不能引起自激重绘。
        assertFalse(state.observe(true, true, false)); // 真正恢复的自然帧解除连续保护。
        assertTrue(state.observe(true, true, true)); // 之后独立发生的清层仍可恢复。
    }

    @Test // 只有同一行已经稳定且不再持有旧留位时才检查补偿。
    public void settledHeaderAndPreviewHaveBoundedRecovery() { // 两次普通机会用尽，再模拟昵称高度和预览变化。
        StampFit.Recovery state = new StampFit.Recovery(); // 只操作生产恢复状态，不借用宿主控件。
        state.observe(true, true, false); // 当前行已可见。
        assertFalse(state.stable(160, 80, 8, false)); // 首次取样不补额。
        assertTrue(state.claimText()); // 首次留位。
        assertTrue(state.claimText()); // 常规纠偏。
        assertFalse(state.stable(160, 80, 8, false)); // 原样重排不得重新申请。
        assertTrue(state.stable(160, 80, 20, false)); // 外框不变但昵称高度已落定。
        assertTrue(state.claimText()); // 只允许一次新的尺寸申请。
        assertFalse(state.stable(160, 80, 8, false)); // 来回跳动不反复补额。
        assertFalse(state.claimText()); // 不能继续争夺宽高。
        state.observe(false, false, false); // 同窗预览临时隐藏主体。
        state.observe(true, true, false); // 主体可见但尚未通过几何核对。
        assertFalse(state.stable(0, 80, 8, false)); // 未测量不能取走机会。
        assertTrue(state.stable(160, 80, 8, false)); // 原尺寸恢复也可以补一次。
        assertTrue(state.claimText()); // 消费本次回归机会。
        assertFalse(state.claimText()); // 不恢复完整的两次额度。
        state.focus(true); // 单独获焦不是一次预览往返。
        assertFalse(state.stable(160, 80, 8, false)); // 重复通知不补额。
        state.focus(false); // 预览开启另一个窗口。
        state.focus(true); // 关闭预览回到原聊天。
        assertTrue(state.stable(160, 80, 8, false)); // 焦点真实往返也能恢复。
        assertFalse(state.stable(160, 80, 8, false)); // 只能消费一次。
    }

    @Test // 模拟引用外框和内距不变、正文末行向右增长的同一帧。
    public void replyRechecksLastLineBeforeDrawing() { // 时间从一百五十二开始，同行须保留六像素。
        assertTrue(fit.clearsLine(200, 100, 146, 70, 87, false)); // 最初刚好能够同行。
        assertTrue(StampFit.replyFits(6, fit.replyBottom(100, 6, 70))); // 上方卡片不侵入时间区。
        assertFalse(fit.clearsLine(200, 100, 147, 70, 87, false)); // 同宽容器内正文变宽一像素即失去净距。
        assertFalse(StampFit.replyFits(6, fit.replyBottom(100, 6, 87))); // 按真实正文底边重算后须立即停画。
        assertFalse(StampFit.replyFits(6, -1)); // 无可靠几何同样拒绝。
        assertTrue(StampFit.replyFits(18, fit.replyBottom(112, 18, 87))); // 直到新增底带实际到位才恢复。
    }
}
