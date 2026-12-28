package io.github.lqaqlaaa.tot; // 只校正引用卡下方由 TIM 追加的回复正文，不改变引用标题。

import android.view.Gravity; // 将水平方向改为逻辑起点，不强制物理左对齐。
import android.view.View; // 统一处理标准文字和快速文字的对齐属性。
import android.widget.LinearLayout; // 宿主选择容器继承纵向线性布局。
import android.widget.TextView; // 普通正文使用公开重力接口，不接触文字内容。
import java.lang.ref.WeakReference; // 对齐快照不额外保活已回收的行。
import java.lang.reflect.Method; // 仅为已核验的快速控件读取和回写公开重力属性。
import java.util.ArrayDeque; // 分项逆序撤销，局部失败也能恢复其他正文和父容器。

final class ReplyLayout implements Runnable { // 每个引用气泡独占一份可逆排版状态。
    private static int reported; // 只记录诊断类别，不保留对话内容或控件实例。
    private final ArrayDeque<Runnable> undo = new ArrayDeque<>(); // 只为实际改动的属性登记恢复操作。

    static int start(int gravity) { // 把父容器、子项和文字自身统一为相对起始对齐。
        if (gravity == -1) return Gravity.START; // 未指定的子项不能直接按位运算，否则会带入全部垂直标志。
        return (gravity & ~Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) | Gravity.START; // 去掉居中、结束或绝对左右位，保留原纵向重力和裁剪规则。
    }

    static boolean bodyType(String type) { // 只允许普通文字和 BaseMixContentComponent 使用的选择文字族。
        return "android.widget.TextView".equals(type) // 允许宿主直接使用基础文字控件。
                || "com.tencent.qqnt.aio.widget.SelectableTextView".equals(type) // 标准可选择文字沿用系统排版接口。
                || "com.tencent.qqnt.aio.widget.AIOMsgTextView".equals(type) // 仅在卡片外的正文位置接受此类型。
                || "com.tencent.qqnt.aio.widget.SelectableFasterTextView".equals(type) // 快速选择控件可能并不继承系统 TextView。
                || "com.tencent.qqnt.aio.widget.AIOMsgFasterTextView".equals(type); // 高性能文字也必须处理自身重力。
    }

    void apply(View outer, View card, int fill) { // 入口已确认引用外层、原文卡和卡内内容层，零底色表示保留动态皮肤。
        if (!(outer instanceof LinearLayout parent) || parent.getOrientation() != LinearLayout.VERTICAL) return; // 未知的横向模板保持原样。
        int index = parent.indexOfChild(card); // 通过内卡对象定位原文与回复的边界。
        if (index < 0) return; // 已被移走的内卡不能作为正文定位依据。
        boolean found = false; // 没有文字的图片回复不应改变父层重力。
        for (int i = index + 1; i < parent.getChildCount(); i++) { // 仅遍历卡片之后的直属节点，绝不进入标题、缩略图或原文子树。
            View child = parent.getChildAt(i); // 读取宿主追加的当前混排节点。
            if (child == null || child.getVisibility() != View.VISIBLE || !bodyType(child.getClass().getName())) continue; // 跳过隐藏占位、图片和未知控件。
            if (!found) alignParent(parent); // 父容器横向居中会把短正文整块推向中间，先消除这层影响。
            found = true; // 同一条混排消息的多个文字段共享一次父层改动。
            alignChild(child); // 覆盖单项可能指定的居中规则，再处理文字内部对齐。
            if (fill != 0 && (!(child instanceof TextView text) || FileStyle.neutral(text.getCurrentTextColor()))) { // 动态背景及带语义的彩色文字保留宿主配色。
                Runnable restore = HostPalette.recolor(child, fill); // 只给当前正文调对比度，不向整张卡递归改色。
                if (restore != null) undo.push(restore); // 先恢复字色，再恢复该正文的几何属性。
            }
        }
        if (found) note(1, "已处理引用下方正文的容器和文字起始对齐，保留原文卡标题布局。"); // 不将挂接记录当作实际绘制证明。
        else note(2, "引用内卡后未找到可见的标准或快速正文，保留其余布局。"); // 区分图片回复或未知模板，不猜测标题是正文。
    }

    private void alignParent(LinearLayout parent) { // 仅修改同一选择容器的水平重力，不改父级外距或行方向。
        int before = parent.getGravity(); // 保存原有垂直位置与水平对齐。
        int applied = start(before); // 将物理右侧和居中都改为逻辑起始侧。
        if (before == applied) return; // 已符合时避免无意义的重排。
        WeakReference<LinearLayout> owner = new WeakReference<>(parent); // 解绑时不依赖后来复用的行索引。
        undo.push(() -> { // 登记后再写，写入途中异常也可回退。
            LinearLayout view = owner.get(); // 只在父容器仍存在时检查归属。
            if (view != null && view.getGravity() == applied) view.setGravity(before); // 宿主后来修改的重力优先。
        });
        parent.setGravity(applied); // 修正没有显式 layout_gravity 的正文位置。
    }

    private void alignChild(View child) { // 子项自身位置与文字在已分配宽度内的起点是两套独立属性。
        WeakReference<View> owner = new WeakReference<>(child); // 所有该文字的几何恢复动作共享弱引用。
        if (child.getLayoutParams() instanceof LinearLayout.LayoutParams original && original.gravity != -1) { // 未显式指定时直接继承已校正的父容器重力。
            int next = start(original.gravity); // 只更换当前子项的水平位。
            if (next != original.gravity) { // 只对确实存在偏移的子项分配参数副本。
                LinearLayout.LayoutParams changed = new LinearLayout.LayoutParams(original); // 保留宽高、外距和权重，不原地修改宿主对象。
                changed.gravity = next; // 消除子项显式设置的居中或末端对齐。
                undo.push(() -> { // 以参数副本的身份标识本次写入。
                    View view = owner.get(); // 只取本次接管过的正文。
                    if (view != null && view.getLayoutParams() == changed && changed.gravity == next) view.setLayoutParams(original); // 新参数或已重写的重力不回滚。
                });
                child.setLayoutParams(changed); // 让线性容器按起始边布局该文本块。
            }
        }
        int oldAlignment = child.getTextAlignment(); // 保留原文本方向策略，不改变界面方向和内容方向。
        if (oldAlignment != View.TEXT_ALIGNMENT_VIEW_START) { // 显式中心对齐可能比文字重力优先。
            undo.push(() -> { // 清理时只撤销仍为本次起始对齐的状态。
                View view = owner.get(); // 已回收的文字不再恢复。
                if (view != null && view.getTextAlignment() == View.TEXT_ALIGNMENT_VIEW_START) view.setTextAlignment(oldAlignment); // 尊重宿主后续重新排版。
            });
            child.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); // 按视图起始边排每一行，不硬编码物理左右。
        }
        if (child instanceof TextView text) { // 标准控件可直接读取公开的重力属性。
            int before = text.getGravity(); // 保留文字原有顶部或垂直居中等设置。
            int applied = start(before); // 消除文字在自身布局框内的水平居中。
            if (before == applied) return; // 前两层已处理，不必重复写入同一值。
            undo.push(() -> { // 单独保护内部重力，避免一个属性被改动就放弃其他属性的恢复。
                if (owner.get() instanceof TextView view && view.getGravity() == applied) view.setGravity(before); // 已重绑的文字不回写旧重力。
            });
            text.setGravity(applied); // 即使控件按 gravity 渲染也从起始侧开始。
        } else alignFast(child, owner); // 快速文字继承 WrappedTextView，不能强转系统 TextView。
    }

    private void alignFast(View child, WeakReference<View> owner) { // 仅处理已核验类名的快速控件，接口不符时保留其他两层纠正。
        try { // 使用公开的成对接口，缺少读取能力时不单独写入。
            Method read = child.getClass().getMethod("getGravity"); // TIM 的 FasterTextView 基类提供无参数 getter。
            Method write = child.getClass().getMethod("setGravity", int.class); // 只接受单一整数重力参数。
            if (read.getReturnType() != int.class || write.getReturnType() != void.class) return; // 新版签名变化时拒绝猜测。
            int before = (int) read.invoke(child); // 读取排版整数，不访问消息或字符序列。
            int applied = start(before); // 快速文字沿用与标准文字相同的水平方向规则。
            if (before == applied) return; // 避免不必要的反射写入和重排。
            undo.push(() -> { // 将成对接口保留至本次清理，不建立全局类缓存。
                View view = owner.get(); // 不按资源号重新查找可能属于下一行的文字。
                try { // 快速控件在回收时可能已拒绝调用。
                    if (view != null && (int) read.invoke(view) == applied) write.invoke(view, before); // 原生后续改动不覆盖。
                } catch (ReflectiveOperationException ignored) { // 本项恢复失败不能阻断其他项。
                    note(4, "引用快速文字重力已不可恢复，继续归还其余布局。"); // 不输出宿主对象和异常内容。
                }
            });
            write.invoke(child, applied); // 将快速控件的内部绘制起点改为布局起始侧。
        } catch (ReflectiveOperationException | SecurityException ignored) { // 公开接口不再可用时保留容器和视图起始对齐。
            note(8, "引用快速文字重力接口不可用，已保留容器和视图起始对齐。"); // 不误报全部属性都已写入。
        }
    }

    @Override // 随引用外框同步解除本次排版。
    public void run() { // 栈清空后重复调用不影响下一次绑定。
        while (!undo.isEmpty()) { // 父容器先写后撤，各正文按写入逆序归还。
            try { // 每一项独立处理，避免单个失效控件污染整行。
                undo.pop().run(); // 先移出栈再执行，回调重入不重复恢复。
            } catch (RuntimeException | LinkageError failure) { // 不打断后续内卡和背景恢复。
                note(16, "引用正文部分属性恢复失败：" + failure.getClass().getSimpleName()); // 仅报告异常类型。
            }
        }
    }

    private static void note(int bit, String message) { // UI 线程按类别限次诊断，不持有会话对象。
        if ((reported & bit) != 0) return; // 滚动重复绑定时不刷屏。
        reported |= bit; // 在外部调用前防止重入。
        try { // 日志不可用不得阻断恢复栈。
            TotEntry.log(message); // 只使用固定说明和异常类型。
        } catch (RuntimeException | LinkageError ignored) { // 保持原排版结果。
            return; // 不再通过同一通道报告故障。
        }
    }
}
