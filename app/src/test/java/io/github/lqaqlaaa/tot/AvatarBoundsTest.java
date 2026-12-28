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

    @Test // 头像高于单行文字时，不能再把短气泡当成整组无效。
    public void shortBubbleUsesOnlyItsOwnTopSpace() { // 先扣除背景内缩再用本行上留白补齐高度。
        assertEquals(2L, AvatarBounds.anchor(0, 6, 42, 0, 120, 40)); // 可借四像素，头像底部准确贴在四十二。
        assertEquals(4L, AvatarBounds.anchor(4, 6, 42, 0, 120, 40)); // 上一条结束在四，只允许借两像素。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.anchor(0, 6, 42, 42, 120, 40)); // 组尾离屏时不能靠上留白重新出现。
        assertEquals(0L, AvatarBounds.anchor(Integer.MIN_VALUE, 1, Integer.MAX_VALUE, 0, Integer.MAX_VALUE, Integer.MAX_VALUE)); // 大跨度短组减法不回绕。
    }

    @Test // 连续收信中，组尾未进入视口时保留边缘跟随。
    public void tracksActualBubbleEdgeWithoutRejectingPartialVisibility() { // 模拟组首、组尾跨越两端裁剪的滚动序列。
        assertEquals(179L, AvatarBounds.anchor(170, 179, 312, 20, 180, 40)); // 刚从底部进入时只露一像素。
        assertEquals(140L, AvatarBounds.anchor(30, 35, 212, 20, 180, 40)); // 末条底边在屏外时吸底。
        assertEquals(135L, AvatarBounds.anchor(-7, -2, 175, 20, 180, 40)); // 末条进入后跟随底图而非整行外距。
        assertEquals(-19L, AvatarBounds.anchor(-161, -156, 21, 20, 180, 40)); // 将从顶部离开时仍保留一像素。
    }

    @Test // 多张候选照片分别计算原生可达位置，不以候选数拒绝整组。
    public void prefersReachableTailAndRetainsSafeFallback() { // 同一目标落在不同父槽时优先使用可直接命中的末行。
        long y = AvatarBounds.anchor(0, 4, 172, 0, 200, 40); // 目标顶部应在一百三十二。
        assertEquals(40L, AvatarBounds.nearest(y, 0, 40)); // 组首即使不能跨行也能移到本行底部。
        assertEquals(132L, AvatarBounds.nearest(y, 80, 140)); // 末行原生控件可精确到达组尾。
        assertEquals(-19L, AvatarBounds.nearest(-19, -120, 0)); // 局部可见不能被强制夹回视口顶部。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.nearest(y, 41, 40)); // 父级可用范围不足时拒绝制造点击区域。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.nearest(AvatarBounds.HIDDEN, 0, 40)); // 隐藏标志不能转成可见坐标。
    }

    @Test // 未知模板、重叠和单侧接边不能导致跨组借头像。
    public void limitsAmbiguityToAdjacentPair() { // 分别验证重叠处断开及后续行仍可连接。
        assertEquals(false, AvatarBounds.joins(BubblePosition.HEAD, BubblePosition.MID, 90, 89)); // 换位中的两条不连。
        assertEquals(true, AvatarBounds.joins(BubblePosition.MID, BubblePosition.TAIL, 140, 140)); // 后面一段仍能吸底。
        assertEquals(true, AvatarBounds.joins(BubblePosition.HEAD, BubblePosition.TAIL, 40, 42)); // 正常外间距不影响原生分组。
        assertEquals(false, AvatarBounds.joins(BubblePosition.SINGLE, BubblePosition.TAIL, 40, 40)); // 上行未确认下接。
        assertEquals(false, AvatarBounds.joins(BubblePosition.HEAD, null, 40, 40)); // 未登记行必须占据分界位置。
    }

    @Test // 头像跨过两行时，两段触控共同覆盖可见部分即可。
    public void dividesVisibleHitAreaWithoutBridgingGaps() { // 热区起点和终点都已按视口裁剪。
        int next = AvatarBounds.coveredUntil(85, 125, 20, 100); // 上半段落到第一行。
        assertEquals(100, next); // 第一行只接管十五像素。
        assertEquals(125, AvatarBounds.coveredUntil(next, 125, 100, 180)); // 连续的第二行补齐余下二十五像素。
        assertEquals(100, AvatarBounds.coveredUntil(next, 125, 101, 180)); // 存在一像素未覆盖时不能声称可完整转交。
        assertEquals(100, AvatarBounds.coveredUntil(next, 125, 100, 100)); // 空行不得扩张热区。
        assertEquals(21, AvatarBounds.coveredUntil(20, 21, -30, 40)); // 屏幕上方仅露一像素时不转交屏外手势。
    }

    @Test // 只有纵向移动过的头像才需要在交互期间保持当前位置。
    public void holdsVerticalOffsetUntilInteractionEnds() { // 分别验证三种交互来源，避免其他标志掩盖辅助焦点失效。
        assertEquals(AvatarBounds.Motion.HOLD, AvatarBounds.motion(0f, 60f, false, false, true)); // 仅有辅助焦点时，头像保持下移六十像素的位置。
        assertEquals(AvatarBounds.Motion.FOLLOW, AvatarBounds.motion(0f, 60f, false, false, false)); // 同一位置失去辅助焦点后应立即恢复跟随。
        assertEquals(AvatarBounds.Motion.HOLD, AvatarBounds.motion(0f, -60f, false, false, true)); // 向上偏移同样需要保持，不能只判断正值。
        assertEquals(AvatarBounds.Motion.HOLD, AvatarBounds.motion(0f, 60f, false, true, false)); // 仅有键盘焦点时也不能移动头像。
        assertEquals(AvatarBounds.Motion.HOLD, AvatarBounds.motion(0f, 60f, true, false, false)); // 原生头像被按住时保留原有的冻结行为。
    }

    @Test // 屏外停放或尚未移动的头像不能因交互而冻结。
    public void restoresParkedOrUnmovedAvatarDuringInteraction() { // 对照相同坐标下有无交互的结果，验证无交互时优先跟随。
        assertEquals(AvatarBounds.Motion.RESTORE, AvatarBounds.motion(-2048f, 0f, false, false, true)); // 屏外头像获得辅助焦点时应撤销横向停放。
        assertEquals(AvatarBounds.Motion.FOLLOW, AvatarBounds.motion(-2048f, 0f, false, false, false)); // 屏外头像没有交互时仍交给布局跟随。
        assertEquals(AvatarBounds.Motion.RESTORE, AvatarBounds.motion(-2048f, 60f, false, true, false)); // 即使纵向有偏移，横向非零也不允许键盘焦点冻结位置。
        assertEquals(AvatarBounds.Motion.RESTORE, AvatarBounds.motion(0f, 0f, true, false, false)); // 在原位按下时没有纵向位移需要保持。
        assertEquals(AvatarBounds.Motion.RESTORE, AvatarBounds.motion(0f, 0f, false, false, true)); // 原位取得辅助焦点时也走原生恢复路径。
        assertEquals(AvatarBounds.Motion.FOLLOW, AvatarBounds.motion(0f, 0f, false, false, false)); // 原位没有交互时允许开始跟随。
    }

    @Test // 用下一帧验证静止列表也能补定位，临时缺图不能引起无限自刷新。
    public void boundsColdStartAndRebindRetries() { // 预绘制频率不是重试次数，只有真正执行的回调消耗预算。
        assertEquals(0, AvatarBounds.retryDelay(0)); // 首次挂接不等滚动就请求下一帧。
        assertEquals(48, AvatarBounds.retryDelay(1)); // 第一帧仍未装配时错开再查。
        assertEquals(120, AvatarBounds.retryDelay(2)); // 布局延迟时保留后续检查机会。
        assertEquals(280, AvatarBounds.retryDelay(3)); // 最后一次补查有明确上限。
        assertEquals(-1, AvatarBounds.retryDelay(4)); // 耗尽预算后不再自行排队。
        assertEquals(-1, AvatarBounds.retryDelay(-1)); // 异常计数不创建回调。
        assertEquals(0, AvatarBounds.retryDelay(0)); // 新绑定从首次机会重新开始。
    }

    @Test // 首帧、退场和复用即使出现在同一窗口，也不能混用上次绑定的位移。
    public void retainsOnlyCommittedExitFrame() { // 分开检查窗口焦点、页面结束和实际过渡，避免误冻普通重排。
        assertEquals(false, AvatarBounds.keepExit(false, false, false, true)); // 首次入场有动画也要算位置。
        assertEquals(true, AvatarBounds.keepExit(true, true, false, false)); // 页面明确结束时维持末次有效位置。
        assertEquals(true, AvatarBounds.keepExit(true, false, true, true)); // 失焦并发生退场裁剪时不闪回原位。
        assertEquals(false, AvatarBounds.keepExit(true, false, true, false)); // 仅弹窗失焦不应冻结列表。
        assertEquals(false, AvatarBounds.keepExit(true, false, false, true)); // 列表仍在前台时随布局变化定位。
        assertEquals(false, AvatarBounds.keepExit(false, true, true, true)); // 重绑清除提交资格后绝不借旧画面。
    }
    @Test // 验证刚进入、刚离开与反向滚动交接，不能把测量失败当作离屏。
    public void parksOnlyBeyondValidEdges() { // 上下边缘使用同一半开区间规则。
        assertEquals(false, AvatarBounds.pastEdge(-70, 11, 10, 140)); // 顶部还剩一像素时继续显示。
        assertEquals(true, AvatarBounds.pastEdge(-70, 10, 10, 140)); // 气泡刚离开时不复现原生行首。
        assertEquals(true, AvatarBounds.pastEdge(140, 180, 10, 140)); // 反向刚离开底边也不复现。
        assertEquals(false, AvatarBounds.pastEdge(139, 180, 10, 140)); // 一像素重新入屏立即接回。
        assertEquals(false, AvatarBounds.pastEdge(9, 9, 10, 140)); // 折叠气泡不隐藏原生入口。
        assertEquals(false, AvatarBounds.pastEdge(20, 60, 10, 10)); // 视口无效不能误报离屏。
    }

    @Test // 触控不能跨行间隙，备选点只能在单行完整可见区域内。
    public void projectsNearTailWithoutInventingHitArea() { // 目标跨过一像素行间隙时核对两侧独立落点。
        assertEquals(60L, AvatarBounds.withinRow(83, 40, 20, 100, 10, 160)); // 上行最多落到一百减四十。
        assertEquals(101L, AvatarBounds.withinRow(83, 40, 101, 180, 10, 160)); // 下行从一百零一开始，离目标更近。
        assertEquals(120L, AvatarBounds.withinRow(130, 40, 101, 180, 10, 160)); // 不把完整头像拖到可视底外。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.withinRow(83, 40, 101, 140, 10, 160)); // 少一像素不能转交。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.withinRow(8, 0, 0, 100, 0, 100)); // 空头像不是候选。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.withinRow(8, 40, Integer.MIN_VALUE, Integer.MIN_VALUE + 1, Integer.MIN_VALUE, 100)); // 极小坐标不能溢出为有效结果。
    }

    @Test // 交接时避免同距离的其他来源反复抢走真实按压。
    public void protectsLiveGestureUntilBetterSourceAppears() { // 仅比较通过真实加载和本轮挂接校验的候选。
        assertEquals(true, AvatarBounds.prefer(Long.MAX_VALUE, Long.MAX_VALUE, false, false)); // 行太短但仍可转交时应选出首个来源。
        assertEquals(true, AvatarBounds.prefer(9, 9, false, false)); // 无手势平局时优先更靠尾部的行。
        assertEquals(false, AvatarBounds.prefer(9, 9, false, true)); // 同误差不能打断原代理的长按。
        assertEquals(true, AvatarBounds.prefer(9, 9, true, false)); // 已按住的后选者优先。
        assertEquals(true, AvatarBounds.prefer(0, 9, false, true)); // 真实原生位置已经可达时进行交接。
        assertEquals(false, AvatarBounds.prefer(12, 9, true, false)); // 手势不允许更远的候选逆向抢占。
    }

    @Test // 首行滚出后，中尾行仍使用可见组底，而不是以当前首个子项重建组顶。
    public void visibleContinuationFollowsTailThroughLastPixel() { // 一个四十像素头像，列表只显示十至一百八十。
        assertEquals(140L, AvatarBounds.railTop(true, -8, -3, 300, 10, 180, 40)); // 真实组尾还在屏外，先吸附可视底。
        assertEquals(139L, AvatarBounds.railTop(true, -8, -3, 179, 10, 180, 40)); // 末条入屏一像素，头像同时上移一像素。
        assertEquals(-15L, AvatarBounds.railTop(true, 5, 11, 25, 10, 180, 40)); // 只有短尾可见，不向下越过二十五去覆盖下一组。
        assertEquals(-29L, AvatarBounds.railTop(true, -3, 2, 11, 10, 180, 40)); // 最后一像素仍在当前行内。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.railTop(true, -3, 2, 10, 10, 180, 40)); // 组尾与视口顶接触时删除热区。
        assertEquals(11, AvatarBounds.coveredUntil(10, 11, -3, 12)); // 一像素可见也只需要一像素的本行触控范围。
    }

    @Test // 冷启动、未知前项和真实组首不能被误当成可向上裁出的连续段。
    public void continuationCannotReachIntoVisibleGap() { // 只有明确上接且当前行已到视口上沿才放宽组顶。
        assertEquals(30L, AvatarBounds.railTop(true, 30, 36, 52, 10, 180, 40)); // 下方另起的分段不能向上吃掉空隙。
        assertEquals(5L, AvatarBounds.railTop(false, 5, 11, 25, 10, 180, 40)); // 真组首仍不得借用上一行。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.railTop(true, 3, 35, 35, 10, 180, 40)); // 真实气泡高度为零。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.railTop(true, 3, 5, 55, 10, 10, 40)); // 视口已折叠。
        assertEquals(AvatarBounds.HIDDEN, AvatarBounds.railTop(true, 3, 5, 55, 10, 180, 0)); // 未测量的头像不能产生热区。
        assertEquals((long) Integer.MIN_VALUE, AvatarBounds.railTop(true, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE + 1, Integer.MIN_VALUE, 100, 40)); // 纵坐标下溢不得反向投到列表末端。
    }

    @Test // 不等 RecyclerView 回收首行才寻找已交付的尾行。
    public void handsOffBeforeHeadIsRecycledWithoutStealingGesture() { // 距离表示真控件到可见锚点的差距，未找到来源时为最大值。
        assertEquals(true, AvatarBounds.preferTail(false, false, 120)); // 原行已完全离屏，应先找可见来源。
        assertEquals(true, AvatarBounds.preferTail(false, false, Long.MAX_VALUE)); // 冷启动没有组首也要查中尾行。
        assertEquals(false, AvatarBounds.preferTail(true, false, 15)); // 仍在视口内时优先真实来源。
        assertEquals(false, AvatarBounds.preferTail(false, true, 120)); // 原生长按尚未结束时不主动切换。
        assertEquals(false, AvatarBounds.preferTail(false, false, 0)); // 实际头像已经可达，不建立冗余代理。
    }

    @Test // 同窗侧滑及取消不依赖 Activity 是否失焦，普通滚动和尺寸变化照常计算。
    public void protectsOnlyVerifiedWindowTransition() { // 与已有的结束和失焦判断分别验证。
        assertEquals(true, AvatarBounds.sameWindowExit(true, true, true, true, false, false)); // 布局式侧滑，裁剪和横坐标一起变化。
        assertEquals(true, AvatarBounds.sameWindowExit(true, true, true, false, true, false)); // 平移式退出，首帧甚至还未裁窄。
        assertEquals(true, AvatarBounds.sameWindowExit(true, true, false, false, false, true)); // 只淡出的同窗页面也不能恢复原位。
        assertEquals(false, AvatarBounds.sameWindowExit(false, true, true, true, true, true)); // 未建立静止参照时的入场动画不能冻结。
        assertEquals(false, AvatarBounds.sameWindowExit(true, false, true, true, true, true)); // 尺寸变化不能套用旧视口。
        assertEquals(false, AvatarBounds.sameWindowExit(true, true, false, true, false, false)); // 单独裁剪不代表退出。
        assertEquals(false, AvatarBounds.sameWindowExit(true, true, true, false, false, false)); // 正常横向重排并无侧滑证据。
        assertEquals(false, AvatarBounds.sameWindowExit(true, true, false, false, false, false)); // 侧滑取消后立即恢复实时布局。
    }
}
