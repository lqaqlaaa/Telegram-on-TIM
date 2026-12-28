package io.github.lqaqlaaa.tot; // 与历史桥共用已校验的纯 Java 消息模型。

import java.util.ArrayList; // 为两批已核实消息建立独立的结果列表。
import java.util.Collections; // 对外冻结合并列表，避免回执后被修改。
import java.util.Comparator; // 按纪元秒稳定排列历史记录。
import java.util.HashSet; // 检查同一批内部是否出现重复稳定键。
import java.util.LinkedHashMap; // 保留本地先后顺序，并按消息键吸收漫游更新。
import java.util.List; // 接收历史桥已核实且独立的消息列表。
import java.util.Objects; // 在合并边界拒绝缺失列表或消息。
import java.util.Set; // 为每个输入批次独立校验键唯一性。

final class TimHistoryMerge { // 只合并已经核验的消息，不推断分页或全部历史是否结束。
    private TimHistoryMerge() {} // 静态辅助类不持有账号、会话、回调或历史缓存。

    static List<ChatState.Message> combine(List<ChatState.Message> local, List<ChatState.Message> remote) { // 保留本地独有记录，吸收漫游新增与同键更新。
        LinkedHashMap<String, ChatState.Message> rows = new LinkedHashMap<>(); // 用插入顺序为同秒记录保留稳定次序。
        append(rows, local, false); // 先复制全部本地记录，漫游失败不会修改原列表。
        append(rows, remote, true); // 只在整个漫游批次合法时完成返回，不向调用方泄漏中间结果。
        ArrayList<ChatState.Message> result = new ArrayList<>(rows.values()); // 结果与输入批次及临时映射断开可变引用。
        result.sort(Comparator.comparingLong(ChatState.Message::seconds)); // 稳定排序使时间线从旧到新，同秒保留先前次序。
        return Collections.unmodifiableList(result); // 回执消费者只能读取，不能改动合并快照。
    }

    static ChatController.History firstPage(ChatController.History local, List<ChatState.Message> remote) { // 续取只形成一份部分历史，不能从单页条数推断全部历史已结束。
        Objects.requireNonNull(local, "local"); // 本地快照必须已经由历史桥核实，不能用缺值冒充零条。
        if (!local.incomplete()) throw new IllegalArgumentException("完整首批不应进入漫游合并"); // 只有宿主明确要求继续的首批才属于本流程。
        return new ChatController.History(combine(local.rows(), remote), true); // 即便空页、短页或满页均保留不完整标志和本地独有消息。
    }

    enum RoamSignal { WAIT, DONE, FAILURE } // 区分继续等待、可解析的完成和保留本地的明确失败。

    static final class RoamStatuses { // 接收运行时逐项核实的枚举常量，只按实例身份分类。
        private final Object done, getting, importing, failed; // 不保存枚举序号或任何宿主消息。

        RoamStatuses(Object done, Object getting, Object importing, Object failed) { // 由宿主 ABI 校验或独立测试令牌提供四个不同状态。
            this.done = Objects.requireNonNull(done, "done"); // 完成状态必须真实存在。
            this.getting = Objects.requireNonNull(getting, "getting"); // 获取过程状态必须真实存在。
            this.importing = Objects.requireNonNull(importing, "importing"); // 导入过程状态必须真实存在。
            this.failed = Objects.requireNonNull(failed, "failed"); // 末态错误必须真实存在。
            if (done == getting || done == importing || done == failed || getting == importing || getting == failed || importing == failed) throw new IllegalArgumentException("漫游状态不可区分"); // 不接受把过程状态误绑为终态的映射。
        }

        RoamSignal classify(Integer code, Object status) { // 只读取结果码和状态，不消费过程回执中的消息列表。
            if (code == null) return RoamSignal.WAIT; // 损坏回执不猜终态，继续由同一截止任务兜底。
            if (code != 0) return RoamSignal.FAILURE; // 明确非零错误即使伴随过程状态也属于失败。
            if (status == getting || status == importing) return RoamSignal.WAIT; // 两个过程状态不占用完成处理权，也不续订截止任务。
            if (status == done) return RoamSignal.DONE; // 仅已核实完成状态允许进一步核验消息。
            if (status == failed) return RoamSignal.FAILURE; // 已核实末态错误保留本地并结束。
            return RoamSignal.WAIT; // 未知状态不猜完成，仍沿原截止时刻等待。
        }
    }

    static final class RoamGate { // 每轮独立的真实生产闸门，分开终态解码权和最终交付权。
        private boolean terminalRead, delivered, retired; // 过程状态不改变这三个标记。

        synchronized boolean claimRemote(RoamSignal signal) { // 只为一个明确终态领取远端解码权。
            if (signal == null || signal == RoamSignal.WAIT || retired || delivered || terminalRead) return false; // 过程、重复、已结束和旧轮均不得认领。
            terminalRead = true; // 终态先认领，避免多个完成回执并行解码。
            return true; // 截止兜底在解码未结束时仍可争最终交付，不能被此标记阻塞。
        }

        synchronized boolean claimDelivery() { // 完成、失败和截止兜底共同争用这一个交付权。
            if (retired || delivered) return false; // 已撤销或已有赢家时不能再次通知控制器。
            delivered = true; // 在释放锁前固定唯一赢家。
            return true; // 调用方继续完成身份核验后的消费者交付。
        }

        synchronized void retire() { // 新请求、身份失效或最终结束时永久撤销本轮。
            retired = true; // 旧轮迟到状态及已开始但尚未交付的解码都不能复活。
        }
    }

    private static void append(LinkedHashMap<String, ChatState.Message> rows, List<ChatState.Message> batch, boolean updates) { // 对每批独立验证，再把可信条目放入临时映射。
        Set<String> keys = new HashSet<>(); // 同一批重键是异常，不能悄悄去重并冒充完整消息。
        for (ChatState.Message value : Objects.requireNonNull(batch, "batch")) { // 缺少列表与成功空列表采用不同结果。
            ChatState.Message row = Objects.requireNonNull(value, "message"); // 拒绝空条目，不过滤损坏的宿主批次。
            if (row.key().isEmpty() || !keys.add(row.key())) throw new IllegalArgumentException("历史消息键不可核验"); // 只接受非空且在本批唯一的稳定键。
            ChatState.Message old = rows.get(row.key()); // 查看另一批是否已有同一会话内的消息。
            if (old != null && (!old.senderId().equals(row.senderId()) || old.outgoing() != row.outgoing())) throw new IllegalArgumentException("历史消息归属冲突"); // 同键跨发送者或方向不能被漫游覆盖。
            if (!updates || old == null || row.kind() == ChatState.Kind.TEXT || old.kind() != ChatState.Kind.TEXT) rows.put(row.key(), row); // 同键优先采用漫游更新，但不把已知文字降成未支持格式。
        }
    }
}
