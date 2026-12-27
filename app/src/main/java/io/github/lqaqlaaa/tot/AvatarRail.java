package io.github.lqaqlaaa.tot; // 只在模块内部接收本次绑定的视图和原生接边。

import android.graphics.Canvas; // 在列表坐标系里直接画原头像，不生成缓存图片。
import android.graphics.Rect; // 复用可见区和相对于行根的点击范围。
import android.graphics.drawable.LayerDrawable; // 识别气泡外侧不应计入尾部的透明间距。
import android.graphics.drawable.ShapeDrawable; // 只扣除本模块经典气泡实际应用的图层内缩。
import android.os.Build; // 只在能公开核对原触摸代理的平台转交点击。
import android.os.Looper; // 将绑定和共享索引限制在主线程。
import android.os.SystemClock; // 撤销尚未结束的代理触摸时使用系统事件时间。
import android.view.MotionEvent; // 只在转交时复制触摸事件，避免改变宿主继续分发的坐标。
import android.view.TouchDelegate; // 仅在完整空闲的头像热区内转交给原控件。
import android.view.View; // 用公开视图接口取得位置、可见性和挂接状态。
import android.view.ViewGroup; // 沿父层级定位列表并枚举其直接子行。
import android.view.ViewParent; // 核实控件仍属于本次行根，不遍历消息对象。
import android.view.ViewTreeObserver; // 在滚动和布局完成后的绘制前统一计算。
import android.view.accessibility.AccessibilityManager; // 触摸探索时保留原生控件与焦点，不按服务总开关禁用跟随。
import android.widget.ImageView; // 仅检查头像是否已有可绘制内容，不提取图片。
import java.lang.ref.WeakReference; // 解绑句柄不通过绑定对象保活页面。
import java.util.ArrayList; // 每个列表只维护当前挂接的接收行。
import java.util.Arrays; // 仅在实际屏幕顺序与子视图顺序不同时排序。
import java.util.IdentityHashMap; // 按直接子视图实例定位绑定，避免逐行反查整表。
import java.util.WeakHashMap; // 用弱键和弱值索引各个独立的列表层。

final class AvatarRail implements View.OnAttachStateChangeListener { // 每个绑定只管理自身改过的控件状态。
    private static final WeakHashMap<ViewGroup, WeakReference<Layer>> LAYERS = new WeakHashMap<>(); // 全局不经图层反向强持有列表。
    private static final Runnable SKIP = () -> { }; // 无效输入也允许调用方无条件执行一次清理。
    private static int reported; // 仅在主线程按结果类别各提示一次，不记录任何行信息。
    private final View row; // 监听行根的离屏和重新挂接。
    private final View bubble; // 只取气泡边界，不接触正文。
    private View avatar; // 预绑定时可能为空，挂接后仍可从本行原生定位器补取。
    private final BubblePosition position; // 只使用本次绑定传入的上下接边。
    private View item; // 行根外可能还有包装层，索引以列表直接子项为准。
    private Layer layer; // 离屏立即断开对列表层的引用。
    private View carrier; // 仅平移原生头像本身或不包含其他可见分支的独立外槽。
    private float writtenX, writtenY; // 分轴记录自己从零写入的平移量，不能覆盖宿主之后的写入。
    private int itemTop, itemBottom, bubbleTop, bubbleBottom; // 区分整行物理边界与扣去外间距的气泡轮廓。
    private int homeX, homeY, low, high; // 消去上帧偏移后的原生位置和外层允许触摸的纵向范围。
    private int wanted, nearest; // 目标纵坐标和真实控件在原行内能到达的最近位置。
    private int drawX, drawY, drawWidth, drawHeight; // 只为可见热区已完成转交的来源保存绘制几何。
    private boolean closed, placed, ready, drawing, keepRelay; // 区分永久解绑、本帧保留、候选可用、覆盖绘制与转交续用。
    private AvatarRail leader; // 同段来源失效时立即恢复关联行，不保留脱离列表的头像。
    private Relay relay, gesture; // 分别是本行借出的热区和原头像正在接收的代理手势。

    private static void report(int flag, String message) { // 只接受本类固定的诊断文案，禁止传入控件或异常内容。
        if ((reported & flag) != 0) return; // 相同结果不随滚动重复输出。
        reported |= flag; // 先登记，避免日志回调重入。
        try { // 日志不可用也不影响原生触摸或清理。
            TotEntry.log(message); // 只报告适配结果，不输出位置、时间或身份。
        } catch (RuntimeException | LinkageError ignored) { // 框架日志不可用时不再重试该类别。
        }
    }

    private AvatarRail(View row, View bubble, View avatar, BubblePosition position) { // 此对象的强引用由行上的挂接监听维持。
        this.row = row; // 保存行根以便成对移除监听。
        this.bubble = bubble; // 后续布局使用实时气泡尺寸。
        this.avatar = avatar; // 不提取图片、账号或头像地址。
        this.position = position; // 重绑定须换用新的接边快照。
    }

    static Runnable attach(View row, View bubble, View avatar, BubblePosition position) { // 接收行绑定收尾调用，重绑前在同一主线程执行返回值。
        if (Looper.myLooper() != Looper.getMainLooper() || row == null || bubble == null || position == null) return SKIP; // 不将旧视图延迟投递到新绑定。
        if (avatar == row || avatar == bubble) return SKIP; // 禁止把整行或正文作为头像绘制。
        AvatarRail binding = new AvatarRail(row, bubble, avatar, position); // 即使头像为空也要登记接边和真实行序。
        WeakReference<AvatarRail> handle = new WeakReference<>(binding); // 让外部清理表不会通过返回值保活视图。
        row.addOnAttachStateChangeListener(binding); // 兼容列表尚未把行放入窗口时的预绑定。
        try { // 同步挂接失败时不能遗留下一次重绑会重复工作的监听。
            if (row.isAttachedToWindow()) binding.onViewAttachedToWindow(row); // 已挂接的复用行不等待下一次进屏。
        } catch (RuntimeException | LinkageError failure) { // 未向行装饰交付清理句柄之前就地还原。
            binding.close(); // 移除本行监听与已注册的局部状态。
            throw failure; // 仍由调用方隔离本次适配故障。
        }
        return () -> { // 清理只捕获弱句柄，重复调用没有副作用。
            AvatarRail live = handle.get(); // 已经回收时不再访问原行。
            if (live != null) live.close(); // 先令旧绑定失效，再撤回代理和原生平移。
        };
    }

    private static boolean isList(ViewGroup view) { // 只在挂接时沿类型继承链匹配，避免 AndroidX 链接依赖。
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) { // 同时接纳这两类列表的派生实现。
            if ("androidx.recyclerview.widget.RecyclerView".equals(type.getName()) || "AIORecycleView".equals(type.getSimpleName())) return true; // 不把普通滚动容器当成聊天列表。
        }
        return false; // 找不到明确的列表就保留宿主布局。
    }

    private static boolean inside(View child, View root) { // 只沿视图父链验证归属，不查询子树内容。
        if (child == root) return true; // 允许行根本身就是直接子项。
        for (ViewParent parent = child.getParent(); parent != null; parent = parent.getParent()) { // 兼容多层包装容器。
            if (parent == root) return true; // 用实例相等排除其他行或回收后的旧控件。
        }
        return false; // 分离或换父后不再沿用原坐标。
    }

    @Override // 重入窗口时只使用当前列表，不向新位置出借旧行头像。
    public void onViewAttachedToWindow(View view) { // 监听只安装在本次行根上。
        if (closed || layer != null) return; // 防止重复注册和已失效回调。
        View child = row; // 从行根向外寻找最近的列表。
        while (child.getParent() instanceof ViewGroup parent) { // 保留当前子层作为命中列表时的直接子项。
            if (isList(parent)) { // 遇到内层列表即停止，绝不跨到外层页面。
                WeakReference<Layer> ref = LAYERS.get(parent); // 按列表复用唯一的预绘制监听。
                Layer current = ref == null ? null : ref.get(); // 弱值可能已经回收。
                if (current == null) { // 首个挂接行负责建立独立的图层。
                    current = new Layer(parent); // 列表只承载一个不可交互的绘制视图。
                    LAYERS.put(parent, new WeakReference<>(current)); // 全局索引不拥有图层。
                }
                if (current.list != parent) return; // 即使宿主重写相等方法也不能跨实例合组。
                layer = current; // 建立本次挂接关系。
                item = child; // 未注册的其他直接子项将自然成为分界。
                current.members.add(this); // 只登记当前窗口内的绑定。
                current.invalidate(); // 已挂接行重绑时也重新计算旧画面。
                return; // 不再尝试更外层的列表。
            }
            child = parent; // 继续沿当前行的真实父链向上。
        }
    }

    @Override // 临时离屏撤回全部界面改动，但保留行自己的重新挂接监听。
    public void onViewDetachedFromWindow(View view) { // 临时离屏即失去跨行绘制与接收资格。
        leave(); // 不在已离屏的行上维持列表或点击代理。
    }

    private void close() { // 主代理在宿主写入下一行之前执行永久解绑。
        if (closed) return; // 旧句柄重复执行不会影响下一轮绑定。
        closed = true; // 禁止稍后收到的挂接回调再次注册。
        row.removeOnAttachStateChangeListener(this); // 永久解绑不再监听进出窗口。
        leave(); // 与临时离屏共用可逆清理路径。
    }

    private void leave() { // 在解除列表引用前先归还宿主控件。
        if (layer == null) return; // 兼容从未入窗和已经离屏的行。
        layer.removeBinding(this); // 先按当前段关系撤销热区、重复头像避让及纵向位移。
        avatar = null; // 回屏时重新从本行获取，不保留离屏来源。
        layer = null; // 防止回收池中的行保活列表。
        item = null; // 不跨重新挂接保留旧包装容器。
    }

    private void refresh() { // 预绑定时没有外框，或旧外框被移除后，只从本行补取原生头像。
        if (avatar != null && avatar.isAttachedToWindow() && inside(avatar, row)) return; // 稳定滚动时不再搜索整行。
        View next = SenderHeader.avatar(row); // 沿用同伴核实的槽位和类型，不以任意图片代替。
        if (next == avatar) return; // 原生仍未加载时只保留接边，不主动轮询。
        reset(); // 更换来源前先归还旧分支和热区。
        avatar = next == row || next == bubble ? null : next; // 不能把行根或气泡当作头像。
    }

    private boolean hasPhoto() { // 选源、转交和覆盖绘制共用同一份实时检查。
        if (closed || layer == null || avatar == null || !avatar.isAttachedToWindow() || !avatar.isShown()) return false; // 离屏或隐藏的外框不再提供照片。
        if (avatar.getWidth() <= 0 || avatar.getHeight() <= 0 || !inside(avatar, row) || !inside(row, item) || item.getParent() != layer.list) return false; // 未测量和已换父控件不参与。
        if (inside(bubble, avatar) || inside(avatar, bubble)) return false; // 正文装饰不是行头像。
        if (!(avatar.getParent() instanceof View frame) || frame.getId() != SenderHeader.AVATAR_SLOT || frame.getHeight() <= 1) return false; // 组中或组末的一像素占位不等于有效来源，不能放大旧图。
        View photo = avatar.findViewById(SenderHeader.AVATAR_IMAGE); // 仅复查 TIM 4050 外框里的原生图片状态。
        if (!(photo instanceof ImageView image) || image.getParent() != avatar || !image.isAttachedToWindow() || !image.isShown() || image.getAlpha() <= 0f || image.getWidth() <= 0 || image.getHeight() <= 0 || image.getDrawable() == null) return false; // 等待宿主交付可绘制内容，不显示隐藏或空白外框。
        for (View v = avatar; v != layer.list; ) { // 检查外框到当前列表的实时透明状态。
            if (!(v.getAlpha() > 0f) || !(v.getParent() instanceof View parent)) return false; // 不强行显示宿主主动透明的分支。
            v = parent; // 只沿当前行的父链检查。
        }
        return true; // 视口外的挂接头像仍可沿同一连续段跟随。
    }

    private static boolean flat(View v) { // 等长矩形允许平移，但不能直接套用于旋转或缩放。
        return v.getScaleX() == 1f && v.getScaleY() == 1f && v.getRotation() == 0f && v.getRotationX() == 0f && v.getRotationY() == 0f; // 动画只影响当前分支。
    }

    private View branch() { // 原头像常被等高的父槽包住，需连同独立外壳一起移动才能保留触摸。
        View child = avatar; // 从持有点击和长按监听的真实外框出发。
        while (child.getParent() instanceof ViewGroup parent && parent != row && parent != item && parent != layer.list) { // 不移动行根或整项。
            if (parent.isClickable() || parent.isLongClickable() || parent.isFocusable()) break; // 独立交互区域保留在原处。
            for (int i = 0; i < parent.getChildCount(); i++) { // 只检查当前层是否混有其他分支。
                View sibling = parent.getChildAt(i); // 不查询文字或任何业务内容。
                if (sibling != child && sibling.getVisibility() == View.VISIBLE) return child; // 不带走选择框、昵称及其他可见内容。
            }
            child = parent; // 连同专用占位框一起移动，不关闭父级裁剪。
        }
        return child; // 不能提升时仍可移动头像外框自身。
    }

    private boolean measure() { // 取得真实可达范围，不用父槽的旧位置限制整支移动。
        View next = branch(); // 重排和多选可能让上次的独占分支失效。
        if (next != carrier) { // 不在新分支上继承旧偏移。
            restoreOffset(); // 先按所有权恢复旧状态。
            carrier = next; // 以下几何统一采用当前独立外槽。
        }
        if (carrier.getTranslationX() != writtenX || carrier.getTranslationY() != writtenY) return false; // 宿主已接管任一轴时不冻结旧位置，也不覆盖新位移。
        boolean assistFocus = false; // 未启用辅助服务时无需逐帧再查询头像内部节点。
        if (Build.VERSION.SDK_INT >= 29 && layer.access != null && layer.access.isEnabled()) { // 只在可跨行的平台检查辅助焦点，不把服务总开关当成焦点。
            View photo = avatar.findViewById(SenderHeader.AVATAR_IMAGE); // 仅核对头像分支，不访问服务列表或聊天内容。
            assistFocus = avatar.isAccessibilityFocused() || carrier.isAccessibilityFocused() || (photo != null && photo.isAccessibilityFocused()); // 图片、外框和随动父槽任一获焦都要保护。
        }
        AvatarBounds.Motion motion = AvatarBounds.motion(writtenX, writtenY, avatar.isPressed() && gesture == null, carrier.hasFocus(), assistFocus); // 已转交的跨行手势不算原位按压。
        if (motion != AvatarBounds.Motion.FOLLOW) { // 在拒绝迁移时同时决定帧尾动作，避免辅助焦点和键盘焦点走不同路径。
            placed = motion == AvatarBounds.Motion.HOLD; // 仅保留本模块已有的行内纵移；屏外停放的控件必须归位。
            return false; // 焦点或原生按压结束后，下一帧自然恢复常规测量。
        }
        if (!avatar.isEnabled()) return false; // 不为已停用的头像设置新的绘制或触控位置。
        int height = avatar.getHeight(); // 以真实触摸外框而非图片内容计算高度。
        low = itemTop; // 真实控件必须在直接子项范围内。
        high = itemBottom - height; // 预留完整热区，视口边缘仍由列表裁剪。
        boolean above = false; // 随头像一起移动的包装不属于固定边界。
        for (View v = avatar; v != layer.list; ) { // 沿父链一次计算几何和交互约束。
            if (!flat(v) || !v.isEnabled() || (v.getAnimation() != null && !v.getAnimation().hasEnded())) return false; // 已结束的旧动画对象不能长期阻止跟随。
            if (above) { // 只检查不随外槽移动的父层。
                if (Build.VERSION.SDK_INT >= 29 && v.getTouchDelegate() != null && v.getTouchDelegate() != relay) return false; // 不把宿主代理留在旧位置。
                int top = layer.localTop(v); // 把所有固定父层换算到同一列表坐标。
                boolean padded = v instanceof ViewGroup group && group.getClipToPadding(); // 仅在实际裁剪时扣内距。
                low = Math.max(low, top + (padded ? v.getPaddingTop() : 0)); // 确认头像顶部可命中。
                high = Math.min(high, top + v.getHeight() - (padded ? v.getPaddingBottom() : 0) - height); // 同时保留头像底部的操作空间。
            }
            if (v == carrier) above = true; // 从外槽的上一级开始计算固定约束。
            if (!(v.getParent() instanceof View parent)) return false; // 中途脱离窗口时不使用上次几何。
            v = parent; // 继续核对本行父层。
        }
        homeY = layer.localTop(avatar) - Math.round(writtenY); // 扣除上帧自己的位移，不能累计滚动误差。
        homeX = layer.xy[0] - layer.listX - Math.round(writtenX); // 被避让的重复头像也能还原真实栏位。
        return above; // 确保外槽仍位于本头像的父链上。
    }

    private void restoreOffset() { // 不修改宿主显隐、点击监听、图像或无障碍属性。
        if (carrier == null) return; // 从未移动时无需恢复。
        if (writtenX != 0f && carrier.getTranslationX() == writtenX) carrier.setTranslationX(0f); // 仅撤回仍归本绑定所有的横向避让。
        if (writtenY != 0f && carrier.getTranslationY() == writtenY) carrier.setTranslationY(0f); // 纵向同样避免覆盖后续外部修改。
        writtenX = writtenY = 0f; // 放弃两轴写入所有权。
        carrier = null; // 下次重新核对外槽。
    }

    private void shift(boolean park) { // 仅在有可操作的代表头像后避让其他同组入口。
        float x = park ? -((float) layer.list.getRootView().getWidth() + carrier.getWidth() + 1f) : 0f; // 整支移出窗口，使视觉和命中区同步退出，避免留下透明热区。
        float y = park ? 0f : nearest - homeY; // 原生路径仅改变纵坐标，点击随真控件移动。
        if (x != writtenX) carrier.setTranslationX(writtenX = x); // 不重复写入相同的避让位置。
        if (y != writtenY) carrier.setTranslationY(writtenY = y); // 相对位移不变时不驱动新帧。
    }

    private boolean linked() { // 覆盖图仅在同一帧仍有真实来源时有效。
        return drawing && hasPhoto() && !layer.nativeOnly() && carrier != null && writtenX != 0f && carrier.getTranslationX() == writtenX && carrier.getTranslationY() == writtenY && avatar.isEnabled() && avatar.getWidth() == drawWidth && avatar.getHeight() == drawHeight; // 失去真实控件、位移或尺寸即撤回。
    }

    private final class Relay extends TouchDelegate { // 每个接收行只管理一个可见分段的热区。
        final AvatarRail source; // 来自同一个经过双向核验的接收段。
        final View target; // 固定原生外框，不能在手势途中改发给复用后的控件。
        final Rect hit; // 随滚动原位更新，不为每个像素新建代理。
        int left, top; // 完整头像相对该行的原点可以在行外。

        Relay(AvatarRail source, Rect hit) { // 只有切换真实来源时才更换代理。
            super(hit, source.avatar); // 指定原生目标，不伪造可点击节点。
            this.hit = hit; // 使用实时矩形而非系统构造时缓存的边界。
            this.source = source; // 源端失效时立即撤回。
            target = source.avatar; // 投递只针对这一实例。
        }

        boolean owned() { // 原生后装的代理优先。
            return Build.VERSION.SDK_INT >= 29 && relay == this && row.getTouchDelegate() == this && layer != null && source.layer == layer && source.avatar == target && item.getParent() == layer.list && inside(row, item) && row.isShown() && row.isEnabled(); // 两端均要保持原列表及关联。
        }

        void cancel() { // 只结束当前代理确实发起的手势。
            if (source.gesture != this) return; // 不取消原位或其他分段的按压。
            source.gesture = null; // 先断开关系，避免重入引发重复取消。
            long now = SystemClock.uptimeMillis(); // 使用系统事件时间，不记录按下内容。
            MotionEvent stop = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0); // 同时终止延迟长按和按压反馈。
            try { // 取消也要沿真实头像的手势路径分发。
                target.dispatchTouchEvent(stop); // 不调用业务点击方法。
            } catch (RuntimeException | LinkageError ignored) { // 个别原生控件拒绝取消时不能中断其他行的恢复。
                report(128, "头像：原控件拒绝取消手势，已停止转交。"); // 只记录故障类别，不输出触摸内容。
            } finally { // 不保留临时事件。
                stop.recycle(); // 及时归还事件池。
            }
        }

        @Override // 两个接收行分别保留其触点相对完整头像的位置。
        public boolean onTouchEvent(MotionEvent event) { // 不接管始于头像外的列表滚动和正文点击。
            if (!owned() || !source.linked()) { // 重绑、隐藏或无障碍切换后失效。
                cancel(); // 防止旧行触发延迟长按。
                return false; // 其他操作归还宿主。
            }
            int action = event.getActionMasked(); // 仅区分触摸生命周期。
            if (action == MotionEvent.ACTION_DOWN) { // 只允许按下时建立归属。
                if (source.gesture != null || !hit.contains((int) event.getX(), (int) event.getY())) return false; // 仅从当前可见分段内接收。
                source.gesture = this; // 同一真实头像只接受一条手势。
            }
            if (source.gesture != this) return false; // 不转交其他区域开始的移动。
            MotionEvent copy = MotionEvent.obtain(event); // 转换副本而不污染宿主后续分发。
            try { // 滑动拦截产生的取消同样交给原控件。
                copy.offsetLocation(-left, -top); // 对齐原头像的局部坐标。
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) source.gesture = null; // 同步点击可能解绑，先结束手势归属。
                boolean handled = target.dispatchTouchEvent(copy); // 由宿主处理真实点击、长按和取消。
                if (!handled && source.gesture == this) cancel(); // 目标拒绝后不再保留按压状态。
                return handled; // 不吞掉未处理的事件。
            } catch (RuntimeException | LinkageError ignored) { // 宿主拒绝转交时停用本层跨行路径。
                Layer current = layer; // 事件回调可能已使行离屏。
                if (current != null) { // 仍挂接时立即收回热区和临时避让。
                    current.overlayBlocked = true; // 后续仅在原生位置承接点击。
                    current.release(source); // 不遗留无交互的覆盖图像。
                }
                report(256, "头像：原控件无法接收转交，已切回原生交互。"); // 不记录异常详情。
                return false; // 允许宿主继续处理本事件。
            } finally { // 仅在本次同步调用中持有副本。
                copy.recycle(); // 不跨帧保存用户输入。
            }
        }
    }

    private void clearRelay() { // 撤销当前接收行自己的代理。
        Relay old = relay; // 用实例核实触摸代理的所有权。
        if (old == null) return; // 原生定位不占用代理。
        relay = null; // 先阻止旧代理继续投递。
        if (Build.VERSION.SDK_INT >= 29 && row.getTouchDelegate() == old) row.setTouchDelegate(null); // 不覆盖宿主后来安装的代理。
        old.cancel(); // 结束仍在进行的转交按压。
    }

    private void stopDrawing() { // 切回真实头像时撤下旧覆盖图。
        if (!drawing) return; // 普通行不触发额外重绘。
        drawing = false; // 立即让旧热区失效。
        if (layer != null) layer.invalidate(); // 删除图像，即使目标位置未变。
    }

    private void reset() { // 解绑、离屏和复用共用清理路径。
        leader = null; // 不保留上段来源。
        placed = false; // 旧位置无权继续显示。
        stopDrawing(); // 先撤销覆盖绘制。
        clearRelay(); // 解除本行借出的热区。
        if (gesture != null) gesture.cancel(); // 如果来源先离屏，同步取消接收行发来的手势。
        restoreOffset(); // 最后恢复真实外槽位置。
    }

    private static final class Layer extends View implements ViewTreeObserver.OnPreDrawListener, AccessibilityManager.TouchExplorationStateChangeListener { // 每个列表只注册一组监听。
        final ViewGroup list; // 仅处理最近的聊天列表。
        final AccessibilityManager access; // 仅判断是否保留原生交互，不查询服务列表。
        final Rect slot = new Rect(); // 复用子控件热区，避免滚动时分配临时矩形。
        final ArrayList<AvatarRail> members = new ArrayList<>(); // 只强持有还在该列表挂接的行。
        final IdentityHashMap<View, AvatarRail> index = new IdentityHashMap<>(); // 帧内按直接子项查找接收行，未知项必须断组。
        final int[] xy = new int[2]; // 共用窗口坐标缓冲，不逐控件分配数组。
        final Rect viewport = new Rect(); // 当前可绘制的列表局部范围。
        final Rect visible = new Rect(); // 暂存宿主和祖先共同裁出的范围。
        final ViewTreeObserver observer; // 记录实际注册的观察器，末行离开时成对移除。
        long[] order = new long[16]; // 高位是有符号屏幕纵坐标，低位是直接子项下标。
        int listX, listY; // 同一帧只取一次列表窗口原点。
        boolean overlayBlocked; // 不支持覆盖绘制时仍允许原生行内定位。

        Layer(ViewGroup list) { // 图层不接管触摸，也不参与列表的子行测量。
            super(list.getContext()); // 与当前列表使用同一个窗口上下文。
            this.list = list; // 不从全局查找聊天页面。
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // 不把重复绘制暴露为另一个可操作头像。
            observer = list.getViewTreeObserver(); // 监听实际挂接窗口而非独立的模块视图树。
            list.getOverlay().add(this); // 不重新挂载原头像，不改变宿主行布局。
            access = list.getContext().getSystemService(AccessibilityManager.class); // 用当前窗口服务识别无障碍状态，缺失时保守回退。
            if (access != null) access.addTouchExplorationStateChangeListener(this); // 读屏触摸探索启用时立即归还原生节点，其他服务不禁用滚动跟随。
            observer.addOnPreDrawListener(this); // 一次处理滚动、布局、动画和可视区变化。
        }

        void release(AvatarRail source) { // 失去组内任一绑定时归还同组所有原生入口。
            if (source == null) return; // 尚未提交的行不影响其他分组。
            for (int i = 0; i < members.size(); i++) { // 只在离屏、解绑和绘制失败时核对该列表。
                AvatarRail b = members.get(i); // 不访问其他窗口。
                if (b.leader == source || (b.relay != null && b.relay.source == source)) b.reset(); // 同步撤销分段热区、平移与重复入口避让。
            }
        }

        void removeBinding(AvatarRail old) { // 离开前清理同段临时状态，不向下一行出借头像。
            release(old.leader); // 包括没有头像但正在接收触摸的行。
            old.reset(); // 异常途中未完整关联的状态也可独立归还。
            members.remove(old); // 不再持有已离屏的行。
            invalidate(); // 其他有效行将重新确定代表。
            if (!members.isEmpty()) return; // 同一列表仍需共用预绘制监听。
            if (access != null) access.removeTouchExplorationStateChangeListener(this); // 末行离屏后解除系统服务引用。
            if (observer.isAlive()) observer.removeOnPreDrawListener(this); // 只移除自己的监听。
            list.getOverlay().remove(this); // 不清理宿主的其他装饰。
            LAYERS.remove(list); // 列表不再保留空注册。
        }

        boolean nativeOnly() { // 未知状态也不能擅自移走原无障碍节点。
            return access == null || access.isTouchExplorationEnabled(); // 未能判断或正在触摸探索时不使用跨行图层。
        }

        @Override // 系统状态切换时不等待下一次列表滚动。
        public void onTouchExplorationStateChanged(boolean enabled) { // 主线程同步撤销旧位移和转交。
            if (enabled) for (int i = 0; i < members.size(); i++) members.get(i).reset(); // 恢复原头像所在位置及其原生焦点边界。
            invalidate(); // 退出触摸探索后按当前布局重新核验。
        }

        int localTop(View child) { // 同时刷新共用缓冲中的窗口横坐标。
            child.getLocationInWindow(xy); // 包括包装层的滚动和临时平移。
            return xy[1] - listY; // 以列表上边缘作为统一零点。
        }

        private AvatarRail at(int sortedIndex) { // 从排序后的下标常数时间定位本帧登记项。
            return index.get(list.getChildAt((int) order[sortedIndex])); // 未登记的发送行、提示行或其他行都返回空。
        }

        private void arrange() { // 先建立完整屏幕行序，再沿相邻的双向接边划分连续段。
            if (!list.isShown() || !list.getLocalVisibleRect(visible)) return; // 无障碍启用时仍可移动真实节点，不再整层早退。
            visible.offset(-list.getScrollX(), -list.getScrollY()); // 将宿主内容坐标换成覆盖层的窗口内坐标。
            if (list.getClipToPadding() && !visible.intersect(list.getPaddingLeft(), list.getPaddingTop(), list.getWidth() - list.getPaddingRight(), list.getHeight() - list.getPaddingBottom())) return; // 不能盖住被裁去的上下内距。
            if (!viewport.equals(visible)) { // 祖先裁剪或键盘改变可视底时刷新遮罩。
                viewport.set(visible); // 保存本帧有效范围。
                invalidate(); // 即使头像位置未变也要刷新可见部分。
            }
            if (getWidth() != list.getWidth() || getHeight() != list.getHeight()) layout(0, 0, list.getWidth(), list.getHeight()); // 覆盖层不经过普通子项布局，尺寸需与列表同步。
            list.getLocationInWindow(xy); // 计算统一的坐标原点。
            listX = xy[0]; // 后续保留原头像栏的横向位置。
            listY = xy[1]; // 纵向相对列表定位而不是相对整屏。
            int count = list.getChildCount(); // 所有直接子项都占一个排序位置，不能只看已注册的行。
            if (order.length < count) order = new long[count * 2]; // 仅在超过容量时扩容，不按帧创建集合。
            boolean sorted = true; // 普通顺序滚动通常不需要额外排序。
            for (int i = 0; i < count; i++) { // 一次收集真实屏幕位置。
                order[i] = ((long) localTop(list.getChildAt(i)) << 32) | i; // 保留负坐标并用下标区分相同高度。
                if (i > 0 && order[i] < order[i - 1]) sorted = false; // 逆序布局或子项调整时才排序。
            }
            if (!sorted) Arrays.sort(order, 0, count); // 只排序有内容的区间，不依赖适配器或消息次序。
            for (int i = 0; i < members.size(); i++) { // 每条已绑定行只读取一次气泡范围。
                AvatarRail b = members.get(i); // 按挂接关系校验直接子项。
                if (b.item.getParent() != list || !inside(b.row, b.item) || !inside(b.bubble, b.row) || !b.bubble.isShown() || b.item.getHeight() <= 0 || b.bubble.getHeight() <= 0) continue; // 临时移除或布局未完成的行不作为连接桥。
                b.itemTop = localTop(b.item); // 直接子项的上沿约束原生热区。
                b.itemBottom = b.itemTop + b.item.getHeight(); // 重叠只断开相邻两行，不影响整个列表。
                b.bubbleTop = localTop(b.bubble); // 控件几何不依赖内容类型或正文。
                b.bubbleBottom = b.bubbleTop + b.bubble.getHeight(); // 普通媒体直接使用控件边界。
                if (b.bubble.getBackground() instanceof LayerDrawable frame && frame.getNumberOfLayers() == 1 && frame.getDrawable(0) instanceof ShapeDrawable shape && shape.getShape() instanceof ClassicBubble) { // 只扣除本模块经典背景实际采用的透明内缩。
                    b.bubbleTop += Math.max(0, frame.getLayerInsetTop(0)); // 以实际气泡顶边约束组首。
                    b.bubbleBottom -= Math.max(0, frame.getLayerInsetBottom(0)); // 头像底边贴住底图而不是整行留白。
                }
                if (b.bubbleTop >= b.bubbleBottom) continue; // 折叠气泡不能作为接边桥梁。
                index.put(b.item, index.containsKey(b.item) ? null : b); // 同一直接子项出现多个候选时按未知行处理。
            }
            int start = 0; // 从屏幕最上方的挂接子项开始分段。
            while (start < count) { // 每段处理完直接跳到下一段，不对每行重复扫描组尾。
                AvatarRail first = at(start); // 任何未登记项都不能被跳过后继续原段。
                int end = start; // 默认独立行也能按自身气泡底部定位。
                if (first != null) { // 只处理归属明确的接收行。
                    AvatarRail last = first; // 保存当前已确认段的最后一项。
                    while (end + 1 < count && last.position.joinBottom()) { // 上项未明确下接时禁止连到下一项。
                        AvatarRail next = at(end + 1); // 只检查屏幕次序中紧邻的一行。
                        if (next == null || !AvatarBounds.joins(last.position, next.position, last.itemBottom, next.itemTop)) break; // 未知行、单端接边和当前重叠仅切断此处。
                        last = next; // 扩展至已确认的相邻项。
                        end++; // 不重复检查前面的行。
                    }
                    place(start, end, first, last); // 每个确认段最多绘制一张原头像。
                }
                start = end + 1; // 空项也占位，下一项必须另起一段。
            }
        }

        private boolean vacant(AvatarRail dest, ViewGroup parent, int left, int top, int w, int h, int depth) { // 只核对与本段热区相交的子树。
            if (depth == 0 || Build.VERSION.SDK_INT < 29) return false; // 无公开代理核验能力时仅用原生路径。
            left += parent.getScrollX(); // 换算到父级内容横坐标。
            top += parent.getScrollY(); // 补偿父容器自身滚动。
            for (int i = 0; i < parent.getChildCount(); i++) { // 不查操作目标以外的内容。
                View child = parent.getChildAt(i); // 只读取可见性、几何和操作属性。
                if (child.getVisibility() != View.VISIBLE || (dest.ready && child == dest.carrier)) continue; // 隐藏控件和将被整体移开的头像分支不占热区。
                child.getHitRect(slot); // 已包含该控件的平移。
                if (!slot.intersects(left, top, left + w, top + h)) continue; // 仅检查真实交集。
                if (child == dest.bubble || !(child instanceof ViewGroup shell) || child.isClickable() || child.isLongClickable() || child.isFocusable() || child.getTouchDelegate() != null || !flat(child)) return false; // 不覆盖正文、叶控件、选择框和操作入口。
                if (!vacant(dest, shell, left - slot.left, top - slot.top, w, h, depth - 1)) return false; // 空包装和普通装饰背景本身不阻止转交。
            }
            return true; // 该分段没有已知的交互冲突。
        }

        private boolean route(AvatarRail source, AvatarRail dest, int from, int until) { // 每行只转交可见交集，完整头像可跨越两个行根。
            if (Build.VERSION.SDK_INT < 29 || !(dest.row instanceof ViewGroup host) || !host.isEnabled() || !host.isShown() || !flat(host)) return false; // 不能核实热区时回到原生布局。
            int base = localTop(host); // 行根可能不是列表的直接子项。
            int left = source.homeX - (xy[0] - listX); // 保持真实头像栏位。
            int top = from - base; // 可见分段相对行根的上沿。
            int width = source.avatar.getWidth(); // 沿用实际头像宽度。
            if (left < 0 || top < 0 || (long) left + width > host.getWidth() || until - base > host.getHeight()) return false; // 分段必须完全处于接收行内。
            if (host.getTouchDelegate() != null && host.getTouchDelegate() != dest.relay) return false; // 不强占宿主已有代理。
            if (!vacant(dest, host, left, top, width, until - from, 10)) return false; // 点击区不能覆盖其他可操作控件。
            Relay old = dest.relay; // 同源且未被替换的代理随滚动复用。
            if (old == null || old.source != source || !old.owned()) { // 仅在建立或切换真实来源时申请代理。
                dest.clearRelay(); // 结束旧位置的手势。
                if (host.getTouchDelegate() != null) return false; // 撤销过程中宿主可能已接管。
                dest.relay = dest.new Relay(source, new Rect(left, top, left + width, until - base)); // 首次构造即采用可见热区。
                host.setTouchDelegate(dest.relay); // 不替换原生点击和长按监听。
            }
            Relay link = dest.relay; // 回读实际安装结果。
            if (link == null || !link.owned()) return false; // 不把写入本身视为可安全转交。
            int origin = source.wanted - base; // 完整头像可能始于屏外或上一行。
            if (link.left != left || link.top != origin || link.hit.top != top || link.hit.bottom != until - base || link.hit.width() != width) link.cancel(); // 热区位移后不能把旧长按带到新位置。
            link.left = left; // 转交使用整张头像的局部原点。
            link.top = origin; // 下半段触摸保持其实际纵坐标。
            link.hit.set(left, top, left + width, until - base); // 只接收本行可见部分的按下事件。
            dest.keepRelay = true; // 全部分段核验结束后才统一提交。
            return true; // 此时尚未移动任何原生控件。
        }

        private boolean forward(AvatarRail source, int start, int end) { // 完整覆盖可见热区后才允许绘制跨行图像。
            if (overlayBlocked || Build.VERSION.SDK_INT < 29 || (!source.avatar.isClickable() && !source.avatar.isLongClickable())) return false; // 无法安全转交时贴近最近原生位置。
            int x = source.homeX, y = source.wanted; // 以列表为统一坐标系。
            int w = source.avatar.getWidth(), h = source.avatar.getHeight(); // 使用本帧真实头像外框尺寸。
            if (x < viewport.left || (long) x + w > viewport.right) return false; // 不在横向滑动露出的操作面板上建立代理。
            int cursor = Math.max(y, viewport.top); // 顶部已滚出的部分不接收点击。
            int bottom = (int) Math.min((long) y + h, viewport.bottom); // 底部刚进入时只转交可见部分。
            if (cursor >= bottom) return false; // 离屏后不保留代理。
            for (int i = start; i <= end && cursor < bottom; i++) { // 每个已确认接边的行只试一次。
                AvatarRail dest = at(i); // 也允许借用来源上方的同组行，不限制滚动方向。
                int until = AvatarBounds.coveredUntil(cursor, bottom, dest.itemTop, dest.itemBottom); // 计算当前行实际能承接的部分。
                if (until == cursor) continue; // 未覆盖的行和间隙不能虚增可操作面积。
                if (!route(source, dest, cursor, until)) return false; // 任一段失败时由提交阶段整段撤回。
                cursor = until; // 下一行只能从已经覆盖的位置继续。
            }
            if (cursor != bottom) return false; // 不让局部缺失热区的头像进入覆盖绘制。
            if (!source.drawing || source.drawX != x || source.drawY != y || source.drawWidth != w || source.drawHeight != h) invalidate(); // 图像新增或几何改变时才主动刷新。
            source.drawX = x; // 与热区一致的头像栏位置。
            source.drawY = y; // 贴组尾或视口底边。
            source.drawWidth = w; // 绘制前再次核对宽度。
            source.drawHeight = h; // 绘制前再次核对高度。
            source.drawing = true; // 标明本组已有可交互的覆盖图像。
            return true; // 接下来才允许避让原生位置。
        }

        private void place(int start, int end, AvatarRail first, AvatarRail last) { // 当前连续段所有候选共用组首和组尾边界。
            boolean separate = nativeOnly(); // 触摸探索时保留每个原生节点，只移动真实控件。
            AvatarRail source = null; // 不借用已脱离窗口的组首，也不提升宿主隐藏占位框。
            long distance = Long.MAX_VALUE; // 按原生能达到的位置选择离目标最近的候选。
            int bottom = last.position.joinBottom() && last.itemBottom >= viewport.bottom ? Math.max(last.bubbleBottom, viewport.bottom) : last.bubbleBottom; // 组尾尚未挂接时延续吸底，真实组尾使用底图下沿。
            for (int i = start; i <= end; i++) { // 多张可见头像不再导致整段退出。
                AvatarRail b = at(i); // 没有图片的行仍提供接边和热区。
                b.refresh(); // 允许宿主挂接后才创建的头像进入候选。
                b.ready = false; // 每帧重新确认真实外框和图片。
                if (!b.hasPhoto()) continue; // 隐藏、未加载或已换父的头像不提供图像。
                if (!b.measure()) { // 焦点、按压、动画或原有代理使分支不能安全迁移。
                    separate = true; // 只在当前组保留各自入口，其他组照常随动。
                    continue; // 其他行仍可移动自己独立的头像。
                }
                long y = AvatarBounds.anchor(first.itemTop, first.bubbleTop, bottom, viewport.top, viewport.bottom, b.avatar.getHeight()); // 以组尾和视口共同决定落点，允许边缘部分露出。
                if (y == AvatarBounds.HIDDEN) continue; // 完全离屏时不保留旧显示。
                long near = AvatarBounds.nearest(y, b.low, b.high); // 优先让真实外槽原生承接点击。
                b.wanted = (int) y; // 有效目标已限制在整数区间。
                b.nearest = near == AvatarBounds.HIDDEN ? b.homeY : (int) near; // 过短的行无法原生平移时仍可提供跨行来源。
                b.ready = true; // 已确认为可恢复且有真实内容的候选。
                long gap = near == AvatarBounds.HIDDEN ? Long.MAX_VALUE : Math.abs(near - y); // 优先原生可达的头像，不额外安装触摸代理。
                if (gap <= distance) { // 距离相同保留靠近组尾的一行。
                    source = b; // 一段只选择一个代表头像。
                    distance = gap; // 不读取身份或比较图像。
                }
            }
            if (source == null) { // 没有可以安全移动的原生照片时不制造占位。
                if (first.bubbleTop < viewport.bottom && bottom > viewport.top) report(8, "头像：当前段暂无可移动的已加载头像，保留原生控件并等待后续布局。"); // 只报告首次实际未命中。
                return; // 帧尾归还未使用的位移，不主动轮询。
            }
            boolean cross = !separate && distance != 0 && forward(source, start, end); // 原生路径能够准确对齐时完全不使用覆盖层。
            if (!cross && (distance == Long.MAX_VALUE || source.nearest >= viewport.bottom || (long) source.nearest + source.avatar.getHeight() <= viewport.top)) separate = true; // 原生代表落在视口外或无法容纳时，不能把组内其他可见入口移走。
            for (int i = start; i <= end; i++) { // 全段核验后才统一提交视觉和触摸位置。
                AvatarRail b = at(i); // 包括仅接收点击的无头像行。
                if (!cross || !b.keepRelay) b.clearRelay(); // 任一热区失败则成组撤销已装部分。
                if (!cross || b != source) b.stopDrawing(); // 保证同段最多一张覆盖图。
                if (separate && !b.ready) continue; // 无法接管的行在帧尾按所有权清理或冻结。
                b.leader = separate ? b : source; // 任一方离屏时可撤回整个连续段的临时状态。
                b.placed = true; // 只有提交的热区或原生位移才允许保留。
                if (!b.ready) { // 本行仅提供分组边界或热区。
                    b.restoreOffset(); // 图片被隐藏或卸载后不再沿用旧位置。
                    continue; // 空头像不能执行平移。
                }
                if (separate) { // 触摸探索或独立交互时各行只移动真实节点。
                    long own = AvatarBounds.anchor(b.itemTop, b.bubbleTop, b.bubbleBottom, viewport.top, viewport.bottom, b.avatar.getHeight()); // 只依据本行气泡和可视底。
                    long reach = AvatarBounds.nearest(own, b.low, b.high); // 保留当前行原本的触摸边界。
                    b.nearest = reach == AvatarBounds.HIDDEN ? b.homeY : (int) reach; // 不隐藏或合并无障碍节点。
                }
                b.shift(!separate && (cross || b != source)); // 只对已由可操作代表替代的入口做整体避让。
            }
            if (cross) report(1, "头像：已按组尾和可视底跨行定位，可见热区已转交原生头像。"); // 记录实际走通的转交路径。
            else if (separate) report(16, "头像：触摸探索、独立交互或空间限制，保留各行原生入口并在行内定位。"); // 说明没有合并的原因。
            else if (distance != 0) report(2, "头像：跨行热区无法完整转交，已采用最接近目标的原生位置。"); // 触摸冲突不再导致全段停用。
            else report(32, "头像：已用原生控件对齐组尾或可视底，保留原生点击与长按。"); // 不将单纯注册监听误报为实际对齐。
        }

        @Override // 每个列表只使用一处预绘制回调处理当前挂接行。
        public boolean onPreDraw() { // 不取消宿主绘制，不用定时器推动滚动。
            for (int i = 0; i < members.size(); i++) { // 在本帧重新核验所有提交和转交资格。
                AvatarRail b = members.get(i); // 仅检查当前列表的活绑定。
                b.placed = b.keepRelay = false; // 不沿用旧帧位置和热区权限。
            }
            boolean complete = false; // 一旦中断不能保留未提交完的位移和代理。
            try { // 特殊宿主布局不能阻断聊天页面。
                arrange(); // 统一读取物理行序、气泡边界和视口裁剪。
                complete = true; // 正常早退也要在帧尾撤下未使用的行。
            } catch (RuntimeException | LinkageError error) { // 瞬态异常不能永久关闭整个列表。
                report(4, "头像：当前布局无法核验，已回退原生显示，后续布局将重新检查。"); // 不输出异常或会话数据。
            } finally { // 每轮释放临时索引和失效位置。
                index.clear(); // 不跨帧保留已离屏的子项。
                for (int i = 0; i < members.size(); i++) { // 只撤销本帧没有通过核验的绑定。
                    AvatarRail b = members.get(i); // 不触碰宿主其他控件。
                    if (!complete || !b.placed) b.reset(); // 重排、隐藏或归属变化时立即归还原生状态。
                }
            }
            return true; // 不阻塞宿主绘制。
        }

        @Override // 跨行时画原生控件，不缓存图片也不改变真实父子关系。
        protected void onDraw(Canvas canvas) { // 原生定位的组无需覆盖绘制。
            for (int i = 0; i < members.size(); i++) { // 仅在覆盖层刷新时复查各分段代理是否被宿主接管。
                Relay link = members.get(i).relay; // 不为每个来源重复遍历整表。
                if (link != null && !link.owned()) release(link.source); // 任一段失去触摸权限就恢复原生入口。
            }
            for (int i = 0; i < members.size(); i++) { // 只检查当前挂接行。
                AvatarRail source = members.get(i); // 可能持有本段已获准的头像。
                if (!source.drawing) continue; // 原生平移和未选中头像都不能叠画。
                int save = canvas.save(); // 隔离各个头像的裁剪和平移。
                try { // 原生控件可能在预绘制后重新绑定。
                    if (!source.linked()) { // 来源失效时不能只撤销图像而留下点击区域。
                        release(source); // 立即恢复同段所有入口。
                        continue; // 其他段继续独立绘制。
                    }
                    if (!canvas.clipRect(viewport)) continue; // 不覆盖列表之外的页面。
                    canvas.translate(source.drawX, source.drawY); // 与实际触控使用相同的完整原点。
                    canvas.clipRect(0, 0, source.drawWidth, source.drawHeight); // 保持实际头像外框尺寸。
                    source.avatar.draw(canvas); // 不提取位图、图片地址或其他会话数据。
                } catch (RuntimeException | LinkageError error) { // 特殊控件不支持直接绘制时不反复尝试覆盖。
                    overlayBlocked = true; // 下帧仍允许所有原生定位。
                    release(source); // 同步恢复当前组热区和位移。
                    report(64, "头像：宿主不支持覆盖绘制，已恢复触摸并改用行内定位。"); // 不输出异常详情。
                } finally { // 早退或异常都不能污染画布栈。
                    canvas.restoreToCount(save); // 回到本头像绘制前的坐标和裁剪。
                }
            }
        }
    }
}
