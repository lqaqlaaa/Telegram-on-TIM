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
import android.widget.TextView; // 仅使用标准控件的布局和内距接口。
import java.lang.ref.WeakReference; // 解绑句柄不应保活宿主视图或页面。
import java.time.ZoneId; // 每次绑定重新获取设备本地时区。

final class MessageStamp extends Drawable implements View.OnLayoutChangeListener, Runnable { // 由单个图形管理本次绑定，运行返回的句柄即解绑。
    private static final Runnable NONE = () -> {}; // 未接管任何尺寸或监听器时也允许统一调用解绑。
    private static boolean reportedDraw; // 主线程只报告进程内第一次真正完成的时分绘制。
    private static boolean reportedSpace; // 空间不足单独去重，不记录每条消息的布局结果。
    private final WeakReference<View> owner; // 追踪本次绑定的背景控件，不持有全局界面引用。
    private final WeakReference<TextView> source; // 正文可以是控件自身、任意后代或空。
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG); // 每个标记独享抗锯齿文字画笔。
    private final Paint pill; // 只为媒体创建半透明深色圆底画笔。
    private final int baseline; // 保存相对于时间图形顶边的文字基线。
    private final int mediaTop; // 媒体上边保留与下边相同的安全距离。
    private final StampFit fit; // 保存按本次字形和边距计算的绝对尺寸。
    private final Runnable refresh = this::place; // 保留同一个回调实例，重绑前可以移除尚未执行的任务。
    private String label; // 仅保留绘制所需的五个字符，解绑时释放。
    private boolean queued; // 合并同一次布局中父子控件的重复通知。
    private int pendingRetries; // 每次绑定共用两次布局未就绪的补投机会，真实布局通知不重置计数。
    private final Runnable afterFrame = () -> { // 动画回调早于本帧布局，不能在这里直接使用旧尺寸。
        queued = false; // 先释放本轮占位，让普通定位任务接替它。
        enqueue(); // 经控件消息队列等当前帧遍历结束后再检查布局，解绑后不会重新入队。
    };
    private boolean adjusted; // 每次绑定最多尝试一次尺寸调整，绝不在布局回调之间来回切换。
    private boolean added; // 只移除本实例真正添加的图形。
    private boolean closed; // 拒绝解绑后的迟到通知和重复清理。
    private int oldMinimum = -1; // 只有实际提高过最小宽度才记录原值。
    private int oldBottom = -1; // 只有实际增加过下内距才记录原值。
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
            if (!media && body != null && body != target) body.addOnLayoutChangeListener(stamp); // 后代独自移动或换行时也要更新位置。
            if (target.isLaidOut() && !target.isInLayout() && !target.isLayoutRequested()) stamp.place(); // 只换肤而不重新布局时也能直接显示。
            else stamp.enqueue(); // 等当前绑定及父子布局结束再决定是否需要留行。
            return stamp; // 调用方在下一次绑定之前运行本实例即可清理。
        } catch (RuntimeException | LinkageError ignored) { // 不输出时间、正文或可能包含业务信息的异常消息。
            if (stamp != null) stamp.run(); // 注册部分成功时同步撤销，不留下重绑回调。
            return NONE; // 失败后仍提供非空且可重复调用的解绑句柄。
        }
    }

    private MessageStamp(View target, TextView body, String value, boolean outgoing, boolean night, boolean media, int right, int bottom) { // 只在绑定时测量一次，不在绘制循环中分配时间字符串。
        owner = new WeakReference<>(target); // 避免调用方长期保存句柄时反向持有控件。
        source = new WeakReference<>(body); // 空正文与快速文字控件都走保守留行路径。
        label = value; // 只保留绘制用的时分，不保存原始时间戳或消息对象。
        DisplayMetrics metrics = target.getResources().getDisplayMetrics(); // 以目标所在窗口而不是模块设置页为准。
        float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, metrics); // 时间用十一缩放像素，兼容系统非线性字号。
        if (!Float.isFinite(size) || size <= 0f || size > View.MEASURED_SIZE_MASK) throw new IllegalArgumentException(); // 无效字号不能送入字形测量。
        ink.setTextSize(size); // 实际绘制与宽高计算共用同一画笔。
        ink.setTextAlign(Paint.Align.CENTER); // 在整数像素外框中心绘制，避免向右挤占预留。
        ink.setColor(media ? Color.WHITE : tint(target, outgoing, night)); // 媒体统一白字，普通时间按气泡明暗选色。
        pill = media ? new Paint(Paint.ANTI_ALIAS_FLAG) : null; // 普通时间完全透明打底，不修改原背景。
        if (pill != null) pill.setColor(0xA6000000); // 半透明黑底保证图片亮部也能看清白字。
        mediaTop = media ? bottom : 0; // 仅媒体使用对称贴边保护。
        int side = media ? Math.round(5f * metrics.density) : 0; // 为媒体圆底两端各留五个密度像素。
        int edge = Math.max(1, Math.round(2f * metrics.density)); // 垂直留白至少一像素，避免紧贴上一行。
        int vertical = media ? edge : 0; // 只将媒体圆底上下内距计入图形高度。
        Paint.FontMetricsInt font = ink.getFontMetricsInt(); // 用实际字形升降部确定基线而非写死行高。
        baseline = vertical - font.ascent; // 基线从上内距向下移动一个升部高度。
        int width = (int) Math.ceil(ink.measureText(label)) + 2 * side; // 向上取整覆盖分数像素的最后一位数字。
        int height = baseline + font.descent + vertical; // 末尾降部和下内距都落在图形内。
        int gap = media ? 0 : Math.max(1, Math.round(6f * metrics.density)); // 正文同行与时间保留六个密度像素的净距。
        fit = StampFit.of(media ? right : target.getPaddingLeft(), right, bottom, width, height, gap, media ? 0 : edge); // 左侧沿用实体内距，右下只使用调用方传入的预留。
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
        enqueue(); // 延后至本轮父子位置都确定再查询末行。
    }

    private void enqueue() { // 同一帧至多保留一份尚未处理的定位请求。
        View target = owner.get(); // 从弱引用取得当前仍存活的背景控件。
        if (target != null && !closed && !queued) queued = target.post(refresh); // 未成功入队时允许下一次真实布局再次通知。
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
            if (!target.isLaidOut() || target.isInLayout() || target.isLayoutRequested() || width <= 0 || height <= 0) { // 首次回调可能早于重排或只看到临时零尺寸。
                if (pendingRetries < 2) { // 即使一直未就绪也不建立永久逐帧循环。
                    pendingRetries++; // 先扣除一次机会，不消耗独立的尺寸调整额度。
                    defer(target); // 跨帧重试，避免同一轮消息队列反复空转。
                } else if (resized()) { // 已申请空间却一直得不到有效测量时，不能让正文长期承担额外内距。
                    run(); // 用原解绑逻辑只还原仍属于本次标记的宽度和底距。
                }
                return; // 未改尺寸的标记仍能响应后续真实布局，不再自行补投。
            }
            int top = pill == null ? target.getPaddingTop() : mediaTop; // 文字保护已有昵称，媒体保护上边缘。
            if (!fit.inside(width, height, top) || (pill == null && !clear(target, width, height))) { // 容纳不下或会覆盖正文时不强行绘制。
                hide(target); // 若窗口变窄则先撤回旧位置的时间。
                if (pill == null && !adjusted) { // 普通内容只有一次增加宽度和独立时间行的机会。
                    reserve(target, width); // 仅对约束允许的缺失尺寸申请留位。
                    if (resized()) { // 只在实际发起过尺寸调整后等待重测。
                        defer(target); // 即使父级保持原尺寸，也要核实一次最终可用空间。
                        return; // 重排中的临时不足不当作最终跳过来报告。
                    }
                }
                if (!reportedSpace) { // 固定尺寸、媒体或留位后仍放不下时才记录首次跳过。
                    reportedSpace = true; // 先标记，避免重复报告后续行或重入回调。
                    report("气泡时间标记空间不足，已跳过绘制以免遮挡内容。"); // 只解释跳过原因，不含时刻、内容或身份。
                }
                if (resized()) run(); // 重测仍放不下或挤压正文时立即撤销本次时间尺寸和回调，避免反复留位。
                return; // 从未改动尺寸的标记仍可等待将来空间恢复。
            }
            int x = fit.x(width) + target.getScrollX(); // 将物理右下角换到随目标滚动的绘图坐标。
            int y = fit.y(height) + target.getScrollY(); // 纵向同样补偿目标自身的滚动量。
            setBounds(x, y, x + fit.width, y + fit.height); // 只重新定位图形，不改动任何视图层级。
            if (!added) { // 每次从隐藏转为可见时只添加一次。
                target.getOverlay().add(this); // 独立覆盖图形不会抢占点击、长按、选区或宿主前景。
                added = true; // 记录清理时需要移除的本实例。
            } else invalidateSelf(); // 已挂载图形只刷新新位置，不再请求布局。
        } catch (RuntimeException | LinkageError ignored) { // 自定义控件不兼容时不将错误抛回主线程。
            run(); // 退出本次时间适配并撤回已经生效的改动。
        }
    }

    private boolean clear(View target, int width, int height) { // 判断时间矩形是否避开正文，绝不访问正文字符。
        TextView body = source.get(); // 只获取绑定时提供的标准控件，不扫描兄弟节点。
        Layout layout = body == null ? null : body.getLayout(); // 复用系统已建立的行布局，不自行读取或重排文本。
        int last = layout == null ? -1 : layout.getLineCount() - 1; // 只检查末行，长消息不逐行遍历。
        if (last < 0 || (body.getMaxLines() > 0 && last >= body.getMaxLines())) { // 引用、快速控件和超出显示行数的布局都不能依赖末行位置。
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

    private void reserve(View target, int width) { // 在布局栈外一次写完所有缺失尺寸。
        adjusted = true; // 先关闭调整入口，即使宿主重入或拒绝新尺寸也不反复申请布局。
        ViewGroup.LayoutParams params = target.getLayoutParams(); // 只读既有宽高限制，不修改父容器的布局参数。
        boolean narrow = width < fit.minWidth; // 极短句只扩至能放下时间，不按正文长度无限增宽。
        boolean shallow = target.getPaddingBottom() < fit.rowBottom; // 已有足够下内距时不缩减也不叠加。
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
            pad(target, fit.rowBottom); // 一次补齐整行，重新测量由控件自己的属性更新触发。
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
        target.removeCallbacks(refresh); // 同步取消尚未执行的延迟定位。
        target.removeCallbacks(afterFrame); // 一并取消等待下一帧的补投，避免旧绑定重新定位。
        hide(target); // 不触碰任何其他覆盖图形。
        try { // 只还原仍然等于本轮写入值的下内距。
            if (oldBottom >= 0 && target.getPaddingBottom() == fit.rowBottom) pad(target, oldBottom); // 若宿主已重新改写则尊重新值。
        } finally { // 即便自定义控件拒绝内距恢复也继续检查最小宽度。
            if (oldMinimum >= 0 && target.getMinimumWidth() == fit.minWidth) target.setMinimumWidth(oldMinimum); // 撤销短句宽度下限，避免复用行沿用旧宽度。
        }
    }

    @Override // 在目标覆盖层上用现成的边界和画笔绘制。
    public void draw(Canvas canvas) { // 不在每帧查询视图、时区或正文。
        Rect box = getBounds(); // 直接复用系统提供的图形边界。
        if (closed || box.isEmpty()) return; // 不绘制已解绑或尚未完成定位的时间。
        if (pill != null) { // 只有媒体需要深色圆角底。
            float radius = box.height() / 2f; // 半高圆角随字体缩放保持两端圆润。
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, pill); // 底板严格限制在本标记的边界内。
        }
        canvas.drawText(label, box.exactCenterX(), box.top + baseline, ink); // 统一按测量时的基线与水平中心绘制本地时分。
        if (!reportedDraw) { // 仅在画布已接受绘制后报告，注册覆盖层不能算成功。
            reportedDraw = true; // 后续帧与其他行都不再重复报告。
            report("气泡时间标记已完成首次绘制。"); // 固定状态不包含实际时分或消息属性。
        }
    }

    private static void report(String status) { // 仅接收本类的两条固定脱敏诊断。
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
