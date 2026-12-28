package io.github.lqaqlaaa.tot; // 仅在本版 TIM 的气泡行组件中协调附加布局。

import android.os.Bundle; // 精确匹配行绑定的可空扩展参数，不读取其内容。
import android.os.Looper; // 确认回调位于允许操作控件的主线程。
import android.view.View; // 只在宿主已有行根和实际内容控件间建立关系。
import android.view.ViewGroup; // 验证本行气泡槽是否为模板直属控件，不遍历卡片内部。
import android.view.ViewTreeObserver; // 在布局完成而首次画面尚未提交时核对迟到的媒体主体。
import java.lang.ref.WeakReference; // 局部换肤的反向索引不能保活聊天页。
import java.lang.reflect.Method; // 只解析当前适配版本已核实的界面方法。
import java.util.List; // 仅用于匹配绑定参数类型，不遍历消息载荷。
import java.util.WeakHashMap; // 以弱行根关联本次宿主视图持有者。
import de.robv.android.xposed.XC_MethodHook; // 在原生布局前撤销旧装饰，在成功返回后重新测量。
import de.robv.android.xposed.XposedBridge; // 只注册精确的整行入口，不拦截通用 View 方法。

final class ChatRows extends XC_MethodHook { // 不改宿主的绑定参数、返回值或异常状态。
    private static final String BASE = "com.tencent.mobileqq.aio.msglist.holder."; // 限定 4050 版的持有者命名空间。
    private static final int TEMPLATE_LAYOUT = 0x7f09406e; // 与 4050 版头像和昵称共用的外层行模板一致。
    private static volatile ChatRows installed; // 供普通文字的单独换肤回调查找已就绪的适配器。
    private final WeakHashMap<View, Ticket> holders = new WeakHashMap<>(); // 不缓存消息项，弱引用只用于确认现有行的归属。
    private final WeakHashMap<View, WeakReference<Object>> items = new WeakHashMap<>(); // 仅以弱引用核对本次绑定的对象身份，持有者提前换项也不能沿用旧昵称。
    private final PendingBindings<View, TextBinding> pendingText = new PendingBindings<>(); // 以行和本轮票据交接尚未挂入的正文，避免旧回调取走新候选。
    private final WeakHashMap<View, WeakReference<View>> confirmed = new WeakHashMap<>(); // 仅为同轮换肤保留已确认昵称控件的弱引用，不保存名字或行数据。
    private final WeakHashMap<View, WeakReference<Retry>> retriesByRow = new WeakHashMap<>(); // 一行只保留一个候查的弱句柄，不让索引保活窗口。
    private final Method root, current, component; // 分别取得行根、当次已绑定项和内容组件。
    private final Method self, group; // 保留 TIM 的方向和分组判断，不重建发送者关系。
    private final Object styles; // 宿主共享的分组工具，不持有本次消息项。
    private Method record, timestamp, chatType; // 可选时钟和群聊类型不可用时仍保留基础外观。
    private Frame top; // 主线程同步绑定的嵌套栈，每次返回立即弹出。
    private int reported; // 只记录每类路径的首次结果，不打印身份或时刻。

    private static final class Frame { // 仅在一次同步的整行绑定期间保留视图关系。
        final View root; // 本次真正的宿主行根。
        final Frame previous; // 嵌套绑定返回后恢复外层收集目标。
        WeakReference<Object> expected; // 仅同步回调期间按引用匹配，不强持有或复制消息数据。
        WeakReference<View> sameName; // 仅在同持有者、同一消息的局部重绑中延续已证实的控件身份。
        boolean initialName; // 只有原持有者成功报告空项、无旧行登记且为接收侧，才允许补认首次昵称。
        SenderHeader.Probe probe; // 重绑时只采信原生本轮改写或同步填入。
        TextBinding text; // 仅接收本次普通文字回调交付的排版快照。

        Frame(View root, Frame previous, Object item) { // 不持有原始参数数组或强消息引用。
            expected = new WeakReference<>(item); // 只在同一次同步调用中核对文字回调来源。
            this.root = root; // 后续通过祖先链核对归属。
            this.previous = previous; // 同屏相邻行不会共享同一槽位。
        }
    }

    private ChatRows(ClassLoader loader, Class<?> holder, Class<?> factory, Class<?> style) throws Exception { // 启动时一次解析，不在每条消息上重复查方法。
        Class<?> item = loader.loadClass("com.tencent.mobileqq.aio.msg.AIOMsgItem"); // 限制方向和分组查询的对象类型。
        root = holder.getMethod("f2"); // 获取现成 View，不创建新的行或槽位。
        current = holder.getMethod("e2"); // 读取宿主本次绑定项，只作对象一致性核对和界面查询。
        component = holder.getMethod("c2"); // 从当前模板取内容组件而非头像或昵称组件。
        self = item.getMethod("isSelf"); // 仅用于决定气泡方向。
        group = factory.getMethod("b", item); // 复用气泡工厂的同一分组结果。
        styles = factory.getField("c").get(null); // 使用宿主已有的分组工具实例。
        if (root.getReturnType() != View.class || current.getReturnType() != item || self.getReturnType() != boolean.class) throw new NoSuchMethodException(); // 拒绝不兼容的返回契约。
        if (group.getReturnType() != style || !factory.isInstance(styles)) throw new NoSuchMethodException(); // 不依据同名方法猜测分组。
        try { // 时钟或昵称类型缺失不得阻断原有气泡和媒体。
            record = item.getMethod("getMsgRecord"); // 仅在已确认支持的可见消息类型上临时取显示元数据。
            Class<?> type = record.getReturnType(); // 从公开签名取得类型，不扫描消息字段。
            timestamp = type.getMethod("getMsgTime"); // 4050 原生时间组件使用纪元秒。
            chatType = type.getMethod("getChatType"); // 仅用来区分普通群聊，不读群号或个人标识。
        } catch (ReflectiveOperationException | LinkageError ignored) { // 已找到的可选方法仍然独立可用。
            once(1, "时钟或群昵称接口不全，保留对应的原生显示。"); // 标明缺口而不输出业务对象。
        }
    }

    static void install(ClassLoader loader, Class<?> factory, Class<?> style) throws Exception { // 只由开关和版本检查通过的主进程调用。
        Class<?> holder = loader.loadClass(BASE + "AIOBubbleMsgItemVB"); // 不影响系统通知、设置或其他列表项。
        Class<?> data = loader.loadClass("com.tencent.aio.data.a.a"); // 第二形参是消息项的上层契约，不能用具体实现替代。
        Method bind = holder.getDeclaredMethod("Y1", int.class, data, List.class, Bundle.class); // 此入口在处理子组件后还会完成行布局。
        if (bind.getReturnType() != void.class) throw new NoSuchMethodException(); // 绑定契约不一致时不注册。
        ChatRows adapter = new ChatRows(loader, holder, factory, style); // 方法全部核验后才注册单一行回调。
        if (XposedBridge.hookMethod(bind, adapter) == null) throw new IllegalStateException(); // 没有注册回执不能宣称安装完成。
        installed = adapter; // 允许独立换肤回调查到同一个弱索引。
        AvatarDelivery.install(loader); // 可选的长组头像观察独立降级，不改变本来的整行样式开关。
        TotEntry.log("聊天行绑定已就绪，等待文字、引用、媒体或表情控件。"); // 区分注册成功与实际布局完成。
    }

    static WeakReference<Object> avatarTicket(Object item) throws Exception { // 只将当前接收行的弱身份票据交给原生头像观察器。
        ChatRows adapter = installed; // 只向已完成安装的主进程开放。
        Frame frame = adapter == null ? null : adapter.top; // 仅在同步整行栈中接受头像填充，防止跨行异步回填。
        if (frame == null || item == null || frame.expected.get() != item) return null; // 拒绝嵌套行及已失效的消息项。
        if ((boolean) adapter.self.invoke(item)) return null; // 发送侧不需要额外的连续头像。
        return frame.expected; // 不把消息对象或发送者身份保存在头像索引里。
    }

    static boolean avatarOwner(View row, View target, WeakReference<Object> ticket) { // 预绘制及触摸时再次核对头像的行根归属。
        ChatRows adapter = installed; // 只允许现行入口确认，旧实例不能代替它作答。
        if (adapter == null || ticket == null || !live(row, target)) return false; // 核对主线程、持有者、实时项目及装饰归属。
        WeakReference<Object> current = adapter.items.get(row); // 反射完成后再取票据，排除中途换绑。
        return current != null && AvatarProof.owns(ticket.get(), current.get(), ticket, current); // 要求同一消息实例且同一连续绑定链。
    }

    static boolean contains(View root, View child) { // 不依赖控件已上屏或约定嵌套深度。
        while (child != null) { // 只沿父链向上，不扫描消息子树。
            if (child == root) return true; // 核实控件实际属于当前行。
            child = child.getParent() instanceof View parent ? parent : null; // 越过窗口边界就停止。
        }
        return false; // 拒绝上次绑定残留或其他行的控件。
    }

    @Override // 在原生组件复用现有控件之前撤销本模块上次写入。
    protected void beforeHookedMethod(MethodHookParam param) { // 建立本行独立候选槽并清除旧装饰。
        if (Looper.myLooper() != Looper.getMainLooper()) return; // 后台测量不参与界面变更。
        Frame frame = null; // 只有初始查询成功时才允许用宿主空项判断首次绑定。
        View view = null; // 首次回调可以尚未创建行根。
        try { // 保护宿主模板未初始化的边界。
            view = (View) root.invoke(param.thisObject); // 即便返回空，也要区分真正的空根与查询异常。
            frame = new Frame(view, top, param.args[1]); // 保存宿主确实返回的行根。
            if (param.args[1] != null && (view == null || (!holders.containsKey(view) && !items.containsKey(view)))) { // 任何旧行登记都禁止认领非空现值。
                frame.initialName = !(boolean) self.invoke(param.args[1]) && current.invoke(param.thisObject) == null; // 查询失败不会落入首次路径。
            }
        } catch (Exception | LinkageError error) { // 单行查询失败不阻断宿主绑定。
            problem(error); // 首次记录错误类别。
        }
        if (frame == null) frame = new Frame(view, top, param.args[1]); // 前置查询异常仍与后置成对，但不认领未知旧昵称。
        top = frame; // 内层行拥有独立的候选位置。
        if (view == null) return; // 未创建行根不触碰任何控件。
        try { // 同一消息的局部载荷可能不再次调用正文的绑定函数。
            TextBinding old = RowDecor.previous(view); // 仅保留已登记的文字控件，不缓存消息。
            WeakReference<Object> prior = holders.get(view); // 核实旧行根绑定的真实持有者。
            TextBinding waiting = prior == null ? null : pendingText.take(view, prior); // 先收回上一轮候选，换项时下方身份核对会直接丢弃它。
            WeakReference<Object> previous = items.get(view); // 同一持有者可能先切换当前项，再执行整行回调。
            if (prior != null && prior.get() == param.thisObject && param.args[1] != null && previous != null && previous.get() == param.args[1] && current.invoke(param.thisObject) == param.args[1]) { // 仅局部更新可延续原有控件信号。
                frame.text = old != null ? old : waiting; // 相同持有者和消息才可交接，已经挂入的正文优先。
                frame.expected = previous; // 仅精确同项更新可延续现图凭证，补查仍用全新的持有者票据。
                frame.sameName = confirmed.get(view); // 保留弱控件身份，不保存名称，换人时不走此分支。
            }
        } catch (Exception | LinkageError error) { // 未初始化的消息项不能参与局部复用。
            problem(error); // 后续仍清理旧装饰。
        }
        try { // 先还原时钟、昵称与头像，再由文字组件恢复原始内距。
            cancelRetry(view); // 已取回同项待挂正文后撤销旧轮任务，避免重绑时残留挂窗监听。
            confirmed.remove(view); // 任何整行重绑都使上次同步填充信号失效，防止下一行复用旧昵称。
            Ticket expired = holders.remove(view); // 先使旧票无效，随后再撤销对应的事件监听。
            if (expired != null) expired.remove(view); // 只清上次持有者，不能让旧行在图片关闭后复活。
            items.remove(view); // 宿主抛错或中止当前绑定时不保留旧身份。
            RowDecor.clear(view); // 洗掉旧头像与时间，并在检查本次昵称前还原原生槽位。
            if (param.args[1] != null && !(boolean) self.invoke(param.args[1])) frame.probe = SenderHeader.begin(view); // 仅在接收行同步观察主昵称是否重新填充。
        } catch (Exception | LinkageError error) { // 缺少昵称信号也不得影响 TIM 的行绑定。
            problem(error); // 不记录异常消息或堆栈中的数据。
        }
    }

    @Override // 让宿主完成子组件绑定和模板调整之后再选择具体目标。
    protected void afterHookedMethod(MethodHookParam param) { // 释放候选槽并校验宿主最终绑定。
        if (Looper.myLooper() != Looper.getMainLooper() || top == null) return; // 与前置阶段保持同一线程边界。
        Frame frame = top; // 保存即将处理的本次排版信息。
        top = frame.previous; // 先弹栈，异常和提前返回也不能保留旧帧。
        View fresh = null; // 只有本行确认更新的主昵称控件才可能解除隐藏，不回收上一行的名称。
        try { // 必须在所有提前返回前结束本轮同步观察。
            if (frame.probe != null) fresh = frame.probe.finish(); // 先释放临时监听，再核对行对象，原生异常也会走这里。
        } catch (RuntimeException | LinkageError error) { // 昵称异常与媒体、时间分开处理。
            problem(error); // 不记录控件或文字值。
        }
        if (param.hasThrowable() || param.args[1] == null) return; // 宿主绑定失败的行不得安装装饰。
        try { // 仅在根控件与参数对象均未被另一层重绑替换时装饰。
            View row = (View) root.invoke(param.thisObject); // 首次进入时行根可能在原生绑定内部才创建，返回后再取一次。
            if (row == null || (frame.root != null && row != frame.root) || current.invoke(param.thisObject) != param.args[1]) return; // 已换行或换项不允许沿用该次快照。
            if (frame.root == null) { // 只有起初无根且现在属于本项的模板才走初建路径。
                if (holders.containsKey(row) || items.containsKey(row)) return; // 已经交给其他绑定的行不能补认现值。
                once(256, "已在首次绑定返回时补获行根，继续装配本行样式。"); // 仅记录首个真实命中。
            }
            if (frame.initialName && fresh == null && !holders.containsKey(row) && !items.containsKey(row)) { // 新行根和预先创建的空行根均须接收侧首次绑定证明。
                fresh = SenderHeader.initial(row); // 只读取唯一、可见、首次交付的主标签，群首条件仍由渲染端决定。
                if (root.invoke(param.thisObject) != row || current.invoke(param.thisObject) != param.args[1] || holders.containsKey(row) || items.containsKey(row)) return; // 期间发生重入则不覆盖新行登记。
            }
            Ticket ticket = new Ticket(param.thisObject, row); // 票据只弱引用模板和原行，供同窗恢复时核验。
            Ticket displaced = holders.put(row, ticket); // 同步嵌套回调也要摘掉被覆盖的监听。
            if (displaced != null) displaced.remove(row); // 不让一次局部更新累积多个唤醒者。
            row.addOnLayoutChangeListener(ticket); // 主体暂时移出后即使不再触发完整绑定也能认领。
            row.addOnAttachStateChangeListener(ticket); // 复用缓存里的同一行重挂时检查一次。
            items.put(row, frame.expected); // 弱引用只用于同一对象的归属判断。
            if (fresh == null && frame.sameName != null) fresh = frame.sameName.get(); // 只有同步验证过的同项重绑才能交接标签。
            if (fresh != null && contains(row, fresh)) confirmed.put(row, new WeakReference<>(fresh)); // 不登记已经离开本行的标签。
            render(ticket, param.thisObject, row, param.args[1], frame.text, fresh, RowWake.LIMIT); // 将创建时的原票据一直带到真正安装，不能借后续重绑的新票。
        } catch (Exception | LinkageError error) { // 不修改宿主原有调用结果。
            problem(error); // 允许其余行继续使用原生或模块布局。
        }
    }

    static void text(Object item, TextBinding binding) { // 由成功创建的正文快照直接交付实际气泡，避免猜测文本节点。
        ChatRows adapter = installed; // 本次只使用一个已成功注册的实例。
        if (adapter == null || binding == null || item == null) return; // 整行适配未就绪时保留普通文字功能。
        try { // 独立换肤也必须核对实际持有者。
            for (Frame frame = adapter.top; frame != null; frame = frame.previous) { // 嵌套绑定按控件归属匹配最近一层。
                if (frame.expected.get() != item) { // 不接受同一行上迟到的上一个对象回调。
                    if (contains(frame.root, binding.target)) return; // 已属于本行但对象不同，不能退到弱索引重绘。
                    continue; // 其他行嵌套时继续查上层候选。
                }
                if (frame.root == null) { // 首绑尚无根时也允许接住本次消息直接交付的正文。
                    frame.text = binding; // 仅保留到同步绑定结束，正式装配前还要核对组件和父链。
                    return; // 不把这一项误交给外层嵌套绑定。
                }
                if (binding.target.isAttachedToWindow() && !contains(frame.root, binding.target)) continue; // 已挂窗的控件现在就必须属于该行；预绑定控件交给最终父链检查。
                frame.text = binding; // 等待原生模板完成最后的边距和高度修订。
                return; // 每次整行绑定只安装一次装饰。
            }
            View candidate = binding.target; // G 单独换肤时不会进入整行回调。
            while (candidate != null) { // 仅向上查找曾经成功绑定过的根。
                Ticket ref = adapter.holders.get(candidate); // 保留独立换肤找到行根时的原始票据。
                Object holder = ref == null ? null : ref.get(); // 只在这次检查中临时持有视图控制器。
                if (holder != null && adapter.root.invoke(holder) == candidate) { // 同时验证反向引用未被回收复用。
                    WeakReference<Object> expected = adapter.items.get(candidate); // 独立换肤没有整行栈，须额外排除已换项的模板。
                    if (expected == null || expected.get() != item) return; // 不把旧行确认过的昵称带到其他消息。
                    WeakReference<View> signal = adapter.confirmed.get(candidate); // 独立换肤不重新触发昵称填充，沿用同一轮登记而非猜测标签内容。
                    adapter.render(ref, holder, candidate, item, binding, signal == null ? null : signal.get(), RowWake.LIMIT); // 所有后续核验都只接受找到本行时的票据。
                    return; // 不能继续进入上一级聊天或列表。
                }
                candidate = candidate.getParent() instanceof View parent ? parent : null; // 逐级退出当前行。
            }
        } catch (Exception | LinkageError error) { // 独立换肤失败不能回滚已经成功的文字样式。
            adapter.problem(error); // 限制故障日志频次。
        }
    }

    static boolean currentText(TextBinding binding) { // 给文字底图的后写复核提供实时行归属，不用延迟时间替代身份。
        ChatRows adapter = installed; // 只接受已完成安装的行适配器。
        if (adapter == null || binding == null || Looper.myLooper() != Looper.getMainLooper()) return false; // 后台线程和空绑定不能访问控件。
        for (View v = binding.target; v != null; v = v.getParent() instanceof View parent ? parent : null) { // 只沿本行祖先链找装饰所有者。
            if (RowDecor.previous(v) != binding) continue; // 即使控件复用，换绑后的快照也不能接受旧回调。
            return live(v, binding.target) && RowDecor.previous(v) == binding; // 在反射查询后再次核对实际装饰。
        }
        return false; // 未挂入或已撤回的正文不能再被换图。
    }

    static boolean live(View row, View target) { // 迟到的昵称和已装配的文字都要核对真实消息项及其持有者。
        ChatRows adapter = installed; // 只取当前主进程入口。
        if (adapter == null || Looper.myLooper() != Looper.getMainLooper() || !RowDecor.owns(row, target)) return false; // 只有当前装饰能请求复核。
        WeakReference<Object> ticket = adapter.holders.get(row); // 临时取出本轮票据。
        WeakReference<Object> expected = adapter.items.get(row); // 不跨任务保留业务对象。
        Object owner = ticket == null ? null : ticket.get(); // 已回收的持有者不再有资格恢复。
        try { // 只使用安装阶段核验过的界面查询方法。
            if (owner == null || expected == null || adapter.root.invoke(owner) != row) return false; // 先确认当前行根仍由同一模板持有。
            Object actual = adapter.current.invoke(owner); // 只在当前调用栈里比较消息对象身份。
            return RowWake.current(ticket, adapter.holders.get(row), expected.get(), actual) && contains(row, target) && RowDecor.owns(row, target); // 二次确认重入期间没有换票或移出本行。
        } catch (Exception | LinkageError error) { // 归属不明时不覆盖原生界面。
            adapter.problem(error); // 不记录消息或视图对象。
            return false; // 拒绝此次后写操作。
        }
    }

    static void resetText(TextBinding old) { // 先解除依附于文字控件的装饰再恢复原生文字。
        ChatRows adapter = installed; // 安装失败时不会有行级装饰。
        if (adapter == null || old == null) return; // 忽略无效或尚未发生的绑定。
        adapter.pendingText.cancel(old); // 正文换肤或解绑时按绑定对象撤销，不影响同一行的新正文。
        for (Frame f = adapter.top; f != null; f = f.previous) { // 同步清除嵌套栈中已失效的候选控件。
            if (f.text == old) f.text = null; // 新正文若被跳过，不能重新挂回旧样式。
        }
        try { // 行级清理故障不应影响正文的独立恢复。
            RowDecor.resetText(old); // 按快照身份判断是否仍持有该目标。
        } catch (RuntimeException | LinkageError error) { // 继续交还文字控件。
            adapter.problem(error); // 仅保留故障类别。
        }
    }

    static boolean sameItem(View child, Object item) { // 正文未建立装饰时仍可通过行根和持有者证明普通文字的归属。
        ChatRows adapter = installed; // 使用本次进程已完成安装的弱索引。
        if (adapter == null || child == null || item == null || Looper.myLooper() != Looper.getMainLooper()) return false; // 不跨线程访问宿主视图。
        if (!child.isAttachedToWindow()) return false; // 离窗预取或回收期间不能接管底图。
        for (View row = child; row != null; row = row.getParent() instanceof View parent ? parent : null) { // 仅向上找最近有绑定记录的行，不遍历相邻控件。
            WeakReference<Object> ticket = adapter.holders.get(row); // 不以列表索引代替本次持有者票据。
            if (ticket == null) continue; // 略过正文及普通包装层。
            WeakReference<Object> expected = adapter.items.get(row); // 用行索引核实迟到请求指向的消息对象。
            Object owner = ticket.get(); // 只在本次同步检查持有模板。
            if (owner == null || expected == null || expected.get() != item) return false; // 最近一行若已换项，拒绝回退到外层嵌套消息。
            try { // 不调用任何宿主绑定或业务刷新方法。
                if (adapter.root.invoke(owner) != row) return false; // 持有者必须仍反向指向同一根。
                Object body = adapter.component.invoke(owner); // 仅读取消息组件类型以排除引用内部的文字。
                if (body == null || !(BASE + "component.text.AIOTextContentComponent").equals(body.getClass().getName())) return false; // 非普通正文不能补色。
                Object actual = adapter.current.invoke(owner); // 读取当前项后再次比较票据，拒绝查询期间的重入。
                return RowWake.current(ticket, adapter.holders.get(row), item, actual) && contains(row, child) && child.isAttachedToWindow(); // 只有同项、同轮和同一父链同时成立才交接。
            } catch (Exception | LinkageError error) { // 查询失败不修改宿主视图。
                adapter.problem(error); // 只报告异常类别。
                return false; // 由有界的正文补查决定是否还有预算。
            }
        }
        return false; // 挂窗但还没有行根登记时等待下次检查。
    }

    static boolean confirmName(View target, View name) { // 成功登记才允许昵称监听器更新本地的已确认标记。
        ChatRows adapter = installed; // 与文字修复共用当前主线程索引。
        if (adapter == null || name == null || Looper.myLooper() != Looper.getMainLooper()) return false; // 不发布不完整或异步信号。
        for (View row = target; row != null; row = row.getParent() instanceof View parent ? parent : null) { // 从实际消息主体向上寻找装饰所有者。
            if (!RowDecor.owns(row, target)) continue; // 普通包装层不具备确认权限。
            if (!live(row, target) || !contains(row, name)) return false; // 必须仍是同一条消息且标签没有离开该行。
            adapter.confirmed.put(row, new WeakReference<>(name)); // 只保存可回收的原生标签，不保存名称内容。
            return true; // 让调用方在登记完成之后再使用本次确认结果。
        }
        return false; // 已回收的行不能通过本地监听绕过检查。
    }

    static void width(View view, int value) { // 两处异步布局共用同一份原始宽度记录。
        RowDecor.width(view, value); // 在真实设置宽度前登记本次写入值。
    }

    private static View shell(View row) { // 未适配内容只需要真实气泡槽的上下边界，不改内部卡片。
        View host = row.getId() == TEMPLATE_LAYOUT ? row : row.findViewById(TEMPLATE_LAYOUT); // 兼容 f2 直接返回模板或外层包装。
        if (host == null) host = row; // 仅允许回退到本行根，不搜邻行。
        if (!(host instanceof ViewGroup parent)) return null; // 无子控件的行不可能包含气泡槽。
        View result = null; // 拒绝重复同名槽造成的错误归属。
        for (int i = 0; i < parent.getChildCount(); i++) { // 只看本层直属子项，跳过内部引用或转发的嵌套行。
            View child = parent.getChildAt(i); // 取现有控件，不创建任何宿主内容。
            if (child.getId() != SenderHeader.BUBBLE_SLOT) continue; // 与昵称和头像使用同一套资源常量。
            if (result != null || !(child instanceof ViewGroup)) return null; // 已有的隐藏槽也先登记，AvatarRail 每次预绘制仍要求真实可见且有高度。
            result = child; // 由此槽承接视频卡片、聊天记录等非标准模板的头像几何。
        }
        return result; // 未命中不允许使用整行高度替代。
    }

    private boolean valid(Ticket ticket, Object holder, View view, Object item) throws Exception { // 对异步补查和同步重入使用相同的真实归属条件。
        if (ticket == null || ticket != holders.get(view) || holder == null || ticket.get() != holder) return false; // 先拒绝已撤销票据，不向旧模板查询数据。
        if (root.invoke(holder) != view || current.invoke(holder) != item) return false; // 持有者必须仍显示原行和原消息实例。
        WeakReference<Object> expected = items.get(view); // 取宿主查询后的登记，防止查询期间发生同项重绑。
        return expected != null && RowWake.current(ticket, holders.get(view), expected.get(), item); // 即使消息相同，也不允许旧回调跨轮写入。
    }

    private void render(Ticket ticket, Object holder, View view, Object item, TextBinding binding, View fresh, int retries) throws Exception { // 本次装配的权限来自调用入口，不从中途的行索引重新领取。
        if (!valid(ticket, holder, view, item)) return; // 读取内容组件之前先拒绝已失效的回调。
        boolean outgoing = (boolean) self.invoke(item); // 只对接收侧附加头像。
        Object content = component.invoke(holder); // 异步组件尚未挂载时仍可记录本行边界。
        String type = content == null ? "" : content.getClass().getName(); // 仅比对控件类型，绝不读正文。
        boolean plain = (BASE + "component.text.AIOTextContentComponent").equals(type); // 表情与引用的嵌套文字不属于独立正文。
        TextBinding deferred = content == null || plain ? binding : null; // 组件尚未挂上时保留本次回调给出的文字候选，不为其他模板复用。
        if (!plain) binding = null; // 不复用非普通行的旧文字锚点。
        if (plain) { // 正文可能在整行之前已填好，或预览期间临时失去行装饰。
            TextBinding registered = TextBinding.forItem(view, item, binding); // 用当前行与消息核实真正的正文交付，外层组件不作内层索引键。
            if (registered != null && registered != binding) once(1024, "已重新接上同一消息的正文，继续核对时间与群组装饰。"); // 仅报告恢复路径，不打印内容。
            binding = registered; // 已撤销、已回收和换消息的候选一律不能重新绘制。
        }
        View target = binding == null ? null : binding.target; // 文字有明确绑定才允许改色和加时间。
        boolean file = false; // 文件气泡必须先通过专用定位，不按图片裁剪。
        if (content != null && !plain) { // 不给嵌在文件或引用里的图标设置独立时间。
            target = FileStyle.target(view, content); // 仅查已核实的文件组件及其外层内容。
            file = target != null; // 留给装饰层选择文件专用皮肤。
            if (target == null) target = MediaStyle.target(view, content); // 继续普通图片、视频和引用适配。
            if (target == null) target = MediaAnchor.find(view, content); // 多图和表情仍需匹配明确的控件链。
        }
        boolean geometry = target == null || target == view || !contains(view, target); // 业务控件未确认时只借用真实气泡槽的几何。
        if (geometry) { // 不再因为未知卡片而让整个连续头像组在这里断开。
            target = outgoing ? null : shell(view); // 发送侧不需要只为头像创建几何装饰。
            if (!valid(ticket, holder, view, item)) return; // 槽位解析可能触发同步重绑，旧任务不可撤销新任务。
            if (retries > 0) retry(ticket, view, item, fresh, deferred, retries - 1, false); // 每次真实补查只递减剩余预算，不按布局次数续期。
            if (target == null) { // 不对尚未挂载的视图或整行强画任何标记。
                if (retries == 0) once(32, "未确认当前消息主体或气泡槽，保留 TIM 原生显示。"); // 日志不含消息和身份。
                return; // 等待宿主下次真实绑定。
            }
            if (RowDecor.owns(view, target)) return; // 相同几何已有跟随轨道，补查不得重复拆装。
            binding = null; // 阻止延迟文字快照误用于卡片容器。
            file = false; // 定位失败的文件也只能使用边界。
            once(2, "已使用本行气泡槽补全头像轨道，未接管卡片内容。"); // 仅报告实际命中的保守路径。
        }
        BubblePosition position = BubblePosition.from(group.invoke(styles, item)); // 保持 TIM 的单条、首、中、末语义，不按消息内容自行拼组。
        Object info = null; // 仅在当前同步调用内查询显示所需时间和群聊类别。
        try { // 元数据缺失也要登记头像轨道和基础样式。
            if (record != null) info = record.invoke(item); // 不查询正文、发送者或会话标识。
        } catch (Exception | LinkageError ignored) { // 继续处理不依赖时间和群聊类别的部分。
            once(4, "当前行没有可用的时间和群聊类型，继续处理头像与已有样式。"); // 只提示能力缺口。
        }
        long seconds = 0L; // 不使用当前时间冒充消息时间。
        try { // 获取时间失败不得阻断组首昵称。
            if (info != null && timestamp != null) seconds = ((Number) timestamp.invoke(info)).longValue(); // 使用 TIM 提供的消息时间，不记入日志。
        } catch (Exception | LinkageError ignored) { // 暂时缺少此行的可显示时刻。
            once(64, "本行消息时间不可用，保留原生时间提示。"); // 不影响昵称和头像。
        }
        boolean groupHead = false; // 只有接收侧普通群组首或单条允许恢复昵称。
        try { // 群类型不影响已取得的时钟结果。
            if (!outgoing && !position.joinTop() && info != null && chatType != null) groupHead = ((Number) chatType.invoke(info)).intValue() == 2; // 仅判别群聊类别，不读取群号。
        } catch (Exception | LinkageError ignored) { // 未能确定群聊时不擅自显示名称。
            once(128, "无法核实群聊类别，跳过昵称，继续处理本行其他布局。"); // 不报告会话内容。
        }
        if (groupHead && MediaAnchor.standaloneFace(type)) { // 单表情与动画贴纸都不应被撑出单独的昵称标题条。
            groupHead = false; // 仅跳过新增标题，头像、时间和尺寸逻辑继续执行。
            once(512, "独立表情已跳过模块昵称标题，保留原生内容和头像跟随。"); // 不输出表情及用户数据。
        }
        if (!valid(ticket, holder, view, item) || !contains(view, target)) return; // 在所有元数据调用后核实原轮次及目标父链。
        if (!geometry) cancelRetry(view); // 只有得到真实主体且原票仍在时才撤销本轮补查。
        RowDecor.bind(view, target, binding, groupHead, groupHead ? fresh : null, position, outgoing, seconds, file, geometry); // 视图定位与异常隔离由各装饰独立负责。
        if (!geometry && holders.get(view) == ticket && RowDecor.ready(view)) { // 只登记实际装配成功的主体。
            ticket.bound = true; // 同一行下次失去主体时允许一次恢复检查。
            ticket.track(binding == null ? target : binding.text); // 文字监听真正的正文，图片监听自身，以捕捉同尺寸重挂。
        }
        once(8, "已进入聊天行装饰流程；实际时间绘制、媒体和头像状态见各项诊断。"); // 不冒充真机显示结果。
    }

    private final class Ticket extends WeakReference<Object> implements View.OnLayoutChangeListener, View.OnAttachStateChangeListener { // 跨越短暂离窗，索引不强持有行、模板或消息。
        boolean bound; // 初始未命中的卡片不会因每次布局重新启动有限重试。

        private final WeakReference<View> row; // 不让子控件的临时监听强持有原行。
        private WeakReference<View> endpoint; // 真实主体可能单独进入预览再回到原窗口。

        private final RowWake.Arrival arrival = new RowWake.Arrival(); // 同一票据内只为真实回归或换实例给出新的补查机会。
        private int endpointId = View.NO_ID; // 旧控件被回收后仍可用原资源编号寻找布局信号，编号不证明消息身份。
        private WeakReference<View> watchedSlot; // 仅在主体离开时观察本行气泡槽，不能把原行留在窗口级监听中。

        private void watch(View next) { // 局部换控件即使不改变行根尺寸也会重新排版内容槽。
            View old = watchedSlot == null ? null : watchedSlot.get(); // 只操作本轮曾登记的实际槽位。
            if (old == next) return; // 重复离窗或重复布局不叠加监听。
            if (old != null) old.removeOnLayoutChangeListener(this); // 换槽、恢复或撤票时立即释放原槽。
            watchedSlot = next == null ? null : new WeakReference<>(next); // 保持行索引对控件树的弱引用约束。
            if (next != null) next.addOnLayoutChangeListener(this); // 不替换 TIM 自己的层级变化监听。
        }

        Ticket(Object owner, View rootView) { // 持有者和行根必须同时匹配才能恢复。
            super(owner); // 对持有者仍采用原有的弱引用语义。
            row = new WeakReference<>(rootView); // 确保回收的聊天行不被监听延长生命。
        }

        void track(View next) { // 记录最近一次实际装配的最内层正文或媒体控件。
            watch(null); // 主体已确定或本票撤销，结束临时槽监听。
            endpointId = next == null ? View.NO_ID : next.getId(); // 使用最近一次成功装配的真实编号，撤销时清空。
            arrival.see(next); // 建立已交付身份基线，不为当前稳定主体重复排队。
            View previous = endpoint == null ? null : endpoint.get(); // 不依赖旧布局尺寸或屏幕坐标。
            if (previous == next) return; // 不累积重复监听。
            if (previous != null) previous.removeOnAttachStateChangeListener(this); // 换主体后不响应旧控件。
            endpoint = next == null ? null : new WeakReference<>(next); // 换消息时彻底放弃当前候选。
            if (next != null) next.addOnAttachStateChangeListener(this); // 监听从预览返回而行根始终未离窗的情形。
        }

        void remove(View view) { // 换绑后旧回调即使已出队也不能再认领控件。
            track(null); // 同时撤销对原主体的监听，禁止后续借用同一行的新内容。
            view.removeOnLayoutChangeListener(this); // 清理属于该轮的布局监听。
            view.removeOnAttachStateChangeListener(this); // 清理属于该轮的挂窗监听。
        }

        private void check(View view) { // 不扫描列表，不定时轮询，实际主体在位时不触发反射或重绘。
            if (holders.get(view) != this || !view.isAttachedToWindow() || retriesByRow.containsKey(view)) return; // 换票、离窗和已有在途任务都不再排队。
            if (RowDecor.ready(view)) { // 临时移动可能在布局完成前就已恢复。
                watch(null); // 原装饰仍有效时不跟踪多余的内容槽布局。
                return; // 保持原有时间、头像和图片尺寸。
            }
            if (endpointId != View.NO_ID) { // 只有曾经成功装配且有稳定资源号的主体才允许按布局边沿唤醒。
                View slot = shell(view); // 获取本行唯一的真实气泡槽，不搜索整个列表。
                watch(slot); // 即使本次补查仍为空，也能在下次实际插入子项时得到通知。
                View candidate = (slot == null ? view : slot).findViewById(endpointId); // 同编号只用来提示可能发生了替换，实际主体仍由 render 解析。
                boolean arrived = arrival.see(candidate); // 明确记录空槽，使同一对象回来也可触发一次。
                if (!bound && !arrived) return; // 首次补查落空后只响应新实例或从空到有，稳定布局不重试。
            } else if (!bound) return; // 无编号主体继续依赖已登记的实际挂窗或绑定事件。
            WeakReference<Object> ref = items.get(view); // 只读本轮消息的弱身份。
            Object item = ref == null ? null : ref.get(); // 不让等待过程持有消息。
            if (item == null || get() == null) return; // 已回收的模板不可再装配。
            WeakReference<View> name = confirmed.get(view); // 恢复前必须仍是同一行已确认的昵称控件。
            try { // 挂窗和布局回调不可把异常传播给 TIM。
                bound = false; // 消费此次恢复机会，避免主体持续缺失时每次布局都重新尝试。
                retry(this, view, item, name == null ? null : name.get(), null, 0, true); // 先排一次立即核验，等执行时确有主体再允许有限的组件等待。
            } catch (RuntimeException | LinkageError failure) { // 窗口已销毁时放弃本次恢复。
                problem(failure); // 限次报告异常类型，不记录消息。
            }
        }

        @Override // 即使不更换模板，原控件也可能在预览期间被移出后放回。
        public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 关注归属而非只看宽高差。
            View home = row.get(); // 区分行根回调与暂时监听的气泡槽回调。
            if (home == null || holders.get(home) != this) return; // 拒绝已回收行或已失效票据。
            if (view != home && (watchedSlot == null || watchedSlot.get() != view || !contains(home, view))) return; // 旧槽快照不得唤醒其他行。
            try { // 宿主自定义槽查找失败不能打断整行排版。
                check(home); // 只对真实行根核验现有装饰。
            } catch (RuntimeException | LinkageError error) { // 不兼容布局保留宿主行为。
                problem(error); // 不记录当前消息或视图内容。
            }
        }

        @Override // 缓存行原样挂回不保证重新经过整行绑定。
        public void onViewAttachedToWindow(View view) { // 已有主体交由各自绘制监听恢复。
            View home = row.get(); // 该回调既可能来自行本身，也可能来自原来的正文或图片。
            if (home == null || holders.get(home) != this) return; // 行已回收或换票时不认领。
            if (view != home && (endpoint == null || endpoint.get() != view || !contains(home, view))) return; // 移进预览窗口不属于返回聊天行。
            if (!retriesByRow.containsKey(home)) bound = true; // 只由真实挂回事件续一次检查预算。
            try { // 避免自定义槽位在挂窗期间尚未初始化时抛到宿主。
                check(home); // 主体缺失或尺寸装饰已因归属失效才需要补装。
            } catch (RuntimeException | LinkageError error) { // 不重放可能已经安排的恢复任务。
                problem(error); // 只记录故障类别。
            }
        }

        @Override // 暂时离窗不等于换消息，保留弱票据供重挂核对。
        public void onViewDetachedFromWindow(View view) { // 具体任务由 Retry 的同类监听暂停，此处只清理失效持有者。
            View home = row.get(); // 不将临时离窗的正文误当作行根。
            if (home == null || holders.get(home) != this) return; // 旧回调不能监听新票据的槽位。
            if (get() == null) { remove(home); return; } // 模板回收后同时释放根、主体和临时槽监听。
            if (view == home) { watch(null); return; } // 整行离窗时不等待局部布局，重挂由根回调处理。
            if (endpoint == null || endpoint.get() != view || endpointId == View.NO_ID || !home.isAttachedToWindow()) return; // 只在已挂窗行的已知主体离开时观察。
            try { // 离窗回调发生时旧父链可能还在，不能在这里立即重装。
                arrival.see(null); // 标记已离开，避免同一对象挂回被当作稳定布局。
                watch(shell(home)); // 在新控件首次布局前监听原行内容槽。
            } catch (RuntimeException | LinkageError error) { // 仍有整行布局和原控件挂回两条恢复路径。
                problem(error); // 不把可选的槽监听故障带回宿主。
            }
        }
    }

    private void cancelRetry(View view) { // 每次换绑和提前装配完成都先撤掉旧唤醒。
        WeakReference<Retry> ref = retriesByRow.remove(view); // 先移除索引，避免监听清理时重入。
        Retry task = ref == null ? null : ref.get(); // 回收过的视图不需要再取回任务。
        if (task != null) task.close(); // 取消窗口监听和未执行的动画回调。
    }

    private void retry(Ticket ticket, View view, Object item, View fresh, TextBinding deferred, int remaining, boolean returning) { // 只接受触发方原始票据，不从行索引换领。
        WeakReference<Object> expected = items.get(view); // 使用本轮消息身份，不保存消息内容。
        if (expected == null || !RowWake.current(ticket, holders.get(view), expected.get(), item)) return; // 先核对轮次和消息再取消在途任务。
        cancelRetry(view); // 同一行同时只挂一个待执行任务。
        if (deferred != null) pendingText.put(view, ticket, deferred); // 未挂窗期间由弱票据保留可撤销的正文候选。
        Retry task = new Retry(view, ticket, expected, fresh, remaining, returning); // 只保留当前装饰需要的弱业务引用。
        retriesByRow.put(view, new WeakReference<>(task)); // 任务由行监听持有，索引不阻止回收。
        view.addOnAttachStateChangeListener(task); // 预绑定行不依赖列表下一次滚动。
        if (view.isAttachedToWindow()) task.onViewAttachedToWindow(view); // 当前已挂窗时直接安排补查。
    }

    private final class Retry implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener, Runnable { // 只有真实挂窗后才消耗首屏补查预算。
        private final View view; // 仅当前行根及其监听持有此任务。
        private final WeakReference<Object> ticket, expected; // 行票和消息必须同时匹配。
        private final WeakReference<View> name; // 不跨行保存昵称值。
        private ViewTreeObserver observer; // 仅在零延迟补查中短暂借用当前窗口的预绘制事件。
        private final boolean returning; // 只有挂回或新实例出现时的首次补查可开启一次有界的组件等待。
        private final int remaining; // 在下一轮实际检查前不再扣减预算。
        private boolean queued, closed; // 防止重复挂接或已取消的任务复活。

        Retry(View view, WeakReference<Object> ticket, WeakReference<Object> expected, View fresh, int remaining, boolean returning) { // 保存本次装配凭据。
            this.view = view; // 固定本次真实行根。
            this.ticket = ticket; // 只比较弱引用对象身份。
            this.expected = expected; // 引用过期时终止。
            name = new WeakReference<>(fresh); // 可空的原生昵称控件只作本轮候选。
            this.returning = returning; // 仅回归的第一次核验使用立即调度，后续按既定退避顺序执行。
            this.remaining = remaining; // 一次绑定内预算单调递减。
        }

        @Override // 预绑定或临时离窗后再次挂入都走同一检查。
        public void onViewAttachedToWindow(View v) { // 回调本身不改布局，等当前宿主绑定返回。
            if (closed || queued || v != view || holders.get(v) != ticket) return; // 拒绝重复通知和过期票据。
            int delay = returning ? 0 : RowWake.delay(RowWake.LIMIT - remaining - 1); // 根据本轮已执行次数决定实际间隔。
            if (delay < 0) { close(); return; } // 用尽预算就移除监听，不创建循环任务。
            queued = true; // 先标记再安排，保证同时最多一次。
            if (delay == 0) { // 首次布局可能在动画任务之前就要交帧，先等本次实际排版。
                observer = v.getViewTreeObserver(); // 只在挂窗后注册，离窗与换绑时同步释放。
                if (observer.isAlive()) observer.addOnPreDrawListener(this); // 任一回调先命中都会注销另一个。
            }
            v.postOnAnimationDelayed(this, delay); // 首两次与动画同步，之后逐步让出帧预算。
        }

        @Override // 临时摘挂不应丢掉尚未交付的文字快照。
        public void onViewDetachedFromWindow(View v) { // 等待原行重挂或彻底换票。
            queued = false; // 已经出队的旧任务不能再消耗候选。
            unwatch(); // 下次挂窗绑定新的观察器，不沿用旧窗口。
            v.removeCallbacks(this); // 不让任务在离窗期间运行。
        }

        private void unwatch() { // 既处理正常命中，也处理提前完成或撤销。
            ViewTreeObserver before = observer; // 用登记时的观察器，避免跨窗口误删。
            observer = null; // 让已复制的预绘制回调失效。
            if (before != null && before.isAlive()) before.removeOnPreDrawListener(this); // 不触碰已销毁的窗口。
        }

        @Override // 当前布局若刚拿到真实主体，留一次测量机会，不能先交一帧大图。
        public boolean onPreDraw() { // 无变化、已换行或撤销一律放行。
            if (closed || !queued || observer == null || holders.get(view) != ticket) return true; // 旧窗口不能取消新项的显示。
            ViewTreeObserver tree = observer; // run 会注销自己，限次判断必须使用原窗口。
            boolean ready = RowDecor.ready(view); // 已经完成的正常行不因重复事件挡帧。
            run(); // 同一票据只有一个回调能消费，内部核实模板、行和消息。
            if (ready || holders.get(view) != ticket || !RowDecor.ready(view)) return true; // 未得到真实目标时沿用有限重试，不阻塞整窗。
            try { // 同窗多行或后续媒体补测不能连续取消绘制。
                if (!MediaSize.holdWindow(tree)) return true; // 已经有一行在等待首帧时立即放行。
            } catch (RuntimeException | LinkageError failure) { // 若观察器失效，优先保留原有绘制。
                problem(failure); // 限次记录窗口兼容问题。
                return true; // 不因监听失败阻塞宿主绘制。
            }
            view.postInvalidateOnAnimation(); // 让刚登记的尺寸和时间监听获得新的预绘制机会。
            return false; // 本实例在 run 中已关闭，只跳过从无到有的这个中间画面。
        }

        void close() { // 退出任务不主动消费待挂正文。
            closed = true; // 阻止后续回调再次排队。
            unwatch(); // 撤销可能仍在排队的首帧回调。
            view.removeCallbacks(this); // 取消本任务的待执行检查。
            view.removeOnAttachStateChangeListener(this); // 清除本轮窗口监听。
        }

        @Override // 只重新解析已核验的当前模板，不重放原生绑定。
        public void run() { // 检查归属后再领正文，不能先领后判挂窗。
            if (closed || !queued || !view.isAttachedToWindow()) return; // 临时离窗留给下一次挂接。
            close(); // 先结束本次任务，后续仅由仍未就绪的分支续排。
            if (holders.get(view) != ticket) return; // 换票时不得清除新一轮索引。
            retriesByRow.remove(view); // 本次票据上的待执行请求已结束。
            Object owner = ticket.get(); // 只在本次回调内临时持有模板。
            try { // 主线程异常不能传回宿主。
                if (owner == null || root.invoke(owner) != view) return; // 已回收或换行时不再操作旧控件。
                Object row = current.invoke(owner); // 即使看似就绪，也先确认模板仍显示原消息。
                Ticket live = holders.get(view); // 反射调用可能触发行重绑，使用调用后的真实票据。
                if (!RowWake.current(ticket, live, expected.get(), row)) return; // 禁止旧任务为已换项的行续期或重装。
                if (RowDecor.ready(view)) { // 原控件及其装饰可能在排队期间已经恢复。
                    live.bound = true; // 同一消息可在下次真实移出时再次核验。
                    live.watch(null); // 不再等待已经回归的主体。
                    return; // 保留现有的头像、昵称和时间，不重复绑定。
                }
                TextBinding late = pendingText.take(view, ticket); // 只有身份和挂窗都成立才消费一次。
                int budget = remaining; // 初次绑定和后续等待继续使用传入的剩余次数。
                if (returning && live.endpointId != View.NO_ID) { // 只对真实回归事件检查本行是否已出现同编号控件。
                    View slot = shell(view); // 按回调执行时的真实气泡槽查找，覆盖排队后才插入的控件。
                    View candidate = (slot == null ? view : slot).findViewById(live.endpointId); // 编号只证明控件到达，不授权安装。
                    live.arrival.see(candidate); // 记录这次实际观察到的身份，避免同一稳定控件反复领取预算。
                    if (candidate != null) budget = RowWake.LIMIT - 1; // 控件先于组件到达时，第一次已消耗，余下六次按原有间隔核验。
                }
                render(live, owner, view, row, late, name.get(), budget); // 复用已核实过的原票据；后续重试不再走回归入口。
            } catch (Exception | LinkageError error) { // 不影响已有的几何边界。
                problem(error); // 统一输出不含消息数据的错误类别。
            }
        }
    }

    private void problem(Throwable error) { // 限制行级异常输出内容。
        if ((reported & 16) == 0) once(16, "聊天行适配遇到异常，保留原生显示：" + error.getClass().getSimpleName()); // 不使用异常详情。
    }

    private void once(int flag, String status) { // 各类诊断只记首次。
        if ((reported & flag) != 0) return; // 控制滚动中的日志量。
        reported |= flag; // 先去重再输出简短结果。
        TotEntry.log(status); // 使用统一标签便于在管理器检索。
    }
}
