package io.github.lqaqlaaa.tot; // 把普通文字的宿主适配与独立设置页隔离。

import android.content.res.ColorStateList; // 仅从无状态的纯色背景读取底色。
import android.graphics.Color; // 检查背景透明度和亮度，不读取正文。
import android.graphics.drawable.ColorDrawable; // 兼容未经过气泡工厂的纯色底图。
import android.graphics.drawable.Drawable; // 保存宿主原背景，供失败时恢复。
import android.graphics.drawable.GradientDrawable; // 只接纳标准的纯色矩形。
import android.graphics.drawable.LayerDrawable; // 在单层图形上下预留组内或组间空隙。
import android.graphics.drawable.ShapeDrawable; // 识别本模块工厂已交付的气泡。
import android.os.Looper; // 将视图修改限制在主线程。
import android.view.View; // 同时兼容普通文本控件和非 TextView 的快速控件。
import android.widget.LinearLayout; // 仅识别正文与选择框之间的直接容器。
import java.lang.reflect.Method; // 初始化时缓存宿主已核实的 UI 方法，不遍历消息对象。
import java.util.List; // 仅在 TIM 提交分组之前同步检查相邻项的控件类型。
import java.util.concurrent.atomic.AtomicBoolean; // 为可能跨线程的分组观察限制首次失败提示。
import de.robv.android.xposed.XC_MethodHook; // 同时跟随完整绑定和独立换肤。
import de.robv.android.xposed.XposedBridge; // 成对安装两个范围明确的 UI 回调。

final class TextBubbleAdapter extends XC_MethodHook { // 全进程复用方法信息，不持有列表行、消息或界面引用。
    private final TextRunEdges edges = new TextRunEdges(); // 只按弱身份记录与非文字行相邻的断点，不持有聊天列表。
    private final Method bind; // 完整绑定在换肤后还会更新字体，须等最外层返回。
    private final Method body; // m 返回宿主当前使用的文字控件。
    private final Method container; // k 仅用于界定选择容器的边界，本身不改。
    private final Method self; // 根据当前行的布尔方向选择左右，不取发送者信息。
    private final Method group; // 复用 TIM 已有的同人分组结果。
    private final Object styles; // 只保留宿主无参样式工具的单例。
    private final ThreadLocal<Integer> depth = new ThreadLocal<>(); // 只计数同线程嵌套绑定，不跨行保留状态。
    private final boolean[] applied = new boolean[4]; // 日夜收发分别报告，换肤不沿用首次状态。
    private final boolean[] skipped = new boolean[2]; // 每侧只报告一次特殊背景，避免滚动时重复记录。
    private boolean failed; // 只记录首个回调异常，不打印异常消息或堆栈。
    private boolean grouped; // 仅确认是否实际收到过连续样式，不记录消息次序。
    private volatile boolean ready; // 两个回调都注册成功后才允许处理 UI。

    private TextBubbleAdapter(ClassLoader loader, Class<?> owner, Class<?> style, Class<?> content, Method bind) throws Exception { // 在注册前一次核对读操作的签名。
        Class<?> item = loader.loadClass("com.tencent.mobileqq.aio.msg.AIOMsgItem"); // 只把宿主的行基类用于匹配 UI 参数类型。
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
            TotEntry.log("文字与非文字行的分界检测已就绪。"); // 只报告能力状态，不报告出现过何种消息。
        } catch (Exception | LinkageError error) { // 混排检测不可用时保持已成功注册的文字回调。
            TotEntry.log("文字分界接口不可用，沿用 TIM 分组：" + error.getClass().getSimpleName()); // 区分原生分组回退和整个模块失效。
        }
    }

    @Override // 在最外层绑定或独立换肤前恢复旧样式。
    protected void beforeHookedMethod(MethodHookParam param) { // 先清理上一条，随后由 TIM 写入新的原生基线。
        if (Looper.myLooper() != Looper.getMainLooper()) return; // 异步预处理禁止修改 Android 控件。
        Integer count = depth.get(); // 判断是否已经处于完整绑定中。
        if (bind.equals(param.method)) depth.set(count == null ? 1 : count + 1); // 配对记录完整绑定嵌套。
        else if (count != null) return; // 完整绑定内部的换肤不能重复恢复。
        try { // 清理失败也不能阻止原生绑定。
            TextBinding.reset(param.thisObject); // 去除旧行的字体下限、内缩和测量监听。
        } catch (RuntimeException | LinkageError error) { // 仅记录异常类型。
            if (!failed) TotEntry.log("文字重绑还原失败：" + error.getClass().getSimpleName()); // 不输出异常内容。
            failed = true; // 限制同一异常重复提示。
        }
    }

    @Override // 同时处理完整绑定收尾和独立皮肤刷新。
    protected void afterHookedMethod(MethodHookParam param) { // 异常路径也先解除绑定计数，不能让后续行一直被跳过。
        if (Looper.myLooper() != Looper.getMainLooper()) return; // 不将延迟任务投递到可能已复用的行。
        Integer count = depth.get(); // 检查当前 G 是否被 f 包含。
        if (bind.equals(param.method)) { // 只有完整绑定配对递减。
            if (count == null || count <= 1) depth.remove(); // 最后一层返回时清理计数。
            else depth.set(count - 1); // 内层完整绑定返回时保留外层的范围。
        } else if (count != null) return; // G 位于完整绑定中时只在 f 收尾应用一次。
        if (!ready || param.hasThrowable() || param.args[0] == null) return; // 不干预注册中、失败或空行。
        try { // 将宿主接口或绘制异常限制在本条 UI 适配内。
            apply(param.thisObject, param.args[0]); // 同步使用本次控件和方向，返回后不保存行对象。
        } catch (Exception | LinkageError error) { // 不将反射细节或消息内容带到日志。
            if (!failed) TotEntry.log("普通文字适配异常，请核对 TIM 版本及其他气泡模块：" + error.getClass().getSimpleName()); // 定位异常属于正文而非工厂。
            failed = true; // 防止异常刷屏。
        }
    }

    private void apply(Object content, Object row) throws Exception { // 只检查宿主已经放好的背景，不重新计算任何会话关系。
        View text = (View) body.invoke(content); // 获取当前文字控件，不调用读取文字的接口。
        boolean outgoing = (boolean) self.invoke(row); // 每次重绑重新确定收发方向。
        int side = outgoing ? 1 : 0; // 供两侧独立的首次诊断使用。
        if (text == null) return; // 尚未创建控件时等待下一次宿主绑定。
        View target = text; // 常规布局的背景就在正文上。
        if (text.getBackground() == null && text.getParent() instanceof LinearLayout) { // 宿主有时将底图和边距交给中间容器。
            LinearLayout parent = (LinearLayout) text.getParent(); // 不扫描兄弟节点或上层列表。
            Object outer = container.invoke(content); // 用实际选择框确认中间容器的归属。
            if (outer != null && parent != outer && parent.getParent() == outer) target = parent; // 严禁替换选择框和独立前景。
        }
        Drawable old = target.getBackground(); // 保留本次宿主设置的背景，避免将共享图层直接染色。
        int source = surface(old); // 只接受标准不透明纯色和本模块自己的图形。
        if (Color.alpha(source) != 255 || target.getBackgroundTintList() != null) { // 复杂皮肤和选择状态应保留宿主的配套边距。
            if (!skipped[side]) TotEntry.log((outgoing ? "发送" : "接收") + (old == null ? "正文没有主背景，保留原布局。" : "正文为特殊或有状态背景，保留原布局。")); // 区分找不到底图和皮肤保护。
            skipped[side] = true; // 仅限制跳过日志，不阻止后续正常行生效。
            return; // 不在不确定的控件上仅改变字号或边距。
        }
        BubblePosition original = BubblePosition.from(group.invoke(styles, row)); // 保留 TIM 对换人、时间和独立消息的判断。
        BubblePosition position = edges.resolve(row, original); // 只移除已确认跨越非文字行的连接，不增加宿主未给出的连接。
        float density = target.getResources().getDisplayMetrics().density; // 使用当前窗口密度而非模块设置页的密度。
        BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 复用工厂的分组外距，额外计算可测量的正文留白。
        if (box == null) return; // 无有效像素时不得只改变文字。
        boolean night = HostPalette.night(target.getContext()); // 跟随 TIM 应用内主题而非仅系统模式。
        int fill = HostPalette.fill(outgoing, night, source); // 保留正文、链接和选区颜色。
        ShapeDrawable bubble = ClassicBubble.create(outgoing, fill, BubbleTheme.radiusPx(density), position); // 新建独立形状，避免复用上条消息的方向和尾部。
        LayerDrawable background = new LayerDrawable(new Drawable[]{bubble}); // 不照搬旧图层四边的 10 dp 内缩。
        background.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 只留纵向间距，物理尾侧空间由正文内距承担。
        int left = target.getPaddingLeft(); // 保存宿主左内距，仅在本次失败时恢复。
        int top = target.getPaddingTop(); // 保存宿主上内距，不作为新值的计算基数。
        int right = target.getPaddingRight(); // 保存宿主右内距，避免失败后残留尾侧补偿。
        View surfaceView = target; // 闭包仅捕获已选定的视图，不持有行数据。
        int bottom = target.getPaddingBottom(); // 保存宿主下内距以成组恢复。
        try { // 背景可能自带 padding，因此先写背景再定最终内距。
            target.setBackground(background); // 只替换本次实际承担背景的那一层。
            target.setPadding(box.left, box.top, box.right, box.bottom); // 将留白纳入控件测量，让换行与高度计算使用同一可用宽度。
            Runnable undo = TextMetrics.apply(target, text, box); // 按实际字体行框统一可见高度并保存原值。
            new TextBinding(content, target, text, position, box, () -> { // 在下一条消息绑定前成组恢复控件。
                try { // 尺寸与背景分开恢复，避免一个失败阻断另一个。
                    undo.run(); // 撤销字号、行距和最小尺寸覆盖。
                } finally { // 宿主已换图时不得把旧背景覆盖回来。
                    if (surfaceView.getBackground() == background) { // 只撤销本次写入的独立图层。
                        surfaceView.setBackground(old); // 先交还原始 Drawable。
                        surfaceView.setPadding(left, top, right, bottom); // 再恢复底图可能改写的四边内距。
                    }
                }
            });
        } catch (Exception | LinkageError error) { // 非预期的宿主控件拒绝写入时恢复原布局。
            target.setBackground(old); // 先还原宿主背景对象，不改动其共享内容。
            target.setPadding(left, top, right, bottom); // 恢复更换背景之前记录的实际内距。
            throw error; // 交给外层输出一次脱敏诊断。
        }
        int key = side + (night ? 2 : 0); // 同一方向的日夜模式分别去重。
        if (!applied[key]) TotEntry.log((outgoing ? "发送" : "接收") + (night ? "夜间" : "日间") + (fill == source ? "正文底色不变，已调整轮廓和行高。" : "正文已改色并调整轮廓和行高。")); // 同色不冒充改色。
        applied[key] = true; // 不记录之后每一条消息。
        if (!grouped && position != BubblePosition.SINGLE) { // 一次确认宿主确实交付了分组样式。
            grouped = true; // 不记录后续分组或消息顺序。
            TotEntry.log("检测到 TIM 连续消息分组，已按组内位置绘制。"); // 便于区分只收到单条与绘制未命中。
        }
    }

    private static int surface(Drawable drawable) { // 透明值表示不支持，绝不将选择器或图片拍平成纯色。
        if (!plain(drawable)) return Color.TRANSPARENT; // 拒绝空值、动态状态、滤镜或动画中的透明底图。
        Drawable base = drawable; // 非图层形式的纯色矩形可直接检查。
        if (drawable.getClass() == LayerDrawable.class) { // 不修改涟漪或自定义图层的子类。
            LayerDrawable layers = (LayerDrawable) drawable; // 只读标准图层中的唯一形状。
            if (layers.getNumberOfLayers() != 1) return Color.TRANSPARENT; // 多层可能包含独立装饰或交互反馈。
            base = layers.getDrawable(0); // 取出实际填充，避免按外层亮度猜色。
            if (!plain(base)) return Color.TRANSPARENT; // 内层也必须完全不透明且无动态状态。
        }
        if (base.getClass() == ColorDrawable.class) return ((ColorDrawable) base).getColor(); // 支持不经过 e/g 工厂的直接纯色背景。
        if (base.getClass() == ShapeDrawable.class && ((ShapeDrawable) base).getShape() instanceof ClassicBubble) return ((ShapeDrawable) base).getPaint().getColor(); // 允许本模块工厂结果进入正文测量步骤。
        if (base.getClass() != GradientDrawable.class) return Color.TRANSPARENT; // 保留位图、气泡挂件及未知皮肤。
        GradientDrawable shape = (GradientDrawable) base; // 检查未经过工厂替换的宿主矩形。
        ColorStateList colors = shape.getColor(); // 渐变底图不提供可用的纯色填充。
        if (shape.getShape() != GradientDrawable.RECTANGLE || colors == null || colors.isStateful()) return Color.TRANSPARENT; // 只对标准的静态矩形生效。
        return colors.getDefaultColor(); // 调用方再次检查实际填充是否完全不透明。
    }

    private static boolean plain(Drawable drawable) { // 外层与底图共用同一兼容性边界。
        return drawable != null && !drawable.isStateful() && drawable.getAlpha() == 255 && drawable.getColorFilter() == null; // 保留状态反馈、透明动画及滤镜。
    }
}
