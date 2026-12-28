package io.github.lqaqlaaa.tot; // 将文件卡限制在聊天行装饰包内，沿用既有气泡和配色接口。

import android.graphics.drawable.Drawable; // 只更换文件面板的底图，不复制文件图标。
import android.graphics.drawable.LayerDrawable; // 用背景内缩实现组间距，不改宿主约束链。
import android.os.Looper; // 仅在界面线程检查和修改视图。
import android.view.View; // 把查找与换肤限定在本行的现有节点。
import android.view.ViewGroup; // 验证文件面板与各个原生控件的直接归属。
import android.widget.FrameLayout; // 在线文件的布局根来自 TIM 的 5k.xml。
import android.widget.ImageView; // 用原生文件图标的类型辅助排除同号占位布局。
import android.widget.RelativeLayout; // 普通文件使用 AioFileDefaultLayout 创建的外层。
import android.widget.TextView; // 仅为文件名和大小文字调整对比度。

final class FileStyle implements Runnable { // 一次绑定对应一次可撤销的背景与文字调整。
    private static final String PACKAGE = "com.tencent.mobileqq.aio.msglist.holder.component.file."; // 不按简单类名猜测其他消息类型。
    private static final int ROOT = 0x7f0929ab; // 普通文件根还容纳图片预览，不能整层涂色。
    private static final int PANEL = 0x7f0929b0; // 普通与在线文件共用的原生约束面板，原底为 0x7f080241。
    private static final int ICON = 0x7f09210a; // 两套布局共有的图标，不更换图像或点击行为。
    private static final int NAME = 0x7f095039; // 保留文件名原生双行省略和图标避让规则。
    private static final int SIZE = 0x7f094e73; // 保留大小或状态所在的单行控件。
    private static final int ACTION = 0x7f094f4e; // 在线文件按钮只参与结构校验，不进入改色列表。
    private static final Runnable NONE = () -> {}; // 未写入时仍可由绑定端统一清理。
    private static int reported; // 仅按结果类别去重，不保存控件、文件名或文件状态。
    private MediaStyle.Skin skin; // 借用与引用相同的背景及内距归属校验。
    private Runnable nameColor, sizeColor; // 分开撤销两项字色，不影响后续状态刷新。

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
        if (!"androidx.constraintlayout.widget.ConstraintLayout".equals(panel.getClass().getName())) return false; // 只核对类名，不引入宿主 AndroidX 依赖。
        if (!(panel.getParent() instanceof View root) || root.getVisibility() != View.VISIBLE) return false; // 已脱离的旧面板不能再接管。
        if (online ? !(root instanceof FrameLayout && direct(panel, ACTION, TextView.class)) : !(root instanceof RelativeLayout && root.getId() == ROOT)) return false; // 区分在线按钮模板与普通文件根。
        return direct(panel, ICON, ImageView.class) && direct(panel, NAME, TextView.class) && direct(panel, SIZE, TextView.class); // 文件名、大小和图标必须在同一张卡上。
    }

    static Runnable apply(View target, boolean outgoing, boolean night, BubblePosition position) { // 收发方向来自行绑定，不从文件状态推测。
        if (target == null || position == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 无完整绑定不碰宿主属性。
        FileStyle undo = new FileStyle(); // 先建立清理路径，任一写入失败都可回退。
        try { // 将换肤异常限制在文件样式内部。
            if (!valid(target, target.getParent() instanceof FrameLayout)) return NONE; // 不将过期或误传的整行作为文件气泡。
            if (!target.isEnabled() || target.isPressed() || target.isSelected() || target.isActivated() || !MediaStyle.replaceable(target)) { // 保护按压、选择、动态皮肤和过渡背景。
                note(4, "文件卡正在交互或使用动态底图，保留宿主样式。"); // 说明没有换底的原因。
                return NONE; // 不拆除宿主原有状态反馈。
            }
            float density = target.getResources().getDisplayMetrics().density; // 根据当前窗口密度计算留白。
            BubbleLayout box = BubbleLayout.of(outgoing, position, density); // 复用文字气泡物理尾侧与上下接缝。
            float radius = BubbleTheme.radiusPx(density); // 跟随当前主题的像素圆角。
            if (box == null || !Float.isFinite(radius) || radius < 0f) return NONE; // 零半径绘制直角，仅跳过无效布局或半径。
            int fill = HostPalette.standardFill(outgoing, night, outgoing ? 0xFF508FFF : 0xFFFFFFFF); // 使用与同方向普通气泡一致的主题输入。
            Drawable bubble = ClassicBubble.create(outgoing, fill, radius, position); // 让收发侧、组首和组尾沿用同一轮廓算法。
            LayerDrawable frame = new LayerDrawable(new Drawable[]{bubble}); // 只换原文件面板底图，不添加遮挡按钮的视图。
            frame.setLayerInset(0, 0, box.insetTop, 0, box.insetBottom); // 背景让出组间空隙，文字和图标仍按原约束排布。
            int left = Math.max(box.left, target.getPaddingLeft()); // 兼顾接收侧尾尖和宿主既有左留白。
            int right = Math.max(box.right, target.getPaddingRight()); // 避免图标与按钮落入发送侧尾根。
            int top = Math.max(box.top, target.getPaddingTop()); // 不压缩宿主文件名上方的安全区。
            int bottom = Math.max(box.bottom, target.getPaddingBottom()); // 保留原状态行底距，时间层另行实测。
            undo.skin = new MediaStyle.Skin(target, frame); // 写前保存旧背景与相对或物理内距模式。
            undo.skin.apply(target); // 仅替换已确认的静态底板，不改任何子控件的父级。
            undo.skin.pad(target, left, top, right, bottom); // 消除底图自带内距对当前轮廓的影响。
            undo.nameColor = color(target.findViewById(NAME), fill); // 只适配文件名，不改文字、字号和省略方式。
            undo.sizeColor = color(target.findViewById(SIZE), fill); // 对大小做相同检查，不遍历按钮和进度视图。
            note(outgoing ? 8 : 16, outgoing ? "已设置发送文件气泡，保留原生文件控件。" : "已设置接收文件气泡，保留原生文件控件。"); // 分方向报告挂接，不宣称按钮已经实测。
            return undo; // 与本轮行装饰一同释放。
        } catch (RuntimeException | LinkageError failure) { // 写入中途失败也不得残留底图或旧字色。
            undo.run(); // 只恢复本轮已成功接管的部分。
            note(32, "文件气泡设置异常，已尝试恢复：" + failure.getClass().getSimpleName()); // 不记录异常正文。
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
    public void run() { // 色值和背景分别检查本次归属。
        MediaStyle.Skin previous = skin; // 临时持有此次恢复所需的弱引用快照。
        if (previous == null) return; // 尚未安装或已经清理。
        skin = null; // 先关闭句柄，防止宿主重入触发第二次恢复。
        restore(sizeColor); // 逆序恢复原生大小和状态色。
        restore(nameColor); // 大小控件失效也不妨碍文件名恢复。
        previous.restore(); // 最后交还背景及原始内距，不动按钮和约束。
    }

    private static void restore(Runnable action) { // 对单个颜色恢复动作做故障隔离。
        try { // 某项没有写入时允许跳过。
            if (action != null) action.run(); // 只调用当前绑定保存的恢复函数。
        } catch (RuntimeException | LinkageError failure) { // 一项失败仍须恢复其余样式。
            note(64, "文件文字恢复异常：" + failure.getClass().getSimpleName()); // 不输出文件名或行对象。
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
