package io.github.lqaqlaaa.tot; // 通过 TIM 4.1.0 正常业务接口读取会话，不接触原生界面或数据库。

import java.lang.reflect.Field; // 仅读取静态核实过的公开模型字段。
import java.lang.reflect.Method; // 以精确签名调用会话查询和监听接口。
import java.lang.reflect.Modifier; // 拒绝同名但属性不符的成员。
import java.lang.reflect.Proxy; // 实现宿主自己的只读回调接口。
import java.util.ArrayList; // 复制宿主回执，发布独立不可变模型。
import java.util.Collections; // 为加载和账号失效状态提供明确的空集合。
import java.util.HashSet; // 校验会话事件方法的完整集合。
import java.util.List; // 保存全部回执行，不按聊天类型静默过滤。
import java.util.Objects; // 核对调用者提供的加载器和接收方。
import java.util.Set; // 限定可接收的真实会话变化事件。
import java.util.concurrent.Executors; // 为业务读取创建专用串行线程。
import java.util.concurrent.RejectedExecutionException; // 关闭期间不把迟到回调传播给宿主。
import java.util.concurrent.ScheduledExecutorService; // 串行处理查询、更新、超时和账号有效性检查。
import java.util.concurrent.ScheduledFuture; // 在结果或释放时取消计时任务。
import java.util.concurrent.TimeUnit; // 使用单调调度计时，不依赖墙上时钟。
import java.util.concurrent.atomic.AtomicBoolean; // 限定启动、关闭及单次回执的认领。
import java.util.function.Consumer; // 将不可变状态交给主线自行切换 UI 线程。

final class TimConversationSource implements AutoCloseable { // 一个实例只服务一次窗口和固定账号有效期。
    private final Abi abi; // 只保存已校验的反射句柄，不缓存账号字符串。
    private final ChatAccountFence account; // 复用永久失效的账号围栏，禁止跨账号重连。
    private final ScheduledExecutorService worker; // 所有内部状态改变均在同一条专用线程执行。
    private final AtomicBoolean started = new AtomicBoolean(); // 防止重复注册同一窗口的监听。
    private final AtomicBoolean closed = new AtomicBoolean(); // 关闭立即生效，不等待后台队列走完。
    private volatile ConversationState current; // 供 UI 在真正渲染时复核排队状态是否仍有效。
    private volatile String releaseStatus = "未注册"; // 让主线能区分待释放、释放成功和释放失败。
    private Consumer<ConversationState> receiver; // 仅在启动后保存窗口接收方，关闭时清除。
    private Object service, listener; // 仅为成对注销保留本次注册使用的业务服务和代理。
    private boolean registered, waiting, dirty, invalid, unavailable; // 跟踪监听、单飞查询、期间变化、永久失效与初始化失败。
    private long requestId, revision; // 分别排除迟到查询和迟到 UI 发布。
    private ScheduledFuture<?> timeout, accountWatch; // 保存当前查询超时和低频账号检查任务。

    private TimConversationSource(Abi abi, ChatAccountFence account) { // 创建窗口独有的数据源，不在构造时请求会话。
        this.abi = abi; // 保留本版精确 ABI。
        this.account = account; // 保留已绑定的同一账号围栏。
        worker = Executors.newSingleThreadScheduledExecutor(task -> { // 序列化反射请求与回执，避免更新覆盖。
            Thread thread = new Thread(task, "TOT-conversations"); // 明确业务线程归属，不使用宿主 UI 线程。
            thread.setDaemon(true); // 数据源线程不阻止进程正常退出。
            return thread; // 将线程交给调度器管理。
        });
    }

    static TimConversationSource open(ClassLoader loader) throws ReflectiveOperationException { // 建立已校验 ABI 和固定账号许可，尚不发起列表查询。
        Objects.requireNonNull(loader); // 不通过系统加载器或其他进程寻找宿主接口。
        ChatAccountFence fence = ChatAccountFence.bind(TimChatAccount.resolve(loader)); // 复用既有运行态读取，不触及认证或持久化。
        if (fence.get() == null) throw unavailable(); // 未登录或账号不可核实时拒绝打开本次数据源。
        Abi abi = new Abi(loader); // 同步仅检查类型和成员，不运行会话查询。
        if (fence.get() == null) throw unavailable(); // ABI 绑定期间换号同样拒绝，不自动重新绑定。
        return new TimConversationSource(abi, fence); // 每个窗口获得独立生命周期。
    }

    void start(Consumer<ConversationState> receiver) { // 接收方在本数据源后台线程执行，必须由窗口切回 UI 线程。
        Objects.requireNonNull(receiver); // 不允许无接收方的后台监听。
        if (closed.get() || !started.compareAndSet(false, true)) throw new IllegalStateException("会话数据源已经启动或关闭"); // 重复启动不重复注册。
        post(() -> { // 初始化、注册和首读都离开调用者线程。
            this.receiver = receiver; // 仅在工作线程保存接收方。
            if (!valid()) return; // 初始账号失效时只交付明确的失效态。
            publish(ConversationState.Phase.LOADING, Collections.emptyList(), "正在读取会话列表。"); // 加载不冒充成功空列表。
            try { // 服务获取或监听失败都不回退到原生列表。
                service = abi.service(); // 按已核实的 AppRuntime 正常业务入口取得会话服务。
                if (!valid()) return; // 取得服务期间换号时不得注册旧窗口。
                listener = Proxy.newProxyInstance(abi.listenerType.getClassLoader(), new Class<?>[] {abi.listenerType}, (proxy, method, args) -> { // 不实现或复用 TIM 的 Activity、View 或 Adapter。
                    if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args); // 提供稳定代理身份，不输出会话数据。
                    if (!abi.events.contains(method)) throw new UnsupportedOperationException("未核实的会话事件"); // 新版本未知方法不得被静默当作成功。
                    post(this::request); // 所有已核实事件均触发完整重读，不把增量载荷猜成完整列表。
                    return null; // 已校验的五个通知方法均无返回值。
                });
                registered = true; // 调用前记录可能发生的部分注册，失败时仍尝试成对清理。
                releaseStatus = "待释放"; // 调用方不能把开始注册视作已经释放。
                abi.add.invoke(service, listener); // h(IKernelRecentContactListener) 的真实实现调用 addListener。
                if (!valid()) return; // 注册后再核对账号，不发出旧账号查询。
                accountWatch = worker.scheduleWithFixedDelay(this::valid, 1, 1, TimeUnit.SECONDS); // 无业务事件时也主动撤销退出账号的窗口。
                request(); // 真实初读与后续刷新复用相同入口。
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 不向 UI 传播宿主异常文本或账号数据。
                unavailable = true; // 初始化失败永久禁止本实例继续查询，部分注册不能冒充可用连接。
                detach(); // 部分注册也按原服务与原代理注销，不另取新账号服务。
                if (!registered) service = null; // 注销失败时保留原服务，使 close 仍可对原监听做清理。
                publish(ConversationState.Phase.ERROR, Collections.emptyList(), "会话业务接口未能接通，请关闭后重试。"); // 失败与真实空列表严格区分。
            }
        });
    }

    void refresh() { // 允许主线显式刷新，也供会话通知复用。
        if (!started.get()) throw new IllegalStateException("会话数据源尚未启动"); // 不在未注册时悄悄发起一次性查询。
        post(this::request); // 所有查询串行执行，不占用窗口线程。
    }

    boolean isCurrent(ConversationState state) { // 窗口必须在 UI 队列真正执行时调用，拒绝延迟回填。
        if (state == null || closed.get() || current != state) return false; // 先拒绝空状态、已关闭窗口与已经替换的快照。
        boolean allowed = state.phase() == ConversationState.Phase.ACCOUNT_INVALID || account.get() != null; // 允许失效说明显示，其余状态必须仍持有原账号许可。
        return allowed && !closed.get() && current == state; // 账号读取可能跨线程耗时，返回前再次核对关闭标记与快照身份；该检查不是 UI 绘制锁。
    }

    boolean canOpen(ConversationState.Row row) { // 点击时再次核对账号和当前快照，不仅信任先前绘制的许可。
        ConversationState state = current; // 固定本次点击使用的状态快照。
        if (!isCurrent(state) || state.phase() != ConversationState.Phase.READY || row == null || !row.navigable()) return false; // 失败、加载、旧账号或不支持类型均不导航。
        for (ConversationState.Row candidate : state.rows()) if (candidate == row) return isCurrent(state); // 确认是当前源的真实行后再次核验，拒绝遍历期间被替换或关闭的快照。
        return false; // 旧行和调用方自行构造的等值行不能取得导航许可。
    }

    String releaseStatus() { return releaseStatus; } // 释放是异步操作，主线可读取明确结果，不能只凭 close 调用宣称注销成功。

    private void request() { // 工作线程中维持单飞查询，并合并读取期间到达的变化。
        if (!valid()) return; // 关闭或换号后不再查询。
        if (service == null || !registered || unavailable) return; // 未接通、未注册或初始化失败时都禁止查询。
        if (waiting) { dirty = true; return; } // 查询期间的变化只标记一次，结果后再补读。
        waiting = true; // 先登记请求，兼容宿主可能同步回调。
        dirty = false; // 新请求覆盖此前已合并的变化。
        long id = ++requestId; // 每次真实查询分配独立令牌。
        AtomicBoolean received = new AtomicBoolean(); // 宿主重复回调只接收第一份。
        timeout = worker.schedule(() -> finish(id, null, "会话列表读取超时，可刷新重试。"), 8, TimeUnit.SECONDS); // 超时必须进入失败态，不能无限加载。
        try { // 只解析和调用真实会话查询接口。
            Object callback = Proxy.newProxyInstance(abi.callbackType.getClassLoader(), new Class<?>[] {abi.callbackType}, (proxy, method, args) -> { // 仅实现完整资料查询的一次性回调。
                if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args); // 代理身份不包含私人数据。
                if (!method.equals(abi.onResult)) throw new UnsupportedOperationException("未核实的会话回执"); // 不接受名称相似但合同不同的回执。
                if (!received.compareAndSet(false, true) || closed.get()) return null; // 重复或关闭后的载荷不再解析。
                List<ConversationState.Row> rows = null; // 空引用只代表失败，不代表成功空集合。
                String failure = "会话列表读取失败，可刷新重试。"; // 不读取或记录宿主错误字符串。
                try { // 在宿主回调返回前复制成不持有宿主模型的快照。
                    if (account.get() != null && args != null && args.length == 3 && Integer.valueOf(0).equals(args[0]) && args[2] instanceof ArrayList<?>) rows = abi.rows((ArrayList<?>) args[2]); // 只认成功码零和真实列表载荷。
                    if (account.get() == null) rows = null; // 解析过程中换号的快照不能交付。
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 单行损坏使本轮明确失败，不能静默删行。
                    failure = "会话载荷无法完整核实，可刷新重试。"; // 固定原因不泄露异常或模型原文。
                }
                List<ConversationState.Row> result = rows; // 固定交付给串行线程的不可变行元素。
                String reason = failure; // 固定本轮失败说明，不捕获可变局部变量。
                post(() -> finish(id, result, reason)); // 回调只排队交付，不直接调用窗口。
                return null; // 查询回调没有返回值。
            });
            abi.query.invoke(service, callback); // getRecentContactInfos 直接委托真实内核完整资料查询，不读取缓存或截断为固定数量。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 宿主调用失败同样兑现一次明确失败。
            finish(id, null, "会话列表请求未能执行，可刷新重试。"); // 不暴露宿主堆栈或错误参数。
        }
    }

    private void finish(long id, List<ConversationState.Row> rows, String failure) { // 所有成功、错误和超时在同一线程汇合。
        if (!waiting || id != requestId || !valid()) return; // 旧请求、重复回执、关闭和换号均不得回填。
        waiting = false; // 认领本轮结束，之后到达的回调不再有效。
        if (timeout != null) timeout.cancel(false); // 不保留已经完成请求的超时任务。
        boolean reread = dirty; // 保存读取期间是否发生真实变化。
        dirty = false; // 下一轮重新合并后续变化。
        if (rows == null) publish(ConversationState.Phase.ERROR, previousRows(), failure); // 失败可以保留旧行，但阶段禁止点击与假报成功。
        else publish(rows.isEmpty() ? ConversationState.Phase.EMPTY : ConversationState.Phase.READY, rows, rows.isEmpty() ? "暂无会话。" : "会话列表已更新。"); // 本次完整成功快照始终发布，仅成功零条才为空态，不因持续变化而无限加载。
        if (reread) post(this::request); // 将本轮期间的所有变化合并为一次排队重读，继续复用单飞门禁；不等待后续安静才显示本次成功结果。
    }

    private boolean valid() { // 工作线程反复确认同一围栏，绝不重新绑定账号。
        if (closed.get() || invalid) return false; // 关闭和永久失效都不可恢复。
        if (account.get() != null) return true; // 仅当前运行态仍是打开时账号才放行。
        invalid = true; // 先永久封闭后清理，避免清理回调重新发起查询。
        waiting = false; // 取消所有旧查询的交付权。
        requestId++; // 使在途回执令牌失效。
        if (timeout != null) timeout.cancel(false); // 失效后不再报普通查询超时。
        if (accountWatch != null) accountWatch.cancel(false); // 失效围栏无需反复轮询。
        detach(); // 使用原注册对象注销，不访问新账号服务。
        publish(ConversationState.Phase.ACCOUNT_INVALID, Collections.emptyList(), "账号已退出或变化，请重新打开会话列表。"); // 立即清除旧账号行而不是保留预览。
        return false; // 调用方不得继续访问会话业务。
    }

    private List<ConversationState.Row> previousRows() { return current == null ? Collections.emptyList() : current.rows(); } // 普通读取失败仅保留已有核实数据，不生成演示行。

    private void publish(ConversationState.Phase phase, List<ConversationState.Row> rows, String status) { // 仅由串行工作线程发布状态。
        if (closed.get()) return; // close 立即撤销后续发布权。
        current = new ConversationState(phase, rows, status, ++revision); // 每次交付独立不可变状态与递增编号。
        if (receiver != null) receiver.accept(current); // 回调线程合同固定为本数据源工作线程。
    }

    private void post(Runnable task) { // 允许宿主任意回调线程安全排队。
        if (closed.get()) return; // 不在关闭后保留更多窗口任务。
        try { worker.execute(() -> { if (!closed.get()) task.run(); }); } // 队列真正执行时再次检查关闭状态。
        catch (RejectedExecutionException ignored) { } // 已关闭执行器拒绝迟到任务是正常释放边界。
    }

    private void detach() { // 只对本源注册过的同一服务和同一代理做成对释放。
        if (!registered || service == null || listener == null) return; // 从未注册时不调用宿主注销。
        try { // 不将注销调用成功与开始释放混为一谈。
            abi.remove.invoke(service, listener); // J(IKernelRecentContactListener) 的真实实现调用 removeListener。
            registered = false; // 仅在成功回执后标记已释放。
            listener = null; // 释放本源持有的监听代理。
            releaseStatus = "已释放"; // 主线可以据此区分注销成功。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 失败保留可诊断状态，不能虚报清理完成。
            releaseStatus = "释放失败"; // 不记录宿主异常和私人数据。
        }
    }

    @Override // 页面销毁必须调用本源关闭，而不是只停止绘制列表。
    public void close() { // 立即封闭回填，串行完成原服务的注销。
        if (!closed.compareAndSet(false, true)) return; // 重复关闭不会重复提交注销操作。
        worker.execute(() -> { // 清理不能走会丢弃关闭任务的普通 post。
            if (timeout != null) timeout.cancel(false); // 取消仍等待结果的超时。
            if (accountWatch != null) accountWatch.cancel(false); // 不再检查已销毁窗口的账号。
            detach(); // 注销原监听，实际结果由 releaseStatus 提供。
            current = null; // 不为关闭窗口保留会话内容。
            receiver = null; // 解除对窗口接收方的引用。
            if (!registered) service = null; // 注销成功后释放业务服务引用，失败则保留诊断事实。
        });
        worker.shutdown(); // 已排队清理仍会执行，不再接收新任务。
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) { // 动态代理只提供与业务内容无关的身份方法。
        if (method.getName().equals("equals")) return args != null && args.length == 1 && proxy == args[0]; // 监听容器按代理实例比较。
        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy); // 哈希不依赖会话或账号。
        return "TOTConversationCallback"; // toString 不包含宿主数据。
    }

    private static ReflectiveOperationException unavailable() { return new ReflectiveOperationException("TIM 会话业务 ABI 或账号不可用"); } // 统一使用固定诊断，不泄露原始异常。

    private static final class Abi { // 所有业务成员均按 TIM 4.1.0 样本精确绑定，不进行猜名兼容。
        final Class<?> serviceType, callbackType, listenerType, rowType, abstractType; // 保存接口和真实载荷模型类型。
        final Method app, peek, runtimeService, recentService, query, add, remove, onResult; // 只保留正常运行态与只读会话入口。
        final Class<?> kernelType; // 指定 getRuntimeService 使用的业务接口，不读取其他服务。
        final Set<Method> events = new HashSet<>(); // 完整校验已核实的五个会话通知签名。
        final Field contactId, id, chatType, peer, remark, peerName, abstracts, msgTime, unread, top, muted, hidden, partType, content, custom; // 只读显示和导航必须的公开字段。

        Abi(ClassLoader loader) throws ReflectiveOperationException { // 不调用查询，只验证精确成员及其访问属性。
            String kernel = "com.tencent.qqnt.kernel.nativeinterface."; // 本版会话模型和回调来自实际 kernel 包。
            Class<?> mobile = load(loader, "mqq.app.MobileQQ"); // 使用与 TimChatAccount 相同的正常应用入口。
            Class<?> runtime = load(loader, "mqq.app.AppRuntime"); // 只窥探已有运行时，不创建或等待登录态。
            kernelType = load(loader, "com.tencent.qqnt.kernel.api.IKernelService"); // 静态证据中 getRecentContactService 的真实归属接口。
            serviceType = load(loader, "com.tencent.qqnt.kernel.api.x"); // 不将 DirectSession 或消息监听误作会话服务。
            callbackType = load(loader, kernel + "IKernelRecentGetContactCallback"); // 完整资料查询的一次性回调。
            listenerType = load(loader, kernel + "IKernelRecentContactListener"); // 会话更新监听不是 IKernelMsgListener。
            rowType = load(loader, kernel + "RecentContactInfo"); // 严格解析业务回执的真实条目。
            abstractType = load(loader, "com.tencent.qqnt.kernelpublic.nativeinterface.MsgAbstractElement"); // 字段泛型由实际 Smali 确认，不能误用 MsgAbstractElementData。
            if (!serviceType.isInterface() || !callbackType.isInterface() || !listenerType.isInterface()) throw unavailable(); // 非接口模型不能用动态代理冒充。
            app = method(mobile, "getMobileQQ", mobile, true); // 公开静态单例，不获取其他进程。
            peek = method(mobile, "peekAppRuntime", runtime, false); // 仅取得已存在的运行态。
            runtimeService = method(runtime, "getRuntimeService", load(loader, "mqq.app.api.IRuntimeService"), false, Class.class, String.class); // 精确校验业务服务取得签名。
            recentService = method(kernelType, "getRecentContactService", serviceType, false); // 只取会话服务，不解析写消息入口。
            query = method(serviceType, "getRecentContactInfos", void.class, false, callbackType); // 不采用数量含义未明的快照参数或空缓存代替完整查询。
            add = method(serviceType, "h", void.class, false, listenerType); // 实现伪代码已确认是 addListener。
            remove = method(serviceType, "J", void.class, false, listenerType); // 实现伪代码已确认是 removeListener。
            onResult = method(callbackType, "onResult", void.class, false, int.class, String.class, ArrayList.class); // 核对结果码、错误文本和完整条目集合的位置。
            events.add(method(listenerType, "onDeletedContactsNotify", void.class, false, ArrayList.class)); // 删除事件触发完整重读，不猜删除载荷类型。
            events.add(method(listenerType, "onMsgUnreadCountUpdate", void.class, false, java.util.HashMap.class)); // 未读变化触发完整重读，保留与摘要一致的快照。
            events.add(method(listenerType, "onRecentContactListChanged", void.class, false, ArrayList.class, ArrayList.class, load(loader, kernel + "RecentContactExtra"))); // 旧版列表变化仍纳入重读。
            events.add(method(listenerType, "onRecentContactListChangedVer2", void.class, false, ArrayList.class, int.class)); // 新版列表变化同样触发真实查询。
            events.add(method(listenerType, "onRecentContactNotification", void.class, false, ArrayList.class, load(loader, kernel + "NotificationCommonInfo"), int.class)); // 补充通知也不被静默忽略。
            if (listenerType.getMethods().length != events.size() || callbackType.getMethods().length != 1) throw unavailable(); // 版本增加未知合同就拒绝，不提供空实现。
            contactId = field(rowType, "contactId", long.class); // 保存宿主会话稳定标识。
            id = field(rowType, "id", String.class); // 保留原始业务条目标识，不拼接猜测。
            chatType = field(rowType, "chatType", int.class); // 真实 NT 类型决定是否允许普通聊天导航。
            peer = field(rowType, "peerUid", String.class); // 使用真实对端标识，不把私聊数字 UIN 当 UID。
            remark = field(rowType, "remark", String.class); // 备注仅用于显示标题。
            peerName = field(rowType, "peerName", String.class); // 无备注时采用真实名称。
            abstracts = field(rowType, "abstractContent", ArrayList.class); // 摘要来自会话业务模型，不另读消息库。
            msgTime = field(rowType, "msgTime", long.class); // 原样交付时间字段，不猜测单位。
            unread = field(rowType, "unreadCnt", long.class); // 原样保留未读计数，不用固定徽标。
            top = field(rowType, "topFlag", byte.class); // 原样保留置顶标记。
            muted = field(rowType, "isMsgDisturb", boolean.class); // 原样交付免打扰字段。
            hidden = field(rowType, "hiddenFlag", int.class); // 保留可见性属性，供主线明确处理而不静默丢行。
            partType = field(abstractType, "elementType", int.class); // 保存每个摘要片段的真实类型。
            content = field(abstractType, "content", String.class); // 普通可读摘要内容来自已核实字段。
            custom = field(abstractType, "customContent", String.class); // 自定义文本单独保留，不猜它与 content 的富媒体优先级。
        }

        Object service() throws ReflectiveOperationException { // 按 PlatformRecentContactsDataSource.p 的真实业务路径取服务。
            Object application = app.invoke(null); // 读取当前进程已有应用单例。
            if (application == null) throw unavailable(); // 未初始化时不能继续查询。
            Object runtime = peek.invoke(application); // 不调用可能等待或创建的运行时工厂。
            if (runtime == null) throw unavailable(); // 缺少当前运行态必须失败。
            Object kernel = runtimeService.invoke(runtime, kernelType, ""); // 参数空串来自本版正常会话数据源的实际调用。
            if (!kernelType.isInstance(kernel)) throw unavailable(); // 不接受空服务或错误加载器实例。
            Object service = recentService.invoke(kernel); // 取得会话业务接口，不依赖原生页面。
            if (!serviceType.isInstance(service)) throw unavailable(); // 校验实例后才允许注册和读取。
            return service; // 保留此实例仅用于本次查询与成对注销。
        }

        List<ConversationState.Row> rows(ArrayList<?> input) throws ReflectiveOperationException { // 在回调返回前复制全部行和摘要字段。
            ArrayList<ConversationState.Row> result = new ArrayList<>(); // 不预填模拟行，不静默截断列表。
            for (Object value : new ArrayList<>(input)) { // 先隔离宿主列表容器，再读取每个真实模型。
                if (!rowType.isInstance(value)) throw unavailable(); // 任一未知模型导致本轮失败，而不是漏掉该会话。
                int type = chatType.getInt(value); // 保留所有 NT 类型，包括不支持导航的条目。
                String target = text(peer.get(value)); // 不裁切或规范化用于导航的对端身份。
                String title = text(remark.get(value)); // 优先展示真实备注，不参与目标判定。
                if (title.isEmpty()) title = text(peerName.get(value)); // 无备注时展示真实会话名称。
                if (title.isEmpty()) title = "未命名会话"; // 缺少标题使用明确说明，不伪造名称。
                ArrayList<ConversationState.AbstractPart> parts = new ArrayList<>(); // 保留每个摘要类型和原始文本。
                StringBuilder preview = new StringBuilder(); // 可读预览仅拼接宿主提供的 content。
                Object rawParts = abstracts.get(value); // 摘要可以缺省，但不能是其他类型。
                if (rawParts != null && !(rawParts instanceof ArrayList<?>)) throw unavailable(); // 载荷类型变化必须明确失败。
                if (rawParts instanceof ArrayList<?> list) for (Object part : new ArrayList<>(list)) { // 复制容器并逐个解析真实摘要元素。
                    if (!abstractType.isInstance(part)) throw unavailable(); // 未知摘要模型不能被静默跳过。
                    int kind = partType.getInt(part); // 保留元素类型，后续可独立扩展呈现。
                    String body = text(content.get(part)); // 读取真实可读内容，不通过 toString 泄露模型。
                    parts.add(new ConversationState.AbstractPart(kind, body, text(custom.get(part)))); // 自定义内容单独保留，不覆盖真实普通内容。
                    preview.append(body.isEmpty() ? "[未呈现的摘要类型 " + kind + "]" : body); // 无文本的元素明确标注，不装作已完整还原富媒体。
                }
                boolean navigable = (type == 1 && target.matches("u_[a-zA-Z0-9_-]+")) || (type == 2 && target.matches("[1-9][0-9]*")); // 与现有 TimChatSession 的普通私聊和群聊标识合同一致，不进行 UIN 转 UID。
                String reason = navigable ? "" : "该会话类型或目标标识尚未接通导航。"; // 未支持类型仍保留为可见行并明确禁止打开。
                result.add(new ConversationState.Row(contactId.getLong(value), text(id.get(value)), type, target, title, preview.toString(), parts, msgTime.getLong(value), unread.getLong(value), top.getByte(value), muted.getBoolean(value), hidden.getInt(value), navigable, reason)); // 完整保留真实行顺序及字段，不自行猜测排序或时间单位。
            }
            return result; // 状态构造时再复制并冻结最外层集合。
        }

        private static String text(Object value) { return value == null ? "" : (String) value; } // 只将缺省显示文本转为空串，不猜其他数据类型。
        private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException { return Class.forName(name, false, loader); } // 禁止初始化无关类或搜索替代实现。
        private static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException { // 只读已核实的公开实例字段。
            Field field = owner.getDeclaredField(name); // 不沿未知继承链寻找形似字段。
            if (field.getType() != type || !Modifier.isPublic(field.getModifiers()) || Modifier.isStatic(field.getModifiers())) throw unavailable(); // 类型或属性变化就停止，不强行开放访问。
            return field; // 字段句柄仅用于本轮模型快照。
        }
        private static Method method(Class<?> owner, String name, Class<?> returns, boolean isStatic, Class<?>... args) throws ReflectiveOperationException { // 精确校验正常业务 ABI，不猜重载。
            Method method = owner.getDeclaredMethod(name, args); // 参数列表必须与样本一致。
            if (method.getReturnType() != returns || !Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers()) != isStatic) throw unavailable(); // 返回类型与公开属性必须同时成立。
            return method; // 不调用 setAccessible，也不改变任何宿主字段。
        }
    }
}
