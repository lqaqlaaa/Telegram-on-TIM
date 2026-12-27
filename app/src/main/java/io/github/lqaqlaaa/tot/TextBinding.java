package io.github.lqaqlaaa.tot; // 仅存放本模块对单个文字视图的临时布局。

import android.view.View; // 让绑定的寿命不超过控件本身。
import java.lang.ref.WeakReference; // 防止索引的值经控件反向持有页面。
import java.util.WeakHashMap; // 让已经销毁的组件自动退出索引。

final class TextBinding implements View.OnLayoutChangeListener { // 仅在主线程读取和还原排版。
    private static final WeakHashMap<Object, WeakReference<TextBinding>> ACTIVE = new WeakHashMap<>(); // 以文字组件而非消息对象检索当前绑定。
    private static int measured; // 同一分组位置只输出一次真实控件几何。
    final View target; // 当前承载底图的正文或中间容器。
    final View text; // 实际提供排版的文字视图。
    final BubblePosition position; // 记录与当前轮廓一致的分组边缘。
    final BubbleLayout box; // 以物理内缩计算实际背景高度。
    private final Runnable restore; // 同一控件再次绑定前执行一次逆操作。

    TextBinding(Object content, View target, View text, BubblePosition position, BubbleLayout box, Runnable restore) { // 只在字号、内距和背景全部写入成功后登记。
        this.target = target; // 保留本次实际画底的视图。
        this.text = text; // 区分正文与中间容器。
        this.position = position; // 诊断按当前消息组位置去重。
        this.box = box; // 保存本次布局的绝对尺寸。
        this.restore = restore; // 清理操作随视图回收，不放入全局强引用。
        target.addOnLayoutChangeListener(this); // 由视图持有绑定，避免弱值在显示途中消失。
        ACTIVE.put(content, new WeakReference<>(this)); // 不让模块索引保活组件或会话。
    }

    static TextBinding find(Object content) { // 仅读取还存活的布局快照。
        WeakReference<TextBinding> ref = ACTIVE.get(content); // 没有应用样式的行不在表内。
        return ref == null ? null : ref.get(); // 旧页面已回收时不恢复任何 UI。
    }

    static void reset(Object content) { // 在宿主写入下一行数据之前调用。
        TextBinding old = find(content); // 取出上一轮真正生效的绑定。
        if (old == null) return; // 初次绑定无任何旧值。
        ACTIVE.remove(content); // 先注销，防止清理时的重入重复恢复。
        old.target.removeOnLayoutChangeListener(old); // 旧布局不参与新行测量。
        old.restore.run(); // 恢复上一轮改过的尺寸和底图。
    }

    @Override // 监听布局完成，不把成功赋值当作屏幕测量。
    public void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) { // 不收集文本和发送者。
        int flag = 1 << position.ordinal(); // 每个分组位置只用一个诊断位。
        if ((measured & flag) != 0 || bottom <= top || view.getVisibility() != View.VISIBLE) return; // 过滤空布局和重复滚动。
        int visible = bottom - top - box.insetTop - box.insetBottom; // 扣除透明上下边缘后才是气泡高度。
        if (visible <= 0) return; // 未完成布局时不消耗首次报告机会。
        measured |= flag; // 一次性报告，避免输出聊天顺序。
        TotEntry.log("文字布局 " + position + "：底图高 " + visible + "px，上下内缩 " + box.insetTop + "/" + box.insetBottom + "px。"); // 仅报告几何，不推断相邻气泡的间距。
    }
}
