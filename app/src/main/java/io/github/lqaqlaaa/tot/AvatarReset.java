package io.github.lqaqlaaa.tot; // 隔离头像清层回调的轮次判断，不依赖 Android 类型。

import java.lang.ref.WeakReference; // 票据不得阻止原生绘制对象及其关联视图回收。
import java.util.Collections; // 用身份映射构造票据集合。
import java.util.IdentityHashMap; // 注册、查询和移除只按票据实例判断。
import java.util.Iterator; // 查找时顺便移除目标已回收的票据。
import java.util.Set; // 保存每个存活对象当前唯一的票据。

final class AvatarReset { // 只处理对象引用和调用方实际观察到的空状态。
    private static final Set<AvatarReset> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>()); // 私有集合兼作唯一锁，串行化换票、回调和撤销。
    private final WeakReference<Object> target; // 不强持有绘制对象，不读取其成员。
    private boolean seen; // 仅代表当前加载及最近一次清层的实测结果，换轮立即失效。

    private Load latest; // 同一绘制对象开始下一次原生加载后，旧的复用判断和在途回调立即失效。
    private Stamp stamp = new Stamp(); // 尚未观察到加载时也给直接测空独立的初始轮次。

    final class Load { // 只记录本次原生加载的身份和前后状态，不取请求参数或图层内容。
        private final WeakReference<Object> writer; // 只比较原生加载任务所属的写图对象，不让工作线程保活视图。
        private final boolean populated; // 只有原本有图且原生确认可以沿用的载体才走免清空路径。
        private boolean changed, complete, reused; // 分开记录原生切换请求、成功返回和同图沿用三件事。

        private Load(Object owner, boolean full) { // 仅由当前旧图票签发本轮加载凭证。
            writer = new WeakReference<>(owner); // 未确认任务归属时保留空引用，不能据此授予复用权限。
            populated = full; // 记录进入原生请求判断前是否确有图层。
        }

        void end(Object drawable, boolean success, boolean full) { // 仅在原生加载返回后核实本次调用，异常不能算成功。
            synchronized (ACTIVE) { // 防止较早的后台回调结束时覆盖后来的加载。
                if (latest != this || !ACTIVE.contains(AvatarReset.this) || drawable == null || target.get() != drawable) return; // 换票、换图和已回收的目标都不接收结果。
                complete = success; // 只有正常退出的原生判断才允许后续写图核验。
                reused = success && populated && full && !changed; // 4050 的 z 在需要换图时必经 x，进入过清层就不能按原图沿用。
            }
        }
    }

    Load begin(Object drawable, Object owner, boolean full) { // 为已登记的旧载体标记一次新的原生加载，未登记对象不能补签。
        synchronized (ACTIVE) { // 读票与替换当前加载在同一临界区，避免复用前后混票。
            if (drawable == null || target.get() != drawable || !ACTIVE.contains(this)) return null; // 拒绝由过期任务为新绑定签发凭证。
            latest = new Load(owner, full); // 每次都替换，包括归属不明的加载，不能退回上次成功记录。
            stamp = new Stamp(); // 每次加载都作废同一票上已发出的清层和写图凭证。
            seen = !full; // 只保留这一次入口实测的空状态，旧请求的证据到此为止。
            return latest; // 返回当前调用独有的结束句柄。
        }
    }

    Stamp clearing(Load owner) { // 在原生 x 入口核实所属的同步加载，禁止旧任务为新任务登记清层。
        synchronized (ACTIVE) { // 清空旧证据和签发新戳不可被另一轮加载打断。
            if (!ACTIVE.contains(this)) return null; // 旧票不能修改新票。
            seen = false; // 进入清层只撤回资格，正常返回后还须实见空层。
            if (owner != latest || (latest != null && latest.complete)) latest = new Load(null, false); // 来源不明或结束后又改图时阻断旧写入，等待新加载。
            if (latest != null) latest.changed = true; // 走过清层分支不能再按原图沿用。
            stamp = new Stamp(); // 同一加载内再次清层也撤销之前的在途回调和写图。
            return owner == latest ? stamp : null; // 只有实际包围本次清层的加载可领戳；未启用加载观察时两者均为空。
        }
    }

    boolean allows(Object writer) { // 此处只判旧载体，外部仍须独立确认新请求、当前消息、真实写入和非空图层。
        synchronized (ACTIVE) { // 整体读取同一轮次的加载和清层证据。
            if (writer == null || !ACTIVE.contains(this) || target.get() == null) return false; // 已离开本轮的对象不得继续出借。
            if (latest == null) return seen; // 额外观察不可用时保持原有实见空层标准，不凭残图放行。
            return latest.complete && latest.writer.get() == writer && (seen || latest.reused); // 必须由同一加载任务的真实写入方交付，允许已证实的清空或原生沿用。
        }
    }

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

    final class Stamp { // 同一票据下每次加载和清层分别换戳，不能只认载体或写入方。
        private final Load load = latest; // 固定签发时的加载实例，未接入加载观察时为空。

        void finish(Object drawable, boolean empty) { // 回调只能使用入口拿到的戳，不在返回时重取。
            if (!empty || drawable == null) return; // 缺少实测空层不能作证。
            synchronized (ACTIVE) { // 校验与置位必须在同一锁区内，避免交叉加载抢先换戳。
                if (this == stamp && load == latest && ACTIVE.contains(AvatarReset.this) && target.get() == drawable) seen = true; // 同票、同图、同加载、同清层才接收。
            }
        }
    }

    Stamp stamp() { // 同步观察在读取图层之前取戳，异步回调在入口取戳。
        synchronized (ACTIVE) { // 与换戳操作共用同一可见性边界。
            return stamp; // 撤销后即使仍持有旧戳也无法提交。
        }
    }

    Stamp writing(Object writer) { // 在原生写图前锁定已经完成加载判断的本轮写入者。
        synchronized (ACTIVE) { // 同票再次加载时不允许上一轮写图重新生效。
            if (!ACTIVE.contains(this) || writer == null || (latest != null && (!latest.complete || latest.writer.get() != writer))) return null; // 拒绝在途或错目标写图。
            return stamp; // 写图返回、异步刷新及实际绘制均复查这一戳。
        }
    }

    boolean written(Stamp receipt, Object writer) { // 即使写入方和载体均复用，新一轮也必须重新写图。
        synchronized (ACTIVE) { // 确认写图戳与清层证据时不允许换轮。
            return receipt != null && receipt == stamp && receipt.load == latest && allows(writer); // 保留原有写入方、实见空层及原生沿用检查。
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
