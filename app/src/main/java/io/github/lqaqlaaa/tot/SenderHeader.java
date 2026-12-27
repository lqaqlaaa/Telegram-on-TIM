package io.github.lqaqlaaa.tot; // 只在气泡适配包内提供接收行的昵称布局。

import android.graphics.Rect; // 合并可见昵称、徽标和原生可点击外壳的窗口范围。
import android.os.Looper; // 拒绝从后台线程修改正在复用的列表行。
import android.text.Layout; // 只读取已排版的行框，判断增宽后的正文是否完整可见。
import android.view.View; // 平移原控件，让触摸命中与实际显示一起移动。
import android.view.ViewGroup; // 只在同一父布局的两个独立分支间回收旧行高。
import android.view.ViewTreeObserver; // 等宿主测量结束再核对两个分支的相对位置。
import android.widget.FrameLayout; // 验证接收模板中承载头像或昵称的独立槽位。
import android.widget.LinearLayout; // 只接受主昵称文字所在的原生横向容器。
import android.widget.TextView; // 核对昵称类型并复用标准正文的布局，不访问字符。
import java.lang.ref.WeakReference; // 外部清理句柄不能经绑定对象保活聊天窗口。

final class SenderHeader implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener { // 每次绑定独享一份可撤销的几何状态。
    private static final int NICK_SLOT = 0x7f092b38; // TIM 4.1.0 在此接收槽位控制整组昵称的可见性。
    private static boolean reportedSuccess, reportedFallback; // 主线程分别去重首次真实对齐和首次布局回退。
    private final View target; // 实际承担文字或引用背景的控件。
    private final LinearLayout nick; // 仅持有已验证且包含主昵称的原生横排，不替换子控件。
    private final View label; // 用于复查宿主是否仍在显示原生昵称。
    private final int[] bubble = new int[2]; // 保存气泡在窗口内的当前像素位置。
    private final int[] point = new int[2]; // 复用同一数组测量昵称、外壳及父布局。
    private ViewTreeObserver observer; // 只在等待下一次绘制核对期间持有观察器。
    private final Rect header = new Rect(); // 空白包装不计入留位，原生可点击范围必须完整容纳。
    private View strip; // 平移完整独立分支，避免子控件移出原父级的触摸范围。
    private View body; // 与昵称分支并列的气泡分支，负责收回原行占高。
    private ViewGroup.MarginLayoutParams margins; // 非空表明已保存布局快照，可以执行逆操作。
    private int oldMargin, newMargin; // 区分原始上外距和本次申请的上外距。
    private int oldTop, newTop; // 只持有顶部内距，不缓存可能被时钟改写的其他三边。
    private int oldMin, newMin; // 仅在短消息需要容纳较宽昵称时提高最小宽度。
    private int contentHeight; // 保留原先可用的正文高度，用于识别拒绝增高的布局。
    private int gap; // 昵称与正文间预留的像素间隔。
    private int headerTop; // 昵称起点沿用原正文顶边并避开圆角。
    private float x, y; // 记录本次设置的物理平移量，外部修改后不强行复位。
    private float oldZ, z; // 只在需要时把昵称提到同级不透明背景之上。
    private boolean closed; // 拦截重绑后的旧绘制回调和重复清理。

    private static boolean visible(View child, View root) { // 预绑定尚未入窗，只沿本行实际父链检查可见性。
        while (child != null && child.getVisibility() == View.VISIBLE && child.getAlpha() > 0f) { // 任一祖先隐藏或全透明都不能借用其后代。
            if (child == root) return true; // 连同指定根节点自身也已通过检查。
            child = child.getParent() instanceof View parent ? parent : null; // 父链断开时禁止用其他行补齐。
        }
        return false; // 不依赖窗口挂接状态或上轮测量尺寸。
    }

    private static FrameLayout slot(View root, int id) { // 只在当前绑定的行根下查询已存在的模板槽位。
        if (root == null) return null; // 缺少行根时绝不向窗口扩大搜索。
        View found = root.findViewById(id); // 只查询宿主已有视图，不调用会触发懒创建的组件访问器。
        return found instanceof FrameLayout frame && frame != root && visible(frame, root) ? frame : null; // 排除错型、隐藏或不属于本行的槽位。
    }

    private static View direct(ViewGroup parent, int id, String type) { // 限定直接子项，避免误选引用卡或徽标中的同名控件。
        View found = null; // 同一层存在重复标识时不猜测归属。
        for (int i = 0; i < parent.getChildCount(); i++) { // 只遍历已确认的专用容器。
            View child = parent.getChildAt(i); // 不访问文字、图片、标签数据或业务对象。
            if (child.getId() != id) continue; // 其他装饰保持原生状态。
            if (found != null || child.getParent() != parent || !type.equals(child.getClass().getName())) return null; // 完整类名和直接父级必须同时匹配。
            found = child; // 暂存唯一候选，继续排除重复标识。
        }
        return found; // 缺少控件时返回空，不生成占位对象。
    }

    private static View label(LinearLayout line) { // 定位时和预绘制时均检查主昵称及控制它的外层槽位。
        if (!(line.getParent() instanceof FrameLayout frame) || frame.getId() != NICK_SLOT) return null; // 横排被移走后旧绑定立即失效。
        View name = direct(line, 0x7f0902d3, "com.tencent.mobileqq.qqui.widget.AIONickTextView"); // 只认主昵称块创建的文字控件。
        return name instanceof TextView && visible(name, frame) ? name : null; // 宿主隐藏槽位时不能沿用仍为可见的旧标签。
    }

    static View nickname(View root) { // 返回本行可见昵称所在的横排，保留并排徽标和原生触控。
        FrameLayout frame = slot(root, NICK_SLOT); // 先核实昵称槽位属于当前行且其祖先可见。
        if (frame == null) return null; // 私聊或连续组中没有可见昵称时不强造头部。
        LinearLayout found = null; // 只接受一个有效的主昵称横排。
        for (int i = 0; i < frame.getChildCount(); i++) { // 不跨过模板槽位搜索整行文字。
            if (!(frame.getChildAt(i) instanceof LinearLayout line) || line.getParent() != frame || label(line) == null) continue; // 确认横排、标签和槽位形成直接父子链。
            if (found != null) return null; // 多个可见主昵称不能安全确定移动目标。
            found = line; // 返回原容器而非摘出文字控件。
        }
        return found; // 没有原生可见标签时保留宿主布局。
    }

    static View avatar(View root) { // 仅返回本行持有原生点击和长按监听的头像外框。
        FrameLayout frame = slot(root, 0x7f0929a8); // 限定接收模板的头像槽位。
        if (frame == null) return null; // 槽位不可用时只允许调用方登记行边界。
        View shell = direct(frame, 0x7f090238, "com.tencent.mobileqq.aio.widget.AvatarContainer"); // 不把外层占位框当作头像。
        if (!(shell instanceof ViewGroup group)) return null; // 外框缺失或不是容器时不能验证内部图片。
        View photo = direct(group, 0x7f09023a, "com.tencent.mobileqq.aio.widget.CommonImageView"); // 只验证图片控件身份，不获取图像。
        return visible(photo, frame) ? shell : null; // 图片或外框隐藏时即使仍有旧尺寸也不交给头像栏绘制。
    }

    static Runnable attach(View target, View nick, BubblePosition position, boolean night, boolean media) { // 由调用方限定普通群接收行；日夜均沿用宿主昵称配色。
        if (media || position == null || position.joinTop()) return () -> {}; // 媒体保留独立头部，组中和组末不添加内嵌头部。
        if (target == null || !(nick instanceof LinearLayout line) || target == nick || Looper.myLooper() != Looper.getMainLooper()) return () -> {}; // 仅在主线程接管独立的原生横排。
        View label = label(line); // 绑定前复核定位后可能被宿主隐藏或替换的标签。
        if (label == null || label == target) return () -> {}; // 不把普通文字、群头衔或其他行的内容当作昵称。
        SenderHeader binding = new SenderHeader(target, line, label); // 每条接收消息独立保存自己的布局状态。
        target.addOnAttachStateChangeListener(binding); // 未上屏的控件等真正接入窗口后再观察布局。
        binding.observe(); // 已在窗口内的重绑也要等本轮布局结束，不能套用旧行尺寸。
        WeakReference<SenderHeader> ref = new WeakReference<>(binding); // 生命周期由视图决定，外部索引只需要弱句柄。
        return () -> { // 主绑定在宿主填写下一条消息之前调用。
            SenderHeader live = ref.get(); // 仅在清理期间临时取得仍然存活的对象。
            if (live != null) live.restore(); // 行已回收或已撤销时无需再次改布局。
        };
    }

    private SenderHeader(View target, LinearLayout nick, View label) { // 构造时不读取上一轮的几何数据。
        this.target = target; // 保存实际需要让出顶部空间的气泡。
        this.nick = nick; // 标记允许一起移动的专用容器边界。
        this.label = label; // 保留原控件的绘制、点击、长按和无障碍语义。
    }

    private static View branch(View child) { // 只穿过没有其他可见内容的外壳。
        while (child.getParent() instanceof ViewGroup parent) { // 到达第一个分叉后比较两侧是否确实同级。
            for (int i = 0; i < parent.getChildCount(); i++) { // 避免连同头像、选择框等相邻控件一起移动。
                View sibling = parent.getChildAt(i); // 仅检查兄弟视图的身份和可见性。
                if (sibling != child && sibling.getVisibility() == View.VISIBLE) return child; // 这一层是允许移动的最大独立分支。
            }
            child = parent; // 将单子项包装纳入同一次原生变换。
        }
        return child; // 未找到同级分支时由后续父级核验拒绝。
    }

    private boolean measureHeader() { // 只量实际展示的子项及必须保留的交互范围，不按透明外壳整行撑宽。
        if (label(nick) != label || branch(nick) != strip || branch(target) != body) return false; // 重排后原标签、同级分支或兄弟关系变化就撤销。
        header.setEmpty(); // 每次重测从零开始，避免沿用旧徽标的宽度。
        for (int i = 0; i < nick.getChildCount(); i++) { // 昵称与同排徽标必须作为一组移动。
            View child = nick.getChildAt(i); // 仅核对几何，不取得任何显示内容。
            if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0 || child.getHeight() <= 0) continue; // 无有效布局面积的装饰不增加留白。
            if (!child.getMatrix().isIdentity()) return false; // 缩放或运动中的子控件无法按静态尺寸保证触控边界。
            child.getLocationInWindow(point); // 在同一窗口坐标系中合并子项及其间隔。
            header.union(point[0], point[1], point[0] + child.getWidth(), point[1] + child.getHeight()); // 不把两端空白包装计入最小宽度。
        }
        if (header.isEmpty()) return false; // 无有效昵称区域时不改变气泡占高。
        View frame = nick; // 检查从横排到整体平移分支的逐级触控边界。
        while (true) { // 移动整条分支，绝不将子控件单独移出父级。
            if (frame.getVisibility() != View.VISIBLE || !(frame.getAlpha() > 0f)) return false; // 隐藏外壳不能作为新头部。
            if (frame != strip && !frame.getMatrix().isIdentity()) return false; // 只允许最外层使用本绑定管理的平移。
            frame.getLocationInWindow(point); // 点击分发和裁剪都受本级实际边界限制。
            int right = point[0] + frame.getWidth(); // 计算父级可接收触摸的物理右边缘。
            int bottom = point[1] + frame.getHeight(); // 计算父级可接收触摸的物理下边缘。
            if (header.left < point[0] || header.top < point[1] || header.right > right || header.bottom > bottom) return false; // 原本已被裁切的分支不强移。
            if (frame.isClickable() || frame.isLongClickable() || frame.isContextClickable()) header.set(point[0], point[1], right, bottom); // 交互外壳必须整块留位，防止覆盖正文点击。
            if (frame == strip) return true; // 独立外壳以内的所有交互范围均已核实。
            if (!(frame.getParent() instanceof View parent)) return false; // 不再属于本分支时拒绝移动。
            frame = parent; // 继续检查中间包装层。
        }
    }

    private boolean reserve() { // 首次真实布局完成后才申请空间，失败前不隐藏任何控件。
        body = branch(target); // 找到能独立调整外距的正文分支。
        strip = branch(nick); // 从整个横排寻找独立外壳，不会单独移走带徽标的昵称。
        if (strip == nick || strip == body || strip.getParent() != body.getParent() || !(body.getParent() instanceof ViewGroup parent)) return false; // 槽位混有其他可见兄弟、嵌套或不同父级时维持原状。
        if (!(body.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)) return false; // 没有可回收的布局外距时不额外撑高消息。
        if (!strip.getMatrix().isIdentity() || !measureHeader()) return false; // 不接管宿主变换或无法完整命中的昵称分支。
        int height = strip.getHeight(); // 旧外壳高度只用于核对可回收的原生占位。
        gap = Math.max(1, Math.round(2f * target.getResources().getDisplayMetrics().density)); // 用约两密度像素隔开昵称和正文。
        target.getLocationInWindow(bubble); // 以实际气泡而非选择框的顶边为准。
        strip.getLocationInWindow(point); // 在相同窗口坐标系中取得原生头部起点。
        int lift = bubble[1] - point[1]; // 回收原昵称到正文之间的纵向占位，避免出现双份行高。
        if (height <= 0 || lift < height - 1 || lift > height + 6 * gap || lift <= 0) return false; // 只接管紧邻正文上方的一行，不跨越其他内容。
        oldTop = target.getPaddingTop(); // 保存时钟等其他适配完成后的真实上内距。
        contentHeight = target.getHeight() - oldTop - target.getPaddingBottom(); // 不把底部时钟区算作可用正文高度。
        if (contentHeight <= 0 || target.getWidth() <= 0) return false; // 未获得有效测量时维持独立昵称。
        headerTop = Math.max(oldTop, 3 * gap); // 引用外层原本无上内距时也留出圆角安全区。
        newTop = headerTop + header.height() + gap; // 只预留实际昵称与交互区高度，避免重复保留外壳留白。
        int required = requiredWidth(); // 根据实测头部和左右留白决定最小气泡宽度。
        if (required > parent.getWidth() || params.topMargin < Integer.MIN_VALUE + lift) return false; // 不挤出父布局，也不允许外距减法回绕。
        oldMin = target.getMinimumWidth(); // 保存宿主对最短消息的测量下限。
        newMin = required > target.getWidth() ? Math.max(oldMin, required) : oldMin; // 正文已够宽时不改变下限。
        oldMargin = params.topMargin; // 保存真实布局参数中的物理上外距。
        newMargin = oldMargin - lift; // 让气泡顶边向上占用原生昵称所在的空间。
        oldZ = z = strip.getTranslationZ(); // 记住原始层级，后续只回收自己设置的增量。
        margins = params; // 首次写入前先标记快照有效，便于中途失败撤销。
        params.topMargin = newMargin; // 只动与头部重合的这一侧外距。
        body.setLayoutParams(params); // 通知父布局重新计算分支位置。
        if (newMin != oldMin) { // 只有确实增宽时才参与昵称与时钟的联合恢复。
            ChatRows.width(target, newMin); // 写入前登记本次下限，便于行级解绑识别异步覆盖的中间值。
            target.setMinimumWidth(newMin); // 允许短消息在父级约束内适量扩宽。
        }
        padding(newTop); // 用顶部内距参与真实测量，不在正文上覆盖文字。
        target.addOnLayoutChangeListener(this); // 窗口宽度或时钟改变气泡尺寸时重新核对。
        strip.addOnLayoutChangeListener(this); // 宿主重新排版昵称后检查原有留位是否仍足够。
        return true; // 等重测完成再移动昵称，不凭请求值假定父布局接受了外距。
    }

    private int requiredWidth() { // 依据当前尺寸计算完整头部所需宽度，不截取昵称。
        return Math.max(3 * gap, target.getPaddingLeft()) + header.width() + Math.max(3 * gap, target.getPaddingRight()); // 两端至少留出圆角安全距离。
    }

    private void padding(int top) { // 写入及撤销均实时取其他三边，不能冲掉后加的时钟。
        if (target.isPaddingRelative()) target.setPaddingRelative(target.getPaddingStart(), top, target.getPaddingEnd(), target.getPaddingBottom()); // 保持原有相对内距语义。
        else target.setPadding(target.getPaddingLeft(), top, target.getPaddingRight(), target.getPaddingBottom()); // 物理方向布局不交换左右两侧。
    }

    private boolean reflowFits(int available) { // 旧高度保护未通过时，仅用可验证的现成行框排除正常缩行。
        if (available <= 0 || target.isLayoutRequested() || target.getScrollY() != 0) return false; // 空间耗尽、仍待重排或滚动中的气泡不能证明完整显示。
        TextView text; // 只接受标准正文自身或单子项气泡中的直接文字控件。
        if (target instanceof TextView direct) text = direct; // 背景与文字共用同一套视图坐标。
        else if (target instanceof LinearLayout box && box.getChildCount() == 1 && box.getChildAt(0) instanceof TextView child && child.getParent() == box) text = child; // 不搜索引用卡或混合子树。
        else return false; // 快速控件及未知包装仍执行原来的高度保护。
        if (!visible(text, target) || text.isLayoutRequested() || text.getScrollY() != 0 || !text.getMatrix().isIdentity()) return false; // 隐藏、变换或未完成测量时不借用旧行框。
        Layout layout = text.getLayout(); // 复用本轮系统排版，不调用文字访问器也不另行测量。
        if (layout == null || layout.getWidth() <= 0 || layout.getWidth() > text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight()) return false; // 排版为空或比实际内宽更宽时不放行。
        int lines = layout.getLineCount(); // 使用增宽后的真实行数，不要求与旧布局相同。
        if (lines <= 0 || (text.getMaxLines() >= 0 && lines > text.getMaxLines()) || layout.getEllipsisCount(lines - 1) != 0) return false; // 空行表、超行和末行省略不能证明正常缩行。
        long origin = text.getTotalPaddingTop(); // 计入复合内距及垂直对齐造成的真实排版偏移。
        long top = origin + layout.getLineTop(0); // 首行不得侵入昵称预留区。
        long bottom = origin + layout.getLineBottom(lines - 1); // 最后一行下沿包含实际字体行高和行距。
        if (top < text.getCompoundPaddingTop() || bottom <= top || bottom > text.getHeight() - text.getCompoundPaddingBottom()) return false; // 先排除文字控件自身裁切。
        long offset = (text == target ? 0L : text.getTop()) - newTop; // 将直接子项或自身行框换算到气泡正文区原点。
        return offset + top >= 0 && offset + bottom <= available; // 两端均容纳才允许缩行，底部时间留白不计入可用高度。
    }

    private boolean align() { // 第二次布局及后续尺寸变化都以真实位置为准。
        if (!(body.getParent() instanceof ViewGroup parent) || strip.getParent() != parent || body.getLayoutParams() != margins || margins.topMargin != newMargin) return false; // 不再接管已被替换的布局。
        if (strip.getTranslationX() != x || strip.getTranslationY() != y || strip.getTranslationZ() != z) return false; // 宿主接管动画后停止与它争写。
        if (!measureHeader() || target.getPaddingTop() != newTop || target.getWidth() < requiredWidth()) return false; // 重排后昵称或点击区无法完整放入时回退。
        if (headerTop + header.height() + gap != newTop) return false; // 高度增减都撤回旧留位，避免盖住正文或留下空行。
        int available = target.getHeight() - newTop - target.getPaddingBottom(); // 扣除昵称和当前底部留白，得到重排后的实际正文空间。
        if (available < contentHeight - gap && !reflowFits(available)) return false; // 原高度不足且无法证明缩行后完整显示时，仍撤回昵称留位。
        target.getLocationInWindow(bubble); // 重新读取重排后的气泡起点。
        parent.getLocationInWindow(point); // 在同一窗口中检查气泡是否被移出父级边界。
        int left = bubble[0] - point[0]; // 以物理左边而非文字方向判断接收侧边缘。
        if (left < 0 || left + target.getWidth() > parent.getWidth() || bubble[1] < point[1]) return false; // 不将昵称移入会被父容器裁切的区域。
        if (bubble[1] - point[1] + newTop > parent.getHeight()) return false; // 昵称移入后的整个触控区必须处于共同父级以内。
        strip.getLocationInWindow(point); // 当前窗口位置包含上一次的平移量。
        int delta = bubble[1] - point[1] + Math.round(y); // 扣除已有位移再判断旧位置是否确实收回。
        if (Math.abs(delta) > gap) return false; // 父级忽略负外距时撤销，避免留下整行空洞。
        x += bubble[0] + Math.max(3 * gap, target.getPaddingLeft()) - header.left; // 仅补当前有效区域与目标左边的差值，反复测量不累计偏移。
        y += bubble[1] + headerTop - header.top; // 扣除空包装上边缘，用同一触控区域对齐气泡顶部留白。
        z = Math.max(oldZ, body.getZ() + 1f - strip.getElevation()); // 按同级分支层级避免昵称被后绘制的底图盖住。
        strip.setTranslationX(x); // 移动真实控件，保留原有触摸处理器。
        strip.setTranslationY(y); // 垂直变换同时作用于原有子树和点击区域。
        strip.setTranslationZ(z); // 不重挂控件，不改变父布局的子项顺序。
        return true; // 几何验证成功，无须常驻逐帧回调。
    }

    private void observe() { // 合并同一次布局中多个控件发来的核对请求。
        if (closed || observer != null || !target.isAttachedToWindow()) return; // 离屏或已经登记时不重复订阅。
        observer = target.getViewTreeObserver(); // 只订阅当前窗口的观察器。
        observer.addOnPreDrawListener(this); // 在布局完成且尚未绘制时核对相对位置。
    }

    private void unobserve() { // 解绑时只移除本次注册的监听。
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this); // 已失效的旧窗口不能再接收操作。
        observer = null; // 不经观察器继续持有整个窗口。
    }

    @Override // 初次上屏或未重绑的行重新进入窗口。
    public void onViewAttachedToWindow(View view) { // 等当前窗口的实际布局结果。
        observe(); // 不提交可能落到下一条消息上的延迟任务。
    }

    @Override // 临时离屏不等同于已经绑定了另一条消息。
    public void onViewDetachedFromWindow(View view) { // 停止接收旧窗口的绘制通知。
        unobserve(); // 重绑由外部清理句柄复原，直接回屏则再次核对。
    }

    @Override // 仅在宿主确实重新布局时申请下一次核对。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不在布局回调内嵌套发起布局。
        observe(); // 两个分支均已布局后再统一对齐。
    }

    @Override // 在实际绘制前分开执行空间申请和最终位置校验。
    public boolean onPreDraw() { // 只在确实改变了布局时等待下一次测量。
        unobserve(); // 每次只处理一次，成功后不随列表每帧执行。
        if (closed) return true; // 已进入观察器快照的过期回调不得再次操作视图。
        try { // 宿主自定义布局不兼容时退回原生显示。
            if (target.isShown() && label.isShown() && label.getAlpha() > 0f && nick.getAlpha() > 0f && label.getWidth() > 0 && label.getHeight() > 0) { // 不借旧行尺寸重新显示被隐藏的昵称。
                if (margins == null && reserve()) { // 第一次申请空间后必须验证实际重排结果。
                    observe(); // 第二次只校验，不再叠加顶部内距。
                    return false; // 不显示布局请求已发出但正文尚未让位的中间帧。
                }
                if (margins != null && align()) { // 只有实际重排和原控件平移通过才报告成功。
                    report(true); // 仅记录首次对齐，不记录昵称或控件数据。
                    return true; // 放行原生绘制及触摸路由。
                }
            }
        } catch (RuntimeException | LinkageError ignored) { // 只回滚本行，不输出任何宿主文本或对象。
        }
        boolean changed = margins != null; // 区分从未接管和需要恢复测量值两种情况。
        restore(); // 恢复原生布局并停止本次观察。
        report(false); // 仅报告已尝试布局后的回退，正常无昵称行不报错。
        return !changed; // 撤销过布局时再测一次，纯跳过则不阻塞绘制。
    }

    private static void report(boolean success) { // 两种固定状态各输出一次，静默跳过不参与计数。
        if (success ? reportedSuccess : reportedFallback) return; // 不随重复布局或滚动刷屏。
        if (success) reportedSuccess = true; // 标记真实对齐已报告。
        else reportedFallback = true; // 回退单独去重，不影响后续首次成功提示。
        try { // 诊断通道异常不能改变原生布局和绘制结果。
            TotEntry.log(success ? "接收昵称已在气泡内完成对齐，保留原生触控。" : "昵称可见性、留位或触控边界未通过检查，已回退原生布局。"); // 仅输出固定原因和处理结果。
        } catch (RuntimeException | LinkageError ignored) { // 不转发宿主或日志通道的异常详情。
        }
    }

    private void restore() { // 主代理在重绑之前调用，兼容尚未布局及重复撤销。
        if (closed) return; // 不重复调整同一行的边距。
        closed = true; // 先令旧回调失效，再撤销视图状态。
        unobserve(); // 取消尚未完成的首次测量或位置复查。
        target.removeOnAttachStateChangeListener(this); // 避免视图重新进入窗口后恢复旧绑定。
        if (margins == null) return; // 未申请过空间时没有控件属性要恢复。
        target.removeOnLayoutChangeListener(this); // 恢复内距引起的布局不得再触发本次绑定。
        strip.removeOnLayoutChangeListener(this); // 解除昵称侧对本次状态的引用。
        if (strip.getTranslationX() == x) strip.setTranslationX(0f); // 只撤销由零开始的本次横向平移。
        if (strip.getTranslationY() == y) strip.setTranslationY(0f); // 外部重新定位的昵称保持新值。
        if (strip.getTranslationZ() == z) strip.setTranslationZ(oldZ); // 恢复原先在兄弟视图中的层级。
        if (body.getLayoutParams() == margins && margins.topMargin == newMargin) { // 宿主更换参数后不把旧对象重新装回。
            margins.topMargin = oldMargin; // 还原独立昵称原有的纵向占位。
            body.setLayoutParams(margins); // 请求父容器使用恢复后的外距。
        }
        if (oldMin != newMin && target.getMinimumWidth() == newMin) target.setMinimumWidth(oldMin); // 短消息的宽度下限不带到下一行。
        if (target.getPaddingTop() == newTop) padding(oldTop); // 保留时钟当前底距和其他适配的左右内距。
    }
}
