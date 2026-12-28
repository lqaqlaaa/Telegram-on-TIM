package io.github.lqaqlaaa.tot; // 将文件卡限制在聊天行装饰包内，沿用既有气泡和配色接口。

import android.graphics.drawable.Drawable; // 只更换文件面板的底图，不复制文件图标。
import android.graphics.drawable.LayerDrawable; // 用背景内缩实现组间距，不改宿主约束链。
import android.os.Looper; // 仅在界面线程检查和修改视图。
import android.text.TextUtils; // 用系统省略算法保留长文件名两端，不复制文件名。
import android.view.Gravity; // 将两行文字统一对齐至布局起始侧。
import android.view.View; // 将约束更新限定在本行现有的文件节点。
import android.view.ViewGroup; // 验证文件面板与各个原生控件的直接归属。
import android.widget.FrameLayout; // 在线文件的布局根来自 TIM 的 5k.xml。
import android.widget.ImageView; // 用原生文件图标的类型辅助排除同号占位布局。
import android.widget.ProgressBar; // 仅重排普通文件的原生进度轨道，保留原数值和动画。
import android.widget.RelativeLayout; // 普通文件使用 AioFileDefaultLayout 创建的外层。
import android.widget.TextView; // 保留文件名、大小和按钮本身，宿主仍可动态填写。
import java.lang.reflect.Constructor; // 只使用宿主公开的同型参数复制构造器。
import java.lang.reflect.Field; // 按已核实的公开字段写入约束，避免额外引入 AndroidX。
import java.util.ArrayDeque; // 按写入的相反顺序逐项撤销，部分失败也能恢复。

final class FileStyle implements Runnable { // 一次绑定拥有一组独立布局参数和可撤销文字属性。
    private static final String PACKAGE = "com.tencent.mobileqq.aio.msglist.holder.component.file."; // 不按简单类名猜测其他消息类型。
    private static final int ROOT = 0x7f0929ab; // 普通文件根还容纳图片预览，不能整层涂色。
    private static final int PANEL = 0x7f0929b0; // 普通与在线文件共用的原生约束面板，原底为 0x7f080241。
    private static final String LAYOUT = "androidx.constraintlayout.widget.ConstraintLayout"; // 仅支持已知的原生文件约束容器。
    private static final int PREVIEW = 0x7f0929d2; // 普通卡的兄弟预览槽不参与重排。
    private static final int BARRIER = 0x7f090651; // 4l.xml 的下边界同时追踪图标和状态行。
    static final int PROGRESS = 0x7f092e26; // 轨道显隐、进度和动作均由 TIM 管理。
    static final int ICON = 0x7f09210a; // 原生文件图标保留原宽高、图片和点击区域。
    static final int NAME = 0x7f095039; // 文件名在图标之后单独占第一行。
    static final int SIZE = 0x7f094e73; // 第二行持续显示宿主提供的大小或实时状态。
    static final int ACTION = 0x7f094f4e; // 在线按钮在两列下方独占一行，允许宿主切换动作。
    private static final Runnable NONE = () -> {}; // 未写入时仍可由绑定端统一清理。
    private static int reported; // 仅按结果类别去重，不保存控件、文件名或文件状态。
    private MediaStyle.Skin skin; // 借用与引用相同的背景及内距归属校验。
    private static Access access; // 仅主线程复用公开布局接口，不缓存视图、参数或消息对象。
    private final ArrayDeque<Runnable> changes = new ArrayDeque<>(); // 仅保留本次实际修改的恢复操作。

    private FileStyle() {} // 不跨绑定共享修改状态。

    static View target(View row, Object component) { // 由 ChatRows 传入同一行和实际内容组件。
        if (component == null || !(row instanceof ViewGroup) || Looper.myLooper() != Looper.getMainLooper()) return null; // 不访问无效行或后台线程上的视图树。
        String type = component.getClass().getName(); // 仅用类名鉴别两套模板，不调用文件或消息接口。
        boolean online = (PACKAGE + "AIOOnlineFileContentComponent").equals(type); // 在线布局使用独立的操作按钮。
        if (!online && !(PACKAGE + "AIOFileContentComponent").equals(type)) return null; // 其他组件即使有相同资源也绝不接管。
        try { // 局部视图查询失败不能阻塞宿主绑定。
            View parent = online ? row : row.findViewById(ROOT); // 普通模板从文件根向内查，排除同一行里的其他面板。
            View panel = parent == null ? null : parent.findViewById(PANEL); // 不拿包围整个消息的视图代替文件底板。
            if (panel != null && panel != row && valid(panel, online) && (online || panel.getParent() == parent)) return panel; // 组件、模板和可见面板均匹配才返回。
            note(1, "文件面板缺失、隐藏或布局不符，保留原生显示及预览。"); // 隐藏的文件面板可能正在显示独立图片预览。
        } catch (RuntimeException | LinkageError failure) { // 隔离宿主布局版本差异。
            note(2, "文件布局核对异常：" + failure.getClass().getSimpleName()); // 只报告错误类别，不打印文件信息。
        }
        return null; // 让后续非文件分支自行核对，不猜测整行。
    }

    private static boolean direct(View panel, int id, Class<?> type) { // 不接受嵌套的同号文字或其他卡片的图标。
        View child = panel.findViewById(id); // 只检查已核实的资源槽位。
        return type.isInstance(child) && child.getParent() == panel; // 缺失、类型错误或非直属时均失败。
    }

    private static boolean valid(View panel, boolean online) { // 写入前复查，防止普通文件已经切到图片预览。
        if (!(panel instanceof ViewGroup) || panel.getId() != PANEL || panel.getVisibility() != View.VISIBLE) return false; // 不给隐藏面板画气泡或时间。
        if (!LAYOUT.equals(panel.getClass().getName())) return false; // 不把同号的其他布局当作可写文件面板。
        if (!(panel.getParent() instanceof View root) || root.getVisibility() != View.VISIBLE) return false; // 已脱离的旧面板不能再接管。
        if (online) { // 5k.xml 的第四个槽位是独立的在线操作按钮。
            if (!(root instanceof FrameLayout) || ((ViewGroup) panel).getChildCount() != 4 || !direct(panel, ACTION, TextView.class)) return false; // 不挤压未知的附加按钮或提示条。
        } else { // 4l.xml 在同一外层复用文件面板和图片预览。
            if (!(root instanceof RelativeLayout fileRoot) || root.getId() != ROOT || ((ViewGroup) panel).getChildCount() != 5) return false; // 只接受原生五槽面板。
            View preview = fileRoot.findViewById(PREVIEW); // 只核对兄弟槽的归属和显隐，不读取预览内容。
            if (preview == null || preview.getParent() != root || (preview.getVisibility() == View.VISIBLE && preview instanceof ViewGroup group && group.getChildCount() > 0)) return false; // 正在预览或切换时交还宿主，空的默认可见占位不阻断普通文件。
            View barrier = panel.findViewById(BARRIER); // 进度条依赖这一底边，不能猜测未知控件的高度。
            if (barrier == null || barrier.getParent() != panel || !"androidx.constraintlayout.widget.Barrier".equals(barrier.getClass().getName()) || !direct(panel, PROGRESS, ProgressBar.class)) return false; // 保留未知进度布局。
        }
        return direct(panel, ICON, ImageView.class) && direct(panel, NAME, TextView.class) && direct(panel, SIZE, TextView.class) && panel.findViewById(ICON).getVisibility() == View.VISIBLE && panel.findViewById(NAME).getVisibility() == View.VISIBLE; // 隐藏的图标或标题可能属于尚未完成的预览切换。
    }

    static final class Links { // 以逻辑起止边描述槽位，交给宿主在 LTR 和 RTL 下分别解析。
        int startToStart = -1, startToEnd = -1, endToEnd = -1; // 未使用的连接必须清除，否则旧版图标仍会吸附到右侧。
        int topToTop = -1, topToBottom = -1, bottomToTop = -1, bottomToBottom = -1; // 解除在线状态行对按钮的原生上下绑定。
        int gapStart, gapTop, gapBottom; // 三个方向的间距随控件角色和真实密度生成。
        boolean wrap; // 文字和按钮可按内容测量，但不能越过另一端约束。
    }

    static Links links(int id, boolean online, int columnGap, int rowGap) { // 两种模板共用列起点，零代表约束面板本身。
        Links slot = new Links(); // 每次生成独立描述，不在回收行间传递可变状态。
        if (id == ICON) { // 原图标移至逻辑起始侧，原有尺寸和触摸目标一起移动。
            slot.startToStart = 0; // RTL 时由宿主自动镜像至右侧。
            slot.topToTop = 0; // 普通卡的进度屏障继续以图标和副行下沿取较大值。
        } else if (id == NAME || id == SIZE) { // 主副行不再各自锚定图标右边和在线按钮。
            slot.startToEnd = ICON; // 两行从同一原生图标结束边之后开始。
            slot.gapStart = columnGap; // 文件名与状态行共同保留十个密度像素的间隔。
            slot.endToEnd = 0; // 长文字只能使用图标之后剩余的宽度。
            slot.wrap = true; // 允许原生自适应宽度的面板通过真实文字确定自然宽度。
            if (id == NAME) { // 第一行作为在线卡纵向紧凑链的起点。
                slot.topToTop = 0; // 不依赖下载状态或操作按钮是否存在。
                if (online) slot.bottomToTop = SIZE; // 与副行组成双向约束，避免上下分散。
            } else { // 副行内容完全交由 TIM 刷新。
                slot.topToBottom = NAME; // 只跟随标题实测高度，避免长名覆盖副行。
                slot.gapTop = rowGap; // 两行之间保留小间隙，不再沿用按钮的外距。
            }
        } else if (id == ACTION && online) { // 按钮独占底部一行，文字增宽也不侵入上方的双列。
            slot.startToStart = 0; // 让原生下载或操作按钮与图标同侧。
            slot.endToEnd = 0; // 给较长操作文案保留整张卡的内容宽度。
            slot.bottomToBottom = 0; // 上方两列都以按钮顶边为界，避免重叠。
            slot.wrap = true; // 小按钮保持自然宽度，不将整行变成可点击区域。
        } else if (id == PROGRESS && !online) { // 普通文件使用原生水平进度条。
            slot.startToEnd = ICON; // 进度条与文字列从相同位置开始。
            slot.gapStart = columnGap; // 不占用图标的点击区域。
            slot.endToEnd = 0; // 取消旧的图标末端约束，防止移动图标后轨道反向。
            slot.topToBottom = BARRIER; // 文件名、状态或图标尺寸变化时继续跟随原生底边。
            slot.gapTop = 3 * rowGap; // 留出原有约六个密度像素的轨道间距。
        } else return null; // 不向错误模板或新布局猜测写入。
        if (online && (id == ICON || id == SIZE)) { // 图标和文字列各自为按钮让位，不假定字体高度。
            slot.bottomToTop = ACTION; // 按钮隐藏时结束边自动收回父容器。
            slot.gapBottom = 3 * rowGap; // 可见按钮上方保留独立操作间隙。
        }
        return slot; // 返回不依赖真实文件名和状态的可测试约束图。
    }

    private static final class Access { // TIM 4050 的公开字段在 classes4.dex 中核实，不使用私有访问或跨进程加载。
        final Class<?> type; // 以真实宿主参数类及其类加载器为准。
        final Constructor<?> copy; // 同型构造器保留约束控件内部身份和未改动属性。
        final Field[] edges; // 缓存公开整型字段，避免每条文件消息重复查询。
        final Field bias, constrained; // 文字列和在线按钮使用起始偏置及受限的自然宽度。

        Access(Class<?> type) throws ReflectiveOperationException { // 首次命中时完整核实接口，不允许半套字段生效。
            this.type = type; // 后续每个子项仍需核对参数类型身份。
            copy = type.getConstructor(type); // 只使用公开同型复制，不从零构造或拆除宿主控件。
            String[] keys = {"leftToLeft", "leftToRight", "rightToLeft", "rightToRight", "startToStart", "startToEnd", "endToStart", "endToEnd", "topToTop", "topToBottom", "bottomToTop", "bottomToBottom", "verticalChainStyle", "goneBottomMargin"}; // 同时清除物理约束和未使用的旧逻辑边。
            edges = new Field[keys.length]; // 只保存本次会写入的公开字段。
            for (int i = 0; i < keys.length; i++) edges[i] = type.getField(keys[i]); // 遇到缺失字段立即终止，尚未写入任何控件。
            bias = type.getField("horizontalBias"); // 逻辑方向偏置由 ConstraintLayout 根据布局方向翻转。
            constrained = type.getField("constrainedWidth"); // 允许短标题收缩，长标题以可用宽度为限。
        }

        ViewGroup.MarginLayoutParams prepare(ViewGroup.LayoutParams original, int id, Links slot) throws ReflectiveOperationException { // 只在独立副本上配置，全部完成后才安装。
            if (slot == null || original == null || original.getClass() != type) throw new IllegalArgumentException(); // 不给意外模板复制不兼容的参数。
            ViewGroup.MarginLayoutParams next = (ViewGroup.MarginLayoutParams) copy.newInstance(original); // 不改旧对象，便于参数身份校验和精确回收。
            int[] values = {-1, -1, -1, -1, slot.startToStart, slot.startToEnd, -1, slot.endToEnd, slot.topToTop, slot.topToBottom, slot.bottomToTop, slot.bottomToBottom, 2, 0}; // 清物理侧，重新连接逻辑边，纵向链紧凑且隐藏按钮时去间距。
            for (int i = 0; i < edges.length; i++) edges[i].setInt(next, values[i]); // 仅向新的约束对象写入整型布局值。
            bias.setFloat(next, 0f); // 让短标题、副行和按钮都靠逻辑起点，而非在剩余宽度内居中。
            constrained.setBoolean(next, slot.wrap); // 允许可变文字服从父面板的最大宽度。
            if (slot.wrap) next.width = ViewGroup.LayoutParams.WRAP_CONTENT; // 使用实时内容测量标题、大小和操作文案。
            if (id == PROGRESS) next.width = 0; // 从原先整板匹配改为填满进度条两端约束。
            if (id == SIZE) next.height = ViewGroup.LayoutParams.WRAP_CONTENT; // 不让原来固定的副行高度裁掉增大的字体。
            next.setMargins(0, slot.gapTop, 0, slot.gapBottom); // 清掉旧的按钮顶距和已解析的左右外距。
            next.setMarginStart(slot.gapStart); // 以相对边实施图标与两行文字之间的统一间隙。
            next.setMarginEnd(0); // 消除原本用于避让右侧图标的重复空白。
            return next; // 保留控件、原图、动作、进度和可访问性信息。
        }
    }

    private void arrange(View panel, boolean online, float density) throws ReflectiveOperationException { // 先检查并构造四个槽位，再成组提交。
        int[] ids = {ICON, NAME, SIZE, online ? ACTION : PROGRESS}; // 两类卡只在底部操作位不同。
        int columnGap = Math.max(1, Math.round(10f * density)); // 图标与文字之间保留十个密度像素。
        int rowGap = Math.max(1, Math.round(2f * density)); // 主副行按设备密度留白。
        ArrayDeque<Runnable> install = new ArrayDeque<>(); // 在全部参数可构造前，不修改宿主视图。
        for (int id : ids) { // 不遍历未知控件，也不修改预览区和原生屏障。
            View child = panel.findViewById(id); // 只使用此前已验证归属的原生槽位。
            ViewGroup.LayoutParams before = child.getLayoutParams(); // 保留重绑前的原始参数对象。
            if (!(before instanceof ViewGroup.MarginLayoutParams) || !(LAYOUT + "$LayoutParams").equals(before.getClass().getName()) || child.isPressed()) throw new IllegalStateException(); // 交互中或参数类型不符则整组放弃。
            if (access == null || access.type != before.getClass()) access = new Access(before.getClass()); // 只按真实参数类缓存已验证的公开接口。
            ViewGroup.MarginLayoutParams next = access.prepare(before, id, links(id, online, columnGap, rowGap)); // 生成这一槽的独立定位规则。
            install.add(() -> { // 只在所有槽位预检成功后执行。
                if (child.getParent() != panel || child.getLayoutParams() != before) throw new IllegalStateException(); // 发现重入替换则回退，不覆盖宿主新参数。
                changes.push(() -> { // 先记录再写，参数安装失败仍可逐项清理。
                    if (child.getLayoutParams() == next) child.setLayoutParams(before); // 宿主已换参数则不覆盖其更新。
                });
                child.setLayoutParams(next); // 保留原生控件、事件和层次，触发约束方向重新解析与测量。
            });
        }
        for (Runnable write : install) write.run(); // 安装同一轮完整的图标、文字与操作区约束。
        align(panel.findViewById(NAME), true); // 长文件名优先保留开头和扩展名。
        align(panel.findViewById(SIZE), false); // 状态文本继续来自宿主，不硬编码文件大小或进度。
    }

    private void align(TextView text, boolean title) { // 只改变显示属性，不读取或重写任何实时文字。
        int gravity = text.getGravity(); // 保存系统原始对齐标志。
        int alignment = text.getTextAlignment(); // 记录当前文字对齐方式，未变动时无需还原。
        int rows = text.getMaxLines(); // 原生标题通常为两行，状态行已是单行。
        TextUtils.TruncateAt prior = text.getEllipsize(); // 允许原状态控件没有省略设置。
        TextUtils.TruncateAt mode = title ? TextUtils.TruncateAt.MIDDLE : TextUtils.TruncateAt.END; // 标题保留两端，状态行保留开头。
        int start = Gravity.START | Gravity.CENTER_VERTICAL; // 文字与图标始终按面板起始方向排布。
        if (gravity != start) { // 避免同值写入打断原生重排。
            changes.push(() -> { if (text.getGravity() == start) text.setGravity(gravity); }); // 仅还原仍属于本次的对齐标志。
            text.setGravity(start); // 让较短的主副行共享起始边。
        }
        if (alignment != View.TEXT_ALIGNMENT_VIEW_START) { // 物理起点服从视图方向，而不是文件名首字符方向。
            changes.push(() -> { if (text.getTextAlignment() == View.TEXT_ALIGNMENT_VIEW_START) text.setTextAlignment(alignment); }); // 保留宿主后续设置的新对齐方式。
            text.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); // 混合方向文件名仍和副行对齐。
        }
        if (title && rows > 1) { // 只对原生按行计高的多行标题收紧，副行保留单行模式。
            changes.push(() -> { if (text.getMaxLines() == 1) text.setMaxLines(rows); }); // 不通过 setSingleLine 改写变换或输入行为。
            text.setMaxLines(1); // 长文件名在受限宽度内省略，不挤掉状态行。
        }
        if (prior != mode) { // 只更新显示省略策略，原生可访问名称保持完整。
            changes.push(() -> { if (text.getEllipsize() == mode) text.setEllipsize(prior); }); // 仅撤销尚未被 TIM 替换的省略规则。
            text.setEllipsize(mode); // 新文字也会按最新宽度和原内容重新省略。
        }
    }

    static Runnable apply(View target, boolean outgoing, boolean night, BubblePosition position) { // 收发方向来自行绑定，不从文件状态推测。
        if (target == null || position == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 无完整绑定不碰宿主属性。
        FileStyle undo = new FileStyle(); // 先建立清理路径，任一写入失败都可回退。
        try { // 将换肤异常限制在文件样式内部。
            if (!valid(target, target.getParent() instanceof FrameLayout)) return NONE; // 不将过期或误传的整行作为文件气泡。
            if (!target.isEnabled() || target.isPressed() || target.isSelected() || target.isActivated()) { // 不在用户交互期间挪动点击目标。
                note(4, "文件卡正在交互或不可用，保留宿主布局。"); // 说明不移动原生控件的原因。
                return NONE; // 不拆除宿主原有状态反馈。
            }
            float density = target.getResources().getDisplayMetrics().density; // 根据当前窗口密度计算留白。
            BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 复用文字气泡物理尾侧与上下接缝。
            float radius = BubbleTheme.radiusPx(density); // 跟随当前主题的像素圆角。
            if (box == null || !Float.isFinite(radius) || radius < 0f) return NONE; // 零半径绘制直角，仅跳过无效布局或半径。
            boolean online = target.getParent() instanceof FrameLayout; // 只在已校验模板间选择原生按钮或进度条。
            undo.arrange(target, online, density); // 结构排版不依赖背景可替换性，动态皮肤也保留原有操作反馈。
            if (!MediaStyle.replaceable(target)) { // 状态底图不可安全换色时，不动底图、内距或原文字色。
                note(128, "文件已按起始图标、双行文字和独立操作区排版，保留动态背景。"); // 区分已排版与未换肤。
                return undo; // 即使没有底图快照，也必须交还布局恢复句柄。
            }
            int fill = HostPalette.standardFill(outgoing, night, outgoing ? 0xFF508FFF : 0xFFFFFFFF); // 使用与同方向普通气泡一致的主题输入。
            Drawable bubble = ClassicBubble.create(outgoing, fill, radius, position); // 让收发侧、组首和组尾沿用同一轮廓算法。
            LayerDrawable frame = new LayerDrawable(new Drawable[]{bubble}); // 只换原文件面板底图，不添加遮挡按钮的视图。
            frame.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 只从背景让出上下接缝，不占用内部操作区。
            int left = Math.max(box.left, target.getPaddingLeft()); // 兼顾接收侧尾尖和宿主既有左留白。
            int right = Math.max(box.right, target.getPaddingRight()); // 避免图标与按钮落入发送侧尾根。
            int top = Math.max(box.top, target.getPaddingTop()); // 不压缩宿主文件名上方的安全区。
            int bottom = Math.max(box.bottom, target.getPaddingBottom()); // 保留原状态行底距，时间层另行实测。
            undo.skin = new MediaStyle.Skin(target, frame); // 写前保存旧背景与相对或物理内距模式。
            undo.skin.apply(target); // 仅替换已确认的静态底板，不改任何子控件的父级。
            undo.skin.pad(target, left, top, right, bottom); // 消除底图自带内距对当前轮廓的影响。
            undo.changes.push(color(target.findViewById(NAME), fill)); // 字色撤销与布局共用逆序恢复栈。
            undo.changes.push(color(target.findViewById(SIZE), fill)); // 不遍历按钮和进度视图，不改状态文字内容。
            note(online ? 8 : 16, online ? "在线文件已改为起始图标、双行文字和独立原生按钮。" : "普通文件已改为起始图标、双行文字和原生进度轨道。"); // 只报告已完成的布局挂接。
            return undo; // 与本轮行装饰一同释放。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { // 字段不兼容或中途异常时，逆序撤销已安装部分。
            undo.run(); // 只恢复本轮已成功接管的部分。
            note(32, "文件布局或气泡未能应用，已尝试恢复：" + failure.getClass().getSimpleName()); // 不记录异常正文。
            return NONE; // 行端不需要再次撤销。
        }
    }

    static boolean neutral(int color) { // 仅允许接近黑白灰的常规文字跟随背景，保留高彩度告警与操作色。
        int r = color >>> 16 & 255; // 提取红通道，不受符号位影响。
        int g = color >>> 8 & 255; // 取出绿色分量用于估算通道差。
        int b = color & 255; // 取出蓝色分量以区分蓝色操作文字。
        return (color >>> 24) != 0 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 32; // 透明占位不显色，允许略带冷色的宿主灰字。
    }

    private static Runnable color(TextView label, int fill) { // 目标仅来自已校验的文件名和大小槽位。
        if (label == null || !label.isEnabled() || label.getVisibility() != View.VISIBLE || !neutral(label.getCurrentTextColor())) return NONE; // 不改变隐藏文字和带语义的状态色。
        return HostPalette.recolor(label, fill); // 由统一配色器恢复原始颜色列表，不替换控件。
    }

    @Override // 行重复清理时不撤销后来注册的样式。
    public void run() { // 底图和原生控件分别恢复，动态皮肤也要清理布局。
        MediaStyle.Skin previous = skin; // 临时持有此次恢复所需的弱引用快照。
        skin = null; // 先解除背景句柄，避免重复回收。
        while (!changes.isEmpty()) restore(changes.pop()); // 逐项恢复字色、文字属性和四个原生槽位的参数。
        if (previous != null) previous.restore(); // 只有实际换肤时才交还背景和内距。
    }

    private static void restore(Runnable action) { // 每个布局或文字属性单独隔离，失败项不能阻断其他清理。
        try { // 某项没有写入时允许跳过。
            if (action != null) action.run(); // 只调用当前绑定保存的恢复函数。
        } catch (RuntimeException | LinkageError failure) { // 一项失败仍须恢复其余样式。
            note(64, "文件布局属性恢复异常：" + failure.getClass().getSimpleName()); // 不输出文件名或行对象。
        }
    }

    private static void note(int bit, String message) { // 主线程按原因限次诊断，不按每条消息输出。
        if ((reported & bit) != 0) return; // 避免滚动重复刷屏。
        reported |= bit; // 在调用外部日志之前标记，防止重入。
        try { // 日志故障不应阻止清理。
            TotEntry.log(message); // 仅上报固定说明或异常类型。
        } catch (RuntimeException | LinkageError ignored) { // 日志通道不可用时维持原绑定结果。
            return; // 不通过相同通道递归上报。
        }
    }
}
