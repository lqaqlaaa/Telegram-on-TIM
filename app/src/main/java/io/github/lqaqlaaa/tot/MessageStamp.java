package io.github.lqaqlaaa.tot; // 时间标记只供同包的气泡绑定端使用。

import android.graphics.Canvas; // 在目标自己的覆盖层画布上绘制。
import android.graphics.Color; // 根据气泡底色亮度选择有对比度的时间颜色。
import android.graphics.ColorFilter; // 接收系统对独立图形设置的滤镜。
import android.graphics.Paint; // 分开测量和绘制时间字形与媒体底板。
import android.graphics.PixelFormat; // 声明整个覆盖图形并非不透明矩形。
import android.graphics.Rect; // 复用当前图形的像素边界。
import android.graphics.drawable.Drawable; // 每次绑定新建一个与背景无关的时间图形。
import android.graphics.drawable.LayerDrawable; // 识别气泡适配器创建的单层背景。
import android.graphics.drawable.ShapeDrawable; // 只查询独立气泡形状的填色。
import android.os.Looper; // 不在非界面线程操作宿主视图。
import android.text.Layout; // 从现成排版中查询末行几何和段落方向。
import android.util.DisplayMetrics; // 使用当前窗口的密度与字号配置。
import android.util.TypedValue; // 让系统按实际字体缩放换算时间字号。
import android.view.View; // 在承担背景的控件上添加可撤销的覆盖图形。
import android.view.ViewGroup; // 检查宿主是否已经固定了控件尺寸。
import android.view.ViewParent; // 只沿正文到背景控件的祖先链换算坐标。
import android.widget.Button; // 避开媒体中可见的标准操作按钮。
import android.widget.ImageButton; // 图标按钮同样不能被时间圆底遮挡。
import android.widget.ProgressBar; // 避开播放器进度、拖动条和加载控件。
import android.widget.TextView; // 仅使用标准控件的布局和内距接口。
import java.lang.ref.WeakReference; // 解绑句柄不应保活宿主视图或页面。
import java.time.ZoneId; // 每次绑定重新获取设备本地时区。

final class MessageStamp extends Drawable implements View.OnLayoutChangeListener, View.OnAttachStateChangeListener, Runnable { // 每次绑定单独持有图形，媒体离窗暂停，实际重绑由返回的句柄清理。
    private static final Runnable NONE = () -> {}; // 未接管任何尺寸或监听器时也允许统一调用解绑。
    private static boolean reportedDraw; // 主线程只报告进程内第一次真正完成的时分绘制。
    private static boolean reportedSpace; // 空间不足单独去重，不记录每条消息的布局结果。
    private static boolean reportedMedia; // 单独说明小媒体无法避开控件的首次跳过，不暴露消息类型或尺寸。
    private final WeakReference<View> owner; // 追踪本次绑定的背景控件，不持有全局界面引用。
    private final WeakReference<TextView> source; // 正文可以是控件自身、任意后代或空。
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG); // 每个标记独享抗锯齿文字画笔。
    private final Paint pill; // 只为媒体创建半透明深色圆底画笔。
    private final boolean reply; // 仅确认过的引用选择容器按子项实占空间排版，快速文字仍走原底带保护。
    private final boolean singleFace, sticker; // 按单表情的两种锚点和动画外层区分画面与操作控件。
    private final float faceSize; // 单表情的最后一档只影响时间画笔，不改变表情或选择框尺寸。
    private final int mediaEdge, mediaBottom; // 普通留边可对称收紧，视频下边额外预留的控制带不可缩减。
    private final float regularSize, compactSize; // 尺寸变大后从常规字号重新尝试，不沿用上一次缩小的字形。
    private final int thin, controlLimit; // 分别保存紧凑圆底边距和自绘小按钮的识别尺寸。
    private final Rect probe; // 媒体复用一个矩形测量字形和按钮，正文不分配这个临时对象。
    private final int regularBaseline; // 常规时间字框或紧凑引用字框的固定基线。
    private int baseline; // 当前真正绘制的基线，紧凑媒体按完整时分的字形边界更新。
    private boolean compact; // 仅在紧凑圆底收小圆角，避免数字落在透明的边角上。
    private final StampFit fit; // 保存按本次字形和边距计算的绝对尺寸。
    private final Runnable refresh = this::place; // 保留同一个回调实例，重绑前可以移除尚未执行的任务。
    private String label; // 仅保留绘制所需的五个字符，解绑时释放。
    private boolean queued; // 合并同一次布局中父子控件的重复通知。
    private int pendingRetries; // 未就绪时只补投两帧；媒体重新挂窗或真实布局后可独立重试。
    private final Runnable afterFrame = () -> { // 动画回调早于本帧布局，不能在这里直接使用旧尺寸。
        queued = false; // 先释放本轮占位，让普通定位任务接替它。
        enqueue(); // 经控件消息队列等当前帧遍历结束后再检查布局，解绑后不会重新入队。
    };
    private boolean adjusted; // 每次绑定最多尝试一次尺寸调整，绝不在布局回调之间来回切换。
    private boolean added; // 只移除本实例真正添加的图形。
    private boolean closed; // 拒绝解绑后的迟到通知和重复清理。
    private int oldMinimum = -1; // 只有实际提高过最小宽度才记录原值。
    private int oldBottom = -1; // 只有实际增加过下内距才记录原值。
    private int writtenBottom = -1; // 记住实际写入的绝对底距，引用可能只补了部分差额。
    private int originalBody; // 在本次改动尺寸前记录可用正文高度，未知行框重测时不得缩水。

    static Runnable attach(View target, TextView body, long seconds, boolean outgoing, boolean night, boolean media, int right, int bottom) { // 传入已留好昵称空间的实际背景控件与物理像素预留。
        if (target == null || right < 0 || bottom < 0 || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 不能安全接管时不向其他线程或复用行投递绑定。
        MessageStamp stamp = null; // 便于注册中途失败时撤销已经完成的部分。
        try { // 时间换算或宿主控件不兼容时不得中断原生绑定。
            String value = MessageClock.format(seconds, ZoneId.systemDefault()); // 保留原形参名，按本次设备时区解析传入的纪元秒或毫秒。
            if (value == null) return NONE; // 无有效时分时不创建图形、不留空间也不注册监听。
            stamp = new MessageStamp(target, media ? null : body, value, outgoing, night, media, right, bottom); // 媒体不观察正文，也不依赖其他行的图形状态。
            if (stamp.fit == null) return NONE; // 非法测量结果不注册监听器。
            target.addOnLayoutChangeListener(stamp); // 覆盖首次测量和以后背景控件的尺寸变化。
            if (media) { // 预绑定的表情可能在多帧以后才第一次挂到窗口。
                target.addOnAttachStateChangeListener(stamp); // 离窗时取消投递，复用缓存行重新挂窗时重新定位。
                if (!target.isAttachedToWindow()) return stamp; // 此时保留监听和清理句柄，不根据旧行尺寸提前画图。
            }
            if (!media && body != null && body != target) body.addOnLayoutChangeListener(stamp); // 后代独自移动或换行时也要更新位置。
            if (target.isLaidOut() && !target.isInLayout() && !target.isLayoutRequested()) stamp.place(); // 只换肤而不重新布局时也能直接显示。
            else stamp.enqueue(); // 等当前绑定及父子布局结束再决定是否需要留行。
            return stamp; // 调用方在下一次绑定之前运行本实例即可清理。
        } catch (RuntimeException | LinkageError ignored) { // 不输出时间、正文或可能包含业务信息的异常消息。
            if (stamp != null) stamp.run(); // 注册部分成功时同步撤销，不留下重绑回调。
            return NONE; // 失败后仍提供非空且可重复调用的解绑句柄。
        }
    }

    private MessageStamp(View target, TextView body, String value, boolean outgoing, boolean night, boolean media, int right, int bottom) { // 每次绑定测量常规字框，媒体只有空间不足时才另测紧凑字框。
        owner = new WeakReference<>(target); // 避免调用方长期保存句柄时反向持有控件。
        source = new WeakReference<>(body); // 不在清理句柄中强持有普通正文。
        reply = !media && body == null && MediaStyle.replyTarget(target); // 现有入口也会为空正文的快速文字调用，必须按已知引用外层区别处理。
        singleFace = media && (faceSurface(target) || "com.tencent.qqnt.aio.widget.SelectableLinearLayout".equals(target.getClass().getName())); // 可点击时锚定表情本体，否则锚定选择框；普通文字不参与。
        View image = media && target instanceof android.widget.RelativeLayout ? target.findViewById(MediaAnchor.STICKER_IMAGE) : null; // 按 MediaAnchor 的动画主图编号在本次外框内复核。
        sticker = image != null && image.getParent() == target && "com.tencent.qqnt.aio.anisticker.view.AniStickerLottieView".equals(image.getClass().getName()); // 只认可直属动画本体，不凭编号豁免其他操作控件。
        label = value; // 只保留绘制用的时分，不保存原始时间戳或消息对象。
        DisplayMetrics metrics = target.getResources().getDisplayMetrics(); // 以目标所在窗口而不是模块设置页为准。
        float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, metrics); // 时间用十一缩放像素，兼容系统非线性字号。
        if (!Float.isFinite(size) || size <= 0f || size > View.MEASURED_SIZE_MASK) throw new IllegalArgumentException(); // 无效字号不能送入字形测量。
        ink.setTextSize(size); // 实际绘制与宽高计算共用同一画笔。
        ink.setTextAlign(Paint.Align.CENTER); // 在整数像素外框中心绘制，避免向右挤占预留。
        ink.setColor(media ? Color.WHITE : tint(target, outgoing, night)); // 媒体统一白字，普通时间按气泡明暗选色。
        pill = media ? new Paint(Paint.ANTI_ALIAS_FLAG) : null; // 普通时间完全透明打底，不修改原背景。
        if (pill != null) pill.setColor(0xA6000000); // 半透明黑底保证图片亮部也能看清白字。
        mediaEdge = right; // 视频和图片的通常上边留白均取侧边值，不把底部控制带复制到顶部。
        mediaBottom = bottom; // 保留调用方提供的完整视频安全带，不由紧凑字号反推。
        regularSize = size; // 媒体变宽或变高时可恢复原有字号。
        compactSize = Math.min(size, Math.max(9f * metrics.density, .8f * size)); // 常规媒体紧凑档保留至少八成字号，不反向放大。
        faceSize = Math.min(compactSize, 8f * metrics.density); // 仅在单表情前三档都放不下时尝试八密度像素的完整时分。
        thin = Math.max(1, Math.round(metrics.density)); // 紧凑底板和引用纵向净距至少一物理像素。
        controlLimit = Math.max(1, Math.round(56f * metrics.density)); // 小型可点击控件也可能不是标准按钮，不能误判整张大图为按钮。
        probe = media ? new Rect() : null; // 仅媒体需要反复检查布局中的控件边界。
        int side = media ? Math.round(5f * metrics.density) : 0; // 为媒体圆底两端各留五个密度像素。
        int edge = Math.max(1, Math.round(2f * metrics.density)); // 垂直留白至少一像素，避免紧贴上一行。
        int vertical = media ? edge : 0; // 只将媒体圆底上下内距计入图形高度。
        Paint.FontMetricsInt font = ink.getFontMetricsInt(); // 用实际字形升降部确定基线而非写死行高。
        baseline = vertical - font.ascent; // 基线从上内距向下移动一个升部高度。
        int width = (int) Math.ceil(ink.measureText(label)) + 2 * side; // 向上取整覆盖分数像素的最后一位数字。
        int height = baseline + font.descent + vertical; // 末尾降部和下内距都落在图形内。
        if (reply) { // 引用只需容纳实际显示的五个时分字符，不为字体未使用的升降部撑高外框。
            Rect digits = new Rect(); // 仅在绑定时获取一次当前时间的字形纵向范围。
            ink.getTextBounds(label, 0, label.length(), digits); // 只测模块生成的时分，不读取任何宿主文本。
            if (!digits.isEmpty()) { // 某些字体无法给出可靠字形时仍使用原始字体度量。
                baseline = 1 - digits.top; // 上沿多留一个抗锯齿像素。
                height = digits.height() + 2; // 下沿同样留一个像素而非整段字体降部。
            }
            if (target.getBackground() instanceof LayerDrawable frame && frame.getNumberOfLayers() == 1) bottom = Math.max(bottom, frame.getLayerInsetBottom(0) + thin); // 外距缩小时仍不把时间画进底板以外的透明区域。
            right = Math.min(right, Math.max(target.getPaddingRight(), Math.round((outgoing ? 10f : 4f) * metrics.density))); // 采用引用本身更紧凑的边距，同时避开发送侧尾尖和圆角。
        }
        regularBaseline = baseline; // 重定位时从标准基线重新开始，杜绝复用时上下漂移。
        int gap = media ? 0 : Math.max(1, Math.round((reply ? 4f : 6f) * metrics.density)); // 引用同行保留四密度像素，普通文字仍保留六密度像素。
        fit = StampFit.of(media ? right : target.getPaddingLeft(), right, bottom, width, height, gap, media ? 0 : reply ? thin : edge); // 引用仅额外保留窄净距，普通正文的原测量条件不变。
    }

    private static boolean faceSurface(View view) { // 与 MediaAnchor 的纯单表情绘制面契约一致，无需读取文字或跨度。
        return view instanceof TextView && view.getId() == MediaAnchor.FACE_TEXT && "com.tencent.qqnt.aio.widget.AIOMsgTextView".equals(view.getClass().getName()); // 编号和完整类型同时吻合才可按表情本体处理。
    }

    private static int tint(View target, boolean outgoing, boolean night) { // 日间深绿发送底同样需要浅色时间。
        Drawable background = target.getBackground(); // 只读当前承载时间的气泡底图。
        if (background instanceof LayerDrawable && ((LayerDrawable) background).getNumberOfLayers() == 1) background = ((LayerDrawable) background).getDrawable(0); // 展开现有气泡的单层内缩包装。
        boolean dark = night; // 未知皮肤使用调用方核实过的宿主主题。
        if (background instanceof ShapeDrawable) dark = Color.luminance(((ShapeDrawable) background).getPaint().getColor()) < 0.23f; // 用实际填色兼容日间深底，不取正文颜色。
        if (dark) return outgoing ? 0xFFD0EAF9 : 0xFFB6CADB; // 深色底分别使用浅青与浅灰蓝。
        return outgoing ? 0xFF377142 : 0xFF607384; // 浅色底分别使用深绿与蓝灰。
    }

    @Override // 监听器只合并通知，不在宿主布局调用栈内申请二次测量。
    public void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) { // 父子坐标最终以背景控件为准。
        if (pill != null) { // 媒体重新布局后不能继续使用旧的按钮位置和圆底边界。
            if (closed || !view.isAttachedToWindow()) return; // 离窗期间不积累过期任务。
            pendingRetries = 0; // 真实布局到达后允许重新处理临时零尺寸。
            if (added && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) setBounds(0, 0, 0, 0); // 收缩到新尺寸时先阻止旧时间被裁成半截。
        }
        enqueue(); // 延后至本轮父子位置都确定再查询末行或验证媒体安全角落。
    }

    @Override // 首次挂窗和列表缓存行重新上屏都需要定位，未发生重绑也不能丢时间。
    public void onViewAttachedToWindow(View view) { // 只为媒体目标注册这个回调。
        if (closed || view != owner.get()) return; // 过期绑定不能对复用行重新投递。
        pendingRetries = 0; // 恢复有限的跨帧检查次数。
        enqueue(); // 等待挂窗后的实际布局，真实尺寸通知仍会独立触发。
    }

    @Override // 临时离窗不同于重绑，仍保留同一绑定的布局监听。
    public void onViewDetachedFromWindow(View view) { // 只撤掉本次注册的任务和覆盖图形。
        if (closed || view != owner.get()) return; // 忽略旧实例或已被最终清理的回调。
        cancel(view); // 释放队列占位，避免下次上屏因旧任务未执行而无法定位。
        hide(view); // 不让已离窗的图形带着旧边界进入下一次挂窗。
    }

    private void cancel(View target) { // 暂停和最终清理共用同一对回调对象。
        target.removeCallbacks(refresh); // 同步取消已排队的定位。
        target.removeCallbacks(afterFrame); // 一并取消等待下一帧的补投。
        queued = false; // 再次挂窗时允许安排新的验证。
    }

    private void enqueue() { // 同一帧至多保留一份尚未处理的定位请求。
        View target = owner.get(); // 从弱引用取得当前仍存活的背景控件。
        if (target != null && !closed && !queued && (pill == null || target.isAttachedToWindow())) queued = target.post(refresh); // 媒体在下一次挂窗时重新调度，不给离窗缓存行积压任务。
    }

    private void defer(View target) { // 仅由有次数上限的待布局分支和一次性留位分支调用。
        if (closed || queued) return; // 已解绑或已有定位任务时不再投递第二份。
        queued = true; // 等待帧期间合并父子控件的布局通知。
        target.postOnAnimation(afterFrame); // 下一帧通过消息队列复查，即使布局前后尺寸相同也有定位机会。
    }

    private boolean resized() { // 区分真实写过尺寸和只尝试过留位，媒体不参与此恢复路径。
        return oldMinimum >= 0 || oldBottom >= 0; // 任一原值已保存都需要在失败时核对并撤销。
    }
    private void place() { // 首次放置和后续重定位共用同一组安全检查。
        queued = false; // 本次任务已经开始，允许下次真实布局发出通知。
        View target = owner.get(); // 不在异步回调中捕获宿主视图的强引用。
        if (closed || target == null) return; // 复用前已经解绑的任务不得再添加图形。
        try { // 保护延迟执行路径，异常时一并清除尺寸和监听器。
            int width = target.getWidth(); // 读取当前实际宽度，布局未完成时不据此留位。
            int height = target.getHeight(); // 包含首次留行后父控件实际接受的高度。
            if (pill != null && !target.isAttachedToWindow()) return; // 离窗后迟到的任务不得重新添加旧图形。
            if (!target.isLaidOut() || target.isInLayout() || (pill == null && target.isLayoutRequested()) || width <= 0 || height <= 0) { // 动画媒体可能持续请求下一帧，已有实际尺寸即可使用；普通正文仍等布局稳定。
                if (pill != null) hide(target); // 零尺寸或布局尚未就绪时移走上次的媒体时间。
                if (pendingRetries < 2) { // 即使一直未就绪也不建立永久逐帧循环。
                    pendingRetries++; // 先扣除一次机会，不消耗独立的尺寸调整额度。
                    defer(target); // 跨帧重试，避免同一轮消息队列反复空转。
                } else if (resized()) { // 已申请空间却一直得不到有效测量时，不能让正文长期承担额外内距。
                    run(); // 用原解绑逻辑只还原仍属于本次标记的宽度和底距。
                }
                return; // 未改尺寸的标记仍能响应后续真实布局，不再自行补投。
            }
            if (pill != null) { // 媒体绝不进入普通文字的增宽和增加下内距路径。
                if (!placeMedia(target, width, height)) { // 所有完整可读的字框及候选角落都已经尝试过。
                    hide(target); // 空间不足时不画半个时分，也不盖住按钮。
                    if (!reportedMedia) { // 区分目标已命中但无法安全绘制与没有识别到组件。
                        reportedMedia = true; // 只提示第一次，不记录具体媒介、时间或消息信息。
                        report("媒体时间暂时没有完整且避开控件的位置，等待尺寸变化后重试。"); // 不将失败解释为已经显示。
                    }
                }
                return; // 媒体只修改自己的覆盖图形，不提交宿主尺寸变化。
            }
            int desired = reply ? replyPadding(target, width, height) : fit.rowBottom; // 引用按实际占用求最低底距，普通正文保留原独立行要求。
            boolean free = fit.inside(width, height, target.getPaddingTop()) && (reply ? desired >= 0 && desired == target.getPaddingBottom() : clear(target, source.get(), width, height)); // 先保昵称和外边界，再验证对应内容是否会被遮挡。
            if (!free) { // 正文和时间不可重叠，不以缩小正文的方式换空间。
                hide(target); // 若窗口变窄则先撤回旧位置的时间。
                if (!adjusted && (!reply || desired > target.getPaddingBottom())) { // 引用只在已有可用宽度且确有底部差额时允许申请一次补齐。
                    reserve(target, width, desired); // 不重复添加已有空白，普通短句继续使用原测量保护。
                    if (resized()) { // 只在实际发起过尺寸调整后等待重测。
                        defer(target); // 即使父级保持原尺寸，也要核实一次最终可用空间。
                        return; // 重排中的临时不足不当作最终跳过来报告。
                    }
                }
                if (!reportedSpace) { // 文字或引用最终空间不足时单独去重。
                    reportedSpace = true; // 先标记，避免重复报告后续行或重入回调。
                    report("气泡时间标记空间不足，已跳过绘制以免遮挡内容。"); // 只解释跳过原因，不含时刻、内容或身份。
                }
                if (resized()) run(); // 重测仍放不下或挤压正文时立即撤销本次时间尺寸和回调，避免反复留位。
                return; // 从未改动尺寸的标记仍可等待将来空间恢复。
            }
            show(target, fit.x(width), fit.y(height), fit.width, fit.height); // 正文及引用共用原有物理右下角，避免方向镜像。
        } catch (RuntimeException | LinkageError ignored) { // 自定义控件不兼容时不将错误抛回主线程。
            run(); // 退出本次时间适配并撤回已经生效的改动。
        }
    }

    private void show(View target, int left, int top, int width, int height) { // 只移动本标记，不新增任何拦截触摸或选择事件的子视图。
        int x = left + target.getScrollX(); // 把可见区域左坐标转换成目标绘制坐标。
        int y = top + target.getScrollY(); // 同步补偿控件自身的纵向滚动。
        setBounds(x, y, x + width, y + height); // 更新整块完整时分的边界。
        if (!added) { // 同一实例不能重复注册到覆盖层。
            target.getOverlay().add(this); // 独立图形不抢占宿主前景和交互事件。
            added = true; // 由解绑或临时离窗按实例精确移除。
        } else invalidateSelf(); // 已安装时只重绘自身。
    }

    private boolean placeMedia(View target, int width, int height) { // 普通媒体维持三档，单表情另有窄字框保底。
        for (int mode = 0; mode < (singleFace ? 4 : 3); mode++) { // 每次重新测量都先恢复常规字号，最后一档不能泄漏到其他媒体。
            boolean tiny = mode == 3; // 只收紧单表情的时间，不改选择框内距或图像比例。
            compact = mode != 0; // 仅紧凑档调整圆底与基线。
            ink.setTextSize(tiny ? faceSize : mode == 2 ? compactSize : regularSize); // 先减圆底留白，再减时间字号，保留完整五个字符。
            ink.setTextScaleX(1f); // 清除前一轮窄字形比例后再测量。
            baseline = regularBaseline; // 标准档沿用绑定时的字体度量。
            int w = fit.width; // 标准圆底包括左右完整留白。
            int h = fit.height; // 标准圆底包括完整升降部和垂直留白。
            if (compact) { // 紧凑档仅移除与实际数字无关的字体空白。
                int side = tiny ? 1 : mode == 1 ? 2 * thin : thin; // 极窄表情的圆底左右只留一个物理像素，其余档维持原留白。
                float advance = ink.measureText(label); // 每档都测量完整的五个字符，不截断或省略分钟。
                if (mode >= 2 && advance > width - 2 * side) { // 只有真实步进超宽时才压紧字形，图像和点击范围不变。
                    float scale = tiny ? (width - 2f * side - .5f) / advance : (width - 2f * side) / advance; // 最窄档为浮点取整多留半个像素。
                    ink.setTextScaleX(Math.max(tiny ? .65f : .82f, scale)); // 限制压缩下限，最终再按真实字框复核，过窄也不截掉分钟。
                }
                ink.getTextBounds(label, 0, label.length(), probe); // 复用矩形计算实际字形高度，避免照搬完整字体行高。
                if (probe.isEmpty()) continue; // 空字形不能被当作可以绘制的时间。
                w = Math.max(probe.width(), (int) Math.ceil(ink.measureText(label))) + 2 * side; // 字形墨迹和水平步进都必须完整容纳。
                h = probe.height() + 2 * thin; // 在真实字形上下保留窄边。
                baseline = thin - probe.top; // 字号改变后按当前墨迹重新定基线。
            }
            int side = StampFit.mediaInset(width, w, mediaEdge, mediaEdge); // 不因原本两侧各六密度像素的边距而拒绝小表情。
            int lower = StampFit.mediaInset(height, h, mediaEdge, singleFace ? Math.min(thin, mediaBottom) : mediaBottom); // 单表情尽量靠下露出主体，视频仍须保住完整控制带。
            if (side < 0 || lower < 0) continue; // 这一档不能完整放下，继续试更紧凑的字框。
            int upper = Math.min(mediaEdge, height - h - lower); // 上方候选同样不允许进入视频控制区。
            for (int corner = 0; corner < 4; corner++) { // 按右下、左下、右上、左上依次尝试，优先保留原有时间位置。
                int x = (corner & 1) == 0 ? width - side - w : side; // 同一行在左右两侧选择安全位置。
                int y = corner < 2 ? height - lower - h : upper; // 下方有播放或操作按钮时再尝试上方。
                if (target instanceof ViewGroup group && blocked(group, x + target.getScrollX(), y + target.getScrollY(), w, h, 0)) continue; // 仅查询本媒体内实际与图形相交的控件。
                show(target, x, y, w, h); // 首个不裁切、无按钮冲突的位置即可使用。
                return true; // 完成本次定位，不再扫描其他角落。
            }
        }
        return false; // 不可读或会遮住操作控件时等待下一次真实布局。
    }

    private boolean blocked(ViewGroup parent, int x, int y, int w, int h, int depth) { // 传入当前父级内容坐标，既不查找行外控件，也不读取标签或文本。
        if (depth > 8 || parent.getChildCount() > 64) return true; // 异常深度或超大容器不做无界遍历，保守避让。
        boolean album = depth == 0 && parent.getId() == MediaAnchor.ALBUM_PANEL; // 多图角标和图片共用面板，只认 MediaAnchor 核实的直属层。
        for (int i = 0; i < parent.getChildCount(); i++) { // 只进入与候选时间相交的可见分支。
            View child = parent.getChildAt(i); // 不持有子控件，也不为按钮注册任何监听。
            if (child.getVisibility() != View.VISIBLE) continue; // 隐藏按钮不占据当前可见空间。
            child.getHitRect(probe); // 用父级坐标中的交互框，包含控件自身的位置变换。
            if (!StampFit.overlaps(x, y, w, h, probe.left, probe.top, probe.right, probe.bottom)) continue; // 相切或不相交不算遮挡。
            if (child instanceof Button || child instanceof ImageButton || child instanceof ProgressBar) return true; // 保护标准按钮、拖动条与加载状态，即使暂时不可点。
            if (album && child.getId() == MediaAnchor.ALBUM_COUNT && child instanceof TextView) return true; // 可见计数即使不可点也要换角，不读取角标文字。
            if (album && child.getId() == MediaAnchor.ALBUM_PHOTO && child instanceof TextView) continue; // 多图画面由文字控件承载，带内距且可点也不是按钮。
            if (sticker && depth == 0 && child.getId() == MediaAnchor.STICKER_IMAGE) continue; // 已核实的动画主图可以缩放和响应点击，仍需检查其他兄弟控件。
            boolean surface = child.getWidth() >= parent.getWidth() && child.getHeight() >= parent.getHeight(); // 整块可点击预览面不是独立的播放按钮。
            if (singleFace && i == 0 && (faceSurface(child) || depth == 0 && "com.tencent.qqnt.aio.widget.TextExtLinearLayout".equals(child.getClass().getName()))) surface = true; // 仅放行表情绘制面和已核实的首层包装，仍递归避开附加操作。
            if (!surface && (child.isClickable() || sticker && depth == 0) && child.getWidth() <= controlLimit && child.getHeight() <= controlLimit) return true; // 避开自绘小按钮及动画主图旁不可点击的角标。
            if (child instanceof ViewGroup nested) { // 继续检查播放器或网格内部的按钮，不扫描其他消息。
                if (!nested.getMatrix().isIdentity()) return true; // 复杂变换无法用简单平移安全投影，换一个角落。
                if (blocked(nested, x - child.getLeft() + child.getScrollX(), y - child.getTop() + child.getScrollY(), w, h, depth + 1)) return true; // 换算为子容器内容坐标并保留滚动补偿。
            }
        }
        return false; // 与候选时间相交的分支未发现待保护的控件。
    }

    private int replyPadding(View target, int width, int height) { // 只考察已核验引用容器的直属 UI 边界，不进入引用卡读取原文。
        if (!(target instanceof ViewGroup group) || width < fit.minWidth || target.isSelected() || target.isActivated() || target.isPressed() || !target.isEnabled()) return -1; // 选择反馈、过窄引用均不应触发扩容。
        int padding = target.getPaddingBottom(); // 原内距已经包含本行的分组间隔，不能重复加上。
        if (resized() && StampFit.bodyHeight(height, target.getPaddingTop(), padding) < originalBody) return -1; // 父级拒绝或只接受部分增高时撤回，绝不以挤压原文腾出位置。
        int occupied = 0; // 记录时间列下方真正需要避让的最深子项边缘。
        boolean measured = false; // 不把尚未装入引用内容的临时空容器当作空白。
        for (int i = 0; i < group.getChildCount(); i++) { // 直属内卡按整个矩形保护，避免时间画到引用底板上。
            View child = group.getChildAt(i); // 只在本次布局中临时持有该控件。
            if (child.getVisibility() != View.VISIBLE) continue; // 已折叠的子项不占用可见空间。
            if (!child.getMatrix().isIdentity() || child.getWidth() <= 0 || child.getHeight() <= 0) return -1; // 变换或未测量的子项不能作为安全净空依据。
            measured = true; // 至少有可用的现成子项几何。
            if (fit.beside(width, child.getRight() - target.getScrollX())) continue; // 整块靠左的子项与时间同行，不必沿底部再分一行。
            if (child instanceof TextView text && !(text instanceof Button) && !text.isClickable() && text.getBackground() == null && text.getForeground() == null && text.getCompoundPaddingRight() == text.getPaddingRight() && clear(target, text, width, height)) continue; // 仅无右侧装饰的普通文字允许复用可信末行空白。
            occupied = Math.max(occupied, child.getBottom() - target.getScrollY()); // 未知布局按完整底边保留，包括卡片、选择控件与快速文字。
        }
        return measured ? fit.replyBottom(height, padding, occupied) : -1; // 计算实际欠缺的底距，无几何信息时不改变原布局。
    }

    private boolean clear(View target, TextView body, int width, int height) { // 只判断现成排版的行几何，不获取正文字符。
        Layout layout = body == null ? null : body.getLayout(); // 复用系统已建立的行布局，不自行读取或重排文本。
        int last = layout == null ? -1 : layout.getLineCount() - 1; // 只检查末行，长消息不逐行遍历。
        if (last < 0 || (body.getMaxLines() > 0 && last >= body.getMaxLines())) { // 快速控件和超出显示行数的布局不能依赖末行位置。
            if (reply) return false; // 引用中的未知子项由调用方改按整个矩形避让。
            int required = body == null ? originalBody : Math.max(originalBody, body.getLineHeight()); // 有文字控件时还须留出至少一行实际行高。
            return fit.reservedForBody(height, target.getPaddingTop(), target.getPaddingBottom(), required); // 以重测后的昵称内距和真实底距复核，底带足够不代表正文可见。
        }
        double dx = (double) body.getCompoundPaddingLeft() - body.getScrollX(); // 物理左内距包括复合图形，去掉正文自身滚动。
        double dy = (double) body.getTotalPaddingTop() - body.getScrollY(); // 总上内距已含垂直对齐补偿和正文上方空间。
        View child = body; // 正文就是背景时不重复计入自身在列表中的位置。
        while (child != target) { // 仅对后代逐级转换到背景控件的可视坐标。
            ViewParent parent = child.getParent(); // 逐层校验归属，禁止越过当前视图树。
            if (!(parent instanceof View) || !child.getMatrix().isIdentity()) return false; // 脱离目标或有复杂变换时不猜测可用余量。
            View container = (View) parent; // 已确认父级提供物理位置和滚动量。
            dx += (double) child.getLeft() - container.getScrollX(); // 叠加每一层左偏移并扣除对应父级滚动。
            dy += (double) child.getTop() - container.getScrollY(); // 叠加每一层顶偏移，包含外层昵称留位。
            child = container; // 继续向背景控件收敛，不保留祖先引用。
        }
        double lastBottom = dy + layout.getLineBottom(last); // 统一转换到气泡坐标，空间核验和时间避让使用同一末行底边。
        if (resized() && !StampFit.containsBody(height, target.getPaddingTop(), target.getPaddingBottom(), dy + layout.getLineTop(0), lastBottom)) return false; // 已留位的正文首尾仍须完整，不能以横向空白掩盖纵向裁切。
        boolean rtl = layout.getParagraphDirection(last) < 0 || body.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; // 右向段落或右向控件都不冒险抢占物理右端。
        boolean separate = rtl || layout.getWidth() > body.getWidth() || layout.getEllipsisCount(last) > 0; // 超宽滚动行与省略行也只接受真实的底部空间。
        double right = separate ? Double.NaN : dx + layout.getLineRight(last); // 只取末行实际排版右界，保留亚像素精度。
        return fit.clearsLine(width, height, right, dy + layout.getLineTop(last), lastBottom, separate); // 在已核实的正文范围内判断末行与时间是否冲突。
    }

    private void reserve(View target, int width, int desired) { // 在布局栈外一次写完实际缺失的尺寸。
        adjusted = true; // 先关闭调整入口，即使宿主重入或拒绝新尺寸也不反复申请布局。
        ViewGroup.LayoutParams params = target.getLayoutParams(); // 只读既有宽高限制，不修改父容器的布局参数。
        boolean narrow = width < fit.minWidth; // 极短句只扩至能放下时间，不按正文长度无限增宽。
        boolean shallow = target.getPaddingBottom() < desired; // 引用只补差额，普通正文仍按原有独立行门槛。
        if (reply && (narrow || !shallow || params == null || params.height != ViewGroup.LayoutParams.WRAP_CONTENT)) return; // 引用不设固定宽高，也不动父级已约束高度的选择容器。
        if (params != null && ((narrow && params.width > 0) || (shallow && params.height > 0))) return; // 不挤压明确固定尺寸的内容来换取显示时间。
        originalBody = StampFit.bodyHeight(target.getHeight(), target.getPaddingTop(), target.getPaddingBottom()); // 抬高最低宽度或增加底距之前先冻结有效正文高度。
        if (originalBody == 0) return; // 原本就没有可用正文空间时不再增加任何时间尺寸。
        if (narrow && target.getMinimumWidth() < fit.minWidth) { // 现有最小宽度更高时保持宿主限制。
            oldMinimum = target.getMinimumWidth(); // 记下昵称适配完成后的宽度下限。
            ChatRows.width(target, fit.minWidth); // 只在即将实际提高宽度下限时登记计划值，供昵称与时间协调恢复。
            target.setMinimumWidth(fit.minWidth); // 使用通用最小宽度，不覆盖文字控件原有的字符数模式。
        }
        if (shallow) { // 只有真正缺失底部空间时才触发内距变化。
            oldBottom = target.getPaddingBottom(); // 记录进入本次时间适配之前的底部内距。
            writtenBottom = desired; // 在调用宿主前记录计划值，异常清理也只回退本次写入。
            pad(target, writtenBottom); // 保留其他三侧与内距方向，仅补齐本次缺少的部分。
        }
    }

    private static void pad(View target, int bottom) { // 只改变物理下内距，其他边沿用当前值。
        if (target.isPaddingRelative()) target.setPaddingRelative(target.getPaddingStart(), target.getPaddingTop(), target.getPaddingEnd(), bottom); // 保留相对内距的方向语义。
        else target.setPadding(target.getPaddingLeft(), target.getPaddingTop(), target.getPaddingRight(), bottom); // 物理内距不因系统文字方向而对调。
    }

    private void hide(View target) { // 仅移除当前时间，不清空昵称或其他模块的图形。
        if (!added) return; // 尚未加入覆盖层时不去创建空覆盖层。
        target.getOverlay().remove(this); // 按实例精确移除，不重挂控件。
        added = false; // 后续布局恢复空间时允许重新显示。
    }

    @Override // 作为交给主绑定端的幂等清理句柄。
    public void run() { // 重绑之前先使旧通知失效，再恢复本实例修改的尺寸。
        if (closed) return; // 同一旧句柄不能撤销新一轮的样式。
        closed = true; // 即使回调已经出队也不能再次绘制。
        label = ""; // 生命周期结束后不在句柄中保留显示值。
        View target = owner.get(); // 取出仍存活的背景控件以便解除监听。
        TextView body = source.get(); // 单独处理曾经注册过的后代正文。
        owner.clear(); // 清除句柄的背景索引。
        source.clear(); // 清除句柄的正文索引。
        if (body != null && body != target) body.removeOnLayoutChangeListener(this); // 正文与背景相同时仅由下方移除一次。
        if (target == null) return; // 背景已经回收时没有待还原的宿主尺寸。
        target.removeOnLayoutChangeListener(this); // 恢复尺寸前先断开监听，防止触发旧逻辑。
        if (pill != null) target.removeOnAttachStateChangeListener(this); // 重绑后旧媒体不能在下次挂窗时重新出现。
        cancel(target); // 和临时离窗共用任务取消，过期通知还会被关闭标记拦住。
        hide(target); // 不触碰任何其他覆盖图形。
        try { // 只还原仍然等于本轮写入值的下内距。
            if (oldBottom >= 0 && target.getPaddingBottom() == writtenBottom) pad(target, oldBottom); // 只撤回仍符合实际写入值的底距，包括引用的部分补差。
        } finally { // 即便自定义控件拒绝内距恢复也继续检查最小宽度。
            if (oldMinimum >= 0 && target.getMinimumWidth() == fit.minWidth) target.setMinimumWidth(oldMinimum); // 撤销短句宽度下限，避免复用行沿用旧宽度。
        }
    }

    @Override // 在目标覆盖层上用现成的边界和画笔绘制。
    public void draw(Canvas canvas) { // 绘制不分配字形或时间串，媒体容器只复核按钮是否在定位后出现。
        Rect box = getBounds(); // 直接复用系统提供的图形边界。
        if (closed || box.isEmpty()) return; // 不绘制已解绑或尚未完成定位的时间。
        if (pill != null) { // 只有媒体需要深色圆角底。
            View target = owner.get(); // 只在绘制媒体时临时获取目标，不持有窗口。
            if (target == null || !target.isAttachedToWindow()) return; // 已离窗或已回收的目标不绘制旧时间。
            try { // 播放控件可能未改变外框尺寸就从隐藏切换为可见。
                if (target instanceof ViewGroup group && blocked(group, box.left, box.top, box.width(), box.height(), 0)) { // 先保护这帧新出现的控件，再重新选择角落。
                    enqueue(); // 回到界面队列处理定位，避免在绘制期间修改覆盖层。
                    return; // 本帧不在按钮上画字。
                }
            } catch (RuntimeException | LinkageError ignored) { // 自绘控件无法给出可靠交互边界时不干扰宿主渲染。
                return; // 本次跳过，不向日志写入控件或显示内容。
            }
            float radius = compact ? Math.min(2f * thin, box.height() / 2f) : box.height() / 2f; // 小字框缩减圆角，四端数字仍有足够对比底色。
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, pill); // 底板严格限制在本标记的边界内。
        }
        canvas.drawText(label, box.exactCenterX(), box.top + baseline, ink); // 统一按测量时的基线与水平中心绘制本地时分。
        if (!reportedDraw) { // 仅在画布已接受绘制后报告，注册覆盖层不能算成功。
            reportedDraw = true; // 后续帧与其他行都不再重复报告。
            report("气泡时间标记已完成首次绘制。"); // 固定状态不包含实际时分或消息属性。
        }
    }

    private static void report(String status) { // 只接受本类去重的固定脱敏诊断。
        try { // 日志通道故障不能中断宿主绘制或撤销有效的布局。
            TotEntry.log(status); // 使用模块统一日志入口，不附加时间戳或控件信息。
        } catch (RuntimeException | LinkageError ignored) { // 日志不可用时直接跳过，不转发异常内容。
        }
    }

    @Override // 按系统传入的整体透明度同步更新两支画笔。
    public void setAlpha(int alpha) { // 媒体圆底额外保留原有半透明比例。
        ink.setAlpha(alpha); // 文字应用外部指定的透明度。
        if (pill != null) pill.setAlpha(166 * alpha / 255); // 圆底最大透明通道维持十六进制 A6。
        invalidateSelf(); // 只刷新本图形，不请求重新测量。
    }

    @Override // 向系统返回当前整体透明度。
    public int getAlpha() { // 文字画笔保存未经底板折减的值。
        return ink.getAlpha(); // 避免系统复原透明度时误用圆底比例。
    }

    @Override // 将外部滤镜限制在本实例内部。
    public void setColorFilter(ColorFilter filter) { // 传入空值时同样可以清除滤镜。
        ink.setColorFilter(filter); // 只调整时间文字的绘制效果。
        if (pill != null) pill.setColorFilter(filter); // 媒体圆底与文字同步处理。
        invalidateSelf(); // 刷新图形而不改变视图尺寸。
    }

    @Override // 满足旧版 Drawable 的透明度查询契约。
    public int getOpacity() { // 圆角外侧和字形之间存在透明像素。
        return PixelFormat.TRANSLUCENT; // 不能将整个矩形标记成不透明区域。
    }
}
