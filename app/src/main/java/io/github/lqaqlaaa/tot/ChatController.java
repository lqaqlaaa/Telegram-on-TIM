package io.github.lqaqlaaa.tot; // 会话控制器只依赖本模块定义的消息，不参与宿主渲染。

import java.lang.ref.WeakReference; // 异步回执不应把已关闭的页面保活。
import java.util.Collections; // 未返回真实数据前使用空集合，不构造假消息。
import java.util.List; // 数据桥返回按时间线排列的本模块消息。
import java.util.Objects; // 缺少必要整合对象时在接线处报错，不带入界面。
import java.util.function.Consumer; // 桥可以异步回传单次结果，不直接写控件。

final class ChatController { // 一个控制器只服务一个会话、一个可见期间。
    enum Delivery { CONFIRMED, REJECTED, UNKNOWN } // 未确认不等于失败，不能据此自动重发。
    record History(List<ChatState.Message> rows, boolean incomplete) {} // 区分本轮已核实的条目与历史是否读全。
    private static final long READ_LIMIT = 8000L; // 历史未响应时给模块自己的错误态，允许用户再取数。
    private static final long SEND_LIMIT = 15000L; // 未获确证时冻结提交，不将超时当作未发送。

    interface Source { // 每个实现只绑定当前已验证的会话，并在分发前确认有效身份。
        void read(Consumer<List<ChatState.Message>> callback); // 非阻塞调用，成功回传不可变或已独占的列表，失败回传 null。

        default void readHistory(Consumer<History> callback) { // 让旧来源沿用原读取接口，有不完整结果的来源可覆盖此方法。
            read(rows -> callback.accept(rows == null ? null : new History(rows, false))); // 非 null 列表（含空列表）表示完整，null 仍表示读取失败。
        }

        default void readHistory(Consumer<History> callback, long deadlineNanos) { // 截止值由本轮控制器一次性计算，旧来源无需改变自己的回执合同。
            readHistory(callback); // 默认只转发一次，不重置预算、不重复读取或发送。
        }

        void send(String exactText, Consumer<Delivery> callback); // 仅提交用户明确选择的文本；结果有歧义须如实回传 UNKNOWN。
    }

    interface Ui { // 所有页面状态在同一个 UI 队列串行访问。
        void post(Runnable task, long milliseconds); // 从任意线程安全排队；即便延迟为零也不可在调用栈内同步执行。
        void cancel(Runnable task); // 只取消该控制器登记的具体定时任务，不取消页面其他工作。
    }

    interface Screen { // 页面只能从本控制器拿到快照和确证信号。
        void render(ChatState.Snapshot snapshot); // 按快照显示，不探测原版布局。
        void clearSent(String exactText); // 若现有草稿仍等于已确证的发送文本，页面才清空它。
    }

    private final String title; // 会话标题来自拍下的单会话导航或数据，不使用原版标题控件。
    private final boolean group, allowSend; // 固定会话类型和已经核实的业务能力，不能由页面控件开启。
    private final Source source; // 独立的数据与动作入口，不替换界面内部子项。
    private final Ui ui; // 绑定固定的主队列，用于串行分发回执并管理等待上限。
    private Screen screen; // 关闭时主动断开页面引用，不恢复或转入原版控件。
    private List<ChatState.Message> current = Collections.emptyList(); // 只记录最近一次真实、校验通过的历史快照。
    private ChatState.Phase phase = ChatState.Phase.LOADING; // 未打开历史前始终不可发送。
    private boolean uncertain; // 未确认的发送在当前界面不再提交，避免重复造成外部副作用。
    private Runnable readDeadline, sendDeadline; // 分开撤销历史等待和发送等待。
    private String sendingText; // 只记待确认的原始草稿，失败或关闭后立即清掉控制器引用。
    private Object readTicket, sendTicket; // 区分每次真实请求，迟到或重复回执不可覆盖后续状态。

    ChatController(String title, boolean group, boolean allowSend, Source source, Ui ui, Screen screen) { // 初始化只连接对象，不发请求也不发送消息。
        this.title = title; // 交给快照统一处理缺省标题。
        this.group = group; // 决定分组是否需要来自真实群成员的身份。
        this.allowSend = allowSend; // 静态能力仍须经过页面就绪及防重闸门。
        this.source = Objects.requireNonNull(source); // 缺少桥接实现时不能装作连通。
        this.ui = Objects.requireNonNull(ui); // 没有队列就不能保证回执的线程和顺序。
        this.screen = Objects.requireNonNull(screen); // 页面引用只在当前生命周期使用。
    }

    void refresh() { // 由首次打开、用户刷新或已确证发送触发，须在 UI 队列调用。
        if (screen == null || readTicket != null || sendTicket != null) return; // 关闭、取数未完或在途发送时不叠加请求。
        long deadlineNanos = System.nanoTime() + READ_LIMIT * 1_000_000L; // 从本轮入口固定八秒绝对截止，包含页面排队和数据桥解析的耗时。
        Object token = new Object(); // 每次历史都领取一个独立身份。
        readTicket = token; // 回执乱序或重复时只能取回本轮的身份。
        readDeadline = () -> readFinished(token, null); // 超时按历史不可用处理，保留最近一次已加载数据。
        ui.post(readDeadline, READ_LIMIT); // 先登记超时再发起调用，支持最快的宿主回执。
        show(ChatState.Phase.LOADING, "正在读取聊天记录…"); // 当场绘制模块自己的加载，不等宿主显示页面。
        if (screen == null || readTicket != token) return; // 即使显示回调触发同步离开，也不继续请求。
        WeakReference<ChatController> owner = new WeakReference<>(this); // 避免等待底层返回时保活窗口。
        Ui queue = ui; // 异步函数只保留队列和弱引用，不强持有控制器。
        try { // 桥的运行异常只影响本页历史能力。
            source.readHistory(history -> queue.post(() -> { // 历史回执可以从任意线程回来，状态变更只在 UI 队列。
                ChatController live = owner.get(); // 页面已经释放时可以直接丢弃这一批结果。
                if (live != null) live.readFinished(token, history); // 把已核实条目和完整性一起交给仍在当前页的控制器。
            }, 0L), deadlineNanos); // 回执仍排入UI队列，原始截止值向下传递，包装器不得重新加八秒。
        } catch (RuntimeException | LinkageError error) { // 只使用固定错误提示，不传递宿主异常中的会话内容。
            readFinished(token, null); // 没有成功回执则保留当前快照并等待明确重试。
        }
    }

    private void readFinished(Object token, History history) { // 一次历史仅接纳第一个仍在当前页的结果。
        if (screen == null || readTicket != token) return; // 退出、超时后补回或重复回调不更新当前窗。
        readTicket = null; // 先撤销身份，后续可以安全发起下一轮。
        ui.cancel(readDeadline); // 尽早取消无效的后备回调。
        readDeadline = null; // 释放这次等待任务。
        if (history == null) { // 缺少回执或读取超时都不清空已证实的旧记录。
            show(ChatState.Phase.ERROR, "未能读取聊天记录，可刷新重试。"); // 用户在模块界面内看见原因和可用动作。
            return; // 失败不是成功空历史，不修改已有列表。
        }

        List<ChatState.Message> verified; // 整份列表校验通过后才允许替换已保存记录。
        try { // 完整及不完整的条目都必须通过同一套快照校验。
            verified = new ChatState.Snapshot(title, group, phase, history.rows(), "", false).messages(); // 只留下冻结副本，不缓存来源列表。
        } catch (RuntimeException error) { // 列表缺失或损坏时保留旧记录，不展示本轮未通过校验的数据。
            show(ChatState.Phase.ERROR, "聊天记录格式不受支持，可刷新重试。"); // 只显示固定诊断，不输出任何消息数据。
            return; // 结束当前失败轮，不自动回退到原版。
        }

        if (history.incomplete()) { // 未读全不能宣称历史已成功加载，即使本轮已核实零条。
            String note; // 分开说明本轮核实的记录、沿用的旧记录以及无可显示记录三种情况。
            if (!verified.isEmpty()) { // 本轮的本地与漫游条目均已核实才允许显示，不推测尚未读到的历史。
                current = verified; // 用本轮核实的非空列表替换旧记录。
                note = "聊天记录读取不完整，仅显示已核实的记录，可刷新重试。"; // 部分批次可以含漫游结果，不把全部条目误称为本地来源。
            } else if (!current.isEmpty()) { // 本轮核实到零条，但页面仍有上一份可信记录。
                note = "聊天记录读取不完整，保留上次已核实的记录，可刷新重试。"; // 不把旧快照误称为本轮已读取的记录。
            } else { // 本轮和之前都没有可展示的已核实条目。
                note = "聊天记录读取不完整，暂无已核实的记录，可刷新重试。"; // 没有记录可显示不等于已经核实会话为空。
            }
            show(ChatState.Phase.ERROR, note); // 沿用既有错误态，保持可刷新且禁止提交消息。
            return; // 不进入只对完整结果开放的就绪状态。
        }
        current = verified; // 只有完整历史才允许用空列表替换已显示记录。
        show(ChatState.Phase.READY, ""); // 成功后由页面按真实条目决定是否显示空状态。
    }

    void send(String text) { // 只由用户在当前页面主动提交，加载与刷新绝不调用此入口。
        if (!canSend() || text == null || text.trim().isEmpty()) return; // 禁用、繁忙和纯空白都不触及宿主发送服务。
        Object token = new Object(); // 回执只对当前明确提交有效，不能应用到新草稿。
        sendTicket = token; // 先占用提交闸门，防止快速连点造成重复提交。
        sendingText = text; // 不裁切换行和空白，把用户的原始有效内容交给已验证的服务。
        sendDeadline = () -> sendFinished(token, Delivery.UNKNOWN); // 发送超时保留输入，不能重发。
        ui.post(sendDeadline, SEND_LIMIT); // 先准备处理无回执的结果，再进行唯一一次提交。
        show(ChatState.Phase.READY, "正在发送…"); // 同时禁用发送按钮，用户仍可以保存其草稿。
        if (screen == null || sendTicket != token) return; // 页面同步关闭时不继续发起外部动作。
        WeakReference<ChatController> owner = new WeakReference<>(this); // 服务不因持有回调而引用页面。
        Ui queue = ui; // 只跨线程共享队列接口和请求身份。
        try { // 同一提交最多调用一次底层动作，不为修复失败重试。
            source.send(text, result -> queue.post(() -> { // 回执入队后再决定是否能清草稿。
                ChatController live = owner.get(); // 已关闭会话收到的结果只由实际数据服务留存。
                if (live != null) live.sendFinished(token, result); // 旧轮次绝不清除当前草稿。
            }, 0L)); // 回执只排队一次，零延时不是同步切回页面。
        } catch (RuntimeException | LinkageError error) { // 抛错不能证明外部操作未生效。
            sendFinished(token, Delivery.UNKNOWN); // 留下不确定提示而非嘱咐立刻重发。
        }
    }

    private void sendFinished(Object token, Delivery result) { // 回执只消费一次，不制造乐观气泡或伪造时间。
        if (screen == null || sendTicket != token) return; // 退出、已超时或过期请求的结果不再接收。
        sendTicket = null; // 先使其余回执失效，才调用页面。
        ui.cancel(sendDeadline); // 确认后撤销该次后备超时任务。
        sendDeadline = null; // 释放定时任务引用。
        String exact = sendingText; // 留给视图核对是否仍是原草稿。
        sendingText = null; // 状态对象不长期缓存已提交内容。
        if (result == Delivery.CONFIRMED) { // 只有底层明确确证才能清除匹配的草稿并查看最新记录。
            screen.clearSent(exact); // 视图自行保留发送期间后来编辑过的内容。
            refresh(); // 读取真实历史，不用临时消息冒充成功。
        } else if (result == Delivery.REJECTED) { // 底层明确拒绝时，允许用户在此页面自行重试。
            show(ChatState.Phase.READY, "未发送，草稿已保留。"); // 不触碰草稿或重新提交。
        } else { // 空结果、异常和超时都按不确定处理。
            uncertain = true; // 在此页余下生命周期拒绝重复提交；查看历史仍可用。
            show(ChatState.Phase.READY, "发送结果未确认，草稿已保留。请先刷新记录，勿重复发送。"); // 不宣称消息丢失或成功。
        }
    }

    private boolean canSend() { // UI 按钮与真正的提交入口共享同一个许可条件。
        return screen != null && allowSend && phase == ChatState.Phase.READY && readTicket == null && sendTicket == null && !uncertain; // 只有健康的当前页能执行真实动作。
    }

    private void show(ChatState.Phase next, String note) { // 每次更新绑定同一快照，不借用旧界面的错误提示。
        phase = next; // 先发布状态，再计算发送权限。
        if (note.isEmpty() && uncertain) note = "上一条发送结果未确认。"; // 刷新成功仍如实解释为何发送被禁用。
        if (screen != null) screen.render(new ChatState.Snapshot(title, group, next, current, note, canSend())); // 当前页只接收已验证的数据列表及固定提示。
    }

    void close() { // 在关闭窗口或切换会话时调用，不替代用户确认或跨会话回收草稿。
        screen = null; // 先断开视图，后续任何回执都失去显示许可。
        readTicket = sendTicket = null; // 作废在途的历史和发送身份，不取消已经受理的用户动作。
        if (readDeadline != null) ui.cancel(readDeadline); // 不保留退出页面的超时任务。
        if (sendDeadline != null) ui.cancel(sendDeadline); // 无须在旧页提示过期发送状态。
        readDeadline = sendDeadline = null; // 结束本轮回调的生命周期。
        sendingText = null; // 不将草稿写入日志或跨会话留存。
        current = Collections.emptyList(); // 不为关闭页保留聊天记录。
    }
}
