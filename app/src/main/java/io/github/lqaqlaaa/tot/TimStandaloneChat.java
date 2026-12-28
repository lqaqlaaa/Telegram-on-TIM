package io.github.lqaqlaaa.tot; // 装配自绘聊天页、真实历史读取与受终态能力门控的发送入口。

import android.content.Context; // 在现有宿主窗口的上下文创建模块根，不使用 TIM 的控件树。
import android.content.Intent; // 只消费已由宿主接到的导航描述，不主动发出新 Intent。
import android.os.Looper; // 验证本模块的页面接线只在 Android 主线程执行。
import java.util.List; // 历史读取得到本模块的时间线快照，不把宿主对象交给视图。
import java.util.Objects; // 要求宿主导航方提供窗口上下文和明确的返回动作。
import java.util.function.Consumer; // 沿用控制器的异步历史与发送回执，不把回调直接送进控件。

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
        ChatSource source = new ChatSource(loader, route, account); // 为同一会话独立准备读桥与发送桥，解析发送失败不撤销历史能力。
        return new StandaloneChatPage(context, route.title(), route.chatType() == 2, source.writable(), source, () -> account.get() != null, leave); // 只有终态关联能力和当前可用性同时通过才开放编辑器，不受历史桥只读常量永久禁用。
    }

    private static final class ChatSource implements ChatController.Source { // 读写共享会话与账号栅栏，但发送能力缺失不破坏独立的历史入口。
        private final ClassLoader loader; // 接受数据的宿主类加载器固定于创建页面的进程。
        private final TimChatSession route; // 固定会话及该次导航参数的存在性、原始类型和值，不从全局补取。
        private final ChatAccountFence account; // 请求、回执和页面查看共用同一账号许可。
        private final TimChatSender sender; // 仅保存当前会话解析成功的发送桥，缺失时历史仍可用。
        private TimChatHistory history; // 第一次实际读取时才解析业务桥；只由控制器所在主队列设置。

        ChatSource(ClassLoader loader, TimChatSession route, ChatAccountFence account) { // 只解析发送能力并保存会话快照，不读取历史或提交消息。
            this.loader = loader; // 后续请求须以相同的类加载器校验历史接口。
            this.route = route; // 持有原生会话与同一次导航的漫游输入，避免只传 session 时丢失参数。
            this.account = account; // 读取前后发现账号变化时都能永久失效。
            TimChatSender resolved; // 发送解析结果独立于尚未建立的历史桥。
            try { // 精确发送 ABI 或运行态失败只能关闭发送，不能将页面变成历史错误页。
                resolved = TimChatSender.create(loader, route.session(), account); // 复用同一个真实会话和既有账号栅栏，不重新发现账号。
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不传播宿主异常原文，不更改历史参数或伪造发送桥。
                resolved = null; // 保留本地及漫游历史接线，页面只缺发送能力。
            }
            sender = resolved; // 同一页面固定使用这一个发送桥，刷新不会重建并绕过不确定结果保护。
            String diagnostic = route.roamDiagnostic(); // 诊断仅由会话类的固定分支生成，不包含输入或异常原文。
            if (!diagnostic.isEmpty()) { // 缺键或错型每页仅报告一次，刷新不会重复输出。
                try { TotEntry.log(diagnostic); } catch (Throwable ignored) {} // 诊断通道失效也不得阻断本地历史读取，不转存日志异常。
            }
        }

        boolean writable() { // 页面初始化和真实提交都不能把仅有可调用 ABI 当成发送终态已核实。
            try { // 能力探测出错同样只禁用发送，不影响历史源。
                return account.get() != null && sender != null && sender.confirmationSupported() && sender.available(); // 必须同时具备本次消息终态关联、当前可用性及原账号许可。
            } catch (RuntimeException | LinkageError ignored) { // 接口尚未就绪或宿主版本不兼容时不暴露编辑器。
                return false; // 不以历史可读或普通操作回执成功冒充可确认发送。
            }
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
                if (history == null) { // 仅首次读取解析业务桥，随后刷新继续使用相同会话和导航参数。
                    Long appid = route.roamAppId(); // 缺键、空值或错型均为 null，不把它们转换成合法零值。
                    history = appid == null ? TimChatHistory.create(loader, route.session(), account) // 无有效漫游参数时仍建立原有三参本地历史桥。
                            : TimChatHistory.create(loader, route.session(), account, appid.longValue()); // 合法 Long 原值实际进入四参工厂，不再只保存未使用字段。
                }
            } catch (ReflectiveOperationException error) { // 不传递原始错误或伪造空列表；运行异常由控制器处理。
                callback.accept(null); // 显示读取失败，用户可以决定是否再刷新。
                return; // 不在一次读取中自行重试或换用其他正常会话。
            }
            history.readHistory(callback, deadlineNanos); // 完整性与已核实条目保持原合同，截止时刻按控制器原值传到数据源。
        }

        @Override // 只有控制器明确提交才检查发送能力，不在加载或刷新时发送。
        public void send(String text, Consumer<ChatController.Delivery> callback) { // 原文和三态直接交接，不裁切正文、不生成乐观消息。
            if (callback == null || account.get() == null) return; // 没有接收方或账号许可失效时不提交也不回填。
            boolean supported, available; // 将终态关联能力与本次可提交状态分开，避免忙碌被误报为可安全重发。
            try { // 每次提交重新检查，不沿用页面打开时的能力快照。
                supported = sender != null && sender.confirmationSupported(); // 未核实本次消息关联及发送终态时绝不调用发送器。
                available = supported && sender.available(); // 只有确证能力成立才检查当前账号、会话和在途占位。
            } catch (RuntimeException | LinkageError ignored) { // 能力状态不可核实则不发送，也不暗示先前在途消息未生效。
                if (account.get() != null) callback.accept(ChatController.Delivery.UNKNOWN); // 仅向仍有效的原账号交付保守结果，控制器保持草稿并禁止重复发送。
                return; // 不重建发送桥或重试探测。
            }
            if (!available) { // 无终态能力与已占用或不确定必须区分。
                if (account.get() != null) callback.accept(supported ? ChatController.Delivery.UNKNOWN : ChatController.Delivery.REJECTED); // 未支持是未调用的拒绝，已支持但不可提交不谎报可安全重发。
                return; // 此分支没有真实发送，不影响独立历史读取。
            }
            sender.send(text, result -> { // 唯一真实发送调用保留原串；调用异常继续由控制器按 UNKNOWN 处理。
                if (account.get() != null) callback.accept(result); // 原样透传发送器三态，切号静默丢弃；关闭页另由控制器的 screen 和 token 屏障丢弃。
            }); // 不保存正文、不主动刷新或清草稿，只有控制器接到真实 CONFIRMED 才执行后续动作。
        }
    }
}
