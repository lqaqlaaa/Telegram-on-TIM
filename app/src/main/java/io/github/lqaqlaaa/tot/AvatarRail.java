package io.github.lqaqlaaa.tot; // 只在模块内部接收本次绑定的视图和原生接边。

import android.graphics.Canvas; // 在列表坐标系里直接画原头像，不生成缓存图片。
import android.graphics.Rect; // 复用可见区和相对于行根的点击范围。
import android.os.Build; // 只在能公开核对原触摸代理的平台转交点击。
import android.os.Looper; // 将绑定和共享索引限制在主线程。
import android.view.MotionEvent; // 只在转交时复制触摸事件，避免改变宿主继续分发的坐标。
import android.view.TouchDelegate; // 仅在完整空闲的头像热区内转交给原控件。
import android.view.View; // 用公开视图接口取得位置、可见性和挂接状态。
import android.view.ViewGroup; // 沿父层级定位列表并枚举其直接子行。
import android.view.ViewParent; // 核实控件仍属于本次行根，不遍历消息对象。
import android.view.ViewTreeObserver; // 在滚动和布局完成后的绘制前统一计算。
import android.view.accessibility.AccessibilityManager; // 无障碍服务运行时保留完整原生控件与焦点路径。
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
    private final View avatar; // 允许中间行和末行没有照片控件。
    private final BubblePosition position; // 只使用本次绑定传入的上下接边。
    private View item; // 行根外可能还有包装层，索引以列表直接子项为准。
    private Layer layer; // 离屏立即断开对列表层的引用。
    private int bubbleTop, bubbleBottom; // 保存本帧可用气泡区域，不缓存离屏头像。
    private int drawX, drawY, drawWidth, drawHeight; // 仅供已通过触摸转交核验的完整头像使用。
    private boolean closed, placed, shifted; // 区分永久解绑、本帧已接管和本模块主动移动。
    private float writtenY; // 只撤回自己从零写入且未被宿主接管的纵向平移。
    private Relay tap; // 仅在跨行显示期间保留本次安装的系统代理。
    private Rect hit; // 缓存当前接收行内的完整头像热区。
    private AvatarRail receiver; // 仅连接同列表仍挂接的接收行，任一方离屏即断开。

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
        if (row.isAttachedToWindow()) binding.onViewAttachedToWindow(row); // 已挂接的复用行不等待下一次进屏。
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
        reset(); // 先撤回自己安装的代理及纵向位移。
        layer.removeBinding(this); // 若本行是热区接收方，同步归还对应来源。
        layer = null; // 防止回收池中的行保活列表。
        item = null; // 不跨重新挂接保留旧包装容器。
    }

    private boolean hasPhoto() { // 选源、点击和绘制共用同一份实时可见性校验。
        if (closed || layer == null || avatar == null || !avatar.isAttachedToWindow() || !avatar.isShown()) return false; // 排除离屏、宿主隐藏和祖先隐藏的头像。
        if (avatar.getWidth() <= 0 || avatar.getHeight() <= 0 || !inside(avatar, row) || !inside(row, item) || item.getParent() != layer.list) return false; // 不采纳未布局或已经换父的控件。
        if (inside(bubble, avatar) || inside(avatar, bubble)) return false; // 禁止把正文或正文内的装饰当作行头像搬移。
        for (View v = avatar; v != layer.list; ) { // 逐层排除透明壳和改变坐标系的动画，直接绘制无法继承这些效果。
            if (v.getVisibility() != View.VISIBLE || v.getAlpha() != 1f || v.getAnimation() != null) return false; // 尺寸尚存不代表宿主允许展示。
            if (v.getScaleX() != 1f || v.getScaleY() != 1f || v.getRotation() != 0f || v.getRotationX() != 0f || v.getRotationY() != 0f) return false; // 只在像素可直接相加的父链调整位置。
            if (!(v.getParent() instanceof View parent)) return false; // 归属中途失效时停止，不借用旧坐标。
            v = parent; // 继续核对原行与列表之间的包装层。
        }
        return true; // 可见性完全由宿主控制，本模块从不提升隐藏控件。
    }

    private boolean movable() { // 不能连同点击入口一起移动时，整段保持宿主布局。
        if (!avatar.isEnabled() || avatar.hasFocus() || avatar.getTranslationY() != (shifted ? writtenY : 0f)) return false; // 避开禁用状态、键盘焦点及外部动画。
        if (avatar.isPressed() && (tap == null || !tap.tracking)) return false; // 不把原位正在进行的按压改成交给另一行。
        for (ViewParent p = avatar.getParent(); p != layer.list; p = p.getParent()) { // 核对头像祖先是否承担独立交互。
            if (!(p instanceof View parent) || !parent.isEnabled()) return false; // 不绕过禁用的父容器。
            if (parent != row && parent != item && (parent.isClickable() || parent.isLongClickable())) return false; // 原外框可操作时不能只平移内部照片。
            if (Build.VERSION.SDK_INT >= 29 && parent.getTouchDelegate() != null) return false; // 不留下仍指向旧头像位置的宿主热区。
        }
        return true; // 原生控件可独立移动，点击仍由宿主处理。
    }

    private void moveTo(int y) { // 原生平移与跨行转交共用实际位置，旧位置不遗留透明点击区。
        float current = avatar.getTranslationY(); // 保留本模块此前设置的实际偏移。
        writtenY = current + (y - layer.localTop(avatar)); // 只补足与本帧目标位置的差值。
        if (current != writtenY) avatar.setTranslationY(writtenY); // 无变化时不触发新帧。
        shifted = writtenY != 0f; // 只有从原位移开才需要回退。
    }

    private boolean moveWithinRow(int y) { // 能直接移动真实控件时不安装触摸代理。
        for (ViewParent p = avatar.getParent(); p != layer.list; p = p.getParent()) { // 头像必须能完整放入每一层原父容器。
            if (!(p instanceof View parent)) return false; // 父链不完整时不能推断可操作范围。
            int top = layer.localTop(parent); // 把祖先可用区域统一到列表坐标。
            boolean padded = parent instanceof ViewGroup group && group.getClipToPadding(); // 仅在父层裁剪时扣除内边距。
            if (y < top + (padded ? parent.getPaddingTop() : 0) || (long) y + avatar.getHeight() > (long) top + parent.getHeight() - (padded ? parent.getPaddingBottom() : 0)) return false; // 不让点击区域越过祖先边界。
        }
        clearPicture(); // 从跨行退回原行时先撤下旧代理和绘制。
        moveTo(y); // 真实控件继续接收原生点击与长按。
        return true; // 原行路径不再重复绘制。
    }

    private boolean linked() { // 每次绘制和转交前复核来源与目标，禁止复用上帧许可。
        if (Build.VERSION.SDK_INT < 29 || tap == null || receiver == null || layer == null || receiver.layer != layer || receiver.closed) return false; // 任一端离屏或被重绑都立即失效。
        if (layer.nativeOnly() || !hasPhoto() || !avatar.isEnabled() || !avatar.isClickable() || avatar.getTranslationY() != writtenY) return false; // 不绕过无障碍或宿主刚设置的隐藏状态。
        if (!receiver.row.isShown() || !receiver.row.isEnabled() || receiver.row.getTouchDelegate() != tap) return false; // 宿主接管代理后不得继续展示替代头像。
        return avatar.getWidth() == drawWidth && avatar.getHeight() == drawHeight; // 重新测量后等待完整位置核验。
    }

    private final class Relay extends TouchDelegate { // 仅把确认安全的热区转交给原头像，不模拟业务点击。
        boolean tracking; // 只取消确实由当前代理发起的未完成手势。

        Relay(Rect bounds) { // 每次热区变化都让系统按新边界计算触摸容差。
            super(bounds, AvatarRail.this.avatar); // 直接分发到可点击的原头像而非猜测可点击外壳。
        }

        @Override // 允许原控件自行处理点击、长按和取消。
        public boolean onTouchEvent(MotionEvent event) { // 触摸到来时再次检查代理所有权与可见性。
            if (tap != this || !linked()) return false; // 旧手势不能投递到复用后的头像。
            int action = event.getActionMasked(); // 只区分手势生命周期，不保存触摸内容。
            if (action == MotionEvent.ACTION_DOWN) tracking = hit.contains((int) event.getX(), (int) event.getY()); // 热区外的按下继续走原行逻辑。
            if (!tracking) return false; // 不接管从其他控件开始的手势。
            MotionEvent copy = MotionEvent.obtain(event); // 系统代理会改写坐标，不能污染原始事件。
            try { // 即使宿主拒绝事件也要归还副本。
                boolean handled = super.onTouchEvent(copy); // 由系统完成热区映射和原生事件分发。
                if (!handled || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) tracking = false; // 结束后清理不得干预后续原生按压。
                return handled; // 不吞掉原头像未处理的事件。
            } finally { // 事件副本只在同步调用期间有效。
                copy.recycle(); // 不跨帧持有事件对象。
            }
        }
    }

    private void clearPicture() { // 撤销转交、绘制及跨行引用，不清除其他模块的代理。
        if (tap == null) return; // 原生路径没有跨行副作用。
        Relay old = tap; // 保存本次实际安装的代理用于身份比较。
        View host = receiver.row; // 仅在清理期间引用原接收控件。
        tap = null; // 先使可能重入的绘制与转交立即失效。
        receiver = null; // 不让复用池中的来源保留另一行。
        hit = null; // 下次核准热区时重新计算。
        if (Build.VERSION.SDK_INT >= 29 && host.getTouchDelegate() == old) host.setTouchDelegate(null); // 不覆盖宿主后装的代理。
        if (old.tracking) { // 滚动、解绑或位置失效时取消尚未完成的代理按压。
            avatar.cancelLongPress(); // 防止旧行延迟触发长按。
            avatar.setPressed(false); // 清除由本次转交产生的按压反馈。
        }
        layer.invalidate(); // 撤下已失效的覆盖图像，包括尺寸未变的隐藏行。
    }

    private void reset() { // 失去来源、交互条件或布局证据时归还原控件。
        clearPicture(); // 先使旧位置无法继续转交，再还原视觉位置。
        if (shifted && avatar.getTranslationY() == writtenY) avatar.setTranslationY(0f); // 不覆盖宿主随后设置的平移。
        shifted = false; // 不再主张任何可见性或位移所有权。
    }


    private static final class Layer extends View implements ViewTreeObserver.OnPreDrawListener, AccessibilityManager.AccessibilityStateChangeListener { // 每个列表只注册一组监听。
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
        boolean failed; // 宿主拒绝绘制时退回原界面，不在每帧重复失败。

        Layer(ViewGroup list) { // 图层不接管触摸，也不参与列表的子行测量。
            super(list.getContext()); // 与当前列表使用同一个窗口上下文。
            this.list = list; // 不从全局查找聊天页面。
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // 不把重复绘制暴露为另一个可操作头像。
            observer = list.getViewTreeObserver(); // 监听实际挂接窗口而非独立的模块视图树。
            list.getOverlay().add(this); // 不重新挂载原头像，不改变宿主行布局。
            access = list.getContext().getSystemService(AccessibilityManager.class); // 用当前窗口服务识别无障碍状态，缺失时保守回退。
            if (access != null) access.addAccessibilityStateChangeListener(this); // 无障碍启用时即使列表静止也撤回跨行代理。
            observer.addOnPreDrawListener(this); // 一次处理滚动、布局、动画和可视区变化。
        }

        void removeBinding(AvatarRail old) { // 撤销本列表对离屏行的强引用。
            members.remove(old); // 本次离屏行不再参与排序和绘制。
            for (int i = 0; i < members.size(); i++) { // 接收热区所在行离屏时来源可能仍然挂接。
                AvatarRail b = members.get(i); // 仅检查同一列表中的活动绑定。
                if (b.receiver == old) b.reset(); // 立即撤下指向旧行的热区和原头像位移。
            }
            invalidate(); // 删除代表行时也清除残余画面。
            if (!members.isEmpty()) return; // 同列表仍有绑定时继续共享观察器。
            if (access != null) access.removeAccessibilityStateChangeListener(this); // 末行离开时断开系统服务对图层的引用。
            if (observer.isAlive()) observer.removeOnPreDrawListener(this); // 不在已销毁的视图树上操作。
            list.getOverlay().remove(this); // 只取下自己的图层，不清空其他装饰。
            LAYERS.remove(list); // 最后一行解绑后不保留空注册。
        }

        boolean nativeOnly() { // 未知状态也不能擅自移走原无障碍节点。
            return access == null || access.isEnabled(); // 不仅针对触摸探索，也保护其他无障碍服务。
        }

        @Override // 系统状态切换时不等待下一次列表滚动。
        public void onAccessibilityStateChanged(boolean enabled) { // 主线程同步撤销旧位移和转交。
            if (enabled) for (int i = 0; i < members.size(); i++) members.get(i).reset(); // 恢复原头像所在位置及其原生焦点边界。
            invalidate(); // 关闭服务后也需按最新布局重新核验。
        }

        int localTop(View child) { // 同时刷新共用缓冲中的窗口横坐标。
            child.getLocationInWindow(xy); // 包括包装层的滚动和临时平移。
            return xy[1] - listY; // 以列表上边缘作为统一零点。
        }

        private AvatarRail at(int sortedIndex) { // 从排序后的下标常数时间定位本帧登记项。
            return index.get(list.getChildAt((int) order[sortedIndex])); // 未登记的发送行、提示行或其他行都返回空。
        }

        private void arrange() { // 先建立完整屏幕行序，再沿相邻的双向接边划分连续段。
            if (nativeOnly() || !list.isShown() || !list.getLocalVisibleRect(visible)) return; // 无障碍启用或页面不可见时由帧尾恢复全部原生行为。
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
            long previousBottom = Long.MIN_VALUE; // 首行没有上方重叠约束。
            for (int i = 0; i < count; i++) { // 排除换位动画下两个实体同时占据同一屏幕位置的歧义。
                int top = (int) (order[i] >> 32); // 还原屏幕从上到下的实际坐标。
                int height = list.getChildAt((int) order[i]).getHeight(); // 包括未登记行的占用空间。
                if (height > 0 && top < previousBottom) return; // 行重叠期间整帧沿用宿主显示，避免串组。
                if (height > 0) previousBottom = (long) top + height; // 零高子项仍留在排序中断开邻接。
            }
            for (int i = 0; i < members.size(); i++) { // 每条已绑定行只读取一次气泡范围。
                AvatarRail b = members.get(i); // 按挂接关系校验直接子项。
                if (b.item.getParent() != list || !inside(b.row, b.item) || !inside(b.bubble, b.row) || !b.bubble.isShown() || b.item.getHeight() <= 0 || b.bubble.getHeight() <= 0) continue; // 临时移除或布局未完成的行不作为连接桥。
                b.bubbleTop = localTop(b.bubble); // 不从文字内容推算头像起点。
                b.bubbleBottom = b.bubbleTop + b.bubble.getHeight(); // 使用气泡真实下边缘，不包括整行的其他控件。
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
                        if (next == null || !next.position.joinTop()) break; // 下项还须明确上接，否则立即断组。
                        last = next; // 扩展至已确认的相邻项。
                        end++; // 不重复检查前面的行。
                    }
                    place(start, end, first, last); // 每个确认段最多绘制一张原头像。
                }
                start = end + 1; // 空项也占位，下一项必须另起一段。
            }
        }

        private boolean vacant(ViewGroup parent, int left, int top, int w, int h, int depth) { // 只沿目标热区内的空包装层检查，不查业务内容。
            if (depth == 0 || Build.VERSION.SDK_INT < 29) return false; // 无法确认触摸代理或层次时拒绝转交。
            left += parent.getScrollX(); // 将横坐标换到父层内容坐标系。
            top += parent.getScrollY(); // 同步补偿父容器内部滚动。
            for (int i = 0; i < parent.getChildCount(); i++) { // 不允许覆盖选择框、正文或其他已占用的控件。
                View child = parent.getChildAt(i); // 只核对几何和公开交互属性。
                if (child.getVisibility() != View.VISIBLE) continue; // 被宿主隐藏的占位不参与触摸。
                child.getHitRect(slot); // 使用父容器坐标下实际变换后的命中范围。
                if (!slot.intersects(left, top, left + w, top + h)) continue; // 热区外控件无需下探。
                if (!(child instanceof ViewGroup shell) || child.isClickable() || child.isLongClickable() || child.isFocusable() || child.getTouchDelegate() != null) return false; // 可交互子项和叶节点优先占用该位置。
                if (!child.getMatrix().isIdentity() || child.getBackground() != null || child.getForeground() != null) return false; // 不在变换容器或可见装饰上绘制。
                if (!vacant(shell, left - child.getLeft(), top - child.getTop(), w, h, depth - 1)) return false; // 仅空白包装允许继续向内核验。
            }
            return true; // 当前完整矩形没有已知原生内容或操作入口。
        }

        private boolean forward(AvatarRail source, AvatarRail dest, int x, int y, int w, int h) { // 先确认接收行，再允许原头像离开原位。
            if (Build.VERSION.SDK_INT < 29 || !(dest.row instanceof ViewGroup host) || !host.isEnabled() || !host.isShown()) return false; // 不在无法核实热区的系统或隐藏行上装代理。
            if (host.isClickable() || host.isLongClickable() || host.getAlpha() != 1f || !host.getMatrix().isIdentity()) return false; // 不与整行操作或过渡动画争用触摸。
            int top = y - localTop(host); // 计算落点相对接收行的纵坐标。
            int left = x - (xy[0] - listX); // 使用同次窗口定位返回的行根横坐标。
            if (left < 0 || top < 0 || (long) left + w > host.getWidth() || (long) top + h > host.getHeight()) return false; // 热区跨越两行时不能安全转交。
            TouchDelegate current = host.getTouchDelegate(); // 只允许复用本次安装的代理。
            if (current != null && current != source.tap) return false; // 宿主已有代理时必须保留原状。
            if (!vacant(host, left, top, w, h, 8)) return false; // 完整热区必须避开已有原生交互和图形。
            boolean reuse = current != null && source.receiver == dest && source.hit.left == left && source.hit.top == top && source.hit.width() == w && source.hit.height() == h; // 热区稳定时复用正在分发的手势。
            if (!reuse) { // 热区移动时先结束旧手势，不能把长按带到新行。
                source.clearPicture(); // 只移除当前来源此前安装的代理。
                if (host.getTouchDelegate() != null) return false; // 清理期间宿主可能重新接管。
                source.receiver = dest; // 记录接收方以便任一行离开时撤销。
                source.hit = new Rect(left, top, left + w, top + h); // 创建不超过原头像尺寸的热区。
                source.tap = source.new Relay(source.hit); // 只向真实、可点击的头像转交。
                host.setTouchDelegate(source.tap); // 不替换宿主点击或长按监听。
                if (host.getTouchDelegate() != source.tap) return false; // 回读不符时帧尾回滚，绝不移动原控件。
            }
            if (!reuse || source.drawX != x || source.drawY != y) invalidate(); // 仅在热区或位置改变时刷新覆盖层。
            source.drawX = x; // 保存本次实际头像栏的横坐标。
            source.drawY = y; // 使用与转交热区相同的纵坐标。
            source.drawWidth = w; // 记录绘制时必须再次验证的宽度。
            source.drawHeight = h; // 记录绘制时必须再次验证的高度。
            return true; // 至此才可移动真实控件并绘制跨行头像。
        }

        private void place(int start, int end, AvatarRail first, AvatarRail last) { // 仅移动唯一可见的原生头像，不借用离屏控件。
            AvatarRail source = null; // 无可信来源时整段不接管。
            int origin = start; // 只允许向来源之后的同组行转交。
            for (int i = start; i <= end; i++) { // 只枚举已核实连续接边的行。
                AvatarRail b = at(i); // 每行只检查绑定端交付的原头像。
                if (!b.hasPhoto()) continue; // 永不借用宿主隐藏、透明或已离屏的头像。
                if (source != null) return; // 多个原生入口不能擅自合并或隐藏。
                source = b; // 记录唯一仍然可见的可信来源。
                origin = i; // 用来源所在行限制跨行方向。
            }
            if (source == null || !source.movable()) return; // 不猜测隐藏内容或挪走不可独立移动的原生入口。
            int w = source.avatar.getWidth(); // 热区与实际照片同宽。
            int h = source.avatar.getHeight(); // 原生路径和跨行路径均要求完整高度。
            long top = AvatarBounds.top(first.bubbleTop, last.bubbleBottom, viewport.top, viewport.bottom, h); // 沿用组尾与视口底部较小值实现吸底。
            if (top == AvatarBounds.HIDDEN || top < viewport.top || top + h > Math.min(last.bubbleBottom, viewport.bottom)) return; // 不为被裁断的头像伪造完整点击区域。
            int y = (int) top; // 纯几何判定已经排除隐藏哨兵和上界溢出。
            if (source.moveWithinRow(y)) { // 首选保留原生绘制、点击、长按和焦点。
                source.placed = true; // 帧尾保留本次安全的原生平移。
                return; // 同帧不能再提交覆盖图像。
            }
            source.avatar.getLocationInWindow(xy); // 只从当前仍然挂接的来源读取横坐标。
            int x = xy[0] - listX; // 将原头像栏换算为列表局部位置。
            if (source.avatar.isClickable() && list.getClipChildren() && y >= (long) localTop(source.item) + source.item.getHeight() && x >= viewport.left && (long) x + w <= viewport.right) { // 真实头像必须完全移出被列表裁剪的原子项，防止原位仍可点击或重复绘制。
                for (int i = origin + 1; i <= end; i++) { // 吸底时选择真正包含热区的可见行，不假设一定是段末。
                    if (!forward(source, at(i), x, y, w, h)) continue; // 未建立安全转交之前不改原头像。
                    source.moveTo(y); // 把真实控件移到热区同一高度，保持原生可见属性不变。
                    source.placed = true; // 仅成功路径保留本帧代理及跨行绘制。
                    report(1, "头像：已启用跨行吸底和原生触摸转交。"); // 只说明首次实际走通的路径。
                    return; // 每个确认段至多绘制一张头像。
                }
            }
            report(2, "头像：跨行热区不安全，保留原生位置和交互。"); // 帧尾撤销前帧的跨行状态，不输出行数据。
        }

        @Override // 所有滚动和布局变化统一在绘制前处理，不安装逐行滚动监听。
        public boolean onPreDraw() { // 任何回退都允许宿主继续绘制。
            for (int i = 0; i < members.size(); i++) members.get(i).placed = false; // 本帧必须重新确认所有原接边。
            try { // 不让特殊宿主布局的异常阻断整页显示。
                if (!failed) arrange(); // 没有变化时复用缓存，避免主动驱动连续刷新。
            } catch (RuntimeException | LinkageError error) { // 公开视图接口异常时停止本层适配。
                failed = true; // 下面统一撤销已应用的视觉改动。
                report(4, "头像：布局适配异常，退回原生显示。"); // 不输出异常消息或宿主对象。
            } finally { // 所有提前返回也要清除未参与本帧的旧状态。
                index.clear(); // 不让索引在帧间强持有已离屏的子项。
                for (int i = 0; i < members.size(); i++) { // 最后线性检查失效项，不扫描其他组。
                    AvatarRail b = members.get(i); // 只还原未成功布局的行。
                    if (failed || !b.placed) b.reset(); // 行序模糊或控件消失时立即交还原显示。
                }
            }
            return true; // 不取消宿主绘制，也不额外安排下一帧。
        }

        @Override // 仅在列表层需要刷新时绘制，原头像仍在其宿主行中。
        protected void onDraw(Canvas canvas) { // 不获取位图、图片地址或任何会话数据。
            if (failed) return; // 失败后等待预绘制阶段恢复宿主状态。
            for (int i = 0; i < members.size(); i++) { // 仅绘制由有效热区支持的跨行来源。
                AvatarRail source = members.get(i); // 本帧只能使用仍在本列表挂接的控件。
                if (source.tap == null) continue; // 原生平移路径由宿主绘制，不再叠加头像。
                int save = canvas.save(); // 各组的裁剪和平移互不污染。
                try { // 绘制前再次检查可见性与触摸代理所有权。
                    if (!source.linked()) { // 预绘制后宿主仍可能切换可见性或重新绑定。
                        source.reset(); // 同步撤回失效热区，不能只跳过图像留下隐形点击。
                        continue; // 不读取或绘制失效控件。
                    }
                    if (!canvas.clipRect(viewport)) continue; // 不跨越可见窗口边界。
                    canvas.translate(source.drawX, source.drawY); // 按已核准的热区位置绘制。
                    canvas.clipRect(0, 0, source.drawWidth, source.drawHeight); // 限制绘制范围，不覆盖相邻原生内容。
                    source.avatar.draw(canvas); // 原头像保持宿主可见属性，不复制任何图像数据。
                } catch (RuntimeException | LinkageError error) { // 宿主若不支持脱离原父层绘制则回退。
                    failed = true; // 禁止反复重试不兼容的原控件。
                    report(4, "头像：覆盖绘制异常，退回原生显示。"); // 同类异常只提示一次，不记录宿主内容。
                    invalidate(); // 安排下一次预绘制恢复原可见性和代理。
                    return; // 本次不再尝试其他组。
                } finally { // 早退或异常均不能破坏列表的画布栈。
                    canvas.restoreToCount(save); // 恢复进入本头像前的坐标和裁剪范围。
                }
            }
        }
    }
}
