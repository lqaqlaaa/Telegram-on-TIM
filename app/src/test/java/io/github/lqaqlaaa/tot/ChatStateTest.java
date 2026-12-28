package io.github.lqaqlaaa.tot; // 测试直接构造生产消息和页面快照，不绕过数据边界。

import java.util.ArrayList; // 用可变输入验证页面的快照不会跟着源列表变化。
import java.util.Collections; // 构造空历史记录和异常的空消息输入。
import java.util.List; // 保持测试数据与真实数据桥使用同一集合类型。
import org.junit.Test; // 让现有 Android Gradle JVM 任务发现并执行这些用例。
import static org.junit.Assert.assertEquals; // 核对真实的归一结果和快照内容。
import static org.junit.Assert.assertFalse; // 核对非就绪阶段的输入权限与隐私屏蔽。
import static org.junit.Assert.assertTrue; // 核对就绪时不会意外禁掉发送。
import static org.junit.Assert.assertThrows; // 明确检查快照拒绝变更或缺失状态。

public class ChatStateTest { // 仅使用状态模型，不需要 Android 或任何真实会话数据。
    private static final ChatState.Message SINGLE = new ChatState.Message("local-fixture", "sender-fixture", "测试昵称", "测试正文", 42L, false, ChatState.Kind.TEXT); // 固定的纯单测替身，不进入应用页面或构建数据源。

    @Test // 以宿主稍后刷新列表为背景验证快照只读。
    public void snapshotCopiesBeforePublishing() { // 来源清空时页面仍持有创建瞬间的消息。
        List<ChatState.Message> input = new ArrayList<>(); // 模拟持有者可以改写的历史集合。
        input.add(SINGLE); // 添加一条明确来源的替身消息。
        ChatState.Snapshot actual = new ChatState.Snapshot("测试会话", true, ChatState.Phase.READY, input, "", true); // 通过真实快照构造规则复制输入。
        input.clear(); // 模拟底层历史随后改变，不能刷新已发布的旧屏。
        assertEquals(Collections.singletonList(SINGLE), actual.messages()); // 页面仍能看见那一条有效消息。
        assertThrows(UnsupportedOperationException.class, () -> actual.messages().clear()); // 渲染侧也不能改写已发布的消息。
        assertTrue(actual.canSend()); // 就绪且具备发送能力时应向界面保留这一事实。
    }

    @Test // 使用真正的发送授权字段核对失败与加载边界。
    public void sendIsAllowedOnlyWhenBothReadyAndConnected() { // 故障或加载期间不能提交输入，也不能绕过无发送桥的状态。
        for (ChatState.Phase phase : ChatState.Phase.values()) { // 每一种生产枚举阶段都须覆盖。
            assertFalse(new ChatState.Snapshot("", false, phase, Collections.emptyList(), "", false).canSend()); // 正常空会话也不能凭就绪状态自行开放发送。
            assertEquals(phase == ChatState.Phase.READY, new ChatState.Snapshot("", false, phase, Collections.emptyList(), "", true).canSend()); // 只有已完成阶段可以接收桥的授权。
        }
    }

    @Test // 防止坏数据制造日期、显示别人的身份或误报成功。
    public void invalidFieldsAreExplicitlyUnknown() { // 无效记录和有效时间分别验证。
        ChatState.Message missing = new ChatState.Message(null, null, null, null, Long.MAX_VALUE, false, null); // 模拟边界缺项和错误的时间单位。
        assertEquals("", missing.key()); // 不为缺失的稳定标识派生值。
        assertEquals("", missing.senderId()); // 缺少身份时不猜发送者。
        assertEquals("", missing.senderName()); // 无名时不造一个会显示的名称。
        assertEquals("", missing.body()); // 不把未知正文替换成固定消息。
        assertEquals(0L, missing.seconds()); // 超界时间作为未知，由页面隐藏它。
        assertEquals(ChatState.Kind.OTHER, missing.kind()); // 无类型只走未支持格式的视图。
        assertEquals(42L, SINGLE.seconds()); // 正常纪元秒不被条件误清除。
        assertThrows(NullPointerException.class, () -> new ChatState.Snapshot("", false, null, Collections.emptyList(), "", true)); // 缺少阶段不能装作已加载。
        assertThrows(NullPointerException.class, () -> new ChatState.Snapshot("", false, ChatState.Phase.READY, Collections.singletonList(null), "", true)); // 不把空条目交给分组或页面。
    }

    @Test // 减少临时诊断意外把会话内容写入日志的风险。
    public void defaultTextNeverPrintsMessageOrConversation() { // 验证消息和快照两个层次的默认字符串。
        ChatState.Snapshot snapshot = new ChatState.Snapshot("测试会话", true, ChatState.Phase.ERROR, Collections.singletonList(SINGLE), "测试状态", false); // 输入包含可辨认的合成字段。
        for (String field : new String[] {"local-fixture", "sender-fixture", "测试昵称", "测试正文", "测试会话", "测试状态"}) { // 逐项挑战日志输出而非只比较条数。
            assertFalse(SINGLE.toString().contains(field)); // 消息排除标识、昵称和正文。
            assertFalse(snapshot.toString().contains(field)); // 页面快照也不打印会话标题、状态或列表内容。
        }
    }
}
