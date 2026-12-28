package io.github.lqaqlaaa.tot; // 只校正引用卡下方由 TIM 追加的回复正文，不改变引用标题。

import android.graphics.drawable.Drawable; // 用已安装底图的对象身份保护后来的动态换肤。
import android.view.Gravity; // 将水平方向改为逻辑起点，不强制物理左对齐。
import android.view.View; // 统一处理标准文字和快速文字的对齐属性。
import android.view.ViewGroup; // 只检查引用边界后的有限子树和各层布局参数。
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
    private static int reported; // 按诊断类别限次，不记录对话数据。
    private final ArrayList<Part> parts = new ArrayList<>(); // 独立撤销被移除、隐藏或移入原文卡的旧节点。
    private WeakReference<LinearLayout> root; // 弱持有本次核实的外框，不跨行重新查找。
    private WeakReference<View> boundary; // 用同一张原文卡划分回复范围。
    private WeakReference<View> panel; // 三层结构任一被替换即停止旧绑定。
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
        if ("android.widget.LinearLayout".equals(type) || "com.tencent.qqnt.aio.widget.SelectableLinearLayout".equals(type)) return vertical || children == 1; // 多项横排可能含按钮，不挪动整排。
        return children == 1 && ("android.widget.FrameLayout".equals(type) || "android.widget.RelativeLayout".equals(type)); // 不改带覆盖图或并列操作的容器。
    }

    static boolean correct(int before, int desired, int writes) { // 首次纠正后允许宿主再回写一次，避免双方每帧互相请求重排。
        return before != desired && writes < 2; // 相同值不消耗机会，第二次纠正后由持续动态布局接管。
    }

    void apply(View outer, View card, View content, Drawable installed, int fill) { // 同步处理已存在正文，挂窗后继续接收实际绘制通知。
        if (!(outer instanceof LinearLayout parent) || !MediaStyle.sameReply(parent, card, content)) return; // 身份不符时连监听也不安装。
        root = new WeakReference<>(parent); // 保留当前选择容器身份。
        boundary = new WeakReference<>(card); // 保留直属原文卡身份。
        panel = new WeakReference<>(content); // 保留原卡内已核实的内容层身份。
        frame = installed; // 空值代表动态背景，不强制前景。
        color = fill; // 晚挂节点与首批节点使用相同气泡色。
        parent.addOnAttachStateChangeListener(this); // 预绑定时尚未入窗，不能在临时观察器上登记。
        if (parent.isAttachedToWindow()) observe(parent); // 已在屏幕的重绑也要复查之后的布局。
        refresh(parent); // 已挂正文尽可能在首次测量之前就生效。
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
        else if (observer != null && parent.isAttachedToWindow()) refresh(parent); // 仅处理正在使用的外框。
        return true; // 不阻断原生绘制。
    }

    private void refresh(LinearLayout parent) { // 不读取消息字符串、标签或可访问性内容。
        if (busy || root == null) return; // 释放和重复进入均不得再写。
        busy = true; // 当前扫描独占本次快照列表。
        try { // 兼容性失败时只结束引用正文适配。
            View card = boundary.get(); // 取绑定时的原卡，禁止寻找同号替身。
            if (!MediaStyle.sameReply(parent, card, panel.get())) { // 三层对象和父子关系均须保持。
                run(); // 卡片已替换，旧轮不再尝试。
                return; // 绝不从头遍历整行。
            }
            if (!MediaStyle.allowReply(parent) || !MediaStyle.allowReply(card)) return; // 选择和按压期间不打断交互。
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
                else part.seen = false; // 下一轮重新以可见路径认领。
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
        if (!view.isEnabled() || view.isPressed() || view.isSelected() || view.isActivated()) return false; // 保护交互和选择状态。
        String type = view.getClass().getName(); // 只看实际类型，不推测文本用途。
        boolean text = bodyType(type); // 只有明确的消息文字控件可以修改文字属性。
        if (!text) { // 未命中文字时仅沿白名单布局向内探测。
            if (!(view instanceof ViewGroup group)) return false; // 普通标签、图像、按钮一律跳过。
            boolean vertical = group instanceof LinearLayout linear && linear.getOrientation() == LinearLayout.VERTICAL; // 横排只有单个子项才允许通过。
            int count = group.getChildCount(); // 固定本次有界检查的子项数。
            if (!wrapper(type, vertical, count, group.isClickable() || group.isLongClickable() || group.hasOnClickListeners())) return false; // 不穿透具有操作语义的包装。
            boolean pure = true; // 包装移动需要所有子项均有正文证据。
            for (int i = 0; i < count; i++) { // 允许多个纵向正文段，不因图片跳过后续独立文字。
                if (!visit(group.getChildAt(i), depth + 1, fill)) pure = false; // 混合包装只处理明确的子项，整块保持原位。
            }
            if (!pure) return false; // 不连带挪动未知文字或缩略图。
        }
        Part part = null; // 每个实例独立记忆已写属性和迟到纠正次数。
        for (int i = 0; i < parts.size(); i++) { // 仅在本次引用的少量快照内核对对象身份。
            if (parts.get(i).owner.get() == view) { // 相同编号的新正文不能继承旧快照。
                part = parts.get(i); // 复用原快照，避免每帧叠加清理项。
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
        final ArrayDeque<Runnable> undo = new ArrayDeque<>(); // 先保存恢复动作，再执行可能失败的属性修改。
        boolean seen; // 只标记这一轮是否仍在允许的卡后路径。
        int positions; // 布局参数和文字重力各自允许一次迟到纠正。
        int alignments; // 文字对齐方式有独立的回写计数。
        int gravities; // 纵向变化或宿主持续控制时不反复覆盖。
        Method read; // 每个快速文字实例只解析一次公开重力读取方法。
        Method write; // 与读取方法成对保存，不建立全局反射缓存。
        Runnable palette; // 单独归还已更换外底后的前景色。
        boolean colored; // 不在每次绘制中重建颜色表。

        Part(View view) { // 这里只登记所有权，不触碰宿主属性。
            owner = new WeakReference<>(view); // 已回收的控件无需恢复。
        }

        void align(View view, boolean text, int fill) { // 每层只改自身位置，绝不改原文卡共享父层的重力。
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
