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
}
