package io.github.lqaqlaaa.tot; // 把单会话发送桥限定在现有控制器与账号栅栏所在包内。

import java.lang.reflect.Field; // 只读取已经核实的 AIOUtil 公开单例。
import java.lang.reflect.Method; // 缓存完整签名匹配的公开业务方法。
import java.lang.reflect.Modifier; // 校验静态属性与可见性，不放宽访问权限。
import java.lang.reflect.Proxy; // 用宿主加载器实现普通业务操作回调。
import java.util.ArrayList; // 按发送入口的真实擦除类型封装一个文字元素。
import java.util.concurrent.ScheduledFuture; // 在回执完成后取消本轮单次截止任务。
import java.util.concurrent.ScheduledThreadPoolExecutor; // 共用一个不轮询宿主的截止调度器。
import java.util.concurrent.TimeUnit; // 让等待预算与单调时钟使用同一纳秒单位。
import java.util.concurrent.atomic.AtomicBoolean; // 使账号或会话失效永久生效。
import java.util.function.Consumer; // 只向控制器交付三态结果，不直接操作界面。

final class TimChatSender { // 仅调用本版普通文本业务，不实现协议、重试或乐观消息。
    private static final long LIMIT_NANOS = 15_000_000_000L; // 包含参数准备在内，超过十五秒不再等待业务回执。
    private final Abi abi; // 工厂完整核验成功后才发布这些反射成员。
    private final Object session; // 只认可创建时主线提供的真实 AIOSession。
    private final ChatAccountFence account; // 复用主线的永久失效账号栅栏，不另找运行账号。
    private final String owner, peer; // 只在内存保存绑定身份与目标，不输出到日志或异常。
    private final int chatType; // 普通私聊为一，普通群聊为二，不接受临时或频道会话。
    private final AtomicBoolean lost = new AtomicBoolean(); // 一旦发现身份变化就永久停止发送和回填。
    private final Object gate = new Object(); // 保护发送占位、调用边界和唯一回执交付。
    private Attempt active; // 同一桥同时最多有一个尚未结束的明确提交。
    private boolean uncertain; // 出现不确定结果后，本实例不允许再次提交。
    private boolean closing; // 清理旧监听期间临时禁止新提交，不与永久不确定标记混用。

    private TimChatSender(Abi abi, Object session, ChatAccountFence account, String owner, int chatType, String peer) { // 只保存已经回查过的绑定，不在构造时发送。
        this.abi = abi; // 使用这一宿主加载器解析出的精确成员。
        this.session = session; // 固定会话对象，禁止在全局寻找替代目标。
        this.account = account; // 与读取桥和页面使用同一个账号许可。
        this.owner = owner; // 固定创建时账号，账号恢复也不能复活旧许可。
        this.chatType = chatType; // 固定普通会话类型，发送前仍需回查。
        this.peer = peer; // 原样保存对端标识，不裁切或转换身份空间。
    }

    static TimChatSender create(ClassLoader loader, Object session, ChatAccountFence account) throws ReflectiveOperationException { // 工厂只解析及校验业务能力，不发送消息。
        if (loader == null || session == null || account == null) throw unavailable(); // 缺少可信输入时不尝试发现账号或会话。
        try { // 宿主错误统一转换为不带敏感原文的固定诊断。
            String owner = account.get(); // 只通过调用方传入的既有许可取得绑定身份。
            if (owner == null) throw unavailable(); // 未登录或许可失效时不能建立发送桥。
            Abi abi = new Abi(loader); // 核对全部参数、返回类型、可见性和静态属性。
            if (!abi.sessionType.isInstance(session)) throw unavailable(); // 不接受其他加载器或其他版本的同名对象。
            Object contact = abi.contact(session); // 使用宿主 AIOUtil.g 从真实会话转换 Contact。
            if (!abi.contactType.isInstance(contact)) throw unavailable(); // 没有真实 Contact 时不得构造猜测目标。
            int type = (int) abi.chatType.invoke(contact); // 从 Contact 读取实际 NT 类型。
            String peer = (String) abi.peer.invoke(contact); // 从 Contact 读取未经改写的目标标识。
            String guild = (String) abi.guild.invoke(contact); // 普通私聊与群聊必须没有频道域。
            if ((type != 1 && type != 2) || !hasText(peer) || !noGuild(guild)) throw unavailable(); // 明确拒绝不在本桥范围内的会话。
            abi.routed(abi.serviceType); // 只确认正常消息业务路由可用，不调用发送。
            abi.routed(abi.utilType); // 只确认正常文字元素工厂路由可用，不构造正文。
            TimChatSender sender = new TimChatSender(abi, session, account, owner, type, peer); // 建立不会跟随其他页面切换的桥。
            if (!sender.sameBinding()) throw unavailable(); // 解析期间账号或目标变化也要拒绝发布。
            return sender; // 仅交付完整核验过的可调用反射桥。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不附宿主异常、账号、会话或正文。
            throw unavailable(); // 对外保持约定的反射异常类型，便于主线关闭发送入口。
        }
    }

    boolean available() { // 表示精确 ABI 已解析且本实例现在仍允许一次提交，不保证外部送达。
        if (!sameBinding()) return false; // 身份或目标失效时即刻关闭能力。
        synchronized (gate) { // 与截止任务和发送占位保持一致。
            return active == null && !uncertain && !closing; // 在途、永久不确定和旧监听清理阶段均禁止新提交。
        }
    }

    boolean confirmationSupported() { // 区分能调用发送与能确证本次发送终态，供组合层独立门控。
        return abi.terminal != null; // 只有宿主 ID 工厂、显式 ID 发送、正常 Send 终态及成对监听均精确解析成功才支持确认。
    }

    void send(String exactText, Consumer<ChatController.Delivery> callback) { // 入口只占位和排队，不在界面或截止线程调用宿主。
        long started = System.nanoTime(); // 在任何身份检查和排队前固定十五秒预算。
        if (callback == null || lost.get()) return; // 没有接收方或已失效时不创建业务。
        if (!hasText(exactText)) { // 空白可以在调用宿主前明确拒绝。
            if (owner.equals(account.get())) deliver(callback, ChatController.Delivery.REJECTED); // 只向仍有效的账号回填，不改写正文。
            return; // 此分支不会注册或发送。
        }
        Attempt attempt = new Attempt(callback, started); // 请求状态不保存正文，正文只随有界业务任务存活。
        boolean occupied; // 在锁外交付拒绝或不确定。
        synchronized (gate) { // 仅用短锁串行化名额与本桥占位。
            occupied = active != null || uncertain || closing; // 在途、清理和永久不确定不能新发。
            if (occupied) uncertain = true; // 并发 UNKNOWN 也永久关闭该桥。
            else if (WorkPools.SLOTS.tryAcquire()) { // 全部桥合计最多四份外部业务、清理和交付责任。
                attempt.leased = true; // 只有完整释放三类责任后才归还名额。
                WorkPools.ATTEMPTS.add(attempt); // 派发失败或外部挂起时仍保留明确责任。
                active = attempt; // 先占位，再安装截止和排队业务。
            }
        }
        if (occupied || !attempt.leased) { // 无名额时不新增线程、队列或宿主操作。
            if (owner.equals(account.get())) deliver(callback, occupied ? ChatController.Delivery.UNKNOWN : ChatController.Delivery.REJECTED); // 容量拒绝确实尚未发送。
            return; // 不借用调用方线程运行宿主任务。
        }
        try { // 调度失败必须释放尚未开始的业务责任。
            synchronized (gate) { // 先安排截止，排队时间也计入同一预算。
                attempt.timeout = Deadlines.TIMER.schedule(() -> retire(attempt, ChatController.Delivery.UNKNOWN), // 截止只退役和派发，不调用宿主、不等待 Receipt 锁。
                        Math.max(0L, LIMIT_NANOS - (System.nanoTime() - started)), TimeUnit.NANOSECONDS); // 不给排队或注册重新分配十五秒。
            }
            WorkPools.BUSINESS.execute(() -> runSend(attempt, exactText)); // 私有有界业务池承受宿主注册或发送阻塞。
        } catch (RuntimeException | LinkageError ignored) { // 不用调用线程兜底执行可能阻塞的业务。
            attempt.businessDone.set(true); // 已确认本轮没有成功提交业务任务。
            finish(attempt, false); // 仅在未跨发送边界时可能明确拒绝。
            attempt.release(); // 结果交付结束后才真正归还名额。
        }
    }

    private void runSend(Attempt attempt, String exactText) { // 每个已授权提交只执行这一份业务任务，绝不重试。
        try { // 宿主反射全部离开截止线程，正文保持原串。
            if (!pending(attempt) || !sameBinding()) { // 排队期间超时或切号不能开始宿主发送。
                finish(attempt, false); // 旧轮次由 active 身份自然丢弃。
                return; // 不查找替代账号或会话。
            }
            Object service = abi.routed(abi.serviceType); // 每次重新取得普通消息服务，不跨账号缓存服务实例。
            Object util = abi.routed(abi.utilType); // 使用宿主正常文字工厂，保留其热补丁及业务实现。
            Object contact = abi.contact(session); // 由绑定会话重新生成真实目标，避免沿用旧快照。
            if (!matches(contact)) throw unavailable(); // 当前 Contact 不符合绑定时绝不发往新目标。
            Object element = abi.createText.invoke(util, exactText); // 原文直接传入宿主公开工厂，不 trim、替换或自行拼装协议。
            if (!abi.elementType.isInstance(element) || !Integer.valueOf(1).equals(abi.elementKind.invoke(element))) throw unavailable(); // 工厂产物必须确实为普通文字元素。
            Object text = abi.elementText.invoke(element); // 只读取本次新建的文字对象，不读取历史或私聊库。
            if (!abi.textType.isInstance(text) || !exactText.equals(abi.textContent.invoke(text))) throw unavailable(); // 回查元素正文与提交原文完全一致。
            ArrayList<Object> elements = new ArrayList<>(1); // 按宿主真实入参类型创建本次独占列表。
            elements.add(element); // 普通文本发送只携带这一个已验证的文字元素。
            Receipt receipt = prepareReceipt(attempt); // 支持终态时先由宿主生成 ID，并安装本轮可成对释放的监听。
            if (abi.terminal != null && receipt == null) { // 准备期间已被截止退役时不降级补发另一种发送。
                finish(attempt, false); // 保留本次真实未调用状态，不重新取得占位。
                return; // 本轮绝不因为监听准备失败而自动换入口再发。
            }
            Object listener = Proxy.newProxyInstance(abi.callbackType.getClassLoader(), new Class<?>[] {abi.callbackType}, (proxy, method, args) -> { // 此代理仅接收操作回执，终态由独立的本轮消息监听确认。
                if (abi.onResult.equals(method)) { // 仅处理完整签名为 onResult(int,String) 的操作回执。
                    if (receipt == null || args == null || args.length != 2 || !Integer.valueOf(0).equals(args[0])) finish(attempt, true); // 无终态链或操作错误为 UNKNOWN；正常零码仅继续等本轮 Send 状态。
                    return null; // 宿主操作回调没有返回值。
                }
                if (method.getDeclaringClass() != Object.class) return null; // 不实现未经验证的其他宿主行为。
                return switch (method.getName()) { // 对象方法不泄露账号、正文或回执错误文本。
                    case "equals" -> args != null && args.length == 1 && proxy == args[0]; // 代理相等只依据对象身份。
                    case "hashCode" -> System.identityHashCode(proxy); // 散列不使用会话或正文。
                    case "toString" -> "TimChatSender.Callback"; // 固定诊断名称不携带用户数据。
                    default -> null; // 不处理其他对象行为。
                }; // 结束与消息内容无关的代理对象方法。
            }); // 宿主持有代理时也不会保留提交正文或已经交付的消费者。
            if (!sameBinding() || !matches(contact)) { // 紧邻调用再次核对账号、会话及将传入的 Contact。
                finish(attempt, false); // 不符合绑定时退役本轮，不换账号或目标重试。
                return; // 身份变化后绝不进入发送入口。
            }
            boolean committed; // 原子记录截止任务是否已先行取消本次调用。
            synchronized (gate) { // 与超时退役共用边界，未占位的旧任务不得提交。
                committed = active == attempt && System.nanoTime() - attempt.started < LIMIT_NANOS; // 预算已耗尽时不再调用宿主。
                if (committed) attempt.invoked = true; // 从这里起即使反射抛错，也不能证明外部操作未发生。
            }
            if (!committed) { // 截止在调用边界前获胜时停止，不延长等待窗口。
                finish(attempt, false); // 此分支的未调用请求才可能交付 REJECTED。
                return; // 不发出迟到的补偿发送。
            }
            if (receipt == null) abi.send.invoke(service, contact, elements, listener); // 未解析终态链时仅沿已接受的原三参数入口提交一次，结果不能确证。
            else abi.terminal.send.invoke(service, contact, receipt.id, elements, listener); // 有完整终态链时仅调用一次正常 sendMsgWithMsgId，关联同一宿主生成 ID。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不传播可能包含原文的宿主异常，更不自动补发。
            finish(attempt, false); // 是否已经提交在同一状态锁内决定，调用后的任何异常均为 UNKNOWN。
        } finally { // 结果超时不能冒充阻塞中的原业务已经退出。
            attempt.businessDone.set(true); // 只有 runSend 真正退出才释放业务责任。
            attempt.release(); // 清理和交付尚未结束时仍保留全局名额。
        }
    }

    private Receipt prepareReceipt(Attempt attempt) throws ReflectiveOperationException { // 在唯一发送前取得宿主消息 ID，并安装本轮可释放监听。
        TerminalAbi terminal = abi.terminal; // 只使用已完整解析的终态链，不猜测缺失成员。
        if (terminal == null) return null; // 旧版本仍沿原发送合同返回不确定，不伪装具有终态能力。
        Object service = terminal.source.invoke(null); // 沿正常 f.e() 获取当前消息业务服务。
        if (!terminal.serviceType.isInstance(service)) throw unavailable(); // 服务未就绪时不生成替代 ID。
        Long id = (Long) terminal.generate.invoke(service, chatType); // 由宿主 Q 使用正常服务器时间生成本次唯一消息 ID。
        if (id == null || id == 0L) throw unavailable(); // 缺失或默认 ID 无法可靠关联，不能按正文认领。
        Receipt receipt = new Receipt(terminal, service, id, attempt, rows -> receiveTerminal(attempt, rows), removed -> cleanupFinished(attempt, removed)); // 状态批次与清理完成分开回调，不保存正文。
        synchronized (gate) { // 登记责任只用短锁，不等待宿主注册返回。
            if (active != attempt) return null; // 已退役请求不得再注册监听。
            attempt.cleanupDone.set(false); // 从这里起只有确实未注册或实际移除才能归还名额。
            attempt.receipt = receipt; // 同一尝试保留原监听对象，退役不抹掉待清理证据。
            WorkPools.DEBTS.add(receipt); // 全局有限债务表保留服务、代理和失败状态，不盲目重试。
        }
        receipt.start(); // 原注册可阻塞业务线程，但截止仍能封闭消费者并交付 UNKNOWN。
        return receipt; // 后续只允许把此 ID 传给一次正常业务发送。
    }

    private void receiveTerminal(Attempt attempt, ArrayList<?> rows) { // 只处理当前请求 ID 的状态，不比较正文或时间邻近。
        if (!pending(attempt) || !sameBinding() || rows == null) return; // 旧请求、切号或损坏批次不读取记录。
        Receipt receipt; // 在状态锁内取得本轮固定的关联信息。
        synchronized (gate) { // 未真正跨过发送边界的通知不能确认本次提交。
            if (active != attempt || !attempt.invoked || attempt.receipt == null) return; // 注册时同步通知与退役通知均忽略。
            receipt = attempt.receipt; // 只使用生成后实际用于本次发送的宿主 ID。
        }
        try { // 无法核验的记录不能猜成成功。
            TerminalAbi terminal = receipt.abi; // 与该监听使用同一套宿主类型和方法。
            for (Object record : rows) { // 不解码正文，只筛选本次消息的状态与归属。
                if (!pending(attempt)) return; // 收到终态后立即停止读取其余记录。
                if (!terminal.recordType.isInstance(record) || !Long.valueOf(receipt.id).equals(terminal.id.invoke(record))) continue; // 第一个业务筛选条件就是精确 ID。
                if (!Integer.valueOf(chatType).equals(terminal.chatType.invoke(record)) || !peer.equals(terminal.peer.invoke(record)) // 类型和对端必须仍与本页相同。
                        || !noGuild((String) terminal.guild.invoke(record)) || !owner.equals(terminal.sender.invoke(record))) continue; // 同时核对无频道域及本账号发送方向。
                int status = (int) terminal.status.invoke(record); // 读取正常状态通知中的 sendStatus，不采用操作回调返回码。
                if (status == 2 || status == 3) finish(attempt, false, true); // 原生报告 g→k(msgId,true) 将这两个状态作为 Send 成功终态。
                else if (status == 0) finish(attempt, true); // 原生报告 k(msgId,false) 为失败；已调用过发送仍保守返回 UNKNOWN。
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不输出宿主记录、异常或用户数据。
            finish(attempt, true); // 关联后的核验异常不能报告已成功或建议重发。
        }
    }

    private static final class Receipt { // 消费者封闭与宿主移除分别记账，重复关闭只返回真实状态，不重试。
        enum State { NEW, REGISTERING, REGISTERED, REGISTER_UNCERTAIN, CLEANUP_QUEUED, REMOVING, REMOVED, NOT_REGISTERED, REMOVE_FAILED, DISPATCH_FAILED } // 未返回、失败与已移除互不混淆。
        final TerminalAbi abi; // 固定本轮真实终态接口。
        final Object service, listener; // 未核实移除前始终保留原服务与原代理的清理责任。
        final long id; // 精确消息 ID 不由正文或时间推测。
        final Attempt attempt; // 资源许可直到业务、交付和实际清理都结束才归还。
        final java.util.concurrent.atomic.AtomicReference<State> state = new java.util.concurrent.atomic.AtomicReference<>(State.NEW); // 只用短原子状态迁移，不持锁调用宿主。
        final AtomicBoolean sealed = new AtomicBoolean(); // 封闭消费者不代表宿主已经移除监听。
        volatile Consumer<ArrayList<?>> events; // 封闭时立即断开页面及正文无关的消费者。
        volatile Consumer<Boolean> completion; // 请求退役后置空，迟到清理不能复活旧尝试。

        Receipt(TerminalAbi abi, Object service, long id, Attempt attempt, Consumer<ArrayList<?>> events, Consumer<Boolean> completion) { // 只准备代理，不调用宿主。
            this.abi = abi; // 保存精确反射成员。
            this.service = service; // 保留成对注销所需的原实例。
            this.id = id; // 保留本轮宿主生成的 ID。
            this.attempt = attempt; // 保存有界资源归属，不额外保存正文。
            this.events = events; // 仅当前请求有效时允许交付状态批次。
            this.completion = completion; // 清理结果与消息终态分开回报。
            listener = Proxy.newProxyInstance(abi.listenerType.getClassLoader(), new Class<?>[] {abi.listenerType}, (proxy, method, args) -> { // 代理不截断宿主正常消息事件。
                if (abi.onUpdate.equals(method)) { // 仅处理已核实的状态通知签名。
                    Consumer<ArrayList<?>> target = this.events; // 封闭之后不再取回消费者。
                    if (!sealed.get() && target != null && args != null && args.length == 1 && args[0] instanceof ArrayList<?> rows) target.accept(rows); // 下层仍按请求身份及精确 ID 再次拦截迟到通知。
                    return null; // 状态通知没有返回值。
                }
                if (method.getDeclaringClass() != Object.class) return null; // 已校验其余事件均为 void，全部忽略。
                return switch (method.getName()) { // 对象方法不泄露账号或消息 ID。
                    case "equals" -> args != null && args.length == 1 && proxy == args[0]; // 只按代理身份比较。
                    case "hashCode" -> System.identityHashCode(proxy); // 只返回对象身份散列。
                    case "toString" -> "TimChatSender.TerminalListener"; // 固定名称不带用户数据。
                    default -> null; // 其他对象行为无副作用。
                }; // 结束非业务对象方法。
            }); // 清理失败的代理也不会因 events 继续保活页面消费者。
        }

        void start() throws ReflectiveOperationException { // 仅业务执行器调用，整个宿主注册过程不持 Receipt 或发送状态锁。
            if (!state.compareAndSet(State.NEW, State.REGISTERING)) throw unavailable(); // 封闭或重复注册都不重新调用宿主。
            if (sealed.get()) { // 截止在真正注册前获胜则无需执行宿主注册。
                state.set(State.NOT_REGISTERED); // 明确记录从未调用注册，而非伪报已经移除。
                settled(true); // 此路径可以归还未发生的监听责任。
                throw unavailable(); // 调用方不得继续发送。
            }
            try { // 注册抛错也不能证明没有部分生效。
                abi.add.invoke(service, listener); // 唯一一次正常注册；宿主阻塞只占业务线程。
                state.set(State.REGISTERED); // 只有正常返回才记录为已注册。
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 保留注册结果不明状态，不能当作未执行。
                state.set(State.REGISTER_UNCERTAIN); // 原服务和代理仍承担待移除责任。
                throw error; // 由发送异常路径退役，不自动再次注册。
            } finally { // 注册迟到返回时也要兑现此前截止提出的清理请求。
                if (sealed.get()) queueRemoval(); // 不等待清理返回，也不在此处执行注销。
            }
        }

        State close() { // 截止路径只封闭消费者和原子排队，不等待监视器或宿主调用。
            events = null; // 先切断消费者，再安排可能永不返回的外部清理。
            sealed.set(true); // 阻止以后重新注册或继续消费通知。
            if (state.compareAndSet(State.NEW, State.NOT_REGISTERED)) settled(true); // 尚未开始注册时准确记录无外部责任。
            else queueRemoval(); // REGISTERING 保持待清理，等原注册真实返回后再移除。
            return state.get(); // 重复关闭返回 REMOVE_FAILED 等原状态，绝不将封闭当作移除成功。
        }

        private void queueRemoval() { // 每份监听最多排队一次，不因重复 close 或失败自动重试。
            State previous = state.get(); // 读取当前可核实的注册状态。
            if (previous != State.REGISTERED && previous != State.REGISTER_UNCERTAIN) return; // 注册未返回、已排队或失败都不重复执行。
            if (!state.compareAndSet(previous, State.CLEANUP_QUEUED)) return; // 并发封闭只能有一个清理责任领取者。
            try { // 执行器拒绝时保留明确未启动状态，不交给调用线程代跑。
                WorkPools.CLEANUP.execute(this::remove); // 异步清理专用有界池，绝不占截止线程。
            } catch (RuntimeException | LinkageError ignored) { // 不输出宿主或执行器异常原文。
                state.set(State.DISPATCH_FAILED); // 原服务和代理保留在债务表，不假报移除。
                settled(false); // 通知仍有效的确认请求转为 UNKNOWN。
            }
        }

        private void remove() { // 仅清理线程执行，宿主阻塞不能阻止本轮截止交付。
            if (!state.compareAndSet(State.CLEANUP_QUEUED, State.REMOVING)) return; // 未领取或已执行的清理不重做。
            try { // 只把宿主调用本身的异常归类为移除结果不明。
                abi.remove.invoke(service, listener); // 使用同一原服务及原代理执行唯一一次正常移除。
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 外部结果不明，不能凭异常认定已经释放。
                state.set(State.REMOVE_FAILED); // 固定保留失败状态，不清除责任也不自动重试。
                settled(false); // 已封闭消费者，旧回执不能再产生成功。
                return; // 不把失败路径继续记为已移除。
            }
            state.set(State.REMOVED); // 只有宿主正常返回才记为已移除，内部完成通知不能改写这一事实。
            settled(true); // 在宿主异常分类之外通知完成，避免把内部故障误报为注销失败。
        }

        private void settled(boolean removed) { // 清理资源归还与页面回执分离，迟到返回只更新原轮责任。
            if (removed) { // 仅实际移除或明确未注册才可消除清理债务。
                WorkPools.DEBTS.remove(this); // 删除的仅是本轮原监听责任，不涉及其他请求。
                attempt.cleanupDone.set(true); // 标记本轮清理实际完成。
                attempt.release(); // 还要等待原业务退出及结果消费者返回才归还全局名额。
            }
            Consumer<Boolean> target = completion; // 已退役时该消费者已断开。
            if (target != null) target.accept(removed); // 上层仍按 active 身份和截止值复核，不能复活超时请求。
        }
    }

    private static final class TerminalAbi { // 只在消息 ID、显式 ID 发送及正常终态监听都可精确解析时启用。
        final Class<?> serviceType, listenerType, recordType; // 与本版内核消息业务保持一致的加载器类型。
        final Method source, generate, send, add, remove, onUpdate; // 正常服务工厂、ID 工厂、显式 ID 发送与成对监听。
        final Method id, chatType, peer, guild, sender, status; // 只读取精确关联与发送终态所需字段。

        TerminalAbi(ClassLoader loader, Class<?> contact, Class<?> messages, Class<?> operation) throws ReflectiveOperationException { // 此处只核对元数据，不调用任何业务。
            serviceType = Abi.load(loader, "com.tencent.qqnt.kernel.api.u"); // Q 和消息监听的真实公开业务接口。
            listenerType = Abi.load(loader, "com.tencent.qqnt.kernel.nativeinterface.IKernelMsgListener"); // 原生状态通知接口，不是会话列表监听。
            recordType = Abi.load(loader, "com.tencent.qqnt.kernel.nativeinterface.MsgRecord"); // 状态通知携带的真实消息记录类型。
            if (!serviceType.isInterface() || !listenerType.isInterface() || !Modifier.isPublic(listenerType.getModifiers())) throw unavailable(); // 不为未知类型伪造监听。
            for (Method event : listenerType.getMethods()) if (event.getReturnType() != void.class) throw unavailable(); // 不给未实现的非 void 通知编造返回值。
            source = Abi.method(Abi.load(loader, "com.tencent.qqnt.msg.f"), "e", serviceType, true); // 复用本版历史桥已核实的正常 f.e() 服务路径。
            generate = Abi.method(serviceType, "Q", Long.class, false, int.class); // Q(chatType) 内部使用服务器毫秒时间，不由模块自造 ID。
            send = Abi.method(messages, "sendMsgWithMsgId", void.class, false, contact, long.class, ArrayList.class, operation); // 原生 s1→u.t 保留生成的同一消息 ID。
            add = Abi.method(serviceType, "addMsgListener", void.class, false, listenerType); // 原生 addListener 正常注册，不修改宿主实现。
            remove = Abi.method(serviceType, "removeMsgListener", void.class, false, listenerType); // 原生 removeListener 成对注销。
            onUpdate = Abi.method(listenerType, "onMsgInfoListUpdate", void.class, false, ArrayList.class); // 仅使用真实消息状态更新通知。
            id = Abi.method(recordType, "getMsgId", long.class, false); // 用精确消息 ID 认领本轮，绝不匹配正文。
            chatType = Abi.method(recordType, "getChatType", int.class, false); // 确认普通私聊或群聊类型未变。
            peer = Abi.method(recordType, "getPeerUid", String.class, false); // 确认目标对端原串一致。
            guild = Abi.method(recordType, "getGuildId", String.class, false); // 排除频道或其他域。
            sender = Abi.method(recordType, "getSenderUid", String.class, false); // 核验记录确实由绑定账号发送。
            status = Abi.method(recordType, "getSendStatus", int.class, false); // 与正常 Send 报告读取的 sendStatus 为同一字段。
        }
    }

    private boolean pending(Attempt attempt) { // 准备阶段只允许当前占位继续。
        synchronized (gate) { // 与唯一退役操作使用同一把锁。
            return active == attempt; // 超时后不让旧准备流程重新取得发送权。
        }
    }

    private void finish(Attempt attempt, boolean operationReply) { // 操作回执、截止和异常仍不能直接表示发送成功。
        finish(attempt, operationReply, false); // 只有精确消息 ID 的正常终态通知可以传入确认标记。
    }

    private void finish(Attempt attempt, boolean operationReply, boolean confirmed) { // 已核实消息终态只进入等待清理阶段，截止继续有效。
        Receipt receipt; // 只在锁内领取原轮对象，锁外封闭消费者及排队清理。
        ChatController.Delivery fallback; // 没有成功终态时按真实发送边界分类。
        synchronized (gate) { // 不在该短锁内执行任何宿主方法。
            if (active != attempt) return; // 超时、重复和旧轮次不能重新认领。
            receipt = attempt.receipt; // 保留清理责任，不因退役置空原对象。
            if (confirmed && attempt.invoked && receipt != null && System.nanoTime() - attempt.started < LIMIT_NANOS) { // 只有有效的本轮成功终态可等待移除。
                if (attempt.terminalObserved) return; // 同一成功终态只发出一次清理请求。
                attempt.terminalObserved = true; // 此标记不是已交付成功。
                closing = true; // 清理完成前不允许新提交。
                fallback = null; // 此时不能取消截止或报告 CONFIRMED。
            } else { // 操作回调、准备失败及过期成功都不能直接确认。
                fallback = operationReply || attempt.invoked || !attempt.cleanupDone.get() ? ChatController.Delivery.UNKNOWN : ChatController.Delivery.REJECTED; // 注册责任未完也不暗示可安全重发。
            }
        }
        if (fallback != null) retire(attempt, fallback); // 失败和未知不等待宿主清理。
        else receipt.close(); // 仅封闭消费者并排队；真实移除结果由独立回调核对。
    }

    private void cleanupFinished(Attempt attempt, boolean removed) { // 仅宿主移除真实返回后才有资格继续确认。
        synchronized (gate) { // 迟到清理只更新资源，不触碰新尝试。
            if (active != attempt || !attempt.terminalObserved) return; // 已超时或没有成功终态时不能复活。
        }
        retire(attempt, removed ? ChatController.Delivery.CONFIRMED : ChatController.Delivery.UNKNOWN); // retire 内再次复核移除状态及原始截止。
    }

    private void retire(Attempt attempt, ChatController.Delivery candidate) { // 截止、失败和清理完成共用唯一退役入口，不等待宿主。
        Receipt receipt; // 封闭动作不调用宿主，只更新原子状态并提交异步任务。
        ChatController.Delivery result = candidate; // 最终确认必须经过锁内完整约束。
        synchronized (gate) { // 只有最先取得 active 的路径能交付。
            if (active != attempt) return; // 后续成功或清理返回均不可覆盖超时结果。
            receipt = attempt.receipt; // 保留原服务、代理及待清理状态供债务表继续跟踪。
            if (result == ChatController.Delivery.CONFIRMED && (!attempt.terminalObserved || !attempt.invoked || receipt == null // 不能仅凭清理成功确认未发送或未匹配的消息。
                    || receipt.state.get() != Receipt.State.REMOVED || System.nanoTime() - attempt.started >= LIMIT_NANOS)) result = ChatController.Delivery.UNKNOWN; // 注销未正常返回或预算耗尽则只能不确定。
            uncertain |= result == ChatController.Delivery.UNKNOWN; // 一旦未知，本实例永久禁止重发。
            closing = true; // 退役后仍保留交付闸门，旧结果完成预算核验前不能启动下一次提交。
            active = null; // 先退役，迟到任务只能归还原轮资源。
            attempt.deliveryCallback = attempt.callback; // 一次性转移给独立结果执行器，不在截止线程调用用户代码。
            attempt.callback = null; // 宿主旧回执不能再次取得消费者。
            if (receipt != null) receipt.completion = null; // 原轮清理后续返回不得重新通知旧页面。
            if (attempt.timeout != null) attempt.timeout.cancel(false); // 成功或其他先到结果才撤销原单次截止。
            attempt.timeout = null; // 释放调度句柄，不重复安排预算。
        }
        if (receipt != null) receipt.close(); // 不等待注册锁或注销返回；REGISTERING 会保留责任直到原调用返回。
        dispatch(attempt, result); // 截止线程只做有界派发，不做身份反射或消费者调用。
    }

    private void dispatch(Attempt attempt, ChatController.Delivery result) { // 单独结果池隔离账号提供方或消费者的潜在阻塞。
        try { // 不采用 CallerRunsPolicy，结果派发失败也不能阻塞截止线程。
            WorkPools.RESULTS.execute(() -> { // 四份许可对应至多四个未结束的结果任务。
                try { // 只在结果线程检查账号，不再转换宿主 Contact。
                    if (lost.get() || !owner.equals(account.get())) { // 切号后静默丢弃旧页面回填。
                        lost.set(true); // 账号失效永久生效，迟到清理不能解除。
                        return; // 不为保证显示而绕过账号栅栏。
                    }
                    ChatController.Delivery actual = result; // 排队期间也可能消耗原预算。
                    if (actual == ChatController.Delivery.CONFIRMED && System.nanoTime() - attempt.started >= LIMIT_NANOS) { // 到消费者前最后复核截止。
                        actual = ChatController.Delivery.UNKNOWN; // 不发送迟到成功回执。
                        synchronized (gate) { uncertain = true; } // 已对外未知就永久禁重发。
                    }
                    deliver(attempt.deliveryCallback, actual); // 消费者从不在截止、业务或清理线程执行。
                } finally { // 只有消费者真实返回才算交付责任结束。
                    attempt.deliveryCallback = null; // 清除页面消费者引用。
                    attempt.deliveryDone.set(true); // 与业务退出、真实清理共同决定名额归还。
                    synchronized (gate) { closing = false; } // 旧结果已经完成核验及消费者调用，此后才允许没有永久失效的新提交。
                    attempt.release(); // 迟到返回只能释放原轮资源，不能修改 active。
                }
            }); // 这里仅排队，不等待结果线程。
        } catch (RuntimeException | LinkageError ignored) { // 极端线程创建失败不回退到截止线程执行。
            attempt.deliveryDispatchFailed = true; // 保留 ATTEMPTS 中的消费者和名额，明确尚未交付而非假报完成。
            synchronized (gate) { uncertain = true; } // 派发不明也不能允许重发。
        }
    }

    private boolean sameBinding() { // 所有发送和回执均须仍属于创建时账号及会话。
        if (lost.get()) return false; // 已观察到失效时不允许旧账号重新登录后复活桥。
        try { // 回查失败也只能使本桥失效，不能寻找其他账号。
            if (owner.equals(account.get()) && matches(abi.contact(session)) && owner.equals(account.get())) return !lost.get(); // 转换前后核验同一许可，并再次拒绝并发检查已标记的永久失效。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不记录身份值或宿主错误原文。
            lost.set(true); // 无法核实时永久失效，不将未知当相同。
        }
        lost.set(true); // 已知不匹配同样永久关闭许可。
        return false; // 不继续发送或交付旧回执。
    }

    private boolean matches(Object contact) throws ReflectiveOperationException { // 验证实际 Contact 的普通会话归属，不只比较对象地址。
        return abi.contactType.isInstance(contact) && Integer.valueOf(chatType).equals(abi.chatType.invoke(contact)) // NT 类型必须和创建时相同。
                && peer.equals(abi.peer.invoke(contact)) && noGuild((String) abi.guild.invoke(contact)); // 对端原串必须一致且频道域仍为空。
    }

    private static boolean noGuild(String value) { // 普通私聊与群聊不使用频道域。
        return value == null || value.isEmpty(); // 不裁切非空域，不将频道伪装成普通会话。
    }

    private static boolean hasText(String value) { // 只判定空白，不生成修改后的正文副本。
        if (value == null) return false; // 缺失正文或目标不可用。
        for (int i = 0; i < value.length(); i++) { // 保留所有字符，只检查是否存在非空白。
            char ch = value.charAt(i); // 原串字符不会被替换或写入其他字段。
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch)) return true; // 全角空格也属于空白，其他有效文本保持原文。
        }
        return false; // 空串和纯空白串均不进入发送服务。
    }

    private static ReflectiveOperationException unavailable() { // 对外只提供固定能力错误，不附宿主异常链。
        return new ReflectiveOperationException("TIM 普通文本发送接口或会话不可核验"); // 不拼接身份、目标或正文。
    }

    private static void deliver(Consumer<ChatController.Delivery> callback, ChatController.Delivery result) { // 消费者线程切换由现有控制器负责。
        if (callback == null) return; // 已释放的消费者不重复交付。
        try { // 页面关闭或消费者失败不能触发宿主重发。
            callback.accept(result); // 只交付真实分类结果，不制造消息或时间。
        } catch (RuntimeException | LinkageError ignored) { // 不向宿主传播消费者异常，也不再次交付。
        }
    }

    private static final class Attempt { // 请求、交付和外部资源使用同一份身份，不按正文认领。
        final long started; // 保存唯一入口单调时间，不重新分配预算。
        Consumer<ChatController.Delivery> callback; // 在 gate 锁内转移一次，之后旧回执不可再取得。
        volatile Consumer<ChatController.Delivery> deliveryCallback; // 结果派发失败时保留真实未交付责任。
        ScheduledFuture<?> timeout; // 单次截止在等待清理时也不能撤销。
        boolean invoked, terminalObserved, leased; // gate 保护发送边界与终态，名额发布后不撤销。
        volatile boolean deliveryDispatchFailed; // 仅表示排队失败，不冒充消费者已收到结果。
        Receipt receipt; // 清理失败时保留原对象，不抹掉服务和代理身份。
        final AtomicBoolean businessDone = new AtomicBoolean(); // 宿主业务真正退出后置位。
        final AtomicBoolean cleanupDone = new AtomicBoolean(true); // 未创建监听时没有清理责任，登记后必须等真实完成。
        final AtomicBoolean deliveryDone = new AtomicBoolean(); // 消费者返回或因切号明确丢弃后置位。
        final AtomicBoolean released = new AtomicBoolean(); // 三类责任齐备后最多归还一次名额。

        Attempt(Consumer<ChatController.Delivery> callback, long started) { // 状态对象不保存正文。
            this.started = started; // 入口时间原值向下传递。
            this.callback = callback; // 只保存本轮结果接收方。
        }

        void release() { // 迟到资源返回仅清理原轮名额，不操作页面、active 或永久未知状态。
            if (leased && businessDone.get() && cleanupDone.get() && deliveryDone.get() && released.compareAndSet(false, true)) { // 阻塞和清理失败均不能假作全部释放。
                WorkPools.ATTEMPTS.remove(this); // 只在全部实际结束后移除责任记录。
                WorkPools.SLOTS.release(); // 归还本轮唯一许可，不创建额外并发名额。
            }
        }
    }

    private static final class WorkPools { // 全部桥共用有限资源，宿主不可取消调用最多占四份责任。
        static final java.util.concurrent.Semaphore SLOTS = new java.util.concurrent.Semaphore(4); // 不等待名额，没有空位直接明确拒绝尚未开始的提交。
        static final java.util.Set<Attempt> ATTEMPTS = java.util.concurrent.ConcurrentHashMap.newKeySet(); // 最多四份未完成业务、交付或清理责任。
        static final java.util.Set<Receipt> DEBTS = java.util.concurrent.ConcurrentHashMap.newKeySet(); // 最多四份未核实移除的原服务、代理和固定状态。
        static final java.util.concurrent.ThreadPoolExecutor BUSINESS = pool("TOT-SendBusiness"); // 宿主注册和发送阻塞只占业务池。
        static final java.util.concurrent.ThreadPoolExecutor CLEANUP = pool("TOT-SendCleanup"); // 宿主注销阻塞只占清理池。
        static final java.util.concurrent.ThreadPoolExecutor RESULTS = pool("TOT-SendResult"); // 账号提供方和消费者阻塞不拖住截止或清理。

        private static java.util.concurrent.ThreadPoolExecutor pool(String name) { // 不安装依赖，不采用无界线程或队列。
            java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(4, 4, 30L, TimeUnit.SECONDS, // 每池最多四个工作线程，空闲三十秒后允许退出。
                    new java.util.concurrent.ArrayBlockingQueue<Runnable>(4), task -> { // 每池最多四个排队任务，与全局四份责任上限对应。
                        Thread thread = new Thread(task, name); // 名称固定，不含账号、会话或正文。
                        thread.setDaemon(true); // 不因外部阻塞而保活进程。
                        return thread; // 只由标准线程池管理，不自行重启挂起任务。
                    }, new java.util.concurrent.ThreadPoolExecutor.AbortPolicy()); // 满额或创建失败抛错，绝不让截止线程代跑宿主。
            pool.allowCoreThreadTimeOut(true); // 不再有任务时释放空闲线程，不关闭仍在执行的外部调用。
            return pool; // 不提供自动重试、无限扩容或强制终止宿主的接口。
        }
    }

    private static final class Deadlines { // 按需初始化一个模块专用的轻量截止线程。
        static final ScheduledThreadPoolExecutor TIMER = createTimer(); // 所有桥共享调度器，不为每条消息创建线程。

        private static ScheduledThreadPoolExecutor createTimer() { // 只创建调度器，不发送消息或查询运行账号。
            ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, task -> { // 将全部截止任务限制在一个线程上。
                Thread thread = new Thread(task, "TOT-SendDeadline"); // 固定线程名不包含会话或正文。
                thread.setDaemon(true); // 不因等待回执而保活宿主进程。
                return thread; // 交给标准线程池管理生命周期。
            }); // 此时还没有安排任何外部业务。
            timer.setRemoveOnCancelPolicy(true); // 已取消的任务立即移出队列，释放消费者引用。
            return timer; // 不暴露循环执行或自动重试入口。
        }
    }

    private static final class Abi { // 精确边界来自 TIM 4.1.0(4050) 不可变 MCP 工作区 2fj9i9b2。
        final Class<?> sessionType, contactType, serviceType, utilType, callbackType, elementType, textType; // 绑定各模型和公开业务接口，不引用宿主编译依赖。
        final Field singleton; // AIOUtil.b 是已经核实的公开静态最终单例。
        final Method contactOf, route, send, createText, onResult; // 固定转换、路由、发送、文字工厂和操作回调。
        final Method chatType, peer, guild, elementKind, elementText, textContent; // 只回查本次目标与新建正文，不读取历史。
        final TerminalAbi terminal; // 仅完整终态 ABI 成功解析时非空，旧发送工厂能力不受可选链缺失影响。

        Abi(ClassLoader loader) throws ReflectiveOperationException { // 不枚举猜测名称，不选择近似重载。
            String kernel = "com.tencent.qqnt.kernel.nativeinterface."; // 文字模型与操作回调位于这个已核实包名。
            sessionType = load(loader, "com.tencent.aio.data.AIOSession"); // 正常会话对象必须来自宿主加载器。
            contactType = load(loader, "com.tencent.qqnt.kernelpublic.nativeinterface.Contact"); // Contact 位于 kernelpublic，而不是 kernel。
            serviceType = load(loader, "com.tencent.qqnt.msg.api.IMsgService"); // 使用公开业务层，保留宿主发送校验。
            utilType = load(loader, "com.tencent.qqnt.msg.api.IMsgUtilApi"); // 使用公开正常文字工厂，不自行拼装字段。
            callbackType = load(loader, kernel + "IOperateCallback"); // 这是操作回调，不被解释为发送终态回执。
            elementType = load(loader, kernel + "MsgElement"); // 接口工厂返回的真实元素类型。
            textType = load(loader, kernel + "TextElement"); // 元素中的普通文字模型。
            if (!serviceType.isInterface() || !utilType.isInterface() || !callbackType.isInterface() || !Modifier.isPublic(callbackType.getModifiers())) throw unavailable(); // 接口形状不匹配时不能创建代理。
            Class<?> aioUtil = load(loader, "com.tencent.mobileqq.aio.utils.AIOUtil"); // 与历史桥使用相同的正常会话转换。
            singleton = aioUtil.getDeclaredField("b"); // 只读取已核实单例，不尝试替代字段。
            int flags = singleton.getModifiers(); // 严格检查成员访问边界。
            if (singleton.getType() != aioUtil || !Modifier.isPublic(flags) || !Modifier.isStatic(flags) || !Modifier.isFinal(flags)) throw unavailable(); // 不使用 setAccessible 绕过宿主可见性。
            contactOf = method(aioUtil, "g", contactType, false, sessionType); // 精确匹配实例方法 g(AIOSession): Contact。
            Class<?> qRoute = load(loader, "com.tencent.mobileqq.qroute.QRoute"); // 普通业务路由入口与历史桥一致。
            route = method(qRoute, "api", load(loader, "com.tencent.mobileqq.qroute.QRouteApi"), true, Class.class); // 核对擦除返回类型，不假定返回 Object。
            send = method(serviceType, "sendMsg", void.class, false, contactType, ArrayList.class, callbackType); // MCP 实证三参数入口，不传自造消息 ID 或属性。
            createText = method(utilType, "createTextElement", elementType, false, String.class); // MCP 实证原文工厂，内部把原串写入类型一的文字元素。
            onResult = method(callbackType, "onResult", void.class, false, int.class, String.class); // 仅解析操作结果签名，不读取错误文本或推测成功终态。
            if (callbackType.getDeclaredMethods().length != 1) throw unavailable(); // 新增未知回调方法时关闭桥，不返回虚构默认结果。
            chatType = method(contactType, "getChatType", int.class, false); // 用 NT 类型校验目标。
            peer = method(contactType, "getPeerUid", String.class, false); // 用原始 UID 或群号校验目标。
            guild = method(contactType, "getGuildId", String.class, false); // 排除频道域。
            elementKind = method(elementType, "getElementType", int.class, false); // 回查工厂元素确实为普通文字。
            elementText = method(elementType, "getTextElement", textType, false); // 回查元素包含正确加载器的文字模型。
            textContent = method(textType, "getContent", String.class, false); // 回查实际正文未经裁切或替换。
            TerminalAbi resolved = null; // 可选终态链缺失时明确保留不支持，不编造监听接口。
            try { // 不改变已接受的普通发送与文字工厂解析合同。
                resolved = new TerminalAbi(loader, contactType, serviceType, callbackType); // 只做精确元数据核验，不注册监听或生成 ID。
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不支持的宿主版本仍可由能力接口如实关闭确认。
                resolved = null; // 任一真实签名缺失都不能报告确认能力。
            }
            terminal = resolved; // 构造完成后固定是否具有完整终态链。
        }

        Object contact(Object session) throws ReflectiveOperationException { // 不从全局页面或账号发现目标。
            Object util = singleton.get(null); // 只获取正常会话转换单例。
            if (!singleton.getType().isInstance(util)) throw unavailable(); // 宿主未就绪时不构造替代对象。
            return contactOf.invoke(util, session); // 转换调用方提供的唯一绑定会话。
        }

        Object routed(Class<?> type) throws ReflectiveOperationException { // 每次按真实接口重新获取当前业务实例。
            Object value = route.invoke(null, type); // 沿正常 QRoute.api(Class) 路由，不直接调用内核或协议。
            if (!type.isInstance(value)) throw unavailable(); // 空路由或错误类型不作为可用服务。
            return value; // 交给已经核验的公开方法使用。
        }

        private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException { // 类型解析不主动初始化未知宿主类。
            return Class.forName(name, false, loader); // 不搜索回退类或跨加载器对象。
        }

        private static Method method(Class<?> owner, String name, Class<?> result, boolean staticCall, Class<?>... args) throws ReflectiveOperationException { // 以完整声明签名约束每个反射调用。
            Method method = owner.getDeclaredMethod(name, args); // 只查指定声明，不枚举其他方法进行猜配。
            int flags = method.getModifiers(); // 公开性与静态属性均来自实际宿主成员。
            if (method.getReturnType() != result || !Modifier.isPublic(flags) || Modifier.isStatic(flags) != staticCall) throw unavailable(); // 任一项不符都关闭能力，不放宽权限。
            return method; // 保留原始公开访问边界。
        }
    }
}
