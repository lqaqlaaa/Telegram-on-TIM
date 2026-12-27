package io.github.lqaqlaaa.tot; // 仅在本版 TIM 的气泡行组件中协调附加布局。

import android.os.Bundle; // 精确匹配行绑定的可空扩展参数，不读取其内容。
import android.os.Looper; // 确认回调位于允许操作控件的主线程。
import android.view.View; // 只在宿主已有行根和实际内容控件间建立关系。
import java.lang.ref.WeakReference; // 局部换肤的反向索引不能保活聊天页。
import java.lang.reflect.Method; // 只解析当前适配版本已核实的界面方法。
import java.util.List; // 仅用于匹配绑定参数类型，不遍历消息载荷。
import java.util.WeakHashMap; // 以弱行根关联本次宿主视图持有者。
import de.robv.android.xposed.XC_MethodHook; // 在原生布局前撤销旧装饰，在成功返回后重新测量。
import de.robv.android.xposed.XposedBridge; // 只注册精确的整行入口，不拦截通用 View 方法。

final class ChatRows extends XC_MethodHook { // 不改宿主的绑定参数、返回值或异常状态。
    private static final String BASE = "com.tencent.mobileqq.aio.msglist.holder."; // 限定 4050 版的持有者命名空间。
    private static volatile ChatRows installed; // 供普通文字的单独换肤回调查找已就绪的适配器。
    private final WeakHashMap<View, WeakReference<Object>> holders = new WeakHashMap<>(); // 不缓存消息项，弱引用只用于确认现有行的归属。
    private final Method root, current, component; // 分别取得行根、当次已绑定项和内容组件。
    private final Method self, group; // 保留 TIM 的方向和分组判断，不重建发送者关系。
    private final Object styles; // 宿主共享的分组工具，不持有本次消息项。
    private Method record, timestamp, chatType; // 可选时钟和群聊类型不可用时仍保留基础外观。
    private Frame top; // 主线程同步绑定的嵌套栈，每次返回立即弹出。
    private int reported; // 只记录每类路径的首次结果，不打印身份或时刻。

    private static final class Frame { // 仅在一次同步的整行绑定期间保留视图关系。
        final View root; // 本次真正的宿主行根。
        final Frame previous; // 嵌套绑定返回后恢复外层收集目标。
        final WeakReference<Object> expected; // 仅同步回调期间按引用匹配，不强持有或复制消息数据。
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
        TotEntry.log("聊天行绑定已就绪，等待文字、引用、图片或视频行。"); // 区分注册成功与实际布局完成。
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
        View view = null; // 即使没有可用行根也保留成对的入栈和出栈。
        try { // 保护宿主模板未初始化的边界。
            view = (View) root.invoke(param.thisObject); // 只查询既有行根，不把旧消息当成本次数据。
        } catch (Exception | LinkageError error) { // 单行查询失败不阻断宿主绑定。
            problem(error); // 首次记录错误类别。
        }
        Frame frame = new Frame(view, top, param.args[1]); // 只在同步回调范围内收集当前文字控件。
        top = frame; // 内层行拥有独立的候选位置。
        if (view == null) return; // 未创建行根不触碰任何控件。
        try { // 同一消息的局部载荷可能不再次调用正文的绑定函数。
            TextBinding old = RowDecor.previous(view); // 仅保留已登记的文字控件，不缓存消息。
            if (old != null && current.invoke(param.thisObject) == param.args[1]) frame.text = old; // 只有原对象未换行时允许复用排版快照。
        } catch (Exception | LinkageError error) { // 未初始化的消息项不能参与局部复用。
            problem(error); // 后续仍清理旧装饰。
        }
        try { // 先还原时钟、昵称与头像，再由文字组件恢复原始内距。
            RowDecor.clear(view); // 不能在所有局部回调中无条件拆行，例如左滑单独刷新组件八。
        } catch (RuntimeException | LinkageError error) { // 即便控件拒绝清理也让 TIM 继续绘制。
            problem(error); // 不记录异常消息或堆栈中的数据。
        }
    }

    @Override // 让宿主完成子组件绑定和模板调整之后再选择具体目标。
    protected void afterHookedMethod(MethodHookParam param) { // 释放候选槽并校验宿主最终绑定。
        if (Looper.myLooper() != Looper.getMainLooper() || top == null) return; // 与前置阶段保持同一线程边界。
        Frame frame = top; // 保存即将处理的本次排版信息。
        top = frame.previous; // 先弹栈，异常和提前返回也不能保留旧帧。
        if (param.hasThrowable() || frame.root == null || param.args[1] == null) return; // 失败行不得叠加新布局。
        try { // 仅在根控件与参数对象均未被另一层重绑替换时装饰。
            if (root.invoke(param.thisObject) != frame.root) return; // 已更换行根则交给下一次完整绑定。
            holders.put(frame.root, new WeakReference<>(param.thisObject)); // 后续单独换肤时按行根回查持有者。
            render(param.thisObject, frame.root, param.args[1], frame.text); // 消息仅作为同步调用参数传递。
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
                if (frame.root == null) return; // 没有可靠根视图就不保留该次候选。
                if (binding.target.isAttachedToWindow() && !contains(frame.root, binding.target)) continue; // 已挂窗的控件现在就必须属于该行；预绑定控件交给最终父链检查。
                frame.text = binding; // 等待原生模板完成最后的边距和高度修订。
                return; // 每次整行绑定只安装一次装饰。
            }
            View candidate = binding.target; // G 单独换肤时不会进入整行回调。
            while (candidate != null) { // 仅向上查找曾经成功绑定过的根。
                WeakReference<Object> ref = adapter.holders.get(candidate); // 失效的弱引用视为未命中。
                Object holder = ref == null ? null : ref.get(); // 只在这次检查中临时持有视图控制器。
                if (holder != null && adapter.root.invoke(holder) == candidate) { // 同时验证反向引用未被回收复用。
                    adapter.render(holder, candidate, item, binding); // 重新计算主题、昵称、时间和头像。
                    return; // 不能继续进入上一级聊天或列表。
                }
                candidate = candidate.getParent() instanceof View parent ? parent : null; // 逐级退出当前行。
            }
        } catch (Exception | LinkageError error) { // 独立换肤失败不能回滚已经成功的文字样式。
            adapter.problem(error); // 限制故障日志频次。
        }
    }

    static void resetText(TextBinding old) { // 先解除依附于文字控件的装饰再恢复原生文字。
        ChatRows adapter = installed; // 安装失败时不会有行级装饰。
        if (adapter == null || old == null) return; // 忽略无效或尚未发生的绑定。
        for (Frame f = adapter.top; f != null; f = f.previous) { // 同步清除嵌套栈中已失效的候选控件。
            if (f.text == old) f.text = null; // 新正文若被跳过，不能重新挂回旧样式。
        }
        try { // 行级清理故障不应影响正文的独立恢复。
            RowDecor.resetText(old); // 按快照身份判断是否仍持有该目标。
        } catch (RuntimeException | LinkageError error) { // 继续交还文字控件。
            adapter.problem(error); // 仅保留故障类别。
        }
    }

    static void width(View view, int value) { // 两处异步布局共用同一份原始宽度记录。
        RowDecor.width(view, value); // 在真实设置宽度前登记本次写入值。
    }

    private void render(Object holder, View view, Object item, TextBinding binding) throws Exception { // 全部元数据仅在本次同步调用中使用。
        if (current.invoke(holder) != item) return; // 已被复用的持有者不得显示上条时间。
        Object content = component.invoke(holder); // 只使用宿主现有的正文组件。
        if (content == null) return; // 没有主体的模板不套用气泡。
        boolean plain = (BASE + "component.text.AIOTextContentComponent").equals(content.getClass().getName()); // 引用卡中的文字不能冒充独立正文。
        if (!plain) binding = null; // 非文字组件只采用其自身经过校验的视图。
        View target = plain ? (binding == null ? null : binding.target) : MediaStyle.target(view, content); // 先判组件，再判资源和具体控件类型。
        if (target == null || target == view || !contains(view, target)) { // 不允许给整行、其他消息或未知模板加装饰。
            if (plain) once(2, "普通文字未取得可装饰底图，暂保留宿主时间和头像。"); // 与原生不支持的消息区分。
            return; // 不生成占位气泡。
        }
        boolean outgoing = (boolean) self.invoke(item); // 当前消息独立决定收发方向。
        BubblePosition position = BubblePosition.from(group.invoke(styles, item)); // 头像与昵称遵循 TIM 原有分组，文字轮廓可单独在混排边界断开。
        long seconds = 0L; // 无有效时间时不绘制假时刻。
        boolean ordinaryGroup = false; // 模板及类型未确认前不改昵称。
        try { // 可选的元数据失败不影响已有布局。
            Object info = record == null ? null : record.invoke(item); // 只为本次显示查询时间和会话类别。
            if (info != null && timestamp != null) seconds = (long) timestamp.invoke(info); // 不读取消息正文、身份或历史记录。
            if (!outgoing && info != null && chatType != null && !position.joinTop()) ordinaryGroup = (int) chatType.invoke(info) == 2; // 只在普通群接收组首寻找昵称。
        } catch (Exception | LinkageError ignored) { // 不在异常路径查找隐含字段。
            once(4, "当前行的时间或群聊类型不可用，略过相应装饰。"); // 不记录具体值。
        }
        View nick = ordinaryGroup ? SenderHeader.nickname(view) : null; // 不创造宿主未显示的名称。
        View photo = outgoing ? null : SenderHeader.avatar(view); // 只认可当前接收行可见的原头像外框。
        RowDecor.bind(view, target, binding, nick, photo, position, outgoing, seconds); // 安装分支共用的可撤销布局。
        once(8, "已进入聊天行装饰流程；实际时间绘制、媒体和头像状态见各项诊断。"); // 不冒充真机显示结果。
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
