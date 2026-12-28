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
}
