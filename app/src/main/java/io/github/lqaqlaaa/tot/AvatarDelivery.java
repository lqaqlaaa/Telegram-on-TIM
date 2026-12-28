package io.github.lqaqlaaa.tot; // 只为 TIM 4050 的连续接收行提供额外的原生头像来源。

import android.content.Context; // 校验头像组件的原生填充签名。
import android.graphics.drawable.Drawable; // 只比较原生绘制对象及其回调归属，不读取像素。
import android.os.Looper; // 所有视图及行索引只允许在主线程访问，清层票据可跨线程。
import android.view.View; // 校验本行控件和挂窗状态。
import android.widget.ImageView; // 校验 TIM 交付原生图像的目标。
import java.lang.ref.WeakReference; // 避免持有消息、头像对象或已经离开的页面。
import java.lang.reflect.Field; // 只检查已核实的图层集合是否为空。
import java.lang.reflect.Method; // 按已验证签名解析填充、写图、清层及更新方法。
import java.util.List; // 对应原生图层更新接口，不访问参数内容。
import java.util.WeakHashMap; // 仅按真实图片控件登记本轮凭证。
import java.util.concurrent.CopyOnWriteArrayList; // 4050 的原生可绘制图层采用此集合。
import de.robv.android.xposed.XC_MethodHook; // 只观察原生显示步骤的进入与退出。
import de.robv.android.xposed.XposedBridge; // 注册精确的 TIM 组件方法，不拦截系统 ImageView。

final class AvatarDelivery extends XC_MethodHook { // 有效凭证同时要求行、请求目标、写图对象和非空图层一致。
    private static final int TARGET = 0x7f092bed; // 由 ViewBindTarget.a 登记本次绑定对象，不写入此标签。
    private static final String EXTRA = "io.github.lqaqlaaa.tot.avatar.turn"; // 每次回调独立存入填充凭证或进入清层前的票据，重入不共用。
    private static final String OUTER = EXTRA + ".outer"; // 同步重入时分别保存外层加载和当前调用的凭证。
    private final ThreadLocal<AvatarReset.Load> loading = new ThreadLocal<>(); // 仅在 z 内识别当前线程实际执行的原生加载。
    private static final WeakHashMap<ImageView, Mark> ACTIVE = new WeakHashMap<>(); // 仅保留仍可达的控件弱键，值也不强持有控件。
    private static volatile AvatarDelivery installed; // 四个观察点全部注册后才启用，失败仍可使用原生组首。
    private static boolean warned; // 控制诊断频率，避免在滚动期间重复输出。
    private final Method fill, image, write, update, clear; // 依次为填充、取控件、写图、更新通知和旧层清空。
    private final Field layers; // 仅读取集合是否为空，不遍历图层。

    private static final class Mark implements View.OnAttachStateChangeListener { // 每个凭证只覆盖一条当前接收消息的头像请求。
        final WeakReference<Object> ticket; // 与行适配器共享同一个弱消息票据。
        final WeakReference<ImageView> photo; // 只允许创建凭证时核实的图片控件。
        final WeakReference<Object> previous; // 旧目标即使仍留在标签里也不能视为本次请求。
        final WeakReference<Drawable> old; // 只用于拒绝复用中的旧图，不用于绘制。
        WeakReference<Object> request, writer; // 记录填充返回时的目标与真正执行写入的对象。
        WeakReference<Drawable> delivered; // 记录原生交付身份而不复制头像。
        final AvatarReset reset; // 只有已核实的原生旧载体才登记弱票，直接观察和清层回调共用同轮证据。
        AvatarReset.Stamp written; // 复用载体实际写入之前所在的加载和清层轮次。
        boolean suspended; // 离窗后不允许使用，只有同一请求重挂并通过实际归属检查才能复用。

        Mark(ImageView view, WeakReference<Object> owner, Class<?> graphic) { // 在宿主设置新目标之前记录原有身份。
            ticket = owner; // 只保留当前同步行签发的弱票据。
            photo = new WeakReference<>(view); // 允许离窗后正常回收。
            previous = new WeakReference<>(view.getTag(TARGET)); // 读取的只是目标对象引用，不解析任何业务字段。
            Drawable prior = view.getDrawable(); // 原生填充前只取一次旧载体，确保弱引用与票据指向同一实例。
            old = new WeakReference<>(prior); // 不强持有头像，不把旧图直接用作来源。
            reset = prior != null && prior.getClass() == graphic ? AvatarReset.watch(prior) : null; // 不登记占位、未知子类或没有旧图的控件。
        }

        void retire() { // 新请求、身份丢失或错误使本轮永久失效。
            if (reset != null) reset.retire(); // 即使控件已回收或被新轮接管，旧回调也不能再提交证据。
            ImageView view = photo.get(); // 弱键消失时不再需要操作视图。
            if (view == null || ACTIVE.get(view) != this) return; // 旧回调不得清除已接管该控件的新凭证。
            ACTIVE.remove(view); // 先撤销资格，防止清理期间发生重入。
            view.removeOnAttachStateChangeListener(this); // 不给回收后的模板保留监听。
        }

        @Override // 入窗时只请求常规绘制，不改动原生显隐。
        public void onViewAttachedToWindow(View view) { // 预取阶段可能已收到图层。
            if (ACTIVE.get(view) != this) return; // 防止旧监听在同一分发快照中唤醒新绑定。
            if (suspended && (request == null || request.get() == null || request.get() != view.getTag(TARGET) || ticket.get() == null)) { // 重挂时仍须是原任务、原控件和存活行票。
                retire(); // 已换图的回收项不能沿用本票。
                return; // 等待新一轮真实填充。
            }
            suspended = false; // 仅恢复参与资格，绘制和每个触摸仍逐次检查实际行与当前图层。
            view.getRootView().postInvalidateOnAnimation(); // 原行无重绑地返回窗口时也主动唤醒轨道。
        }

        @Override // RecyclerView 暂存同一行后可能直接挂回，期间没有新的填图回调。
        public void onViewDetachedFromWindow(View view) { // 只保存弱身份凭证，不保留可绘制资格、图像或热区。
            suspended = true; // 即使离窗过程中仍能查到父链，也不得继续提供头像。
            if (request == null || request.get() == null || request.get() != view.getTag(TARGET) || ticket.get() == null) retire(); // 已换目标、未绑定或丢失行身份时立即撤销。
        }
    }

    private AvatarDelivery(ClassLoader loader) throws Exception { // 限定本版本确认过的三类原生 UI 对象。
        Class<?> component = loader.loadClass("com.tencent.mobileqq.aio.msglist.holder.component.avatar.AIOAvatarContentComponent"); // 区分聊天头像与其他图片组件。
        Class<?> item = loader.loadClass("com.tencent.mobileqq.aio.msg.AIOMsgItem"); // 按真实消息项签名定位填充入口。
        Class<?> target = loader.loadClass("com.tencent.qqnt.avatar.impl.core.ViewBindTarget"); // 只接受绑定到原生视图的写入。
        Class<?> graphic = loader.loadClass("com.tencent.mobileqq.proavatar.QQProAvatarDrawable"); // 不把 URL 占位或普通图标作为头像。
        fill = component.getDeclaredMethod("v2", Context.class, item); // 只观察本次实际发起的头像填充。
        image = component.getMethod("V1"); // 使用 4050 已公开的图片视图访问器。
        write = target.getDeclaredMethod("l", Drawable.class); // 在原生 setImageDrawable 执行后核实其结果。
        update = graphic.getDeclaredMethod("o", List.class); // 异步图层更新只用作重绘通知，不能用布尔返回值断言有图。
        clear = graphic.getDeclaredMethod("x", loader.loadClass("com.tencent.qqnt.avatar.fetch.c")); // 4050 更换请求时先清空旧层，再开始加载；不读取参数。
        if (clear.getReturnType() != void.class || !java.lang.reflect.Modifier.isPrivate(clear.getModifiers()) || java.lang.reflect.Modifier.isStatic(clear.getModifiers())) throw new NoSuchMethodException(); // 只观察已核实的私有实例入口。
        layers = graphic.getDeclaredField("g"); // 4050 实际执行 clear 与 addAll 的 UI 图层集合。
        if (fill.getReturnType() != void.class || image.getReturnType() != View.class || write.getReturnType() != void.class) throw new NoSuchMethodException(); // 方法契约变化时停止额外观察。
        if (update.getReturnType() != boolean.class || layers.getType() != CopyOnWriteArrayList.class) throw new NoSuchFieldException(); // 不搜索未知字段或猜测图像来源。
        layers.setAccessible(true); // 仅对已确认的应用自有 UI 字段检查空状态。
    }

    static void install(ClassLoader loader) { // 只从受版本与总开关门控的行适配器调用。
        Unhook first = null, second = null, third = null, fourth = null; // 保存全部已获句柄，任何阶段失败都按相反顺序撤回。
        try { // 缺少额外头像能力时不影响其他聊天功能。
            AvatarDelivery probe = new AvatarDelivery(loader); // 先核实全部签名及字段再注册。
            first = XposedBridge.hookMethod(probe.fill, probe); // 取得本次行绑定中的实际头像请求。
            if (first == null) throw new IllegalStateException(); // 未成功观察填充时拒绝后续观察。
            second = XposedBridge.hookMethod(probe.write, probe); // 核实真实交付目标。
            if (second == null) throw new IllegalStateException(); // 无法核对写图者时不再安装后续观察。
            third = XposedBridge.hookMethod(probe.update, probe); // 保留异步图层更新对原生重绘的唤醒。
            if (third == null) throw new IllegalStateException(); // 不把缺少更新通知的观察器交给轨道。
            fourth = XposedBridge.hookMethod(probe.clear, probe); // 补上同步清空和重填都发生在两次视图检查之间的情况。
            if (fourth == null) throw new IllegalStateException(); // 清层入口不可用也要撤销前三处注册。
            installed = probe; // 发布前任何回调都不允许修改候选索引。
            TotEntry.log("长组头像基础观察已就绪，等待当前行真实写图与有效图层。"); // 基本能力不等于同图复用已经可用。
        } catch (Exception | LinkageError error) { // 保留普通组首头像链路。
            installed = null; // 即使框架撤销异常也不能让残留回调访问行或控件。
            undo(fourth); // 先撤回清层回调。
            undo(third); // 再停止接收更新唤醒。
            undo(second); // 撤回写图观察。
            undo(first); // 最后撤回填充入口。
            warn(); // 不输出任何请求、图片或身份信息。
            return; // 基础观察失败不得单独安装额外加载判断。
        }
        installed.observeReuse(loader); // 基础观察独立发布，额外观察失败时不影响清空再填路径。
    }

    private final class Reuse extends XC_MethodHook { // 只把 4050 同一任务内的原生请求判断与随后主线程写图关联。
        private final Method run, start; // 两个观察点必须同时存在，不以单独一次加载或回调放行。
        private final Field owner; // 仅比对原生任务所属的加载目标实例，不访问请求内容。
        private final ThreadLocal<Object> active = new ThreadLocal<>(); // 在同步任务栈内辨别写入方，完成即释放，不跨线程持有控件。
        private volatile boolean enabled; // 两点都成功注册后才允许接收回调。

        Reuse(ClassLoader loader) throws ReflectiveOperationException { // 精确核对当前版本任务类型，不扫描其它类或业务字段。
            Class<?> base = loader.loadClass("com.tencent.qqnt.avatar.impl.core.AbsAvatarLoader"); // 原生加载目标的直接基类。
            Class<?> task = loader.loadClass(base.getName() + "$loadAvatarByUid$$inlined$Runnable$1"); // 仅限普通头像加载任务，不接入其他图片。
            run = task.getDeclaredMethod("run"); // 本次同步加载包围请求判断，写入方由该任务唯一确定。
            owner = task.getDeclaredField("this$0"); // 只取所属对象引用，不取任务的任何业务参数。
            start = layers.getDeclaringClass().getDeclaredMethod("z", Context.class, clear.getParameterTypes()[0]); // z 由原生决定清空重装或复用现层，绝不改写分支。
            if (!Runnable.class.isAssignableFrom(task) || owner.getType() != base || !base.isAssignableFrom(write.getDeclaringClass())) throw new NoSuchFieldException(); // 拒绝无法对应到写图目标的任务。
            if (run.getReturnType() != void.class || start.getReturnType() != void.class || java.lang.reflect.Modifier.isStatic(start.getModifiers())) throw new NoSuchMethodException(); // 签名不符仅禁用额外复用。
            owner.setAccessible(true); // 仅开放当前版本已核实的任务所属引用。
        }

        void register() { // 额外观察注册失败不影响原有四个必需观察点。
            Unhook first = null, second = null; // 失败时按安装逆序移除本次句柄。
            try { // 未发布时即使有回调到达也不写入凭证。
                first = XposedBridge.hookMethod(run, this); // 取得本次加载的同步边界。
                if (first == null) throw new IllegalStateException(); // 无法辨认任务时不接收请求判断。
                second = XposedBridge.hookMethod(start, this); // 只观察原生对已登记载体的选择。
                if (second == null) throw new IllegalStateException(); // 不发布只装了一半的观察器。
                enabled = true; // 两个回调此后才有资格为本轮签发复用证据。
            } finally { // 任一注册异常均先清理再交上层降级。
                if (!enabled) { // 失败路径不保留额外的宿主回调。
                    undo(second); // 先撤回请求判断。
                    undo(first); // 再撤回任务边界。
                }
            }
        }

        @Override // 加载可能在工作线程运行，禁止在这里访问行索引和控件。
        protected void beforeHookedMethod(MethodHookParam param) { // 不检查请求参数、消息或图像内容。
            if (!enabled || installed != AvatarDelivery.this) return; // 未完整安装或已停用时不接收任何票据。
            if (run.equals(param.method)) { // 任务可以重入，外层写入者只保留到内层同步退出。
                param.setObjectExtra(EXTRA, active.get()); // 本次调用独立保存上层上下文。
                active.remove(); // 即使字段读取异常，内层也不能冒用外层目标。
                try { // 仅在当前调用栈内强持有任务本身已经持有的加载目标。
                    Object writer = owner.get(param.thisObject); // 比较对象身份，不读目标内部数据。
                    if (write.getDeclaringClass().isInstance(writer)) active.set(writer); // 其他加载器不能代表聊天头像写图者。
                } catch (IllegalAccessException | RuntimeException ignored) { // 无归属的加载不能进入同图沿用路径。
                    warn(); // 不输出原生字段、对象或参数。
                }
                return; // 任务本身不代表完成请求判断。
            }
            param.setObjectExtra(OUTER, loading.get()); // 嵌套加载时保存上层，未登记的内部调用也必须隔离。
            loading.remove(); // 查询期间不能冒用外层凭证。
            AvatarReset ticket = AvatarReset.current(param.thisObject); // 只观察当前绑定已登记的旧载体。
            if (ticket == null) return; // 其他页面或没有旧图的首次加载无需额外票据。
            try { // 只读取线程安全集合的空状态，不能以反射失败冒充空层。
                if (!(layers.get(param.thisObject) instanceof CopyOnWriteArrayList<?> values)) { // 原生容器不符合签名时取消旧图资格。
                    ticket.retire(); // 只有新绑定才能重新登记。
                    return; // 不把未知状态报告为清空。
                }
                AvatarReset.Load turn = ticket.begin(param.thisObject, active.get(), !values.isEmpty()); // 记录加载目标和原生调用之前的状态。
                if (turn != null) param.setObjectExtra(EXTRA, turn); // 返回时只允许完成本轮，不能重新按图找票。
                if (turn != null) loading.set(turn); // 内部清层只认包围自己的本次加载实例。
            } catch (IllegalAccessException | RuntimeException ignored) { // 后台读取异常时不保留旧图资格。
                ticket.retire(); // 在途回调也不能复活该票。
                warn(); // 仅报告观察能力降级。
            }
        }

        @Override // z 正常返回后还要等同一写入者的 l 回调和当前行检查。
        protected void afterHookedMethod(MethodHookParam param) { // 不在工作线程接触宿主视图或消息。
            if (!enabled || installed != AvatarDelivery.this) return; // 跳过注册阶段的回调。
            if (run.equals(param.method)) { // 无论任务成功还是抛错都要结束本轮作用域。
                Object previous = param.getObjectExtra(EXTRA); // 只恢复同一线程上被嵌套任务暂存的外层引用。
                if (previous == null) active.remove(); // 线程池复用时不能带出旧写入方。
                else active.set(previous); // 外层同步任务继续使用自己的目标。
                return; // 任务结束不代表图片交付成功。
            }
            if (param.getObjectExtra(OUTER) instanceof AvatarReset.Load outer) loading.set(outer); // 内层判断结束后恢复同一线程的外层加载。
            else loading.remove(); // 任务异常、未登记或正常结束均不把旧加载带到下一次调用。
            if (!(param.getObjectExtra(EXTRA) instanceof AvatarReset.Load turn)) return; // 不接收未登记或已失效载体。
            try { // 正常返回且同一载体的有效图层仍在才可证明原生沿用。
                turn.end(param.thisObject, !param.hasThrowable(), populated((Drawable) param.thisObject)); // 进入过 x 的切换请求仍然必须实见清空。
            } catch (IllegalAccessException | RuntimeException ignored) { // 读取异常时该次加载保持未完成。
                warn(); // 不读取异常内容。
            }
        }
    }

    private void observeReuse(ClassLoader loader) { // 此补充分支的签名变化不能使原有真实交付失效。
        try { // 只在四个必需观察点完成安装后尝试扩展。
            new Reuse(loader).register(); // 成功后由框架持有同一个双点观察器。
            TotEntry.log("长组头像：已接入原生同图沿用判断，仍须核对本次任务、行和真实写图。"); // 只报告能力，不冒充已经绘制。
        } catch (Exception | LinkageError ignored) { // 不支持本版本扩展时沿用原本更保守的交付条件。
            TotEntry.log("长组头像：未确认原生沿用路径，同一载体仍需实见旧层清空。"); // 区分复用观察降级与基本观察失败。
        }
    }

    private static void undo(Unhook hook) { // 单处撤销失败不能阻止继续回收其他观察点。
        if (hook == null) return; // 未取得句柄时无需操作。
        try { // 安装失败时已经关闭总入口。
            hook.unhook(); // 仅移除本模块刚注册的回调。
        } catch (RuntimeException | LinkageError ignored) { // 对框架异常保留已停用状态，由安装失败分支统一报告。
        }
    }

    private static synchronized void warn() { // 清层线程和主线程共用一次固定降级提示。
        if (warned) return; // 避免预绘制频繁打印。
        warned = true; // 当前进程后续相同情况不重复报告。
        TotEntry.log("长组头像的本轮交付无法核实，保留已可见的原生头像来源。"); // 不虚报替代来源已成功显示。
    }

    private void recordEmpty(AvatarReset.Stamp ticket, Object value) throws IllegalAccessException { // 先捕获调用所属戳，再读线程安全集合并提交实测结果。
        if (ticket == null || value == null || value.getClass() != layers.getDeclaringClass()) return; // 未登记或未知载体不能作为清空证据。
        if (layers.get(value) instanceof CopyOnWriteArrayList<?> list) ticket.finish(value, list.isEmpty()); // 只认同轮同实例的实测空集合，字段缺失、异常或非空均不算。
    }

    private boolean populated(Drawable value) throws IllegalAccessException { // 只判断受支持的原生图层容器是否非空。
        if (value == null || value.getClass() != layers.getDeclaringClass()) return false; // 其他占位或未知子类一律不接管。
        return layers.get(value) instanceof CopyOnWriteArrayList<?> list && !list.isEmpty(); // 不取元素、像素、账号或任何图层内容。
    }

    @Override // 原生填充之前签发当前行的候选资格。
    protected void beforeHookedMethod(MethodHookParam param) { // 不读取任何图层回调的列表内容。
        if (installed != this) return; // 只响应签名全部核实且已经发布的观察器。
        Mark mark = null; // 安装控件监听或索引失败时仍可撤销本轮弱票。
        try { // 任意校验失败都不修改 TIM 的调用参数和结果。
            if (clear.equals(param.method)) { // 此分支必须先于主线程限制，清层不一定在界面线程执行。
                AvatarReset ticket = AvatarReset.current(param.thisObject); // 在原生清层开始前冻结当时的票据，不访问参数或控件。
                if (ticket != null) { // 在清层动作发生前先排除原生沿用分支。
                    AvatarReset.Stamp stamp = ticket.clearing(loading.get()); // 使用实际包围 x 的加载，而不是票据上最后开始的任务。
                    if (stamp != null) param.setObjectExtra(EXTRA, stamp); // 在原生调用前固定清层轮次，旧回调不能给新加载置位。
                }
                return; // 清层线程不访问视图、行栈和主线程弱索引。
            }
            if (write.equals(param.method)) { // 必须在写图前锁定轮次，防止原生写图过程重入新加载。
                AvatarReset ticket = AvatarReset.current(param.args[0]); // 仅核实已登记的旧载体，不取图像内容。
                if (ticket != null) param.setObjectExtra(EXTRA, ticket.writing(param.thisObject)); // 加载者不符或判断尚未完成时不签发。
                return; // 写图是否真正到达控件仍由返回回调独立核实。
            }
            if (!fill.equals(param.method) || Looper.myLooper() != Looper.getMainLooper()) return; // 只有主线程填充允许获取图片控件。
            if (!(image.invoke(param.thisObject) instanceof ImageView view) || view.getId() != SenderHeader.AVATAR_IMAGE) return; // 拒绝非模板图片。
            Mark previous = ACTIVE.get(view); // 本次填充必须先废弃上一轮凭证。
            if (previous != null) previous.retire(); // 旧目标后到也不允许重新接管。
            WeakReference<Object> ticket = ChatRows.avatarTicket(param.args[1]); // 只比较本次行栈中的消息对象。
            if (ticket == null || !(view.getParent() instanceof View box) || box.getVisibility() != View.INVISIBLE) return; // 仅为宿主主动隐藏的接收行准备候选。
            mark = new Mark(view, ticket, layers.getDeclaringClass()); // 以本轮消息和控件签发旧载体的独立观察票。
            if (mark.reset != null) recordEmpty(mark.reset.stamp(), mark.old.get()); // 先取戳再检查旧层，换轮后本次观察无效。
            param.setObjectExtra(EXTRA, mark); // 将凭证绑定到这一次原生回调，重入时互不覆盖。
            ACTIVE.put(view, mark); // 先登记以兼容填充期间同步写图。
            view.addOnAttachStateChangeListener(mark); // 临时摘挂只暂停资格，换绑先撤销整轮凭证。
        } catch (Exception | LinkageError error) { // 失败仅影响当前候选。
            if (mark != null) mark.retire(); // 首次检查或监听注册失败时不遗留可用票据。
            warn(); // 不向宿主抛出观察异常。
        }
    }

    @Override // 交付可能发生在填充返回之前或之后。
    protected void afterHookedMethod(MethodHookParam param) { // 只核实真实控件的最终状态。
        if (installed != this) return; // 拒绝尚未完成注册或已经停用的回调。
        Mark checking = null; // 后续读图失败时只撤回本次正在核对的候选。
        try { // 未成功交付时一律不授予显示资格。
            if (clear.equals(param.method)) { // 必须与进入时捕获的票对应，不能在返回时重新取新票。
                if (!param.hasThrowable() && param.getObjectExtra(EXTRA) instanceof AvatarReset.Stamp stamp) recordEmpty(stamp, param.thisObject); // 返回时只能使用进入 x 时锁定的加载及清层戳。
                return; // 绝不在后台访问控件、读取请求参数或自行宣布交付完成。
            }
            if (Looper.myLooper() != Looper.getMainLooper()) return; // 其余三种回调只在主线程核对视图。
            if (fill.equals(param.method)) { // 填充返回时将新请求与组件绑定。
                if (!(param.getObjectExtra(EXTRA) instanceof Mark mark)) return; // 跳过不属于中尾候选的普通入口。
                ImageView view = mark.photo.get(); // 重新核实本次回调对应的控件。
                if (view == null || ACTIVE.get(view) != mark) { // 离窗、嵌套换绑或前置登记失败时终止旧轮次。
                    mark.retire(); // 不触碰新票的索引与监听。
                    return; // 原生返回不能复活旧凭证。
                }
                checking = mark; // 仅登记仍有效的当前候选，用于异常清理。
                Object target = view.getTag(TARGET); // 只比较真实注册的 ViewBindTarget 引用。
                if (param.hasThrowable() || target == null || target == mark.previous.get() || image.invoke(param.thisObject) != view) { // 原请求残留或控件已更换均不能算作本次交付。
                    mark.retire(); // 清理失效凭证和监听。
                    return; // 不把旧图作为显示依据。
                }
                mark.request = new WeakReference<>(target); // 之后即使有其他目标写图，也必须与本目标严格相同。
                Drawable current = view.getDrawable(); // 同步写入后再核实控件当前的实际载体。
                if (mark.reset != null && current == mark.old.get()) recordEmpty(mark.reset.stamp(), current); // 读取前先固定当前轮次，跨轮结果自动丢弃。
                return; // 填充完成本身不代表图片已显示。
            }
            if (param.hasThrowable()) return; // 排除失败的写图和图层更新。
            Object object = write.equals(param.method) ? param.args[0] : param.thisObject; // 只取绘制对象，不读取更新参数。
            if (!(object instanceof Drawable value) || value.getClass() != layers.getDeclaringClass()) return; // 排除特殊占位及非普通头像。
            if (!(value.getCallback() instanceof ImageView view) || view.getDrawable() != value) return; // 必须已被同一个原生图片视图接收。
            Mark mark = ACTIVE.get(view); // 仅跟踪当前行确实发起过的请求。
            if (mark == null || mark.photo.get() != view) return; // 跳过其他页面或已撤销的控件。
            if (write.equals(param.method)) { // 只有实际交付回调可签发写入方证明。
                if (view.getTag(TARGET) != param.thisObject || (mark.request != null && mark.request.get() != param.thisObject)) { // 非本轮写图者即使沿用同一载体也可能刚改写显示内容。
                    mark.written = null; // 同时撤销复用载体的加载轮次。
                    mark.writer = null; // 撤销旧的写入证明，等待本轮目标再次实际交付。
                    mark.delivered = null; // 不因图像对象地址未变而继续绘制残图。
                    return; // 其他加载任务不能为当前消息补签。
                }
                checking = mark; // 若后续空层读取异常则撤回本轮，不沿用部分写图证据。
                mark.writer = new WeakReference<>(param.thisObject); // 强制绘制和点击时复核写图者。
                mark.delivered = new WeakReference<>(value); // 绝不复制、重设或存储图片数据。
                mark.written = param.getObjectExtra(EXTRA) instanceof AvatarReset.Stamp stamp ? stamp : null; // 只认写图入口捕获的凭证，不在返回时借新轮次。
                if (mark.old.get() == value && mark.reset != null && mark.written == mark.reset.stamp()) recordEmpty(mark.written, value); // 实测结果只能交还本次原生写图对应的旧载体。
            } else if (!written(mark, view, value)) return; // 异步图层更新不签发写图证明，迟到的旧轮也不能按新图唤醒。
            if (view.isAttachedToWindow()) view.getRootView().postInvalidateOnAnimation(); // 隐藏槽自身可能不刷新，通知列表重做上一帧的资格判断。
        } catch (Exception | LinkageError error) { // 观察故障不修改原生结果。
            if (checking != null) checking.retire(); // 反射或控件异常时使本轮不完整的交付失效。
            warn(); // 固定诊断不包含用户数据。
        }
    }

    private boolean written(Mark mark, ImageView view, Drawable current) throws IllegalAccessException { // 异步更新只有唤醒权，不能冒充新写图。
        if (mark.suspended || mark.request == null || mark.writer == null || mark.delivered == null) return false; // 尚未交付或已经离窗不得补位。
        if (current == null || current.getCallback() != view || view.getDrawable() != current || view.getTag(TARGET) != mark.request.get()) return false; // 复核真实承接者和此刻的请求目标。
        Object writer = mark.writer.get(); // 一次获取同一写图者，用于两组证据的身份核对。
        if (!AvatarProof.accepts(mark.previous.get(), mark.request.get(), writer, mark.delivered.get(), current, populated(current))) return false; // 新请求、写入方、当前图和实际图层缺一不可。
        return current != mark.old.get() || (mark.reset != null && mark.reset.written(mark.written, writer)); // 复用载体必须仍在本次真实写图锁定的加载轮次。
    }

    static boolean ready(View row, View bubble, View avatar) { // 使用前逐次核实真实交付，不能只在首次布局验证。
        AvatarDelivery probe = installed; // 只接受完整安装的观察器。
        if (probe == null || Looper.myLooper() != Looper.getMainLooper() || avatar == null) return false; // 不能在非界面线程推测输入状态。
        try { // 布局变动时优先拒绝使用不确定的来源。
            if (!(avatar.findViewById(SenderHeader.AVATAR_IMAGE) instanceof ImageView view) || view.getParent() != avatar || !view.isAttachedToWindow()) return false; // 必须为挂窗外框的直接图片子项。
            Mark mark = ACTIVE.get(view); // 同一图片在两次填充之间只能有一份凭证。
            if (mark == null || mark.photo.get() != view || mark.request == null || mark.writer == null || mark.delivered == null) return false; // 三阶段未齐全不得补位。
            if (mark.suspended || !ChatRows.avatarOwner(row, bubble, mark.ticket) || ACTIVE.get(view) != mark || !ChatRows.contains(row, avatar)) return false; // 临时摘挂、换项或重入都不能借上次热区。
            if (avatar.getTag() != mark.ticket.get()) return false; // 4050 的 S1 在 v2 后把当前项挂到点击外框，触摸目标也必须属于本消息。
            return probe.written(mark, view, view.getDrawable()); // 与异步更新共用同一套本次写图和实测非空核验。
        } catch (Exception | LinkageError error) { // 签名、字段或视图异常不影响原生路径。
            warn(); // 降级只报告一次。
            return false; // 让列表保留原本可用的头像。
        }
    }
}
