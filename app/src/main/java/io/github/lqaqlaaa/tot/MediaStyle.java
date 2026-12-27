package io.github.lqaqlaaa.tot; // 让媒体与回复复用普通气泡的分组、配色和留白规则。

import android.content.res.ColorStateList; // 为可换肤的引用卡提供按压反馈，不覆盖宿主着色。
import android.graphics.Outline; // 仅向系统声明媒体的可见边界，不访问其像素。
import android.graphics.Path; // 在支持路径裁剪的系统上描述四个不同的圆角。
import android.graphics.drawable.Drawable; // 保存原背景对象，复用时交还宿主。
import android.graphics.drawable.GradientDrawable; // 分别绘制内卡的柔色底与起始侧强调线。
import android.graphics.drawable.LayerDrawable; // 组合引用装饰并给外层气泡预留组间空隙。
import android.graphics.drawable.RippleDrawable; // 通过背景响应原控件的按压状态，不接管跳转。
import android.os.Build; // 在支持任意轮廓裁剪的系统上才启用分角路径。
import android.os.Looper; // 拒绝在非主线程写入可能被复用的控件。
import android.view.Gravity; // 将强调线固定在内卡文字起始侧并沿高度伸展。
import android.view.View; // 只操作绑定端交付的目标和已核实的内卡。
import android.view.ViewGroup; // 核对整行、引用外层及内卡的容器类型。
import android.view.ViewOutlineProvider; // 提供随目标实际尺寸更新的系统裁剪轮廓。
import java.lang.ref.WeakReference; // 防止清理函数直接持有列表行或媒体控件。

final class MediaStyle { // 不缓存消息或行对象，每次绑定都单独交付清理函数。
    private static final Runnable NONE = () -> {}; // 未接管控件时允许绑定端无条件调用清理。
    private static final int REPLY_ID = 0x7f09451b; // TIM 4.1.0 的引用选择容器，非外围前景布局。
    private static final int CARD_ID = 0x7f093e7c; // 引用布局包含的原文内卡，两条创建路径使用同一编号。
    private static final int PHOTO_ID = 0x7f0902f4; // 独立图片组件给实际图片设置的编号。
    private static final int VIDEO_ID = 0x7f0952ba; // 视频组件给播放容器设置的编号，不指向封面或按钮。

    private MediaStyle() {} // 禁止创建跨行共享可变状态的样式实例。

    static View target(View row, Object component) { // 仅配对同一次整行绑定交来的 f2 视图和 c2 实例。
        if (!(row instanceof ViewGroup) || component == null || Looper.myLooper() != Looper.getMainLooper()) return null; // 不在缺少行或非主线程时访问视图树。
        try { // 宿主视图查找异常不得中断原生列表绑定。
            String type = component.getClass().getName(); // 只取组件的二进制类名，不调用消息或身份接口。
            if ("com.tencent.mobileqq.aio.msglist.holder.component.reply.AIOReplyComponent".equals(type)) { // 只接受已核验的引用组件。
                View outer = row.findViewById(REPLY_ID); // 从本行定位真正承载背景的选择容器。
                if (findCard(outer) != null) return allowReply(outer) ? outer : null; // 两层归属可信且外层可改才允许后续样式和时间标记。
                Notice.NO_REPLY.log("引用外层或直属内卡不匹配，已保留原布局。"); // 区分布局不兼容和交互态保护。
            } else if ("com.tencent.mobileqq.aio.msglist.holder.component.pic.AIOPicContentComponent".equals(type)) { // 排除引用缩略图、多图及其他图片模板。
                View photo = row.findViewById(PHOTO_ID); // 只查找本行独立图片，不猜测任意图片子控件。
                if (photoTarget(photo)) return photo; // 编号和实际类型同时吻合才交付。
                Notice.NO_PHOTO.log("独立图片控件缺失或类型不匹配，已跳过。"); // 只报告首次失败，不记录对象信息。
            } else if ("com.tencent.mobileqq.aio.msglist.holder.component.video.AIOVideoContentComponent".equals(type)) { // 排除视频通话和其他消息模板。
                View video = row.findViewById(VIDEO_ID); // 直接定位视频主体，不沿用可能为空的外围布局。
                if (videoTarget(video)) return video; // 不把封面或独立播放表面当作时间标记宿主。
                Notice.NO_VIDEO.log("视频主体未挂载或类型不匹配，已跳过本次绑定。"); // 不阻止下一次实际绑定重新查找。
            }
        } catch (RuntimeException | LinkageError error) { // 版本或控件实现不兼容时拒绝猜测替代目标。
            warn(error); // 仅附异常类别，不读取异常消息。
        }
        return null; // 其他组件静默略过，查找失败也不回退到整行。
    }

    private static boolean matches(View view, int id, String type) { // 组件和控件分别比对全名，避免其他包中的同名控件误命中。
        return view != null && type.equals(view.getClass().getName()) && view.getId() == id; // 对已找到的实例再次核对实际编号。
    }

    static boolean replyTarget(View target) { // 对已由 target 核验的视图识别引用分支。
        return target instanceof ViewGroup && matches(target, REPLY_ID, "com.tencent.mobileqq.aio.msglist.holder.component.reply.AIOReplyLinearLayout"); // 不把前景包装或原文内卡当作外气泡。
    }

    private static boolean photoTarget(View target) { // 图片定位与写入共用相同类型边界。
        return matches(target, PHOTO_ID, "com.tencent.mobileqq.qqui.widget.RoundBubbleImageView"); // 仅接受独立图片的真实绘制视图。
    }

    static boolean videoTarget(View target) { // 供绑定端区分图片与视频的时间留位。
        return matches(target, VIDEO_ID, "com.tencent.mobileqq.qqnt.videoplay.api.component.BaseVideoView"); // 只匹配宿主实际添加的播放容器。
    }

    static Runnable media(View target, boolean outgoing, BubblePosition position) { // 仅为指定图片或视频容器设置轮廓，不访问播放子树。
        if (target == null || position == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 无效绑定不安排延迟写入。
        Runnable undo = NONE; // 在取得完整快照前失败时没有需要撤销的操作。
        try { // 将轮廓接口不兼容的影响限制在当前目标。
            boolean video = videoTarget(target); // 复核写入时的媒体类型，区分两类首次诊断。
            if (!video && !photoTarget(target)) return NONE; // 不给误传的引用或整行容器设置裁剪。
            float radius = BubbleTheme.radiusPx(target.getResources().getDisplayMetrics().density); // 与文字气泡共用常规圆角尺寸。
            if (!(radius > 0f)) return NONE; // 无有效密度时不替换原有轮廓。
            Corners corners = new Corners(target, outgoing, position, radius); // 在写入前保存原提供者和裁剪开关。
            undo = corners; // 先准备恢复路径，防止第二个设置失败后留下半套状态。
            target.setOutlineProvider(corners); // 仅改变这一层的绘制轮廓，保持布局和触摸事件不变。
            target.setClipToOutline(true); // 由系统裁剪当前视图，不读图、不替换视频表面。
            if (video) Notice.VIDEO.log("已为视频主体设置分组轮廓。"); // 仅确认轮廓设置，不声称播放表面已经裁剪。
            else Notice.PHOTO.log("已为独立图片设置分组轮廓。"); // 宿主自身的图片裁剪仍可能限制实际效果。
            return undo; // 交由绑定端在下一次复用之前同步清理。
        } catch (RuntimeException | LinkageError error) { // 宿主拒绝轮廓设置时优先保留原生显示。
            undo.run(); // 撤销已成功的部分，未写入时为空操作。
            warn(error); // 仅传递错误类别，不读取目标的内容。
            return NONE; // 当前绑定没有可继续管理的样式。
        }
    }

    private static final class Corners extends ViewOutlineProvider implements Runnable { // 以本次提供者的对象身份识别仍归本次管理的轮廓。
        private final WeakReference<View> owner; // 清理时才尝试取得仍然存活的目标。
        private final ViewOutlineProvider original; // 保留宿主原提供者，允许原值为 null。
        private final boolean clipped; // 记住宿主是否本来就启用了轮廓裁剪。
        private final float radius; // 保存未受控件尺寸限制的标准像素半径。
        private final boolean outgoing; // 决定接缝位于物理右侧还是左侧。
        private final BubblePosition position; // 固定本次上下接缝，避免重测时改变分组。
        private final float[] radii; // 只为支持非对称裁剪的分组行分配八个半径分量。
        private Path path; // 同一控件重测时复用路径，平台拒绝路径时停止尝试。

        Corners(View target, boolean outgoing, BubblePosition position, float radius) { // 在宿主轮廓仍完整时初始化本条裁剪。
            owner = new WeakReference<>(target); // 不将播放器或图片控件强引用进清理队列。
            original = target.getOutlineProvider(); // 记录替换前的原始对象而非复制某一帧的尺寸。
            clipped = target.getClipToOutline(); // 单独保存原开关，不假定其默认关闭。
            this.radius = radius; // 记录已校验的圆角尺寸。
            this.outgoing = outgoing; // 将发送侧映射到靠右的接缝。
            this.position = position; // 保留本行组内位置以计算两个独立的近侧角。
            if (Build.VERSION.SDK_INT >= 33 && position != BubblePosition.SINGLE) { // API 33 起任意路径才可用作裁剪，单条直接用圆角矩形。
                radii = new float[8]; // 顺时针为左上、右上、右下、左下各留横纵两个值。
                path = new Path(); // 给本提供者独享可变几何数据。
            } else { // API 26 至 32 即使能设置路径也不能保证沿其裁剪。
                radii = null; // 简单轮廓无需保存路径分量。
            }
        }

        @Override // 每次系统重建轮廓时使用最新尺寸，不必添加布局监听。
        public void getOutline(View view, Outline outline) { // 只读取视图宽高，不接触绘制内容。
            int w = view.getWidth(); // 获取当前媒体目标的实际宽度。
            int h = view.getHeight(); // 获取本次布局确定的高度。
            if (w <= 0 || h <= 0) { // 尚未完成布局时不能复用上一帧的形状。
                outline.setEmpty(); // 清除旧边界，等待系统随尺寸变化重算。
                return; // 不给空矩形构造路径。
            }
            float r = Math.min(radius, Math.min(w, h) * .5f); // 窄小缩略图的圆角不得越过短边中点。
            float top = position.joinTop() ? r / 3f : r; // 仅上接时缩小收发侧顶角，与经典气泡一致。
            float bottom = position.joinBottom() ? r / 3f : r; // 底角独立判断下接，不把首条与末条颠倒。
            if (Build.VERSION.SDK_INT >= 33 && path != null) { // 不在最低支持版本上调用高版本路径接口。
                radii[0] = radii[1] = outgoing ? r : top; // 左上仅在接收并上接时缩小。
                radii[2] = radii[3] = outgoing ? top : r; // 右上仅在发送并上接时缩小。
                radii[4] = radii[5] = outgoing ? bottom : r; // 右下仅在发送并下接时缩小。
                radii[6] = radii[7] = outgoing ? r : bottom; // 左下仅在接收并下接时缩小。
                try { // 绘制回调发生在绑定之后，须在此独立处理裁剪能力差异。
                    path.rewind(); // 清空旧尺寸对应的轮廓并保留路径缓冲。
                    path.addRoundRect(0f, 0f, w, h, radii, Path.Direction.CW); // 以目标自身边界闭合四角，不裁切相邻视图。
                    outline.setPath(path); // 向系统提交这次计算的非对称轮廓。
                    if (outline.canClip()) return; // 仅在平台确认能实际裁剪时使用该路径。
                } catch (RuntimeException | LinkageError ignored) { // 部分系统可能拒绝路径轮廓，继续走标准矩形。
                    path = null; // 对本次绑定禁用失败分支，避免每帧反复抛错。
                }
            }
            outline.setRoundRect(0, 0, w, h, (2f * r + top + bottom) / 4f); // 取四角均值降级，单条、单接和双接保留三档圆度。
        }

        @Override // 绑定端在重绑之前调用本次轮廓的清理函数。
        public void run() { // 已恢复或已被接管的目标不会再次改写。
            View view = owner.get(); // 只在清理过程中临时持有目标。
            if (view == null) return; // 已回收的行无需恢复。
            try { // 清理异常不能中断 TIM 的后续绑定。
                if (view.getOutlineProvider() != this) return; // 宿主或新一轮绑定已接管时不回写旧状态。
                try { // 裁剪开关和提供者分别尝试恢复。
                    view.setClipToOutline(clipped); // 先恢复原裁剪开关，避免旧提供者被额外启用。
                } finally { // 开关恢复失败也不能遗留本次轮廓。
                    if (view.getOutlineProvider() == this) view.setOutlineProvider(original); // 不覆盖回调期间由宿主接管的新提供者。
                }
            } catch (RuntimeException | LinkageError error) { // 将异常局限在当前控件。
                warn(error); // 只提示首次清理失败。
            }
        }
    }

    static Runnable reply(View target, boolean outgoing, boolean night, BubblePosition position) { // 外层由绑定端确定为实际选择容器，不查找正文或发送者。
        if (target == null || position == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 非主线程及缺少分组信息时不修改宿主。
        Runnable undo = NONE; // 两层快照均就绪之前不更改宿主。
        try { // 写入前再核对内卡归属，防止识别后发生重绑。
            View card = findCard(target); // 只接受本次外气泡直属的已知内卡。
            if (card == null || !allowReply(target)) return NONE; // 保护选择、按压和着色，不单独改动任意一层。
            float density = target.getResources().getDisplayMetrics().density; // 以宿主当前窗口密度换算所有留白。
            BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 共用文字气泡的尾侧留位及组间距离。
            if (box == null) return NONE; // 位置或密度无效时保持两层原样。
            int source = outgoing && !night ? 0xFF176CA5 : BubbleTheme.color(outgoing, night); // 新底板以深蓝作为日间发送基色，为 TIM 白字选择深底。
            int fill = HostPalette.fill(outgoing, night, source); // 跟随宿主日夜配色，不探测原生文字颜色。
            Drawable bubble = ClassicBubble.create(outgoing, fill, BubbleTheme.radiusPx(density), position); // 按分组创建独立的经典外层气泡。
            LayerDrawable frame = new LayerDrawable(new Drawable[]{bubble}); // 用单层承载外侧间距，避免改变父布局参数。
            frame.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 只内缩上下空隙，正文留白由外层控件承担。
            Skin outer = new Skin(target, frame); // 先记录选择容器的原背景和内距。
            Skin inner = replaceable(card) ? new Skin(card, panel(outgoing, night, density)) : null; // 内卡已有交互背景时原样保留其反馈和内距。
            undo = () -> { // 清理仅捕获弱持有控件的快照。
                try { // 先撤销内卡装饰，不触碰原生监听器。
                    if (inner != null) inner.restore(); // 跳过从未接管的内卡。
                } finally { // 内卡恢复异常不得阻断外层清理。
                    outer.restore(); // 按背景对象归属交还选择容器。
                }
            };
            outer.apply(target); // 先设置背景，防止其默认内距覆盖后续的测量值。
            target.setPadding(box.left, box.top, box.right, box.bottom); // 按物理方向一次写入正文、尾侧与组间留白。
            if (inner != null) { // 仅给普通底板增加强调线及按压涟漪。
                int start = Math.max(card.getPaddingStart(), Math.round(8f * density)); // 确保原文不会压住强调线，也不缩小已有起始留白。
                int end = card.getPaddingEnd(); // 原样保留内卡另一端的布局空间。
                inner.apply(card); // 仅替换背景，不改变点击、长按、前景及子视图。
                card.setPaddingRelative(start, inner.top, end, inner.bottom); // 按文字起始方向留线宽，保留原上下空间。
            }
            Notice.REPLY.log(inner == null ? "已设置引用外气泡，保留内卡原有交互样式。" : "已设置引用外气泡和带按压反馈的内卡。"); // 完成写入后再说明实际接管范围。
            return undo; // 交付本次实际接管的各层恢复操作。
        } catch (RuntimeException | LinkageError error) { // 任一层写入失败都不能遗留另一层的半成品。
            undo.run(); // 按归属恢复已经接管的部分。
            warn(error); // 对宿主接口差异只输出脱敏提示。
            return NONE; // 失败后仍提供可直接调用的清理函数。
        }
    }

    private static View findCard(View outer) { // 依据代码与 XML 两条已核验的布局路径检查直接归属。
        if (!replyTarget(outer)) return null; // 先确认外气泡类型和编号，再进入其子树。
        View card = outer.findViewById(CARD_ID); // 不在整行其他组件内寻找替代卡片。
        if (!(card instanceof ViewGroup) || card.getParent() != outer) return null; // 排除嵌套引用、脱离容器的旧卡及错误父级。
        return matches(card, CARD_ID, "com.tencent.mobileqq.aio.msglist.holder.component.reply.ReplyTextRelativeLayout") ? card : null; // 完整类型和编号都成立才交付原生内卡。
    }

    private static boolean allowReply(View outer) { // 识别和写入共用外层保护条件，避免在选择状态下追加留白。
        if (replaceable(outer)) return true; // 普通静态背景可以继续换肤。
        Notice.PROTECTED.log("引用外层处于交互态或带动态背景、着色，保留原布局。"); // 不记录具体选中内容或会话。
        return false; // 保留宿主现有的两层背景和内距。
    }

    private static boolean replaceable(View view) { // 不拆除宿主的选择器、涟漪、动态着色和过渡效果。
        if (!view.isEnabled() || view.isSelected() || view.isActivated() || view.isPressed()) return false; // 不覆盖当前禁用、选择、激活或按压反馈。
        if (view.getBackgroundTintList() != null || view.getBackgroundTintMode() != null) return false; // 不清空着色规则，也不让新底图继承未知混合方式。
        Drawable background = view.getBackground(); // 只检查背景属性，不访问文字、图片或标签。
        return background == null || (!(background instanceof RippleDrawable) && !background.isStateful() && background.getColorFilter() == null && background.getAlpha() == 255); // 保留状态图、滤镜及正在淡入淡出的底板。
    }

    private static Drawable panel(boolean outgoing, boolean night, float density) { // 在原卡片背景中完成装饰，不新增会截获触摸的视图。
        GradientDrawable base = new GradientDrawable(); // 为每条引用创建独立柔色底。
        base.setColor(night ? 0x16FFFFFF : outgoing ? 0x16000000 : 0x142A87C5); // 夜间微亮、日间发送微暗、日间接收微蓝，保留原字色对比。
        base.setCornerRadius(6f * density); // 内卡圆角小于外层，区分引用和当前回复。
        int width = Math.max(1, Math.round(3f * density)); // 强调线在低密度下至少占一个像素。
        GradientDrawable bar = new GradientDrawable(); // 单独绘制起始侧色条而不在正文上叠加遮罩。
        bar.setColor(outgoing ? 0xFFABF0CC : night ? 0xFF81C8FF : 0xFF2784BC); // 发送用浅绿，接收按夜间亮度调整蓝色。
        bar.setCornerRadius(width * .5f); // 将强调线两端收成圆头。
        LayerDrawable layers = new LayerDrawable(new Drawable[]{base, bar}); // 将强调线绘制在柔色底板之上。
        layers.setLayerWidth(1, width); // 只固定色条宽度，不影响卡片测量宽度。
        layers.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL); // 让色条与相对内距同向，随多行内容自动增高。
        return new RippleDrawable(ColorStateList.valueOf(night || outgoing ? 0x26FFFFFF : 0x202787BC), layers, null); // 沿用宿主按压事件提供反馈，不注册点击监听。
    }

    private static final class Skin { // 每层只保存接管的背景与原始内距语义，不改宿主着色。
        private final WeakReference<View> owner; // 行回收后无需由清理函数继续保留控件。
        private final Drawable before; // 保存原背景本身，包括原有的交互状态图层。
        private final Drawable installed; // 用本次新背景的身份防止过期清理覆盖新样式。
        private final boolean relative; // 区分逻辑起止内距和物理左右内距。
        private final int first; // 保存原起始或左侧内距。
        private final int top; // 保存原上内距，避免重复绑定累加空白。
        private final int last; // 保存原结束或右侧内距。
        private final int bottom; // 保存原下内距以恢复原生高度。

        Skin(View view, Drawable installed) { // 在控件仍使用原背景时采集恢复所需的最小状态。
            owner = new WeakReference<>(view); // 不在清理记录中强持有选择容器或内卡。
            before = view.getBackground(); // 不修改旧背景的颜色或共享常量状态。
            this.installed = installed; // 将此快照与本次独享的替换背景绑定。
            relative = view.isPaddingRelative(); // 按原来的边距模式读取对应数值。
            first = relative ? view.getPaddingStart() : view.getPaddingLeft(); // 保存逻辑起点或物理左边。
            top = view.getPaddingTop(); // 记录尚未受新背景影响的上内距。
            last = relative ? view.getPaddingEnd() : view.getPaddingRight(); // 保存逻辑终点或物理右边。
            bottom = view.getPaddingBottom(); // 记录原有下内距。
        }

        void apply(View view) { // 只在绑定调用栈内强引用当前控件。
            view.setBackground(installed); // 只安装本层独有的背景，不修改旧背景或着色属性。
        }

        void restore() { // 每层独立恢复，内卡失效不妨碍外层恢复。
            View view = owner.get(); // 取出仍然存活的原控件。
            if (view == null) return; // 控件已被回收时无需操作。
            try { // 隔离宿主自定义背景或边距实现的异常。
                if (view.getBackground() != installed) return; // 已被宿主替换或已清理时不重复写入。
                try { // 宿主恢复旧背景时可能同时写入默认边距。
                    view.setBackground(before); // 原样交还宿主的背景对象。
                } finally { // 即使背景设置中途失败，也尝试恢复本次改过的内距。
                    Drawable current = view.getBackground(); // 重新确认没有其他样式在恢复期间接管。
                    if (current == before || current == installed) { // 不覆盖第三方已换图后的布局。
                        if (relative) view.setPaddingRelative(first, top, last, bottom); // 恢复原先随布局方向变化的内距。
                        else view.setPadding(first, top, last, bottom); // 固定左右的控件仍按物理方向恢复。
                    }
                }
            } catch (RuntimeException | LinkageError error) { // 单层恢复失败时仍允许下一层清理。
                warn(error); // 不输出宿主对象或异常正文。
            }
        }
    }

    private enum Notice { // 由主线程按诊断原因去重，不保留任何行、组件或消息。
        NO_REPLY, NO_PHOTO, NO_VIDEO, PROTECTED, REPLY, PHOTO, VIDEO, ERROR; // 查找失败、保护、实际写入与异常分别只报首次。
        private boolean sent; // 限制当前类别的输出，不阻止后续绑定继续尝试。

        void log(String text) { // 只接收固定说明或异常类别。
            if (sent) return; // 滚动复用不重复打印同一原因。
            sent = true; // 日志接口发生重入也只尝试一次。
            try { // 诊断渠道不可用时不影响界面和清理。
                TotEntry.log(text); // 沿用模块统一的运行诊断入口。
            } catch (RuntimeException | LinkageError ignored) { // 日志本身不可用时不递归报告。
                return; // 保留原操作结果，继续宿主流程。
            }
        }
    }

    private static void warn(Throwable error) { // 不记录异常正文、堆栈或宿主对象。
        Notice.ERROR.log("媒体或引用控件识别、换肤或恢复异常，已停止本次操作：" + error.getClass().getSimpleName()); // 只附异常类型以便排查兼容性。
    }
}
