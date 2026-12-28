package io.github.lqaqlaaa.tot; // 只在模块内部接收本次绑定的视图和原生接边。

import android.app.Activity; // 仅确认当前宿主窗口是否正在结束，不依赖 TIM 的页面类。
import android.content.Context; // 从本列表的上下文寻找所属窗口。
import android.content.ContextWrapper; // 兼容主题包装，不持有其他会话的页面。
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

final class AvatarRail implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener { // 每个绑定只管理自身改过的控件状态。
    private static final WeakHashMap<ViewGroup, WeakReference<Layer>> LAYERS = new WeakHashMap<>(); // 全局不经图层反向强持有列表。
    private static final Runnable SKIP = () -> { }; // 无效输入也允许调用方无条件执行一次清理。
    private static int reported; // 仅在主线程按结果类别各提示一次，不记录任何行信息。
    private final View row; // 监听行根的离屏和重新挂接。
    private final View bubble; // 只取气泡边界，不接触正文。
    private View avatar; // 预绑定时可能为空，挂接后仍可从本行原生定位器补取。
    private final BubblePosition position; // 只使用本次绑定传入的上下接边。
    private View item; // 行根外可能还有包装层，索引以列表直接子项为准。
    private Layer layer; // 离屏立即断开对列表层的引用。
    private ViewTreeObserver pending; // 仅在已挂窗但暂离列表的复用行上等待父链复位。
    private boolean loaded; // 空图可以预先移动原生外框，但不能代替别行或借出跨行入口。
    private View carrier; // 仅平移原生头像本身或不包含其他可见分支的独立外槽。
    private float writtenX, writtenY; // 分轴记录自己从零写入的平移量，不能覆盖宿主之后的写入。
    private int itemTop, itemBottom, bubbleTop, bubbleBottom; // 区分整行物理边界与扣去外间距的气泡轮廓。
    private int homeX, homeY, low, high; // 消去上帧偏移后的原生位置和外层允许触摸的纵向范围。
    private int wanted, nearest; // 目标纵坐标和真实控件在原行内能到达的最近位置。
    private int drawX, drawY, drawWidth, drawHeight; // 只为可见热区已完成转交的来源保存绘制几何。
    private boolean closed, placed, ready, drawing, keepRelay; // 区分永久解绑、本帧保留、候选可用、覆盖绘制与转交续用。
    private boolean slotDrawing; // 仅标记已提交覆盖图来自原生折叠槽，绝不作为通过交付核验的缓存。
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
            row.addOnLayoutChangeListener(binding); // 同窗换父不保证触发进出窗口事件，真实布局时再验归属。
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
        connect(); // 能确认父链时立刻加入本帧，不延迟初次定位。
        if (closed || layer != null || pending != null || !row.isAttachedToWindow()) return; // 只为暂时无父的挂窗行安排一次补查。
        pending = row.getViewTreeObserver(); // RecyclerView 临时摘下复用行时仍可从挂窗信息拿到窗口观察器。
        pending.addOnPreDrawListener(this); // 即使放回原坐标而没有行布局通知，也能在绘制前补上登记。
        row.postInvalidateOnAnimation(); // 本次绑定若晚于预绘制，主动请求下一帧而不等滚动。
    }

    private void unwatch() { // 不允许旧绑定的窗口回调进入复用后的行。
        if (pending != null && pending.isAlive()) pending.removeOnPreDrawListener(this); // 解除实际登记的观察器，不误删列表层监听。
        pending = null; // 释放旧窗口，允许下一次挂接重新登记。
    }

    @Override // 只在父链尚未确定或发生变化时重新关联，不在每次布局重置跟随位置。
    public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 父项暂时拆装不一定触发窗口回调。
        if (!closed && row.isAttachedToWindow() && (layer == null || item.getParent() != layer.list || !inside(row, item))) onViewAttachedToWindow(row); // 依照当前层次归还旧列表并补入新列表。
    }

    @Override // 当前帧预绘制回调列表可能已形成快照，新加的列表监听要到下帧才会自然执行。
    public boolean onPreDraw() { // 仅处理正常挂接路径暂时找不到父级的行。
        if (pending == null) return true; // 旧回调即使仍在分发快照里，也不能干扰新绑定。
        unwatch(); // 先解除一次性监听，后续父链变化由布局或挂接通知接续。
        connect(); // 当前行已被放回列表时立即登记。
        return layer == null || layer.onPreDraw(); // 直接核验本帧几何，不为补登记取消宿主绘制。
    }

    private void connect() { // 初次绑定、挂接、布局和临时摘挂后的补查共用同一登记入口。
        if (closed || !row.isAttachedToWindow()) return; // 过期回调不得重新建立列表层。
        if (layer != null && item.getParent() == layer.list && inside(row, item)) return; // 正常重排不重复添加成员。
        if (layer != null) leave(); // 换父先撤销旧代理和位移，再登记新列表。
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
                unwatch(); // 父链已确认，不再保留单行预绘制监听。
                current.wake(); // 主动驱动真实列表绘制，未布局的零尺寸覆盖层不能可靠唤醒窗口。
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
        row.removeOnLayoutChangeListener(this); // 下一次复用不得触发本次的换父补查。
        leave(); // 与临时离屏共用可逆清理路径。
    }

    private void leave() { // 在解除列表引用前先归还宿主控件。
        unwatch(); // 从未找到列表的行也必须清理等待中的窗口监听。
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

    private boolean currentSource() { // 可见原生来源仍由宿主加载，只在借用前核实消息归属和外框身份。
        return ChatRows.live(row, bubble) && !closed && layer != null && avatar != null && SenderHeader.avatar(row) == avatar; // 换项、换父或装饰被替换时拒绝用旧外框代表整组。
    }

    private boolean hasPhoto() { // 跨行转交、退场保留和实际绘制都要求真实图片已经就绪。
        return hasFrame() && loaded && currentSource(); // 框有尺寸且有图仍不够，转交、重绘和触摸均须归属当前行。
    }

    private boolean hasFrame() { // 原生行内移动只需要已挂窗且尺寸有效的外框，可先于异步图片到达。
        if (closed || layer == null || avatar == null || !avatar.isAttachedToWindow() || !avatar.isShown()) return false; // 离屏或隐藏的外框不再提供照片。
        if (avatar.getWidth() <= 0 || avatar.getHeight() <= 0 || !inside(avatar, row) || !inside(row, item) || item.getParent() != layer.list) return false; // 未测量和已换父控件不参与。
        if (inside(bubble, avatar) || inside(avatar, bubble)) return false; // 正文装饰不是行头像。
        if (!(avatar.getParent() instanceof View frame) || frame.getId() != SenderHeader.AVATAR_SLOT || frame.getHeight() <= 1) return false; // 组中或组末的一像素占位不等于有效来源，不能放大旧图。
        View photo = avatar.findViewById(SenderHeader.AVATAR_IMAGE); // 仅复查 TIM 4050 外框里的原生图片状态。
        if (!(photo instanceof ImageView image) || image.getParent() != avatar || !image.isAttachedToWindow() || !image.isShown() || image.getWidth() <= 0 || image.getHeight() <= 0) return false; // 未完成真实布局或已隐藏的图片不能用作定位依据。
        loaded = image.getAlpha() > 0f && image.getDrawable() != null; // 不读取图像内容，淡入前仅允许原生控件在本行预定位。
        for (View v = avatar; v != layer.list; ) { // 检查外框到当前列表的实时透明状态。
            if (!(v.getAlpha() > 0f) || !(v.getParent() instanceof View parent)) return false; // 不强行显示宿主主动透明的分支。
            v = parent; // 只沿当前行的父链检查。
        }
        return true; // 视口外的挂接头像仍可沿同一连续段跟随。
    }

    private boolean delivered() { // 仅核验本行已被宿主实际填充的折叠头像，不改变可见性或尺寸。
        try { // 此检查也会在原始触摸分发中调用，宿主异常不得传出。
            if (Build.VERSION.SDK_INT < 29 || closed || layer == null || layer.nativeOnly() || !position.joinTop()) return false; // 仅允许支持代理回读且未启用触摸探索的接收中尾行。
            if (avatar == null || avatar.getVisibility() != View.INVISIBLE || !avatar.isAttachedToWindow() || !row.isAttachedToWindow() || !layer.list.isAttachedToWindow()) return false; // 不能借用已离窗、回收或被移除的来源。
            if (item == null || item.getParent() != layer.list || !inside(row, item) || !inside(bubble, row) || !bubble.isShown() || !inside(avatar, row)) return false; // 同时核实列表、行及气泡未被复用到别处。
            if (inside(avatar, bubble) || inside(bubble, avatar) || SenderHeader.avatar(row) != avatar) return false; // 只接收当前原生定位器确认的独立头像外框。
            if (!(avatar.getParent() instanceof View frame) || frame.getId() != SenderHeader.AVATAR_SLOT || frame.getHeight() != 1 || !frame.isShown()) return false; // 仅匹配宿主的单像素折叠槽，不能绕过整行或祖先隐藏。
            View photo = avatar.findViewById(SenderHeader.AVATAR_IMAGE); // 只检查原生图片节点的布局与显示许可。
            if (!(photo instanceof ImageView image) || image.getParent() != avatar || !image.isAttachedToWindow() || image.getVisibility() != View.VISIBLE || image.getDrawable() == null) return false; // 父框不可见时不能用图片的聚合可见性判断自身状态。
            int minimum = Math.max(2, Math.round(16f * avatar.getResources().getDisplayMetrics().density)); // 仅作过小占位的拒绝下限，绘制始终使用控件原尺寸。
            if (avatar.getWidth() < minimum || avatar.getHeight() < minimum || avatar.getWidth() != avatar.getMeasuredWidth() || avatar.getHeight() != avatar.getMeasuredHeight()) return false; // 未测量、仍在收缩或只剩一像素的外框一律不画。
            if (image.getWidth() < minimum || image.getHeight() < minimum || image.getWidth() > avatar.getWidth() || image.getHeight() > avatar.getHeight()) return false; // 不使用微小图标、无尺寸内容或超出外框的图片。
            if ((!avatar.isClickable() && !avatar.isLongClickable()) || (avatar.isPressed() && gesture == null) || frame.hasFocus()) return false; // 必须能原生处理操作，且不移动已有的原位按压或键盘焦点。
            if (avatar.isAccessibilityFocused() || image.isAccessibilityFocused() || frame.isAccessibilityFocused()) return false; // 保留辅助焦点所属节点的原始位置。
            for (View v = image; v != layer.list; ) { // 连同折叠外框检查当前完整父链，拒绝主动透明和变换中的分支。
                if (!(v.getAlpha() > 0f) || !v.isEnabled() || !flat(v) || (v.getAnimation() != null && !v.getAnimation().hasEnded())) return false; // 禁用和动画期间不能用静态热区代替实际交互。
                if (!(v.getParent() instanceof View parent)) return false; // 中途脱离列表时不再沿用当前来源。
                v = parent; // 只向上核对本行，不搜索其他头像。
            }
            return AvatarDelivery.ready(row, bubble, avatar); // 最后由主线确认绑定身份及原生填充，非空图片或外框标签不构成交付证明。
        } catch (RuntimeException | LinkageError ignored) { // 控件或交付接口临时不可用时保守退出。
            report(8192, "头像：当前折叠外框无法核实原生交付，已跳过转交。"); // 只报告失败类型，不记录视图或身份。
            return false; // 不允许用缓存照片或上一轮来源填补。
        }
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

    private AvatarBounds.Motion interaction() { // 只有已核实的头像分支才会查询交互状态。
        boolean assistFocus = false; // 未启用辅助服务时无需逐帧再查询头像内部节点。
        if (Build.VERSION.SDK_INT >= 29 && layer.access != null && layer.access.isEnabled()) { // 只在可跨行的平台检查辅助焦点，不把服务总开关当成焦点。
            View photo = avatar.findViewById(SenderHeader.AVATAR_IMAGE); // 仅核对头像分支，不访问服务列表或聊天内容。
            assistFocus = avatar.isAccessibilityFocused() || carrier.isAccessibilityFocused() || (photo != null && photo.isAccessibilityFocused()); // 图片、外框和随动父槽任一获焦都要保护。
        }
        return AvatarBounds.motion(writtenX, writtenY, avatar.isPressed() && gesture == null, carrier.hasFocus(), assistFocus); // 已转交的跨行手势不算原位按压。
    }

    private boolean measure() { // 取得真实可达范围，不用父槽的旧位置限制整支移动。
        View next = branch(); // 重排和多选可能让上次的独占分支失效。
        if (next != carrier) { // 不在新分支上继承旧偏移。
            restoreOffset(); // 先按所有权恢复旧状态。
            carrier = next; // 以下几何统一采用当前独立外槽。
        }
        if (carrier.getTranslationX() != writtenX || carrier.getTranslationY() != writtenY) return false; // 宿主已接管任一轴时不冻结旧位置，也不覆盖新位移。
        AvatarBounds.Motion motion = interaction(); // 退场保留与正常定位遵守同样的按压和焦点保护。
        if (motion != AvatarBounds.Motion.FOLLOW) { // 在拒绝迁移时同时决定帧尾动作，避免辅助焦点和键盘焦点走不同路径。
            placed = motion == AvatarBounds.Motion.HOLD; // 只保持受保护的原生纵移，不延续已停放的屏外热区。
            if (placed) leader = this; // 原生按压或焦点保留只属于本行，不再依附上帧代表。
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

    private boolean linked() { // 退场、实际绘制与每一次转交事件共同复查来源，不能只信上帧标记。
        if (!drawing || layer == null || layer.nativeOnly() || avatar == null || !avatar.isEnabled() || avatar.getWidth() != drawWidth || avatar.getHeight() != drawHeight) return false; // 失去绑定、控件尺寸或无障碍许可立即停止覆盖。
        if (slotDrawing) return delivered(); // 折叠路径从不要求原生显现或屏外停放，只认此刻仍可证明的交付。
        return hasPhoto() && carrier != null && writtenX != 0f && carrier.getTranslationX() == writtenX && carrier.getTranslationY() == writtenY; // 可见来源仍要求真实头像及本模块持有的避让位移。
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
            return Build.VERSION.SDK_INT >= 29 && relay == this && row.getTouchDelegate() == this && layer != null && source.layer == layer && source.avatar == target && item.getParent() == layer.list && inside(row, item) && row.isShown() && row.isEnabled() && ChatRows.live(row, bubble); // 承接热区的行也须保持本轮绑定，换项即取消旧手势。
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
            if (!owned() || layer.holding || !source.linked()) { // 退场画面不再接收新手势，重绑与无障碍切换同样立即失效。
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
        slotDrawing = false; // 不向下一次原生定位或下一轮绑定传递隐藏来源资格。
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

    private static final class Layer extends View implements Runnable, ViewTreeObserver.OnPreDrawListener, AccessibilityManager.TouchExplorationStateChangeListener { // 每个列表只注册一组监听。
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
        final Activity screen; // 随列表层销毁，不在全局索引强持有页面。
        final ViewTreeObserver.OnWindowFocusChangeListener focus = this::windowChanged; // 单独观察窗口，避免覆盖 View 自己的焦点回调。
        int pass; // 每个列表合并补帧次数，同批挂接不为每行建定时器。
        boolean queued, unsettled, committed, focusedOnce, holding; // 分别表示待补帧、等待布局、存在有效提交、曾获窗口焦点和退场保留。
        boolean neutral, anchored; // 当前外层是否静止，以及是否已有同尺寸的稳定窗口参照。
        int restX; // 仅保留本列表在静止窗口中的横坐标，不保存任何图片。

        Layer(ViewGroup list) { // 图层不接管触摸，也不参与列表的子行测量。
            super(list.getContext()); // 与当前列表使用同一个窗口上下文。
            this.list = list; // 不从全局查找聊天页面。
            screen = activity(list.getContext()); // 只解析一次本列表所属的宿主页面。
            focusedOnce = list.hasWindowFocus(); // 入场尚未获焦与离开时失去焦点不能混为一谈。
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // 不把重复绘制暴露为另一个可操作头像。
            observer = list.getViewTreeObserver(); // 监听实际挂接窗口而非独立的模块视图树。
            list.getOverlay().add(this); // 不重新挂载原头像，不改变宿主行布局。
            access = list.getContext().getSystemService(AccessibilityManager.class); // 用当前窗口服务识别无障碍状态，缺失时保守回退。
            if (access != null) access.addTouchExplorationStateChangeListener(this); // 读屏触摸探索启用时立即归还原生节点，其他服务不禁用滚动跟随。
            observer.addOnPreDrawListener(this); // 一次处理滚动、布局、动画和可视区变化。
            observer.addOnWindowFocusChangeListener(focus); // 首次获焦或退场取消时，即使没有滚动也重新检查。
        }

        private static Activity activity(Context context) { // 从当前视图的主题包装向外查找，不解析业务对象。
            for (int i = 0; i < 12 && context instanceof ContextWrapper wrapper; i++) { // 限制深度，异常循环包装不能阻塞界面线程。
                if (context instanceof Activity host) return host; // 只使用当前窗口所属页面的结束状态。
                context = wrapper.getBaseContext(); // 去掉一层主题或配置包装。
            }
            return null; // 无明确页面仍可依据窗口失焦和实际过渡共同判断。
        }

        private void windowChanged(boolean focused) { // 焦点变化不一定伴随列表布局。
            if (members.isEmpty()) return; // 已移除的列表不再唤醒窗口。
            if (focused) { // 首次入场、返回和取消退出都要核实最新布局。
                focusedOnce = true; // 后续失焦才可能是实际离场。
                wake(); // 清除上次退场的保留资格并请求真实绘制。
            } else list.invalidate(); // 仅失焦不复位，下一帧再核对是否确实处于过渡。
        }

        private void cancelRetry() { // 取消当前列表唯一的补帧任务。
            if (queued) list.removeCallbacks(this); // 从实际投递的列表队列移除，不能只清布尔标志。
            queued = false; // 已出队的旧任务也不再获得执行资格。
        }

        private void schedule() { // 只在绑定后及第一次布局尚不稳定时有限补帧。
            if (queued || members.isEmpty() || !list.isAttachedToWindow()) return; // 同一列表只保留一个请求。
            int delay = AvatarBounds.retryDelay(pass); // 滚动不重置预算，长期缺图不会无限刷新。
            if (delay < 0) return; // 用尽预算后只响应宿主自己的布局和绘制。
            queued = true; // 标明已有待执行请求，合并同批绑定。
            list.postOnAnimationDelayed(this, delay); // 在动画阶段唤醒列表，随后预绘制再读最终几何。
        }

        void wake() { // 挂接和重绑不能只让尚无尺寸的覆盖层失效。
            committed = false; // 绑定集合变了，上一帧没有保留资格。
            if (pass != 0) cancelRetry(); // 新绑定不能排在旧绑定的长延时之后。
            pass = 0; // 仅新一轮绑定或窗口恢复才重新给出补帧预算。
            invalidate(); // 清掉覆盖层可能缓存的旧绘制指令。
            list.invalidate(); // 主动要求当前窗口绘制，不依赖下一次滚动。
            schedule(); // 额外核对一帧，覆盖宿主在本轮预绘制之后的回写。
        }

        @Override // 只重新请求绘制，不在异步任务中保存或写入旧行坐标。
        public void run() { // 最终位置始终由当前帧仍有效的成员计算。
            if (!queued) return; // 已取消请求不得复活退场或旧绑定。
            queued = false; // 只有执行过的请求才会消耗一次机会。
            if (members.isEmpty() || !list.isAttachedToWindow()) return; // 最后一行离屏后不推动旧窗口。
            pass++; // 限制本次绑定的自发补帧次数。
            list.invalidate(); // 真正的计算留到本次布局完成之后。
        }

        private boolean transitioning() { // 仅在曾获焦的窗口失焦后检查是否正在裁剪或变换。
            if (!list.getLocalVisibleRect(visible) || visible.width() < viewport.width() || visible.height() < viewport.height()) return true; // 转场暂时缩小的可见区不是新的组尾。
            for (View v = list; v != null; v = v.getParent() instanceof View parent ? parent : null) { // 检查列表与页面外层，不查询业务内容。
                if (!flat(v) || v.getAlpha() < 1f || v.getTranslationX() != 0f || v.getTranslationY() != 0f || (v.getAnimation() != null && !v.getAnimation().hasEnded())) return true; // 识别滑出、淡出和缩放过渡。
            }
            return false; // 普通弹窗失焦仍按真实列表几何计算。
        }

        private boolean exiting() { // 同一 Activity 的侧滑或淡出可以先于窗口焦点变化，不能只等失焦。
            boolean lost = focusedOnce && !list.hasWindowFocus(); // 首次尚未获焦不是离开。
            boolean sameSize = getWidth() == list.getWidth() && getHeight() == list.getHeight(); // 旋转和键盘引起的尺寸变化必须重新测量。
            if (!sameSize) anchored = false; // 新尺寸只允许用下一次静止提交建立参照。
            boolean translated = false, fading = false; // 只看整张列表和页面祖先，忽略单行回复侧滑及气泡动画。
            neutral = true; // 先假定外层静止，再逐级排除临时坐标。
            for (View v = list; v != null; v = v.getParent() instanceof View parent ? parent : null) { // 不跟踪聊天窗口以外的对象。
                translated |= v.getTranslationX() != 0f; // 同窗页面整体平移时使用完整视口，而非逐帧收窄的横向边界。
                fading |= v.getAlpha() < 1f; // 只有先有不透明的稳定提交才会把降低透明度当成离场。
                if (!flat(v) || (v.getAnimation() != null && !v.getAnimation().hasEnded())) neutral = false; // 缩放或入场动画期间不能建立新的稳定参照。
            }
            neutral &= !translated && !fading; // 仅在自然位置记录窗口基准。
            if (AvatarBounds.keepExit(!viewport.isEmpty(), screen != null && screen.isFinishing(), lost, lost && transitioning())) return true; // 仍处理明确的页面结束及失焦转场。
            if (!anchored || !sameSize || viewport.isEmpty()) return false; // 首次显示或旧视口不再适用时按真实几何布置。
            list.getLocationInWindow(xy); // 只用窗口横坐标判断整体滑出，纵向滚动不构成证据。
            boolean shifted = xy[0] != restX; // 兼容重新布局而不是设置平移属性的侧滑实现。
            boolean clipped = shifted && (!list.getLocalVisibleRect(visible) || visible.width() < viewport.width()); // 横移并被窗口截断时不把可见宽度当作新的头像栏。
            return AvatarBounds.sameWindowExit(anchored, sameSize, shifted, clipped, translated, fading); // 取消侧滑并回到常态后立即恢复正常预绘制。
        }

        private boolean retainExit() { // 所有剩余来源和分段仍有效才可冻结，否则在原视口重做交接。
            if (!committed || !list.isAttachedToWindow() || nativeOnly() || getWidth() != list.getWidth() || getHeight() != list.getHeight()) return false; // 尺寸、挂接或辅助状态改变时重算，不套旧视口。
            boolean live = false; // 移除当前行后，旧的整层提交标志不能证明还留有有效来源。
            for (int i = 0; i < members.size(); i++) { // 确认没有换父、重绑或被宿主接管的旧分支。
                AvatarRail b = members.get(i); // 只使用本列表已提交的绑定。
                if (!b.placed) continue; // 未提交的行没有旧位置可保留。
                if (b.closed || b.item.getParent() != list || !inside(b.row, b.item) || !inside(b.bubble, b.row) || !b.bubble.isShown() || !ChatRows.live(b.row, b.bubble)) return false; // 退场也要核验全部连接行，不用旧组边界为新项避让。
                if (b.leader == null || b.leader.layer != this || b.leader.closed || !b.leader.placed || b.leader.leader != b.leader) return false; // 已撤销或换组的代表不能继续支撑其他行的避让。
                if (b.relay != null && (b.relay.source != b.leader || !b.relay.owned())) return false; // 剩余分段必须仍归同一来源和原行所有。
                if (b.carrier != null && (!b.hasPhoto() || !b.avatar.isEnabled() || !b.carrier.isEnabled() || b.branch() != b.carrier || b.carrier.getTranslationX() != b.writtenX || b.carrier.getTranslationY() != b.writtenY || b.interaction() != AvatarBounds.Motion.FOLLOW)) return false; // 先验真实头像，再保护禁用状态、按压、焦点和位移所有权。
                if (b.leader == b) { // 只有仍在成员表中的真实代表能使末帧继续有效。
                    if (b.drawing ? !b.linked() : b.carrier == null) return false; // 折叠来源没有可平移外槽，退场保留也必须由本轮交付和有效覆盖关系证明。
                    live = true; // 至少还有一处已核实的原生或跨行头像。
                }
            }
            return live; // 只保留仍有真实来源的安全画面，不能靠失效的提交标志冻结空列表。
        }

        private void cancelGestures() { // 退场可能先触发回收，也可能先触发预绘制，两条路径都立即终止转交。
            for (int i = 0; i < members.size(); i++) { // 不取消宿主自行处理的原生按压。
                Relay active = members.get(i).gesture; // 只找实际接收过跨行按下事件的来源。
                if (active != null) active.cancel(); // 先清除手势归属再发取消，防止退出期间误触长按。
            }
        }

        void release(AvatarRail source) { // 来源或必需的热区失效时归还同组所有原生入口。
            if (source == null) return; // 尚未提交的行不影响其他分组。
            for (int i = 0; i < members.size(); i++) { // 只在离屏、解绑和绘制失败时核对该列表。
                AvatarRail b = members.get(i); // 不访问其他窗口。
                if (b.leader == source || (b.relay != null && b.relay.source == source)) b.reset(); // 同步撤销分段热区、平移与重复入口避让。
            }
        }

        private void interrupt(AvatarRail source) { // 把切断跨行关系与恢复原生位置分开，避免回收期间瞬间显示行首。
            if (source == null) return; // 无关联的普通行不影响其他段。
            source.stopDrawing(); // 缺少任一段后立即使旧画面及关联触摸失效。
            for (int i = 0; i < members.size(); i++) { // 只处理还挂在当前列表、曾依赖失效关系的行。
                AvatarRail b = members.get(i); // 已移除的来源不在此表，绝不借用它的头像。
                if (b.relay != null && b.relay.source == source) b.clearRelay(); // 同步取消所有依赖原来源的按压及长按。
                if (b.leader != source) continue; // 其余已对齐的段无需归位。
                b.leader = null; // 断开旧来源引用，下一次预绘制必须重新确定同组关系。
                b.placed = false; // 临时只保留本行自有位移，不准旧提交参与退场冻结。
            }
        }

        void removeBinding(AvatarRail old) { // 回收只还原离开行，仍在屏内的真实控件在绘制前直接交接。
            AvatarRail source = old.leader; // 仅用于同步断开旧的分组关系。
            AvatarRail routed = old.relay == null ? null : old.relay.source; // 兼容触摸代理已装好、分组未提交的情况。
            members.remove(old); // 先从活动表排除旧行。
            old.reset(); // 解绑行立即归还位移和热区，绝不跨绑定保留。
            interrupt(old); // 移除所有仍指向该行的分段或代表引用。
            if (routed != old) interrupt(routed); // 缺少任一可见分段就不能继续使用原代理。
            boolean aboveTail = source != null && source.slotDrawing && old.itemBottom <= source.itemTop && old.itemBottom <= Math.max(viewport.top, source.drawY); // 回收发生在已交接的尾行和全部可见热区上方，不会切断它们之间的连接。
            if (!aboveTail && source != old && source != routed && source != null && source.drawing) interrupt(source); // 真实连接缺口仍要撤回来源，不能跨缺失行沿用上帧热区。
            invalidate(); // 立即移除覆盖层缓存的旧绘制指令。
            if (!members.isEmpty()) { // 有剩余行时不能等待下一次手动滚动才重新交接。
                committed = false; // 新组合即使在退场中也须重验，不能冻结半截热区。
                try { // 窗口销毁中可能无法再判断焦点。
                    holding = exiting(); // 无有效旧提交时只阻止退场代理，不借用原头像。
                    if (holding) cancelGestures(); // 不等待预绘制才终止异步长按。
                } catch (RuntimeException | LinkageError ignored) { // 判断失败不能中止解绑。
                    holding = true; // 暂停跨行交互，直至下一次预绘制重新确认。
                    cancelGestures(); // 窗口状态不明时取消已开始的转交。
                }
                list.invalidate(); // 唤醒真实列表的预绘制，在下一帧直接应用接替位置。
                return; // 仍有挂接行，保留观察器。
            }
            cancelRetry(); // 原列表不再有绑定，立即撤销排队的补帧。
            if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(focus); // 与创建时的窗口监听成对解除。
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
            wake(); // 辅助状态改变后不能沿用旧的退场资格，主动刷新实际列表。
        }

        int localTop(View child) { // 同时刷新共用缓冲中的窗口横坐标。
            child.getLocationInWindow(xy); // 包括包装层的滚动和临时平移。
            return xy[1] - listY; // 以列表上边缘作为统一零点。
        }

        private AvatarRail at(int sortedIndex) { // 从排序后的下标常数时间定位本帧登记项。
            return index.get(list.getChildAt((int) order[sortedIndex])); // 未登记的发送行、提示行或其他行都返回空。
        }

        private void arrange() { // 先建立完整屏幕行序，再沿相邻的双向接边划分连续段。
            if (!list.isShown() || !list.isAttachedToWindow()) return; // 真实离屏仍须在帧尾归还全部状态。
            if (holding && getWidth() == list.getWidth() && getHeight() == list.getHeight()) { // 退场中有行被回收时，用同尺寸列表最后一次完整的视口重新分组。
                visible.set(viewport); // 不用滑出或淡出时逐渐收窄的裁剪区把头像拉回原位。
            } else { // 初次布局、正常滚动、尺寸变化和取消退出都按最新视口定位。
                if (!list.getLocalVisibleRect(visible)) return; // 没有可见区域不建立触控。
                visible.offset(-list.getScrollX(), -list.getScrollY()); // 还原到覆盖层的列表局部坐标。
                if (list.getClipToPadding() && !visible.intersect(list.getPaddingLeft(), list.getPaddingTop(), list.getWidth() - list.getPaddingRight(), list.getHeight() - list.getPaddingBottom())) return; // 不侵入裁剪内边距。
            }
            if (!viewport.equals(visible)) { // 祖先裁剪或键盘改变可视底时刷新遮罩。
                viewport.set(visible); // 保存本帧有效范围。
                invalidate(); // 即使头像位置未变也要刷新可见部分。
            }
            if (getWidth() != list.getWidth() || getHeight() != list.getHeight()) layout(0, 0, list.getWidth(), list.getHeight()); // 覆盖层不经过普通子项布局，尺寸需与列表同步。
            list.getLocationInWindow(xy); // 计算统一的坐标原点。
            listX = xy[0]; // 后续保留原头像栏的横向位置。
            listY = xy[1]; // 纵向相对列表定位而不是相对整屏。
            int count = list.getChildCount(); // 所有直接子项都占一个排序位置，不能只看已注册的行。
            unsettled = count == 0; // 已挂窗但尚无直接子项时保留有限的补帧机会。
            if (order.length < count) order = new long[count * 2]; // 仅在超过容量时扩容，不按帧创建集合。
            boolean sorted = true; // 普通顺序滚动通常不需要额外排序。
            for (int i = 0; i < count; i++) { // 一次收集真实屏幕位置。
                order[i] = ((long) localTop(list.getChildAt(i)) << 32) | i; // 保留负坐标并用下标区分相同高度。
                if (i > 0 && order[i] < order[i - 1]) sorted = false; // 逆序布局或子项调整时才排序。
            }
            if (!sorted) Arrays.sort(order, 0, count); // 只排序有内容的区间，不依赖适配器或消息次序。
            for (int i = 0; i < members.size(); i++) { // 每条已绑定行只读取一次气泡范围。
                AvatarRail b = members.get(i); // 按挂接关系校验直接子项。
                if (b.closed || b.layer != this || b.item.getParent() != list || !inside(b.row, b.item) || !inside(b.bubble, b.row) || !b.bubble.isShown() || b.item.getHeight() <= 0 || b.bubble.getHeight() <= 0 || !ChatRows.live(b.row, b.bubble)) { // 真实消息换项或装饰过期的中间行也不能充当跨行连接桥。
                    unsettled = true; // 首次测量不完整时不能只能等滚动重算。
                    continue; // 其他行仍按真实位置独立分组。
                }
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

        private static final class Segment { // 每个槽只在本次预检与提交之间暂存引用。
            AvatarRail dest; // 接收可见热区的当前绑定。
            Relay before, next; // 保存试装前的代理和待提交实例，允许按所有权回滚。
            int left, origin, top, bottom; // 分离整张头像原点与分段局部上下界。
        }

        private final ArrayList<Segment> segments = new ArrayList<>(); // 每个列表独立复用分段计划，不缓存头像或业务数据。
        private int used; // 本轮已预检通过的分段数量。
        private boolean staging; // 防止同步回调重入覆盖未完成的计划。

        private boolean plan(AvatarRail source, AvatarRail dest, int from, int until) { // 只预检整段可达性，不能在发现后续缺口前触碰现有热区。
            if (Build.VERSION.SDK_INT < 29 || !(dest.row instanceof ViewGroup host) || !host.isEnabled() || !host.isShown() || !flat(host)) return false; // 不能核实热区时回到原生布局。
            int base = localTop(host); // 行根可能不是列表的直接子项。
            int left = source.homeX - (xy[0] - listX); // 保持真实头像栏位。
            int top = from - base; // 可见分段相对行根的上沿。
            int width = source.avatar.getWidth(); // 沿用实际头像宽度。
            if (left < 0 || top < 0 || (long) left + width > host.getWidth() || until - base > host.getHeight()) return false; // 分段必须完全处于接收行内。
            if (dest.closed || dest.layer != this || dest.item.getParent() != list || !inside(host, dest.item)) return false; // 换父或解绑的行不再承接热区。
            if (host.getTouchDelegate() != dest.relay || (dest.relay != null && !dest.relay.owned())) return false; // 宿主接管或旧来源失效时不能替换现有代理。
            if (!vacant(dest, host, left, top, width, until - from, 10)) return false; // 正文、其他控件和已有代理优先。
            if (used == segments.size()) segments.add(new Segment()); // 仅当分段数量突破历史容量时扩充暂存区。
            Segment part = segments.get(used++); // 每个分段独占一份未公开的计划。
            part.dest = dest; // 记录本次已验证的接收行。
            part.before = dest.relay; // 留下可核对的旧实例，不改变其热区和手势。
            part.left = left; // 完整头像与分段共用横向原点。
            part.origin = source.wanted - base; // 完整头像的纵向原点可能落在上一行。
            part.top = top; // 仅本行可见部分可接收按下。
            part.bottom = until - base; // 保存本段独占的下边界。
            return true; // 尚未调用任何代理写入、取消或触摸操作。
        }

        private void rollback(Segment part) { // 仅撤销本次试装，已有代理的坐标和长按始终未改。
            if (Build.VERSION.SDK_INT < 29 || part.next == null || part.next == part.before) return; // 未试装或复用原代理的段没有写入可撤。
            AvatarRail dest = part.dest; // 只访问预检过的原接收行。
            try { // 个别宿主拒绝恢复时仍要继续撤销其他分段。
                if (dest.row.getTouchDelegate() != part.next) return; // 绝不覆盖安装期间宿主新设的代理。
                Relay old = part.before; // 只允许恢复试装前同一绑定拥有的实例。
                boolean live = old != null && dest.relay == old && dest.layer == this && !dest.closed && dest.item.getParent() == list && inside(dest.row, dest.item) && old.source.layer == this && !old.source.closed && old.source.avatar == old.target && old.source.linked(); // 两端失效或目标换人时只移除试装代理。
                dest.row.setTouchDelegate(live ? old : null); // 不重放按下，不取消仍由原热区处理的长按。
            } catch (RuntimeException | LinkageError ignored) { // 未发布的候选无法通过归属检查，不能接收事件。
                report(2048, "头像：宿主拒绝撤回临时热区，已停止本次转交。"); // 只报告故障类型。
            }
        }

        private boolean install(AvatarRail source, int width, int height, boolean folded) { // 全段试装后按本次来源类型与实测几何复核，再交接旧手势。
            if (Build.VERSION.SDK_INT < 29 || used == 0) return false; // 低版本无法公开核实代理所有权，保持原生交互。
            boolean verified = false; // 所有目标确认前的退出都需要撤销试装。
            try { // 旧代理在整个可失败阶段保持原始几何与手势归属。
                for (int i = 0; i < used; i++) { // 逐行核实预检到安装之间是否发生接管。
                    Segment part = segments.get(i); // 只使用此次分段计划。
                    AvatarRail dest = part.dest; // 拒绝向其他绑定投递。
                    if (dest.closed || dest.layer != this || dest.relay != part.before || dest.row.getTouchDelegate() != part.before) return false; // 占用变化时整次回滚。
                    Relay old = part.before; // 相同目标可延迟更新，不提前取消按下。
                    if (old != null && old.source == source && old.target == source.avatar) { // 原来源和外框都没有变化。
                        part.next = old; // 未通过全部复核前不改原代理的矩形。
                    } else { // 仅切换真实来源或首次建立时试装新代理。
                        part.next = dest.new Relay(source, new Rect(part.left, part.top, part.left + width, part.bottom)); // 独立热区不与旧代理共享可变矩形。
                        dest.row.setTouchDelegate(part.next); // 暂不发布到行绑定，试装代理不能通过事件归属检查。
                    }
                }
                if (source.layer != this || nativeOnly() || !(folded ? source.delivered() : source.hasPhoto())) return false; // 试装之后再次核验交付，任何失效均先回滚，不借旧绑定。
                if (!source.avatar.isEnabled() || source.avatar.getWidth() != width || source.avatar.getHeight() != height) return false; // 禁用、重布局或缩成占位时不发布旧热区。
                for (int i = 0; i < used; i++) { // 所有安装完成后再统一回读，避免后装分段替换先装分段。
                    Segment part = segments.get(i); // 成功条件包括当前行和原生来源两端。
                    AvatarRail dest = part.dest; // 用行实例而非消息数据校验绑定。
                    if (!ChatRows.live(dest.row, dest.bubble)) return false; // 试装中途接收行换绑时整次回滚，不把触摸借给新消息。
                    if (dest.closed || dest.layer != this || dest.item.getParent() != list || !inside(dest.row, dest.item) || !dest.row.isShown() || !dest.row.isEnabled() || dest.relay != part.before || dest.row.getTouchDelegate() != part.next || part.next.target != source.avatar) return false; // 缺少一段也不能发布。
                }
                verified = true; // 到此才允许统一提交，不再需要回滚。
            } catch (RuntimeException | LinkageError ignored) { // 宿主拒绝试装时仍可尝试原有备用位置。
                return false; // 先进入清理分支，避免半套热区遗留。
            } finally { // 回读失败、异常和中途退出共用回退路径。
                if (!verified) for (int i = used - 1; i >= 0; i--) rollback(segments.get(i)); // 按安装逆序撤销本轮新增的代理。
            }
            for (int i = 0; i < used; i++) { // 不调用宿主代码，先统一发布已经核准的分段。
                Segment part = segments.get(i); // 复用时只在最终位置发生变化才需取消。
                Relay link = part.next; // 此代理已通过宿主回读。
                if (link == part.before && link.left == part.left && link.top == part.origin && link.hit.top == part.top && link.hit.bottom == part.bottom && link.hit.width() == width) part.before = null; // 同源同位的备用长按保持原样。
                link.left = part.left; // 更新真实头像横向原点。
                link.top = part.origin; // 下半段触摸仍使用完整头像纵向原点。
                link.hit.set(part.left, part.top, part.left + width, part.bottom); // 一次替换最终有效的局部热区。
                part.dest.relay = link; // 所有试装已确认，发布触摸归属。
                part.dest.keepRelay = true; // 帧尾只清理未选中的旧代理。
            }
            for (int i = 0; i < used; i++) { // 所有分段已发布才允许取消动作触发宿主回调。
                Relay retired = segments.get(i).before; // 只剩失效来源或真正发生位移的旧热区。
                if (retired != null) retired.cancel(); // 不把原有按压投给另一行或另一人。
            }
            for (int i = 0; i < used; i++) { // 取消原手势可能同步导致解绑或改装代理，绘制前最终检查所有分段。
                Segment part = segments.get(i); // 每段必须仍由刚提交的代理独占。
                if (part.dest.relay == part.next && part.next.owned()) continue; // 行、目标实例、代理和真实消息仍一致才保留。
                release(source); // 任一段失效就同步撤回本次全部关联，不留下无图触摸。
                return false; // 不发布已失效的覆盖画面。
            }
            return true; // 完整转交后才允许绘制覆盖头像。
        }

        private boolean forward(AvatarRail source, int start, int end, boolean folded) { // 可见与折叠来源都须覆盖全部可见触控范围。
            if (overlayBlocked || Build.VERSION.SDK_INT < 29 || (folded && !source.delivered()) || (!source.avatar.isClickable() && !source.avatar.isLongClickable())) return false; // 每个落点都须确认折叠来源仍有效，并可转交给原生入口。
            int x = source.homeX, y = source.wanted; // 以列表为统一坐标系。
            int w = source.avatar.getWidth(), h = source.avatar.getHeight(); // 使用本帧真实头像外框尺寸。
            if (x < viewport.left || (long) x + w > viewport.right) return false; // 不在横向滑动露出的操作面板上建立代理。
            int cursor = Math.max(y, viewport.top); // 顶部已滚出的部分不接收点击。
            int bottom = (int) Math.min((long) y + h, viewport.bottom); // 底部刚进入时只转交可见部分。
            if (cursor >= bottom) return false; // 离屏后不保留代理。
            if (staging) return false; // 同步回调不能重入并改写另一轮尚未完成的计划。
            staging = true; // 从只读预检到归还暂存引用均由本次尝试独占。
            try { // 间隙、冲突和安装失败均须释放临时引用，不影响后续备选落点。
                for (int i = start; i <= end && cursor < bottom; i++) { // 第一遍只核对真实接边内的可见分段。
                    AvatarRail dest = at(i); // 只取同一列表本帧登记的行。
                    if (dest == null || dest.itemTop > cursor) return false; // 出现一像素空隙也不能在上行先装半段代理。
                    int until = AvatarBounds.coveredUntil(cursor, bottom, dest.itemTop, dest.itemBottom); // 每段都必须从已确认的终点继续。
                    if (until == cursor) continue; // 跳过已完全位于目标上方的行。
                    if (!plan(source, dest, cursor, until)) return false; // 任一行拒绝即丢弃计划，已生效的备用热区保持不动。
                    cursor = until; // 只按已通过预检的范围推进。
                }
                if (cursor != bottom || !install(source, w, h, folded)) return false; // 缺失分段、交付撤销或实测尺寸变化时整次不提交。
            } finally { // 不跨帧引用来源、旧代理或接收行。
                while (used > 0) { // 复用空槽，不为逐像素滚动分配临时对象。
                    Segment part = segments.get(--used); // 倒序收回本次全部暂存段。
                    part.dest = null; // 不让列表层通过临时计划保活回收行。
                    part.before = part.next = null; // 解除旧代理及候选对原头像的引用。
                }
                staging = false; // 允许备用尝试从空计划开始。
            }
            if (!source.drawing || source.slotDrawing != folded || source.drawX != x || source.drawY != y || source.drawWidth != w || source.drawHeight != h) invalidate(); // 原生与折叠来源交接时，即使位置一致也要更新覆盖层。
            source.slotDrawing = folded; // 只在全程热区通过后发布本帧来源类型，供实际绘制和每次触摸复查。
            source.drawX = x; // 与热区一致的头像栏位置。
            source.drawY = y; // 贴组尾或视口底边。
            source.drawWidth = w; // 绘制前再次核对宽度。
            source.drawHeight = h; // 绘制前再次核对高度。
            source.drawing = true; // 标明本组已有可交互的覆盖图像。
            return true; // 接下来才允许避让原生位置。
        }

        private boolean nearby(AvatarRail source, int start, int end, long nativeGap, boolean folded) { // 精确位置跨越空隙时保留同一来源类型，不允许隐身头像转原生路径。
            if (overlayBlocked || Build.VERSION.SDK_INT < 29) return false; // 无法安全转交时只使用原生路径。
            int wanted = source.wanted; // 保存原锚点，失败不得影响真实头像的原生回退。
            int height = source.avatar.getHeight(); // 按完整头像热区检查可用高度。
            int best = -1; // 尚未找到比原生位置更接近目标的可操作行。
            for (int i = start; i <= end; i++) { // 只查刚核过上下接边的同段行。
                AvatarRail dest = at(i); // 不越过提示行、其他发送者或未知模板。
                long y = AvatarBounds.withinRow(wanted, height, dest.itemTop, dest.itemBottom, viewport.top, viewport.bottom); // 备选落点必须能整张放进一行。
                if (y == AvatarBounds.HIDDEN || y == wanted) continue; // 不重复尝试已拒绝的相同热区。
                long gap = Math.abs(y - wanted); // 以原组尾为基准，不叠加多次裁剪误差。
                if (gap >= nativeGap || gap >= height) continue; // 不将头像移到不相交的远处，原生路径相同或更好时也不接管。
                best = i; // 保存最近的单行承接者。
                source.wanted = (int) y; // 与后续触摸和绘制共用同一坐标。
                nativeGap = gap; // 后续行只有更接近目标才可替换。
            }
            if (best >= 0 && forward(source, best, best, folded)) return true; // 单行备用落点也必须重新核验相同来源及完整热区。
            source.wanted = wanted; // 失败不发布任何备选位置。
            return false; // 调用方统一归还未完成的热区。
        }
        private AvatarRail tailSource(int start, int end, AvatarRail first, int bottom) { // 只处理已经按屏幕相邻和双向接边划定的本段。
            AvatarRail best = null; // 每轮重选，不缓存上帧或被回收的头像。
            for (int i = end; i >= start; i--) { // 优先当前可见的末条，向上回查已挂接的中间条。
                AvatarRail candidate = at(i); // 不向上越过组首、未知模板或另一会话。
                if (best != null && candidate.gesture == null) continue; // 有可靠候选后仅需继续查找仍在进行的同组手势。
                if (!candidate.position.joinTop() || candidate.itemTop >= viewport.bottom || candidate.itemBottom <= viewport.top) continue; // 只允许可见的已上接行接替，不能借用已离开视口的折叠槽。
                if (candidate.avatar == null || candidate.avatar.getVisibility() != INVISIBLE) continue; // 不把不存在、彻底移除或另有原生显示的头像当成折叠候选。
                candidate.restoreOffset(); // 若上一帧仍是可见来源，仅归还自己写入的偏移，不清理仍有效的同一行触摸代理。
                if (!candidate.delivered()) continue; // 每帧都向主线核验本行、本气泡和当前外框，绝不凭旧图推断。
                long y = AvatarBounds.railTop(first.position.joinTop(), first.itemTop, first.bubbleTop, bottom, viewport.top, viewport.bottom, candidate.avatar.getHeight()); // 缺失的上半张头像由列表裁剪，不把热区下推到下一组。
                if (y == AvatarBounds.HIDDEN) continue; // 气泡已无交集时不设隐形入口。
                localTop(candidate.avatar); // 仅刷新当前列表坐标缓冲，不用一像素槽推断头像尺寸。
                candidate.homeX = xy[0] - listX; // 横向位置来自真实外框，不猜测头像栏宽度。
                candidate.wanted = (int) y; // 交给原有跨行热区核验，不能自行扩张点击区域。
                if (candidate.gesture != null) return candidate; // 已开始的同段长按优先于其他刚完成加载的行。
                if (best == null) best = candidate; // 无活动按压时只保留最靠可见组底的已交付外框。
            }
            return best; // 没有当帧归属、真实图层和可见中尾行就不创建替代来源。
        }
        private void place(int start, int end, AvatarRail first, AvatarRail last) { // 当前连续段所有候选共用组首和组尾边界。
            boolean separate = nativeOnly(); // 触摸探索时保留每个原生节点，只移动真实控件。
            AvatarRail source = null; // 不借用已脱离窗口的组首，也不提升宿主隐藏占位框。
            long distance = Long.MAX_VALUE; // 按原生能达到的位置选择离目标最近的候选。
            int bottom = last.position.joinBottom() && last.itemBottom >= viewport.bottom ? Math.max(last.bubbleBottom, viewport.bottom) : last.bubbleBottom; // 组尾尚未挂接时延续吸底，真实组尾使用底图下沿。
            boolean outside = AvatarBounds.pastEdge(first.bubbleTop, bottom, viewport.top, viewport.bottom); // 气泡已离屏并不等于原生行首也刚好被裁走。
            for (int i = start; i <= end; i++) { // 从本帧所有真实候选中选取唯一代表。
                AvatarRail b = at(i); // 没有图片的行仍提供接边和热区。
                b.refresh(); // 允许宿主挂接后才创建的头像进入候选。
                b.ready = false; // 每帧重新确认真实外框和图片。
                if (!b.hasFrame()) continue; // 隐藏、占位和已换父的头像都不能参与移动。
                if (b.loaded && !b.currentSource()) { // 选代表前排除已失去归属的旧图，避免挡住可信尾部来源或让其他行错误避让。
                    unsettled = true; // 仅沿用本轮有限布局补查，不反复请求新加载。
                    continue; // 帧尾回收旧代理和位移，空框的原行预排仍走原路径。
                }
                if (!b.measure()) { // 焦点、按压、动画或原有代理使分支不能安全迁移。
                    unsettled = true; // 进场动画或宿主回写可能只持续数帧，有限复核后仍尊重宿主。
                    separate = true; // 只在当前组保留各自入口，其他组照常随动。
                    continue; // 其他行仍可移动自己独立的头像。
                }
                if (outside && !separate && b.loaded) { // 行留白仍露出时不能在帧尾把原头像闪回行首。
                    b.clearRelay(); // 离屏的一瞬间撤销按压和长按。
                    b.stopDrawing(); // 不再显示上帧的覆盖图。
                    b.leader = b; // 仅停放自己的原生外框，不借其他人或旧绑定。
                    b.placed = true; // 下帧重新进入视口时按当前坐标直接接回。
                    b.shift(true); // 图像和真实触摸区域一同退出，不留透明热点。
                    continue; // 离屏行不能参加当前组的代表选择。
                }
                if (!b.loaded) { // 图片尚未到达时仅预排自身，不能迫使已有真实来源回跳。
                    unsettled = true; // 利用本次绑定的有限补查等待原生图片。
                    if (b.relay != null && b.relay.source == b) b.clearRelay(); // 仅撤销空图自身的失效代理，替其他真实头像承接的手势留待整组决定。
                    b.stopDrawing(); // 空图不得沿用之前的覆盖画面。
                    long own = AvatarBounds.anchor(b.itemTop, b.bubbleTop, b.bubbleBottom, viewport.top, viewport.bottom, b.avatar.getHeight()); // 只在本行气泡范围内预定位。
                    long reach = AvatarBounds.nearest(own, b.low, b.high); // 外框必须留在可操作的原生范围内。
                    if (reach != AvatarBounds.HIDDEN) { // 不能定位时由帧尾恢复宿主原状。
                        b.nearest = (int) reach; // 保存空外框本行位置，不提供跨行来源。
                        b.shift(false); // 放回真实横坐标并只作本行纵向预排。
                        b.placed = true; // 本帧保留此次预定位。
                        b.leader = b; // 候选未就绪，不与其他来源共享身份。
                    }
                    report(512, "头像：原生外框等待图片就绪，不作为跨行来源。"); // 只提示等待状态。
                    continue; // 空框不参与距离比较，也不替代已加载头像。
                }
                long y = AvatarBounds.railTop(first.position.joinTop(), first.itemTop, first.bubbleTop, bottom, viewport.top, viewport.bottom, b.avatar.getHeight()); // 原生和折叠来源共用一个不依赖首条是否仍挂窗的可见组底。
                if (y == AvatarBounds.HIDDEN) continue; // 无障碍、无效区间保留原生位置。
                long near = AvatarBounds.nearest(y, b.low, b.high); // 优先让真实外槽原生承接点击。
                b.wanted = (int) y; // 有效目标已限制在整数区间。
                b.nearest = near == AvatarBounds.HIDDEN ? b.homeY : (int) near; // 过短的行无法原生平移时仍可提供跨行来源。
                b.ready = true; // 已确认为可恢复且有真实内容的候选。
                long gap = near == AvatarBounds.HIDDEN ? Long.MAX_VALUE : Math.abs(near - y); // 优先原生可达的头像，不额外安装触摸代理。
                if (AvatarBounds.prefer(gap, distance, b.gesture != null, source != null && source.gesture != null)) { // 同误差时优先已有手势，避免重复取消静止长按。
                    source = b; // 一段只选择一个代表头像。
                    distance = gap; // 不读取身份或比较图像。
                }
            }
            boolean folded = false, cross = false; // 只有真实来源和完整热区同时提交后才发布覆盖类型。
            if (!outside && !separate && !overlayBlocked && distance != 0 && Build.VERSION.SDK_INT >= 29) { // 原位已经可达、触摸探索和既有原生操作都不抢占。
                boolean inView = source != null && source.itemTop < viewport.bottom && source.itemBottom > viewport.top; // 列表仍挂接的首条可能已完全滚出。
                boolean tailFirst = AvatarBounds.preferTail(inView, source != null && source.gesture != null, distance); // 首条失去可见性即尝试交接，不等实际回收才寻找继任者。
                if (!tailFirst && source != null) cross = forward(source, start, end, false); // 原生来源还可见或正在按压时先延续本次交互。
                AvatarRail next = cross ? null : tailSource(start, end, first, bottom); // 冷启动、首条离屏或原路线不可达时从可见组底反查已交付的来源。
                if (next != null && forward(next, start, end, true)) { // 先按真实锚点试装全部可见分段，不预先撤销原入口。
                    source = next; // 已核验的中尾行同时提供图片和原生触摸目标。
                    folded = cross = true; // 原生组首此后才能避让，不会叠画两份。
                }
                if (!cross && tailFirst && source != null) cross = forward(source, start, end, false); // 新候选不够安全时仍允许当前挂窗的组首接力。
                if (!cross && source != null) cross = nearby(source, start, end, distance, false); // 精确落点有真实间隙时保留更接近目标的单行入口。
                if (!cross && next != null && nearby(next, start, end, distance, true)) { // 折叠来源也必须重新通过完整单行热区校验。
                    source = next; // 只在试装成功后替换本段来源。
                    folded = cross = true; // 备用落点与真实锚点使用相同的绘制约束。
                }
                if (!cross && next != null) report(16384, "头像：本段已核实中尾行图片，但可见热区无法完整转交，未覆盖原生入口。"); // 区分已有图片而热区冲突与未交付。
            }
            if (source == null) { // 没有能安全显示的原生或折叠来源时不能向回收池借图。
                for (int i = start; i <= end; i++) at(i).clearRelay(); // 仅在精确及备用路径均未完成时撤回旧代理。
                if (first.bubbleTop < viewport.bottom && bottom > viewport.top) unsettled = true; // 仅为实际可见的缺图段申请补查。
                if (first.bubbleTop < viewport.bottom && bottom > viewport.top) report(8, "头像：当前段暂无可移动的已加载头像，保留原生控件并等待后续布局。"); // 只报告首次实际未命中。
                return; // 帧尾归还未使用的位移，只允许本次绑定剩余的补查机会。
            }
            if (!cross && (distance == Long.MAX_VALUE || source.nearest >= viewport.bottom || (long) source.nearest + source.avatar.getHeight() <= viewport.top)) separate = true; // 原生代表落在视口外或无法容纳时，不能把组内其他可见入口移走。
            for (int i = start; i <= end; i++) { // 全段核验后才统一提交视觉和触摸位置。
                AvatarRail b = at(i); // 包括仅接收点击的无头像行。
                if (!cross || !b.keepRelay) b.clearRelay(); // 任一热区失败则成组撤销已装部分。
                if (!cross || b != source) b.stopDrawing(); // 保证同段最多一张覆盖图。
                if (folded && b == source) { // 来源也可能接收自己的触摸分段，不能调用会撤销代理的整行重置。
                    b.leader = b; // 只在本轮已验证的连续段中担任代表。
                    b.placed = true; // 即使没有原生平移外槽，帧尾也须保留刚提交的覆盖图和同一行热区。
                    continue; // 不移动、不强显、不改一像素槽的布局。
                }
                if (!b.ready && (separate || b.placed)) continue; // 独立预排的空外框和受保护的原生按压不接受避让。
                b.leader = separate ? b : source; // 记录真实代表，回收时区分来源、热区承接行和普通同组行。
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
            if (folded) report(4096, "头像：已复核当前连续组的原生交付，在可见尾部附近转交头像和触摸。"); // 仅在真实来源和整块热区均提交后提示一次。
            else if (cross) report(1, "头像：已在组尾或可视底附近定位，可见热区已转交原生头像。"); // 常规可见原生头像继续走原来的覆盖路径。
            else if (separate) report(16, "头像：触摸探索、独立交互或空间限制，保留各行原生入口并在行内定位。"); // 说明没有合并的原因。
            else if (distance != 0) report(2, "头像：跨行热区无法完整转交，已采用最接近目标的原生位置。"); // 触摸冲突不再导致全段停用。
            else report(32, "头像：已用原生控件对齐组尾或可视底，保留原生点击与长按。"); // 不将单纯注册监听误报为实际对齐。
        }

        @Override // 每个列表只使用一处预绘制回调处理当前挂接行。
        public boolean onPreDraw() { // 不取消宿主绘制，不用定时器推动滚动。
            if (members.isEmpty() || staging) return true; // 末行已移除或安装代理期间同步重入时，不能复用尚未收回的暂存段。
            boolean complete = false; // 一旦中断不能保留未提交完的位移和代理。
            try { // 特殊宿主布局不能阻断聊天页面。
                boolean wasHolding = holding; // 取消侧滑不一定伴随重新获焦或下一次行绑定。
                holding = exiting(); // 页面结束、失焦转场和同窗侧滑共用同一绘制保护。
                if (wasHolding && !holding) wake(); // 取消退出时立即重新量位并恢复有限补查，不沿用退场时的代理资格。
                if (holding) cancelGestures(); // 冻结与重新布局两条路径都终止原有长按。
                if (!holding || !retainExit()) { // 仅完整安全的退场提交可以直接留用，其他情况按实时成员重新核验。
                    unsettled = true; // 视口暂不可用时也有有限补帧机会。
                    for (int i = 0; i < members.size(); i++) { // 在本帧重新核验所有提交和转交资格。
                        AvatarRail b = members.get(i); // 仅检查当前列表的活绑定。
                        b.placed = b.keepRelay = false; // 不沿用旧帧位置和热区权限。
                    }
                    arrange(); // 统一读取物理行序、气泡边界和视口裁剪。
                }
                complete = true; // 正常早退也要在帧尾撤下未使用的行。
            } catch (RuntimeException | LinkageError error) { // 瞬态异常不能永久关闭整个列表。
                report(4, "头像：当前布局无法核验，已回退原生显示，后续布局将重新检查。"); // 不输出异常或会话数据。
            } finally { // 每轮释放临时索引和失效位置。
                index.clear(); // 不跨帧保留已离屏的子项。
                committed = false; // 空列表、异常和无有效提交的早退都不能产生新的退场快照。
                for (int i = 0; i < members.size(); i++) { // 只撤销本帧没有通过核验的绑定。
                    AvatarRail b = members.get(i); // 不触碰宿主其他控件。
                    if (!complete || !b.placed) b.reset(); // 重排、隐藏或归属变化时立即归还原生状态。
                    else committed = true; // 至少一行已安全提交才允许下一帧保留位置。
                }
                if (!complete) holding = anchored = false; // 异常回退后必须重新建立常态视口，不冻结下一次交互。
                if (complete && committed && !holding && neutral && list.hasWindowFocus()) { // 只在本帧有有效位置且外层已静止时记录同窗退场参照。
                    anchored = true; // 进场动效中不能以临时横坐标冒充正常位置。
                    restX = listX; // 相对窗口比较横移，不将列表内容的纵向滚动识别为页面退出。
                }
                if (holding || (pass > 0 && complete && !unsettled)) cancelRetry(); // 退场或补查后已稳定就停止自发刷新。
                else if (!complete || unsettled) schedule(); // 早退或异步未完成只消耗当前绑定的剩余预算。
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
