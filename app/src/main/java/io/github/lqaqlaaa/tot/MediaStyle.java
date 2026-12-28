package io.github.lqaqlaaa.tot; // 让媒体与回复复用普通气泡的分组、配色和留白规则。

import android.content.res.ColorStateList; // 为可换肤的引用卡提供按压反馈，不覆盖宿主着色。
import android.graphics.Canvas; // 只在竖标真正绘制后记录首次成功，不读取画布内容。
import android.graphics.Outline; // 仅向系统声明媒体的可见边界，不访问其像素。
import android.graphics.Path; // 在支持路径裁剪的系统上描述四个不同的圆角。
import android.graphics.Rect; // 分开记住三层各自写入的物理内距，解绑时核实归属。
import android.graphics.drawable.Drawable; // 保存原背景对象，复用时交还宿主。
import android.graphics.drawable.GradientDrawable; // 分别绘制内卡柔色底和不受背景影响的左侧竖标。
import android.graphics.drawable.LayerDrawable; // 只给外气泡预留组间空隙，不再用图层重力定位竖标。
import android.graphics.drawable.RippleDrawable; // 通过背景响应原控件的按压状态，不接管跳转。
import android.os.Build; // 在支持任意轮廓裁剪的系统上才启用分角路径。
import android.os.Looper; // 拒绝在非主线程写入可能被复用的控件。
import android.view.View; // 只操作绑定端交付的目标和已核实的内卡。
import android.view.ViewGroup; // 核对整行、引用外层及内卡的容器类型。
import android.view.ViewOutlineProvider; // 提供随目标实际尺寸更新的系统裁剪轮廓。
import android.widget.LinearLayout; // 仅对宿主选择容器下的直属内卡复制线性布局参数。
import android.widget.RelativeLayout; // 验证真正承载引用内距的第三层内容容器。
import java.lang.ref.WeakReference; // 防止清理函数直接持有列表行或媒体控件。

final class MediaStyle { // 不缓存消息或行对象，每次绑定都单独交付清理函数。
    private static final Runnable NONE = () -> {}; // 未接管控件时允许绑定端无条件调用清理。
    private static final int REPLY_ID = 0x7f09451b; // TIM 4.1.0 的引用选择容器，非外围前景布局。
    private static final int CARD_ID = 0x7f093e7c; // 引用布局包含的原文内卡，两条创建路径使用同一编号。
    private static final int CONTENT_ID = 0x7f093e6b; // TIM 4.1.0 引用内卡下的直属内容层，布局和绑定都会给它加内距。
    static final int REPLY_TEXT_ID = 0x7f0902d1; // TIM 4.1.0 混排文字工厂也使用单表情的编号，必须结合引用卡后的位置和正文类型核对。
    private static final int PHOTO_ID = 0x7f0902f4; // 独立图片组件给实际图片设置的编号。
    private static final int VIDEO_ID = 0x7f0952ba; // 视频组件给播放容器设置的编号，不指向封面或按钮。

    private MediaStyle() {} // 禁止创建跨行共享可变状态的样式实例。

    static View target(View row, Object component) { // 仅配对同一次整行绑定交来的 f2 视图和 c2 实例。
        if (!(row instanceof ViewGroup) || component == null || Looper.myLooper() != Looper.getMainLooper()) return null; // 不在缺少行或非主线程时访问视图树。
        try { // 宿主视图查找异常不得中断原生列表绑定。
            String type = component.getClass().getName(); // 只取组件的二进制类名，不调用消息或身份接口。
            if ("com.tencent.mobileqq.aio.msglist.holder.component.reply.AIOReplyComponent".equals(type)) { // 只接受已核验的引用组件。
                View outer = row.findViewById(REPLY_ID); // 从本行定位真正承载背景的选择容器。
                View card = findCard(outer); // 同时验证外层、内卡和承载留白的内容层，不降级到整行。
                if (card != null) return allowReply(outer) && allowReply(card) ? outer : null; // 交互中不改测量，动态背景本身不再阻断竖标。
                Notice.NO_REPLY.log("引用选择容器、内卡或内容层不匹配，已保留原布局。"); // 区分布局不兼容和交互态保护。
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
            float density = target.getResources().getDisplayMetrics().density; // 把窗口密度异常与用户选择的零圆角分开。
            if (!Float.isFinite(density) || density <= 0f) return NONE; // 密度无效时不接管宿主裁剪。
            float radius = BubbleTheme.radiusPx(density); // 正常密度下沿用与文字相同的配置。
            if (radius == 0f && Appearance.current().radius != 0) return NONE; // 计算溢出时保留原轮廓，明确选择直角的设置除外。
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
            if (Build.VERSION.SDK_INT >= 33 && radius > 0f && position != BubblePosition.SINGLE) { // API 33 起任意路径才可用作裁剪，单条直接用圆角矩形。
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
            if (radius == 0f) { // 用户选择直角时覆盖宿主外部轮廓，不改变图片自身像素或内部遮罩。
                outline.setRect(0, 0, w, h); // 在全部支持版本使用实际宽高的矩形裁剪。
                return; // 不再构造零半径圆角路径。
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

    static Runnable reply(View target, boolean outgoing, boolean night, BubblePosition position) { // 保留引用入口，把同一外框、原文卡和内容层交给正文复核。
        if (target == null || position == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 非主线程及缺少分组信息时不修改宿主。
        Runnable undo = NONE; // 三层快照和竖标清理句柄就绪之后才开始写入。
        try { // 写入前再核对内卡归属，防止识别后发生重绑。
            View card = findCard(target); // 只接受本次外气泡直属的已知内卡。
            if (card == null || !allowReply(target) || !allowReply(card)) return NONE; // 不干扰禁用、选择和正在按压的宿主控件。
            View content = replyContent(card); // 核对直属且唯一的内容层，不读取预览文字。
            if (!sameReply(target, card, content)) return NONE; // 写入前再次确认两层仍在原外框内。
            float density = target.getResources().getDisplayMetrics().density; // 以宿主当前窗口密度换算所有留白。
            BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 只复用普通气泡的上下组间距，避免重复套用正文内距。
            if (box == null) return NONE; // 位置或密度无效时保持所有层原样。
            int edge = Math.max(1, Math.round(6f * density)); // 外层主体两侧各留六个密度像素，容纳圆角而不挤占内卡。
            int left = outgoing ? edge : Math.round(12f * density); // 接收侧在物理左边另留半个常规圆角给尾部。
            int right = outgoing ? Math.round(12f * density) : edge; // 发送侧仅镜像尾部留位，不镜像引用竖标。
            int vertical = Math.max(1, Math.round(5f * density)); // 外层顶部和内容层底部各留五个密度像素。
            int fill = HostPalette.fill(outgoing, night, BubbleTheme.color(outgoing, night)); // 使用当前主题的引用底色，正文对比度由独立恢复栈处理。
            Drawable bubble = ClassicBubble.create(outgoing, fill, BubbleTheme.radiusPx(density), position); // 按分组创建独立的经典外层气泡。
            LayerDrawable frame = new LayerDrawable(new Drawable[]{bubble}); // 用单层承载外侧间距，避免改变父布局参数。
            frame.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 只内缩上下空隙，正文留白由外层控件承担。
            Skin outer = new Skin(target, replaceable(target) ? frame : null); // 着色或有状态的宿主外底原样保留，仍可独立收紧内距。
            boolean dark = outer.installed == null ? outgoing || night : HostPalette.ink(fill) == 0xFFFFFFFF; // 可换底时以实际填色决定左标明暗，动态皮肤沿用原策略。
            Preview preview = new Preview(outgoing, night, dark, density, right, edge, vertical); // 内卡可替换，气泡外层仍只绑定一次。
            ReplyLayout lines = new ReplyLayout(); // 正文和预览跟随同一外框的真实绑定周期。
            undo = () -> { // 只捕获弱持有控件的清理对象，按写入逆序逐层恢复。
                lines.run(); // 先解除正文监听，防止清理旧卡时又接管新卡。
                preview.run(); // 移除当前竖标并归还最新内卡及内容层。
                outer.restore(); // 最后恢复选择容器，时间和昵称应已由绑定端撤销。
            };
            outer.apply(target); // 先设置可替换的背景，防止其默认内距覆盖后续测量值。
            outer.pad(target, left, box.insetTop + vertical, right, box.insetBottom + edge); // 分组间隙只计一次，底部留六个密度像素供时间定位。
            preview.bind(card, content); // 首次与之后换卡共用一份可撤销的内卡排版。
            lines.apply(target, preview, outer.installed, fill); // 只让本次外框的正文监听交接已经核验的预览边界。
            if (outer.installed == null || preview.inner.installed == null) Notice.SKIN.log("引用保留宿主动态背景，已单独应用紧凑间距并挂接左标。"); // 说明保留皮肤时仍执行的操作。
            else Notice.REPLY.log("引用已应用紧凑气泡和内卡，左标等待实际绘制。"); // 登记成功不等于已经出现在屏幕上。
            return undo; // 交付本次所有层的恢复操作。
        } catch (RuntimeException | LinkageError error) { // 任一层写入失败都不能遗留另一层的半成品。
            undo.run(); // 按归属恢复已经接管的部分。
            warn(error); // 对宿主接口差异只输出脱敏提示。
            return NONE; // 失败后仍提供可直接调用的清理函数。
        }
    }

    private static View direct(View parent, int id) { // 仅核对原文预览的两层直属槽，防止过渡时误认嵌套或同号副本。
        if (!(parent instanceof ViewGroup group)) return null; // 未挂载的层没有可靠边界。
        View found = null; // 只接受一个归属明确的槽。
        for (int i = 0; i < group.getChildCount(); i++) { // 不递归进入标题、文字或缩略图。
            View child = group.getChildAt(i); // 从本层真实子项判断归属，不靠已脱离的旧父指针。
            if (child.getId() != id) continue; // 不读取其他子项的业务属性。
            if (found != null || child.getParent() != parent) return null; // 重叠替换或移除过程中不接管。
            found = child; // 记录候选，仍需排除同号副本。
        }
        return found; // 只在仍属当前父项时供调用方核对类型。
    }

    static View replyContent(View card) { // 绑定和换卡复查使用相同的直属内容层约束。
        return direct(card, CONTENT_ID); // 内容类型和归属由同一套三层规则复核。
    }

    static View findCard(View outer) { // 只在首次识别或边界失效后寻找新卡，不按每帧遍历原文。
        if (!replyTarget(outer)) return null; // 只在已核实的引用外框内查找。
        View card = direct(outer, CARD_ID); // 只接受直属且唯一的原生预览卡。
        return sameReply(outer, card, replyContent(card)) ? card : null; // 空档或错误类型不作为正文起点。
    }

    static boolean sameReply(View outer, View card, View content) { // 旧对象失效时由正文监听在原行重新确认新边界。
        return replyTarget(outer) && outer instanceof ViewGroup group && card instanceof ViewGroup preview && card.getParent() == outer && group.indexOfChild(card) >= 0 // 排除移除动画中只保留父指针的旧卡。
                && matches(card, CARD_ID, "com.tencent.mobileqq.aio.msglist.holder.component.reply.ReplyTextRelativeLayout") // 严格验证宿主卡片的类型和编号。
                && content instanceof RelativeLayout && content.getId() == CONTENT_ID && content.getParent() == card && preview.indexOfChild(content) >= 0; // 同一内卡也可能单独替换内容层。
    }

    static final class Preview implements Runnable { // 内卡替换只交接本层样式，外框、昵称和时间保持本次绑定不变。
        private final boolean outgoing, night, dark; // 保留本次绑定的方向、色调和竖标对比度。
        private final float density; // 新卡复用原窗口密度，不持有上下文。
        private final int right, edge, vertical; // 仅缓存内卡和内容层使用的安全留白。
        private Skin inner, body; // 每层仅通过快照弱持有自己的原生控件。
        private Stripe stripe; // 整张卡替换才重新挂接竖标。

        Preview(boolean outgoing, boolean night, boolean dark, float density, int right, int edge, int vertical) { // 同一行换卡仍采用初始样式。
            this.outgoing = outgoing; // 保持气泡收发方向。
            this.night = night; // 保持引用底色模式。
            this.dark = dark; // 保留竖标明暗选择。
            this.density = density; // 供圆角和间距换算使用。
            this.right = right; // 保留物理右侧安全区。
            this.edge = edge; // 沿用正文上方的内卡留白。
            this.vertical = vertical; // 保持预览内容的底部间距。
        }

        View card() { // 从现有快照获取原文卡，不再另存可能过期的边界。
            return inner == null ? null : inner.owner.get(); // 空档或回收后等待新卡。
        }

        View content() { // 对内容层单独确认对象身份。
            return body == null ? null : body.owner.get(); // 防止旧内容层影响同一卡的新内容。
        }

        void bind(View card, View content) { // 调用方已确认两层对象当前属于同一外框。
            try { // 换卡中途失败也要解除已安装的部分样式。
                boolean changed = card != card(); // 只替换内容层时保留原卡背景、外距和竖标。
                if (changed) { // 整张卡替换时先交还旧卡，再对新卡独立取样。
                    run(); // 旧竖标和两层快照不再跟随新卡。
                    inner = new Skin(card, replaceable(card) ? panel(outgoing, night, density) : null); // 保护原生动态底图。
                    inner.apply(card); // 保留宿主点击和选择事件。
                    inner.pad(card, 0, 0, 0, 0); // 消除夹层内距，让内容层独立留白。
                    inner.compact(card, right, Math.max(1, Math.round(3f * density))); // 延续引用与回复之间的间距。
                }
                if (content != content()) { // 相同内容层不重复设置内距。
                    if (body != null) body.restore(); // 单换内容时仅归还上一层的留白。
                    body = new Skin(content, null); // 新内容的原始内距不能借用旧层的值。
                    body.pad(content, Math.round(8f * density), edge, edge, vertical); // 给竖标和原生内容留出空间。
                }
                if (changed) { // 防止同卡多次挂接覆盖层。
                    stripe = new Stripe(card, outgoing, dark, density); // 新竖标仅归属新卡。
                    stripe.attach(card); // 由本卡监听后续尺寸变化。
                }
            } catch (RuntimeException | LinkageError error) { // 异常不能把半套样式留给下次复用。
                run(); // 撤销本次内层写入。
                throw error; // 由调用处执行其余清理与脱敏诊断。
            }
        }

        @Override // 换卡、空档和最终解绑共用一次性清理。
        public void run() { // 先解除本轮所有权，再恢复旧卡，避免重入时撤销新卡。
            Stripe oldStripe = stripe; // 保存需要移除的本次竖标。
            Skin oldBody = body, oldInner = inner; // 冻结原内容层和卡片各自的快照。
            stripe = null; // 重复清理不重复移除覆盖层。
            body = inner = null; // 旧边界不再有资格识别回复正文。
            if (oldStripe != null) oldStripe.run(); // 先停止对旧卡尺寸的监听。
            if (oldBody != null) oldBody.restore(); // 恢复旧内容层内距。
            if (oldInner != null) oldInner.restore(); // 交还旧卡原底、内外距。
        }
    }

    static boolean allowReply(View outer) { // 绑定和迟到复核共用交互保护，动态背景另按安装对象判断。
        if (outer.isEnabled() && !outer.isSelected() && !outer.isActivated() && !outer.isPressed()) return true; // 允许保留动态皮肤的空闲卡片独立显示左标。
        Notice.PROTECTED.log("引用控件禁用、选中、激活或按压中，暂不改动布局。"); // 只报告保护原因，不读取选择内容。
        return false; // 避免当前交互的触摸边界发生变化。
    }

    static boolean replaceable(View view) { // 引用和文件先各自保护交互态，再共用静态背景核验。
        if (view.getBackgroundTintList() != null || view.getBackgroundTintMode() != null) return false; // 不清空着色规则，也不让新底图继承未知混合方式。
        Drawable background = view.getBackground(); // 只检查背景属性，不访问文字、图片或标签。
        return background == null || (!(background instanceof RippleDrawable) && !background.isStateful() && background.getColorFilter() == null && background.getAlpha() == 255); // 保留状态图、滤镜及正在淡入淡出的底板。
    }

    private static Drawable panel(boolean outgoing, boolean night, float density) { // 在原卡片背景中完成装饰，不新增会截获触摸的视图。
        GradientDrawable base = new GradientDrawable(); // 为每条引用创建独立柔色底。
        base.setColor(night ? 0x16FFFFFF : outgoing ? 0x16000000 : 0x142A87C5); // 夜间微亮、日间发送微暗、日间接收微蓝，保留原字色对比。
        base.setCornerRadius(6f * density); // 内卡圆角小于外层，区分引用和当前回复。
        return new RippleDrawable(ColorStateList.valueOf(night || outgoing ? 0x26FFFFFF : 0x202787BC), base, null); // 仅使用柔色底响应原生按压，竖标不再受涟漪或着色影响。
    }

    private static final class Stripe extends GradientDrawable implements View.OnLayoutChangeListener, Runnable { // 只在原卡覆盖层绘制，不添加子控件或触摸监听。
        private final WeakReference<View> owner; // 解绑句柄不保活列表或内卡。
        private final int width; // 各次重排复用同一物理线宽。
        private final boolean outgoing; // 只用于分开报告收发两侧首次绘制，不改变横坐标。

        Stripe(View card, boolean outgoing, boolean dark, float density) { // 根据底板实际明暗决定本次标线配色。
            owner = new WeakReference<>(card); // 仅允许绑定的内卡更新和移除本次图形。
            this.outgoing = outgoing; // 记录本次色条使用的收发方向。
            width = Math.max(1, Math.round(3f * density)); // 竖标宽三 dp，低密度下也保留一个像素。
            setColor(outgoing ? (dark ? 0xFFA9F5D2 : 0xFF24734B) : (dark ? 0xFF81C8FF : 0xFF1D78AF)); // 浅发送底使用深绿，接收底使用与明暗匹配的蓝色。
            setCornerRadius(width * .5f); // 两端使用圆头，不裁剪宿主内容。
        }

        void attach(View card) { // 同时支持已经测量和等待首次布局的内卡。
            card.addOnLayoutChangeListener(this); // 原生二次排版或多行高度变化时同步更新边界。
            resize(card); // 同尺寸复用可能不再触发布局回调，先按当前尺寸定位。
            card.getOverlay().add(this); // 在全部子视图之上画窄条，不依赖原生底图的具体类型。
        }

        private void resize(View card) { // 覆盖层使用卡片自身坐标，不使用相对起始方向或气泡尾侧。
            setBounds(0, 0, Math.min(width, card.getWidth()), card.getHeight()); // 物理左边从零开始，未布局时为空，实测后延伸到卡底。
        }

        @Override // 宿主重排只更新现有图形，不在回调里改内距或请求新布局。
        public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不缓存任何行坐标。
            if (owner.get() == view) resize(view); // 清理后即使还有排队的旧通知也不会重新挂接。
        }

        @Override // 区分挂接成功与非空竖标实际进入绘制流程。
        public void draw(Canvas canvas) { // 不采集背景或画布上的任何内容。
            if (getBounds().isEmpty() || owner.get() == null) return; // 空边界或已失效的图形不绘制、不报告。
            super.draw(canvas); // 在当前内卡的物理左缘绘制整高圆头色条。
            if (outgoing) Notice.SENT_LINE.log("发送引用左侧竖标已完成首次绘制。"); // 发送侧独立去重，便于排查仅单边缺失。
            else Notice.RECEIVED_LINE.log("接收引用左侧竖标已完成首次绘制。"); // 接收侧首次绘制不代替发送侧验收。
        }

        @Override // 只清理本次注册的监听器和图形，绝不清空整个覆盖层。
        public void run() { // 先使迟到回调失效，再移除宿主引用。
            View card = owner.get(); // 只在撤销期间短暂持有原内卡。
            owner.clear(); // 重复调用本句柄不影响后续绑定。
            if (card == null) return; // 宿主行已回收时没有可清理目标。
            try { // 分开处理监听和图形，任一失败都不阻断后续尺寸恢复。
                try { // 不解绑宿主自己的布局监听。
                    card.removeOnLayoutChangeListener(this); // 阻止重用后的布局再次调整旧标线。
                } finally { // 即使宿主拒绝解除监听，也要尝试移除图形。
                    card.getOverlay().remove(this); // 不触碰时间、选区或其他覆盖物。
                }
            } catch (RuntimeException | LinkageError error) { // 宿主实现异常不妨碍剩余快照恢复。
                warn(error); // 仅输出异常类型。
            }
        }
    }

    static final class Skin { // 文件面板复用背景和内距快照，仅引用的直属内卡另有外距快照。
        private final WeakReference<View> owner; // 行回收后无需由清理函数继续保留控件。
        private final Drawable before; // 保存原背景本身，包括原有的交互状态图层。
        private final Drawable installed; // 空值表示保留原生背景，只接管本次明确写入的间距。
        private Rect applied; // 物理内距写入值与原值分开保留，避免宿主后续改距被回滚。
        private LinearLayout.LayoutParams priorMargins; // 仅在调整内卡外距时保存原参数及其方向语义。
        private LinearLayout.LayoutParams compactMargins; // 独立的参数副本作为本次外距改动的归属标记。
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
            if (installed != null) view.setBackground(installed); // 不拆宿主选择器、涟漪、动态着色或过渡底图。
        }

        void pad(View view, int left, int top, int right, int bottom) { // 只用物理左右，避免系统文字方向翻转左标留位。
            applied = new Rect(left, top, right, bottom); // 写入前记录本层计划值，供恢复时核对实际所有权。
            view.setPadding(left, top, right, bottom); // 用绝对值消除三层原始内距的重复叠加。
        }

        void compact(View card, int right, int gap) { // 仅调整引用内卡与直属选择容器之间的间隔。
            if (!(card.getLayoutParams() instanceof LinearLayout.LayoutParams params)) return; // 不猜测其他容器的参数结构。
            priorMargins = params; // 留存宿主参数本身，不原地修改共享或复用对象。
            compactMargins = new LinearLayout.LayoutParams(params); // 复制宽高、权重和对齐规则，仅重设外距。
            compactMargins.setMargins(0, 0, right, gap); // TIM 会强制把内卡右边扩至外层右缘减右外距，必须显式保留该侧安全区。
            if (params.isMarginRelative()) { // 若皮肤指定了相对外距，防止方向解析时覆盖新的物理右边界。
                boolean rtl = card.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; // 只在转换相对参数时参考布局方向。
                compactMargins.setMarginStart(rtl ? right : 0); // 在右向布局中让起始外距承担右侧留位。
                compactMargins.setMarginEnd(rtl ? 0 : right); // 在左向布局中让结束外距承担右侧留位。
            }
            card.setLayoutParams(compactMargins); // 一次提交内卡四边外距，不改整行或其他子控件参数。
        }

        void restore() { // 每层独立恢复，内卡失效不妨碍外层恢复。
            View view = owner.get(); // 取出仍然存活的原控件。
            owner.clear(); // 旧句柄重复调用时不按相同像素值误撤销后续绑定。
            if (view == null) return; // 控件回收时无需操作。
            try { // 外距与背景独立核验，皮肤换图也不能遗留本次外距对象。
                if (compactMargins != null && view.getLayoutParams() == compactMargins) view.setLayoutParams(priorMargins); // 父级替换过参数时不回写旧对象。
            } catch (RuntimeException | LinkageError error) { // 外距恢复失败仍继续恢复背景和内距。
                warn(error); // 不记录布局对象或异常正文。
            }
            try { // 分开判断对背景和内距的所有权。
                boolean owns = installed != null && view.getBackground() == installed; // 保留动态底图的层不执行背景写回。
                boolean same = applied != null && !view.isPaddingRelative() && applied.left == view.getPaddingLeft() && applied.top == view.getPaddingTop() && applied.right == view.getPaddingRight() && applied.bottom == view.getPaddingBottom(); // 只认本次写下的完整四边，宿主已重新排版则让出内距。
                try { // 恢复旧背景时可能同时应用其默认内距。
                    if (owns) view.setBackground(before); // 不覆盖后来接管的宿主皮肤或新绑定。
                } finally { // 背景设置异常也尝试恢复已确认归属的内距。
                    Drawable current = view.getBackground(); // 重新核对回调期间是否有其他样式接管。
                    if ((same || (owns && applied == null)) && (!owns || current == before || current == installed)) { // 支持不换底图的内容层以及换图后尚未写内距的失败路径。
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
        NO_REPLY, NO_PHOTO, NO_VIDEO, PROTECTED, REPLY, SKIN, SENT_LINE, RECEIVED_LINE, PHOTO, VIDEO, ERROR; // 分开报告布局保护、皮肤保留、两侧绘制和异常。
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
