package io.github.lqaqlaaa.tot; // 把普通文字的宿主适配与独立设置页隔离。

import android.content.res.ColorStateList; // 仅从无状态的纯色背景读取底色。
import android.graphics.Color; // 检查背景透明度和亮度，不读取正文。
import android.graphics.drawable.ColorDrawable; // 兼容未经过气泡工厂的纯色底图。
import android.graphics.drawable.Drawable; // 保存宿主原背景，供失败时恢复。
import android.graphics.drawable.GradientDrawable; // 只接纳标准的纯色矩形。
import android.graphics.drawable.LayerDrawable; // 在单层图形上下预留组内或组间空隙。
import android.graphics.drawable.ShapeDrawable; // 识别本模块工厂已交付的气泡。
import android.os.Handler; // 正文尚不存在时也能从主线程队列唤醒本轮检查。
import android.os.SystemClock; // 按首次登记的运行时间限制补查窗口，不受系统校时影响。
import android.os.Looper; // 将视图修改限制在主线程。
import android.view.View; // 同时兼容普通文本控件和非 TextView 的快速控件。
import android.widget.LinearLayout; // 仅识别正文与选择框之间的直接容器。
import java.lang.ref.WeakReference; // 延迟任务不保活内容组件、消息或旧文字绑定。
import java.lang.reflect.Method; // 初始化时缓存宿主已核实的 UI 方法，不遍历消息对象。
import java.util.ArrayList; // 仅登记尚在等待正文、底图或挂窗的少数票据。
import java.util.List; // 仅在 TIM 提交分组之前同步检查相邻项的控件类型。
import java.util.concurrent.atomic.AtomicBoolean; // 为可能跨线程的分组观察限制首次失败提示。
import de.robv.android.xposed.XC_MethodHook; // 同时跟随完整绑定和独立换肤。
import de.robv.android.xposed.XposedBridge; // 成对安装两个范围明确的 UI 回调。

final class TextBubbleAdapter extends XC_MethodHook { // 全进程复用方法信息，不持有列表行、消息或界面引用。
    private final TextRunEdges edges; // 复用宿主行类型区分混排消息和占位，不持有聊天列表。
    private final Method bind; // 完整绑定在换肤后还会更新字体，须等最外层返回。
    private final Method body; // m 返回宿主当前使用的文字控件。
    private final Method container; // k 仅用于界定选择容器的边界，本身不改。
    private final Method self; // 根据当前行的布尔方向选择左右，不取发送者信息。
    private final Method group; // 复用 TIM 已有的同人分组结果。
    private final Object styles; // 只保留宿主无参样式工具的单例。
    private final BindDepth depth = new BindDepth(); // 在主线程按组件身份合并完整绑定与换肤，不吞掉其他组件的回调。
    private final Handler main = new Handler(Looper.getMainLooper()); // 只有主线程可以调度并执行补查，不依赖尚未挂窗的视图队列。
    private final ArrayList<Late> waiting = new ArrayList<>(); // 按弱组件身份撤销旧轮次，不调用宿主的相等方法。
    private final boolean[] applied = new boolean[4]; // 日夜收发分别报告，换肤不沿用首次状态。
    private final boolean[] skipped = new boolean[4]; // 分日夜和收发报告，不能用白天的跳过日志掩盖夜间问题。
    private boolean nativeFont; // 文字度量异常时只报告一次，保留已通过校验的底图。
    private boolean failed; // 只记录首个回调异常，不打印异常消息或堆栈。
    private boolean grouped; // 仅确认是否实际收到过连续样式，不记录消息次序。
    private volatile boolean ready; // 两个回调都注册成功后才允许处理 UI。

    private TextBubbleAdapter(ClassLoader loader, Class<?> owner, Class<?> style, Class<?> content, Method bind) throws Exception { // 在注册前一次核对读操作的签名。
        Class<?> item = loader.loadClass("com.tencent.mobileqq.aio.msg.AIOMsgItem"); // 用同一宿主行基类匹配分组方法和识别混排后项。
        edges = new TextRunEdges(item); // 消息类型只放行已有下接，换人和组尾仍由 TIM 判断。
        this.bind = bind; // 区分整行重绑与单独的皮肤刷新。
        body = content.getDeclaredMethod("m"); // 取得正文的无参访问器。
        container = content.getDeclaredMethod("k"); // 取得外层选择框的无参访问器。
        self = item.getMethod("isSelf"); // 只读取是否右侧的布尔值。
        group = owner.getDeclaredMethod("b", item); // 获取独立、组首、组中或组末枚举。
        styles = owner.getField("c").get(null); // 使用已核实的公开静态单例，不创建宿主业务对象。
        if (body.getReturnType() != View.class || !View.class.isAssignableFrom(container.getReturnType())) throw new NoSuchMethodException(); // 返回类型改变时不尝试改其他控件。
        if (!owner.isInstance(styles) || self.getReturnType() != boolean.class || group.getReturnType() != style || !style.isEnum()) throw new NoSuchMethodException(); // 禁止误用同名方法。
    }

    static void install(ClassLoader loader, Class<?> owner, Class<?> style) throws Exception { // 仅由通过版本和偏好检查的模块入口调用。
        Class<?> content = loader.loadClass("com.tencent.mobileqq.aio.msg.TextMsgContent"); // 锁定普通文字组件，不拦截全局 View 方法。
        Class<?> row = loader.loadClass("com.tencent.mobileqq.aio.msg.y"); // 只匹配当前构建对应的普通文字行。
        Method bind = content.getDeclaredMethod("f", row); // 该方法在皮肤设置后还会做字体和行距处理。
        Method skin = content.getDeclaredMethod("G", row); // 局部刷新可能只调用该方法而跳过完整绑定。
        if (bind.getReturnType() != void.class || skin.getReturnType() != void.class) throw new NoSuchMethodException(); // 宿主契约不符时整体跳过。
        TextBubbleAdapter hook = new TextBubbleAdapter(loader, owner, style, content, bind); // 两条路径共用嵌套计数和首次诊断。
        Unhook first = XposedBridge.hookMethod(bind, hook); // 先安装完整绑定回调，暂不处理显示。
        if (first == null) throw new IllegalStateException(); // 没有成功回执时不安装另一半。
        try { // 保证第二个回调失败时不会残留可用的半套适配。
            if (XposedBridge.hookMethod(skin, hook) == null) throw new IllegalStateException(); // 缺少换肤路径时不启用。
            hook.ready = true; // 允许两条路径在主线程同步处理最终状态。
        } finally { // 发生异常也检查注册状态。
            if (!hook.ready) first.unhook(); // 撤回未成对的注册，不改变宿主方法的结果。
        }
        hook.observeGroups(loader, row); // 在普通文字绑定可用后才追加混排断组保护。
        TotEntry.log("普通文字绑定和换肤接口就绪，等待收发控件。"); // 注册成功与实际应用分开报告。
    }

    private void observeGroups(ClassLoader loader, Class<?> textType) { // 混排保护独立安装，失败仍可使用 TIM 的原始分组。
        try { // 只匹配此版 TIM 处理单个原生分组的方法。
            Class<?> processor = loader.loadClass("com.tencent.tim.aio.msglist.c"); // 不观察其他页面或通用列表。
            Method finish = processor.getDeclaredMethod("e", List.class); // 宿主会复用这份临时列表，必须在清空前观察。
            if (finish.getReturnType() != List.class) throw new NoSuchMethodException(); // 返回类型改变时不猜测替代方法。
            Unhook watch = XposedBridge.hookMethod(finish, new XC_MethodHook() { // 不改分组方法的参数、返回值或原生标记。
                private final AtomicBoolean warned = new AtomicBoolean(); // 防止异常组在滚动时反复输出日志。

                @Override // 列表消费后可能为空，只在方法进入时同步检查。
                protected void beforeHookedMethod(MethodHookParam param) { // 不把临时列表移交其他线程。
                    if (!(param.args[0] instanceof List<?>)) return; // 非正常输入交还宿主处理。
                    try { // 只依据相邻对象是否属于普通文字 UI 类型裁剪接缝。
                        edges.observe((List<?>) param.args[0], textType); // 不读取文字、身份字段、时间值或其他会话数据。
                    } catch (RuntimeException | LinkageError error) { // 宿主列表异常时不得阻断原生分组。
                        if (warned.compareAndSet(false, true)) TotEntry.log("无法核对文字分界：" + error.getClass().getSimpleName()); // 不记录行对象及内容。
                    }
                }
            });
            if (watch == null) throw new IllegalStateException(); // 未取得注册回执不能宣称分界检测已启用。
            TotEntry.log("文字分界检测已就绪，跨类型消息下接沿用 TIM 分组。"); // 只报告能力状态，不报告出现过何种消息。
        } catch (Exception | LinkageError error) { // 混排检测不可用时保持已成功注册的文字回调。
            TotEntry.log("文字分界接口不可用，沿用 TIM 分组：" + error.getClass().getSimpleName()); // 区分原生分组回退和整个模块失效。
        }
    }

    @Override // 在最外层绑定或独立换肤前恢复旧样式。
    protected void beforeHookedMethod(MethodHookParam param) { // 先清理上一条，随后由 TIM 写入新的原生基线。
        if (!ready || Looper.myLooper() != Looper.getMainLooper()) return; // 注册未完成或异步预处理时不读写主线程绑定状态。
        if (!depth.enter(param.thisObject)) return; // 同一组件的内层回调只计数，不重复还原；其他组件仍可独立换肤。
        try { // 清理失败也不能阻止原生绑定。
            for (int i = waiting.size() - 1; i >= 0; i--) { // 只在最外层重绑前逆序回收，避免嵌套换肤误撤本轮。
                Late late = waiting.get(i); // 取一份尚未到期的任务。
                Object owner = late.ticket.owner.get(); // 只在比较期间临时持有组件。
                if (owner == null || owner == param.thisObject) late.stop(); // 即使旧轮正文尚为空也必须使其排队任务失效。
            }
            TextBinding.reset(param.thisObject); // 去除旧行的字体下限、内缩和测量监听。
        } catch (RuntimeException | LinkageError error) { // 仅记录异常类型。
            if (!failed) TotEntry.log("文字重绑还原失败：" + error.getClass().getSimpleName()); // 不输出异常内容。
            failed = true; // 限制同一异常重复提示。
        }
    }

    @Override // 同时处理完整绑定收尾和独立皮肤刷新。
    protected void afterHookedMethod(MethodHookParam param) { // 在本组件最外层收尾，处理完成后再释放深度。
        if (Looper.myLooper() != Looper.getMainLooper()) return; // 异步路径没有配对登记，不能触碰主线程计数。
        Object content = param.thisObject; // 仅按组件身份配对，不用消息行作为索引。
        try { // 所有提前返回和异常都必须经过退出逻辑。
            if (!ready || !depth.outermost(content)) return; // 内层完整绑定和换肤都留给最外层统一安装。
            if (param.hasThrowable() || param.args[0] == null) return; // 不覆盖绑定失败或空行的宿主状态。
            first(content, param.args[0], !bind.equals(param.method)); // 只有真实最外层回调能创建一轮等待，内嵌换肤不重复排队。
        } catch (Exception | LinkageError error) { // 不将反射细节或消息内容带到日志。
            if (!failed) TotEntry.log((bind.equals(param.method) ? "普通文字绑定" : "普通文字换肤") + "适配异常：" + error.getClass().getSimpleName()); // 区分失败入口，不记录正文。
            failed = true; // 防止异常刷屏。
        } finally { // 无论宿主失败、适配失败还是正常返回都配对退出。
            depth.exit(content); // 仅在本组件最外层返回后释放其身份，不干扰其他组件。
        }
    }

    private View target(Object content, View text) throws Exception { // 首次绑定和迟到复查共用同一条正文至选择框的定位规则。
        View target = text; // 优先采用实际正文控件的背景。
        Drawable inner = text.getBackground(); // 缓存本轮底图引用，不读取显示内容。
        if ((inner == null || emptyColor(inner)) && text.getParent() instanceof LinearLayout parent) { // 透明占位与没有内层背景均可能由中间层实际绘制。
            Object outer = container.invoke(content); // 只沿明确的正文到选择框路径核验。
            if (outer != null && parent != outer && parent.getParent() == outer && parent.getBackground() != null) target = parent; // 绝不替换外层选择框。
        }
        return target; // 只返回实际文字控件或已确认的直接承载层。
    }

    private void first(Object content, Object row, boolean skin) throws Exception { // 只从宿主的真实绑定或独立换肤入口启动等待。
        View text = (View) body.invoke(content); // 获取当前文字控件，不调用读取文字的接口。
        if (text == null) { // 组件存在并不代表正文已经创建。
            defer(content, row, null, true); // 用空绑定票据等待真实正文和可接管的静态底图。
            return; // 无控件时不伪造占位绑定。
        }
        View surface = target(content, text); // 在写入之前确定此次真实承载层。
        Drawable before = surface.getBackground(); // 只允许原先确实缺图的观察绑定升级，不能把动态皮肤视作空底。
        boolean vacant = before == null || emptyColor(before); // 无图和标准透明色占位都可能晚于正文返回。
        apply(content, row, text, surface, null); // 同步安装原有样式或登记只读观察绑定。
        TextBinding bound = TextBinding.find(content); // 只给刚才交付的同一正文和目标登记等待。
        if (bound == null || bound.text != text || bound.target != surface) return; // 安装失败或发生换绑时不借用另一轮结果。
        boolean missing = vacant && bound.box == null; // 未接管且起初确实缺图时才能走迟到安装分支。
        if (missing || (skin && !ChatRows.currentText(bound))) defer(content, row, bound, missing); // 独立换肤已装配则不再补交，空底仍需等待实图。
    }

    private void defer(Object content, Object row, TextBinding bound, boolean missing) { // 每个组件仅由一次真实回调建立一张弱身份票据。
        Late late = new Late(new TextTicket<>(content, row, bound, missing)); // 区分原先无绑定和原绑定已回收，不能混用两种空值。
        waiting.add(late); // 先登记，确保投递失败也能统一撤销。
        late.schedule(); // 只投递最近的一个检查点，不批量占用主线程队列。
    }

    private final class Late implements Runnable { // 任务只持有适配器和弱票据，不捕获控件、消息或原始参数。
        private final TextTicket<TextBinding> ticket; // 同一张票据贯穿所有检查，绝不借用后来登记的绑定。
        private final long start = SystemClock.uptimeMillis(); // 从真实回调时开始计算，不因正文出现而延长。

        Late(TextTicket<TextBinding> ticket) { // 为这一轮建立独立的可取消回调身份。
            this.ticket = ticket; // 只持有传入的弱引用集合。
        }

        private void stop() { // 换绑、过期、成功和异常共用同一清理路径。
            ticket.cancel(); // 即使回调已经出队也不能再次通过身份检查。
            waiting.remove(this); // 仅移除自身，不撤销同一组件后来创建的任务。
            main.removeCallbacks(this); // 取消主线程尚未执行的投递。
        }

        private void schedule() { // 主线程拥堵时跳过错过的检查点，禁止集中追赶。
            long delay = ticket.nextDelay(SystemClock.uptimeMillis() - start); // 只消耗本次宿主绑定的时间预算。
            if (delay < 0 || !main.postDelayed(this, delay)) stop(); // 票据失效、窗口到期或队列拒绝时不再等待。
        }

        @Override // 主线程按本轮票据重新查询正文，绝不调用宿主绑定或换肤方法。
        public void run() { // 排队期间组件、消息和视图均可能被回收复用。
            if (Looper.myLooper() != Looper.getMainLooper()) return; // 异常线程不读取控件或主线程索引。
            Object content = ticket.owner.get(); // 仅在本次回调栈临时持有组件。
            Object row = ticket.item.get(); // 只用于同一消息的对象身份校验和装饰交接。
            try { // 宿主方法失效时终止本轮，不把异常带到主线程循环。
                if (SystemClock.uptimeMillis() - start <= 2600 && ticket.matches(content, row, TextBinding.find(content)) && check(content, row)) { // 长时间挂起、撤销和换绑后不能写入。
                    schedule(); // 仅尚未满足条件的同一轮检查可续排。
                    return; // 正常续排不移除刚刚登记的任务。
                }
            } catch (Exception | LinkageError ignored) { // 查询或样式失败交还宿主，不重复尝试有副作用的安装。
            }
            stop(); // 成功、失效或异常都释放本轮队列和弱引用。
        }

        private boolean check(Object content, Object row) throws Exception { // 返回真只表示仍需等待，不代表已成功安装。
            TextBinding bound = ticket.expected.get(); // 绑定缺失只允许发生在最初没有正文的分支。
            View text = (View) body.invoke(content); // 每个检查点都读组件此刻的实际正文，不沿用旧控件猜测。
            if (text == null) return true; // 正文尚未创建，不在其他行查找替代控件。
            if (bound != null && bound.text != text) return false; // 同一组件已换正文时终止旧轮。
            if (!ChatRows.sameItem(text, row)) return true; // 等待当前普通文字实际挂入同一项的行根。
            if (!ticket.matches(content, row, TextBinding.find(content))) return false; // 行归属查询期间发生换绑则不再动作。
            if (ticket.missing) { // 只有起初无正文或空底的绑定允许迟到安装。
                View surface = target(content, text); // 透明正文的直接承载层也可能在此时才建立。
                Drawable candidate = surface.getBackground(); // 后到的图层必须通过和补图一致的静态白名单。
                if (eligible(text, surface, candidate)) { // 空底、动态、按压或着色期间不撤销现有观察绑定。
                    apply(content, row, text, surface, this); // 只进入本模块的安装逻辑，不回到首次入口创建第二轮等待。
                    return false; // 本轮最多发起一次迟到安装。
                }
            }
            if (bound == null) return true; // 只有真实正文和静态底图同时就绪才创建迟到绑定。
            if (bound.target != text && text.getParent() != bound.target) return true; // 原容器尚未接回正文时禁止交付旧锚点。
            if (!interactiveFree(text, bound.target)) return true; // 不在交互期间重装行装饰。
            boolean decorated = ChatRows.currentText(bound); // 整行回调可能已经成功接住独立换肤结果。
            if (body.invoke(content) != text || !ChatRows.sameItem(text, row) || !ticket.matches(content, row, TextBinding.find(content))) return false; // 真实正文、当前消息与绑定必须同时保持不变。
            if (ticket.offer(decorated)) ChatRows.text(row, bound); // 已成功的换肤最多补交一次，不拆绑定、不再套样式。
            return ticket.missing; // 只读观察绑定交付后仍可等待静态底图，已接管的换肤到此结束。
        }

        private boolean accept(Object content, Object row, View text, View surface, Drawable candidate) throws Exception { // 计算完分组和主题后再提交，避免提前拆掉仍有效的观察绑定。
            TextBinding bound = TextBinding.find(content); // 只在本次同步提交期间持有现有绑定。
            if (!ticket.missing || !ticket.matches(content, row, bound) || (bound != null && (bound.box != null || bound.text != text))) return false; // 严禁把已接管的正文当作空底再次安装。
            if (body.invoke(content) != text || target(content, text) != surface || !ChatRows.sameItem(text, row)) return false; // 必须仍是这一项的同一个正文和同一个承载层。
            if (!eligible(text, surface, candidate) || !ticket.matches(content, row, TextBinding.find(content))) return false; // 图层、交互或登记变化时保留原观察绑定。
            if (bound != null) TextBinding.reset(content); // 确认静态图已到才撤销本轮只读绑定及其旧装饰。
            return body.invoke(content) == text && target(content, text) == surface && ChatRows.sameItem(text, row) && eligible(text, surface, candidate) && ticket.owner.get() == content && ticket.item.get() == row && TextBinding.find(content) == null; // 清理期间若重入、换图、换项或出现新绑定则停止写入。
        }
    }

    private static boolean interactiveFree(View text, View surface) { // 同时保护正文、底板和直接选择框的交互状态。
        if (!idle(surface) || (surface != text && !idle(text))) return false; // 动画、着色、禁用和按压状态一律等待。
        return !(surface.getParent() instanceof View parent) || !(parent.isPressed() || parent.isSelected() || parent.isActivated()); // 外层可能单独承担长按及多选反馈。
    }

    private static boolean eligible(View text, View target, Drawable candidate) { // 迟到安装不能把透明、动态或自定义皮肤当作原生静态图。
        return candidate != null && target.getBackground() == candidate && interactiveFree(text, target) && Color.alpha(surface(candidate)) == 255 && candidate.getAlpha() == 255; // 同一对象仍在且确认为不透明静态矩形才可提交。
    }

    private void apply(Object content, Object row, View text, View target, Late retry) throws Exception { // 只安装本模块样式，不在此处开新一轮正文补查。
        boolean outgoing = (boolean) self.invoke(row); // 每次重绑重新确定收发方向。
        int side = outgoing ? 1 : 0; // 供两侧独立的首次诊断使用。
        boolean night = HostPalette.night(text.getContext()); // 在检查透明度前读取应用内主题，引用与文字使用同一来源。
        int key = side + (night ? 2 : 0); // 每种方向及主题独立判断，不复用上一条消息的配色。
        Drawable old = target.getBackground(); // 保留宿主原图，重绑时仅恢复本次覆盖的对象。
        int source = surface(old); // 完全透明也用作不支持的动态和自定义图层的哨兵值。
        Appearance appearance = Appearance.current(); // 记录生成底色与圆角时的配置身份，用户保存新外观后不再补旧图。
        int fill = HostPalette.standardFill(outgoing, night, source); // 只为已验证的标准静态矩形放行夜间接收叠色。
        ColorStateList tint = target.getBackgroundTintList(); // 主题可能在 View 上单独提供颜色，状态列表仍属于宿主。
        boolean fixedTint = tint != null && !outgoing && night && !tint.isStateful() && Color.alpha(tint.getDefaultColor()) != 0; // 仅在深色接收侧暂时解除可见的静态着色。
        if (Color.alpha(fill) != 255 || (tint != null && !fixedTint)) { // 图片、空底、状态色和未适配皮肤不能强制重绘。
            if (retry != null) return; // 复核时已改为受保护皮肤，保留原观察绑定，禁止重复登记。
            String reason = old == null ? "没有底图" : tint != null && !fixedTint ? "保留宿主着色" : "透明、动态或未识别背景 " + old.getClass().getSimpleName(); // 仅报告 UI 类型，不输出行信息。
            if (!skipped[key]) TotEntry.log((outgoing ? "发送" : "接收") + (night ? "深色" : "浅色") + "正文跳过换色：" + reason); // 跳过原因与主题来源分开呈现。
            skipped[key] = true; // 不逐条记录消息。
            TextBinding observed = new TextBinding(content, row, target, text, BubblePosition.SINGLE, null, null); // 不改原生皮肤，仍按该组件身份跟踪当前文字视图；组位由聊天行独立查询。
            ChatRows.text(row, observed); // 与成功换色的文字共用重绑和撤销路径，不遗漏无底图的表情行。
            return; // 保留原生字体、内距及背景。
        }
        BubblePosition original = BubblePosition.from(group.invoke(styles, row)); // 保留 TIM 对换人、时间和独立消息的判断。
        BubblePosition position = edges.resolve(row, original); // 原生下接在图片、表情前仍画无尾圆角；原生单条和组尾绝不补连。
        float density = target.getResources().getDisplayMetrics().density; // 使用当前窗口密度而非模块设置页的密度。
        BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 复用工厂的分组外距，额外计算可测量的正文留白。
        if (box == null) return; // 无有效像素时不得只改变文字。
        ShapeDrawable bubble = ClassicBubble.create(outgoing, fill, BubbleTheme.radiusPx(density), position, source); // 保留换色前的宿主原底，复用时仍按当前主题选色。
        LayerDrawable background = new LayerDrawable(new Drawable[]{bubble}); // 不照搬旧图层四边的 10 dp 内缩。
        background.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 只留纵向间距，物理尾侧空间由正文内距承担。
        if (retry != null && !retry.accept(content, row, text, target, old)) return; // 只有同轮真实正文收到静态底图后才移交原绑定。
        View surfaceView = target; // 恢复闭包只持有本轮的控件和样式快照，不捕获消息行。
        TextBinding.Recovery<Drawable> recovery = new TextBinding.Recovery<>(old, background); // 让后写检查与解绑共用同一份可更新的原图记录。
        Padding prior = new Padding(surfaceView); // 保存四边、方向与静态着色，避免换肤时沿用旧值。
        Runnable pending = null; // 字体调整完成但监听尚未登记时，由创建方负责撤回。
        Runnable ink = null; // 字色和底板必须成对恢复，即使本行没有安装其他装饰。
        TextBinding installed = null; // 区分登记中断和行级附加处理失败，避免重复还原。
        boolean padded = false; // 写内距中途失败时四边可能不完整，不能只按最终值识别。
        try { // 先处理可能自带内距的背景，再写最终排版。
            surfaceView.setBackground(background); // 只替换本次实际承担背景的那一层。
            if (fixedTint) surfaceView.setBackgroundTintList(null); // 换掉原图后再解开静态着色，原图自身不被清空。
            surfaceView.setPadding(box.left, box.top, box.right, box.bottom); // 以绝对四边写入本次分组对应的间距。
            padded = true; // 此后只有仍匹配模块值的内距才允许撤销。
            try { // 原生字号能力与底图识别相互独立。
                pending = TextMetrics.apply(surfaceView, text, box); // 文字适配内部会在失败时撤销自身的部分写入。
            } catch (Exception | LinkageError issue) { // 快速文字或自动字号的能力不足不应让底色失效。
                if (!nativeFont) TotEntry.log("保留原生文字度量，气泡继续生效：" + issue.getClass().getSimpleName()); // 不记录文案和异常消息。
                nativeFont = true; // 只限制提示，不阻止后续控件正常调整。
            }
            ink = HostPalette.recolor(text, fill); // 按实际已经安装的底色调整前景，不再等整行附加回调。
            Runnable restoreInk = ink; // 捕获本次成功的前景恢复动作。
            Runnable undo = pending; // 只向重绑回调交付本次实际成功的恢复动作。
            installed = new TextBinding(content, row, surfaceView, text, position, box, () -> { // 登记成功后恢复责任移交给当前绑定。
                try { // 即使某个文字属性无法恢复，也继续交还背景和内距。
                    restoreInk.run(); // 优先交还原始颜色状态表。
                    if (undo != null) undo.run(); // 独立恢复字号、行高和行距。
                } finally { // 分别核对背景和内距，避免只换图后遗留上一条的间距。
                    prior.restore(surfaceView, recovery.original(), recovery.applied, box, false); // 只撤回仍属本轮的属性，交还最后一次接管前的原生底图。
                }
            });
            ChatRows.text(row, TextBinding.find(content)); // 登记完成后同步交付本次行和绑定，不额外保留消息行。
            installed.watch(recovery, binding -> repair(binding, recovery, appearance, night, density, outgoing, fill)); // 仅接管成功才启用有限复查，闭包不捕获行、组件或控件。
        } catch (Exception | Error failure) { // 字体、监听登记或行级附加处理失败时撤销已完成的部分。
            try { // 清理失败只作为补充信息，不覆盖原失败原因。
                if (installed != null) { // 已登记的绑定必须先清理行级附加内容和监听。
                    if (TextBinding.find(content) == installed) TextBinding.reset(content); // 保证不会误撤后来接管此组件的新绑定。
                } else { // 登记尚未成功，没有绑定可以代为执行恢复。
                    try { // 字体调整内部失败时已经自行回退，只有成功返回的操作需要执行。
                        if (ink != null) ink.run(); // 登记失败时仍须撤销已经完成的改色。
                        if (pending != null) pending.run(); // 登记阶段失败也恢复字号、行距和高度。
                    } finally { // 字体清理异常不能让底图和内距继续残留。
                        prior.restore(surfaceView, old, background, box, !padded); // 兼容背景或内距写到一半即失败的情况。
                    }
                }
            } catch (RuntimeException | Error cleanup) { // 继续向外报告最初引起回退的异常。
                if (cleanup != failure) failure.addSuppressed(cleanup); // 附加清理错误时防止异常自引用。
            }
            throw failure; // 交给外层输出一次脱敏诊断。
        }
        if (!applied[key]) TotEntry.log((outgoing ? "发送" : "接收") + (night ? "深色" : "浅色") + (fill == source ? "正文同色换形" : "正文已换色换形") + (pending == null ? "，沿用原生行高。" : "，已调整行高。")); // 报告实际完成的操作。
        applied[key] = true; // 不记录之后每一条消息。
        if (!grouped && position != BubblePosition.SINGLE) { // 一次确认宿主确实交付了分组样式。
            grouped = true; // 不记录后续分组或消息顺序。
            TotEntry.log("检测到 TIM 连续消息分组，已按组内位置绘制。"); // 便于区分只收到单条与绘制未命中。
        }
    }

    private static boolean idle(View view) { // 正文及实际底板都要让出按压、选中、禁用和动画状态。
        if (!view.isShown() || !view.isEnabled() || view.isPressed() || view.isSelected() || view.isActivated() || view.isFocused()) return false; // 不把交互反馈识别为宿主回写。
        return !view.isInLayout() && view.getAlpha() == 1f && view.getAnimation() == null && view.getBackgroundTintList() == null; // 不在布局中写图，不解除后加的透明度、动画或着色。
    }

    private static void repair(TextBinding binding, TextBinding.Recovery<Drawable> recovery, Appearance appearance, boolean night, float density, boolean outgoing, int fill) { // 只修复本轮已接管的底图，不重放宿主绑定或文字排版。
        View view = binding.target; // 只检查初次确认过的正文或直接容器，不另找替代控件。
        Drawable candidate = view.getBackground(); // 保存这次实际看到的后写对象，提交时再核对身份。
        if (candidate == recovery.applied || candidate == null || !idle(view)) return; // 正常显示、撤去底图及交互中的控件均不写入。
        if (view != binding.text) { // 中间容器只在正文仍为透明占位时继续承载气泡。
            Drawable inner = binding.text.getBackground(); // 不触碰后来由正文自己接管的皮肤。
            if (!idle(binding.text) || (inner != null && !emptyColor(inner))) return; // 正文有独立背景或正被操作时保留两层原状。
        }
        if (view.getParent() instanceof View parent && (parent.isPressed() || parent.isSelected() || parent.isActivated())) return; // 外层选择框可能独自承担长按和多选反馈。
        int source = surface(candidate); // 复用首次接管的静态图层白名单，拒绝状态图、滤镜、自定义形状和多层皮肤。
        if (Color.alpha(source) != 255 || candidate.getAlpha() != 255) return; // 延迟检查比首次绑定更保守，不能把淡入过程误当作夜间静态叠色。
        if (HostPalette.night(binding.text.getContext()) != night || Appearance.current() != appearance) return; // 宿主昼夜或用户配置变化后交由真正换肤处理。
        if (view.getResources().getDisplayMetrics().density != density || HostPalette.standardFill(outgoing, night, source) != fill) return; // 不复用旧窗口尺寸或与本轮字色不匹配的底色。
        if (recovery.applied.getCallback() != null && recovery.applied.getCallback() != view) return; // 原模块图层已交给其他控件时不抢回其绘制回调。
        Padding keep = new Padding(view); // 保留此刻的相对方向、昵称顶部和时钟底部留位，不重新套用初始内距。
        boolean current = binding.current(); // 最后核对主线程、组件登记、父链、当前消息及行装饰身份。
        if (!recovery.claim(candidate, view.getBackground(), current)) return; // 身份核查期间再次换图或额度耗尽时不写入，也不替换恢复基线。
        try { // 换图可能由系统自动套用图层自带的内距。
            view.setBackground(recovery.applied); // 原样放回本轮图层，不改文字、字体、着色和业务状态。
            if (!keep.matches(view) && binding.current() && view.getBackground() == recovery.applied) keep.write(view); // 仅系统改动四边且仍属本轮时复原，避免无效重排。
        } catch (RuntimeException | LinkageError failure) { // 部分写入失败时也必须保留宿主随后换上的其他图层。
            if (binding.current() && view.getBackground() == recovery.applied) keep.restore(view, candidate, recovery.applied, binding.box, true); // 只回退刚才的补图和伴随的内距变化。
            throw failure; // 由本轮观察器结束剩余投递，不让故障循环触发。
        }
    }

    private static final class Padding { // 保存四边及其坐标模式，不持有控件、组件或行对象。
        private final ColorStateList tint; // 记录本次换图前的着色对象，重绑时不覆盖宿主新设置的颜色。
        private final boolean relative; // 区分起止方向内距与物理左右内距。
        private final int first; // 相对模式为起始侧，绝对模式为左侧。
        private final int top; // 保存上方内距。
        private final int last; // 相对模式为结束侧，绝对模式为右侧。
        private final int bottom; // 保存下方内距。

        Padding(View view) { // 保存当前内距而不是从 Drawable 推算控件的设置。
            tint = view.getBackgroundTintList(); // 保存原生着色引用而非改写共享列表。
            relative = view.isPaddingRelative(); // 先确认模式，避免恢复时丢失布局方向语义。
            first = relative ? view.getPaddingStart() : view.getPaddingLeft(); // 按原坐标系记录第一侧。
            top = view.getPaddingTop(); // 上方不受布局方向影响。
            last = relative ? view.getPaddingEnd() : view.getPaddingRight(); // 保留原始起止关系，兼容方向切换。
            bottom = view.getPaddingBottom(); // 下方内距与上方独立保存。
        }

        private boolean matches(View view) { // 比较背景写入前后的真实内距，方向模式变化也必须识别。
            if (relative != view.isPaddingRelative() || top != view.getPaddingTop() || bottom != view.getPaddingBottom()) return false; // 先核对坐标语义和上下预留空间。
            return first == (relative ? view.getPaddingStart() : view.getPaddingLeft()) && last == (relative ? view.getPaddingEnd() : view.getPaddingRight()); // 左右两侧沿用原坐标系比较。
        }

        private void write(View view) { // 原样交还四边和方向设置。
            if (relative) view.setPaddingRelative(first, top, last, bottom); // 起止侧继续随宿主布局方向变化。
            else view.setPadding(first, top, last, bottom); // 物理内距不因文字方向镜像。
        }

        void restore(View view, Drawable original, Drawable applied, BubbleLayout box, boolean partial) { // 必须在换回原背景之前判定内距归属。
            boolean ownBackground = view.getBackground() == applied; // 宿主已经换图时不得用旧图覆盖。
            boolean ownPadding = !view.isPaddingRelative() && view.getPaddingLeft() == box.left && view.getPaddingTop() == box.top && view.getPaddingRight() == box.right && view.getPaddingBottom() == box.bottom; // 只接管仍与模块绝对四边完全一致的内距。
            if (tint != null && view.getBackgroundTintList() == null && ownBackground) view.setBackgroundTintList(tint); // 只在模块底图和清空状态同时保留时还原。
            if (!ownBackground) { // 换图与改内距是两个独立操作。
                if (ownPadding) write(view); // 宿主仅更换背景时仍需撤回旧行内距。
                return; // 保留宿主的新图和已经重设的内距。
            }
            Padding keep = partial || ownPadding ? this : new Padding(view); // 已改内距先另存，避免换回原图时被其自带内距覆盖。
            try { // 先还原本次覆盖的背景对象。
                view.setBackground(original); // 不修改原图的共享内容。
            } finally { // 即使原图带有内距或写入异常，也尝试交还选定的四边。
                keep.write(view); // 仅在模块仍持有内距或写入未完时使用绑定前的快照。
            }
        }
    }

    private static boolean emptyColor(Drawable background) { // 只有普通无状态透明占位才能越过正文层查找实际背景。
        return background.getClass() == ColorDrawable.class && !background.isStateful() && background.getColorFilter() == null && Color.alpha(((ColorDrawable) background).getColor()) == 0; // 动画和自定义背景保留在原处。
    }

    private static int surface(Drawable drawable) { // 透明值表示不支持，绝不将选择器或图片拍平成纯色。
        if (!plain(drawable)) return Color.TRANSPARENT; // 拒绝空值、状态与滤镜，纯色自身的叠色另交主题分支。
        Drawable base = drawable; // 非图层形式的纯色矩形可直接检查。
        if (drawable.getClass() == LayerDrawable.class) { // 不修改涟漪或自定义图层的子类。
            LayerDrawable layers = (LayerDrawable) drawable; // 只读标准图层中的唯一形状。
            if (layers.getNumberOfLayers() != 1) return Color.TRANSPARENT; // 多层可能包含独立装饰或交互反馈。
            base = layers.getDrawable(0); // 取出实际填充，避免按外层亮度猜色。
            if (!plain(base)) return Color.TRANSPARENT; // 独立核验内层形状是否带有动画和交互状态。
        }
        if (base.getClass() == ColorDrawable.class) return ((ColorDrawable) base).getColor(); // 支持不经过 e/g 工厂的直接纯色背景。
        if (base.getClass() == ShapeDrawable.class && ((ShapeDrawable) base).getShape() instanceof ClassicBubble classic) { // 仅模块自身的图形带有原底快照。
            return classic.sourceColor(((ShapeDrawable) base).getPaint().getColor()); // 避免夜间颜色被当作日间原底，同时尊重宿主后续改色。
        }
        if (base.getClass() != GradientDrawable.class) return Color.TRANSPARENT; // 保留位图、气泡挂件及未知皮肤。
        GradientDrawable shape = (GradientDrawable) base; // 检查未经过工厂替换的宿主矩形。
        ColorStateList colors = shape.getColor(); // 渐变底图不提供可用的纯色填充。
        if (shape.getShape() != GradientDrawable.RECTANGLE || colors == null || colors.isStateful()) return Color.TRANSPARENT; // 只对标准的静态矩形生效。
        return colors.getDefaultColor(); // 把纯色完整通道交给统一判断，不提前去掉夜间叠色。
    }

    private static boolean plain(Drawable drawable) { // 外层与底图共用同一兼容性边界。
        if (drawable == null || drawable.isStateful() || drawable.getColorFilter() != null) return false; // 动态及受滤镜控制的效果不做静态替换。
        if (drawable.getClass() == ColorDrawable.class) return true; // 纯色 Drawable 的 alpha 就是其颜色通道，稍后按主题和方向判断。
        return drawable.getAlpha() == 255; // 普通矩形或外层的独立透明动画仍须保护。
    }
}

final class TextTicket<B> { // 只保存可撤销的弱身份和有限调度状态，独立于 Android 与宿主框架。
    private static final int[] AT = {32, 120, 360, 720, 1100, 1650, 2400}; // 有限检查覆盖早期挂窗和一秒后到达的原生底图。
    final WeakReference<Object> owner; // 按组件实例撤销，绝不通过值相等匹配。
    final WeakReference<Object> item; // 仅为本轮当前消息保留弱身份。
    final WeakReference<B> expected; // 观察绑定及已接管绑定均不得通过队列保活。
    final boolean missing; // 只有起初无正文或空底才允许进入迟到安装。
    private final boolean absent; // 区分原本无绑定与旧绑定已经被回收。
    private boolean offered; // 已有装饰或已补交都消耗唯一一次交付资格。
    private int next; // 下一次尚未投递的绝对检查点。

    TextTicket(Object content, Object row, B bound, boolean missing) { // 每次真实回调使用独立票据，同组件下一轮不得复用。
        owner = new WeakReference<>(content); // 不通过延迟任务持有组件与窗口。
        item = new WeakReference<>(row); // 不复制消息内容，也不保留强引用。
        expected = new WeakReference<>(bound); // 绑定由其控件监听持有，票据只负责比较。
        absent = bound == null; // 仅初次缺少正文时允许索引为空。
        this.missing = missing; // 已有底图的独立换肤只能补交绑定。
    }

    boolean matches(Object content, Object row, B live) { // 即使同一个组件再次绑定同一项也必须匹配旧轮状态。
        if (content == null || row == null || owner.get() != content || item.get() != row) return false; // 任一端失效、被撤销或换项都禁止继续。
        return absent ? live == null : live != null && expected.get() == live; // 回收过的旧绑定绝不能冒充最初就没有正文的空票据。
    }

    boolean offer(boolean decorated) { // 交付前先锁定本轮唯一机会，防同步重入重复装配。
        if (offered || owner.get() == null || item.get() == null || expected.get() == null) return false; // 空票据、旧票据和重复交付全部拒绝。
        offered = true; // 整行已接住也视为交接完成，后续不因装饰撤销而复活。
        return !decorated; // 只有尚未装配的独立结果需要补交。
    }

    long nextDelay(long elapsed) { // 用单一时间轴限制总投递数，不因补交或迟到而重启。
        if (elapsed < 0 || owner.get() == null || item.get() == null || (!absent && expected.get() == null)) return -1; // 无主任务和异常时钟立即停止。
        while (next < AT.length && AT[next] <= elapsed) next++; // 主线程拥堵时跳过所有过期检查点。
        return next < AT.length ? AT[next++] - elapsed : -1; // 到期后不追发任务。
    }

    void cancel() { // 先清空三方身份，已出队的旧回调也不能通过校验。
        owner.clear(); // 使同一组件重绑前的票据失效。
        item.clear(); // 不再允许本次消息参加归属核对。
        expected.clear(); // 不再允许交接旧文字绑定。
    }
}
