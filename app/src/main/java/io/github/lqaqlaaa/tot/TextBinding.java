package io.github.lqaqlaaa.tot; // 仅存放本模块对单个文字视图的临时布局。

import android.view.View; // 让绑定的寿命不超过控件本身。
import java.lang.ref.Reference; // 接收回收队列中已经失效的组件键。
import java.lang.ref.ReferenceQueue; // 在访问索引时清理失去组件的弱键。
import java.lang.ref.WeakReference; // 键和值均不通过全局索引保活页面。
import java.util.HashMap; // 使用与绑定深度相同的组件身份语义，避免不同实例相互覆盖。

final class TextBinding implements View.OnLayoutChangeListener { // 仅在主线程读取和还原排版。
    private static final ReferenceQueue<Object> EXPIRED = new ReferenceQueue<>(); // 仅接收正式登记的弱组件键。
    private static final HashMap<ContentKey, WeakReference<TextBinding>> ACTIVE = new HashMap<>(); // 按组件而非消息行索引正在显示的布局。
    private static int measured; // 同一分组位置只输出一次真实控件几何。
    final View target; // 当前承载底图的正文或中间容器。
    final View text; // 实际提供排版的文字视图。
    final BubblePosition position; // 记录与当前轮廓一致的分组边缘。
    final BubbleLayout box; // 空值仅跟踪宿主视图，非空才按模块内缩计算高度。
    private final Runnable restore; // 只观察原生文字时没有气泡与字号需要撤销。

    TextBinding(Object content, View target, View text, BubblePosition position, BubbleLayout box, Runnable restore) { // 主动排版或保留宿主样式都要关联本轮行对象，避免时间与头像丢失。
        if ((box == null) != (restore == null)) throw new IllegalArgumentException(); // 改过气泡必须提供恢复操作，只观察时不能改回旧样式。
        this.target = target; // 保存已校验的正文或其直接容器，不持有消息对象。
        this.text = text; // 区分正文与中间容器。
        this.position = position; // 诊断按当前消息组位置去重。
        this.box = box; // 保存本次布局的绝对尺寸。
        this.restore = restore; // 清理操作随视图回收，不放入全局强引用。
        if (content == null || find(content) != null) throw new IllegalStateException(); // 已有快照必须先还原，不允许覆盖仍在监听的绑定。
        ContentKey key = new ContentKey(content, EXPIRED); // 正式登记的键在组件被回收后自动进入清理队列。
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
