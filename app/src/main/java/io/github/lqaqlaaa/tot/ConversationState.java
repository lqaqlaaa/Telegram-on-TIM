package io.github.lqaqlaaa.tot; // 为独立会话列表提供不持有宿主对象的只读状态。

import java.util.ArrayList; // 在发布状态时复制行集合，隔离后续更新。
import java.util.Collections; // 禁止窗口改写数据源交付的集合。
import java.util.List; // 表达按宿主回执顺序排列的会话行。
import java.util.Objects; // 拒绝不完整的状态构造参数。

final class ConversationState { // 成功空列表与故障使用不同阶段，不能相互代替。
    enum Phase { LOADING, READY, EMPTY, ERROR, ACCOUNT_INVALID } // 加载、非空成功、空成功、读取失败和账号失效分别呈现。
    private final Phase phase; // 当前列表读取阶段。
    private final List<Row> rows; // 当前轮次的不可变行快照，不包含宿主模型引用。
    private final String status; // 仅使用固定说明，不放入账号或宿主异常原文。
    private final long revision; // 标识发布次序，供窗口排除排队中的旧回执。

    ConversationState(Phase phase, List<Row> rows, String status, long revision) { // 仅由已完成校验的数据源构造状态。
        this.phase = Objects.requireNonNull(phase); // 每份状态必须有明确阶段。
        this.rows = Collections.unmodifiableList(new ArrayList<>(rows)); // 复制并冻结集合，避免共享可变列表。
        this.status = Objects.requireNonNull(status); // 固定说明不得为缺省空引用。
        this.revision = revision; // 保留数据源分配的发布编号。
    }

    Phase phase() { return phase; } // 窗口按阶段区分加载、成功与失败。
    List<Row> rows() { return rows; } // 只提供不可改写的行集合。
    String status() { return status; } // 提供不含私人数据的状态说明。
    long revision() { return revision; } // 允许主线核对回执发布顺序。

    record AbstractPart(int elementType, String content, String customContent) {} // 原样保留摘要类型与两个文本字段，不猜测富媒体语义。

    record Row(long contactId, String id, int chatType, String peerUid, String title, // 保存业务标识、真实 NT 类型、原始导航目标和显示标题。
               String preview, List<AbstractPart> abstractParts, long messageTime, // 保存摘要文本、全部片段与未换算单位的宿主时间。
               long unreadCount, byte topFlag, boolean muted, int hiddenFlag, // 保留未读、置顶、免打扰及可见性字段，不自行猜测筛选规则。
               boolean navigable, String unavailableReason) { // 明确普通聊天导航许可与其余类型不可打开的原因。
        Row { // 对摘要集合做防御复制，避免窗口持有可变内容。
            abstractParts = Collections.unmodifiableList(new ArrayList<>(abstractParts)); // 冻结所有原始摘要片段，未支持的类型也不会被静默删除。
        }
        boolean pinned() { return topFlag != 0; } // 将真实置顶标记提供为便于呈现的布尔值，原始标记仍保留。
        long messageTimeMillis() { // 本版 part.d.a 将 msgTime 乘一千后交给 ea.s，而 ea.s 调用 Calendar.setTimeInMillis，确认原值为秒。
            if (messageTime <= 0 || messageTime > Long.MAX_VALUE / 1000L) return 0L; // 缺省、负值或换算将溢出时返回零，让 UI 隐藏时间，不按数量级猜单位。
            return messageTime * 1000L; // 只做静态证据已确认的秒到毫秒换算，保留原有 messageTime 原值入口。
        }
    }
}
