package io.github.lqaqlaaa.tot; // 隔离头像清层回调的轮次判断，不依赖 Android 类型。

import java.lang.ref.WeakReference; // 票据不得阻止原生绘制对象及其关联视图回收。
import java.util.Collections; // 用身份映射构造票据集合。
import java.util.IdentityHashMap; // 注册、查询和移除只按票据实例判断。
import java.util.Iterator; // 查找时顺便移除目标已回收的票据。
import java.util.Set; // 保存每个存活对象当前唯一的票据。

final class AvatarReset { // 只处理对象引用和调用方实际观察到的空状态。
    private static final Set<AvatarReset> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>()); // 私有集合兼作唯一锁，串行化换票、回调和撤销。
    private final WeakReference<Object> target; // 不强持有绘制对象，不读取其成员。
    private boolean seen; // 本轮至少实见一次清空后保持为真，仅在集合锁内访问。

    private AvatarReset(Object drawable) { // 仅由注册入口创建独立的新轮次。
        target = new WeakReference<>(drawable); // 票据只保存传入实例的弱引用。
    }

    static AvatarReset watch(Object drawable) { // 同一实例重新绑定时必须换票而不是重置旧票。
        if (drawable == null) return null; // 空对象不能登记，也不能影响其他行。
        synchronized (ACTIVE) { // 查旧票到发布新票之间不允许旧回调插入。
            AvatarReset old = current(drawable); // 重入同一把锁，仅定位该实例的旧轮次。
            if (old != null) ACTIVE.remove(old); // 旧票即使已经见空也立即失效。
            AvatarReset next = new AvatarReset(drawable); // 每次新登记从未观察状态开始。
            ACTIVE.add(next); // 发布唯一有效的新票，不影响其他绘制实例。
            return next; // 主线将该票交给本次绑定保存。
        }
    }

    static AvatarReset current(Object drawable) { // 回调开始前取票，结束时只能使用当时取得的票。
        if (drawable == null) return null; // 空引用不能与已回收的弱引用匹配。
        synchronized (ACTIVE) { // 防止扫描期间登记或撤销改变集合。
            Iterator<AvatarReset> it = ACTIVE.iterator(); // 迭代器仅在锁内使用。
            while (it.hasNext()) { // 只扫描活动票，不访问宿主对象内容。
                AvatarReset entry = it.next(); // 取得一个待核验的绑定轮次。
                Object live = entry.target.get(); // 短暂取得弱引用目标用于实例比较。
                if (live == null) it.remove(); // 目标已回收时同时清掉失效登记。
                else if (live == drawable) return entry; // 值相等的不同对象不得共用票据。
            }
            return null; // 未登记的对象不能自动获得清空证明。
        }
    }

    void finish(Object drawable, boolean empty) { // 回调结束时仅接收引用和调用方提供的实测结果。
        if (!empty || drawable == null) return; // 未见空或缺少对象都不能作证。
        synchronized (ACTIVE) { // 锁内原子核对轮次和目标后再记入结果。
            if (ACTIVE.contains(this) && target.get() == drawable) seen = true; // 迟到的旧回调不能写入新轮次。
        }
    }

    boolean observed() { // 只对当前仍有效的票据公开观察结果。
        synchronized (ACTIVE) { // 与清空回调和撤销使用同一可见性边界。
            return seen && ACTIVE.contains(this) && target.get() != null; // 换绑、撤销或目标被回收后旧证据无效。
        }
    }

    void retire() { // 撤销只针对调用者持有的票，不重新按绘制对象找票。
        synchronized (ACTIVE) { // 与并发重绑互斥，重复撤销无副作用。
            ACTIVE.remove(this); // 只删除本票，即使同一实例已有新票也不受影响。
        }
    }
}
