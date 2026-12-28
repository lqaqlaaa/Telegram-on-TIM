package io.github.lqaqlaaa.tot; // 独立界面、分组和宿主桥共用同一份数据契约。

import java.util.ArrayList; // 快照复制消息列表，不保留宿主可以继续修改的集合。
import java.util.Collections; // 将复制后的快照公开为只读列表，兼容旧 Android 版本。
import java.util.List; // 页面只读取标准集合，不接收宿主列表控件或可变适配器。
import java.util.Objects; // 明确拒绝缺少阶段或夹杂空消息的快照。

final class ChatState { // 不依赖 Android 或 TIM，供独立渲染和 JVM 验证共同使用。
    enum Phase { LOADING, READY, ERROR } // 区分正在取数、确认完成与失败；确认空列表也是完成。
    enum Kind { TEXT, OTHER } // 未支持的格式由 TOT 画提示，不借用 TIM 卡片或猜成文本。
    private static final long LAST_SECOND = 253402300799L; // 公元 9999 年末，拦截异常单位或超界时间进入日期排版。

    private ChatState() {} // 本类只提供数据类型及构造规则，不创建全局会话对象。

    private static String present(String value) { // 空字段从数据桥统一归一，不改变真实文本的空格与换行。
        return value == null ? "" : value; // 允许未知昵称或正文为空，不填入伪造内容。
    }

    record Message(String key, String senderId, String senderName, String body, long seconds, boolean outgoing, Kind kind) { // 消息只携带页面需要的数据、稳定标识和方向。
        Message { // 快照在进入页面之前统一处理缺失字段，布局无需读原始消息对象。
            key = present(key); // 缺失标识保持空，不猜测消息是否与别条相同。
            senderId = present(senderId); // 群聊没有可靠来源时由分组规则拒绝合并。
            senderName = present(senderName); // 无名时不合成昵称，也不显示原始账号标识作为替代。
            body = present(body); // 正文原样传给模块自己的渲染器并保留换行。
            if (seconds < 0L || seconds > LAST_SECOND) seconds = 0L; // 时间无效记为未知，不能使用现在的时间冒充。
            if (kind == null) kind = Kind.OTHER; // 未识别类型留给独立页面显示明确的未支持状态。
        }

        @Override // 只允许日志打印类别和方向，避免记录值自动带出消息和身份。
        public String toString() { // 即使调用方意外打印此对象也不输出聊天内容。
            return "Message[" + kind + ", outgoing=" + outgoing + "]"; // 不含消息 ID、正文、时间或发送者。
        }
    }

    record Snapshot(String title, boolean group, Phase phase, List<Message> messages, String status, boolean canSend) { // 页面以完整快照切换状态，避免列表与输入栏来自不同时刻。
        Snapshot { // 数据源边界一次完成校验，渲染阶段不再持有宿主集合。
            title = present(title); // 无标题时让界面使用自己的标题，不泄露会话标识。
            phase = Objects.requireNonNull(phase, "phase"); // 阶段缺失是接线错误，不能误报已加载或允许发送。
            ArrayList<Message> copy = new ArrayList<>(Objects.requireNonNull(messages, "messages")); // 在创建快照时切断原列表引用。
            for (Message message : copy) Objects.requireNonNull(message, "message"); // 每一项都必须来自明确的数据映射。
            messages = Collections.unmodifiableList(copy); // 阻止使用者修改已经呈现在另一控件上的快照。
            status = present(status); // 仅接收模块自己定义的用户可读状态，不需要异常堆栈。
            canSend = canSend && phase == Phase.READY; // 加载、失败或桥未就绪时拒绝发送，不消耗已有草稿。
        }

        @Override // 默认快照文本不输出标题、消息和故障原文。
        public String toString() { // 日志仅用于核对阶段和条目数量。
            return "Snapshot[" + phase + ", rows=" + messages.size() + ", canSend=" + canSend + "]"; // 不携带任何消息内容或会话字段。
        }
    }
}
