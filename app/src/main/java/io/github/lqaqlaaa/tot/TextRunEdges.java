package io.github.lqaqlaaa.tot; // 在气泡模块内按文字行的实际邻居修正分组边界。

import java.lang.ref.Reference; // 接收引用队列中已经失效的键。
import java.lang.ref.ReferenceQueue; // 让回收的行通知索引移除对应断点。
import java.lang.ref.WeakReference; // 仅以弱引用关联行，不延长其生命周期。
import java.util.HashMap; // 按弱身份键保存存在断点的行。
import java.util.List; // 接收调用方提供的有序行列表。
import java.util.Map; // 将每个行键映射到两位断点标记。

final class TextRunEdges { // 只记录已观察到的非文字邻居，不推断发送人或消息内容。
    private static final int CUT_TOP = 1; // 第一位标记上方存在非文字行。
    private static final int CUT_BOTTOM = 2; // 仅在下方是空槽或未识别的非文字对象时切断下接。
    private final Class<?> messageType; // 只保存宿主消息行基类，核对后项是否为消息，不读取发送者或内容。
    private final ReferenceQueue<Object> expired; // 仅接收本实例登记的失效弱键。
    private final Map<RowKey, Integer> cuts; // 值只含断点位，不反向持有行、列表或行类型。

    TextRunEdges() { // 未提供宿主行契约时保持原有的纯文字断组规则。
        this(null); // 没有消息类型证据时不放行未知的非文字后项。
    }

    TextRunEdges(Class<?> messageType) { // 由文字绑定入口传入已核实的 TIM 消息行基类。
        this.messageType = messageType; // 仅用于区分原生消息与占位对象，不据此新增连接。
        expired = new ReferenceQueue<>(); // 允许读写时非阻塞地清走失效条目。
        cuts = new HashMap<>(); // 初始没有观察证据，保留全部原始分组。
    }

    void observe(List<?> rows, Class<?> textType) { // 用本次看到的相邻类型替换同一对象的旧断点。
        if (rows == null || textType == null) { // 列表或文字类型缺失时不能可靠分类。
            return; // 不改变已有标记。
        }
        Object[] batch = rows.toArray(); // 在加锁前一次读取顺序，避免持锁调用外部列表；临时数组不存入字段。
        if (batch.length == 0) { // 空批次没有可更新的对象。
            return; // 其他批次的记录仍然有效。
        }
        synchronized (this) { // 与解析共用实例锁，防止其他线程看到只更新了一半的批次。
            prune(); // 在写入前移除已回收行的记录。
            for (int i = 0; i < batch.length; i++) { // 按列表顺序处理，同一对象重复出现时以后一次为准。
                Object row = batch[i]; // 只用当前对象判断类型和身份。
                if (row == null) { // 空元素没有可登记的身份，但仍占据实际邻居位置。
                    continue; // 两侧文字行会把这个位置识别为非文字。
                }
                int mask = 0; // 每次从无断点开始，不累加历史邻居的结果。
                if (textType.isInstance(row)) { // 仅为文字类型及其子类登记断点。
                    if (i > 0 && !textType.isInstance(batch[i - 1])) { // 上邻居必须真实存在，空元素也不属于文字类型。
                        mask |= CUT_TOP; // 只禁止当前行向上相接。
                    }
                    if (i + 1 < batch.length) { // 窗口外没有后项证据时保留宿主原位。
                        Object next = batch[i + 1]; // 只在本次观察中检查下一行的类型，不缓存邻居。
                        if (!textType.isInstance(next) && (messageType == null || !messageType.isInstance(next))) { // 同组图片、表情等消息不截断文字；空槽和未知对象仍断开。
                            mask |= CUT_BOTTOM; // 只裁掉不可信的下接，保留独立的上断点。
                        }
                    }
                }
                if (mask != 0) { // 只为确有断点的文字行保留弱键。
                    cuts.put(new RowKey(row, expired), mask); // 完整替换旧标记，不把上次的断点带入新位置。
                } else if (!cuts.isEmpty()) { // 本次无断点或该对象不再属于文字类型时撤销旧记录。
                    cuts.remove(new RowKey(row, null)); // 临时查找键不加入回收队列，不影响其他行。
                }
            }
        }
    }

    synchronized BubblePosition resolve(Object row, BubblePosition original) { // 在与观察相同的锁下读取完整的断点状态。
        prune(); // 即使只查询不再观察，也清理已失效的弱键。
        if (original == null) { // 原分组未知时没有可信连接。
            return BubblePosition.SINGLE; // 按独立行处理，不通过邻居新增连接。
        }
        if (row == null || cuts.isEmpty()) { // 无行身份或无任何断点时无需创建查询键。
            return original; // 保留原本的连接方向。
        }
        Integer mask = cuts.get(new RowKey(row, null)); // 按对象身份查询，查询键无需回收通知。
        if (mask == null) { // 该对象没有观察到的断点。
            return original; // 不因其他行的断点调整本行。
        }
        boolean top = original.joinTop() && (mask & CUT_TOP) == 0; // 只有原本上接且未被阻断时才能保留上接。
        boolean bottom = original.joinBottom() && (mask & CUT_BOTTOM) == 0; // 下接同样只能保留或取消，不能补连。
        if (top) { // 按剩余的上、下连接还原组内位置。
            return bottom ? BubblePosition.MID : BubblePosition.TAIL; // 两侧都接为中条，仅上接为末条。
        }
        return bottom ? BubblePosition.HEAD : BubblePosition.SINGLE; // 仅下接为首条，两侧不接为单条。
    }

    private void prune() { // 仅在持有实例锁时清理队列，避免与断点更新交错。
        Reference<?> key; // 接收队列返回的原始弱键，而非已被回收的行。
        while ((key = expired.poll()) != null) { // 非阻塞取出所有已排队的失效键。
            cuts.remove(key); // 依赖键自身的稳定散列和自反相等移除原条目。
        }
    }

    private static final class RowKey extends WeakReference<Object> { // 静态弱键只关联行身份，不捕获外层观察器。
        private final int hash; // 缓存身份散列，保证行回收后仍可定位原桶。

        RowKey(Object row, ReferenceQueue<Object> queue) { // 存储键登记队列，临时查询键传空队列。
            super(row, queue); // 交给弱引用管理行对象，不另存强引用。
            hash = System.identityHashCode(row); // 绕过行自定义的散列方法，属性改变也不影响查找。
        }

        @Override // 为散列表提供整个键生命周期内不变的散列值。
        public int hashCode() { // 不读取可能已经被回收的行。
            return hash; // 使用构造时取得的身份散列。
        }

        @Override // 即使散列碰撞，也只认可同一个存活的行实例。
        public boolean equals(Object other) { // 比较两个弱键，不调用行的相等方法。
            if (this == other) { // 清理队列时原键可能已经失去引用目标。
                return true; // 保证失效键仍能匹配自身。
            }
            if (!(other instanceof RowKey)) { // 空值或其他类型不属于此身份索引。
                return false; // 不尝试读取外部对象。
            }
            Object row = get(); // 仅在比较期间临时保留取得的目标。
            return row != null && row == ((RowKey) other).get(); // 按引用身份比较，两个不同的失效键绝不相等。
        }
    }
}
