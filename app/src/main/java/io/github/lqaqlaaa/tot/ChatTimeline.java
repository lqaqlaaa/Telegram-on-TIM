package io.github.lqaqlaaa.tot; // 与独立聊天页共用包内消息契约。

import java.time.DateTimeException; // 把不可换算的时间限制在当前行。
import java.time.Instant; // 将纪元秒转换为消息发生的绝对时刻。
import java.time.LocalDate; // 按完整本地日期比较，而非仅比较日号。
import java.time.ZoneId; // 仅采用调用方指定的时区。
import java.util.ArrayList; // 收集本批次的结果，不修改输入。
import java.util.Collections; // 使用旧版 Android 已支持的只读集合接口。
import java.util.Iterator; // 顺序读取任意列表，不反复按下标访问。
import java.util.List; // 使用调用方提供的有序消息接口。

final class ChatTimeline { // 只处理本次传入的一个会话，不跨批次推断。
    private static final long MAX_GAP_SECONDS = 300L; // 相接的上限包含恰好五分钟。

    private ChatTimeline() {} // 禁止实例化，跨行状态只属于本次计算。

    record Row(ChatState.Message message, boolean joinPrevious, boolean joinNext, boolean showSender, boolean newDay) {} // 保留原消息引用，附上两侧接缝、昵称和日期标志。

    static List<Row> rows(List<ChatState.Message> messages, boolean group, ZoneId zone) { // 按输入顺序遍历，不排序或过滤真实消息。
        if (messages == null || messages.isEmpty()) return Collections.emptyList(); // 无输入时不造消息或分隔。
        List<Row> result = new ArrayList<>(messages.size()); // 独立存放输出，保留输入中的重复项。
        Iterator<ChatState.Message> cursor = messages.iterator(); // 相邻比较在一次顺序扫描内完成。
        ChatState.Message current = cursor.next(); // 先读首项，下一项用于判定当前行的下接。
        LocalDate day = localDay(current, zone); // 当前消息的本地日期只计算一次。
        LocalDate lastDated = null; // 尚未显示任何可信日期。
        boolean joinPrevious = false; // 不把首行连接到批次外。
        while (true) { // 读完下邻居后才输出当前行。
            boolean more = cursor.hasNext(); // 区分输入结束与显式空槽。
            ChatState.Message next = more ? cursor.next() : null; // 到末尾时使用不存在的下邻居。
            LocalDate nextDay = localDay(next, zone); // 保留日期用于本次判断和下轮复用。
            boolean joinNext = day != null && day.equals(nextDay) && compatible(current, next, group); // 两端日期有效且同日才检查文字接缝。
            if (current != null) { // 空槽只断开邻居，不交付空消息行。
                boolean showSender = group && !current.outgoing() && !joinPrevious && present(current.senderName()); // 只显示群接收组首自己的真实昵称。
                boolean newDay = day != null && !day.equals(lastDated); // 第一条可信日期或日期改变时才分隔。
                result.add(new Row(current, joinPrevious, joinNext, showSender, newDay)); // 原样交付消息字段，不拷贝邻居的名称。
                if (newDay) lastDated = day; // 无日期不重置已知日期，同日恢复时不重复分隔。
            }
            if (!more) return Collections.unmodifiableList(result); // 禁止调用方重排已经计算好的相邻接缝。
            joinPrevious = joinNext; // 同一接缝只判定一次，确保两侧对称。
            current = next; // 保留空槽的断组作用，不跨槽寻找后项。
            day = nextDay; // 不重新换算下一行的日期。
        }
    }

    private static LocalDate localDay(ChatState.Message message, ZoneId zone) { // 只用消息时刻和给定的时区计算日期。
        if (message == null || message.seconds() <= 0L || zone == null) return null; // 缺失任一证据就不合组或生成日期。
        try { // 仅将有效纪元秒交给发生时的时区规则。
            return Instant.ofEpochSecond(message.seconds()).atZone(zone).toLocalDate(); // 日期按本地日，时间差仍按绝对秒。
        } catch (DateTimeException invalid) { // 超出可换算范围时不让整页失败。
            return null; // 放弃该行日期，不回退到今天或默认时区。
        }
    }

    private static boolean compatible(ChatState.Message left, ChatState.Message right, boolean group) { // 仅对已确认同日的两个实际邻居调用。
        if (left.kind() != ChatState.Kind.TEXT || right.kind() != ChatState.Kind.TEXT) return false; // 非文字或未知类型切断两侧。
        if (left.outgoing() != right.outgoing()) return false; // 接收和发出不能形成同一组。
        long gap = right.seconds() - left.seconds(); // 两端都是正秒，直接相减不溢出，也不取绝对值。
        if (gap < 0L || gap > MAX_GAP_SECONDS) return false; // 倒序和超过窗口都从当前行断开。
        String first = left.senderId(); // 只比来源标识，不从昵称推断发送者。
        String second = right.senderId(); // 使用原始标识，不裁剪或改大小写。
        if (present(first) && present(second)) return first.equals(second); // 两侧明确存在时不得跨不同发送者。
        return !group || left.outgoing(); // 群接收必须知道两侧成员；私聊或自己发出可用已知方向。
    }

    private static boolean present(String value) { // 仅辨认缺失或纯空白，不更改原字段。
        if (value == null) return false; // 空引用不能作为身份或昵称。
        for (int i = 0; i < value.length(); i++) { // 逐字符识别全角空格等空白，不依赖高版本字符串 API。
            char ch = value.charAt(i); // 读取当前字符以判断是否存在实际内容。
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch)) return true; // 遇到非空白即可保留原字段。
        }
        return false; // 空串和全空白都视为缺失。
    }
}
