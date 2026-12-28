package io.github.lqaqlaaa.tot; // 检验引用正文的方向和控件筛选，不构建宿主消息对象。

import android.view.Gravity; // 只用可编译期内联的重力标志，不调用系统排版函数。
import org.junit.Test; // 使用现有 JVM 测试入口。
import static org.junit.Assert.assertEquals; // 验证转换后精确的水平和垂直位。
import static org.junit.Assert.assertFalse; // 卡片标题和非文字不能作为正文。
import static org.junit.Assert.assertTrue; // 标准与快速正文必须进入适配。

public class ReplyLayoutTest { // 用宿主控件类型和典型对齐输入核对生产规则。
    @Test // 复现居中正文并覆盖父容器、显式子项重力和继承哨兵。
    public void logicalStartOnlyReplacesHorizontalBits() { // 保留垂直对齐与裁剪标志，不固定物理方向。
        assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, ReplyLayout.start(Gravity.CENTER)); // 原双向居中只移除水平居中。
        assertEquals(Gravity.START | Gravity.BOTTOM, ReplyLayout.start(Gravity.END | Gravity.BOTTOM)); // 右侧发送回复仍从气泡起始边开始。
        assertEquals(Gravity.START | Gravity.TOP | Gravity.CLIP_VERTICAL, ReplyLayout.start(Gravity.FILL_HORIZONTAL | Gravity.TOP | Gravity.CLIP_VERTICAL)); // 保留原有垂直裁剪。
        assertEquals(Gravity.START, ReplyLayout.start(-1)); // 继承哨兵绝不带入所有纵向位。
        assertEquals(Gravity.START | Gravity.TOP, ReplyLayout.start(Gravity.START | Gravity.TOP)); // 重复应用不累积偏移。
    }

    @Test // 控件族判断独立于内卡边界，后者仍由父级直属关系保证。
    public void messageTextFamiliesOnly() { // 正常路径和同名伪控件均须核对。
        assertTrue(ReplyLayout.bodyType("com.tencent.qqnt.aio.widget.AIOMsgTextView")); // 收录标准正文。
        assertTrue(ReplyLayout.bodyType("com.tencent.qqnt.aio.widget.AIOMsgFasterTextView")); // 收录快速正文。
        assertFalse(ReplyLayout.bodyType("com.tencent.mobileqq.qqui.widget.MosaicTextView")); // 引用标题不得作为回复正文。
        assertFalse(ReplyLayout.bodyType("other.AIOMsgTextView")); // 其他包同名控件不能误命中。
        assertFalse(ReplyLayout.bodyType(null)); // 缺少类型也不允许降级到整行。
    }

    @Test // 只允许宿主确认的正文族，系统文字和操作控件不能仅凭位置命中。
    public void onlyMessageWidgetsQualifyAsReplyBodies() { // 补齐两种可选文字和非正文反例。
        assertTrue(ReplyLayout.bodyType("com.tencent.qqnt.aio.widget.SelectableTextView")); // 普通可选择正文允许调整。
        assertTrue(ReplyLayout.bodyType("com.tencent.qqnt.aio.widget.SelectableFasterTextView")); // 快速可选择正文不能因不继承系统文字而遗漏。
        assertFalse(ReplyLayout.bodyType("android.widget.TextView")); // 未知系统文字可能是标题，不应一律移动。
        assertFalse(ReplyLayout.bodyType("android.widget.Button")); // 文字按钮属于操作项。
        assertFalse(ReplyLayout.bodyType("android.widget.ImageView")); // 缩略图不属于回复正文。
        assertFalse(ReplyLayout.bodyType("android.widget.FasterTextView")); // 快速控件基类不能替代已知消息类型。
    }

    @Test // 对同一种包装先检查空壳，再检查实际子项挂入后的资格。
    public void lateAndNestedBodyWrappersAreEligible() { // 逐层核对卡后允许穿过的包装类型和数量边界。
        String selection = "com.tencent.qqnt.aio.widget.SelectableLinearLayout"; // 使用真实选择容器全名，不构建宿主对象。
        assertFalse(ReplyLayout.wrapper(selection, true, 0, false)); // 尚未挂入正文时不改空壳。
        assertTrue(ReplyLayout.wrapper(selection, true, 1, false)); // 晚到的首个子项允许重新判断。
        assertTrue(ReplyLayout.wrapper("android.widget.LinearLayout", true, 24, false)); // 纵向多段正文可达数量上限。
        assertTrue(ReplyLayout.wrapper("android.widget.LinearLayout", false, 1, false)); // 横排仅包含一个子项时可以继续核对。
        assertTrue(ReplyLayout.wrapper("android.widget.FrameLayout", false, 1, false)); // 允许独占的框架包装。
        assertTrue(ReplyLayout.wrapper("android.widget.RelativeLayout", false, 1, false)); // 允许单个子项的相对包装。
    }

    @Test // 操作区、混合覆盖层和原文卡不属于可递归的正文容器。
    public void protectedOrAmbiguousWrappersAreRejected() { // 只测试生产准入规则，不用假视图冒充原生挂接。
        assertFalse(ReplyLayout.wrapper("android.widget.LinearLayout", true, 1, true)); // 即使只有一个子项也不穿透可操作区域。
        assertFalse(ReplyLayout.wrapper("com.tencent.qqnt.aio.widget.SelectableLinearLayout", false, 2, false)); // 横向并排的多个控件可能包含操作。
        assertFalse(ReplyLayout.wrapper("android.widget.LinearLayout", true, 25, false)); // 超过局部上限不继续深入。
        assertFalse(ReplyLayout.wrapper("android.widget.FrameLayout", false, 2, false)); // 不连带移动叠放的缩略图或按钮。
        assertFalse(ReplyLayout.wrapper("android.widget.RelativeLayout", false, 2, false)); // 不接管有同级锚点的相对布局。
        assertFalse(ReplyLayout.wrapper("com.tencent.mobileqq.aio.msglist.holder.component.reply.ReplyTextRelativeLayout", false, 1, false)); // 原文内卡不能作为普通包装继续进入。
        assertFalse(ReplyLayout.wrapper("other.SelectableLinearLayout", true, 1, false)); // 同名未知包装不能命中。
        assertFalse(ReplyLayout.wrapper(null, true, 1, false)); // 没有类型信息时保守退出。
    }

    @Test // 同一属性首次改正后允许一次迟到回写，不能每帧抢回控制权。
    public void textAlignmentAllowsOneLateCorrectionOnly() { // 直接调用生产判定，使用系统编译期常量而不创建视图。
        int start = android.view.View.TEXT_ALIGNMENT_VIEW_START; // 起点相对于视图方向，不固定物理左边。
        int center = android.view.View.TEXT_ALIGNMENT_CENTER; // 模拟宿主给短正文设置的居中属性。
        assertFalse(ReplyLayout.correct(start, start, 0)); // 首次已经对齐则不写入。
        assertTrue(ReplyLayout.correct(center, start, 0)); // 初次居中必须纠正。
        assertFalse(ReplyLayout.correct(start, start, 1)); // 稳定帧不重复写入，也不消耗剩余机会。
        assertTrue(ReplyLayout.correct(center, start, 1)); // 同一绑定后续再次居中仍允许补正一次。
        assertFalse(ReplyLayout.correct(center, start, 2)); // 持续回写不再触发第三次纠正。
        assertFalse(ReplyLayout.correct(android.view.View.TEXT_ALIGNMENT_VIEW_END, start, 3)); // 超限后即使换成末端对齐也不能重新接管。
    }

    @Test // 复现控件已经靠边，但宿主又给文字写入气泡内距的情况。
    public void replyTextOwnsNoSecondLeadingInset() { // 用真实混排槽编号区分正文、专属包装与保留原位的其他部件。
        int text = 0x7f0902d1; // TIM 4.1.0 通过混排文字工厂为正文设置的编号。
        assertTrue(ReplyLayout.trim(true, text, false, 24, 0)); // 宽原文下的短回复不能重复吃掉内侧二十四像素。
        assertFalse(ReplyLayout.trim(true, text, false, 0, 1)); // 已消除缩进的稳定帧不再重测。
        assertTrue(ReplyLayout.trim(true, text, false, 18, 1)); // 宿主换肤后迟到一次的内距仍会被纠正。
        assertFalse(ReplyLayout.trim(true, text, false, 18, 2)); // 持续被宿主动态更新时不无限请求排版。
        assertTrue(ReplyLayout.trim(true, android.view.View.NO_ID, false, 8, 0)); // 无编号但类型和位置已确认的快速正文同样处理。
        assertTrue(ReplyLayout.trim(false, 7, false, 6, 0)); // 纯正文包装不应为这一层再留同样的边距。
        assertFalse(ReplyLayout.trim(true, 0x7f093e7c, false, 18, 0)); // 不能把内卡的编号当成混排正文。
        assertFalse(ReplyLayout.trim(true, text, true, 24, 0)); // 复合图标保留自己的净空。
        assertFalse(ReplyLayout.trim(false, 7, true, 6, 0)); // 带独立装饰的包装保留原始内距。
    }

    @Test // 宿主的选字包装可能只开了点击标记，没有独立操作监听。
    public void plainSelectionGestureDoesNotBlockNestedReply() { // 组合调用生产交互判定与包装筛选，不放宽普通控件保护。
        String selector = "com.tencent.qqnt.aio.widget.SelectableLinearLayout"; // 仅允许完全匹配的选择容器。
        assertTrue(ReplyLayout.wrapper(selector, true, 1, ReplyLayout.action(selector, true, false, false))); // 选字容器里的独占正文可达。
        assertTrue(ReplyLayout.action(selector, true, false, true)); // 已注册点击操作时停止穿透。
        assertTrue(ReplyLayout.action(selector, false, true, false)); // 有独立长按操作也不能进入。
        assertTrue(ReplyLayout.action("android.widget.LinearLayout", true, false, false)); // 普通可点击包装沿用原保护。
        assertTrue(ReplyLayout.action("other.SelectableLinearLayout", true, false, false)); // 不接受同名异包控件。
    }

    @Test // 使用实际预绘制的差值模型，而非只验证重力位是否写入。
    public void centeredReplyStopsAtBubblePaddingAndRestoresOnce() { // 外框比正文宽时，移到左侧内容边而不是气泡尖角。
        ReplyLayout.Edge edge = new ReplyLayout.Edge(); // 每个正文控件独占一份位置记录。
        assertEquals(-122, edge.pin(320, 12, 6, 134, 186, false)); // 将居中的五十二像素短句移到物理左侧十二像素处。
        assertEquals(0, edge.pin(320, 12, 6, 12, 64, false)); // 静止预绘制不能不断向左漂移。
        assertEquals(-6, edge.pin(320, 6, 12, 12, 64, false)); // 同一轮外框可用起点改变时只移动新增差额。
        assertEquals(128, edge.undo(6, 58)); // 归还到原始一百三十四像素而非中间写入值。
        assertEquals(0, edge.undo(6, 58)); // 离窗与重绑连续清理不重复补偿。
    }

    @Test // 包装和正文先后居中时，每层只负责自己的局部坐标。
    public void nestedCentersConsumeOuterPaddingOnlyOnce() { // 验证多层变换不会把气泡起始留白重复计入正文。
        ReplyLayout.Edge wrapper = new ReplyLayout.Edge(); // 独占包装相对引用外框校正。
        ReplyLayout.Edge text = new ReplyLayout.Edge(); // 文字单独相对包装校正。
        int boxLeft = 90 + wrapper.pin(300, 12, 6, 90, 210, false); // 将一百二十像素的独占包装对准原文下方内容边。
        int textLeft = 40 + text.pin(120, 0, 0, 40, 80, false); // 文字不再重复避让外层十二像素。
        assertEquals(12, boxLeft + textLeft); // 真实起点相对气泡只留一份边距。
        assertEquals(40, text.undo(textLeft, textLeft + 40)); // 内层还原不改变包装的快照。
        assertEquals(78, wrapper.undo(boxLeft, boxLeft + 120)); // 外层还原仍使用自己的初始边界。
    }

    @Test // 复用和宿主重新测量均不能被上一帧的差值反向拉回。
    public void reflowSupersedesPreviousGeometry() { // 更换坐标、改变宽度以及新布局再次居中分别验证。
        ReplyLayout.Edge edge = new ReplyLayout.Edge(); // 同一控件模拟多轮实际布局。
        assertEquals(-80, edge.pin(220, 10, 8, 90, 130, false)); // 先接管原来居中的窄控件。
        assertEquals(0, edge.undo(14, 54)); // 宿主已改横坐标时放弃旧偏移。
        assertEquals(-80, edge.pin(220, 10, 8, 90, 130, false)); // 新一轮可以重新对齐。
        assertEquals(0, edge.undo(10, 70)); // 左侧相同但宽度变化同样不回滚。
        assertEquals(-80, edge.pin(220, 10, 8, 90, 130, false)); // 下一次复用不继承旧的移动距离。
        assertEquals(-55, edge.pin(180, 10, 8, 65, 115, false)); // 宽度重测后以新的居中位置为准。
        assertEquals(55, edge.undo(10, 60)); // 只归还新布局的偏移。
    }

    @Test // 既不挤压正文也不把越界位置误认成可用的内容区域。
    public void boundedEdgesRespectMirroringAndInsufficientSpace() { // 覆盖反向布局、无效测量和整数溢出边界。
        ReplyLayout.Edge edge = new ReplyLayout.Edge(); // 使用与生产路径一致的几何记录。
        assertEquals(66, edge.pin(200, 12, 14, 80, 120, true)); // 右向布局在一百八十六像素处保留尾距。
        assertEquals(-66, edge.undo(146, 186)); // 镜像位置的撤销方向也必须镜像。
        assertEquals(0, edge.pin(100, 12, 12, 15, 95, false)); // 剩余宽度不足八十像素时不能硬挪。
        assertEquals(0, edge.pin(100, 8, 4, 50, 50, false)); // 尚未测量的空正文不移动。
        assertEquals(0, edge.pin(100, 8, 4, 60, 101, false)); // 超出当前父框的右界不可信。
        assertEquals(0, edge.pin(100, 8, 4, 4, 34, false)); // 已在起点左方时不向右制造额外缩进。
        assertEquals(0, edge.pin(100, 8, Integer.MAX_VALUE, 40, 60, false)); // 两端留白相加不能发生整数回绕。
    }

    @Test // 只按住子项时，外框和原文卡都可能没有按压信号。
    public void bodyGestureFreezesBeforeUnseenCleanup() { // 用真实手势判定和预绘制分支验证不会把正文当作已消失。
        boolean pressed = ReplyLayout.gesture(true, false, false, false); // 仅正文按下。
        boolean selected = ReplyLayout.gesture(false, true, false, false); // 仅正文选中。
        boolean activated = ReplyLayout.gesture(false, false, true, false); // 快速正文单独激活。
        boolean range = ReplyLayout.gesture(false, false, false, true); // 普通文字只有选区而没有控件选中状态。
        for (boolean held : new boolean[]{pressed, selected, activated, range}) { // 分别验证四种信号都保护现有布局。
            assertEquals(ReplyLayout.Pass.HOLD, ReplyLayout.pass(held, true, true, false)); // 完整卡片也不能在按住时重新排版。
            assertEquals(ReplyLayout.Pass.HOLD, ReplyLayout.pass(held, false, false, false)); // 换卡空档不得先恢复旧位移。
            assertEquals(ReplyLayout.Pass.HOLD, ReplyLayout.pass(held, false, true, true)); // 新卡先到也等手势结束再交接。
        }
        boolean released = ReplyLayout.gesture(false, false, false, false); // 选择和手势都已释放。
        assertEquals(ReplyLayout.Pass.SCAN, ReplyLayout.pass(released, true, true, false)); // 原卡继续原快照，不要求重复校验消息。
        assertEquals(ReplyLayout.Pass.SWAP, ReplyLayout.pass(released, false, true, true)); // 手势期间更换的合法内卡此时才能接管。
    }

    @Test // 同一外框保留时，旧预览可能先卸下，隔几帧才有完整的新卡。
    public void replacementWaitsForVerifiedOwnerAndThenUsesStablePath() { // 使用真实边界决策核对空档、错行、换卡和稳定帧。
        assertEquals(ReplyLayout.Pass.GAP, ReplyLayout.pass(false, false, false, false)); // 新卡尚未挂载不永久终止正文监听。
        assertEquals(ReplyLayout.Pass.GAP, ReplyLayout.pass(false, false, false, true)); // 即使行还活着也不能接管不完整的三层布局。
        assertEquals(ReplyLayout.Pass.HOLD, ReplyLayout.pass(false, false, true, false)); // 同编号但行身份不符时不交接。
        assertEquals(ReplyLayout.Pass.SWAP, ReplyLayout.pass(false, false, true, true)); // 同行新卡或新内容层就绪后交接一次。
        for (int frame = 0; frame < 12; frame++) { // 连续静止帧不能重复安装竖标或写入内距。
            assertEquals(ReplyLayout.Pass.SCAN, ReplyLayout.pass(false, true, true, false)); // 现有边界只走常规复核，不重新换卡。
        }
    }
}
