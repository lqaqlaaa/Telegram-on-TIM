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
    private final boolean geometry; // 将只有槽位的临时头像轨道与真正承载时间的内容区分开。
    private final int original; // 昵称和时间提出宽度要求前的原生最小宽度。
    private int first = -1, second = -1; // 各记录一次两种异步装饰写过的宽度，顺序不固定。
    private Runnable skin, header, stamp, avatar, size; // 逐个接收本次绑定的恢复动作，不保存消息项。
    private static int errors; // 头像、昵称和时钟分别限次诊断，避免一个故障掩盖另一个。
    private Runnable late; // 暂缺昵称槽时只保留一个补查任务，成功或重绑即停。
    private int attempts; // 每轮独立计算实际补查次数，不因重复布局重新计数。
    private boolean closed; // 防止行重绑和文字重绑重复撤销同一装饰。

    private RowDecor(View root, View target, TextBinding text, boolean geometry) { // 只接收本次已核对归属的控件。
        this.root = root; // 保留与挂接监听相同的清理锚点。
        this.target = target; // 用原控件核验宽度写入的所有权。
        this.geometry = geometry; // 临时外槽就绪不等于图片或文字主体已经回到行内。
        this.text = text; // 使用绑定对象身份，不比较消息或昵称内容。
        original = target.getMinimumWidth(); // 早于昵称预绘制和时钟投递取得宽度快照。
    }

    private static RowDecor current(View key) { // 从任一已登记控件寻找仍有效的装饰。
        WeakReference<RowDecor> ref = ACTIVE.get(key); // 不因查询而创建新绑定。
        return ref == null ? null : ref.get(); // 已回收的状态等价于没有装饰。
    }

    static boolean owns(View row, View target) { // 同一行补查只有发现新主体才替换现有的几何绑定。
        RowDecor active = current(row); // 取该行最近一次完整绑定。
        return active != null && !active.closed && active.root == row && active.target == target; // 双向身份一致才能复用旧轨道。
    }

    static boolean ready(View root) { // 返回的是实际主体归属，不以时间开关或头像是否可见判定。
        RowDecor active = current(root); // 每次从本轮行索引取值，避免使用已撤销的旧装饰。
        if (active == null || active.closed || active.geometry || active.root != root || !ChatRows.contains(root, active.target)) return false; // 只有占位或外框已移出时不算就绪。
        if (active.size instanceof MediaSize size && !size.active()) return false; // 图片已返回而旧尺寸监听曾因移出失效时重装；宿主主动接管不重试。
        return active.text == null || ChatRows.contains(active.target, active.text.text); // 同一个文字容器也可能更换内部正文，不能继续沿用旧时间。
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

    static void bind(View root, View target, TextBinding text, boolean groupHead, View fresh, BubblePosition position, boolean outgoing, long time, boolean file, boolean geometry) { // 仅在宿主整行布局或独立重绘成功后接入。
        clear(root); // 同行更换内容时先回收原装饰。
        clear(target); // 控件被移到其他行时也不能重复挂接。
        RowDecor decor = new RowDecor(root, target, text, geometry); // 状态只随这一行存在。
        try { // 任一阶段抛错时统一撤回已安装的部分。
            WeakReference<RowDecor> ref = new WeakReference<>(decor); // 两个弱索引共享同一对象身份。
            ACTIVE.put(root, ref); // 供下一次行级刷新清理。
            ACTIVE.put(target, ref); // 供文字换肤和宽度协作查询。
            root.addOnLayoutChangeListener(decor); // 让视图在实际使用期间持有撤销句柄。
            boolean night = HostPalette.night(target.getContext()); // 以当前 TIM 主题而非模块页面为准。
            boolean reply = !geometry && !file && text == null && MediaStyle.replyTarget(target); // 只有真实的引用外框才能获得回复排版。
            boolean media = !geometry && !file && text == null && !reply; // 排除文件、普通文字和只参与头像计算的卡片。
            try { // 样式失败不应再次截断头像的邻接关系。
                if (file) decor.skin = FileStyle.apply(target, outgoing, night, position); // 文件卡换底并重排已核验的图标、文字和进度或操作槽，保留宿主交互。
                if (reply) decor.skin = MediaStyle.reply(target, outgoing, night, position); // 引用专用样式负责正文起始对齐。
                if (media) { // 对经核实的独立媒体先定尺寸再建轮廓和时间。
                    decor.size = MediaSize.apply(target); // 不把相册、视频或文件图标统一放大。
                    decor.skin = MediaStyle.media(target, outgoing, position); // 由轮廓适配器决定支持范围。
                }
            } catch (RuntimeException | LinkageError failure) { // 即使某类皮肤不支持也应保留别的行能力。
                report(8, "消息外观", failure); // 不输出宿主内容。
            }
            if (!outgoing) { // 仅接收侧处理昵称和头像，发送侧仍不进入此分支。
                boolean header = MediaAnchor.allowHeader(groupHead, geometry, media, media && MediaStyle.videoTarget(target), media ? target.getId() : View.NO_ID); // 已定位的媒体按视频类型或相册面板编号放行，非媒体不查控件编号。
                decor.sender(position, header, fresh, night, media, true); // 禁止新增标题时仍登记头像，视频和相册沿用原媒体标题布局。
            }
            if (!geometry && time > 0L && Appearance.current().clock != 4) { // 时间关闭或没有有效时刻时不占用排版空间。
                try { // 时间排版不能让头像或群昵称随之失效。
                    float density = target.getResources().getDisplayMetrics().density; // 按实际窗口密度计算避让。
                    int edge = Math.max(1, Math.round(6f * density)); // 媒体层可按测量结果再收紧留白。
                    int right = media ? edge : BubblePosition.rightPx(outgoing, density); // 发送侧给尾尖留位。
                    int bottom = media ? edge : Math.max(0, target.getPaddingBottom() - Math.round(4f * density)); // 引用外框由时间层检查实际可用底距。
                    if (media && MediaStyle.videoTarget(target)) bottom += Math.round(22f * density); // 保留原播放进度和时长显示区域。
                    TextView label = text != null && text.text instanceof TextView body ? body : null; // 非标准控件按独立分支避开内容。
                    decor.stamp = MessageStamp.attach(target, label, time, outgoing, night, media, right, bottom); // 引用传空正文且不启用媒体底板。
                } catch (RuntimeException | LinkageError failure) { // 各自处理异常，不撤销成功的原生槽位绑定。
                    report(1, "时间标记", failure); // 不输出时刻。
                }
            }
        } catch (RuntimeException | LinkageError failure) { // 不把损坏的半套装饰交给下一次重绑。
            decor.close(); // 先还原本次已改部分。
            throw failure; // 交给调用入口统一记录脱敏故障。
        }
    }

    private void sender(BubblePosition position, boolean groupHead, View fresh, boolean night, boolean media, boolean firstPass) { // 每次只装配尚未成功的昵称或头像。
        if (closed || current(root) != this || !ChatRows.contains(root, target)) return; // 拒绝复用后才抵达的定位任务。
        if (groupHead && header == null) { // 只为接收侧群组首或独立消息定位原生名称。
            try { // 不让昵称控件异常中断整段头像跟随。
                View nick = SenderHeader.nickname(root); // 返回原生槽位，由其监听具体标签的异步布局。
                if (nick != null) header = SenderHeader.attach(target, nick, position, night, media, fresh); // 让组首昵称控制器独立确认本行并协调气泡内留白。
            } catch (RuntimeException | LinkageError failure) { // 未找到原生昵称时不造替代姓名。
                report(2, "群昵称", failure); // 不记录用户标识。
            }
        }
        if (firstPass) { // 轨道自己的预绘制会补查尚未挂窗的头像，不能因昵称迟到而重建轨道。
            try { // 即使昵称槽或控制器不完整，也登记这一段的几何边界。
                View photo = SenderHeader.avatar(root); // 允许本轮没有可见头像，由同组已加载的原生控件提供画面。
                avatar = AvatarRail.attach(root, target, photo, position); // 只在初次绑定安装一次，避免滚动中断开触摸转交。
            } catch (RuntimeException | LinkageError failure) { // 头像异常不影响时间与原生消息。
                report(4, "头像随动", failure); // 不记录身份和具体头像数据。
            }
        }
        if (groupHead && header == null) { // 主体先到而昵称槽迟到时，只补装缺失的昵称控制器。
            int delay = RowWake.delay(attempts); // 复用首屏节奏并严格限制总次数。
            if (delay < 0) return; // 重试用尽后不再轮询，也不重建头像轨道。
            late = () -> { // 用最新归属判断代替对旧位置的信任。
                if (closed || !ChatRows.live(root, target)) return; // 已回收、已换项的行不允许补装旧标签。
                attempts++; // 真正到达本轮行才计一次。
                sender(position, true, fresh, night, media, false); // 仅寻找再次出现的槽，不重复安装头像。
            };
            root.postOnAnimationDelayed(late, delay); // 未挂窗行的主线程队列在挂窗后开始执行。
        }
    }

    private static void report(int bit, String part, Throwable error) { // 对每一类显示问题只给一条无身份诊断。
        if ((errors & bit) != 0) return; // 已报告则不按消息输出。
        errors |= bit; // 保留同一次进程内已报告标记。
        TotEntry.log(part + "暂不可用，其余布局独立处理：" + error.getClass().getSimpleName()); // 仅报告功能和异常类别。
    }

    @Override // 即使一行在同一控件内更换层次，也要检查目标是否仍属该行。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不触碰聊天内容或其他列表项。
        if (!closed && (!ChatRows.contains(root, target) || (text != null && !ChatRows.contains(target, text.text)))) close(); // 目标或正文脱离后撤销旧装饰，等待新主体。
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
        if (late != null) undo(() -> root.removeCallbacks(late)); // 主动移除尚未执行的昵称定位，关闭标记仍阻止已经出队的任务。
        undo(avatar); // 终止跨行绘制和触摸代理，再恢复其余显示属性。
        undo(stamp); // 取消异步定位，移除本行时间。
        undo(header); // 撤回本轮的昵称槽位可见性和宽度修订。
        if (first >= 0) undo(() -> { // 只有本次增宽过才需要复核中间值，异常不再阻断底图恢复。
            int width = target.getMinimumWidth(); // 逆序恢复后可能因异步插入顺序仍残留中间宽度。
            if (width != original && (width == first || width == second)) target.setMinimumWidth(original); // 未知第三方写入不回滚。
        });
        undo(skin); // 先移除跟随新尺寸的轮廓和文件、引用样式。
        undo(size); // 时间和轮廓撤销后才恢复媒体原始尺寸，避免清理中再计算旧标记。
    }
}
