package io.github.lqaqlaaa.tot; // 将一行的附加布局限制在本模块内部。

import android.view.View; // 通过真实布局控件定位清理对象。
import android.widget.TextView; // 仅标准正文可直接读取末行几何。
import java.lang.ref.WeakReference; // 全局索引不延长聊天窗口的生存期。
import java.util.WeakHashMap; // 按行和气泡分别索引同一份可撤销状态。

final class RowDecor implements View.OnLayoutChangeListener { // 由行根持有，所有安装和解除操作均在界面线程执行。
    private static final WeakHashMap<View, WeakReference<RowDecor>> ACTIVE = new WeakHashMap<>(); // 键和值均不强持有窗口。
    private static boolean warned; // 不按消息反复报告同类恢复故障。
    private final View root; // 对应当前整行，而非整个消息列表。
    private final View target; // 背景、媒体轮廓和时间标记的实际归属控件。
    private final TextBinding text; // 仅普通文字携带排版快照，便于区分迟到的解绑。
    private final int original; // 昵称和时间提出宽度要求前的原生最小宽度。
    private int first = -1, second = -1; // 各记录一次两种异步装饰写过的宽度，顺序不固定。
    private Runnable skin, header, stamp, avatar; // 逐个接收本次绑定的恢复动作，不保存消息项。
    private boolean closed; // 防止行重绑和文字重绑重复撤销同一装饰。

    private RowDecor(View root, View target, TextBinding text) { // 只接收本次已核对归属的控件。
        this.root = root; // 保留与挂接监听相同的清理锚点。
        this.target = target; // 用原控件核验宽度写入的所有权。
        this.text = text; // 使用绑定对象身份，不比较消息或昵称内容。
        original = target.getMinimumWidth(); // 早于昵称预绘制和时钟投递取得宽度快照。
    }

    private static RowDecor current(View key) { // 从任一已登记控件寻找仍有效的装饰。
        WeakReference<RowDecor> ref = ACTIVE.get(key); // 不因查询而创建新绑定。
        return ref == null ? null : ref.get(); // 已回收的状态等价于没有装饰。
    }

    static TextBinding previous(View root) { // 为同一行的局部刷新提供已登记的文字控件。
        RowDecor old = current(root); // 尚未清理时才能获取上一轮布局。
        return old != null && old.root == root ? old.text : null; // 不能跨行复用或误认内嵌气泡。
    }

    static void clear(View key) { // 宿主重新绑定行根或复用目标控件前调用。
        RowDecor old = current(key); // 没有附加效果的消息无需回退。
        if (old != null) old.close(); // 先清理，再允许宿主写入新一行。
    }

    static void resetText(TextBinding old) { // 独立换肤也必须撤销旧的时间和昵称。
        RowDecor decor = current(old.target); // 只在该文字绑定所属气泡上查询。
        if (decor != null && decor.text == old) decor.close(); // 过期的清理不能删除后来绑定的装饰。
    }

    static void width(View target, int value) { // 昵称和时间仅在确实准备增宽时登记。
        RowDecor decor = current(target); // 布局回调可能晚于宿主的复用。
        if (decor == null || decor.closed || decor.target != target) return; // 不接受无主宽度。
        if (decor.first < 0) decor.first = value; // 记录先写入的下限，可能是时钟也可能是昵称。
        else decor.second = value; // 记录后覆盖者，解绑时无需猜测异步先后。
    }

    static void bind(View root, View target, TextBinding text, View nick, View photo, BubblePosition position, boolean outgoing, long time) { // 仅在宿主整行布局或独立重绘成功后接入。
        clear(root); // 同行更换内容时先回收原装饰。
        clear(target); // 控件被移到其他行时也不能重复挂接。
        RowDecor decor = new RowDecor(root, target, text); // 状态只随这一行存在。
        try { // 任一阶段抛错时统一撤回已安装的部分。
            WeakReference<RowDecor> ref = new WeakReference<>(decor); // 两个弱索引共享同一对象身份。
            ACTIVE.put(root, ref); // 供下一次行级刷新清理。
            ACTIVE.put(target, ref); // 供文字换肤和宽度协作查询。
            root.addOnLayoutChangeListener(decor); // 让视图在实际使用期间持有撤销句柄。
            boolean night = HostPalette.night(target.getContext()); // 以当前 TIM 主题而非模块页面为准。
            boolean reply = text == null && MediaStyle.replyTarget(target); // 内卡里的图片不是独立媒体。
            boolean media = text == null && !reply; // 调用端只传递已核对的三种非文字目标。
            if (reply) decor.skin = MediaStyle.reply(target, outgoing, night, position); // 先安置外气泡和内卡，保留原生点击。
            if (media) decor.skin = MediaStyle.media(target, outgoing, position); // 只裁剪媒体主体，不接管播放器。
            if (!outgoing && nick != null && !media) decor.header = SenderHeader.attach(target, nick, position, night, false); // 原生显示的接收昵称仅在组首尝试内移。
            if (time > 0L) { // 时间不可用时保留原分隔符，不显示伪造时刻。
                float density = target.getResources().getDisplayMetrics().density; // 物理留白跟随当前屏幕密度。
                int edge = Math.max(1, Math.round(6f * density)); // 媒体标记与圆角之间留出安全距离。
                int right = media ? edge : BubblePosition.rightPx(outgoing, density); // 时间不进入发送气泡的尾尖。
                int bottom = media ? edge : Math.max(0, target.getPaddingBottom() - Math.round(4f * density)); // 正文标记放在可见底边内侧，保留外间隙。
                if (media && MediaStyle.videoTarget(target)) bottom += Math.round(22f * density); // 避开视频底部原有的时长与进度区域。
                TextView label = text != null && text.text instanceof TextView body ? body : null; // 快速文字和引用使用单独的时间行以避免遮字。
                decor.stamp = MessageStamp.attach(target, label, time, outgoing, night, media, right, bottom); // 只传本次显示所需的纪元时间。
            }
            if (!outgoing) decor.avatar = AvatarRail.attach(root, target, photo, position); // 无头像的组内行仍提供可视区边界。
        } catch (RuntimeException | LinkageError failure) { // 不把损坏的半套装饰交给下一次重绑。
            decor.close(); // 先还原本次已改部分。
            throw failure; // 交给调用入口统一记录脱敏故障。
        }
    }

    @Override // 即使一行在同一控件内更换层次，也要检查目标是否仍属该行。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不触碰聊天内容或其他列表项。
        if (!closed && !ChatRows.contains(root, target)) close(); // 目标已从该行移走时丢弃旧监听和覆盖层。
    }

    private static void undo(Runnable action) { // 某个宿主控件拒绝恢复时其余动作仍须执行。
        if (action == null) return; // 尚未安装或按规则跳过的部分不需要恢复。
        try { // 将每项撤销限制在自己的异常边界。
            action.run(); // 使用当次绑定登记的逆操作，不重新查找下一行控件。
        } catch (RuntimeException | LinkageError failure) { // 宿主异常消息可能包含私人数据。
            if (!warned) TotEntry.log("聊天行部分样式未能还原：" + failure.getClass().getSimpleName()); // 仅输出异常类型。
            warned = true; // 防止重复故障刷屏。
        }
    }

    private void close() { // 以实际所有权和逆序解除安装。
        if (closed) return; // 已撤销的句柄不再触发宿主操作。
        closed = true; // 先使排队请求失效。
        if (current(root) == this) ACTIVE.remove(root); // 只删除仍指向本实例的行索引。
        if (current(target) == this) ACTIVE.remove(target); // 避免宽度变更期间再次登记。
        undo(() -> root.removeOnLayoutChangeListener(this)); // 隔离宿主监听异常，仍继续解除各项装饰。
        undo(avatar); // 先终止跨行绘制和触摸代理。
        undo(stamp); // 取消异步定位，移除本行时间。
        undo(header); // 恢复昵称的原始位置及留白。
        if (first >= 0) undo(() -> { // 只有本次增宽过才需要复核中间值，异常不再阻断底图恢复。
            int width = target.getMinimumWidth(); // 逆序恢复后可能因异步插入顺序仍残留中间宽度。
            if (width != original && (width == first || width == second)) target.setMinimumWidth(original); // 未知第三方写入不回滚。
        });
        undo(skin); // 最后恢复原生媒体轮廓或引用背景，正文由 TextBinding 负责。
    }
}
