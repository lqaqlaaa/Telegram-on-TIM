package io.github.lqaqlaaa.tot; // 仅在接收行内复用 TIM 的昵称和头像，不保存消息数据。

import android.graphics.Canvas; // 直接绘制本行原生昵称横排，保留实时铭牌、等级与字体。
import android.graphics.drawable.ShapeDrawable; // 复用系统覆盖图形和画笔，不给宿主插入额外子控件。
import android.os.Looper; // 只在主线程安装和撤销布局监听。
import android.text.Editable; // 仅履行监听接口的完成回调签名，不访问传入的文本缓冲区。
import android.text.TextWatcher; // 同步探针和每个专用主昵称独立监听，旧对象的通知不得交给新对象。
import android.view.View; // 使用原控件的父链、可见性和位置核对本行。
import android.view.ViewGroup; // 在模板的专用槽内识别唯一子项。
import android.view.ViewTreeObserver; // 等本次布局完成后再核对迟到的昵称及气泡边界。
import android.widget.FrameLayout; // TIM 4.1.0 两套行模板均预置独立的昵称槽和头像槽。
import android.widget.LinearLayout; // 限定原生主昵称所在的横排，排除其他文字。
import android.widget.TextView; // 只判断主昵称是否为空，不取出或复制字符。
import java.lang.ref.WeakReference; // 外部清理句柄不保活聊天窗口。
import java.util.WeakHashMap; // 仅弱记见过的主标签，移走后挂回不作为首次插入证明。

final class SenderHeader extends ShapeDrawable implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener { // 每个接收组首独立观察自己的模板。
    private static final WeakHashMap<TextView, Boolean> SEEN = new WeakHashMap<>(); // 主线程只记控件是否出现过，值不引用姓名、行根或窗口。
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
    private enum Pass { DRAW, RESTORED, RESERVE, WIDEN } // 内层只描述可出画、已交还、待留位或待扩宽，只有外层可以取消窗口绘制。
    private TextView watched, confirmed; // 只凭本轮已确认的控件身份接管，不把非空当作当前消息的证明。
    private boolean firstInsertion; // 仅初次无标签且没有旧交接时允许接收未见过的新标签。
    private final Fill<TextView> fill = new Fill<>(); // 同一轮内跟踪该标签由空变为非空的事实。
    private Watch listener; // 每次换控件都换监听实例，让旧回调可以按来源作废。
    private ViewGroup.MarginLayoutParams dock; // 可点击横排复用原生槽，按本次参数身份归还占位。
    private int originalMargin; // 只暂时压缩昵称槽原有的顶部外距，不改气泡约束。
    private boolean lifted; // 只撤销本次写入的原生横排层级。
    private LinearLayout strip; // 只在本轮留位期间借用主标签所在的完整横排，不移动任何子控件。
    private LinearLayout revealed; // 只登记本轮为迟到交互身份临时显示的原排，解绑时按对象和写值撤销。
    private final View owner; // 锁定挂接时行装饰登记的根，复用交接由原清理句柄先行关闭。
    private int recoveries; // 以本次绑定而非帧为单位限次，成功、离窗和撤销留位均不重置。
    private int nativeVisibility = -1; // 非负表示本轮已接管昵称槽，零也是有效原值。
    private int originalTop, appliedTop = -1, titleTop; // 原始内距、本轮写值和标题起点，重排不重复累加。
    private int originalWidth, appliedWidth = -1; // 只有短正文需要增宽时才接管目标的最小宽度。
    private int originalHeight, appliedHeight = -1; // 为固定字号下限的控件保留原来的最小内容区。
    private int left, right, origin, contentHeight; // 记录标题左右留白、媒体横向偏移和原可用内容高度。
    private boolean dirty = true, added, broken, closed; // 分别表示需要重排、标题已定位、绘制失败和绑定失效。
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

    static final class Fill<T> { // 同步绑定与预绘制共用同一判据，不读取姓名或按等待帧数猜测归属。
        private T last; // 只保存本轮观察对象，用引用而非值相等判断同一标签。
        private boolean blank; // 只记录亲自看见该对象为空，未知状态不能当成空。

        static <E> boolean first(E name, boolean visible, boolean filled, WeakHashMap<E, Boolean> seen) { // 仅在主线证明真实首次绑定后检查原生现值是否有且仅有一次交接资格。
            return name != null && visible && filled && seen.put(name, Boolean.TRUE) == null; // 未显示或尚未填充不消耗首次机会，已经见过的对象绝不凭非空重认。
        }

        boolean sample(T name, boolean filled, Object witness) { // 同源交接、同源改写或本轮同对象空转非空才产生依据。
            boolean accepted = name != null && filled && (witness == name || (last == name && blank)); // 拒绝另一个标签的空态、改写通知和未获证明的非空旧值。
            last = name; // 移除或换对象立即断开前一标签的空态链。
            blank = name != null && !filled; // 真实清空后才允许下一次无通知填充。
            return accepted; // 此处仅判断填充，持有者和消息项仍由主线复核。
        }
    }

    static View initial(View root) { // 仅供主线核实首次绑定且没有先前持有者和消息项时补接原生现值。
        if (root == null || Looper.myLooper() != Looper.getMainLooper()) return null; // 只在当前主线程行根查询。
        try { // 查询失败不能影响其余装饰。
            FrameLayout frame = slot(root, NICK_SLOT); // 从反向核对过的行根重新定位专用昵称槽。
            if (frame == null || frame.getVisibility() != View.VISIBLE || frame.getChildCount() != 1) return null; // 初次现值不得来自隐藏或歧义槽。
            TextView name = label(frame); // 不把群头衔、机器人标记或其他文字当作姓名。
            boolean visible = name != null && name.getVisibility() == View.VISIBLE && frame.getChildAt(0).getVisibility() == View.VISIBLE; // 预绑定不必先挂窗，但原生显示链必须启用。
            if (!Fill.first(name, visible, name != null && name.length() > 0, SEEN)) return null; // 首绑不允许空标签、隐身状态或跨行复用的既有主标签。
            report(4096, "首次绑定已有可见原生昵称，已补获候选，等待本行身份和气泡布局核验。"); // 取到候选不等于画面已经成功。
            return name; // 后续沿用现有弱引用交接和同项核验，不建立第二套消息索引。
        } catch (RuntimeException | LinkageError ignored) { // 宿主查询异常不输出控件或异常原文。
            return null; // 留给本轮后续真实改写确认。
        }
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
            probe.fill.sample(prior, prior != null && prior.length() > 0, null); // 绑定前记录真实空态，不要求同一标签填充时一定有通知。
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
        private final Fill<TextView> fill = new Fill<>(); // 每次同步探测独享空态，换项不得继承。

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

        View finish() { // 只交付本次新建、同源改写或真实空转非空的对象，重复结束返回空。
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
                if (prior != null && name != prior) SEEN.put(prior, Boolean.TRUE); // 被换下的主控件不能回到空槽冒充首插。
                boolean inserted = name != null && name != prior && SEEN.put(name, Boolean.TRUE) == null; // 其他行挪来的已知标签不能按新建确认。
                TextView witness = inserted ? name : rewritten ? prior : null; // 同步通知只证明真正注册过探针的对象。
                if (!fill.sample(name, name != null && name.length() > 0, witness)) return null; // 旧值没有改写或空态依据时必须等待可信交接。
                SEEN.put(name, Boolean.TRUE); // 已确认过的标签移走后不能再次按首次插入接管。
                return name; // 由主线再检查最终行根和当前消息。
            } catch (Throwable ignored) { // 清理或宿主查询异常都按未确认处理，不向 Y1 抛错。
                return null; // 信息不足时宁可保持隐藏，也不要显示上条消息的昵称。
            } finally { // 释放所有行级引用，即使宿主拒绝移除监听也只剩失效的空探测器。
                root = null; // 不保留消息行或其窗口。
                frame = null; // 不保留头像、昵称或气泡所在的模板分支。
                fill.sample(null, false, null); // 即使原生移除监听失败，探针也不再持有标签或空态。
                rewritten = false; // 本轮信号不得交给后续绑定复用。
            }
        }
    }

    static Runnable attach(View target, View nick, BubblePosition position, boolean night, boolean media, View fresh) { // 真实首次、同步改写和同项重绑共用已核实的原生标签。
        if (target == null || position == null || position.joinTop() || Looper.myLooper() != Looper.getMainLooper()) return null; // 未具备组首挂接条件时不返回虚假的撤销句柄。
        if (!(nick instanceof FrameLayout frame) || frame.getId() != NICK_SLOT || !(frame.getParent() instanceof ViewGroup row)) return null; // 昵称槽尚未挂入模板时允许行级补查一次。
        View body = direct(row, BUBBLE_SLOT); // 使用真正的气泡分支，不要求内部文字或媒体与昵称直接同级。
        if (body == null || !ChatRows.contains(body, target) || direct(row, NICK_SLOT) != frame) return null; // 主体与昵称槽归属未确认时不标记成功，交由延迟核验。
        if (media && body == target) return null; // 媒体没有独立外壳时不得挤压原图来换取标题空间。
        View owner = row; // 模板外允许有实际消息行包装层，不把内嵌引用当作整行。
        while (owner != null && !RowDecor.owns(owner, target)) owner = owner.getParent() instanceof View parent ? parent : null; // 只沿当前父链寻找已登记的主体。
        if (owner == null) return null; // 没有有效的当前行绑定时交回主线补挂。
        SenderHeader binding = new SenderHeader(owner, row, frame, body, target, night, media); // 只在本次整行装饰的生命周期内接管。
        WeakReference<SenderHeader> handle = new WeakReference<>(binding); // 由原生视图持有监听，行级清理只需弱句柄。
        try { // 安装中途失败时一并清理已安装的监听。
            target.addOnAttachStateChangeListener(binding); // 未上屏的行等真正入窗后再检查。
            row.addOnLayoutChangeListener(binding); // 外槽尚为 GONE 时，从模板取得迟到的布局通知。
            frame.addOnLayoutChangeListener(binding); // 原生横排重排后重新核对主标签。
            target.addOnLayoutChangeListener(binding); // 时间留位或短正文增宽后也要复核图形边界。
            if (media) body.addOnLayoutChangeListener(binding); // 媒体内层不变时外壳也可能重排。
            TextView initial = label(frame); // 在等待首帧前就监听标签，避免错过异步重填。
            if (initial == null && frame.findViewById(MAIN_NICK) != null) throw new IllegalStateException(); // 身份歧义不能当作未创建。
            binding.firstInsertion = initial == null && fresh == null; // 只把本轮第一次从空槽加入的标签当作新建候选。
            binding.watch(initial); // 先绑定真实监听对象，再让主线复核同步填充依据。
            binding.sample(initial, fresh); // 同一标签的可信交接可立即申请确认，其他情况只登记实际空态。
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

    private SenderHeader(View owner, ViewGroup row, FrameLayout frame, View body, View target, boolean night, boolean media) { // 构造时不改宿主布局。
        this.owner = owner; // 保存此轮已登记的行根，不读取或保留消息对象。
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

    private void watch(TextView next) { // 每个主标签独享回调，不能把旧对象的延迟通知记到新标签上。
        if (watched == next) return; // 同一标签重排不重复安装。
        TextView previous = watched; // 只向实际注册过的旧对象解除监听。
        Watch old = listener; // 保留待移除的确切实例。
        watched = next; // 先更新当前对象，移除过程重入也不能确认旧标签。
        listener = null; // 立即撤销旧监听的通知资格。
        if (previous != null && old != null) previous.removeTextChangedListener(old); // 不影响 TIM 本身的文字监听器。
        if (next != null) { // 暂时空槽时不把监听挂到其他文字上。
            SEEN.put(next, Boolean.TRUE); // 复用时不得把当前标签重新作为首次插入。
            listener = new Watch(); // 单次挂接独占监听身份。
            next.addTextChangedListener(listener); // 同一对象真实改写才可产生本轮信号。
        }
        dirty = true; // 换控件后旧几何和图层失效。
    }

    private void sample(TextView name, Object witness) { // 初次交接、文字通知和预绘制统一处理空态与确认。
        if (closed || name != watched) return; // 不处理旧控件或已关闭的回调。
        try { // 文字通知由宿主直接调用，查询可选控件失败不得中断其余绑定。
            boolean filled = name != null && name.length() > 0; // 不读取字符或保留长度。
            if (!filled) confirmed = null; // 无通知清空也撤销本地绘制依据。
            if (fill.sample(name, filled, witness)) confirmFill(); // 每次真实空转非空只申请一次，稳定帧不会反复认领。
        } catch (RuntimeException | LinkageError ignored) { // 信息不足不能沿用上次确认或旧空态。
            confirmed = null; // 下次绘制前撤回已不可信的标题。
            fill.sample(null, false, null); // 失去连续观察时必须重新取得同源证据。
            report(8192, "组首原生昵称状态查询失败，已暂停本行昵称并等待新的填充。"); // 只记录原因，不记录异常内容。
        }
    }

    private void confirmFill() { // 只为本轮确证的交接、首插、改写或空转非空申请归属确认。
        try { // 异步确认是可选能力，不向原生文字回调传播异常。
            TextView name = watched; // 本次检查和回传必须使用同一个原生对象。
            confirmed = null; // 先撤销旧证据，空写、异行写和验证失败均不能沿用此前确认。
            if (closed || name == null || !sameRow() || label(frame) != name || name.length() == 0) return; // 只接受当前行专用主昵称的非空填充。
            if (!ChatRows.confirmName(target, name)) return; // 主线未确认真实消息归属时不发布任何本地依据。
            if (sameRow() && watched == name && label(frame) == name && name.length() > 0) confirmed = name; // 防止主线查询期间发生重入、换控件或清空。
        } catch (RuntimeException | LinkageError ignored) { // 确认失败时保持未确认，不画旧名字。
            report(128, "组首原生昵称未能核实所属消息，保留原槽并等待真实填充。"); // 仅输出固定原因，不记录内容。
        }
    }

    private final class Watch implements TextWatcher { // 更换原生标签时不复用监听实例。
        @Override // 旧值不能作为本行证据。
        public void beforeTextChanged(CharSequence ignored, int start, int count, int after) { // 不读旧字符和变化范围。
        }

        @Override // 只接受当前专用主昵称的真实改写。
        public void onTextChanged(CharSequence ignored, int start, int before, int count) { // 不转存任何回调参数。
            if (closed || listener != this || watched == null || Looper.myLooper() != Looper.getMainLooper()) return; // 已摘除或后台监听不能确认新对象。
            sample(watched, watched); // 在同项换肤前登记真实改写，空写则立即撤销本地依据。
            dirty = true; // 同宽更新也重测整排和交互区域。
            target.postInvalidateOnAnimation(); // 外槽收起也能在下一帧复核气泡。
        }

        @Override // 完成回调不重复确认。
        public void afterTextChanged(Editable ignored) { // 不读取或改写缓冲区。
        }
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
        return !closed && RowDecor.owns(owner, target) && ChatRows.contains(owner, row) && frame.getParent() == row && body.getParent() == row && direct(row, NICK_SLOT) == frame && direct(row, BUBBLE_SLOT) == body && ChatRows.contains(body, target); // 绑定被清理、换主体、换父级或重复槽均不得复活。
    }

    private boolean usable(TextView name) { // 当前主标签只是身份锚点，实际交付的是它所在的整排。
        return name != null && name == confirmed && name.length() > 0 && name.getVisibility() == View.VISIBLE && name.getAlpha() > 0f && name.getParent() instanceof LinearLayout line && line.getParent() == frame && line.getVisibility() == View.VISIBLE && frame.getVisibility() != View.INVISIBLE; // 允许已确认但外槽为 GONE 的组首，不唤醒宿主主动隐身的名称。
    }

    private boolean liveTitle() { // 仅在实际接管、更新或回退前查询消息身份，不在稳定滚动和绘制中反复反射。
        return ChatRows.live(owner, target) && sameRow() && label(frame) == watched && usable(watched); // 主线核对持有者和同一消息后，再拒绝查询期间的换绑或清空。
    }

    private static boolean actionable(View view) { // 仅依据公开的交互状态判断原生热区，不读取任何监听器内容。
        if (view.isClickable() || view.isLongClickable() || view.isContextClickable() || view.hasOnClickListeners()) return true; // 点击、长按或上下文操作均须留在原控件。
        return android.os.Build.VERSION.SDK_INT >= 29 && view.getTouchDelegate() != null; // API 26 至 28 不调用此查询，仍保留前述公开交互检查。
    }

    private static boolean passive(View view) { // 覆盖图形不承接手势，交互控件必须连同整个标题留在真实热区。
        if (actionable(view)) return false; // 不吞掉原生响应或触摸委派。
        if (view.isFocusable() || view.hasFocus() || view.isPressed() || view.hasTransientState() || view.getAnimation() != null) return false; // 保留键盘焦点、按压和动画中的原生布局。
        return android.os.Build.VERSION.SDK_INT < 29 || !view.isAccessibilityFocused(); // 平台支持查询时不搬动正由辅助服务操作的节点。
    }

    private static boolean passiveTree(View view, int depth) { // 仅检查已确认横排内的交互属性，不取出标签、图片或说明文字。
        if (view.getVisibility() != View.VISIBLE) return true; // 隐藏的延迟占位暂不提供交互，下一帧重新核对。
        if (depth > 6 || !passive(view)) return false; // 未知深层包装和可操作子项均保留原槽。
        if (view instanceof ViewGroup group) { // 等级和荣誉等延迟块可在原生容器内再填入子项。
            for (int i = 0; i < group.getChildCount(); i++) { // 同排前缀和后缀采取相同的保护。
                if (!passiveTree(group.getChildAt(i), depth + 1)) return false; // 任意一处需要原生交互就整体退出。
            }
        }
        return true; // 未发现不能随整排绘制的热区。
    }

    private boolean plainSlot(LinearLayout line) { // 内绘与临时交还都不能替额外内容或未知父层主动决定显隐。
        if (line == null || watched == null || line.getParent() != frame || frame.getChildCount() != 1 || frame.getChildAt(0) != line || watched.getParent() != line) return false; // 只认唯一原生横排。
        if (line.getOrientation() != LinearLayout.HORIZONTAL || line.getAlpha() != 1f || frame.getAlpha() != 1f || !line.getMatrix().isIdentity() || !frame.getMatrix().isIdentity()) return false; // 变换或透明过渡不接管。
        return frame.getForeground() == null && frame.getBackground() == null && line.getScrollX() == 0 && line.getScrollY() == 0; // 外槽独立承担显示或横排滚动时留给 TIM。
    }

    private boolean transferable(LinearLayout line) { // 非交互横排才允许使用覆盖图形。
        return plainSlot(line) && passive(frame) && passiveTree(line, 0); // 稳定期也能发现迟到的原生热区。
    }

    private boolean identityAction(LinearLayout line) { // 仅核对 TIM 4050 已识别的等级与荣誉块，不按任意按钮或文字猜测身份。
        if (!plainSlot(line)) return false; // 同槽出现额外内容时禁止主动显示。
        for (int i = 0; i < line.getChildCount(); i++) { // 只检查本轮主昵称的同排兄弟及已知延迟包装。
            View block = line.getChildAt(i); // 取当前原生块，不缓存身份内容。
            if (block == watched || block.getVisibility() != View.VISIBLE || block.getAlpha() <= 0f) continue; // 主昵称自身的交互或隐藏标记不构成回退依据。
            View badge = block instanceof FrameLayout box && box.getChildCount() == 1 ? box.getChildAt(0) : block; // LazyNickBlock 通过单子项原生外框迟填。
            if (badge.getVisibility() != View.VISIBLE || badge.getAlpha() <= 0f) continue; // 未显示的真实身份块不能用来唤醒整槽。
            String type = badge.getClass().getName(); // 仅使用本地 APK 已核实的控件类型，不访问等级或头衔的值。
            if (!"com.tencent.qqnt.aio.nick.memberlevel.TroopMemberLevelView2".equals(type) && !"com.tencent.qqnt.aio.mutualmark.TroopHonorView".equals(type)) continue; // 未知项绝不单独触发显示。
            if (actionable(badge) || actionable(block)) return true; // 必须由真实身份控件或其专用包装提供交互证据。
        }
        return false; // 其他变化按原生可见性处理。
    }

    private Pass handBack(LinearLayout line) { // 原为 GONE 的组首已经内绘后才出现可操作身份时，不能只撤销图形让整排消失。
        if (nativeVisibility < 0) return Pass.DRAW; // 从未接管的外槽保持宿主原状，避免在稳定帧反复查询消息。
        boolean candidate = nativeVisibility == View.GONE && frame.getVisibility() == View.GONE && appliedTop >= 0 && strip == line && identityAction(line); // 仅已完成本轮留位且迟到身份命中的同排可申请临时显示。
        release(); // 先撤回覆盖层及模块内距，原先可见的槽按原值正常恢复。
        if (candidate && liveTitle() && frame.getVisibility() == View.GONE && identityAction(line)) { // 归还布局可能重入，写入前重新核实同消息、同排和当前显隐。
            revealed = line; // 先登记唯一写入来源，若回调失败仍能撤销。
            frame.setVisibility(View.VISIBLE); // 只让已确认的原生身份与昵称在原槽交互，不复制热区或字符。
            report(1024, "已确认同一条组首消息的迟到交互身份，暂时恢复原生昵称槽。"); // 不输出具体身份或控件对象。
        }
        return Pass.RESTORED; // 等原生按最新外槽和内距重新布局。
    }

    static final class Placement { // 可点击槽的几何和所有权校验不依赖 Android 视图，供生产分支和单测共用。
        private Placement() {} // 不创建跨行状态。

        static boolean fits(int x, int y, int width, int height, int rowWidth, int rowHeight, int span, int band) { // 点击框必须同时位于实测标题带和当前行内。
            return x >= 0 && y >= 0 && width > 0 && height > 0 && width <= span && height <= band && (long) x + width <= rowWidth && (long) y + height <= rowHeight; // 用长整数拒绝越界回绕，不靠裁剪缩小点击区。
        }

        static boolean owns(Object saved, Object current, int height, int margin) { // 宿主可能整体替换参数，也可能在原对象上回写。
            return saved != null && saved == current && height == 1 && margin == 0; // 只有同一对象且折叠值仍归本轮才继续定位。
        }

        static int restore(int live, int applied, int original) { // 单独核对高度和外距的最后写值。
            return live == applied ? original : live; // 只交还本轮仍持有的属性，不覆盖宿主后写。
        }
    }

    private boolean canDock(LinearLayout line) { // 4050 主昵称在 MainNickNameBlock.h 绑定点击，不能把它当无交互图形覆盖。
        if (!plainSlot(line) || row.getId() != TEMPLATE_LAYOUT || (!actionable(watched) && !identityAction(line))) return false; // 只接管已知主点击或等级、荣誉块，不猜测未知热区。
        if (!(frame.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp) || lp.height != ViewGroup.LayoutParams.WRAP_CONTENT || lp.topMargin < 0) return false; // 仅兼容原生自适应槽，不改固定高度模板。
        if (frame.getPaddingLeft() != 0 || frame.getPaddingRight() != 0 || frame.getPaddingTop() != 0 || frame.getPaddingBottom() != 0) return false; // 原槽绘制面必须和昵称横排对齐。
        return frame.getStateListAnimator() == null && frame.getAnimation() == null && frame.getElevation() == 0f && frame.getTranslationZ() == 0f && body.getZ() == 0f; // 不接管已有动画或其他层级变换。
    }

    private boolean docked() { // 只有本次原生槽仍有效时才允许定位和绘制媒体底色。
        return dock != null && Placement.owns(dock, frame.getLayoutParams(), dock.height, dock.topMargin) && lifted && frame.getTranslationZ() == 1f && frame.getVisibility() == View.VISIBLE && frame.getZ() > body.getZ(); // 同步检查点击排序仍在气泡之前。
    }

    private boolean modeReady(LinearLayout line) { // 真实控件和无交互内绘分开核对，不能混用显隐条件。
        return dock == null ? frame.getVisibility() == View.GONE && transferable(line) : docked() && plainSlot(line); // 可点击横排由原生槽绘制，图形只可铺媒体底。
    }

    private boolean positionSlot(int available) { // 保持原父链、原点击监听和无障碍节点，只更新本行原生槽的实际位置。
        int x = origin + left, y = titleTop; // 媒体从图像左缘算起，文字从背景起点算起。
        for (View node = host; node != row; ) { // 只沿气泡到共同模板的真实父链换算。
            if (!node.getMatrix().isIdentity() || !(node.getParent() instanceof View parent)) return false; // 缩放、平移或断链状态不猜测点击区域。
            x += node.getLeft() - (parent == row ? 0 : parent.getScrollX()); // 抵消中间容器滚动，不重复扣除共同父级的滚动量。
            y += node.getTop() - (parent == row ? 0 : parent.getScrollY()); // 纵向同样只转换到本行内容坐标。
            node = parent; // 到达模板即停止，不扫描其他行。
        }
        int width = strip.getWidth(), height = strip.getHeight(); // 用包含实时身份块的整排实测尺寸定位。
        if (!Placement.fits(x, y, width, height, row.getWidth(), row.getHeight(), available, appliedTop - titleTop - gap)) return false; // 没有真实净空时不得遮挡正文。
        frame.forceLayout(); // 撤销父模板按单像素占位生成的旧测量缓存。
        frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)); // 原生热区和整排使用同一宽高。
        if (!sameRow() || !docked() || !usable(watched)) return false; // 测量中若已换绑，不再布局旧对象。
        frame.layout(x, y, x + width, y + height); // 在模板约束布局完成后同时定位画面和原生触摸边界。
        return sameRow() && docked() && label(frame) == watched && usable(watched) && plainSlot(strip) && frame.getLeft() == x && frame.getTop() == y && frame.getWidth() == width && frame.getHeight() == height && strip.getLeft() == 0 && strip.getTop() == 0 && strip.getWidth() == width && strip.getHeight() == height && intact(strip, 0); // 宿主若重新排版、裁切或换项，立即回退整排。
    }

    private void undock() { // 离窗、清空、换绑及留位失败都要交还原生槽。
        ViewGroup.MarginLayoutParams lp = dock; // 只操作本次写入的参数，不按编号查找替代对象。
        dock = null; // 先使后续帧和重复清理失效。
        if (lp == null) return; // 无交互内绘模式没有修改原生层级。
        if (lifted) undo(() -> { // 只撤回本轮仍持有的层级。
            if (frame.getTranslationZ() == 1f) frame.setTranslationZ(0f); // 原槽起初层级为零，不覆盖后续动画的其他值。
        });
        lifted = false; // 重复撤销不再接触槽的层级。
        undo(() -> { // 保留被宿主单独更新过的高度或外距。
            if (frame.getLayoutParams() != lp) return; // 新参数对象不能用旧基线还原。
            lp.height = Placement.restore(lp.height, 1, ViewGroup.LayoutParams.WRAP_CONTENT); // 只归还由自适应高度压缩出的单像素占位。
            lp.topMargin = Placement.restore(lp.topMargin, 0, originalMargin); // 外距若已另写则保留新值。
            frame.setLayoutParams(lp); // 通知父模板按恢复后的参数重新安放原生槽。
        });
        if (nativeVisibility == View.GONE) undo(() -> { // 原来隐藏的组首不能在下一次复用时留下可点击标题。
            if (frame.getParent() == row && frame.getVisibility() == View.VISIBLE) frame.setVisibility(View.GONE); // 不改变已移到别行或后来被设为隐身的槽。
        });
    }

    private void pad(int top) { // 只写顶边，其他三边取当前值，兼容时间层调整底距。
        if (host.isPaddingRelative()) host.setPaddingRelative(host.getPaddingStart(), top, host.getPaddingEnd(), host.getPaddingBottom()); // 保留起止方向语义。
        else host.setPadding(host.getPaddingLeft(), top, host.getPaddingRight(), host.getPaddingBottom()); // 保留物理方向语义。
    }

    private static boolean intact(ViewGroup parent, int depth) { // 验证整排实际布局，不能只凭主昵称宽度推断铭牌也放得下。
        if (depth > 6 || parent.getScrollX() != 0 || parent.getScrollY() != 0) return false; // 未知深度或局部滚动不猜测可用边界。
        for (int i = 0; i < parent.getChildCount(); i++) { // 包括 LazyNickBlock 后续装入的等级、头衔和图片容器。
            View child = parent.getChildAt(i); // 直接检查仍挂在这一层的真实控件。
            if (child.getVisibility() != View.VISIBLE) continue; // 原生未启用的标记不占用可见内容。
            if (child.getParent() != parent || !child.getMatrix().isIdentity() || child.getLeft() < 0 || child.getTop() < 0 || child.getRight() > parent.getWidth() || child.getBottom() > parent.getHeight()) return false; // 变换、断链和越界均不能裁掉后继续画。
            if (child.getWidth() <= 0 || child.getHeight() <= 0) { // 延迟槽可以尚未装入任何视图，但不能压扁已存在的身份块。
                if (child instanceof FrameLayout blank && blank.getChildCount() == 0 && blank.getBackground() == null && blank.getForeground() == null) continue; // 只放行无画面的空占位。
                return false; // 已填充的零尺寸叶子不能视作绘制成功。
            }
            if (((child.getMeasuredWidthAndState() | child.getMeasuredHeightAndState()) & View.MEASURED_STATE_TOO_SMALL) != 0) return false; // 不吞下原生明确报告放不下的标记。
            if (child instanceof TextView text && (text.getLayout() == null || text.getLineCount() != 1 || text.getLayout().getEllipsisCount(0) != 0)) return false; // 不读取文字，只拒绝换行或省略的标签。
            if (child instanceof ViewGroup nested && !intact(nested, depth + 1)) return false; // 内部铭牌也必须完全位于自己的框内。
        }
        return true; // 所有可见块均有完整的实测位置。
    }

    private boolean measureTitle(int available) { // 无交互时借用隐藏横排，有点击时保留真实槽和原生身份控件。
        if (available <= 0 || available > 0x00FFFFFF || !modeReady(strip)) return false; // 仅在当前模式持有整排时测量。
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED); // 让原生标记和字号共同决定高度。
        strip.forceLayout(); // 同尺寸晚填也重新核对横排权重。
        strip.measure(View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST), heightSpec); // 用气泡实宽上限先求紧凑自然宽度。
        int width = strip.getMeasuredWidth(); // 这里包括主昵称两侧的全部原生控件和间隔。
        if (width <= 0 || width > available) return false; // 不允许横排溢出气泡。
        strip.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), heightSpec); // 按真实宽度把非权重铭牌以外的余量交还主昵称。
        int height = strip.getMeasuredHeight(); // 取权重分配后的最终行高。
        if (height <= 0 || height > 0x00FFFFFF || strip.getMeasuredWidth() != width) return false; // 异常规格按整排失败处理。
        strip.layout(0, 0, width, height); // 不改任何子项的参数、内容、可见性或父级。
        return sameRow() && label(frame) == watched && usable(watched) && strip.getWidth() == width && strip.getHeight() == height && intact(strip, 0); // 布局回调后重新确认本行主标签和所有身份块。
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

    private boolean widen() { // 仅以原生整排所需宽度申请气泡下限。
        int needed = left + strip.getWidth() + right; // 为昵称前后的实时标记同时留位。
        int current = host.getMinimumWidth(); // 时间层可能先于本次异步填充接管宽度下限。
        if (media || needed <= host.getWidth() || needed <= current) return false; // 已满足或已有同等请求时不重复改变布局。
        if (appliedWidth >= 0 && current != appliedWidth) return false; // 其他层后来接管了下限，不能用本轮旧基线覆盖它。
        if (appliedWidth < 0) originalWidth = current; // 再次扩宽也必须还原到首次写入前，而不是中间值。
        appliedWidth = needed; // 先记录最后写值，失败清理只撤回仍属于本轮的修改。
        ChatRows.width(target, needed); // 与行装饰共用宽度登记，兼容时间层先后顺序。
        host.setMinimumWidth(needed); // 不设置固定宽度，下一帧仍按父级实际给出的空间复核。
        return true; // 只有真正发起布局请求才推迟绘制。
    }

    private void reserve() { // 仅在窗口已许可暂缓本帧后写入原槽和气泡留位，不能在放行帧插入未完成的标题。
        strip = (LinearLayout) watched.getParent(); // 记录同一行的原生横排，后续绘制不得换用其他对象。
        nativeVisibility = frame.getVisibility(); // 重试时以宿主最新可见性为基准。
        if (canDock(strip)) { // 有点击的昵称必须由真实原生槽承载，不能仅仅复制画面。
            dock = (ViewGroup.MarginLayoutParams) frame.getLayoutParams(); // 沿用模板专用参数和全部横向约束。
            originalMargin = dock.topMargin; // 保存本轮压缩之前的顶部外距。
            dock.height = 1; // 约束布局中零高会触发匹配约束，单像素占位避免仍占原有整排高度。
            dock.topMargin = 0; // 气泡上方不再重复保留昵称外距。
            frame.setLayoutParams(dock); // 下方气泡仍按模板原约束接在折叠槽之后。
            lifted = true; // 写前登记，若中途异常仍能精确撤回。
            frame.setTranslationZ(1f); // 气泡在模板中顺序靠后，需抬高原槽以同时恢复绘制和触摸优先级。
            if (nativeVisibility == View.GONE) frame.setVisibility(View.VISIBLE); // 仅为已核实同一消息、同一标签的组首启用原槽。
        } else if (nativeVisibility != View.GONE) frame.setVisibility(View.GONE); // 仅允许无交互的横排走原覆盖图形路径。
        originalTop = host.getPaddingTop(); // 保存未加标题的基准上内距。
        contentHeight = StampFit.bodyHeight(host.getHeight(), originalTop, host.getPaddingBottom()); // 无标准行框时必须保留原内容高度。
        if (originalTop < 0 || contentHeight <= 0) { // 原有布局无法容纳内容时不覆盖它。
            recover(); // 由本轮恢复路径交还已经修改的属性，不再申请第二次窗口额度。
            return; // 结束此次留位，禁止在撤销后继续写入标题。
        }
        left = media ? 4 * gap : Math.max(6 * gap, host.getPaddingLeft()); // 接收侧尽量与正文起点对齐并避开圆角。
        right = media ? 4 * gap : Math.max(3 * gap, host.getPaddingRight()); // 窄媒体和引用也给右上角留位。
        titleTop = media ? originalTop + 3 * gap : Math.max(originalTop, 5 * gap); // 正文保留上方透明间距，媒体留出顶角净空。
        int safe = safeWidth(); // 将昵称最大测量宽度限定在当前行可用范围内。
        int limit = Math.min(safe, Math.max(target.getWidth(), Math.min(row.getWidth() / 2, 100 * gap))); // 短句先保留紧凑布局，不能超过安全上限。
        if (!measureTitle(limit - left - right)) { // 紧凑宽度下的换行不再立即放弃整个标题。
            if (limit >= safe || !measureTitle(safe - left - right)) { // 仅以行内最大安全宽度再测一次，仍非单行则恢复原生，不裁字或改写文本。
                recover(); // 由本轮恢复路径交还已经修改的属性，不再申请第二次窗口额度。
                return; // 结束此次留位，禁止在撤销后继续写入标题。
            }
        }
        widen(); // 初次可与上内距一起申请，下一帧只按实际宽度绘制。
        int top = titleTop + strip.getHeight() + (media ? 3 * gap : gap); // 按整排行高保护比昵称更高的徽标和正文净空。
        int extra = top - originalTop; // 每轮只增加一次标题带。
        originalHeight = host.getMinimumHeight(); // 最小行框可能高于单行字体自然高度。
        if (extra <= 0 || (long) extra + host.getHeight() > 0x00FFFFFF || (long) extra + originalHeight > 0x00FFFFFF) { // 拒绝高度溢出与异常测量。
            recover(); // 由本轮恢复路径交还已经修改的属性，不再申请第二次窗口额度。
            return; // 结束此次留位，禁止在撤销后继续写入标题。
        }
        if (originalHeight > 0) { // 保护原最小行框，不挤压单行正文。
            appliedHeight = originalHeight + extra; // 登记本次增加的高度下限。
            host.setMinimumHeight(appliedHeight); // 不设固定高度，保留多行自然增长能力。
        }
        appliedTop = top; // 写入前登记唯一的顶部留位值。
        pad(appliedTop); // 标题内距与原生外槽收起在同一轮生效。
        dirty = false; // 下一帧使用实测几何复核，期间发生重填会重新标脏。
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
            return MediaAnchor.fitsHeader(origin, point[1] - y, target.getWidth(), target.getHeight(), host.getWidth(), appliedTop, available, contentHeight); // 实际媒体四边均须落入标题下方的原有净空，不能挤压或截掉图像。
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

    @Override // 整个昵称控制器只有这里可以暂缓绘制，同窗所有行、单图和迟到主体共用一次额度。
    public boolean onPreDraw() { // 只在真正需要重排时申请，稳定帧与未确认的原生槽直接放行。
        ViewTreeObserver tree = observer; // 保存进入时的确切窗口，清理可能注销观察器。
        boolean held = false; // 只有共享预算实际授权后才允许返回取消。
        try { // 窗口失效或宿主拒绝安装观察时不能阻断聊天页。
            if (closed || tree == null || !tree.isAlive() || !target.isAttachedToWindow() || target.getViewTreeObserver() != tree) return true; // 拒绝离窗、跨窗和过期监听。
            Pass pass = prepare(); // 先核实归属和实测空间，需新留位或补宽时暂不写入。
            if (pass == Pass.DRAW || !target.isAttachedToWindow() || target.getViewTreeObserver() != tree) return true; // 稳定画面或已离开原窗口都不占用额度。
            if (observer != tree && !(closed && pass == Pass.RESTORED)) return true; // 仅本轮主动清理后允许按进入时的原窗口申请一次重排。
            held = MediaSize.holdWindow(tree); // 同一轮预绘制共享一次暂缓；跨轮要等真实绘制完成，不能连挡两帧。
            if (pass == Pass.RESERVE) { // 还未留位的昵称在等待期间保留原生显示及热区。
                if (held) reserve(); // 同窗多行可一起完成首轮留位，不再一行占用一帧。
                else if (!MediaSize.wakeWindow(tree, target)) stop(); // 有等待中的绘制才登记一次解锁唤醒，窗口失效则交还宿主。
            } else if (pass == Pass.WIDEN) { // 横排已测过安全宽度，但只能在本趟允许重排时提交宽度下限。
                dirty = true; // 本轮宽度不足，禁止用旧边界画出半截覆盖标题。
                if (!liveTitle() || !modeReady(strip)) { stop(); return !held; } // 归属变化时仅撤销本次接管，保留已经申请的单次重排。
                if (held) { // 只有窗口许可才消耗该留位周期的一次补宽机会。
                    widthRetried = true; // 已真正尝试补宽，禁止宿主拒绝后无限重试。
                    if (!widen()) recover(); // 实际写入条件不满足才计为一次失败并退还布局。
                } else if (MediaSize.wakeWindow(tree, target)) { // 正等待本窗口实绘；保留已有顶距，解锁后重新测量。
                    if (dock != null) frame.layout(0, 0, 0, 0); // 临时清空尚未对齐的原生点击边界，下一趟由 positionSlot 按实宽重建。
                } else stop(); // 无法保证被唤醒时立即恢复原槽，不能留下没有标题的永久占位。
            }
        } catch (RuntimeException | LinkageError ignored) { // 仅撤销本次标题，不再递归申请窗口额度。
            stop(); // 清理可能已写入的部分属性，尊重后来接管的宿主值。
        }
        return !held; // 所有取消都必须持有同一窗口的真实授权，拒绝或失效时正常出画。
    }

    private Pass prepare() { // 已有标题通过实测即可继续显示，布局变更仅返回所需动作。
        try { // 宿主不兼容时只撤回本行标题。
            if (broken || !sameRow()) return stop(); // 绘制异常或换行立即退出。
            TextView name = label(frame); // 从本行专用横排重新核对唯一主昵称。
            if (name != watched) { // 异步替换标签不能沿用旧测量和监听。
                boolean changed = nativeVisibility >= 0 || revealed != null; // 内绘或临时显示原槽都需先撤销，不能跨主标签沿用。
                release(); // 更换观察对象前先归还原行空间。
                confirmed = null; // 身份依据不能越过换控件或暂时移除事件。
                boolean inserted = firstInsertion && name != null && !SEEN.containsKey(name); // 初次空槽只接收首次出现且未在其他绑定见过的主标签。
                firstInsertion = false; // 移除后挂回不再获得新建资格。
                watch(name); // 切断旧监听后只允许当前控件通知。
                sample(name, inserted ? name : null); // 后续替换必须等待自己的真实改写或空转非空。
                if (changed) return Pass.RESTORED; // 防止在旧内距上重复留位。
            } else if (name != null && (confirmed == null || name.length() == 0)) { // 补足同一标签没有触发文字回调的首次填充和清空。
                sample(name, null); // 只允许本轮亲自观察到空转非空，复用残留值不会随帧数获得确认。
            }
            if (dock != null && frame.getVisibility() != View.VISIBLE) return stop(); // 原生槽已被 TIM 主动收起时停止本轮接管，不能反复唤醒。
            if (!usable(name) || !target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) { // 未确认、空标签及不可见目标都不作画。
                if (nativeVisibility >= 0 || revealed != null) { // 清空或离开可见区域时也要撤回临时显示。
                    release(); // 先撤销内距和图形，不留空头部。
                    return Pass.RESTORED; // 还原后再放行绘制。
                }
                report(2, "组首昵称未确认填充或布局未就绪，保留 TIM 原状并等待更新。"); // 不输出姓名、长度或行号。
                return Pass.DRAW; // 未写入布局时不阻塞窗口。
            }
            LinearLayout line = (LinearLayout) name.getParent(); // usable 已核实当前标签、横排及其所属外槽。
            if (revealed != null) { // 临时交还期间不反复重装图形，也不再次覆盖宿主新写的显隐。
                if (revealed == line && frame.getVisibility() == View.VISIBLE && identityAction(line)) return Pass.DRAW; // 原生仍负责同排交互时只做轻量结构检查。
                release(); // 交互消失、换排或宿主重新接管时归还本轮显示权。
                return Pass.RESTORED; // 待下一次布局重新判断能否内绘。
            }
            if (dock == null && !transferable(line)) { // 交互横排不能进入只画图形的路径。
                if (!canDock(line)) { // 未知交互、额外内容或变换仍交还宿主。
                    report(256, "组首昵称槽结构、交互或动画不支持气泡内定位，保留原生交互。"); // 不把原槽回退报告为内绘成功。
                    return handBack(line); // 未核实的隐藏槽不主动显示。
                }
                if (nativeVisibility >= 0) { // 标题内绘之后才获得点击能力，先撤掉旧图和顶距再按原生槽重装。
                    release(); // 同一排不允许两份画面或留位。
                    return Pass.RESTORED; // 在原生几何还原后再定位。
                }
            }
            boolean reset = nativeVisibility >= 0 && (strip != line || !modeReady(line) || host.getPaddingTop() != appliedTop); // 宿主换参、层级失效或回写顶距都要复核。
            if (added && !reset && !dirty && !line.isLayoutRequested() && !name.isLayoutRequested() && intact(line, 0) && (dock == null || (!frame.isLayoutRequested() && frame.getHeight() == line.getHeight() && frame.getWidth() == line.getWidth()))) { // 模板重新压缩过原槽时不能跳过点击边界复核。
                if (dock == null && line.isDirty()) invalidateSelf(); // 真实原槽自行响应更新，仅图形模式需代为刷新。
                return Pass.DRAW; // 稳定滚动不重复测量或查询消息。
            }
            if (!liveTitle()) return stop(); // 只有在首次接管、晚填重排或有限恢复前才核实当前消息项。
            if (nativeVisibility < 0) return Pass.RESERVE; // 首次或恢复后需要重新留位，未获窗口许可前保持原生布局。
            if (reset || !room()) return recover(); // 同一绑定内原生回写或暂时空间不足才消耗有限恢复次数。
            int width = target.getWidth() - left - right; // 按真实留白审核整排宽度。
            if (!measureTitle(width)) { // 昵称不变而铭牌迟到也必须经过同一轮复排。
                if (media || widthRetried) return recover(); // 媒体不增宽，普通行单次留位只补一次扩宽。
                int safe = safeWidth(); // 重读当前行左右净空，不借用旋转前宽度。
                if (safe <= target.getWidth() || !measureTitle(safe - left - right)) return recover(); // 安全上限仍放不下就交还整排。
                return Pass.WIDEN; // 完整横排可以扩宽时先申请窗口额度，避免绘制旧宽度上的半截标题。
            }
            if (titleTop + strip.getHeight() > appliedTop - gap) return recover(); // 迟到的高标记需按新的整排行高重留空间。
            if (dock != null && !positionSlot(width)) return recover(); // 真实点击框必须和整排画面一起通过当前行净空检查。
            dirty = false; // 原生标题和气泡位置复核通过才允许绘制。
            setBounds(origin, 0, origin + target.getWidth(), appliedTop); // 图形只拥有顶部留白，不覆盖正文。
            if (!added) { // 同一绑定只安装一次标题。
                added = true; // 写前登记，安装失败也能精确撤销。
                if (dock == null || media) host.getOverlay().add(this); // 真实原槽由系统绘制，只有媒体仍需额外标题底色。
                if (dock != null) report(2048, "组首原生昵称横排已定位到气泡内留白，点击和身份控件仍由 TIM 处理。"); // 诊断只描述实测位置，不代表已验证用户操作。
            } else if (dock == null || media) invalidateSelf(); // 不给纯原生标题制造额外重绘。
            return Pass.DRAW; // 真实槽继续原生绘制，无交互图形由画布入口核验。
        } catch (RuntimeException | LinkageError ignored) { // 不输出异常详情或控件内容。
            return stop(); // 失败时撤销已生效的布局调整。
        }
    }

    @Override // 让已核实的本行控件直接绘制，不复制姓名或跨行保存画面。
    public void draw(Canvas canvas) { // 只占用实际气泡已让出的顶部区域。
        if (closed || broken || dirty || !added) return; // 排队的旧绘制不能沿用上条标题。
        int checkpoint = canvas.save(); // 所有出口都要归还画布状态。
        try { // 作画时再次复核父链、标签和留位归属。
            if (!sameRow() || label(frame) != watched || !usable(watched) || host.getPaddingTop() != appliedTop || !modeReady(strip) || strip.isLayoutRequested() || !intact(strip, 0)) { // 媒体底与无交互内绘都核对模式、归属和最新几何。
                dirty = true; // 不复用过时的标题画面。
                target.postInvalidateOnAnimation(); // 让下一次预绘制决定重测还是恢复原槽。
                return; // 不在遍历覆盖层时改动父子关系。
            }
            canvas.translate(host.getScrollX(), host.getScrollY()); // 将可见区域换算成控件自身绘制坐标。
            if (!canvas.clipRect(getBounds())) return; // 图形在可见区域以外时不报告成功。
            if (media) { // 媒体只在外壳新增的标题带上铺接收底色。
                float radius = Math.min(BubbleTheme.radiusPx(target.getResources().getDisplayMetrics().density), target.getWidth() / 2f); // 媒体标题上沿也使用配置圆角，但不能超过可见宽度的一半。
                canvas.drawRoundRect(origin, originalTop, origin + target.getWidth(), appliedTop + radius, radius, radius, getPaint()); // 下角延伸到裁剪线外，平接媒体而不遮挡图片。
            }
            if (dock != null) return; // 真实可点击横排由模板绘制，媒体这里只铺底，不重复绘制第二份昵称。
            canvas.translate(origin + left, titleTop); // 把完整原生横排放到已核准的气泡标题起点。
            if (!canvas.clipRect(0, 0, strip.getWidth(), strip.getHeight())) return; // 只裁剪到已完整容纳原生子项的横排边界。
            strip.draw(canvas); // 保留 TIM 当前行所有可见的群主、管理员、自定义铭牌、等级和昵称绘制，不另造标签。
            report(8, "已在组首气泡内绘制本行完整原生昵称横排，随同显示原生身份标记。"); // 不把某种具体角色是否存在写入日志。
        } catch (RuntimeException | LinkageError ignored) { // 自定义绘制异常不能中断消息列表。
            broken = true; // 禁止失败图形再次作画。
            target.postInvalidateOnAnimation(); // 下一次预绘制再撤销，不在遍历图层时移除自身。
        } finally { // 包含裁剪为空和宿主抛错的出口。
            canvas.restoreToCount(checkpoint); // 归还平移与裁剪，不污染正文和时间。
        }
    }

    private Pass recover() { // 只重试当前绑定的临时留位或外槽回写，绝不延时跨行复用。
        if (recoveries >= 2 || !sameRow() || label(frame) != watched || !usable(watched)) return stop(); // 预算耗尽、归属变化或填充证据丢失时永久交还本轮。
        recoveries++; // 在撤销前计数，重排和离窗不能刷新额度。
        release(); // 只撤销仍等于本次写值的属性，宿主新内距留给下一轮做基线。
        report(512, "组首外槽或留位被更新，已交回原生布局，下一次预绘制将限次复核同一行。"); // 只记录触发条件，不提前报告修复成功。
        return Pass.RESTORED; // 先让原生重新布局，下一次预绘制仍需逐项确认。
    }

    private Pass stop() { // 归属失效、绘制异常或有限恢复失败时停止接管。
        boolean changed = nativeVisibility >= 0; // 只有改过布局才需要推迟本帧。
        restore(); // 关闭事件入口并交还控件。
        report(32, "组首昵称归属、绘制或留位未通过核验，已停止内绘并尝试恢复 TIM 布局。"); // 区分回退和等待异步填充。
        return changed ? Pass.RESTORED : Pass.DRAW; // 只有确实撤销过留位才交给外层申请窗口重排。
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
            if (dock == null || media) undo(() -> host.getOverlay().remove(this)); // 纯原生模式未挂标题图形，不影响时间等其他装饰。
        }
        LinearLayout shown = revealed; // 取出临时显示时的原生横排，禁止按新名称反查其他行。
        revealed = null; // 先解除登记，避免显隐变化重入后重复撤销。
        if (shown != null) undo(() -> { // 已交给原生交互的标题没有内绘留位，也须独立清理。
            if (frame.getParent() == row && shown.getParent() == frame && watched != null && watched.getParent() == shown && frame.getVisibility() == View.VISIBLE) frame.setVisibility(View.GONE); // 仅撤回同一排仍保留的临时显示，尊重宿主后来写入的其他状态。
        });
        if (nativeVisibility < 0) return; // 没有内绘留位时不再改动布局。
        boolean hiddenByOverlay = dock == null; // 仅无交互图形模式可能主动把原来可见的槽设为隐藏。
        undock(); // 先归还可点击槽的层级、占位和原生隐藏状态，再恢复气泡空间。
        if (appliedTop >= 0) undo(() -> { // 顶边与时间底距独立恢复。
            if (host.getPaddingTop() == appliedTop) pad(originalTop); // 保留宿主或其他装饰后来修改的边距。
        });
        if (appliedHeight >= 0) undo(() -> { // 组首高度不带到下一条。
            if (host.getMinimumHeight() == appliedHeight) host.setMinimumHeight(originalHeight); // 宿主已重设的下限不覆盖。
        });
        if (appliedWidth >= 0) undo(() -> { // 宽度最终基线由行装饰兜底。
            if (host.getMinimumWidth() == appliedWidth) host.setMinimumWidth(originalWidth); // 不回写后来申请的其他宽度。
        });
        LinearLayout oldStrip = strip; // 只归还本轮借用的真实横排。
        strip = null; // 清除绘制来源，下一轮必须重新定位。
        if (oldStrip != null && oldStrip.getParent() == frame) undo(oldStrip::requestLayout); // 按原生父级规格还原权重、边距和子项布局。
        if (hiddenByOverlay) undo(() -> { // 原生交互模式不恢复自己没写过的隐藏状态，保留 TIM 后来的显隐。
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
        confirmed = null; // 清空本轮身份确认，回收对象不能用作后续消息的依据。
        fill.sample(null, false, null); // 清除本轮最后观察的对象和空态，不得跨消息使用。
        firstInsertion = false; // 关闭迟到新建信号入口。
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
