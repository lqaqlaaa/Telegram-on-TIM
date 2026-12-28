package io.github.lqaqlaaa.tot; // 将待挂正文的交接规则限定在聊天行适配器所在包内。

import java.lang.ref.WeakReference; // 待挂表不能让行或正文绑定比原有视图活得更久。
import java.util.ArrayList; // 只收纳尚在等帧的少数行，按实例查找而不调用宿主的相等方法。

final class PendingBindings<R, T> { // 单界面线程使用，每一行最多保留一份待取的正文绑定。
    private static final class Slot<R, T> extends WeakReference<R> { // 槽本身是行的弱键，不捕获外层表。
        final Object ticket; // 原样保留调用方的弱持有者引用对象，换票时即使持有者相同也不能通用。
        final WeakReference<T> binding; // 弱值避免绑定通过目标控件的父链反向保活行根。

        Slot(R row, Object ticket, T binding) { // 把本次登记的行、票据和正文组成不可替换的快照。
            super(row); // 不另存行的强引用。
            this.ticket = ticket; // 只比较票据本身，绝不解引用其持有者。
            this.binding = new WeakReference<>(binding); // 正文失效后允许补查直接取得空值。
        }
    }

    private final ArrayList<Slot<R, T>> slots = new ArrayList<>(); // 各个行适配器独立持有短期待挂表。

    PendingBindings() {} // 新建时只有空表，不需要宿主或窗口参数。

    private int indexOf(R row) { // 只按行身份匹配，逆序清理失效槽时不会跳过未检查的行。
        for (int i = slots.size() - 1; i >= 0; i--) { // 从最近登记的行开始核对。
            Slot<R, T> slot = slots.get(i); // 当前迭代只访问这一份登记。
            R key = slot.get(); // 在本次身份比较期间暂时持有行根。
            if (key == null || slot.binding.get() == null) slots.remove(i); // 任一端被回收后释放无用的票据。
            else if (key == row) return i; // 值相等的另一行无权覆盖或取走此槽。
        }
        return -1; // 未登记或已回收的行没有可取候选。
    }

    void put(R row, Object ticket, T binding) { // 本次补查以新票据和绑定整体替换同行的旧登记。
        if (row == null || ticket == null || binding == null) return; // 不完整的候选不能覆盖有效交接。
        int index = indexOf(row); // 仅查找同一行实例，其他行可同时等待挂载。
        Slot<R, T> next = new Slot<>(row, ticket, binding); // 即使正文未变，换票也要建立新的领取资格。
        if (index < 0) slots.add(next); // 首次等待的行新增独立槽位。
        else slots.set(index, next); // 换项或换票后旧回调不能再领取本行结果。
    }

    T take(R row, Object ticket) { // 局部重绑交接与延迟回调共用一次性领取入口。
        if (row == null || ticket == null) return null; // 缺少任一身份都不能领取。
        int index = indexOf(row); // 先查行，不因错误票据删除当前候选。
        if (index < 0 || slots.get(index).ticket != ticket) return null; // 过期或仅值相等的票据不得消费新登记。
        return slots.remove(index).binding.get(); // 身份匹配才出表，同一登记再次领取必为空。
    }

    void cancel(T binding) { // 正文重置时撤销所有仍引用该实例的待挂登记。
        if (binding == null) return; // 空重置不影响其他有效正文。
        for (int i = slots.size() - 1; i >= 0; i--) { // 逆序删除以覆盖同一绑定曾关联的多行。
            Slot<R, T> slot = slots.get(i); // 不按行的值或票据猜测待撤销对象。
            T current = slot.binding.get(); // 只在本轮比较期间暂时保留绑定。
            if (current == binding || current == null || slot.get() == null) slots.remove(i); // 删除原实例与失效槽，保留等值的新绑定。
        }
    }
}
