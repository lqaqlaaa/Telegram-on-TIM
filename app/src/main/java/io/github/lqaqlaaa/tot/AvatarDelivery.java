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

        Mark(ImageView view, WeakReference<Object> owner, Class<?> graphic) { // 在宿主设置新目标之前记录原有身份。
            ticket = owner; // 只保留当前同步行签发的弱票据。
            photo = new WeakReference<>(view); // 允许离窗后正常回收。
            previous = new WeakReference<>(view.getTag(TARGET)); // 读取的只是目标对象引用，不解析任何业务字段。
            Drawable prior = view.getDrawable(); // 原生填充前只取一次旧载体，确保弱引用与票据指向同一实例。
            old = new WeakReference<>(prior); // 不强持有头像，不把旧图直接用作来源。
            reset = prior != null && prior.getClass() == graphic ? AvatarReset.watch(prior) : null; // 不登记占位、未知子类或没有旧图的控件。
        }

        void retire() { // 新请求、离窗或错误使本轮失效。
            if (reset != null) reset.retire(); // 即使控件已回收或被新轮接管，旧回调也不能再提交证据。
            ImageView view = photo.get(); // 弱键消失时不再需要操作视图。
            if (view == null || ACTIVE.get(view) != this) return; // 旧回调不得清除已接管该控件的新凭证。
            ACTIVE.remove(view); // 先撤销资格，防止清理期间发生重入。
            view.removeOnAttachStateChangeListener(this); // 不给回收后的模板保留监听。
        }

        @Override // 入窗时只请求常规绘制，不改动原生显隐。
        public void onViewAttachedToWindow(View view) { // 预取阶段可能已收到图层。
            if (ACTIVE.get(view) == this) view.getRootView().postInvalidateOnAnimation(); // 让轨道在首个可见帧重新确认来源。
        }

        @Override // 回收的旧视图不能继续提供头像。
        public void onViewDetachedFromWindow(View view) { // 切走页面或移出列表即撤销凭证。
            retire(); // 重新绑定时必须取得本次请求自己的交付信号。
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
            TotEntry.log("长组头像观察已就绪，复用头像需先确认旧层清空，再核对本轮写图与有效图层。"); // 区分观察器注册与实际绘制。
        } catch (Exception | LinkageError error) { // 保留普通组首头像链路。
            installed = null; // 即使框架撤销异常也不能让残留回调访问行或控件。
            undo(fourth); // 先撤回清层回调。
            undo(third); // 再停止接收更新唤醒。
            undo(second); // 撤回写图观察。
            undo(first); // 最后撤回填充入口。
            warn(); // 不输出任何请求、图片或身份信息。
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

    private void recordEmpty(AvatarReset ticket, Object value) throws IllegalAccessException { // 兼容清层在后台执行，仅接触引用及线程安全集合的空状态。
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
                if (ticket != null) param.setObjectExtra(EXTRA, ticket); // 不为无关的头像登记新票。
                return; // 清层线程不访问视图、行栈和主线程弱索引。
            }
            if (!fill.equals(param.method) || Looper.myLooper() != Looper.getMainLooper()) return; // 只有主线程填充允许获取图片控件。
            if (!(image.invoke(param.thisObject) instanceof ImageView view) || view.getId() != SenderHeader.AVATAR_IMAGE) return; // 拒绝非模板图片。
            Mark previous = ACTIVE.get(view); // 本次填充必须先废弃上一轮凭证。
            if (previous != null) previous.retire(); // 旧目标后到也不允许重新接管。
            WeakReference<Object> ticket = ChatRows.avatarTicket(param.args[1]); // 只比较本次行栈中的消息对象。
            if (ticket == null || !(view.getParent() instanceof View box) || box.getVisibility() != View.INVISIBLE) return; // 仅为宿主主动隐藏的接收行准备候选。
            mark = new Mark(view, ticket, layers.getDeclaringClass()); // 以本轮消息和控件签发旧载体的独立观察票。
            recordEmpty(mark.reset, mark.old.get()); // 保留填充前已为空的证据，不能从读取失败推断为空。
            param.setObjectExtra(EXTRA, mark); // 将凭证绑定到这一次原生回调，重入时互不覆盖。
            ACTIVE.put(view, mark); // 先登记以兼容填充期间同步写图。
            view.addOnAttachStateChangeListener(mark); // 离窗即撤销，即使宿主未触发下一次填充。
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
                if (!param.hasThrowable() && param.getObjectExtra(EXTRA) instanceof AvatarReset ticket) recordEmpty(ticket, param.thisObject); // 正常返回且实见空层仅证明旧图失效。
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
                if (current == mark.old.get()) recordEmpty(mark.reset, current); // 保留填充返回时已清空的直接证据。
                return; // 填充完成本身不代表图片已显示。
            }
            if (param.hasThrowable()) return; // 排除失败的写图和图层更新。
            Object object = write.equals(param.method) ? param.args[0] : param.thisObject; // 只取绘制对象，不读取更新参数。
            if (!(object instanceof Drawable value) || value.getClass() != layers.getDeclaringClass()) return; // 排除特殊占位及非普通头像。
            if (!(value.getCallback() instanceof ImageView view) || view.getDrawable() != value) return; // 必须已被同一个原生图片视图接收。
            Mark mark = ACTIVE.get(view); // 仅跟踪当前行确实发起过的请求。
            if (mark == null || mark.photo.get() != view) return; // 跳过其他页面或已撤销的控件。
            if (write.equals(param.method)) { // 只有实际交付回调可签发写入方证明。
                if (view.getTag(TARGET) != param.thisObject) return; // 拒绝迟到的其他绑定目标。
                checking = mark; // 若后续空层读取异常则撤回本轮，不沿用部分写图证据。
                mark.writer = new WeakReference<>(param.thisObject); // 强制绘制和点击时复核写图者。
                mark.delivered = new WeakReference<>(value); // 绝不复制、重设或存储图片数据。
                if (mark.old.get() == value) recordEmpty(mark.reset, value); // 写图时仍为空也可作证，真正使用前另查非空。
            }
            if (view.isAttachedToWindow()) view.getRootView().postInvalidateOnAnimation(); // 隐藏槽自身可能不刷新，通知列表重做上一帧的资格判断。
        } catch (Exception | LinkageError error) { // 观察故障不修改原生结果。
            if (checking != null) checking.retire(); // 反射或控件异常时使本轮不完整的交付失效。
            warn(); // 固定诊断不包含用户数据。
        }
    }

    static boolean ready(View row, View bubble, View avatar) { // 使用前逐次核实真实交付，不能只在首次布局验证。
        AvatarDelivery probe = installed; // 只接受完整安装的观察器。
        if (probe == null || Looper.myLooper() != Looper.getMainLooper() || avatar == null) return false; // 不能在非界面线程推测输入状态。
        try { // 布局变动时优先拒绝使用不确定的来源。
            if (!(avatar.findViewById(SenderHeader.AVATAR_IMAGE) instanceof ImageView view) || view.getParent() != avatar || !view.isAttachedToWindow()) return false; // 必须为挂窗外框的直接图片子项。
            Mark mark = ACTIVE.get(view); // 同一图片在两次填充之间只能有一份凭证。
            if (mark == null || mark.photo.get() != view || mark.request == null || mark.writer == null || mark.delivered == null) return false; // 三阶段未齐全不得补位。
            if (!ChatRows.avatarOwner(row, bubble, mark.ticket) || ACTIVE.get(view) != mark || !ChatRows.contains(row, avatar)) return false; // 换项或重入后立即放弃旧图。
            Drawable current = view.getDrawable(); // 只临时核对当前控件正在呈现的绘制对象。
            if (current == null || current.getCallback() != view || view.getTag(TARGET) != mark.request.get()) return false; // 绑定目标失效或对象已转交时停止绘制。
            if (current == mark.old.get() && (mark.reset == null || !mark.reset.observed())) return false; // 同一旧载体必须在本轮亲眼观察到空集合，旧票和清层通知本身均不足。
            return AvatarProof.accepts(mark.previous.get(), mark.request.get(), mark.writer.get(), mark.delivered.get(), current, probe.populated(current)); // 同一新目标、同一实际交付和非空图层缺一不可。
        } catch (Exception | LinkageError error) { // 签名、字段或视图异常不影响原生路径。
            warn(); // 降级只报告一次。
            return false; // 让列表保留原本可用的头像。
        }
    }
}
