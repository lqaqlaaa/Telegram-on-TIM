package io.github.lqaqlaaa.tot; // 仅在接收行内复用 TIM 的昵称和头像，不保存消息数据。

import android.os.Looper; // 只在主线程安装和撤销布局监听。
import android.text.Editable; // 仅履行监听接口的完成回调签名，不访问传入的文本缓冲区。
import android.text.TextWatcher; // 只在原生整行同步绑定期间观察专用昵称控件的变更信号。
import android.view.View; // 使用原控件的父链、可见性和位置核对本行。
import android.view.ViewGroup; // 在模板的专用槽内识别唯一子项。
import android.view.ViewTreeObserver; // 等本次布局完成后再核对迟到的昵称及气泡边界。
import android.widget.FrameLayout; // TIM 4.1.0 两套行模板均预置独立的昵称槽和头像槽。
import android.widget.LinearLayout; // 识别主昵称所在的原生横排及其权重参数。
import android.widget.TextView; // 只判断主昵称是否为空，不取出或复制字符。
import java.lang.ref.WeakReference; // 外部清理句柄不保活聊天窗口。

final class SenderHeader implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener { // 每个接收组首独立观察自己的模板。
    private static final int TEMPLATE_LAYOUT = 0x7f09406e; // 用同一资源号识别行根本身或包装层内的原生行模板。
    private static final int NICK_SLOT = 0x7f092b38; // 原生约束将气泡顶部接在昵称槽底部，不能再把昵称塞入正文。
    private static final int MAIN_NICK = 0x7f0902d3; // 同步探测与异步复核共同限定 MainNickNameBlock 的主标签。
    static final int AVATAR_SLOT = 0x7f0929a8; // 组中和组尾的原生头像外槽可以只有一像素高。
    private static final int AVATAR_CONTAINER = 0x7f090238; // 在头像槽的直接子项中定位承接点击和长按的原生外框。
    static final int AVATAR_IMAGE = 0x7f09023a; // 供同包代码识别头像外框内的原生图片控件。
    static final int BUBBLE_SLOT = 0x7f090e41; // 文字、引用和媒体共用的同级气泡外壳。
    private static int reported; // 每种固定诊断只输出一次，不按消息刷屏。
    private final ViewGroup row; // 昵称与气泡的共同模板，防止在其他行恢复旧控件。
    private final FrameLayout frame; // 预置外槽是等待原生横排加入的稳定锚点。
    private final View body, target; // 只核对气泡外壳和实际内容的边界，绝不写入气泡属性。
    private final int[] point = new int[2]; // 复用窗口坐标，兼容气泡分支内的多层包装。
    private ViewTreeObserver observer; // 同一轮布局只登记一次预绘制检查。
    private TextView unconfirmed; // 绑定开始时非空且没有本轮同步填充证据的标签不能唤醒隐藏槽。
    private TextView revealed; // 只标记由本绑定恢复外槽时实际存在的原生标签。
    private int oldVisibility; // 保存外槽被恢复之前的可见性，供重绑撤销。
    private TextView resized; // 仅记录本次修正过零宽测量的主昵称控件。
    private LinearLayout.LayoutParams widthParams; // 保留原参数对象身份，宿主替换后不再回写。
    private boolean closed; // 让进入观察器快照的过期回调失效。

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
            found = name; // 复用原生控件的字体、触控、遮罩和无障碍语义。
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

    static Runnable attach(View target, View nick, BubblePosition position, boolean night, boolean media, View fresh) { // 日夜和媒体均沿用原生外槽，最后一参只接受本次 Y1 的同步填充证据。
        if (target == null || position == null || position.joinTop() || Looper.myLooper() != Looper.getMainLooper()) return null; // 未具备组首挂接条件时不返回虚假的撤销句柄。
        if (!(nick instanceof FrameLayout frame) || frame.getId() != NICK_SLOT || !(frame.getParent() instanceof ViewGroup row)) return null; // 昵称槽尚未挂入模板时允许行级补查一次。
        View body = direct(row, BUBBLE_SLOT); // 使用真正的气泡分支，不要求内部文字或媒体与昵称直接同级。
        if (body == null || !ChatRows.contains(body, target) || direct(row, NICK_SLOT) != frame) return null; // 主体与昵称槽归属未确认时不标记成功，交由延迟核验。
        SenderHeader binding = new SenderHeader(row, frame, body, target, fresh); // 仅通过组首和同一行检查后才核对同步信号，不缓存消息。
        WeakReference<SenderHeader> handle = new WeakReference<>(binding); // 由原生视图持有监听，行级清理只需弱句柄。
        try { // 安装中途失败时一并清理已安装的监听。
            target.addOnAttachStateChangeListener(binding); // 未上屏的行等真正入窗后再检查。
            row.addOnLayoutChangeListener(binding); // 外槽尚为 GONE 时，从模板取得迟到的布局通知。
            frame.addOnLayoutChangeListener(binding); // 原生横排重排后重新核对主标签。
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

    private SenderHeader(ViewGroup row, FrameLayout frame, View body, View target, View fresh) { // 初始快照只在本次组首绑定中核对一次同步信号。
        this.row = row; // 锁定两个分支的共同父级。
        this.frame = frame; // 外槽稳定存在，可等待主昵称异步插入。
        this.body = body; // 记录气泡外壳作为原生上下约束的参照。
        this.target = target; // 以实际内容控件的挂接状态决定观察周期。
        TextView initial = label(frame); // 原生隐藏后可能直接返回，旧标签不等同于本次填充。
        if (initial != null && initial != fresh && initial.length() != 0) unconfirmed = initial; // 只有当前主标签与本轮确认对象相同才豁免旧值保护，不保存信号或字符。
    }

    private void observe() { // 合并同一次父子布局中的多次通知。
        if (closed || observer != null || !target.isAttachedToWindow()) return; // 不在离屏或已登记时重复订阅。
        observer = target.getViewTreeObserver(); // 观察器只属于本次挂接的窗口。
        observer.addOnPreDrawListener(this); // 等同级气泡和昵称都已完成布局再处理。
    }

    private void unobserve() { // 仅停止本轮预绘制观察。
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this); // 已销毁的窗口不再接收操作。
        observer = null; // 允许下一轮真实布局重新登记。
    }

    @Override // 未重绑而再次进入窗口时仍需核验位置。
    public void onViewAttachedToWindow(View view) { // 不使用离屏前的尺寸。
        observe(); // 合并到新窗口的下一次预绘制。
    }

    @Override // 临时离屏不等于已经绑定其他消息。
    public void onViewDetachedFromWindow(View view) { // 立即释放旧窗口引用。
        unobserve(); // 回屏后再登记，重绑则由外部清理句柄解除全部监听。
    }

    @Override // 原生组件迟到、父级重排和窗口宽度变化均可触发。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不在布局中途修改参数。
        observe(); // 只在发生布局时重新检查，不常驻逐帧扫描。
    }

    private boolean above(TextView name) { // 用实际窗口边界验证上方占位，不估算昵称字符宽度。
        if (!name.isShown() || name.getWidth() <= 0 || name.getHeight() <= 0 || frame.getHeight() <= 0 || target.getHeight() <= 0) return false; // 空尺寸不能报告成功。
        frame.getLocationInWindow(point); // 取得整组昵称及徽标的原生起点。
        int top = point[1]; // 保存相对当前窗口的顶部。
        int bottom = top + frame.getHeight(); // 整个外槽都要留在气泡之外。
        name.getLocationInWindow(point); // 复查实际主标签没有越过外槽上下界。
        if (point[1] < top || point[1] + name.getHeight() > bottom) return false; // 裁切或越界时不保留主动修复。
        body.getLocationInWindow(point); // 核对原生外层气泡的实际顶边。
        if (bottom > point[1]) return false; // 昵称不能进入气泡背景。
        target.getLocationInWindow(point); // 引用和媒体的实际目标可能还带有内部变换。
        return bottom <= point[1]; // 确认整个标题区也在真实目标上方。
    }

    @Override // 每次真实布局最多核验一次，仅在本次确有重排时延后一帧。
    public boolean onPreDraw() { // 异步未完成时保留轻量布局监听，不轮询或阻塞绘制。
        unobserve(); // 先移除本次预绘制回调，后续重排再重新登记。
        if (closed || !target.isAttachedToWindow()) return true; // 排队期间已经换行或离屏时不再操作。
        try { // 自定义宿主布局异常时只撤回这一行。
            if (frame.getParent() != row || body.getParent() != row || !ChatRows.contains(body, target)) return stop(); // 实际气泡换行时停止旧监听。
            TextView name = label(frame); // 重新查找整行绑定结束后才插入的原生主昵称。
            if ((revealed != null && revealed != name) || (resized != null && resized != name)) return stop(); // 已修复的对象被替换时不沿用旧参数。
            if (name == null || name.length() == 0) { // 空标签不制造占位，也不查找其他来源。
                if (name == unconfirmed) unconfirmed = null; // 确实观察到原控件清空后才认可下一次由空变为非空。
                if (revealed != null || resized != null) return stop(); // 修复后内容消失时撤回本次调整。
                report(2, "尚无原生主昵称，等待 TIM 填充并重新布局。"); // 不输出名称、长度或具体位置。
                return true; // 宿主下次重排时再查，不能因异步未完成永久停止。
            }
            if (!target.isShown() || !(name.getParent() instanceof LinearLayout line) || line.getParent() != frame) return true; // 尚未显示或父链正在变化时不主动干预。
            if (line.getVisibility() != View.VISIBLE || name.getVisibility() != View.VISIBLE || line.getAlpha() <= 0f || name.getAlpha() <= 0f || frame.getAlpha() <= 0f) return true; // 不强行取消宿主对原生子项的隐藏和透明效果。
            if (frame.getVisibility() != View.VISIBLE) { // 原生可能有意跳过填写，不能单凭存在控件就显示旧名称。
                if (name == unconfirmed || revealed != null) { // 无本轮证据的初始非空标签和宿主再次隐藏的外槽均不能强开。
                    report(4, "原生昵称槽隐藏，未确认新填充或已被 TIM 再次隐藏，保留现状。"); // 说明为何没有强制显示。
                    return true; // 允许 TIM 后续自主显示时再做边界核验。
                }
                oldVisibility = frame.getVisibility(); // 保存真实原值，不假设所有模板都用 GONE。
                revealed = name; // 仅为本轮同步确认、新出现或从空变为非空的原生标签恢复一次。
                frame.setVisibility(View.VISIBLE); // 交由模板约束把气泡排到昵称下方，不改任何正文内距。
                observe(); // 下一次预绘制必须验证实测上下边界。
                return false; // 不绘制气泡还没有按约束让位的中间帧。
            }
            if (resized == null && name.getWidth() == 0 && body.getWidth() > 0 && name.getLayoutParams() instanceof LinearLayout.LayoutParams params && params.width == 0 && params.weight > 0f) { // 仅修复 TIM 主昵称零宽权重项确实量成零宽的情况。
                resized = name; // 每次绑定只尝试一次，宽度真的不足时不循环重排。
                widthParams = params; // 记住同一个参数对象，保留权重及其余字段。
                params.width = ViewGroup.LayoutParams.WRAP_CONTENT; // 允许原生文字先按自身内容测量，再由横排分配宽度。
                name.setLayoutParams(params); // 只重测原生标签，不扩宽引用、媒体或正文。
                observe(); // 新尺寸仍须经过上下边界复核。
                return false; // 不用旧的零宽布局宣称修复成功。
            }
            if (above(name)) { // 必须实际显示且整个外槽均在气泡上方。
                report(8, "已核对原生昵称位于组首气泡上方，保留 TIM 触控与配色。"); // 只报告固定几何结果。
                return true; // 正常原生布局不增加留白。
            }
            if (revealed != null || resized != null) return stop(); // 修复后空间不足立即撤回，不允许覆盖正文。
            report(16, "原生昵称上下边界尚未满足，未移动气泡或正文。"); // 尚未稳定时保留后续布局核验机会。
            return true; // 没有模块改动就不阻塞绘制。
        } catch (RuntimeException | LinkageError ignored) { // 不传播宿主异常详情或控件内容。
            return stop(); // 有改动就还原，没有改动只解除本次观察。
        }
    }

    private boolean stop() { // 统一处理换行和实测未通过的退出路径。
        boolean changed = revealed != null || resized != null; // 仅主动改过布局时才需等待恢复后的重测。
        restore(); // 先停监听，再回退仍属于本次绑定的改动。
        if (changed) report(32, "昵称恢复后未通过布局复核，已撤回本次调整。"); // 避免把几何回退报告成成功。
        return !changed; // 只在布局恢复时延后一帧，不无限重试。
    }

    private void restore() { // 在重绑前或修复失败时幂等清理。
        if (closed) return; // 过期清理句柄不能再次操作复用视图。
        closed = true; // 先使窗口观察器快照中的旧回调失效。
        unobserve(); // 解除预绘制监听和窗口引用。
        target.removeOnAttachStateChangeListener(this); // 重新入窗时不复活上次绑定。
        row.removeOnLayoutChangeListener(this); // 移除模板上的异步布局观察。
        frame.removeOnLayoutChangeListener(this); // 还原产生的重排不得再次触发本次修复。
        if (resized != null && resized.getLayoutParams() == widthParams && widthParams.width == ViewGroup.LayoutParams.WRAP_CONTENT) { // 宿主替换参数或另设宽度时不覆盖新值。
            widthParams.width = 0; // 只还原此前确认过的原始零宽权重项。
            resized.setLayoutParams(widthParams); // 交还原生标签的测量规则，其余字段不变。
        }
        if (revealed != null && frame.getParent() == row && frame.getVisibility() == View.VISIBLE && label(frame) == revealed) frame.setVisibility(oldVisibility); // 仅撤回同一标签、同一外槽且没有被宿主再次隐藏的可见性写入。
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
