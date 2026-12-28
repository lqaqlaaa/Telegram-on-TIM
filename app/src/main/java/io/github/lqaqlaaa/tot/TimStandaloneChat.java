package io.github.lqaqlaaa.tot; // 只装配自绘聊天页和 TIM 当前会话的正常只读业务入口。

import android.content.Context; // 在现有宿主窗口的上下文创建模块根，不使用 TIM 的控件树。
import android.content.Intent; // 只消费已由宿主接到的导航描述，不主动发出新 Intent。
import android.os.Looper; // 验证本模块的页面接线只在 Android 主线程执行。
import java.util.List; // 历史读取得到本模块的时间线快照，不把宿主对象交给视图。
import java.util.Objects; // 要求宿主导航方提供窗口上下文和明确的返回动作。
import java.util.function.Consumer; // 延用控制器的异步只读回执，不把回调直接送进控件。

final class TimStandaloneChat { // 入口安装、窗口提交和原生导航的抑制由后续已验证的导航层负责。
    private static final String ACCOUNT_UNKNOWN = "当前 TIM 账号尚不可确认，请返回后重新打开聊天。"; // 未取得可靠 UID 时不显示标题或历史。
    private static final String CHAT_UNKNOWN = "暂无法确认此聊天会话，请返回后重新打开。"; // 参数不可核验时由 TOT 提示，不回退原版。

    private TimStandaloneChat() { // 每个页面由工厂建立，组合类本身不保存全局会话。
    }

    static StandaloneChatPage prepare(Context context, Intent intent, Runnable leave) { // 只准备独立页面，导航方挂载后再启动本页历史。
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("chat main thread"); // 不在数据线程创建 Android 窗口内容。
        Objects.requireNonNull(context); // 上下文必须来自当前有权打开的宿主窗口。
        Objects.requireNonNull(leave); // 即使无法读消息也必须保留明确的返回路径。
        ClassLoader loader = context.getClassLoader(); // 会话转换、账号与消息服务必须来自同一宿主版本的加载器。
        ChatAccountFence account; // 页面与历史源共享一次永久失效的账号绑定。
        try { // 先确认已登录且运行态有效，失败时不触及会话转换和历史 API。
            account = ChatAccountFence.bind(TimChatAccount.resolve(loader)); // 固定此页面被打开时实际对应的账号。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 不把宿主错误细节泄漏给界面或日志。
            return StandaloneChatPage.unavailable(context, ACCOUNT_UNKNOWN, leave); // 保持 TOT 自己的错误页面与返回动作。
        }
        if (account.get() == null) return StandaloneChatPage.unavailable(context, ACCOUNT_UNKNOWN, leave); // 未确认身份的请求不得进入消息服务。
        TimChatSession route; // 仅可信的正常私聊或群聊能提供数据源。
        try { // 参数缺失、类型不匹配和宿主尚未就绪均按真实失败处理。
            route = TimChatSession.fromIntent(loader, intent); // 使用已核实的宿主会话转换，不依赖消息列表或输入框。
            if (route == null || route.session() == null || (route.chatType() != 1 && route.chatType() != 2)) return StandaloneChatPage.unavailable(context, CHAT_UNKNOWN, leave); // 只接受有实际会话对象的普通私聊或群聊。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 不输出 Intent 或宿主异常原文。
            return StandaloneChatPage.unavailable(context, CHAT_UNKNOWN, leave); // 解析失败不伪装成正常的空聊天。
        }
        if (account.get() == null) return StandaloneChatPage.unavailable(context, ACCOUNT_UNKNOWN, leave); // 转换期间换号时不使用换号前的导航。
        ChatController.Source source = new ReadOnlyHistory(loader, route.session(), account); // 仅对已核验单一会话准备真实历史源，不立即查历史。
        return new StandaloneChatPage(context, route.title(), route.chatType() == 2, TimChatHistory.WRITABLE, source, () -> account.get() != null, leave); // 用户进入或刷新时读取；账号失效仍由 TOT 显示错误。
    }

    private static final class ReadOnlyHistory implements ChatController.Source { // 将服务尚未就绪与永久的会话解析失败分开。
        private final ClassLoader loader; // 接受数据的宿主类加载器固定于创建页面的进程。
        private final Object session; // 已解析的 AIOSession 只用于此页面，不随全局导航改变。
        private final ChatAccountFence account; // 请求、回执和页面查看共用同一账号许可。
        private TimChatHistory history; // 第一次实际读取时才解析业务桥；只由控制器所在主队列设置。

        ReadOnlyHistory(ClassLoader loader, Object session, ChatAccountFence account) { // 只保存单会话接线，不请求或发送数据。
            this.loader = loader; // 后续请求须以相同的类加载器校验历史接口。
            this.session = session; // 使用原生转换后的实际会话对象，不自己构造目标。
            this.account = account; // 读取前后发现账号变化时都能永久失效。
        }

        @Override // 兼容只能消费完整历史列表的调用方。
        public void read(Consumer<List<ChatState.Message>> callback) { // 旧接口无法表达部分有效，不能把它报成完整。
            readHistory(result -> callback.accept(result == null || result.incomplete() ? null : result.rows())); // 适配完整回执；失败与不完整统一返回 null。
        }

        @Override // 旧调用方没有原始截止值时仍只沿用可核实的本地读取。
        public void readHistory(Consumer<ChatController.History> callback) { // 不在兼容入口重新分配八秒预算。
            readHistory(callback, 0L); // 零表示未提供共享截止，历史桥不会据此启动漫游。
        }

        @Override // 页面控制器提供本轮原始截止值，初次ABI解析也包含在这一预算中。
        public void readHistory(Consumer<ChatController.History> callback, long deadlineNanos) { // 转发截止值，不重新计时、轮询或重复发请求。
            try { // 解析失败交给控制器自己的错误态，不触发宿主界面。
                if (history == null) history = TimChatHistory.create(loader, session, account); // 仅在 ABI、会话和账号都通过检查后保存桥；缺少已核实appid时不猜值。
            } catch (ReflectiveOperationException error) { // 不传递原始错误或伪造空列表；运行异常由控制器处理。
                callback.accept(null); // 显示读取失败，用户可以决定是否再刷新。
                return; // 不在一次读取中自行重试或换用其他正常会话。
            }
            history.readHistory(callback, deadlineNanos); // 完整性与已核实条目保持原合同，截止时刻按控制器原值传到数据源。
        }

        @Override // 本阶段没有经验证的原生发送校验及回执接线。
        public void send(String text, Consumer<ChatController.Delivery> callback) { // 即使外层误触发，也不读取文本或调用宿主发送。
            callback.accept(ChatController.Delivery.REJECTED); // 明确未提交，不把缺失能力变成未知发送结果。
        }
    }
}
