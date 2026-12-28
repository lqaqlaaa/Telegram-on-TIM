package io.github.lqaqlaaa.tot; // 仅在接收行内复用 TIM 的昵称和头像，不保存消息数据。

import android.graphics.Canvas; // 在本行气泡内直接绘制原生昵称，不制作图片副本。
import android.graphics.drawable.ShapeDrawable; // 复用系统覆盖图形和画笔，不给宿主插入额外子控件。
import android.os.Looper; // 只在主线程安装和撤销布局监听。
import android.text.Editable; // 仅履行监听接口的完成回调签名，不访问传入的文本缓冲区。
import android.text.TextWatcher; // 同步探针和本行延迟观察都只接收专用标签改写信号。
import android.view.View; // 使用原控件的父链、可见性和位置核对本行。
import android.view.ViewGroup; // 在模板的专用槽内识别唯一子项。
import android.view.ViewTreeObserver; // 等本次布局完成后再核对迟到的昵称及气泡边界。
import android.widget.FrameLayout; // TIM 4.1.0 两套行模板均预置独立的昵称槽和头像槽。
import android.widget.LinearLayout; // 限定原生主昵称所在的横排，排除其他文字。
import android.widget.TextView; // 只判断主昵称是否为空，不取出或复制字符。
import java.lang.ref.WeakReference; // 外部清理句柄不保活聊天窗口。

final class SenderHeader extends ShapeDrawable implements TextWatcher, View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener { // 每个接收组首独立观察自己的模板。
    private static final int TEMPLATE_LAYOUT = 0x7f09406e; // 用同一资源号识别行根本身或包装层内的原生行模板。
    private static final int NICK_SLOT = 0x7f092b38; // 原生气泡接在外槽下方，内移时同步收起外槽，避免重复显示。
    private static final int MAIN_NICK = 0x7f0902d3; // 同步探测与异步复核共同限定 MainNickNameBlock 的主标签。
    static final int AVATAR_SLOT = 0x7f0929a8; // 组中和组尾的原生头像外槽可以只有一像素高。
    private static final int AVATAR_CONTAINER = 0x7f090238; // 在头像槽的直接子项中定位承接点击和长按的原生外框。
    static final int AVATAR_IMAGE = 0x7f09023a; // 供同包代码识别头像外框内的原生图片控件。
    static final int BUBBLE_SLOT = 0x7f090e41; // 文字、引用和媒体共用的同级气泡外壳。
    private static int reported; // 每种固定诊断只输出一次，不按消息刷屏。
    private final ViewGroup row; // 昵称与气泡的共同模板，防止在其他行恢复旧控件。
    private final FrameLayout frame; // 预置外槽是等待原生横排加入的稳定锚点。
    private final View body, target, host; // 媒体用气泡外壳留位，正文和引用直接在实际背景层留位。
    private final boolean media; // 不给图片、播放面或表情本身添加内距。
    private final int gap; // 标题与正文间的独立净空。
    private final int[] point = new int[2]; // 只用于检查媒体相对外壳的位置，避免反复分配坐标数组。
    private ViewTreeObserver observer; // 挂窗期间才能复核隐藏槽内迟到的控件。
    private TextView watched, unconfirmed; // 区分当前观察对象和没有本次填充证据的复用对象，不保存内容。
    private int nativeVisibility = -1; // 非负表示本轮已接管昵称槽，零也是有效原值。
    private int originalTop, appliedTop = -1, titleTop; // 原始内距、本轮写值和标题起点，重排不重复累加。
    private int originalWidth, appliedWidth = -1; // 只有短正文需要增宽时才接管目标的最小宽度。
    private int originalHeight, appliedHeight = -1; // 为固定字号下限的控件保留原来的最小内容区。
    private int left, right, origin, contentHeight; // 记录标题左右留白、媒体横向偏移和原可用内容高度。
    private boolean dirty = true, added, broken, closed; // 分别标记需要重测、图形已安装、绘制失败和绑定失效。
    private boolean widthRetried; // 一次留位后至多再申请一次扩宽，父布局拒绝时不能循环阻塞全窗绘制。

    private static View direct(ViewGroup parent, int id) { // 不向引用卡、正文图标或其他子树递归猜测。
        View found = null; // 同一层只允许一个符合资源号的候选。
        for (int i = 0; i < parent.getChildCount(); i++) { // 只在当前模板或已核实的专用容器内查找。
            View child = parent.getChildAt(i); // 不访问业务标签、文字、图片或无障碍描述。
            if (child.getId() != id) continue; // 跳过并排的其他装饰。
            if (found != null || child.getParent() != parent) return null; // 重复标识和断开的父链都不可信。
            found = child; // 暂存候选，继续排除同级重复项。
        }
        return found; // 没有原生对象时不创建替身。
    }

    private static FrameLayout slot(View root, int id) { // 仅按本行结构查槽，预绑定阶段不检查可见性和尺寸。
        if (!(root instanceof ViewGroup group)) return null; // 没有行根时不向窗口扩大搜索。
        View host = group.getId() == TEMPLATE_LAYOUT ? group : group.findViewById(TEMPLATE_LAYOUT); // 行根外有包装时先定位原生 TemplateLayout。
        ViewGroup template = host instanceof ViewGroup parent ? parent : group; // 没有模板标识时仍只接受行根的直接槽位。
        View view = direct(template, id); // 原生头像、昵称和气泡是模板的平级子项。
        return view instanceof FrameLayout frame ? frame : null; // 未知槽型交回宿主处理。
    }

    static View nickname(View root) { // 返回稳定外槽，不要求原生横排已经插入或填充。
        FrameLayout frame = slot(root, NICK_SLOT); // XML 初始为 GONE，不能用可见性决定是否订阅布局。
        if (frame == null) report(1, "未找到本行原生昵称槽，保留 TIM 布局。"); // 区分缺少模板和等待异步填充。
        return frame; // 由调用方只在普通群接收组首交给 attach。
    }

    static View avatar(View root) { // 返回拥有原生点击和长按的外框，不在这里改变头像显示状态。
        FrameLayout frame = slot(root, AVATAR_SLOT); // 不按是否入窗、组尾槽高或隐身标记过滤。
        View shell = frame == null ? null : direct(frame, AVATAR_CONTAINER); // AIOAvatarContentComponent 把外框直接加入此槽。
        if (!(shell instanceof ViewGroup box) || !"com.tencent.mobileqq.aio.widget.AvatarContainer".equals(shell.getClass().getName())) return null; // 禁止把外层占位或徽标当成头像。
        View photo = direct(box, AVATAR_IMAGE); // 只验证图片控件身份，不提取图片数据。
        if (photo == null || !"com.tencent.mobileqq.aio.widget.CommonImageView".equals(photo.getClass().getName())) return null; // 异步创建未完成时允许头像栏稍后重查。
        return shell; // 包括组尾 INVISIBLE 的当前外框，是否使用由 AvatarRail 单独判定。
    }

    private static TextView label(FrameLayout frame) { // 每轮真实布局重新定位主昵称，不缓存上一轮的排版结果。
        TextView found = null; // 不能用群头衔、机器人标记或其他文字补位。
        for (int i = 0; i < frame.getChildCount(); i++) { // 原生横排没有固定资源号，按横排与主昵称共同识别。
            if (!(frame.getChildAt(i) instanceof LinearLayout line) || line.getOrientation() != LinearLayout.HORIZONTAL) continue; // 排除其他包装。
            View child = direct(line, MAIN_NICK); // MainNickNameBlock 只给主标签分配此资源号。
            if (!(child instanceof TextView name) || !"com.tencent.mobileqq.qqui.widget.AIONickTextView".equals(child.getClass().getName())) continue; // 不读取同排其他文字。
            if (found != null) return null; // 两个主标签交替期间不猜测归属。
            found = name; // 只向本行交付原生控件，由它自己绘制字体和遮罩。
        }
        return found; // 标签尚未插入时交给下一轮布局重新检查。
    }

    static Probe begin(View root) { // 在原生 Y1 开始前建立一次性探测，失败也返回可安全结束的对象。
        Probe probe = new Probe(); // 每个同步调用独享状态，不用全局索引保留行或标签。
        try { // 不允许宿主模板的异常打断原生绑定。
            if (!(root instanceof ViewGroup) || Looper.myLooper() != Looper.getMainLooper()) return probe; // 非界面线程或无行根时保持未启用状态。
            FrameLayout frame = slot(root, NICK_SLOT); // 只核对该行预置的昵称槽，不观察正文和引用卡。
            if (frame == null && root.findViewById(NICK_SLOT) != null) return probe; // 错型或重复槽不能当作尚未创建。
            TextView prior = frame == null ? null : label(frame); // 只有专用主昵称通过横排、资源号和类名检查后才允许监听。
            if (frame != null && prior == null && frame.findViewById(MAIN_NICK) != null) return probe; // 拒绝把歧义标签在绑定后变唯一误判成新建。
            probe.root = root; // 结束时必须在同一行重新定位槽位。
            probe.frame = frame; // 已存在的原生外槽若被替换，本轮信号即失效。
            probe.watched = prior; // 先保存原控件，以便监听注册中途失败时仍可移除。
            if (prior != null) prior.addTextChangedListener(probe); // 只监听已核实的原生主标签，不为未建标签安装全局观察。
            probe.active = true; // 注册完成才接受随后同步发生的变更，不接收注册时的回调。
        } catch (Throwable ignored) { // 原生方法异常或监听注册失败时都不输出控件和异常详情。
            probe.finish(); // 无论注册走到哪一步都先撤销可能已生效的监听。
        }
        return probe; // 调用方在 Y1 返回或抛错后均应首先执行 finish。
    }

    static final class Probe implements TextWatcher { // 只跨越一次同步 Y1，回调不读取字符或变更范围。
        private View root; // 仅用于结束时确认原行归属，清理时释放。
        private FrameLayout frame; // 记录同步调用之前的原生外槽身份，允许起初尚未创建。
        private TextView watched; // 保存实际注册监听的那个控件，换标签也必须从原对象移除。
        private boolean active, rewritten; // 仅保存探测是否有效和是否收到变更，不保留内容或长度。

        @Override // TextWatcher 要求实现的前置通知，不能据此判定已经填充。
        public void beforeTextChanged(CharSequence ignored, int start, int count, int after) { // 不读取旧字符、位置或数量。
        }

        @Override // 只使用变更事件本身，不比较新旧文字。
        public void onTextChanged(CharSequence ignored, int start, int before, int count) { // 不接触任何回调参数。
            if (active) rewritten = true; // 同步区间内一次或多次改写都只记为一个信号。
        }

        @Override // 完成回调不参与内容检查，最终非空状态由 finish 在控件上核验。
        public void afterTextChanged(Editable ignored) { // 不保留、不读取也不修改缓冲区。
        }

        View finish() { // 同步结束后只交付本轮确认新建或重填的当前主昵称，重复结束返回空。
            boolean valid = active; // 保留本次是否已成功启用，以区分失败清理与正常结束。
            active = false; // 先关闭信号入口，迟到的回调无法改变判断。
            TextView prior = watched; // 即使控件已被替换，也必须在原对象上解除监听。
            watched = null; // 先断开登记，防止重入清理对同一监听重复操作。
            try { // 所有提前返回和异常路径都经过下方引用清理。
                if (prior != null) prior.removeTextChangedListener(this); // 先移除监听，再检查原行是否仍然有效。
                if (!valid || root == null || Looper.myLooper() != Looper.getMainLooper()) return null; // 不向失效、重复或非主线程调用交付证据。
                FrameLayout current = slot(root, NICK_SLOT); // 从原行重新找槽，不信任已脱离父级的旧引用。
                if (current == null || (frame != null && current != frame)) return null; // 已有槽消失或换成别的槽时不能沿用旧信号。
                TextView name = label(current); // 重新核对唯一横排、原生主昵称类型及资源号。
                if (name == null || (name == prior && !rewritten)) return null; // 复用的旧标签必须有本轮改写事件，新出现的标签按对象身份确认。
                return name.length() == 0 ? null : name; // 只判定最终是否为空，拒绝仅清空的事件，不保存任何长度或字符。
            } catch (Throwable ignored) { // 清理或宿主查询异常都按未确认处理，不向 Y1 抛错。
                return null; // 信息不足时宁可保持隐藏，也不要显示上条消息的昵称。
            } finally { // 释放所有行级引用，即使宿主拒绝移除监听也只剩失效的空探测器。
                root = null; // 不保留消息行或其窗口。
                frame = null; // 不保留头像、昵称或气泡所在的模板分支。
                rewritten = false; // 本轮信号不得交给后续绑定复用。
            }
        }
    }

    static Runnable attach(View target, View nick, BubblePosition position, boolean night, boolean media, View fresh) { // 保留行级接口，只有本次同步重填的标签可直接解除旧值保护。
        if (target == null || position == null || position.joinTop() || Looper.myLooper() != Looper.getMainLooper()) return null; // 未具备组首挂接条件时不返回虚假的撤销句柄。
        if (!(nick instanceof FrameLayout frame) || frame.getId() != NICK_SLOT || !(frame.getParent() instanceof ViewGroup row)) return null; // 昵称槽尚未挂入模板时允许行级补查一次。
        View body = direct(row, BUBBLE_SLOT); // 使用真正的气泡分支，不要求内部文字或媒体与昵称直接同级。
        if (body == null || !ChatRows.contains(body, target) || direct(row, NICK_SLOT) != frame) return null; // 主体与昵称槽归属未确认时不标记成功，交由延迟核验。
        if (media && body == target) return null; // 媒体没有独立外壳时不得挤压原图来换取标题空间。
        SenderHeader binding = new SenderHeader(row, frame, body, target, night, media); // 组首独占一个覆盖图形和恢复句柄。
        WeakReference<SenderHeader> handle = new WeakReference<>(binding); // 由原生视图持有监听，行级清理只需弱句柄。
        try { // 安装中途失败时一并清理已安装的监听。
            target.addOnAttachStateChangeListener(binding); // 未上屏的行等真正入窗后再检查。
            row.addOnLayoutChangeListener(binding); // 外槽尚为 GONE 时，从模板取得迟到的布局通知。
            frame.addOnLayoutChangeListener(binding); // 原生横排重排后重新核对主标签。
            target.addOnLayoutChangeListener(binding); // 时间留位或短正文增宽后也要复核图形边界。
            if (media) body.addOnLayoutChangeListener(binding); // 媒体内层不变时外壳也可能重排。
            TextView initial = label(frame); // 在等待首帧前就监听标签，避免错过异步重填。
            if (initial == null && frame.findViewById(MAIN_NICK) != null) throw new IllegalStateException(); // 身份歧义不能当作未创建。
            if (initial != null && initial != fresh && initial.length() != 0) binding.unconfirmed = initial; // 即使可见也不主动绘制上一行可能遗留的值。
            binding.watch(initial); // 已存在的空标签也监听本轮改写。
            binding.observe(); // 已挂窗的局部重绑也要等待本轮布局。
        } catch (RuntimeException | LinkageError failure) { // 不能留下未交付撤销句柄的监听。
            binding.restore(); // 令已登记的旧回调失效。
            throw failure; // 由行装饰统一处理，不在此处输出异常内容。
        }
        return () -> { // 在宿主填写下一条消息之前撤销本次绑定。
            SenderHeader live = handle.get(); // 按绑定对象身份清理，不重新定位新行的装饰。
            if (live != null) live.restore(); // 已回收的绑定不再操作视图。
        };
    }

    private SenderHeader(ViewGroup row, FrameLayout frame, View body, View target, boolean night, boolean media) { // 构造时不改宿主布局。
        this.row = row; // 锁定两个分支的共同父级。
        this.frame = frame; // 外槽稳定存在，可等待主昵称异步插入。
        this.body = body; // 锁定气泡外壳，作为媒体留位和归属检查的锚点。
        this.target = target; // 以实际内容控件的挂接状态决定观察周期。
        this.media = media; // 区分正文内距和媒体外壳内距。
        host = media ? body : target; // 标题与腾出的空间必须在同一坐标系。
        gap = Math.max(1, Math.round(2f * target.getResources().getDisplayMetrics().density)); // 标题与正文间隔约两密度像素。
        getPaint().setColor(Appearance.current().fill(false, night)); // 同一组首的媒体标题底使用实际接收色，包括强制主题和单侧覆盖。
        getPaint().setAntiAlias(true); // 平滑媒体标题顶角。
    }

    private void watch(TextView next) { // 同一绑定只监听一个专用主昵称。
        if (watched == next) return; // 重排不叠加监听。
        if (watched != null) watched.removeTextChangedListener(this); // 防止旧对象替新标签提供填充证据。
        watched = next; // 先登记对象，安装中途失败也能撤销。
        if (next != null) next.addTextChangedListener(this); // 不监听正文和附加头衔。
        dirty = true; // 新对象不沿用旧测量。
    }

    @Override // 旧字符不能作为本行身份依据。
    public void beforeTextChanged(CharSequence ignored, int start, int count, int after) { // 不读取旧字符或变化范围。
    }

    private void confirmFill(boolean rewritten) { // 只响应当前主昵称重写或新控件加入，不按绘制帧回查持有者。
        try { // 异步确认是可选能力，不向原生文字回调传播异常。
            TextView name = watched; // 本次检查和回传必须使用同一个原生对象。
            if (closed || name == null || !sameRow() || label(frame) != name || name.length() == 0) return; // 拒绝解绑、换行、歧义标签和仅清空事件。
            if (name == unconfirmed && !rewritten) return; // 原有非空标签重新挂回不等于本轮填充，不能用它解除复用保护。
            if (name == unconfirmed) unconfirmed = null; // 仅在本行收到该标签非空改写时解除旧值保护。
            ChatRows.confirmName(target, name); // 只回传本次控件身份，使同一消息局部重绑可沿用确认，不传姓名或正文。
        } catch (RuntimeException | LinkageError ignored) { // 确认接口不可用时保留本次绘制和原有的防串行检查。
            report(128, "组首昵称的异步确认未能交回，局部重绑时仍需重新核验。"); // 固定诊断不输出控件、异常或业务信息。
        }
    }

    @Override // 只使用本轮真实改写信号处理非空旧标签异步替换。
    public void onTextChanged(CharSequence ignored, int start, int before, int count) { // 参数不进入字段、诊断或队列。
        if (closed || watched == null || Looper.myLooper() != Looper.getMainLooper()) return; // 不接受解绑后或后台线程的通知。
        confirmFill(true); // 趁当前重写事件仍属于本行就回传，避免预绘制之前发生局部重绑而丢失证据。
        dirty = true; // 同宽更新也要让旧绘制失效。
        target.postInvalidateOnAnimation(); // 外槽隐藏时主动唤醒实际气泡的预绘制核验。
    }

    @Override // 等原生控件处理完整个更新再复核。
    public void afterTextChanged(Editable ignored) { // 不读取、复制或修改编辑缓冲区。
    }

    private void observe() { // 复用窗口已有帧来核查迟到的控件，不主动制造轮询帧。
        if (closed || observer != null || !target.isAttachedToWindow()) return; // 不在离屏或已登记时重复订阅。
        observer = target.getViewTreeObserver(); // 观察器只属于本次挂接的窗口。
        observer.addOnPreDrawListener(this); // 等同级气泡和昵称都已完成布局再处理。
    }

    private void unobserve() { // 离窗和最终清理都要解除窗口引用。
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this); // 已销毁的窗口不再接收操作。
        observer = null; // 允许下一轮真实布局重新登记。
    }

    @Override // 未重绑而再次进入窗口时仍需核验位置。
    public void onViewAttachedToWindow(View view) { // 不使用离屏前的尺寸。
        observe(); // 合并到新窗口的下一次预绘制。
    }

    @Override // 临时离屏不等于已经绑定其他消息。
    public void onViewDetachedFromWindow(View view) { // 立即释放旧窗口引用。
        undo(this::unobserve); // 回屏后再登记，重绑则由外部清理句柄解除全部监听。
        release(); // 离屏缓存不得携带标题图形或额外内距。
    }

    @Override // 多次布局只按绘制前最后一次几何重测。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不在布局中途申请空间。
        if (added && (l != ol || t != ot || r != or || b != ob)) dirty = true; // 首次留位后直接复核实测结果，稳定滚动不反复重测。
    }

    private boolean sameRow() { // 每次接管和绘制都核对两个同级槽及目标父链。
        return frame.getParent() == row && body.getParent() == row && direct(row, NICK_SLOT) == frame && direct(row, BUBBLE_SLOT) == body && ChatRows.contains(body, target); // 不向其他行借用标签。
    }

    private boolean usable(TextView name) { // 只接管最外槽，尊重 TIM 对子控件的显隐设置。
        return name != null && name != unconfirmed && name.length() > 0 && name.getVisibility() == View.VISIBLE && name.getAlpha() > 0f && name.getParent() instanceof LinearLayout line && line.getParent() == frame && line.getVisibility() == View.VISIBLE && line.getAlpha() > 0f && frame.getAlpha() > 0f; // 空值、透明态及断链都不能参与绘制。
    }

    private void pad(int top) { // 只写顶边，其他三边取当前值，兼容时间层调整底距。
        if (host.isPaddingRelative()) host.setPaddingRelative(host.getPaddingStart(), top, host.getPaddingEnd(), host.getPaddingBottom()); // 保留起止方向语义。
        else host.setPadding(host.getPaddingLeft(), top, host.getPaddingRight(), host.getPaddingBottom()); // 保留物理方向语义。
    }

    private boolean measureTitle(int available) { // 外槽收起后独立测量原生标签，解决横排权重项量成零宽的问题。
        if (available <= 0 || available > 0x00FFFFFF || frame.getVisibility() != View.GONE) return false; // 不能改动仍在原位显示的标签或构造溢出规格。
        TextView name = watched; // 只用控件测量，不提取姓名。
        name.forceLayout(); // 同宽重填也要让原生控件重新排版。
        name.measure(View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); // 限制可见宽度，字号和省略策略仍由 TIM 决定。
        int width = name.getMeasuredWidth(), height = name.getMeasuredHeight(); // 读取本轮原生像素框。
        if (width <= 0 || width > available || height <= 0 || height > 0x00FFFFFF) return false; // 不绘制零宽、越界或无效行高的标签。
        name.layout(0, 0, width, height); // 只在隐藏槽内完成自身布局，不改变参数、父级和文字。
        return name.getLayout() != null && name.getLineCount() == 1 && name.getWidth() == width && name.getHeight() == height; // 不画无排版或跨多行的半个标题。
    }

    private int safeWidth() { // 只把本行确实空出的水平空间用于标题，不改变媒体尺寸。
        int current = target.getWidth(); // 现有宽度是可沿用的基线，不主动压缩正文。
        if (media) return current; // 不能为了昵称增宽图像、视频或表情的外壳。
        int span = row.getWidth() - row.getPaddingLeft() - row.getPaddingRight(); // 先扣除模板自身不可用的两侧内距。
        if (span <= current || span > 0x00FFFFFF) return current; // 无余量或无可靠尺寸时只在原宽内测量。
        row.getLocationInWindow(point); // 从本行窗口坐标计算内容区起点，兼容嵌套包装。
        int start = point[0] + row.getPaddingLeft(); // 物理左边扣除模板内距，不从头像槽起点猜测。
        target.getLocationInWindow(point); // 读取真实背景起点，排除头像和前置控件已占空间。
        int x = point[0] - start; // 转为与模板内容区同一坐标系的水平位置。
        if (x < 0 || x > span - current) return current; // 已有越界时不新增宽度。
        int free = row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? x : span - x - current; // 接收侧从布局起始端向另一侧扩展。
        int limit = Math.min(span * 3 / 4, current + free - 4 * gap); // 不超过行内容区四分之三，并在对侧保留约八密度像素。
        return Math.max(current, limit); // 原先已经更宽的正文不因标题被迫缩窄。
    }

    private boolean widen() { // 仅在标签已经通过单行测量后申请它实际需要的最小宽度。
        int needed = left + watched.getWidth() + right; // 使用原生文字框和两侧安全间距，不读取字符。
        int current = host.getMinimumWidth(); // 时间层可能先于本次异步填充接管宽度下限。
        if (media || needed <= host.getWidth() || needed <= current) return false; // 已满足或已有同等请求时不重复改变布局。
        if (appliedWidth >= 0 && current != appliedWidth) return false; // 其他层后来接管了下限，不能用本轮旧基线覆盖它。
        if (appliedWidth < 0) originalWidth = current; // 再次扩宽也必须还原到首次写入前，而不是中间值。
        appliedWidth = needed; // 先记录最后写值，失败清理只撤回仍属于本轮的修改。
        ChatRows.width(target, needed); // 与行装饰共用宽度登记，兼容时间层先后顺序。
        host.setMinimumWidth(needed); // 不设置固定宽度，下一帧仍按父级实际给出的空间复核。
        return true; // 只有真正发起布局请求才推迟绘制。
    }

    private boolean reserve() { // 只在本轮第一次取得可信且非空的原生标签后申请空间。
        nativeVisibility = frame.getVisibility(); // 先登记原始状态，异常也能回退。
        frame.setVisibility(View.GONE); // 同步撤掉气泡外的昵称及其原有占位，防止显示两次。
        originalTop = host.getPaddingTop(); // 保存未加标题的基准上内距。
        contentHeight = StampFit.bodyHeight(host.getHeight(), originalTop, host.getPaddingBottom()); // 无标准行框时必须保留原内容高度。
        if (originalTop < 0 || contentHeight <= 0) return stop(); // 原有布局无法容纳内容时不覆盖它。
        left = media ? 4 * gap : Math.max(6 * gap, host.getPaddingLeft()); // 接收侧尽量与正文起点对齐并避开圆角。
        right = media ? 4 * gap : Math.max(3 * gap, host.getPaddingRight()); // 窄媒体和引用也给右上角留位。
        titleTop = media ? originalTop + 3 * gap : Math.max(originalTop, 5 * gap); // 正文保留上方透明间距，媒体留出顶角净空。
        int safe = safeWidth(); // 将昵称最大测量宽度限定在当前行可用范围内。
        int limit = Math.min(safe, Math.max(target.getWidth(), Math.min(row.getWidth() / 2, 100 * gap))); // 短句先保留紧凑布局，不能超过安全上限。
        if (!measureTitle(limit - left - right)) { // 紧凑宽度下的换行不再立即放弃整个标题。
            if (limit >= safe || !measureTitle(safe - left - right)) return stop(); // 仅以行内最大安全宽度再测一次，仍非单行则恢复原生，不裁字或改写文本。
        }
        widen(); // 初次可与上内距一起申请，下一帧只按实际宽度绘制。
        int top = titleTop + watched.getHeight() + (media ? 3 * gap : gap); // 昵称底边与正文或媒体保留净距。
        int extra = top - originalTop; // 每轮只增加一次标题带。
        originalHeight = host.getMinimumHeight(); // 最小行框可能高于单行字体自然高度。
        if (extra <= 0 || (long) extra + host.getHeight() > 0x00FFFFFF || (long) extra + originalHeight > 0x00FFFFFF) return stop(); // 拒绝高度溢出与异常测量。
        if (originalHeight > 0) { // 保护原最小行框，不挤压单行正文。
            appliedHeight = originalHeight + extra; // 登记本次增加的高度下限。
            host.setMinimumHeight(appliedHeight); // 不设固定高度，保留多行自然增长能力。
        }
        appliedTop = top; // 写入前登记唯一的顶部留位值。
        pad(appliedTop); // 标题内距与原生外槽收起在同一轮生效。
        dirty = false; // 下一帧使用实测几何复核，期间发生重填会重新标脏。
        return false; // 不在尚未让位的旧布局上绘制。
    }

    private boolean room() { // 检查真实内容未被挤掉，不把内距写入当成布局已生效。
        int height = host.getHeight(), bottom = host.getPaddingBottom(); // 底距可能由时钟独立更新。
        int available = StampFit.bodyHeight(height, appliedTop, bottom); // 扣除标题及底距后的真实内容区。
        if (available <= 0) return false; // 父级强制裁切时退出。
        origin = 0; // 正文直接使用背景坐标。
        if (media) { // 媒体必须真实位于新增标题带下方。
            host.getLocationInWindow(point); // 获取外壳原点。
            int x = point[0], y = point[1]; // 只暂存本次检查的坐标基准。
            target.getLocationInWindow(point); // 允许图片和外壳间有多层包装。
            origin = point[0] - x; // 标题和实际图像左缘对齐。
            return origin >= 0 && origin + target.getWidth() <= host.getWidth() && point[1] - y >= appliedTop && available >= contentHeight; // 不越界、不压图，也不缩减原内容区。
        }
        if (host instanceof TextView text) { // 标准正文按原生行框检查，允许增宽后自然减少行数。
            android.text.Layout layout = text.getLayout(); // 只查询当前排版，不读取正文。
            if (layout == null || layout.getLineCount() == 0) return false; // 无排版时不冒险覆盖内容。
            double start = (double) text.getTotalPaddingTop() - text.getScrollY(); // 包含原生垂直对齐补偿。
            return StampFit.containsBody(height, appliedTop, bottom, start + layout.getLineTop(0), start + layout.getLineBottom(layout.getLineCount() - 1)); // 首尾均须落在正文区内。
        }
        if (host instanceof ViewGroup group) { // 引用和文字外层按直属子项位置核验。
            boolean seen = false; // 无可见子项不能证明留位成功。
            for (int i = 0; i < group.getChildCount(); i++) { // 不深入引用和消息子树。
                View child = group.getChildAt(i); // 不接触业务标签。
                if (child.getVisibility() != View.VISIBLE || child.getHeight() <= 0) continue; // 跳过未显示的占位项。
                if (child.getY() < appliedTop || child.getY() + child.getHeight() > height - bottom) return false; // 容器忽略内距或压住底部时退出。
                seen = true; // 存在有效正文或引用子项。
            }
            return seen; // 所有可见内容均避开标题。
        }
        return available >= contentHeight; // 非标准快速文字严格保留原有内容高度。
    }

    @Override // 只消费窗口已有的帧，稳定时不主动重绘或重排。
    public boolean onPreDraw() { // 即使收起的外槽没有布局通知也能发现迟到的标签。
        if (closed || !target.isAttachedToWindow()) return true; // 旧窗口快照不得复活上次绑定。
        try { // 宿主不兼容时只撤回本行标题。
            if (broken || !sameRow()) return stop(); // 绘制异常或换行立即退出。
            TextView name = label(frame); // 从本行专用横排重新核对唯一主昵称。
            if (name != watched) { // 异步替换标签不能沿用旧测量和监听。
                boolean changed = nativeVisibility >= 0; // 只有已接管外槽时才等一次还原布局。
                release(); // 更换观察对象前先归还原行空间。
                watch(name); // 本轮新建标签可以测量，空标签等真实填充。
                if (name != null) confirmFill(false); // 新插入时可能已经填好，按控件切换只确认一次，稳定帧不调用主线接口。
                if (changed) return false; // 避免在旧内距上再次留位。
            }
            if (!usable(name) || !target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) { // 未确认、空标签及不可见目标都不作画。
                if (nativeVisibility >= 0) { // 清空后仍可能再次填充，保留观察。
                    release(); // 先撤销内距和图形，不留空头部。
                    return false; // 还原后再放行绘制。
                }
                report(2, "组首昵称未确认填充或布局未就绪，保留 TIM 原状并等待更新。"); // 不输出姓名、长度或行号。
                return true; // 未写入布局时不阻塞窗口。
            }
            if (nativeVisibility < 0) return reserve(); // 同行且确认填充的组首才申请空间。
            if (frame.getVisibility() != View.GONE || host.getPaddingTop() != appliedTop) return stop(); // 宿主重新接管外槽或内距时不得叠画。
            if (added && !dirty) return true; // 稳定滚动不重复测量、挂接或刷新图形。
            if (!room()) return stop(); // 真实正文空间不够立即还原。
            int width = target.getWidth() - left - right; // 采用重测后的宽度，不假定父级接受了下限。
            if ((dirty || watched.getWidth() > width) && !measureTitle(width)) { // 已留位后异步昵称变长，先在当前实宽内试排。
                if (media || widthRetried) return stop(); // 媒体不扩宽，父级已拒绝过一次时也不反复拦截绘制。
                widthRetried = true; // 一轮留位至多补一次宽度申请，同宽改写不会重置额度。
                int safe = safeWidth(); // 重读此刻真实的行宽和气泡位置，不能套用旋转或复用前的上限。
                if (safe <= target.getWidth() || !measureTitle(safe - left - right) || !widen()) return stop(); // 仍放不下一行或无法安全扩宽时撤回，交还 TIM 原生排版。
                dirty = true; // 已安装的图形也须按父布局最终接受的宽度再次验证。
                return false; // 本帧不画越过旧边界的标题，下一次预绘制只核验实宽。
            }
            if (watched.getLayout() == null || titleTop + watched.getHeight() > appliedTop - gap) return stop(); // 字号变化仍须保留标题与正文净距。
            dirty = false; // 只放行经过本轮几何核验的标签。
            setBounds(origin, 0, origin + target.getWidth(), appliedTop); // 图形只拥有顶部留白，不覆盖正文。
            if (!added) { // 同一绑定只安装一个标题图形。
                added = true; // 调用前登记，半途失败也能精确移除。
                host.getOverlay().add(this); // 原生主昵称仍归本行外槽持有。
            } else invalidateSelf(); // 更新时只刷新本图形。
            return true; // 实际绘制结果由画布入口单独确认。
        } catch (RuntimeException | LinkageError ignored) { // 不输出异常详情或控件内容。
            return stop(); // 失败时撤销已生效的布局调整。
        }
    }

    @Override // 让已核实的本行控件直接绘制，不复制姓名或跨行保存画面。
    public void draw(Canvas canvas) { // 只占用实际气泡已让出的顶部区域。
        if (closed || broken || dirty || !added) return; // 排队的旧绘制不能沿用上条标题。
        int checkpoint = canvas.save(); // 所有出口都要归还画布状态。
        try { // 作画时再次复核父链、标签和留位归属。
            if (!sameRow() || label(frame) != watched || !usable(watched) || frame.getVisibility() != View.GONE || host.getPaddingTop() != appliedTop) return; // 已失效或又在外部显示时不画。
            canvas.translate(host.getScrollX(), host.getScrollY()); // 将可见区域换算成控件自身绘制坐标。
            if (!canvas.clipRect(getBounds())) return; // 图形在可见区域以外时不报告成功。
            if (media) { // 媒体只在外壳新增的标题带上铺接收底色。
                float radius = Math.min(BubbleTheme.radiusPx(target.getResources().getDisplayMetrics().density), target.getWidth() / 2f); // 媒体标题上沿也使用配置圆角，但不能超过可见宽度的一半。
                canvas.drawRoundRect(origin, originalTop, origin + target.getWidth(), appliedTop + radius, radius, radius, getPaint()); // 下角延伸到裁剪线外，平接媒体而不遮挡图片。
            }
            canvas.translate(origin + left, titleTop); // 原生控件原点移到组首气泡内部。
            if (!canvas.clipRect(0, 0, watched.getWidth(), watched.getHeight())) return; // 不允许阴影或背景画出标题框。
            canvas.translate(-watched.getScrollX(), -watched.getScrollY()); // 模拟原生父级对子控件内部滚动的补偿。
            watched.draw(canvas); // 由 TIM 绘制主昵称、字体、配色和遮罩。
            report(8, "已在接收组首气泡内部、正文上方绘制本行原生昵称，外槽已收起。"); // 只有原生绘制返回才记录一次成功。
        } catch (RuntimeException | LinkageError ignored) { // 自定义绘制异常不能中断消息列表。
            broken = true; // 禁止失败图形再次作画。
            target.postInvalidateOnAnimation(); // 下一次预绘制再撤销，不在遍历图层时移除自身。
        } finally { // 包含裁剪为空和宿主抛错的出口。
            canvas.restoreToCount(checkpoint); // 归还平移与裁剪，不污染正文和时间。
        }
    }

    private boolean stop() { // 无法无损放置时不循环申请空间。
        boolean changed = nativeVisibility >= 0; // 只有改过布局才需要推迟本帧。
        restore(); // 关闭事件入口并交还控件。
        report(32, "组首昵称归属、绘制或留位未通过核验，已停止内绘并尝试恢复 TIM 布局。"); // 区分回退和等待异步填充。
        return !changed; // 未写入属性时不阻塞正常绘制。
    }

    private static void undo(Runnable action) { // 每个恢复动作独立执行，避免一次异常中断其余清理。
        try { // 不向 TIM 绑定和预绘制回调传播清理错误。
            action.run(); // 只针对本次绑定的对象和登记值。
        } catch (RuntimeException | LinkageError ignored) { // 原生异常详情可能携带消息，不记录原文。
            report(64, "组首昵称的部分原生属性未能恢复，请检查复用行布局。"); // 如实提示部分还原失败。
        }
    }

    private void release() { // 可重复调用，异步清空后仍允许同一绑定重新接收填充。
        dirty = true; // 排队的旧绘制立即失效。
        widthRetried = false; // 仅在归还整轮留位时释放扩宽额度，后续重绑从未修改的下限重新计算。
        if (added) { // 只移除本实例，不清空时间等同层图形。
            added = false; // 防止旧回调重入时重复移除。
            undo(() -> host.getOverlay().remove(this)); // 归还原有覆盖层。
        }
        if (nativeVisibility < 0) return; // 尚未接管外槽时无布局写入需要撤销。
        if (appliedTop >= 0) undo(() -> { // 顶边与时间底距独立恢复。
            if (host.getPaddingTop() == appliedTop) pad(originalTop); // 保留宿主或其他装饰后来修改的边距。
        });
        if (appliedHeight >= 0) undo(() -> { // 组首高度不带到下一条。
            if (host.getMinimumHeight() == appliedHeight) host.setMinimumHeight(originalHeight); // 宿主已重设的下限不覆盖。
        });
        if (appliedWidth >= 0) undo(() -> { // 宽度最终基线由行装饰兜底。
            if (host.getMinimumWidth() == appliedWidth) host.setMinimumWidth(originalWidth); // 不回写后来申请的其他宽度。
        });
        if (watched != null) undo(() -> watched.requestLayout()); // 让原生横排按权重和方向重测隐藏期间单独排版的标签。
        undo(() -> { // 原始隐身状态不能被主动唤醒。
            if (frame.getParent() == row && frame.getVisibility() == View.GONE) { // 仅恢复仍在原行且仍收起的昵称槽，不覆盖宿主已接管的状态。
                if (nativeVisibility == View.VISIBLE) frame.setVisibility(View.VISIBLE); // 原先可见时恢复显示，明确传入可见性常量。
                else if (nativeVisibility == View.INVISIBLE) frame.setVisibility(View.INVISIBLE); // 原先隐身时只恢复占位，原为 GONE 或无效值均不写入。
            }
        });
        nativeVisibility = appliedTop = appliedHeight = appliedWidth = -1; // 清空本次写值标记，重复撤销不再接触宿主。
    }

    private void restore() { // 行重绑或故障时永久撤销这一份绑定。
        if (closed) return; // 迟到的弱句柄不能修改复用后的布局。
        closed = true; // 先使窗口快照和异步回调失效。
        undo(this::unobserve); // 移除窗口的预绘制观察。
        undo(() -> target.removeOnAttachStateChangeListener(this)); // 回屏不复活旧消息。
        undo(() -> target.removeOnLayoutChangeListener(this)); // 时间留位不再触发标题核验。
        if (media) undo(() -> body.removeOnLayoutChangeListener(this)); // 媒体解除外壳尺寸观察。
        undo(() -> row.removeOnLayoutChangeListener(this)); // 移除行重排观察。
        undo(() -> frame.removeOnLayoutChangeListener(this)); // 外槽还原不能重新安装旧标题。
        release(); // 先撤销图形、额外边距和可见性。
        undo(() -> watch(null)); // 仅移除本次延迟填写监听。
        unconfirmed = null; // 不保留复用前控件引用。
    }

    private static void report(int bit, String status) { // 仅由固定文案说明实际检测结果和动作。
        if ((reported & bit) != 0) return; // 每类结果只报告一次。
        reported |= bit; // 在日志通道执行前标记，避免异常时刷屏。
        try { // 日志不可用时也不能干扰原生绘制。
            TotEntry.log(status); // 不拼接任何视图、身份信息或异常详情。
        } catch (RuntimeException | LinkageError ignored) { // 保留正常绘制，不另行输出异常。
        }
    }
}
