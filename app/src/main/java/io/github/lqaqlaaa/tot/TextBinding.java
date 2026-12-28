package io.github.lqaqlaaa.tot; // 仅存放本模块对单个文字视图的临时布局。

import android.os.Looper; // 拒绝在非主线程检查或恢复控件。
import android.os.SystemClock; // 挂窗后的有限复查使用不受系统校时影响的运行时间。
import android.view.View; // 让绑定的寿命不超过控件本身。
import java.lang.ref.Reference; // 接收回收队列中已经失效的组件键。
import java.lang.ref.ReferenceQueue; // 在访问索引时清理失去组件的弱键。
import java.lang.ref.WeakReference; // 键和值均不通过全局索引保活页面。
import java.util.HashMap; // 使用与绑定深度相同的组件身份语义，避免不同实例相互覆盖。
import java.util.function.Consumer; // 复查时传入仍然有效的文字绑定，不捕获消息项。

final class TextBinding implements View.OnLayoutChangeListener { // 仅在主线程读取和还原排版。
    private static final ReferenceQueue<Object> EXPIRED = new ReferenceQueue<>(); // 仅接收正式登记的弱组件键。
    private static final HashMap<ContentKey, WeakReference<TextBinding>> ACTIVE = new HashMap<>(); // 按组件而非消息行索引正在显示的布局。
    private static int measured; // 同一分组位置只输出一次真实控件几何。
    private final WeakReference<Object> message; // 只认交付这份正文的消息实例，不为等待整行而保活消息。
    final View target; // 当前承载底图的正文或中间容器。
    final View text; // 实际提供排版的文字视图。
    final BubblePosition position; // 记录与当前轮廓一致的分组边缘。
    final BubbleLayout box; // 空值仅跟踪宿主视图，非空才按模块内缩计算高度。
    private final ContentKey key; // 复用正式登记的弱组件键，重绑后旧任务不能操作新快照。
    private Watch watch; // 只为已接管的普通文字保留本轮可撤销的复查。
    private final Runnable restore; // 只观察原生文字时没有气泡与字号需要撤销。

    TextBinding(Object content, Object item, View target, View text, BubblePosition position, BubbleLayout box, Runnable restore) { // 主动排版或保留宿主样式都要关联本轮行对象，避免时间与头像丢失。
        if ((box == null) != (restore == null)) throw new IllegalArgumentException(); // 改过气泡必须提供恢复操作，只观察时不能改回旧样式。
        message = new WeakReference<>(item); // 在正文完成时记录身份，早于整行创建也能安全认领。
        this.target = target; // 保存已校验的正文或其直接容器，不持有消息对象。
        this.text = text; // 区分正文与中间容器。
        this.position = position; // 诊断按当前消息组位置去重。
        this.box = box; // 保存本次布局的绝对尺寸。
        this.restore = restore; // 清理操作随视图回收，不放入全局强引用。
        if (content == null || find(content) != null) throw new IllegalStateException(); // 已有快照必须先还原，不允许覆盖仍在监听的绑定。
        key = new ContentKey(content, EXPIRED); // 正式登记的键在组件被回收后自动进入清理队列。
        try { // 把添加监听和发布索引视作同一次登记。
            target.addOnLayoutChangeListener(this); // 由视图持有绑定，避免弱值在显示途中消失。
            ACTIVE.put(key, new WeakReference<>(this)); // 索引只保留弱值，恢复操作由控件持有。
        } catch (RuntimeException | Error failure) { // 监听或索引登记失败时不能留下半个绑定。
            ACTIVE.remove(key); // 撤销可能已经完成的索引写入。
            try { // 即使添加监听中途失败，也尝试移除本次实例。
                target.removeOnLayoutChangeListener(this); // 仅清理本次监听，不影响宿主或其他组件。
            } catch (RuntimeException | Error cleanup) { // 保留原登记异常，让调用方继续撤回其余属性。
                if (cleanup != failure) failure.addSuppressed(cleanup); // 避免对同一异常重复附加自身。
            }
            throw failure; // 布局与字体尚未交接，由创建方负责撤回。
        }
    }

    private boolean matches(View row, Object item) { // 从正文自己的组件键出发，整行组件不是登记正文的对象。
        Object owner = key.get(); // 只在本次核对期间持有组件，避免弱键两次读取不一致。
        return owner != null && item != null && message.get() == item && ChatRows.contains(row, target) && ChatRows.contains(target, text); // 消息、气泡、正文缺一不可。
    }

    static TextBinding forItem(View row, Object item, TextBinding offered) { // 先认直接交付；整行回调没有正文时才找回原有的登记。
        if (offered != null && offered.matches(row, item) && find(offered.key.get()) == offered) return offered; // 不以外层 AIOTextContentComponent 冒充登记用的 TextMsgContent。
        TextBinding result = null; // 脱挂期间重新装配只能接受本行唯一的有效正文。
        for (WeakReference<TextBinding> ref : ACTIVE.values()) { // 仅检查弱登记，遍历期间不调用会清理索引的 find。
            TextBinding candidate = ref.get(); // 已经回收的组件和快照不参与恢复。
            if (candidate == null || !candidate.matches(row, item)) continue; // 同组件换人或正文转移到其他行时不能借用。
            if (result != null) return null; // 新旧正文尚在交替时不猜测，等待宿主完成替换。
            result = candidate; // 只在同步调用内保留候选。
        }
        return result; // 找不到真实正文就继续原有挂窗补查，不造占位时间。
    }

    static TextBinding find(Object content) { // 仅读取还存活的布局快照。
        return lookup(content, false); // 关联行级显示时保留索引，供下次重绑清理。
    }

    private static TextBinding lookup(Object content, boolean remove) { // 查找和注销都按同一实例身份执行。
        Reference<?> expired; // 暂存队列返回的失效弱键。
        while ((expired = EXPIRED.poll()) != null) ACTIVE.remove(expired); // 移除原键，避免页面销毁后长期累积失效条目。
        if (content == null) return null; // 未知组件既不查找也不清理其他行。
        ContentKey key = new ContentKey(content, null); // 临时查找键无需进入回收队列。
        WeakReference<TextBinding> ref = remove ? ACTIVE.remove(key) : ACTIVE.get(key); // 还原前先注销，重入时不会二次清理。
        return ref == null ? null : ref.get(); // 回收后的旧视图不再参与布局恢复。
    }

    static void reset(Object content) { // 在宿主写入下一行数据之前调用。
        TextBinding old = lookup(content, true); // 仅取走当前组件的旧绑定。
        if (old == null) return; // 初次绑定或重复清理无需修改视图。
        if (old.watch != null) old.watch.stop(old); // 先作废在途任务，再撤销装饰和底图，避免旧回调重新上色。
        try { // 即使宿主控件拒绝移除监听，也不能跳过其余还原。
            old.target.removeOnLayoutChangeListener(old); // 不让旧监听参与恢复时触发的布局。
        } finally { // 行级附加布局使用文字基线，必须先于文字撤回。
            try { // 隔离行级清理异常，保证基础布局始终有机会恢复。
                ChatRows.resetText(old); // 只交付旧绑定，不保存消息行对象。
            } finally { // 释放行级调整之后再还原本轮文字属性。
                if (old.restore != null) old.restore.run(); // 仅在本轮实际改过排版时恢复对应属性。
            }
        }
    }

    static final class Recovery<T> { // 每轮独立计算检查时刻和恢复基线，不依赖系统控件或消息字段。
        private static final int[] AT = {120, 520, 1050, 1350, 1800, 2400}; // 在一秒附近加密检查，不随布局或刷新重启。
        private int cursor; // 指向尚未投递的首个检查时刻。
        private int remaining = 2; // 即使宿主持续改图，也至多补两次。
        final T applied; // 仅复用本轮安装的对象，不反复生成新图层。
        private T original; // 每次真正接管前更新为最新的原生对象。

        Recovery(T original, T applied) { // 初始底图在第一次换图前已经由调用方保存。
            this.original = original; // 没有后写时沿用最初的原生基线。
            this.applied = applied; // 用对象身份分辨正常显示和后写底图。
        }

        long nextDelay(long elapsed) { // 同时只挂一个任务，主线程拥堵时跳过错过的时刻。
            if (remaining == 0 || elapsed < 0) return -1; // 次数耗尽或时钟异常都终止本轮。
            while (cursor < AT.length && AT[cursor] <= elapsed) cursor++; // 不把过期检查挤在同一帧执行。
            return cursor < AT.length ? AT[cursor++] - elapsed : -1; // 最后一次后不再排队。
        }

        boolean claim(T candidate, T live, boolean current) { // 写入前核对视图仍在显示刚刚通过静态检查的同一对象。
            if (!current || remaining == 0 || candidate == null || candidate == applied || candidate != live) return false; // 拒绝旧绑定、未变底图及检查期间的再换图。
            remaining--; // 在可能触发同步重入的界面调用之前消耗一次额度。
            original = candidate; // 重入解绑也要交还最新原图，而非首次绑定时的旧底。
            return true; // 仅此分支允许执行一次换图。
        }

        T original() { // 解绑时动态取值，不能让闭包固定捕获初始背景。
            return original; // 后续未接管的底图由恢复端的所有权检查保留。
        }
    }

    void watch(Recovery<?> recovery, Consumer<TextBinding> probe) { // 仅在底图和行候选交接成功后启动，不从布局事件重新挂起。
        if (Looper.myLooper() != Looper.getMainLooper() || box == null || watch != null || find(key.get()) != this) return; // 原生观察行和过期绑定不启动。
        Watch task = new Watch(this, recovery, probe); // 任务不强持有组件或文字绑定。
        watch = task; // 在添加监听之前发布，登记失败也能按身份取消。
        try { // 未挂窗时只监听首次挂窗，不把延迟任务放到离窗视图队列。
            target.addOnAttachStateChangeListener(task); // 正常离窗时立刻撤回尚未执行的检查。
            if (target.isAttachedToWindow()) task.onViewAttachedToWindow(target); // 已经在屏幕上的换肤从本次交接计时。
        } catch (RuntimeException | LinkageError ignored) { // 补查不是初次换图成功的前提。
            task.stop(this); // 取消半登记任务，保留已经生效的样式。
        }
    }

    boolean current() { // 只在发现底图变化后核验当前消息和装饰，不在正常滚动中反复查询宿主。
        if (Looper.myLooper() != Looper.getMainLooper() || watch == null || find(key.get()) != this) return false; // 必须仍由同一组件登记当前绑定。
        if (!target.isAttachedToWindow() || !text.isAttachedToWindow() || (target != text && text.getParent() != target)) return false; // 拒绝已离窗或正文已经移出原容器的情况。
        return ChatRows.currentText(this) && watch != null && find(key.get()) == this; // 行核验期间若同步换绑，也不得使用旧快照。
    }

    private static final class Watch extends WeakReference<TextBinding> implements Runnable, View.OnAttachStateChangeListener { // 主线程队列不通过任务直接保活文字绑定。
        private final Recovery<?> recovery; // 使用和恢复动作相同的次数及原图记录。
        private final Consumer<TextBinding> probe; // 仅捕获本轮底图和主题条件，不保存业务行或组件。
        private long start = -1; // 负值表示尚未收到第一次挂窗。

        Watch(TextBinding binding, Recovery<?> recovery, Consumer<TextBinding> probe) { // 每个成功安装的绑定独占一个回调身份。
            super(binding); // 控件仍通过原布局监听持有有效绑定。
            this.recovery = recovery; // 保存本轮的有限检查计划。
            this.probe = probe; // 保留只修复底图的回调。
        }

        @Override // 首次挂窗后才开始计算一秒回退窗口。
        public void onViewAttachedToWindow(View view) { // 同一实例不因重复挂窗通知而重复投递。
            if (Looper.myLooper() != Looper.getMainLooper() || start >= 0) return; // 只在主线程启动一次。
            TextBinding binding = get(); // 仅在本次回调期间取得强引用。
            if (binding == null || binding.watch != this || binding.target != view) return; // 取消后的监听即使已被复制也不能复活。
            start = SystemClock.uptimeMillis(); // 与视图延迟队列使用相同的时钟。
            schedule(binding); // 只安排第一个检查点。
        }

        private void schedule(TextBinding binding) { // 最多保留一次尚未执行的投递。
            if (binding.watch != this) return; // 换图期间同步重绑时不能续排旧任务。
            long delay = recovery.nextDelay(SystemClock.uptimeMillis() - start); // 相对首挂时刻计算，避免多次延迟累积。
            try { // 控件离窗或拒绝投递时直接结束。
                if (delay > 0 && binding.target.isAttachedToWindow() && binding.target.postDelayed(this, delay)) return; // 只投递到仍在窗口内的原控件。
            } catch (RuntimeException | LinkageError ignored) { // 异常时不重试投递。
            }
            stop(binding); // 额度耗尽、超时或投递失败都解除监听。
        }

        @Override // 每个检查点只检查本轮快照，不重放绑定或换肤。
        public void run() { // 界面队列可能在清理前已经取出回调。
            if (Looper.myLooper() != Looper.getMainLooper()) return; // 异常线程不读弱索引或控件。
            TextBinding binding = get(); // 被回收后不再创建任务。
            if (binding == null || binding.watch != this) return; // 已取消的任务不能接触新一轮样式。
            try { // 失败时终止本轮，避免主线程反复异常。
                if (binding.target.isAttachedToWindow() && find(binding.key.get()) == binding && SystemClock.uptimeMillis() - start <= 2600) { // 允许末次轻微迟到，长时间挂起后绝不回填。
                    probe.accept(binding); // 仅发现兼容的原生后写时才申请补图。
                    schedule(binding); // 补图次数或时刻用完后自动解除。
                    return; // 正常投递时保持当前监听。
                }
            } catch (RuntimeException | LinkageError ignored) { // 兼容性异常不得影响宿主绘制。
            }
            stop(binding); // 失去绑定或检查失败时不再投递。
        }

        @Override // 回收或临时离窗都结束此次有限检查，不在下一次挂窗时复活。
        public void onViewDetachedFromWindow(View view) { // 不提前撤回正常的行装饰和文字排版。
            TextBinding binding = get(); // 与当前弱绑定核对离窗通知来源。
            if (binding != null && binding.target == view) stop(binding); // 仅取消本控件的剩余检查。
        }

        private void stop(TextBinding binding) { // 重绑、离窗和正常到期使用同一清理路径。
            if (binding.watch != this) return; // 不能取消随后建立的新任务。
            binding.watch = null; // 先失效，后续移除失败也不会再补图。
            clear(); // 解除排队任务对绑定的弱访问。
            try { binding.target.removeCallbacks(this); } catch (RuntimeException | LinkageError ignored) { /* 取消失败的回调已无法取得绑定。 */ }
            try { binding.target.removeOnAttachStateChangeListener(this); } catch (RuntimeException | LinkageError ignored) { /* 离窗监听也已失效，不阻断原生恢复。 */ }
        }
    }

    private static final class ContentKey extends WeakReference<Object> { // 组件的值相等或普通散列改变都不能串用布局快照。
        private final int hash; // 缓存稳定的实例散列，回收后仍能从原桶移除。

        ContentKey(Object content, ReferenceQueue<Object> queue) { // 登记时传回收队列，临时查找时传空值。
            super(content, queue); // 不让键延长组件的存活期。
            hash = System.identityHashCode(content); // 与 BindDepth 的身份语义一致，不调用宿主散列方法。
        }

        @Override // 保持弱键生命周期内的散列一致。
        public int hashCode() { // 不读取可能已经失效的引用。
            return hash; // 将同一个组件定位到同一个桶。
        }

        @Override // 同一存活实例才可跨键匹配。
        public boolean equals(Object other) { // 比较引用身份，不使用宿主的值相等规则。
            if (this == other) return true; // 失效键仍可通过自身从回收队列清理。
            Object current = get(); // 仅在本次比较期间保留强引用。
            return current != null && other instanceof ContentKey key && current == key.get(); // 排除失效键之间的空值误匹配。
        }
    }

    @Override // 监听布局完成，不把成功赋值当作屏幕测量。
    public void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) { // 不收集文本和发送者。
        if (box == null) return; // 原生底图未被替换，不能按模块留白报告气泡几何。
        int flag = 1 << position.ordinal(); // 每个分组位置只用一个诊断位。
        if ((measured & flag) != 0 || bottom <= top || view.getVisibility() != View.VISIBLE) return; // 过滤空布局和重复滚动。
        int visible = bottom - top - box.insetTop - box.insetBottom; // 扣除透明上下边缘后才是气泡高度。
        if (visible <= 0) return; // 未完成布局时不消耗首次报告机会。
        measured |= flag; // 一次性报告，避免输出聊天顺序。
        TotEntry.log("文字布局 " + position + "：底图高 " + visible + "px，上下内缩 " + box.insetTop + "/" + box.insetBottom + "px。"); // 仅报告几何，不推断相邻气泡的间距。
    }
}
