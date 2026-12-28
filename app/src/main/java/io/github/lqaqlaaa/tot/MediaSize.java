package io.github.lqaqlaaa.tot; // 尺寸接管仅供同包的行绑定使用。

import android.graphics.drawable.Drawable; // 仅临时查询图片固有宽高，不留存对象或读取像素。
import android.os.Handler; // 实际绘制结束后再解除窗口放行保护，不在绘制回调中改监听列表。
import android.os.Looper; // 限定安装入口在界面线程。
import android.os.Message; // 使用公开的异步消息在本轮遍历后关闭共享，避免被界面同步屏障延迟。
import android.view.View; // 观察挂窗和实际布局，在离窗时撤销待执行动作。
import android.view.ViewGroup; // 识别容器和原始布局参数，保留宿主外距。
import android.view.ViewTreeObserver; // 只在单图挂窗且待核对尺寸时登记一次预绘制。
import android.widget.ImageView; // 图片与行动画均使用等比居中，不更换内容。
import android.widget.LinearLayout; // 单表情以绘制层外距补偿等比变换后的实占尺寸。
import android.widget.RelativeLayout; // 复制图片的原始定位规则，保留进度层和按钮锚点。
import java.lang.ref.WeakReference; // 等待窗口实绘时只弱持有根视图，不延长聊天页生命周期。
import java.util.ArrayList; // 只跟踪绘制面到本行之间的短路径，不扫描其他分支。
import java.util.WeakHashMap; // 仅弱标记尚未真正出画的窗口，不保留图片、消息或行。

final class MediaSize implements Runnable, View.OnLayoutChangeListener, View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener { // 每次绑定独立核对首帧，撤销逻辑仍由本行持有。
    private static final WeakHashMap<ViewTreeObserver, WindowPass> WAITING = new WeakHashMap<>(); // 每个窗口只登记一轮取消，值不反向持有窗口，真正绘制后才解除。
    private static final Runnable NONE = () -> {}; // 未接管时也允许绑定端统一撤销。
    private static int reported; // 仅按原因限次诊断，不记录媒体尺寸或消息标识。
    private final View target, part; // 时间目标和真正改变尺寸的绘制面可能不是同一层。
    private final ViewGroup row; // 以本行实宽代替全屏宽度，支持分屏及浮窗。
    private final ArrayList<View> path = new ArrayList<>(5); // 仅由行及本次清理动作持有，解绑后没有静态引用。
    private final Runnable pending = () -> resize(false); // 非单图仍按原有动画帧节奏测量，不拦截它们的绘制。
    private final PhotoPass photo; // 仅独立单图拥有测量凭据和两次宿主回写认领机会。
    private View photoRoot; // 固定首次登记的聊天行根，不能跟着同一图片控件换到另一行。
    private ViewTreeObserver observer; // 只保存本次待处理的窗口观察器，退出时按原身份移除。
    private final int dp; // 固定本轮配置，像素随窗口密度重算。
    private final boolean face; // 单系统表情不能用图片缩放方式改变文字跨度。
    private ViewGroup.MarginLayoutParams original, installed; // 原件始终只读，副本身份用于防止复用误还原。
    private ImageView.ScaleType oldType; // 只在确实改过图片缩放方式时记录旧值。
    private int sourceW, sourceH; // 同源的原生尺寸随合法回写更新；双零只表示尚无比例，不能把临时外框记成原图。
    private int frameW, frameH; // 上一次提交的外框像素，避免重复触发布局。
    private int column, lastEdge; // 列宽或密度变化后可重新尝试放大。
    private int capW, capH; // 每个方向只接受一次父容器实测纠偏，防止越量越小。
    private float factor = 1f; // 记录实际写入的统一比例，不能撤销后来的宿主变换。
    private boolean queued, closed; // 合并同帧通知，并拒绝解绑后已经出队的旧回调。
    private boolean abandoned; // 仅标记原行归属失效，不能让正常退让或认领耗尽触发整行重装。

    static Runnable apply(View target) { // RowDecor 只在非引用媒体分支、安装时间之前调用。
        if (target == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 后台预处理不能读取宿主视图。
        MediaSize state = null; // 便于注册部分成功后也能完整撤销。
        try { // 版本差异不能影响时间层或宿主原有绑定。
            int size = Appearance.current().size; // 读取主线提供的统一长边设置，零表示保持原始。
            if (size == 0) return NONE; // 不注册监听、不改布局、不访问图片。
            ViewGroup slot = MediaAnchor.sizeSlot(target); // 排除其他层级的同号缩略图。
            if (slot == null || !(slot.getParent() instanceof ViewGroup row)) return NONE; // 内容槽必须属于当前消息行。
            View part = MediaAnchor.sizePart(target); // 只允许独立照片、行内动画和单个系统表情。
            if (part == null || pixels(size, target.getResources().getDisplayMetrics().density) == 0) return NONE; // 视频、相册及无效设置完全保留原样。
            state = new MediaSize(target, part, row, size); // 在改动前确定唯一绘制面和完整父链。
            for (View view : state.path) view.addOnLayoutChangeListener(state); // 观察首次测量、外壳重排和窗口变窄。
            part.addOnAttachStateChangeListener(state); // 离屏预绑定的控件要在实际挂窗后测量。
            if (part == target) state.resize(true); // 已核实的独立单图先写本次参数，让列表首次测量直接采用目标尺寸。
            state.schedule(); // 已挂窗时同一轮绘制前复核列宽，离屏预取则等挂窗通知。
            return state; // 由行绑定在时间层撤回后同步释放。
        } catch (RuntimeException | LinkageError error) { // 捕获宿主接口变化和不兼容的视图实现。
            if (state != null) state.run(); // 移除已经注册的部分监听。
            notice(1, "媒体尺寸初始化失败，已保留原布局。"); // 固定说明，不输出异常内容。
            return NONE; // 不让当前行的其他装饰失效。
        }
    }

    private MediaSize(View target, View part, ViewGroup row, int dp) { // 仅在已验证的内容槽内生成本次状态。
        this.target = target; // 保留时间锚点用于延迟复核，不写它的内距。
        this.part = part; // 只有此层可以改动布局参数或缩放。
        this.row = row; // 仅用当前行做宽度和父链边界。
        this.dp = dp; // 配置变动由下一次重新绑定接收。
        photo = part == target ? new PhotoPass() : null; // 表情和行动画既不重新认领参数，也不使用单图首帧保护。
        face = !(part instanceof ImageView); // 非图片分支已由锚点验证为独立表情绘制层。
        for (View node = part; node != row; node = (View) node.getParent()) path.add(node); // 从已核实的直属子项沿父链收集到槽位。
        path.add(row); // 行自身尺寸改变也要重新计算，不以小图初始宽度限宽。
    }

    static int pixels(int dp, float density) { // 只将合法设置换算为 Android 可测量的像素。
        if (dp < 72 || dp > 240 || !Float.isFinite(density) || density <= 0f) return 0; // 原始档和坏配置均不强制改为默认值。
        int px = Math.round(dp * density); // 保留非整数密度对应的最近像素。
        return px > 0 && px <= 0x00ffffff ? px : 0; // 不让异常密度溢入测量状态位。
    }

    static final class Box { // 纯几何结果也供无宿主的单元测试检查。
        final int width, height; // 两个方向始终由同一个缩放系数计算。

        Box(int width, int height) { // 保存已取整且非零的内容区。
            this.width = width; // 不含图片自身左右内距。
            this.height = height; // 不含时间层可能新增的底距。
        }
    }

    static Box fit(int w, int h, int edge, int availableW, int availableH) { // 图片按真实比例，表情以一比一输入得到方框。
        if (w <= 0 || h <= 0 || edge <= 0 || availableW <= 0 || availableH <= 0) return null; // 未完成测量时等待下一次布局，不能生成零宽控件。
        double scale = Math.min((double) edge / Math.max(w, h), Math.min((double) availableW / w, (double) availableH / h)); // 只限制真正超出可用范围的方向，竖图不因列窄而错误缩短。
        int width = Math.max(1, (int) Math.round(w * scale)); // 浮点相乘避开大图整型乘法溢出，极窄边至少保留一像素。
        int height = Math.max(1, (int) Math.round(h * scale)); // 同倍率计算短边，不能分别把宽高拉满。
        return new Box(width, height); // 放大小图和缩小大图使用同一规则。
    }

    static float faceScale(int w, int h, int side) { // 按表情原生盒子等比缩放，不改变文字字号或跨度。
        if (w <= 0 || h <= 0 || side <= 0) return 0f; // 无绘制面积时不安装变换。
        int safe = Math.max(1, side - (((w ^ side) | (h ^ side)) & 1)); // 外距只能整像素分配，奇偶不同时给半像素中心偏差留一像素。
        return (float) safe / Math.max(w, h); // 横纵共用同一倍率，非正方形表情也不拉伸。
    }

    static Box photoSource(boolean binding, int fixedW, int fixedH, int imageW, int imageH, int measuredW, int measuredH) { // 每次只选同一来源的一整对内容尺寸。
        if (fixedW > 0 && fixedH > 0) return new Box(fixedW, fixedH); // 新绑定的显式宽高优先于控件尚未清掉的旧占位图。
        if (imageW > 0 && imageH > 0) return new Box(imageW, imageH); // 自适应布局也能在首次测量前使用可用的图片固有比例。
        if (binding || measuredW <= 0 || measuredH <= 0) return null; // 绑定时屏蔽上一条消息的实测值，不凑出跨消息的宽高比。
        return new Box(measuredW, measuredH); // 本轮布局完成仍无图片时，才用本轮实测内容区兜底。
    }

    static final class PhotoPass { // 测量证明和回写次数只属于本次行绑定，不随重挂或重新测量补充。
        private Object measured; // 仅核对布局参数身份，不引用图片或消息。
        private int declaredW, declaredH; // 记录实测当时参数的两个方向，识别宿主在同一对象上原地回写。
        private int changes; // 只统计已经确认合法的外部改动，不统计本模块的重排。
        private FirstDraw first = new FirstDraw(); // 每组经验证的宿主参数只允许一次首帧测量保护。

        void measured(Object params, int width, int height) { // 只由本次单图的真实布局通知更新，父级移动不能冒充新测量。
            measured = params; // 离窗时传空，防止重挂后沿用旧的实际外框。
            declaredW = width; // 保存布局参数中的宽度或自适应标志。
            declaredH = height; // 高度必须与同一轮宽度对应。
        }

        boolean fresh(Object params, int width, int height) { // 判断当前实测值能否作为无图时的比例来源。
            return params != null && params == measured && width == declaredW && height == declaredH; // 未布局、换对象或原地换尺寸均不能使用上次测量。
        }

        private static boolean valid(int value) { // 允许标准自适应参数及 Android 可表达的正像素，不接管主动收起的零尺寸。
            return value == ViewGroup.LayoutParams.WRAP_CONTENT || value == ViewGroup.LayoutParams.MATCH_PARENT || (value > 0 && value <= 0x00ffffff); // 拒绝未知负值和带测量状态位的宽高。
        }

        boolean reclaim(boolean live, boolean compatible, int width, int height) { // 同一消息异步回填可能先写缩略图，再写完整图片。
            if (!live || !compatible || changes >= 2 || !valid(width) || !valid(height)) return false; // 过期、改用其他布局或持续回写时交还宿主。
            changes++; // 在下一次布局写入前消耗机会，防止回调重入造成无限争抢。
            first = new FirstDraw(); // 仅确认宿主真实换参才重开一次校正，窗口仍须先画出上一次结果。
            return true; // 调用端将当前宿主参数设置为新的恢复基线。
        }

        static Box frame(int w, int h, int edge, int availableW, int availableH) { // 未知比例只暂定显示上限，不把方框作为原始图像数据。
            if (w == 0 && h == 0) return fit(1, 1, edge, availableW, availableH); // 待重测且完全缺少可靠比例时，用等比居中的限边框避免先显示大图。
            return fit(w, h, edge, availableW, availableH); // 真图到达立即按同源比例重算，单边无效仍拒绝。
        }
    }

    static final class FirstDraw { // 同一组有效宿主参数只在第一次预绘制检查是否需要让出一帧。
        private boolean checked; // 后续布局即使持续改写尺寸也不再阻止绘制。

        boolean defer(boolean owned, boolean requested, boolean shown, int width, int height, int wantedW, int wantedH) { // 同步提交尚未重测与本次预绘制刚提交的外框共用一个判断。
            if (checked) return false; // 同一行重复布局或离窗重挂必须放行。
            checked = true; // 首次就正确、缺图或未写入也结束首帧阶段，不在滚动中突然拦帧。
            if (!owned || !requested || !shown) return false; // 未接管、已经重测或隐藏的单图不影响整个窗口。
            if (width <= 0 || height <= 0 || wantedW <= 0 || wantedH <= 0) return false; // 空白外框或无有效目标尺寸时不等待。
            return width != wantedW || height != wantedH; // 只切换比例模式或重复提交相同几何无需重新出帧。
        }
    }

    private static final class WindowPass { // 每次允许取消时创建独立凭据，旧消息只能关闭自己这一趟的共享。
        WeakReference<View> wake; // 同窗所有等待留位或补宽的行合并成一次根视图重绘。
        boolean sharing = true; // 当前主线程遍历尚未返回，后续组首、图片和迟到主体可以共用这一次取消。
    }

    static boolean wakeWindow(ViewTreeObserver tree, View target) { // 仅在本次暂缓被拒绝后登记唤醒，不申请新的绘制限制。
        if (tree == null || target == null) return false; // 缺少实际窗口或控件时没有可唤醒的对象。
        try { // 窗口切换期间查询失败不能中断其他行的预绘制。
            if (Looper.myLooper() != Looper.getMainLooper() || !tree.isAlive()) return false; // 仅主线程可访问有效的窗口索引。
            WindowPass pass = WAITING.get(tree); // 复用原有实绘监听，不额外排队或主动追帧。
            if (pass == null || pass.sharing) return false; // 无凭据或同趟仍可共享取消时，不需要解锁后唤醒。
            if (!target.isAttachedToWindow() || target.getViewTreeObserver() != tree) return false; // 拒绝已离窗或已移到其他窗口的行。
            View root = target.getRootView(); // 记录实际窗口根，不能让单行回收导致同窗其他请求丢失。
            if (root == null || !root.isAttachedToWindow() || root.getViewTreeObserver() != tree || root.getRootView() != root) return false; // 只接受仍属于原窗口的真实根视图。
            if (pass.wake == null) pass.wake = new WeakReference<>(root); // 首个请求登记一次，同窗后续请求不覆盖原根。
            return pass.wake.get() == root; // 已登记相同根也算成功，失效或换根则拒绝。
        } catch (RuntimeException | LinkageError ignored) { // 宿主查询异常不能误报已登记。
            return false; // 由调用方决定是否保留后续自然布局机会。
        }
    }

    static boolean holdWindow(ViewTreeObserver tree) { // 返回真表示本趟可以重排，后续遍历在实际出画前一律返回假。
        if (tree == null) return false; // 没有原窗口时不得取消绘制。
        try { // 消息队列退出、观察器失效或平台接口异常时优先放行。
            if (!tree.isAlive() || Looper.myLooper() != Looper.getMainLooper()) return false; // 只在当前主线程操作仍存活的窗口和弱索引。
            WindowPass waiting = WAITING.get(tree); // 同一窗口在出画前始终使用同一份凭据。
            if (waiting != null) return waiting.sharing; // 同趟共享已申请的取消，跨趟不能再取消或再注册绘制监听。
            WindowPass pass = new WindowPass(); // 新窗口或已完成上次绘制的窗口独立申请一次重排。
            Handler main = new Handler(Looper.getMainLooper()); // 主线程消息只能在当前同步遍历退出后执行。
            Message reset = Message.obtain(main, () -> pass.sharing = false); // 只关闭本趟共享，不提前解除等待实际绘制的限制。
            reset.setAsynchronous(true); // 使用公开接口穿过下一轮布局建立的同步屏障，兼容最低支持版本。
            if (!main.sendMessageAtFrontOfQueue(reset)) return false; // 先保证复位消息在下一轮遍历前执行，入队失败不能给出取消许可。
            tree.addOnDrawListener(new ViewTreeObserver.OnDrawListener() { // 每个待出画窗口只注册一次，不引用行或视图。
                private boolean posted; // 避免重复安排同一监听的释放。

                @Override // 只有真正进入绘制才能解除窗口限制，其他监听取消的预绘制不算。
                public void onDraw() { // 分发过程中不能直接移除本次绘制监听。
                    pass.sharing = false; // 即使当前遍历最终未取消，进入绘制也须停止共享。
                    if (posted) return; // 已经排队的释放动作只执行一次。
                    try { // 投递失败时保持禁止再取消，等待下一次真实绘制尝试清理。
                        posted = main.post(() -> { // 等系统结束绘制监听分发再注销自身。
                            boolean released = WAITING.get(tree) == pass && WAITING.remove(tree) == pass; // 仅本轮凭据确实移出索引后才允许唤醒，旧回调不能干预新轮。
                            if (tree.isAlive()) safely(() -> tree.removeOnDrawListener(this)); // 只移除原窗口上的本次监听。
                            if (released && pass.wake != null) safely(() -> { // 只在主线程实绘解锁后处理已登记请求，窗口异常不向外传播。
                                View root = pass.wake.get(); // 仅本次调用临时持有登记的根视图。
                                pass.wake = null; // 先消费唯一请求，重绘失败也不主动追帧。
                                if (root != null && tree.isAlive() && root.isAttachedToWindow() && root.getRootView() == root && root.getViewTreeObserver() == tree) root.postInvalidateOnAnimation(); // 仅唤醒仍在原窗口的原根一次。
                            });
                        });
                    } catch (RuntimeException | LinkageError ignored) { // 不能让清理异常中断 TIM 的实际绘制。
                        posted = false; // 仍处于禁止取消状态，不主动产生额外帧。
                    }
                }
            });
            WAITING.put(tree, pass); // 复位消息和真实绘制监听均登记成功后，才对同窗后续调用开放共享。
            return true; // 本趟首个请求允许暂缓，同一趟其余请求无需再占一帧。
        } catch (RuntimeException | LinkageError ignored) { // 未完成两阶段登记时不能承诺安全拦帧。
            return false; // 保守放行，不要求调用方重试或撤销其他行。
        }
    }

    private void unobserve() { // 解绑、离窗与预绘制完成共用同一撤销路径。
        ViewTreeObserver old = observer; // 不从已经复用的新窗口猜测旧监听的归属。
        observer = null; // 先让已入队的旧回调失效，再移除监听。
        if (old != null && old.isAlive()) old.removeOnPreDrawListener(this); // 失效的观察器不再访问。
    }

    @Override // 单图只在挂窗、绑定或真实布局事件后检查一次，不永久跟帧。
    public boolean onPreDraw() { // 在当前布局结束且画面尚未提交时修正没有初始几何的单图。
        ViewTreeObserver tree = observer; // 保留登记时的精确窗口用于本次复核。
        try { // 任何不兼容都以放行宿主绘制为先。
            unobserve(); // 本轮开始先注销，自己不通过持续监听或主动刷新制造新帧。
            if (tree == null || closed || !part.isAttachedToWindow() || part.getViewTreeObserver() != tree) return true; // 旧窗口或旧消息的回调不干预新画面。
            resize(false); // 用本轮真实列宽、内距和已加载的固有尺寸核实首帧。
            if (closed) return true; // 复核期间若发生换项或失去接管权，旧回调不能干预新消息。
            boolean defer = photo.first.defer(mine(), part.isLayoutRequested(), part.isShown(), part.getWidth(), part.getHeight(), frameW, frameH); // 已提交的临时上限与真实比例共用一次首帧保护。
            if (defer) schedule(); // 仅错帧时补一次复核，即使下一轮外框不变也能确认结果。
            return !defer || !holdWindow(tree); // 主线迟到主体与同窗所有单图共用出画限制，不能连续取消窗口绘制。
        } catch (RuntimeException | LinkageError error) { // 不能把观察器失效传到整个聊天页。
            run(); // 撤销本行尚属本次的参数和监听。
            notice(128, "单图首次测量失败，已回退原布局并放行绘制。"); // 只报告原因类别，不输出媒体信息。
            return true; // 失败时绝不等待下一次预绘制。
        }
    }

    private void schedule() { // 绝不在父布局计算过程中直接修改子项。
        if (closed || queued || observer != null || !part.isAttachedToWindow()) return; // 多级布局合并为一次，离屏时不占用窗口观察器。
        if (part == target) { // 只有已验证的独立单图需要在本帧出画前复核。
            try { // 观察器可能随宿主切换窗口而失效。
                ViewTreeObserver tree = part.getViewTreeObserver(); // 不给未挂窗的临时视图树注册回调。
                if (!tree.isAlive()) return; // 新窗口挂接后会再次收到真实通知。
                observer = tree; // 先记住归属，异常时仍能有针对性地清理。
                tree.addOnPreDrawListener(this); // 同轮布局结束即可测量，无需等下一动画帧。
            } catch (RuntimeException | LinkageError error) { // 不把窗口切换故障带回宿主布局。
                run(); // 撤销未完成的注册和已提交的单图参数。
                notice(256, "单图预绘制监听不可用，已保留原布局。"); // 每类问题只报告一次。
            }
            return; // 单图不再另投一份下一帧任务。
        }
        queued = true; // 在投递前登记，防止同帧重复入队。
        part.postOnAnimation(pending); // 交给下一帧在布局回调外统一计算。
    }

    @Override // 只观察本行路径上已注册的视图。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不缓存屏幕坐标，也不监控每帧绘制。
        if (!closed && photo != null && view == part) { // 只认可本轮单图控件自身真正完成的布局。
            ViewGroup.LayoutParams params = view.getLayoutParams(); // 同时记录参数对象及其当前宽高，防止下次被异步改写。
            if (params != null) photo.measured(params, params.width, params.height); // 控件复用前的尺寸没有这次布局通知，不能作为新图比例。
        }
        schedule(); // 同尺寸重排也可能对应图片固有比例的变化。
    }

    @Override // 兼容预绑定和缓存行重新挂窗。
    public void onViewAttachedToWindow(View view) { // 已撤销的回调由 schedule 拒绝。
        schedule(); // 恢复当前窗口下的限宽检查。
    }

    @Override // 未复用的缓存行可能再次回到原位置。
    public void onViewDetachedFromWindow(View view) { // 暂停排队而非把原生尺寸反复写回。
        queued = false; // 下次挂窗仍有机会重新测量。
        if (photo != null) photo.measured(null, 0, 0); // 清空离窗前的测量证明，保留已经消耗的认领与拦帧次数。
        safely(this::unobserve); // 解除旧窗口的一次性预绘制，保留同项已生效的尺寸和预算。
        view.removeCallbacks(pending); // 不在离屏缓存中继续更新。
    }

    private boolean livePhoto() { // 气泡槽的直属父级可能是模板内层，不能把它直接当作持有者的行根。
        for (View owner = row; owner != null; owner = owner.getParent() instanceof View parent ? parent : null) { // 仅向上寻找本次真实装饰登记的根，不扫描其他图片。
            if (!RowDecor.owns(owner, target)) continue; // 仅识别绑定端真实登记的行根，而非相邻包装层。
            if (photoRoot == null) photoRoot = owner; // 初次同步绑定记住唯一行根，不允许后续改认另一行。
            return photoRoot == owner && ChatRows.live(owner, target) && !closed; // 重查真实持有者、票据和同一消息，查询中换绑也拒绝。
        }
        return false; // 未登记在聊天行中的图片没有接管资格。
    }

    private boolean reclaimPhoto() { // 只处理已提交的单图参数被宿主换对象或原地修改尺寸的情况。
        if (photo == null || installed == null || mine() || !(part.getLayoutParams() instanceof ViewGroup.MarginLayoutParams latest)) return false; // 仅缩放模式改变、非单图或未知布局都不能重抢。
        boolean compatible = latest.getClass() == original.getClass() && (!(latest instanceof LinearLayout.LayoutParams linear) || linear.weight == 0f); // 必须沿用已验证的准确参数类型且无权重。
        if (((ImageView) part).getScaleType() == ImageView.ScaleType.MATRIX) return false; // 手势预览或宿主矩阵不得被改为等比居中。
        if (!photo.reclaim(livePhoto() && part.getLayoutParams() == latest, compatible, latest.width, latest.height)) return false; // 写前再次核实当前项与参数身份，且同一绑定至多接受两次回填。
        installed = null; // 旧副本即使被宿主原地更新也已属于宿主，不得再用旧宽高判断归属。
        original = null; // 下方重新采集最新合法参数为恢复原件，采集失败则保持宿主现状。
        sourceW = sourceH = 0; // 新参数不能复用先前缩略图的原生比例。
        frameW = frameH = 0; // 即使目标长边未变，也不能误以为新参数已经按目标尺寸提交。
        capW = capH = 0; // 释放此前针对旧包装尺寸的单次限幅，不延续旧图裁剪。
        return true; // 本轮继续走统一参数校验、比例计算及副本提交。
    }

    boolean active() { // 供行装饰判断是否需要恢复尺寸绑定，不代表仍在监听或已改写尺寸。
        return !abandoned; // 只有失去归属才要求重装，直接关闭的控制器仍视为本轮已处理。
    }

    private void abandon() { // 迟到回调发现原位置已经不再承载本次消息时，只移除旧监听。
        if (closed) return; // 正常退出后的迟到回调不能把已结束的绑定改判为待恢复。
        abandoned = true; // 先标记归属失效再清理，原控件回到聊天行后可按当前消息重新装配。
        if (photo != null) { // 不改变非单图既有的恢复顺序。
            installed = null; // 不向新项或预览写回旧行参数。
            oldType = null; // 不还原上一条消息的缩放方式。
        }
        run(); // 正常解绑仍由 RowDecor 直接调用 run，按最新基线恢复。
    }

    private void resize(boolean binding) { // 单图允许在待重测时先限定显示长边，非单图仍须完成实际布局。
        queued = false; // 本次已出队，允许后续真实布局通知。
        if (closed || (!binding && !part.isAttachedToWindow())) return; // 迟到的回调不能改变已关闭或离屏的行。
        try { // 延迟操作异常也要回退已经写过的部分。
            for (int i = 0; i < path.size() - 1; i++) { // 逐级验证最初的直接归属，不能只认同一个资源编号。
                if (path.get(i).getParent() != path.get(i + 1)) { // 控件已被移入另一行或包装层。
                    abandon(); // 控件已换父级，只撤销单图监听，不能把原参数写进预览。
                    return; // 禁止按旧列宽操作新层级。
                }
            }
            if (MediaAnchor.sizeSlot(target) == null || MediaAnchor.sizePart(target) != part || (photo != null && !livePhoto())) { // 必须先确认同项和原始单图链，绝不从相册或预览重新认领。
                abandon(); // 已经不属于本轮的控件不能接受旧布局或旧缩放方式。
                return; // 归属失效时连认领次数也不消耗。
            }
            boolean rewritten = !owns(); // 区分自己的未完成布局与宿主新写入的参数。
            if (rewritten && !reclaimPhoto()) { // 参数不合法、被其他显示模式接管或机会已耗尽。
                run(); // 不与宿主循环争夺尺寸。
                return; // 已经恢复，不再要求重测。
            }
            if (part.getVisibility() != View.VISIBLE || target.getVisibility() != View.VISIBLE) return; // 隐藏状态不以旧尺寸改动布局。
            boolean unsettled = binding || !part.isLaidOut() || part.isLayoutRequested() || row.isLayoutRequested(); // 单图即使收到新的重测请求也必须在本次出画前尝试提交限边框。
            if (photo == null && (unsettled || row.getWidth() <= 0)) return; // 只有依赖原始几何的表情和动画继续等待布局完成。
            if (original == null && !capture(binding)) return; // 合法后写参数与首次安装走同一采集路径，以本次宿主原件作为恢复基线。
            int edge = pixels(dp, part.getResources().getDisplayMetrics().density); // 当前窗口的密度变化需要重新换算。
            int width = Math.max(0, row.getWidth() - row.getPaddingLeft() - row.getPaddingRight()); // 预取时行宽可能尚未建立，暂时只采用固定父框与配置长边。
            if (edge <= 0 || (!unsettled && width <= 0)) return; // 单图在列宽未建立时先按长边和固定父框预排。
            boolean changed = column != width || lastEdge != edge; // 旋转、分屏或显示密度变化允许重新展开。
            if (changed) capW = capH = 0; // 清掉上一列的缩小纠偏，不能永久锁住小图。
            column = width; // 缓存列宽只为防止同一约束下反复试探。
            lastEdge = edge; // 后续只比较换算后的实际长边。
            int maxW = room(true, changed || unsettled ? 0 : frameW); // 不能把上轮父框的宽度误当作本次重新测量后的上限。
            int maxH = room(false, changed || unsettled ? 0 : frameH); // 高度同样只在本轮布局稳定后纠偏。
            if (face) sizeFace(edge, maxW, maxH); // 只改变独立绘制层及其布局占位。
            else sizeImage((ImageView) part, edge, maxW, maxH, binding || rewritten); // 宿主刚换参时优先新参数，不让原来的占位图立即覆盖它。
        } catch (RuntimeException | LinkageError error) { // 不传递可能携带宿主详情的异常正文。
            run(); // 归还部分写入的布局参数和显示方式。
            notice(2, "媒体尺寸调整遇到不兼容布局，已停止本次调整。"); // 诊断与聊天内容无关。
        }
    }

    private boolean capture(boolean binding) { // 单图允许测量前读取显式参数或固有尺寸，其他绘制面仍在布局完成后采样。
        if (!(part.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)) return false; // 不替换未知参数类型。
        boolean linear = params.getClass() == LinearLayout.LayoutParams.class && ((LinearLayout.LayoutParams) params).weight == 0f; // 权重项不能改为固定像素。
        if (!linear && (face || params.getClass() != RelativeLayout.LayoutParams.class)) { // 复制已知的准确类型，不能丢失子类的自定义约束。
            notice(4, "媒体参数类型或权重不匹配，保留原始尺寸。"); // 解释未接管原因，不输出控件内容。
            run(); // 等待下次绑定再按新结构判断。
            return false; // 不接管未知布局。
        }
        if (face) { // 文字绘制面只接管原始、居中且无其他变换的状态。
            sourceW = part.getWidth(); // 记录原始实测宽，缩小时仍让跨度按原宽排版。
            sourceH = part.getHeight(); // 记录原始实测高，避免文字重新换行。
            if (sourceW <= 0 || sourceH <= 0) return false; // 下次有效布局再测量。
            if (part.getScaleX() != 1f || part.getScaleY() != 1f || part.getTranslationX() != 0f || part.getTranslationY() != 0f) return false; // 保留宿主原有变换。
            if (Math.abs(part.getPivotX() - sourceW * .5f) > .5f || Math.abs(part.getPivotY() - sourceH * .5f) > .5f) return false; // 非中心枢轴无法用对称外距安全补偿。
        } else { // 无图或占位期间用宿主给出的初始内容尺寸兜底。
            if (((ImageView) part).getScaleType() == ImageView.ScaleType.MATRIX) return false; // 不覆盖宿主自定义矩阵或手势缩放。
            if (part == target) { // 行动画固定用方框，不从其占位图推测照片比例。
                int padW = part.getPaddingLeft() + part.getPaddingRight(); // 只从原生外框扣除左右内距。
                int padH = part.getPaddingTop() + part.getPaddingBottom(); // 图片固有宽高本身不包含控件的上下内距。
                Drawable drawable = ((ImageView) part).getDrawable(); // 仅在当前调用中查询几何，不缓存旧图或图像数据。
                int imageW = drawable == null ? 0 : drawable.getIntrinsicWidth(); // 无图时让配对选择逻辑跳过固有宽度。
                int imageH = drawable == null ? 0 : drawable.getIntrinsicHeight(); // 只接受同一绘制对象的有效固有高度。
                boolean fresh = !binding && photo.fresh(params, params.width, params.height); // 只有绑定后的同一对象、同一组参数才能提供实测比例。
                Box source = photoSource(!fresh, params.width - padW, params.height - padH, imageW, imageH, fresh ? part.getWidth() - padW : 0, fresh ? part.getHeight() - padH : 0); // 即使仍有重测请求，也可采信本轮已经完成的同源测量。
                if (source == null && binding && !part.isLayoutRequested()) return false; // 尚未请求布局的绑定先等预绘制；已请求重测则立即使用临时长边上限。
                sourceW = source == null ? 0 : source.width; // 无可用比例时记录未知，不把回收行实宽当成新图原宽。
                sourceH = source == null ? 0 : source.height; // 同步保留未知高度，后续真图到达仍按真实比例显示。
            }
        }
        original = params; // 所有前提均成立才开始本次所有权记录。
        return true; // 窗口变化沿用最新宿主原件，绝不拿本模块刚安装的尺寸副本当恢复基线。
    }

    private int room(boolean horizontal, int previous) { // 从内到外计算本绘制面可用的总尺寸，包含其自身内距。
        int used = 0; // 只累计外部占位，不计本次用于补偿变换的外距。
        int limit = Integer.MAX_VALUE; // 没有固定限高时允许列表行自然增高。
        int measured = Integer.MAX_VALUE; // 单独记录真实父界，首次不据此限制放大。
        for (int i = 0; i < path.size() - 1; i++) { // 在实际行根停止，不读取同级消息或聊天内容。
            ViewGroup.LayoutParams lp = i == 0 ? original : path.get(i).getLayoutParams(); // 不能重复扣除已写入的表情补偿。
            if (lp instanceof ViewGroup.MarginLayoutParams margins) { // 负外距不用于扩大可用区域。
                used += horizontal ? Math.max(0, margins.leftMargin) + Math.max(0, margins.rightMargin) : Math.max(0, margins.topMargin) + Math.max(0, margins.bottomMargin); // 保留原生间距。
            }
            View parent = path.get(i + 1); // 当前子控件的真实直接父级。
            if (parent == row) break; // 行内距已从列宽扣除，行高不能限制媒体扩展。
            used += horizontal ? parent.getPaddingLeft() + parent.getPaddingRight() : parent.getPaddingTop() + parent.getPaddingBottom(); // 逐层扣除不可绘制区，包括时间层保留的空间。
            ViewGroup.LayoutParams params = parent.getLayoutParams(); // 只有显式正尺寸才是首次布局的硬上限。
            int fixed = horizontal ? params.width : params.height; // 区分宽高方向，不对窄竖图强制方框。
            if (fixed > 0) limit = Math.min(limit, fixed - used); // 不能超出固定外框。
            int actual = (horizontal ? parent.getWidth() : parent.getHeight()) - used; // 等实际重测后再判断包装层是否拒绝扩展。
            if (actual > 0) measured = Math.min(measured, actual); // 未完成布局的空层不能成为永久上限。
        }
        if (horizontal && column > 0) limit = Math.min(limit, Math.min(column - used, column - column / 5)); // 列宽未定时先按配置长边和固定父框预排，实测后为头像及对侧留出五分之一。
        int cap = horizontal ? capW : capH; // 两个方向各自只允许一次被动缩小。
        if (cap == 0 && measured < previous) { // 已提交并重测后仍受限时，按实际空间纠偏一次。
            cap = measured; // 固定此列上限，杜绝包装层收缩和再次放大的循环。
            if (horizontal) capW = cap; // 列宽改变时由 resize 释放。
            else capH = cap; // 独立记录固定高度以外的宿主限制。
        }
        return cap == 0 ? limit : Math.min(limit, cap); // 保留更严格的显式限制。
    }

    private void sizeImage(ImageView image, int edge, int maxW, int maxH, boolean binding) { // 同步预排和实测共用相同的限宽、等比缩放及原件恢复规则。
        int padW = image.getPaddingLeft() + image.getPaddingRight(); // 左右内距不属于图片内容。
        int padH = image.getPaddingTop() + image.getPaddingBottom(); // 只读取当前底距，时间层可独立增减。
        int w = sourceW, h = sourceH; // 图片未加载时使用本次初始的有效宽高。
        if (part != target) { // 已核实的行动画与单表情使用同一方框。
            w = h = 1; // 内容仍由 FIT_CENTER 等比缩放，不拉成方形。
        } else if (!binding) { // 绑定首轮不让残留占位图覆盖新参数，布局后再按真正的图片比例修正。
            Drawable drawable = image.getDrawable(); // 局部查询几何，不缓存图片或遍历其内容。
            if (drawable != null && drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0) { // 异步加载后以实际比例代替初始占位。
                w = drawable.getIntrinsicWidth(); // 不依赖被宿主裁切过的控件宽度。
                h = drawable.getIntrinsicHeight(); // 同一绘制对象提供高度。
            }
        }
        Box box = PhotoPass.frame(w, h, edge, maxW - padW, maxH - padH); // 未知比例暂限两边，固有宽高到达后按真图重新适配。
        if (box == null) return; // 空间尚不足时等待下一次真实布局。
        int width = Math.min(maxW, Math.max(box.width + padW, image.getMinimumWidth())); // 不抵消时间层对极窄图片设置的最小宽度。
        int height = box.height + padH; // 时间底距仅在外框中计一次。
        if (image.getScaleType() != ImageView.ScaleType.FIT_CENTER) { // 禁用拉伸及居中裁切，保留原有图片对象和播放状态。
            oldType = image.getScaleType(); // 在写入之前备份，异常路径也可恢复。
            image.setScaleType(ImageView.ScaleType.FIT_CENTER); // 小图允许等比放大，长图完整居中。
        }
        if (width == frameW && height == frameH) return; // 相同目标尺寸不重复调用 setLayoutParams。
        ViewGroup.MarginLayoutParams next = original instanceof RelativeLayout.LayoutParams relative ? new RelativeLayout.LayoutParams(relative) : new LinearLayout.LayoutParams((LinearLayout.LayoutParams) original); // 按实际类型复制，保留相对定位或线性布局规则。
        next.width = width; // 只改当前绘制面的横向尺寸。
        next.height = height; // 不改外层包装、按钮或进度层。
        install(next, width, height); // 记录本次期望值，下一次布局检查实际约束。
        notice(part == target ? 8 : 16, part == target ? "单图已提交等比尺寸，实际外框由布局结果复核。" : "行内动画表情已按配置设置等比方框。"); // 不把尚未获知行宽的预排报告成最终显示。
    }

    private void sizeFace(int edge, int maxW, int maxH) { // 用变换处理固定大小的表情跨度，不能靠改变文字控件字号实现。
        Box box = fit(1, 1, edge, maxW, maxH); // 与行动画使用相同内容方框。
        if (box == null || box.width == frameW) return; // 无可用面积或尺寸未变时不触发重排。
        int side = box.width; // 两方向同一边长。
        LinearLayout.LayoutParams base = (LinearLayout.LayoutParams) original; // 已核对无权重的选择框直属子项。
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(base); // 每次从未改动的原件计算，不累积补偿。
        next.width = sourceW; // 固定变换前的原生测量宽，缩小时避免文字重排或被截断。
        next.height = sourceH; // 保留原始基线和完整行高。
        int dx = side - sourceW, dy = side - sourceH; // 放大时扩展外距，缩小时用负差额回收占位。
        int left = dx / 2, top = dy / 2; // 围绕宿主原有的中心枢轴平分占位差。
        next.setMargins(base.leftMargin + left, base.topMargin + top, base.rightMargin + dx - left, base.bottomMargin + dy - top); // 两边合计恰好补足方框，多出的一像素归末边。
        if (base.isMarginRelative()) { // 保留原始布局方向，避免解析相对边距时覆盖补偿。
            next.setMarginStart(base.getMarginStart() + left); // 起始边只加一次对应的差额。
            next.setMarginEnd(base.getMarginEnd() + dx - left); // 结束边补足剩余像素。
        }
        factor = faceScale(sourceW, sourceH, side); // 同一实测盒子决定两个方向的统一缩放系数。
        part.setScaleX(factor); // 仅缩放内容面，时间图层和点击容器原比例保留。
        part.setScaleY(factor); // 不把非正方形绘制面强行拉伸。
        install(next, side, side); // 让父容器按真实显示面积排版，不靠溢出绘制。
        notice(32, "单系统表情已等比缩放并同步布局占位。"); // 说明实际处理的表情类型。
    }

    private void install(ViewGroup.MarginLayoutParams next, int width, int height) { // 将参数副本和期望几何一起登记。
        frameW = width; // 记录实际占位而不是变换前的文字宽度。
        frameH = height; // 下一次重排能检测父容器的真实高度限制。
        installed = next; // 写入前保留归属标识，失败时按实际对象判断是否还原。
        part.setLayoutParams(next); // 只提交一次，不额外请求布局或强制测量。
    }

    private boolean mine() { // 宿主替换参数对象或原地改变宽高后不再拥有它。
        return installed != null && part.getLayoutParams() == installed && installed.width == (face ? sourceW : frameW) && installed.height == (face ? sourceH : frameH); // 不能仅凭尺寸相等回写其他绑定。
    }

    private boolean owns() { // 检测宿主主动接管或其他动画改变显示状态。
        if (installed != null && !mine()) return false; // 交给单图有限认领逻辑处理；此处不能将宿主新参数判断为自己的副本。
        if (installed == null && original != null && part.getLayoutParams() != original) return false; // 初次等待期间已更换的参数也不能覆盖。
        if (face) return part.getScaleX() == factor && part.getScaleY() == factor; // 只继续本次登记的等比变换。
        return installed == null || ((ImageView) part).getScaleType() == ImageView.ScaleType.FIT_CENTER; // 宿主切换显示方式后停止接管。
    }

    @Override // 在 RowDecor 释放时间层之后、宿主重新绑定之前调用。
    public void run() { // 先关闭异步入口，再分别还原仍属于本次的各项状态。
        if (closed) return; // 重复清理不干扰新行。
        closed = true; // 先拦截已出队的旧回调。
        safely(this::unobserve); // 即使下一次布局不再发生，也不能让窗口继续持有旧行。
        safely(() -> part.removeCallbacks(pending)); // 只撤回本次排队的尺寸动作。
        safely(() -> part.removeOnAttachStateChangeListener(this)); // 不影响宿主或时间层的挂窗处理。
        for (View view : path) safely(() -> view.removeOnLayoutChangeListener(this)); // 每层独立解除，单项异常不会中断其余恢复。
        if (face && factor != 1f) { // 原始缩放已核实为单位比例。
            safely(() -> { if (part.getScaleX() == factor) part.setScaleX(1f); }); // 宿主另改过的横向变换不恢复。
            safely(() -> { if (part.getScaleY() == factor) part.setScaleY(1f); }); // 纵向独立检查，防止部分失败残留。
        }
        if (oldType != null && part instanceof ImageView image) { // 只有实际改过图片显示方式时才归还。
            safely(() -> { if (image.getScaleType() == ImageView.ScaleType.FIT_CENTER) image.setScaleType(oldType); }); // 保留后来设置的其他缩放方式。
        }
        safely(() -> { if (mine()) part.setLayoutParams(original); }); // 仅覆盖仍属于本次的副本，归还最近一次合法认领的宿主原件和全部布局规则。
    }

    private static void safely(Runnable restore) { // 每个恢复动作拥有独立异常边界。
        try { // 即使某个宿主控件已销毁也继续处理其他层。
            restore.run(); // 执行调用方指定的单项撤销。
        } catch (RuntimeException | LinkageError error) { // 不泄露异常正文。
            notice(64, "媒体尺寸有部分状态未能恢复，其余清理继续。"); // 首次失败提供可排查提示。
        }
    }

    private static void notice(int bit, String message) { // 仅从界面线程传入固定的非敏感说明。
        if ((reported & bit) != 0) return; // 不按行刷屏。
        reported |= bit; // 写入前去重，避免诊断重入。
        try { // 诊断通道故障不能改变布局结果。
            TotEntry.log(message); // 复用模块统一的诊断入口。
        } catch (RuntimeException | LinkageError ignored) { // 日志通道本身不可用时静默返回。
            return; // 不递归写入失败诊断。
        }
    }
}
