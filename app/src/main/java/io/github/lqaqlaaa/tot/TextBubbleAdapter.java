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
    private final TextRunEdges edges; // 复用宿主行类型区分混排消息和占位，不持有聊天列表。
    private final Method bind; // 完整绑定在换肤后还会更新字体，须等最外层返回。
    private final Method body; // m 返回宿主当前使用的文字控件。
    private final Method container; // k 仅用于界定选择容器的边界，本身不改。
    private final Method self; // 根据当前行的布尔方向选择左右，不取发送者信息。
    private final Method group; // 复用 TIM 已有的同人分组结果。
    private final Object styles; // 只保留宿主无参样式工具的单例。
    private final BindDepth depth = new BindDepth(); // 在主线程按组件身份合并完整绑定与换肤，不吞掉其他组件的回调。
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
            apply(content, param.args[0]); // 安装期间仍保留本层深度，防止同步回调再次登记同一组件。
        } catch (Exception | LinkageError error) { // 不将反射细节或消息内容带到日志。
            if (!failed) TotEntry.log((bind.equals(param.method) ? "普通文字绑定" : "普通文字换肤") + "适配异常：" + error.getClass().getSimpleName()); // 区分失败入口，不记录正文。
            failed = true; // 防止异常刷屏。
        } finally { // 无论宿主失败、适配失败还是正常返回都配对退出。
            depth.exit(content); // 仅在本组件最外层返回后释放其身份，不干扰其他组件。
        }
    }

    private void apply(Object content, Object row) throws Exception { // 只检查宿主已经放好的背景，不重新计算任何会话关系。
        View text = (View) body.invoke(content); // 获取当前文字控件，不调用读取文字的接口。
        boolean outgoing = (boolean) self.invoke(row); // 每次重绑重新确定收发方向。
        int side = outgoing ? 1 : 0; // 供两侧独立的首次诊断使用。
        if (text == null) return; // 尚未创建控件时等待下一次宿主绑定。
        boolean night = HostPalette.night(text.getContext()); // 在检查透明度前读取应用内主题，引用与文字使用同一来源。
        int key = side + (night ? 2 : 0); // 每种方向及主题独立判断，不复用上一条消息的配色。
        View target = text; // 优先采用实际正文控件的背景。
        Drawable inner = text.getBackground(); // 缓存本轮底图引用，不读取显示内容。
        if ((inner == null || emptyColor(inner)) && text.getParent() instanceof LinearLayout parent) { // 透明占位与没有内层背景均可能由中间层实际绘制。
            Object outer = container.invoke(content); // 只沿明确的正文到选择框路径核验。
            if (outer != null && parent != outer && parent.getParent() == outer && parent.getBackground() != null) target = parent; // 绝不替换外层选择框。
        }
        Drawable old = target.getBackground(); // 保留宿主原图，重绑时仅恢复本次覆盖的对象。
        int source = surface(old); // 完全透明也用作不支持的动态和自定义图层的哨兵值。
        int fill = HostPalette.standardFill(outgoing, night, source); // 只为已验证的标准静态矩形放行夜间接收叠色。
        ColorStateList tint = target.getBackgroundTintList(); // 主题可能在 View 上单独提供颜色，状态列表仍属于宿主。
        boolean fixedTint = tint != null && !outgoing && night && !tint.isStateful() && Color.alpha(tint.getDefaultColor()) != 0; // 仅在深色接收侧暂时解除可见的静态着色。
        if (Color.alpha(fill) != 255 || (tint != null && !fixedTint)) { // 图片、空底、状态色和未适配皮肤不能强制重绘。
            String reason = old == null ? "没有底图" : tint != null && !fixedTint ? "保留宿主着色" : "透明、动态或未识别背景 " + old.getClass().getSimpleName(); // 仅报告 UI 类型，不输出行信息。
            if (!skipped[key]) TotEntry.log((outgoing ? "发送" : "接收") + (night ? "深色" : "浅色") + "正文跳过换色：" + reason); // 跳过原因与主题来源分开呈现。
            skipped[key] = true; // 不逐条记录消息。
            TextBinding observed = new TextBinding(content, target, text, BubblePosition.SINGLE, null, null); // 不改原生皮肤，仍按该组件身份跟踪当前文字视图；组位由聊天行独立查询。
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
        View surfaceView = target; // 恢复闭包只持有本轮的控件和样式快照，不捕获消息行。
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
            installed = new TextBinding(content, surfaceView, text, position, box, () -> { // 登记成功后恢复责任移交给当前绑定。
                try { // 即使某个文字属性无法恢复，也继续交还背景和内距。
                    restoreInk.run(); // 优先交还原始颜色状态表。
                    if (undo != null) undo.run(); // 独立恢复字号、行高和行距。
                } finally { // 分别核对背景和内距，避免只换图后遗留上一条的间距。
                    prior.restore(surfaceView, old, background, box, false); // 仅撤回仍属于本次模块写入的属性。
                }
            });
            ChatRows.text(row, TextBinding.find(content)); // 登记完成后同步交付本次行和绑定，不额外保留消息行。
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
