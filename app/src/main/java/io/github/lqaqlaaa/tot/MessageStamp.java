package io.github.lqaqlaaa.tot; // 时间标记只供同包的气泡绑定端使用。

import android.graphics.Canvas; // 绘制整块时间，图内层和独立行层复用同一画布契约。
import android.graphics.Color; // 仅媒体深色底板固定使用白字。
import android.graphics.ColorFilter; // 接收系统对独立图形设置的滤镜。
import android.graphics.Paint; // 分开测量和绘制时间字形与媒体底板。
import android.graphics.PixelFormat; // 声明整个覆盖图形并非不透明矩形。
import android.graphics.Rect; // 复用当前图形的像素边界。
import android.graphics.drawable.Drawable; // 每次绑定新建一个与背景无关的时间图形。
import android.graphics.drawable.LayerDrawable; // 识别气泡适配器创建的单层背景。
import android.os.Looper; // 不在非界面线程操作宿主视图。
import android.text.Layout; // 从现成排版中查询末行几何和段落方向。
import android.util.DisplayMetrics; // 使用当前窗口的密度与字号配置。
import android.util.TypedValue; // 让系统按实际字体缩放换算时间字号。
import android.view.View; // 在承担背景的控件上添加可撤销的覆盖图形。
import android.view.ViewGroup; // 检查宿主是否已经固定了控件尺寸。
import android.view.ViewParent; // 仅沿正文和媒体的本行父链核实归属与坐标。
import android.widget.Button; // 避开媒体中可见的标准操作按钮。
import android.widget.ImageButton; // 图标按钮同样不能被时间圆底遮挡。
import android.widget.ProgressBar; // 避开播放器进度、拖动条和加载控件。
import android.widget.TextView; // 仅使用标准控件的布局和内距接口。
import java.lang.ref.WeakReference; // 解绑句柄不应保活宿主视图或页面。
import java.time.ZoneId; // 每次绑定重新获取设备本地时区。

final class MessageStamp extends Drawable implements View.OnLayoutChangeListener, View.OnAttachStateChangeListener, Runnable { // 每次绑定单独持有图形，媒体离窗暂停，实际重绑由返回的句柄清理。
    private static final Runnable NONE = () -> {}; // 未接管任何尺寸或监听器时也允许统一调用解绑。
    private static boolean reportedDraw; // 主线程只报告进程内第一次真正完成的时间绘制。
    private static boolean reportedSpace; // 空间不足单独去重，不记录每条消息的布局结果。
    private static boolean reportedMedia; // 仅提示首次图内及下方都无法安全放置，不输出位置和消息属性。
    private static boolean reportedFloat; // 独立浮框只在实际绘制后报告一次。
    private final WeakReference<View> owner; // 追踪本次绑定的背景控件，不持有全局界面引用。
    private final WeakReference<TextView> source; // 正文可以是控件自身、任意后代或空。
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG); // 每个标记独享抗锯齿文字画笔。
    private final Paint pill; // 只为媒体创建半透明深色圆底画笔。
    private final boolean reply; // 仅确认过的引用选择容器按子项实占空间排版，快速文字仍走原底带保护。
    private final boolean singleFace, sticker, outgoing; // 保护单表情和动画主体，发送侧窄框按物理右端对齐。
    private final int mediaEdge, mediaBottom; // 图内须保留完整侧距和视频控制带，不能挪用到图外。
    private final int floatingGap, growthLimit; // 独立框上下净距和整行单次可补的最大像素数。
    private final int controlLimit; // 辅助辨认自绘小按钮，避免覆盖操作控件。
    private final Rect probe; // 复用同一矩形检查媒体内和本行同级控件的边界。
    private int baseline; // 基线仅在绑定时按完整时间测量，不再为小图挤压字形。
    private final StampFit fit; // 保存按本次字形和边距计算的绝对尺寸。
    private final Runnable refresh = this::place; // 保留同一个回调实例，重绑前可以移除尚未执行的任务。
    private String label; // 仅保留所选格式生成的显示串，解绑时释放。
    private boolean queued; // 合并同一次布局中父子控件的重复通知。
    private int pendingRetries; // 正文未就绪时仍只补投两帧，不与媒体纠偏共享次数。
    private final Runnable afterFrame = () -> { // 动画回调早于本帧布局，不能在这里直接使用旧尺寸。
        queued = false; // 先释放本轮占位，让普通定位任务接替它。
        enqueue(); // 经控件消息队列等当前帧遍历结束后再检查布局，解绑后不会重新入队。
    };
    private boolean adjusted; // 仅正文每次绑定最多改一次尺寸，媒体按独立的挂窗额度处理。
    private static final int MAX_ROW_WRITES = 2; // 媒体首次留位后再允许一次纠偏；撤回、绘制和布局通知都不补充额度。
    private int rowWrites, sampleChecks, transitionChecks; // 分别限制写底距、跨帧验证和等待入场动画的次数。
    private int sampleBottom = -1, samplePadding; // 记录候选槽底和原行内距，负槽底表示还没有稳定样本。
    private WeakReference<View> mounted; // 指向实际安装图形的控件，可能是气泡、媒体或本条消息行。
    private WeakReference<ViewGroup> rowRef, slotRef; // 只在尝试下方浮框时观察同一消息行和气泡槽。
    private int oldRowBottom = -1, writtenRowBottom; // 与正文底距分开记录，撤回时须仍为本次写入值。
    private int rowBefore, widthBefore, heightBefore; // 申请前跨帧比较行高和媒体双轴，写入后冻结为防挤压基线。
    private boolean closed; // 拒绝解绑后的迟到通知和重复清理。
    private int oldMinimum = -1; // 只有实际提高过最小宽度才记录原值。
    private int oldBottom = -1; // 只有实际增加过下内距才记录原值。
    private int writtenBottom = -1; // 记住实际写入的绝对底距，引用可能只补了部分差额。
    private int originalBody; // 在本次改动尺寸前记录可用正文高度，未知行框重测时不得缩水。

    static Runnable attach(View target, TextView body, long seconds, boolean outgoing, boolean night, boolean media, int right, int bottom) { // 传入已留好昵称空间的实际背景控件与物理像素预留。
        if (target == null || right < 0 || bottom < 0 || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 不能安全接管时不向其他线程或复用行投递绑定。
        MessageStamp stamp = null; // 便于注册中途失败时撤销已经完成的部分。
        try { // 时间换算或宿主控件不兼容时不得中断原生绑定。
            String value = MessageClock.format(seconds, ZoneId.systemDefault(), Appearance.current().clock); // 每次绑定按当前设置和设备时区生成本地时间。
            if (value == null) return NONE; // 禁用档或无效时间不触发测量、布局监听及任何尺寸写入。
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

    private MessageStamp(View target, TextView body, String value, boolean outgoing, boolean night, boolean media, int right, int bottom) { // 按完整标签一次测量，图内与下方浮框使用相同字号。
        owner = new WeakReference<>(target); // 避免调用方长期保存句柄时反向持有控件。
        source = new WeakReference<>(body); // 不在清理句柄中强持有普通正文。
        reply = !media && body == null && MediaStyle.replyTarget(target); // 现有入口也会为空正文的快速文字调用，必须按已知引用外层区别处理。
        singleFace = media && (faceSurface(target) || "com.tencent.qqnt.aio.widget.SelectableLinearLayout".equals(target.getClass().getName())); // 可点击时锚定表情本体，否则锚定选择框；普通文字不参与。
        View image = media && target instanceof android.widget.RelativeLayout ? target.findViewById(MediaAnchor.STICKER_IMAGE) : null; // 按 MediaAnchor 的动画主图编号在本次外框内复核。
        sticker = image != null && image.getParent() == target && "com.tencent.qqnt.aio.anisticker.view.AniStickerLottieView".equals(image.getClass().getName()); // 只认可直属动画本体，不凭编号豁免其他操作控件。
        this.outgoing = outgoing; // 窄图下方的时间从消息所在侧向行内延展。
        label = value; // 保留完整显示串，不保存原始时间戳或宿主消息对象。
        DisplayMetrics metrics = target.getResources().getDisplayMetrics(); // 以目标所在窗口而不是模块设置页为准。
        float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, metrics); // 时间用十一缩放像素，兼容系统非线性字号。
        if (!Float.isFinite(size) || size <= 0f || size > View.MEASURED_SIZE_MASK) throw new IllegalArgumentException(); // 无效字号不能送入字形测量。
        ink.setTextSize(size); // 实际绘制与宽高计算共用同一画笔。
        ink.setTextAlign(Paint.Align.CENTER); // 在整数像素外框中心绘制，避免向右挤占预留。
        ink.setColor(media ? Color.WHITE : HostPalette.ink(Appearance.current().fill(outgoing, night))); // 文字和引用按实际自定义底色选黑白，媒体仍为深底白字。
        pill = media ? new Paint(Paint.ANTI_ALIAS_FLAG) : null; // 普通时间完全透明打底，不修改原背景。
        if (pill != null) pill.setColor(0xA6000000); // 半透明黑底保证图片亮部也能看清白字。
        mediaEdge = right; // 视频和图片的通常上边留白均取侧边值，不把底部控制带复制到顶部。
        mediaBottom = bottom; // 保留调用方提供的完整视频安全带，不允许缩小控制区。
        growthLimit = Math.max(1, Math.round(32f * metrics.density)); // 行增高硬上限为三十二密度像素，超大字号也不例外。
        int thin = Math.max(1, Math.round(metrics.density)); // 引用文字最少留一物理像素的纵向净距。
        controlLimit = Math.max(1, Math.round(56f * metrics.density)); // 小型可点击控件也可能不是标准按钮，不能误判整张大图为按钮。
        probe = media ? new Rect() : null; // 仅媒体需要反复检查布局中的控件边界。
        int side = media ? Math.round(5f * metrics.density) : 0; // 为媒体圆底两端各留五个密度像素。
        int edge = Math.max(1, Math.round(2f * metrics.density)); // 垂直留白至少一像素，避免紧贴上一行。
        floatingGap = edge; // 图外独立框与气泡底部、下一行之间分别留出净空。
        int vertical = media ? edge : 0; // 只将媒体圆底上下内距计入图形高度。
        Paint.FontMetricsInt font = ink.getFontMetricsInt(); // 用实际字形升降部确定基线而非写死行高。
        baseline = vertical - font.ascent; // 基线从上内距向下移动一个升部高度。
        int width = (int) Math.ceil(ink.measureText(label)) + 2 * side; // 向上取整覆盖分数像素的最后一位数字。
        int height = baseline + font.descent + vertical; // 末尾降部和下内距都落在图形内。
        if (reply) { // 引用按当前完整标签的实际字形高度测量，不为字体未使用的升降部撑高外框。
            Rect digits = new Rect(); // 仅在绑定时获取一次当前时间的字形纵向范围。
            ink.getTextBounds(label, 0, label.length(), digits); // 仅测量模块生成的时间串，不读取宿主文本。
            if (!digits.isEmpty()) { // 某些字体无法给出可靠字形时仍使用原始字体度量。
                baseline = 1 - digits.top; // 上沿多留一个抗锯齿像素。
                height = digits.height() + 2; // 下沿同样留一个像素而非整段字体降部。
            }
            if (target.getBackground() instanceof LayerDrawable frame && frame.getNumberOfLayers() == 1) bottom = Math.max(bottom, frame.getLayerInsetBottom(0) + thin); // 外距缩小时仍不把时间画进底板以外的透明区域。
            right = Math.min(right, Math.max(target.getPaddingRight(), Math.round((outgoing ? 10f : 4f) * metrics.density))); // 采用引用本身更紧凑的边距，同时避开发送侧尾尖和圆角。
        }
        int gap = media ? 0 : Math.max(1, Math.round((reply ? 4f : 6f) * metrics.density)); // 引用同行保留四密度像素，普通文字仍保留六密度像素。
        fit = StampFit.of(media ? right : target.getPaddingLeft(), right, bottom, width, height, gap, media ? 0 : reply ? thin : edge); // 引用仅额外保留窄净距，普通正文的原测量条件不变。
    }

    private static boolean faceSurface(View view) { // 与 MediaAnchor 的纯单表情绘制面契约一致，无需读取文字或跨度。
        return view instanceof TextView && view.getId() == MediaAnchor.FACE_TEXT && "com.tencent.qqnt.aio.widget.AIOMsgTextView".equals(view.getClass().getName()); // 编号和完整类型同时吻合才可按表情本体处理。
    }

    @Override // 监听器只合并通知，不在宿主布局调用栈内申请二次测量。
    public void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) { // 父子坐标最终以背景控件为准。
        if (pill != null) { // 媒体重新布局后不能继续使用旧的按钮位置和圆底边界。
            if (closed || !view.isAttachedToWindow()) return; // 离窗期间不积累过期任务。
            if (mounted != null && (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom)) setBounds(0, 0, 0, 0); // 主体、槽位或行移动时先停画旧位置，等统一定位。
        }
        enqueue(); // 延后至本轮父子位置都确定再查询末行或验证媒体安全角落。
    }

    @Override // 首次挂窗和列表缓存行重新上屏都需要定位，未发生重绑也不能丢时间。
    public void onViewAttachedToWindow(View view) { // 只为媒体目标注册这个回调。
        if (closed || view != owner.get()) return; // 过期绑定不能对复用行重新投递。
        rowWrites = 0; // 只有真正重新挂窗才允许新一轮留位，不能由自己的重排恢复额度。
        sampleChecks = 0; // 新窗口可以重新确认媒体尺寸。
        transitionChecks = 0; // 新的入场动画独立获得有限的延时复核机会。
        sampleBottom = -1; // 不沿用离窗前的候选坐标。
        enqueue(); // 等待挂窗后的实际布局，真实尺寸通知仍会独立触发。
    }

    @Override // 临时离窗不同于重绑，仍保留同一绑定的布局监听。
    public void onViewDetachedFromWindow(View view) { // 只撤掉本次注册的任务和覆盖图形。
        if (closed || view != owner.get()) return; // 忽略旧实例或已被最终清理的回调。
        cancel(view); // 释放队列占位，避免下次上屏因旧任务未执行而无法定位。
        try { // 离窗时不让独立行底距和覆盖层遗留给复用缓存。
            try { // 覆盖层异常时也须释放额外的行监听和底距。
                hide(); // 从上次真实安装的图层移除，而非默认从媒体移除。
            } finally { // 归还本轮已写尺寸，不在离窗期间安排重试。
                releaseRow(); // 丢弃候选几何并解除本次浮框与原行的关联。
            }
        } catch (RuntimeException | LinkageError ignored) { // 自定义视图清理异常不能传回宿主的离窗流程。
            setBounds(0, 0, 0, 0); // 停用残留图形，避免旧标记遮挡下一次绑定。
        }
    }

    private void cancel(View target) { // 暂停和最终清理共用同一对回调对象。
        target.removeCallbacks(refresh); // 同步取消已排队的定位。
        target.removeCallbacks(afterFrame); // 下一帧和延时动画复核使用同一回调，离窗和解绑时一并取消。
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

    private boolean retryMedia(View target, boolean transition) { // 只从布局外的定位任务调用，重试期间不显示已失效的浮框。
        hide(); // 首次等待或暂时失去可信父链时，不让旧坐标挡住当前内容。
        if (closed || !target.isAttachedToWindow()) return false; // 已离窗或已解绑的任务不再进入界面队列。
        if (transition) { // 透明度和矩阵恢复不一定引发布局，因此还需独立的延时检查。
            sampleBottom = -1; // 动画前的几何不能证明恢复后已经稳定。
            if (oldRowBottom >= 0) releaseRow(); // 父链不可用期间不保留未经复核的增高，先按所有权退回原底距。
            if (transitionChecks >= 7) return false; // 长期隐藏、变换或未挂好时停止主动轮询。
            if (queued) return true; // 已有同一目标的待执行复核，不再重复排队。
            long delay = Math.min(160L, 16L << transitionChecks); // 逐次延长间隔，单次最多等待一百六十毫秒，不阻塞主线程。
            transitionChecks++; // 先消费延时次数，布局通知不重置计数。
            queued = true; // 动画等待与普通定位共用同一队列占位。
            target.postOnAnimationDelayed(afterFrame, delay); // 动画结束即使没有重排，也会回到布局后的普通定位任务。
        } else { // 等媒体尺寸适配或旧底距撤回完成，不对每次布局反复发起测量。
            if (sampleChecks >= 8) return false; // 连续改变尺寸时停止自行追帧，后续只响应真实事件。
            sampleChecks++; // 只消耗检查次数，不动实际增高额度。
            defer(target); // 下一帧遍历结束后用新几何复核，避免同一帧重复采样。
        }
        return true; // 仅表示已经安排复查，不能据此报告已绘制。
    }

    private boolean resized() { // 正文留位失败或尚未完成重测时，检查是否真的改过尺寸。
        return oldMinimum >= 0 || oldBottom >= 0; // 媒体走独立的撤回逻辑，不因临时零尺寸关闭整次绑定。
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
                if (pill != null) { // 媒体第一帧或缩放中可能短暂没有有效尺寸。
                    if (!retryMedia(target, true) && rowRef != null) releaseRow(); // 有界等待结束后清掉额外监听，保留主体真实布局入口。
                    return; // 不能让正文超时分支永久关闭此媒体的重新定位。
                }
                if (pendingRetries < 2) { // 即使一直未就绪也不建立永久逐帧循环。
                    pendingRetries++; // 先扣除一次机会，不消耗独立的尺寸调整额度。
                    defer(target); // 跨帧重试，避免同一轮消息队列反复空转。
                } else if (resized()) { // 申请空间却始终没有可靠几何时归还原始尺寸。
                    run(); // 用原解绑逻辑只还原仍属于本次标记的宽度和底距。
                }
                return; // 未改尺寸的标记仍能响应后续真实布局，不再自行补投。
            }
            if (pill != null) { // 媒体只在可靠的本行空间内展示，允许尺寸适配完成后重新申请一次。
                if (!placeMedia(target, width, height)) { // 图内和独立框都没有安全位置，且没有安排后续复核。
                    hide(); // 重排中先停用已失效的图形，避免新画面被旧时间覆盖。
                    if (oldRowBottom >= 0) { // 留位后的实际行高或媒体尺寸未通过验证。
                        boolean changed = width != widthBefore || height != heightBefore; // 区分媒体尺寸纠偏与父层单纯拒绝增高。
                        releaseRow(); // 先归还还属于本次的旧底距，不能在其上叠加第二次申请。
                        if (changed && rowWrites < MAX_ROW_WRITES && retryMedia(target, false)) return; // 缩图后跨帧重取行高，等待新尺寸稳定再决定是否补差。
                    }
                    if (!reportedMedia) { // 区分目标已命中但无法安全绘制与没有识别到组件。
                        reportedMedia = true; // 只提示第一次，不记录具体媒介、时间或消息信息。
                        report("媒体时间暂时没有完整且避开控件的位置，等待尺寸变化后重试。"); // 不将失败解释为已经显示。
                    }
                }
                return; // 独立浮框不会进入正文的最小宽度和内距分支。
            }
            int desired = reply ? replyPadding(target, width, height) : fit.rowBottom; // 引用按实际占用求最低底距，普通正文保留原独立行要求。
            boolean free = fit.inside(width, height, target.getPaddingTop()) && (reply ? desired >= 0 && desired == target.getPaddingBottom() : clear(target, source.get(), width, height)); // 先保昵称和外边界，再验证对应内容是否会被遮挡。
            if (!free) { // 正文和时间不可重叠，不以缩小正文的方式换空间。
                hide(); // 若窗口变窄则先撤回旧位置的时间。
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

    private void show(View host, int left, int top, int width, int height) { // 仅操作本实例的覆盖图形，不增加会截获触摸的子视图。
        if (mounted != null && mounted.get() != host) hide(); // 在图内与行内切换时先从旧覆盖层精确移除。
        int x = left + host.getScrollX(); // 将水平可视位置换算到实际绘制宿主。
        int y = top + host.getScrollY(); // 纵向也只补偿实际宿主的滚动。
        setBounds(x, y, x + width, y + height); // 以完整字形和圆底设置绘制范围。
        if (mounted == null) { // 避免重复加入同一覆盖层。
            mounted = new WeakReference<>(host); // 先登记实际归属，即使宿主添加中途失败也能回收。
            host.getOverlay().add(this); // 独立图形不接管图片、表情和播放控件的点击。
        } else invalidateSelf(); // 已在正确覆盖层时仅重绘。
    }

    private boolean placeMedia(View target, int width, int height) { // 大图保留安全右下角；过小、表情或有控件遮挡时优先使用图外独立框。
        if (fit.mediaCorner(width, height, mediaEdge, mediaBottom, singleFace || sticker)) { // 使用与实际时间格式一致的完整宽高，不再压缩字形。
            int x = fit.x(width); // 图内保留调用方给出的物理右侧边距。
            int y = fit.y(height); // 视频的时长和进度带已从此定位中扣除。
            if (!(target instanceof ViewGroup group) || !blocked(group, x + target.getScrollX(), y + target.getScrollY(), fit.width, fit.height, 0)) { // 只在当前角落确实没有操作控件时绘制。
                if (rowRef != null) releaseRow(); // 媒体变大或遮挡消失后不再保留额外行高和外层监听。
                show(target, x, y, fit.width, fit.height); // 沿用原先大图上的白字深色底板。
                return true; // 图内已显示，无须借用行空间。
            }
        }
        return below(target, false); // 不在小图上换角硬塞；行也放不下时由调用方安全撤回。
    }

    private static ViewGroup bubbleSlot(View target) { // 只上溯本次媒体的真实父链，不扫描其他消息或向列表添加浮层。
        View node = target; // 从主代理已核实的媒体本体开始。
        for (int depth = 0; depth < 10; depth++) { // 限定包装层深度，异常视图树直接放弃。
            if (node.getVisibility() != View.VISIBLE || node.getAlpha() <= 0f || !node.getMatrix().isIdentity() || node.getHeight() <= 0 || node.getWidth() <= 0) return null; // 动画变换、隐藏或零尺寸不能作为下方净空依据。
            if (node.getId() == SenderHeader.BUBBLE_SLOT && node instanceof ViewGroup slot) return slot; // 只认可同一行模板的专用气泡槽。
            if (!(node.getParent() instanceof ViewGroup parent)) return null; // 父链断开时不猜测其他行或窗口。
            if ((long) node.getBottom() - parent.getScrollY() > parent.getHeight()) return null; // 子项溢出包装下沿时不能把槽底当成安全边界。
            node = parent; // 逐层核对直到命中实际内容槽。
        }
        return null; // 未知结构保留宿主原样。
    }

    private boolean below(View target, boolean drawing) { // 定位与绘制前复核使用同一几何规则；绘制中禁止写布局和安装监听。
        ViewGroup slot = bubbleSlot(target); // 独立框始终位于整块气泡槽下方，不进入图片的裁剪区。
        if (slot == null || !(slot.getParent() instanceof ViewGroup row) || !row.isAttachedToWindow() || !row.isLaidOut()) return !drawing && retryMedia(target, true); // 不可信父链先停画；只有定位任务可有限等待透明度或变换恢复。
        if (row.getScrollX() != 0 || row.getScrollY() != 0 || row.getChildCount() > 64) return false; // 不把滚动容器或异常复杂的外层误当静态消息行。
        if (rowRef == null && !drawing) { // 只有脱离绘制栈的定位任务可以订阅当前行。
            rowRef = new WeakReference<>(row); // 记录需要归还行内距和清除监听的精确对象。
            slotRef = new WeakReference<>(slot); // 即使主体尺寸不变，昵称也可能推动整块内容槽。
            row.addOnLayoutChangeListener(this); // 观察父级是否实际接受增高及后续行宽变化。
            if (slot != target) slot.addOnLayoutChangeListener(this); // 已观察媒体本体，不对同一对象重复注册。
        }
        if (rowRef == null || rowRef.get() != row || slotRef.get() != slot) return false; // 复用换行后不能把旧时间移植到新宿主。
        int padding = row.getPaddingBottom(); // 读取最新实际行底距，禁止用计划值冒充可用空间。
        if (oldRowBottom >= 0) { // 留过位的行还要核对尺寸所有权和重测结果。
            if (padding != writtenRowBottom || !StampFit.keptExtent(rowBefore, row.getHeight(), writtenRowBottom - oldRowBottom)) return false; // 外部覆盖或只接受部分增高时必须撤回。
            if (!StampFit.keptExtent(widthBefore, target.getWidth(), 0) || !StampFit.keptExtent(heightBefore, target.getHeight(), 0)) return false; // 不允许压缩原始媒体的任一轴来换时间位置。
        }
        int x = fit.floatingLeft(row.getWidth(), row.getPaddingLeft(), row.getPaddingRight(), slot.getLeft(), slot.getRight(), outgoing); // 窄媒体可向本行内侧借宽，完整保留标签。
        int desired = fit.floatingBottom(row.getHeight(), padding, slot.getBottom(), floatingGap, growthLimit); // 只补一行所需差值，不以当前内距为重复加法的基数。
        if (x < 0 || desired < 0 || slot.getBottom() < row.getPaddingTop()) return false; // 不使用无宽度、侵入顶部或超过增长上限的位置。
        int y = slot.getBottom() + floatingGap; // 整个底板从实际槽底下方开始，保证不压住画面。
        for (int i = 0; i < row.getChildCount(); i++) { // 仅查本行同级控件的几何，绝不读取文本、图片和消息属性。
            View sibling = row.getChildAt(i); // 每轮只取一个同级对象，不缓存宿主内容。
            if (sibling == slot || sibling.getVisibility() != View.VISIBLE) continue; // 已保护整个气泡槽，隐藏分支不占据当前画面。
            sibling.getHitRect(probe); // 统一使用父级物理坐标并包含控件变换。
            if (sibling.getId() == SenderHeader.AVATAR_SLOT && x < probe.right && x + fit.width > probe.left) return false; // 头像可能沿轨道移动，保留整列的水平范围。
            if (StampFit.overlaps(x, y, fit.width, fit.height, probe.left, probe.top, probe.right, probe.bottom)) return false; // 角标、状态、按钮等任意可见项都不能遮挡。
        }
        if (drawing) return desired == padding && mounted != null && mounted.get() == row && getBounds().left == x && getBounds().top == y; // 旧坐标失效只停画并交给队列重新定位。
        if (desired > padding) { // 原有空白不够时才等待尺寸稳定，能直接绘制的行不额外延迟。
            ViewGroup.LayoutParams params = row.getLayoutParams(); // 只读本行限制，保持媒体布局参数不变。
            if (oldRowBottom >= 0 || rowWrites >= MAX_ROW_WRITES || params == null || params.height != ViewGroup.LayoutParams.WRAP_CONTENT || row.isInLayout()) return false; // 已占用、额度耗尽、固定高度或布局栈内均禁止继续写。
            if (sampleBottom != slot.getBottom() || samplePadding != padding || rowBefore != row.getHeight() || widthBefore != target.getWidth() || heightBefore != target.getHeight()) { // 旧媒体和新外框可能分帧到达，首次或几何变化时先取样。
                sampleBottom = slot.getBottom(); // 槽底变化会改变浮框真实起点。
                samplePadding = padding; // 原底距被宿主改动时按新值重新计算差额。
                rowBefore = row.getHeight(); // 不以撤回旧留位前的行高充当新基线。
                widthBefore = target.getWidth(); // 采样当前实际宽度，不假设配置已经生效。
                heightBefore = target.getHeight(); // 记录同一时刻的高度，缩图时必须一起更新。
                return retryMedia(target, false); // 只在下一帧与样本一致时提交，连续变化也有硬上限。
            }
            hide(); // 新空间尚未通过重测，先撤掉旧时间。
            rowWrites++; // 只在确实准备写底距时计数，释放后仍保留本次消耗。
            oldRowBottom = padding; // 冻结稳定的原行下内距，撤销时只恢复这一侧。
            writtenRowBottom = desired; // 绝对值仍由原三十二密度像素上限和实际差额共同决定。
            pad(row, desired); // 只补原行绝对下内距，不触碰媒体、子控件和消息内容。
            defer(target); // 即使父级没有派发布局回调，下帧也将复核或撤回。
            return true; // 仅表示正在等重测，不在尚未确认的空间上绘制。
        }
        sampleBottom = -1; // 本次已具备绘制空间，下一次独立申请必须重新跨帧采样。
        show(row, x, y, fit.width, fit.height); // 用本行独立覆盖层完整显示，不越过行边界或拦截交互。
        return true; // 已找到足够空间，不改现有行高。
    }

    private void releaseRow() { // 切回图内、申请失败、离窗与重绑共用清理逻辑。
        ViewGroup row = rowRef == null ? null : rowRef.get(); // 仅对原行执行清理，不重新搜索当前父链。
        ViewGroup slot = slotRef == null ? null : slotRef.get(); // 即便插入位置已经改变也移除原槽监听。
        if (row != null) row.removeOnLayoutChangeListener(this); // 先停止行级回调，恢复内距不再触发本行旧任务。
        if (slot != null && slot != owner.get()) slot.removeOnLayoutChangeListener(this); // 主体自身的原始监听由最终解绑单独处理。
        if (oldRowBottom >= 0) { // 只对确实写过行内距的绑定验证恢复所有权。
            if (row != null && row.getPaddingBottom() == writtenRowBottom) pad(row, oldRowBottom); // 仍是本轮写入值才归还，禁止覆盖宿主后写的内距。
            else rowWrites = MAX_ROW_WRITES; // 宿主已接管或原行消失，不再尝试争夺该行空间。
            if (row != null && row.getPaddingBottom() != oldRowBottom) rowWrites = MAX_ROW_WRITES; // 自定义容器未接受还原时也不能在残留值上继续加高。
        }
        oldRowBottom = -1; // 解除本次占用，不重置已经消耗的写入额度。
        sampleBottom = -1; // 刚归还的节点还可能等待重排，不能直接接受旧样本。
        rowRef = null; // 切回图内后不再观察旧行。
        slotRef = null; // 对应槽引用也必须同时释放。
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
            if (album && child.getId() == MediaAnchor.ALBUM_COUNT && child instanceof TextView) return true; // 多图计数即使不可点击也要改用下方空白，不读取角标文字。
            if (album && child.getId() == MediaAnchor.ALBUM_PHOTO && child instanceof TextView) continue; // 多图画面由文字控件承载，带内距且可点也不是按钮。
            boolean surface = child.getWidth() >= parent.getWidth() && child.getHeight() >= parent.getHeight(); // 整块可点击预览面不是独立的播放按钮。
            if (!surface && (child instanceof TextView || child.isClickable() && child.getWidth() <= controlLimit && child.getHeight() <= controlLimit)) return true; // 保护其余文字标签和自绘小按钮，不读取标签内容。
            if (child instanceof ViewGroup nested) { // 继续检查播放器或网格内部的按钮，不扫描其他消息。
                if (!nested.getMatrix().isIdentity()) return true; // 复杂变换无法安全投影，改走图外检查。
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

    private void hide() { // 仅移除本次安装的时间图形，不清空其他覆盖层内容。
        if (mounted == null) return; // 尚未显示或已经移除时不访问控件。
        View host = mounted.get(); // 浮框安装在行上，其他时间安装在实际气泡或媒体上。
        if (host != null) host.getOverlay().remove(this); // 按图形实例在原宿主精确撤回。
        mounted = null; // 后续真实布局可在合适的图层重新显示。
    }

    @Override // 作为交给主绑定端的幂等清理句柄。
    public void run() { // 重绑之前先使旧通知失效，再恢复本实例修改的尺寸。
        if (closed) return; // 同一旧句柄不能撤销新一轮的样式。
        closed = true; // 即使回调已经出队也不能再次绘制。
        label = ""; // 生命周期结束后不在句柄中保留显示值。
        View target = owner.get(); // 取出仍存活的背景控件以便解除监听。
        TextView body = source.get(); // 单独处理曾经注册过的后代正文。
        if (target != null) cancel(target); // 先撤掉普通与延时任务，避免后续宿主图层清理异常留下待执行回调。
        try { // 即便媒体已经移出行根，也先撤回仍在行上的独立时间。
            hide(); // 移除本次真正注册的图形。
        } finally { // 图层撤销异常也须尝试归还本行空间。
            if (rowRef != null) releaseRow(); // 沿绑定快照移除两处外层监听和行内距。
        }
        owner.clear(); // 图层和原槽已解除，释放主体索引。
        source.clear(); // 清除句柄的正文索引。
        if (body != null && body != target) body.removeOnLayoutChangeListener(this); // 正文与背景相同时仅由下方移除一次。
        if (target == null) return; // 背景已经回收时没有待还原的宿主尺寸。
        target.removeOnLayoutChangeListener(this); // 恢复尺寸前先断开监听，防止触发旧逻辑。
        if (pill != null) target.removeOnAttachStateChangeListener(this); // 重绑后旧媒体不能在下次挂窗时重新出现。
        try { // 只还原仍然等于本轮写入值的下内距。
            if (oldBottom >= 0 && target.getPaddingBottom() == writtenBottom) pad(target, oldBottom); // 只撤回仍符合实际写入值的底距，包括引用的部分补差。
        } finally { // 即便自定义控件拒绝内距恢复也继续检查最小宽度。
            if (oldMinimum >= 0 && target.getMinimumWidth() == fit.minWidth) target.setMinimumWidth(oldMinimum); // 撤销短句宽度下限，避免复用行沿用旧宽度。
        }
    }

    @Override // 在目标覆盖层上用现成的边界和画笔绘制。
    public void draw(Canvas canvas) { // 绘制时不分配时间串；图内复查按钮，独立浮框复查本行真实位置。
        Rect box = getBounds(); // 直接复用系统提供的图形边界。
        if (closed || box.isEmpty()) return; // 不绘制已解绑或尚未完成定位的时间。
        if (pill != null) { // 只有媒体需要深色圆角底。
            View target = owner.get(); // 只在绘制媒体时临时获取目标，不持有窗口。
            if (target == null || !target.isAttachedToWindow() || mounted == null) return; // 离窗或失去安装凭证时不显示旧时间。
            try { // 控件可见性可能在没有外框尺寸变化时发生改变。
                boolean floating = mounted.get() != target; // 以真实图层区分本行独立框和图内时间。
                if (floating ? !below(target, true) : target instanceof ViewGroup group && blocked(group, box.left, box.top, box.width(), box.height(), 0)) { // 同级控件遮挡或旧坐标过期时先保消息。
                    enqueue(); // 在绘制栈外重新定位或归还不再可用的空间。
                    return; // 本帧不在消息或按钮上绘制旧时间。
                }
            } catch (RuntimeException | LinkageError ignored) { // 自绘控件无法给出可靠交互边界时不干扰宿主渲染。
                return; // 本次跳过，不向日志写入控件或显示内容。
            }
            float radius = box.height() / 2f; // 图内与行内保持相同的全高圆角底板。
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, pill); // 深底仅限于实际时间范围内。
        }
        canvas.drawText(label, box.exactCenterX(), box.top + baseline, ink); // 使用绑定时测得的完整时间和基线，不截断秒或上下午。
        if (pill != null && !reportedFloat && mounted != null && mounted.get() != owner.get()) { // 行层浮框要在真实绘制后才标记成功。
            reportedFloat = true; // 一次进程只记录首次成功，不逐行记录。
            report("媒体时间已在消息下方独立绘制。"); // 不附加聊天内容、时间或行坐标。
        }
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
