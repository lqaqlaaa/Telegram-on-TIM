package io.github.lqaqlaaa.tot; // 只校正引用卡下方由 TIM 追加的回复正文，不改变引用标题。

import android.graphics.drawable.Drawable; // 用已安装底图的对象身份保护后来的动态换肤。
import android.view.Gravity; // 将水平方向改为逻辑起点，不强制物理左对齐。
import android.view.View; // 统一处理标准文字和快速文字的对齐属性。
import android.view.ViewGroup; // 只检查引用边界后的有限子树和各层布局参数。
import android.view.ViewParent; // 位置修正只允许在原生父项仍相同的情况下撤销。
import android.view.ViewTreeObserver; // 跟随真实绘制复查晚挂和同尺寸回写，不制造轮询帧。
import android.widget.FrameLayout; // 框架包装的子项单独设置起始重力。
import android.widget.LinearLayout; // 宿主选择容器继承纵向线性布局。
import android.widget.RelativeLayout; // 仅处理正文独占的相对包装，不改同排操作的锚点。
import android.widget.TextView; // 普通正文使用公开重力接口，不接触文字内容。
import java.lang.ref.WeakReference; // 对齐快照不额外保活已回收的行。
import java.lang.reflect.Method; // 仅为已核验的快速控件读取和回写公开重力属性。
import java.util.ArrayDeque; // 分项逆序撤销，局部失败也能恢复其他正文和父容器。
import java.util.ArrayList; // 只为当前绑定已经接管的少量正文和包装保留快照。

final class ReplyLayout implements Runnable, View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener { // 监听生命周期只覆盖本次引用绑定。
    private static final String SELECTOR = "com.tencent.qqnt.aio.widget.SelectableLinearLayout"; // TIM 允许无点击监听的选字包装单独启用点击标志。
    private static int reported; // 按诊断类别限次，不记录对话数据。
    private final ArrayList<Part> parts = new ArrayList<>(); // 独立撤销被移除、隐藏或移入原文卡的旧节点。
    private WeakReference<LinearLayout> root; // 弱持有本次核实的外框，不跨行重新查找。
    private WeakReference<View> row; // 仅在换卡时用原行根验证消息仍属该外框。
    private MediaStyle.Preview preview; // 内卡和内容层可以独立换新，外框的监听不随旧卡一起结束。
    private ViewTreeObserver observer; // 仅保留挂窗期间实际登记的观察器。
    private Drawable frame; // 只有本次安装的底图仍在才允许调整对比度。
    private int color; // 缓存当前绑定的气泡填色，不从宿主提取文字。
    private int budget; // 每次遍历限制节点总数，防止异常布局放大开销。
    private boolean busy; // 避免宿主属性回调造成同轮重入。

    static int start(int gravity) { // 把父容器、子项和文字自身统一为相对起始对齐。
        if (gravity == -1) return Gravity.START; // 未指定的子项不能直接按位运算，否则会带入全部垂直标志。
        return (gravity & ~Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) | Gravity.START; // 去掉居中、结束或绝对左右位，保留原纵向重力和裁剪规则。
    }

    static boolean bodyType(String type) { // 仅认混排正文族；无来源信息的系统 TextView 可能是标题或操作。
        return "com.tencent.qqnt.aio.widget.SelectableTextView".equals(type) // TIM 普通可选正文沿用公开文字接口。
                || "com.tencent.qqnt.aio.widget.AIOMsgTextView".equals(type) // 仅在卡片外的正文位置接受此类型。
                || "com.tencent.qqnt.aio.widget.SelectableFasterTextView".equals(type) // 快速选择控件可能并不继承系统 TextView。
                || "com.tencent.qqnt.aio.widget.AIOMsgFasterTextView".equals(type); // 高性能文字也必须处理自身重力。
    }

    static boolean wrapper(String type, boolean vertical, int children, boolean interactive) { // 只穿过普通布局和已验证的选择容器。
        if (interactive || children < 1 || children > 24) return false; // 操作区、空壳和异常大容器不作为文字包装。
        if ("android.widget.LinearLayout".equals(type) || SELECTOR.equals(type)) return vertical || children == 1; // 多项横排可能含按钮，不挪动整排。
        return children == 1 && ("android.widget.FrameLayout".equals(type) || "android.widget.RelativeLayout".equals(type)); // 不改带覆盖图或并列操作的容器。
    }

    static boolean action(String type, boolean clickable, boolean longClick, boolean listener) { // 区分选择手势容器和真正可以操作的包装。
        return longClick || listener || (clickable && !SELECTOR.equals(type)); // 只豁免已知选择容器的单独点击标志，不接管独立按钮。
    }

    static boolean trim(boolean text, int id, boolean reserved, int leading, int writes) { // 只在卡后正文或其独占包装内判断是否重复计算了起始留白。
        if (reserved || leading <= 0 || !correct(leading, 0, writes)) return false; // 图形占位、无缩进及持续被宿主接管的内距不改。
        return !text || id == MediaStyle.REPLY_TEXT_ID || id == View.NO_ID; // 正文须为已知混排槽或无编号的已核实文字，其他具名部件保留自身内距。
    }

    static final class Edge { // 记录一层真实布局的横向差额，重测后不能再叠加旧帧偏移。
        private int origin, applied, span; // 保存移动前左界、移动后左界和原宽，零宽表示没有可归还的位置。

        int pin(int width, int padLeft, int padRight, int left, int right, boolean rtl) { // 均为同一直接父项的局部坐标，不重复扣除外层气泡内距。
            if (left != applied || right - left != span) span = 0; // 宿主重新摆放或改宽后，旧坐标不再属于本轮。
            if (left < 0 || right <= left || right > width || padLeft < 0 || padRight < 0) return 0; // 未布局、越界或异常内距不能作为安全起点。
            int size = right - left; // 只移动整个控件，不重新测量或缩窄正文。
            if ((long) padLeft + size + padRight > width) return 0; // 必须能完整容纳文字及父项两端留白，避免挤出尾尖。
            int target = rtl ? width - padRight - size : padLeft; // 普通中文回复靠左，反向布局仍从逻辑起点排版。
            if (rtl ? target <= left : target >= left) return 0; // 只消除多余缩进；已贴边或稳定帧不触发绘制。
            if (span == 0) origin = left; // 同一位置连续修正仍归还到最初的宿主坐标。
            span = size; // 后续撤回前核对宿主是否改变了宽度。
            applied = target; // 先登记预计写入位置，写入失效时仍需按实际坐标核对。
            return target - left; // 返回本帧剩下的差值，而非从上轮累计的总位移。
        }

        int undo(int left, int right) { // 调用方已核对原实例和父级，仍需保护后来的宿主重排。
            int delta = span > 0 && left == applied && right - left == span ? origin - left : 0; // 只撤销完整命中最后一笔实测边界的位置。
            span = 0; // 无论是否命中，旧记录都只能消费一次。
            return delta; // 零值不再触发控件失效。
        }
    }

    static boolean correct(int before, int desired, int writes) { // 首次纠正后允许宿主再回写一次，避免双方每帧互相请求重排。
        return before != desired && writes < 2; // 相同值不消耗机会，第二次纠正后由持续动态布局接管。
    }

    void apply(View outer, MediaStyle.Preview current, Drawable installed, int fill) { // 以同一外框和可交接的内卡快照为准。
        if (!(outer instanceof LinearLayout parent) || !MediaStyle.sameReply(parent, current.card(), current.content())) return; // 首次也必须核实完整预览。
        View owner = parent; // 仅沿这次绑定的外框父链确认行根。
        while (owner != null && !RowDecor.owns(owner, parent)) owner = owner.getParent() instanceof View ancestor ? ancestor : null; // 不从相邻行或同号卡片推断归属。
        row = new WeakReference<>(owner); // 没有原行凭据时不允许接管后来的替代卡。
        root = new WeakReference<>(parent); // 固定本轮外框，不跨行重找。
        preview = current; // 与样式层共用唯一的原文边界，避免清理过期对象。
        frame = installed; // 空值代表动态背景，不强制前景。
        color = fill; // 晚挂节点与首批节点使用相同气泡色。
        parent.addOnAttachStateChangeListener(this); // 预绑定时尚未入窗，不能在临时观察器上登记。
        if (parent.isAttachedToWindow()) observe(parent); // 已在屏幕的重绑也要复查之后的布局。
        refresh(parent, false); // 绑定阶段只设置排版属性，不使用上一条消息留下的布局坐标。
    }

    private void observe(View view) { // 每个引用只在当前窗口登记一次。
        if (observer != null || root == null || root.get() != view) return; // 解绑后的挂接回调不能重新安装旧监听。
        observer = view.getViewTreeObserver(); // 记录原观察器以便离窗精确解除。
        observer.addOnPreDrawListener(this); // 捕获不改变外框尺寸的子项替换和重力回写。
    }

    private void unobserve() { // 断开旧窗口，重入时允许重新登记。
        ViewTreeObserver old = observer; // 不按当前窗口误删其他观察者。
        observer = null; // 先令滞后的预绘制通知失效。
        if (old != null && old.isAlive()) old.removeOnPreDrawListener(this); // 已销毁的窗口不再接收事件。
    }

    @Override // 首次挂窗及未重绑重入都复核当前层级。
    public void onViewAttachedToWindow(View view) { // 不通过延时任务捕获旧行。
        try { // 宿主观察器异常时撤销正文接管。
            observe(view); // 实际写入等所有子项完成挂接再做。
        } catch (RuntimeException | LinkageError failure) { // 不让失效窗口影响原生挂接。
            run(); // 解除本轮监听和已写属性。
        }
    }

    @Override // 列表暂时离窗不等于永久销毁，保留外框挂接通知。
    public void onViewDetachedFromWindow(View view) { // 离屏期间不再接收绘制通知。
        unobserve(); // 旧窗口不保留本次回调。
        release(); // 离窗先归还快照，重入时以最新布局为准。
    }

    @Override // 每次只核实已有帧，绝不取消宿主绘制或主动发起下一帧。
    public boolean onPreDraw() { // 处理迟到节点、同尺寸重绑和宿主的一次回写。
        LinearLayout parent = root == null ? null : root.get(); // 旧通知不能定位下一次绑定。
        if (parent == null) unobserve(); // 外框已释放，及时移除窗口引用。
        else if (observer != null && parent.isAttachedToWindow()) refresh(parent, true); // 宿主已布局后再校正真实边界，不把重力写入当成靠左成功。
        return true; // 不阻断原生绘制。
    }

    enum Pass { HOLD, GAP, SWAP, SCAN } // 分别表示手势冻结或身份待核、等待新卡、交接内卡和常规排版。

    static Pass pass(boolean held, boolean same, boolean ready, boolean live) { // 稳定和重建路径共用判定，冻结必须先于失效清理。
        if (held) return Pass.HOLD; // 手势中的正文不能因未参与遍历被误判为移除。
        if (same) return Pass.SCAN; // 原边界仍完整，不重复设置卡片属性。
        if (!ready) return Pass.GAP; // 暂时没有内卡不能永久取消外框监听。
        return live ? Pass.SWAP : Pass.HOLD; // 仅原消息归属核验通过才接管新预览。
    }

    static boolean gesture(boolean pressed, boolean selected, boolean activated, boolean range) { // 文字选区与控件的选中状态并不等价。
        return pressed || selected || activated || range; // 任一交互信号均需冻结原有位置。
    }

    private static boolean interacting(View view) { // 只查询控件状态和是否存在选区，不访问文字或选区内容。
        return gesture(view.isPressed(), view.isSelected(), view.isActivated(), view instanceof TextView text && text.hasSelection()); // 兼容普通正文选区和快速控件的状态标志。
    }

    private boolean holding(LinearLayout parent) { // 在改写、遍历与未见清理之前保护整条已接管链。
        for (int i = 0; i < parts.size(); i++) { // 仅看本轮已经调整过的正文及独占包装，不额外遍历预览。
            View item = parts.get(i).owner.get(); // 已移除的旧子项不能冻结新消息。
            if (item != null && item.getVisibility() == View.VISIBLE && interacting(item) && ChatRows.contains(parent, item)) return true; // 子项单独按下或选中时，祖先也不撤回已有位移。
        }
        return false; // 交互结束后沿用原快照复核，不重新消耗已完成的写入次数。
    }

    private void refresh(LinearLayout parent, boolean laidOut) { // 将首次绑定与真实预绘制区分开，不读取消息内容。
        if (busy || root == null) return; // 释放和重复进入均不得再写。
        busy = true; // 当前扫描独占本次快照列表。
        try { // 兼容性失败时只结束引用正文适配。
            MediaStyle.Preview current = preview; // 仅在本轮同步检查中持有原预览控制器。
            if (current == null || !MediaStyle.allowReply(parent)) return; // 外框交互时不变更内层状态。
            View card = current.card(); // 沿用已安装的卡片，不在正常帧重新遍历原文。
            View content = current.content(); // 内容层可能独立重建，不能只看内卡编号。
            boolean same = MediaStyle.sameReply(parent, card, content); // 同时检查旧卡和内容层是否仍是直属子项。
            if (!same) { // 只在边界失效时查找本外框内唯一的新预览。
                card = MediaStyle.findCard(parent); // 不在整行或其他引用内寻找同号替身。
                content = MediaStyle.replyContent(card); // 新卡还没装入内容时得到空值。
            }
            boolean held = (card != null && !MediaStyle.allowReply(card)) || holding(parent); // 任一已接管正文处于手势中时，整个正文路径保持原位。
            boolean ready = card != null && content != null; // 换卡空档不允许把其他子项解释为回复。
            View owner = row.get(); // 只接受初次实际绑定的那一行。
            boolean live = !held && !same && ready && owner != null && ChatRows.live(owner, parent); // 仅准备换卡时反查消息，稳定帧不触发宿主反射。
            if (root == null || root.get() != parent || preview != current) return; // 原生查询期间若发生重绑，旧轮立即退出。
            Pass next = pass(held, same, ready, live); // 在写属性和清理未见节点之前决定本轮是否允许继续。
            if (next == Pass.HOLD) return; // 不碰任何已保存的偏移、重力、颜色或独占包装，松手后自然复核。
            if (next == Pass.GAP) { // 旧卡解挂而新边界未就绪时，只归还失效的内部快照。
                release(); // 不让已移入其他模板的正文保留旧行布局。
                current.run(); // 撤下旧卡装饰，但保留外框的挂接和预绘制监听。
                return; // 只等待下一次真实绘制，不发起轮询或额外重排。
            }
            if (next == Pass.SWAP) { // 同一消息原位换卡，继续沿用同一正文快照和写入限额。
                if (!MediaStyle.sameReply(parent, card, content)) return; // 宿主查询期间边界再次改变则等下帧。
                current.bind(card, content); // 按实际变更的层级交接竖标和内距，不重建外框和时间。
                if (preview != current || !MediaStyle.sameReply(parent, card, content)) return; // 防止换肤回调期间复用后继续写旧布局。
                note(512, "引用预览已在原消息内更新，继续按新边界检查回复正文。"); // 仅在真实换卡后限次提示。
            }
            int index = parent.indexOfChild(card); // 每轮重新计算边界，允许宿主插入前置节点。
            if (index < 0 || parent.getOrientation() != LinearLayout.VERTICAL || card.getVisibility() != View.VISIBLE) { // 缺失边界、水平模板或原文隐藏时不能认定卡下正文。
                release(); // 归还已不符合条件的旧节点。
                return; // 待后续真实布局再查。
            }
            int fill = frame != null && parent.getBackground() == frame ? color : 0; // 后续动态换底时撤销原先补上的前景。
            budget = 64; // 一张引用最多探测六十四个卡后节点。
            for (int i = index + 1; i < parent.getChildCount() && budget > 0; i++) { // 从内卡下一项开始，原文、标题、缩略图所在子树不可达。
                visit(parent.getChildAt(i), 0, fill); // 逐段校正可确认的正文，图片或其他项保持宿主位置。
            }
            for (int i = parts.size() - 1; i >= 0; i--) { // 逆序清理本轮消失或已移到边界前的节点。
                Part part = parts.get(i); // 仅查询本轮已接管的实例。
                if (!part.seen) parts.remove(i).restore(); // 及时清除隐藏或退出当前路径的节点，不留到下一行。
                else { // 从独占外层向内逐级复核，不整体移动含有图片的混排区。
                    if (laidOut) part.settle(); // 只在真实预绘制读取本层的最终父子位置。
                    part.seen = false; // 下一轮重新以可见路径认领。
                }
            }
            if (parts.isEmpty()) note(2, "引用卡后暂无可确认的正文，保留原样并等待实际挂接。"); // 没有正文时不调整共享外框。
            else note(1, "已核对引用卡后正文的位置和文字起点，未调整原文卡所在的共享布局。"); // 不把设置成功当作视觉验收。
        } catch (RuntimeException | LinkageError failure) { // 避免异步控件异常传入宿主绘制链。
            note(32, "引用正文复核已停止：" + failure.getClass().getSimpleName()); // 不输出宿主异常内容。
            run(); // 撤销半成品及相关监听。
        } finally { // 失败也不能留下重入标志。
            busy = false; // 允许下次有效复核。
        }
    }

    private boolean visit(View view, int depth, int fill) { // 仅整条分支都是正文时才允许挪动该层包装。
        if (budget-- <= 0 || depth > 4 || view == null || view.getVisibility() != View.VISIBLE) return false; // 不扫描深层组件或占位。
        if (!view.isEnabled() || interacting(view)) return false; // 未接管的新控件若正在操作，等下一轮真实绘制再接入。
        String type = view.getClass().getName(); // 只看实际类型，不推测文本用途。
        boolean text = bodyType(type); // 只有明确的消息文字控件可以修改文字属性。
        if (!text) { // 未命中文字时仅沿白名单布局向内探测。
            if (!(view instanceof ViewGroup group)) return false; // 普通标签、图像、按钮一律跳过。
            boolean vertical = group instanceof LinearLayout linear && linear.getOrientation() == LinearLayout.VERTICAL; // 横排只有单个子项才允许通过。
            int count = group.getChildCount(); // 固定本次有界检查的子项数。
            boolean interactive = action(type, group.isClickable(), group.isLongClickable(), group.hasOnClickListeners()); // 选字包装的点击标记不能挡住其内部正文。
            if (!wrapper(type, vertical, count, interactive)) return false; // 有独立操作或可能重叠的包装仍不穿透。
            boolean pure = true; // 包装移动需要所有子项均有正文证据。
            for (int i = 0; i < count; i++) { // 允许多个纵向正文段，不因图片跳过后续独立文字。
                if (!visit(group.getChildAt(i), depth + 1, fill)) pure = false; // 混合包装只处理明确的子项，整块保持原位。
            }
            if (!pure) return false; // 不连带挪动未知文字或缩略图。
        }
        Part part = null; // 每个实例独立记忆已写属性和迟到纠正次数。
        for (int i = 0; i < parts.size(); i++) { // 仅在本次引用的少量快照内核对对象身份。
            if (parts.get(i).owner.get() == view) { // 相同编号的新正文不能继承旧快照。
                if (parts.get(i).container.get() == view.getParent()) part = parts.get(i); // 原父项不变时沿用本层快照。
                else parts.remove(i).restore(); // 同一实例跨层移动后先交还旧属性，绝不向新父项套用旧坐标。
                break; // 单一实例只会有一项快照。
            }
        }
        if (part == null) { // 首次命中或宿主晚挂了新段。
            part = new Part(view); // 仅捕获当前节点，不存储消息对象。
            parts.add(part); // 属性写入前先登记，失败也能撤回。
        }
        part.seen = true; // 本轮仍属于卡后回复。
        part.align(view, text, fill); // 分离父级布局、文字自身和可选颜色的处理。
        return true; // 向上层报告该分支只含正文。
    }

    private static final class Part { // 一个节点的清理、写入限额与其他节点相互独立。
        final WeakReference<View> owner; // 只向原实例归还属性。
        final WeakReference<ViewParent> container; // 不保活包装层，撤销已测偏移时核对坐标系归属。
        final Edge edge = new Edge(); // 每层单独记录已写位置，防止内外包装共用同一差值。
        final ArrayDeque<Runnable> undo = new ArrayDeque<>(); // 先保存恢复动作，再执行可能失败的属性修改。
        boolean seen; // 只标记这一轮是否仍在允许的卡后路径。
        int insets; // 将宿主迟到的文字内距与其他对齐属性分开限次。
        int positions; // 布局参数和文字重力各自允许一次迟到纠正。
        int alignments; // 文字对齐方式有独立的回写计数。
        int gravities; // 纵向变化或宿主持续控制时不反复覆盖。
        Method read; // 每个快速文字实例只解析一次公开重力读取方法。
        Method write; // 与读取方法成对保存，不建立全局反射缓存。
        Runnable palette; // 单独归还已更换外底后的前景色。
        boolean colored; // 不在每次绘制中重建颜色表。

        Part(View view) { // 这里只登记所有权，不触碰宿主属性。
            owner = new WeakReference<>(view); // 已回收的控件无需恢复。
            container = new WeakReference<>(view.getParent()); // 锚定本轮坐标所属的直接父级。
        }

        void align(View view, boolean text, int fill) { // 每层只改自身位置，绝不改原文卡共享父层的重力。
            compact(view, text); // TIM 在混排文字上另写了气泡内距，单改重力仍会使短回复看起来居中。
            position(view); // 覆盖父级居中造成的整块偏移，包括继承的 layout_gravity。
            if (text) { // 文字内部还可能单独居中。
                int alignment = view.getTextAlignment(); // 保留原有方向策略供撤销。
                if (correct(alignment, View.TEXT_ALIGNMENT_VIEW_START, alignments)) { // 同尺寸晚回写不能只靠布局变化监听捕获。
                    alignments++; // 在写入前计数，防止反复引发排版。
                    undo.push(() -> { // 仅在当前属性仍属于本次写入时归还。
                        View item = owner.get(); // 不按列表位置查找文字。
                        if (item != null && item.getTextAlignment() == View.TEXT_ALIGNMENT_VIEW_START) item.setTextAlignment(alignment); // 保留后续不同的宿主值。
                    });
                    view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); // 以视图起始侧作为每一行的起点。
                }
                if (fill == 0) uncolor(); // 动态背景恢复时不残留旧底对应的对比色。
                else if (!colored && (!(view instanceof TextView label) || FileStyle.neutral(label.getCurrentTextColor()))) { // 保留有语义的彩色标签。
                    palette = HostPalette.recolor(view, fill); // 只给已核实的正文调色。
                    colored = true; // 正文未变时不重复创建快照。
                }
            }
            if (gravities >= 2 || view instanceof FrameLayout) return; // 框架包装由子项参数控制，不调用不存在的重力方法。
            try { // 普通文字、专属包装及快速文字分别走已确认的接口。
                int before = gravity(view); // 获取当前真实重力，不改变文字方向。
                int next = start(before); // 只替换水平位，保留垂直位置。
                if (next == before) return; // 无改动不触发重排。
                gravities++; // 为迟到一次的宿主回写保留独立上限。
                undo.push(() -> { // 逐次归还仍由本轮控制的值。
                    View item = owner.get(); // 只取本次节点。
                    try { // 快速控件接口可能在回收时失效。
                        if (item != null && gravity(item) == next) gravity(item, before); // 不覆盖宿主后续设置的不同值。
                    } catch (ReflectiveOperationException ignored) { // 其他属性仍需继续归还。
                        note(4, "引用快速文字重力已不可恢复，继续归还其余布局。"); // 不记录宿主对象。
                    }
                });
                gravity(view, next); // 纠正文字重力或正文专属布局的内部居中。
            } catch (ReflectiveOperationException | SecurityException ignored) { // 未知快速接口不应影响其他层。
                gravities = 2; // 不在每次绘制重复反射失败。
                note(8, "引用快速文字重力接口不可用，保留父级和文字起始对齐。"); // 说明实际降级原因。
            }
        }

        private void compact(View view, boolean text) { // 外框已留尾尖和圆角所需的起始边距，仅消除卡后重复的第一侧。
            int before = view.getPaddingStart(); // 与文字方向无关，只按视图布局方向取得起始内距。
            if (before <= 0 || insets >= 2) return; // 稳定帧及持续回写不再申请测量。
            boolean relative = view.isPaddingRelative(); // 归还时保持原先使用相对还是物理内距的约定。
            boolean right = view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; // 绝对内距记录当时实际接管的那一边。
            boolean reserved = !text && (view.getBackground() != null || view.getForeground() != null); // 带装饰的包装可能为图形留空。
            if (view instanceof TextView label) reserved = (right ? label.getCompoundPaddingRight() : label.getCompoundPaddingLeft()) != before; // 不移除复合图标原有的防重叠留白。
            if (!trim(text, view.getId(), reserved, before, insets)) return; // 未核实的编号不使用混排皮肤的假设。
            insets++; // 与重力一样只允许一次宿主迟到的内距回写。
            undo.push(() -> { // 只归还本次清掉的一侧，不回滚另一侧或上下边的动态调整。
                View item = owner.get(); // 撤销只针对本次实际接管的控件。
                if (item == null || item.isPaddingRelative() != relative) return; // 宿主已切换内距模式时不覆盖。
                int current = relative ? item.getPaddingStart() : right ? item.getPaddingRight() : item.getPaddingLeft(); // 方向改变后物理内距仍核对原边。
                if (current == 0) pad(item, relative, right, before); // 非零内距表示宿主已有更新，不能用旧值覆盖。
            });
            pad(view, relative, right, 0); // 只由外层气泡提供起始留白，宽高继续由系统测量。
            note(128, "引用回复已去除正文区重复的起始内距，保留原文预览与外框留白。"); // 不记录文字、尺寸或会话身份。
        }

        private static void pad(View view, boolean relative, boolean right, int value) { // 写入和还原均实时保留未接管的三条边。
            if (relative) view.setPaddingRelative(value, view.getPaddingTop(), view.getPaddingEnd(), view.getPaddingBottom()); // 保持相对模式，随以后方向变化自动镜像。
            else view.setPadding(right ? view.getPaddingLeft() : value, view.getPaddingTop(), right ? value : view.getPaddingRight(), view.getPaddingBottom()); // 保留实体边距模式，不引入新的方向规则。
        }

        private void settle() { // 处理相对布局居中规则、特殊参数子类和宿主布局后的残余缩进。
            View view = owner.get(); // 只处理刚在卡后重新核实过的节点。
            if (view == null || !(container.get() instanceof View parent) || view.getParent() != parent) return; // 坐标系已改变时等下一次归属检查。
            if (!view.isLaidOut() || !parent.isLaidOut() || view.getHeight() <= 0 || parent.getScrollX() != 0) return; // 不在预绑定、空壳或水平滚动期间移动内容。
            if (!view.getMatrix().isIdentity() || view.getAnimation() != null || !parent.getMatrix().isIdentity()) return; // 不接管缩放、旋转或正在进行的原生过渡。
            int dx = edge.pin(parent.getWidth(), parent.getPaddingLeft(), parent.getPaddingRight(), view.getLeft(), view.getRight(), parent.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL); // 每层只计算在当前父项内还需消除的缩进。
            if (dx == 0) return; // 正常重力已生效时无需再改动布局坐标。
            view.offsetLeftAndRight(dx); // 同步移动绘制与命中边界，不写平移矩阵，以免时间避让拒绝该子项。
            note(256, "引用回复在布局后仍有横向缩进，已按当前父层的内容起点校正。"); // 仅在确有残余位移时报告。
        }

        private void unpin() { // 清理坐标先于参数归还，防止旧位置带入下一条消息。
            View view = owner.get(); // 不从复用后的视图树中查找同号替代者。
            if (view == null || view.getParent() == null || view.getParent() != container.get()) return; // 已脱离或跨父级时不能回写旧坐标。
            int dx = edge.undo(view.getLeft(), view.getRight()); // 宿主已另行布局时不再叠加反向位移。
            if (dx != 0) view.offsetLeftAndRight(dx); // 保留当前高度及纵向位置。
        }

        private void position(View view) { // 使用各自父容器的布局协议，不擅自改尺寸和外距。
            if (positions >= 2) return; // 宿主持续写布局时让出控制权。
            ViewGroup.LayoutParams params = view.getLayoutParams(); // 每次重新取宿主实际分配的参数对象。
            if (params == null) return; // 尚未挂载时等待真实参数。
            if (params.getClass() == LinearLayout.LayoutParams.class && view.getParent() instanceof LinearLayout parent && parent.getOrientation() == LinearLayout.VERTICAL) { // 横排的子项重力不控制水平位置。
                LinearLayout.LayoutParams original = (LinearLayout.LayoutParams) params; // 只复制系统标准参数，避免丢失宿主子类字段。
                int before = original.gravity; // 保存继承哨兵与原始垂直位。
                int next = start(before); // 对继承居中的子项显式覆盖，不动整张原文卡。
                if (next == before) return; // 已居起始侧则不替换参数。
                LinearLayout.LayoutParams changed = new LinearLayout.LayoutParams(original); // 保留宽高、权重和相对外距。
                changed.gravity = next; // 只改本项横向位置。
                positions++; // 同一节点仅补偿一次迟到的参数回写。
                undo.push(() -> { // 不用旧尺寸覆盖宿主对副本的后续动态调整。
                    View item = owner.get(); // 仅归还仍在使用该副本的实例。
                    if (item != null && item.getLayoutParams() == changed && changed.gravity == next) { // 参数被替换或重力被改写则不回滚。
                        changed.gravity = before; // 只恢复重力，其余字段沿用最新状态。
                        item.requestLayout(); // 让父容器重新读取已恢复的对齐。
                    }
                });
                view.setLayoutParams(changed); // 由宿主进行正常测量和布局。
            } else if (params.getClass() == FrameLayout.LayoutParams.class && view.getParent() instanceof FrameLayout) { // 框架包装不使用线性容器参数。
                FrameLayout.LayoutParams original = (FrameLayout.LayoutParams) params; // 只处理已知框架参数。
                int before = original.gravity; // 保留原有重力和哨兵。
                int next = start(before); // 维持垂直位，水平改为逻辑起点。
                if (next == before) return; // 相同位置不发起多余重排。
                FrameLayout.LayoutParams changed = new FrameLayout.LayoutParams(original); // 保留动态尺寸和外距。
                changed.gravity = next; // 只改变正文所在子项的位置。
                positions++; // 抑制宿主连续重置引发的循环。
                undo.push(() -> { // 只撤销原实例和原副本仍持有的改动。
                    View item = owner.get(); // 不跟随替换后的新控件。
                    if (item != null && item.getLayoutParams() == changed && changed.gravity == next) { // 保留后来的参数或重力变化。
                        changed.gravity = before; // 不恢复旧宽高或边距。
                        item.requestLayout(); // 通知框架按原有位置重排。
                    }
                });
                view.setLayoutParams(changed); // 提交框架参数，不影响其他内容。
            }
        }

        private int gravity(View view) throws ReflectiveOperationException { // 只对已确认的快速消息文字使用公开反射。
            if (view instanceof TextView text) return text.getGravity(); // 标准正文读取自身重力。
            if (view instanceof LinearLayout linear) return linear.getGravity(); // 仅正文独占的线性包装可走这里。
            if (view instanceof RelativeLayout relative) return relative.getGravity(); // 不更改相对布局已有锚点规则。
            if (read == null) { // 首次遇到快速文字时核对方法签名。
                read = view.getClass().getMethod("getGravity"); // 快速控件基类公开无参数读取接口。
                write = view.getClass().getMethod("setGravity", int.class); // 只接受整数参数的设置方法。
                if (read.getReturnType() != int.class || write.getReturnType() != void.class) throw new NoSuchMethodException(); // 不猜测其他版本的非对称接口。
            }
            return (int) read.invoke(view); // 只读排版整数，不获取字符或消息。
        }

        private void gravity(View view, int value) throws ReflectiveOperationException { // 写入与归还共用同一套接口。
            if (view instanceof TextView text) text.setGravity(value); // 仅改变文字重力。
            else if (view instanceof LinearLayout linear) linear.setGravity(value); // 正文包装可消除横排自身居中。
            else if (view instanceof RelativeLayout relative) relative.setGravity(value); // 保留单子项相对布局的约束。
            else write.invoke(view, value); // 使用已核验的快速控件设置方法。
        }

        private void uncolor() { // 单独撤销前景，让动态底色继续由宿主控制。
            Runnable restore = palette; // 原生色表所有权由 HostPalette 校验。
            palette = null; // 先使重复回调失效。
            colored = false; // 新的有效底图恢复后允许重新检查。
            if (restore != null) restore.run(); // 没有实际改色时不写宿主属性。
        }

        void restore() { // 一项失败不能使其他几何属性滞留。
            if (palette != null) undo.push(palette); // 颜色和对齐共用隔离的恢复栈。
            undo.push(this::unpin); // 先撤回预绘制实际移动的边界，单项异常不阻断原有恢复栈。
            while (!undo.isEmpty()) { // 父容器先写后撤，各正文按写入逆序归还。
                try { // 每一项独立处理，避免单个失效控件污染整行。
                    undo.pop().run(); // 先移出栈再执行，回调重入不重复恢复。
                } catch (RuntimeException | LinkageError failure) { // 不打断后续内卡和背景恢复。
                    note(16, "引用正文部分属性恢复失败：" + failure.getClass().getSimpleName()); // 仅报告异常类型。
                }
            }
            owner.clear(); // 已撤销的实例不得再被该快照认领。
        }
    }

    private void release() { // 仅释放本次正文和专属包装，不影响内卡及气泡样式。
        while (!parts.isEmpty()) parts.remove(parts.size() - 1).restore(); // 清空后再次执行没有副作用。
    }

    @Override // 由引用样式统一在复用前调用。
    public void run() { // 即使旧回调已进入窗口派发队列也不得重新接管。
        LinearLayout parent = root == null ? null : root.get(); // 仅在解除监听时临时取出原外框。
        root = null; // 优先切断旧监听的写入资格。
        frame = null; // 释放旧背景，避免带入后续皮肤。
        preview = null; // 解除边界引用，内卡样式仍由绑定端在正文之后归还。
        row = null; // 旧回调不得再确认其他行的预览。
        try { // 监听清理和属性恢复互相隔离。
            unobserve(); // 移除仅属于当前绑定的预绘制监听。
            if (parent != null) parent.removeOnAttachStateChangeListener(this); // 不替换或移除 TIM 自己的监听。
        } catch (RuntimeException | LinkageError failure) { // 旧窗口异常也不能阻断其他样式清理。
            note(64, "引用正文监听已失效，继续归还布局。"); // 不输出行内容。
        } finally { // 只归还仍有所有权的属性。
            release(); // 处理尚未离窗便已复用的行。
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
