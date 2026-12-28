package io.github.lqaqlaaa.tot; // 让只读历史桥与页面、状态及控制器使用同一份包内契约。

import java.lang.reflect.Constructor; // 按归档中的完整参数顺序构造正常漫游请求。
import java.lang.reflect.Field; // 检查宿主用于转换会话的公开单例字段。
import java.lang.reflect.Method; // 保存精确匹配的宿主方法，不依赖猜测或枚举其他接口。
import java.lang.reflect.Modifier; // 区分公开静态方法、公开实例方法和不可调用成员。
import java.lang.reflect.Proxy; // 在宿主类加载器中实现首屏历史结果回调。
import java.util.ArrayList; // 检查回调的真实集合类型，并为本页创建独立列表。
import java.util.Collections; // 冻结独立列表，不让后续逻辑改动已校验的批次。
import java.util.Comparator; // 仅按已核实的纪元秒排序，相同秒保留收到的顺序。
import java.util.HashSet; // 校验消息 ID 在本批次内唯一，不静默丢弃重复项。
import java.util.List; // 使用控制器定义的历史回执数据形状。
import java.util.Set; // 在当前批次保留已使用的稳定键，完成后立即释放。
import java.util.concurrent.atomic.AtomicBoolean; // 在线程之间协调一次回执和身份失效标记。
import java.util.function.Consumer; // 把历史结果交给控制器，不直接触碰页面或控件。
import java.util.function.Supplier; // 只通过主线提供的运行时快照核对当前身份。

final class TimChatHistory implements ChatController.Source { // 一个实例只服务创建时绑定的普通私聊或群聊。
    static final boolean WRITABLE = false; // 页面接线须传此值；有能力读取历史不代表有能力发送。
    private static final int C2C = 1, GROUP = 2; // 仅使用已核实的 NT 普通私聊、群聊类型，不接受旧版类型编号。
    private static final int PAGE_COUNT = 15; // 使用原生首屏仓库未重定向时的页大小。
    private static final int TEXT_ELEMENT = 1; // MsgUtil 的原生纯文字构造写入此元素类型。
    private static final long LAST_SECOND = 253_402_300_799L; // 与 ChatState 的日期边界一致，不把异常单位带入时间线。
    private static final long READ_WINDOW_NANOS = 8_000_000_000L; // 与控制器现有 8 秒等待上限对齐，在数据源也拦住超时回执。

    private final Abi abi; // 缓存这一版本校验过的反射签名，不逐条搜索方法。
    private final Object session; // 保留本次绑定的 AIOSession，以便核对会话未在原对象上变化。
    private final Object contact; // 保留 AIOUtil 从当前会话转换出的 Contact，不自行拼接目标。
    private final int chatType; // 保存绑定时的 NT 会话类型，用于请求和记录的归属校验。
    private final String peerUid; // 只在实例内保存原样会话标识，不写日志或构造公开键。
    private final Supplier<String> currentUid; // 主线须从当前运行时提供线程安全的 UID；无有效会话时返回空值。
    private final String boundUid; // 只在内存中保存创建时的 UID，用于门控和判断消息方向。
    private final AtomicBoolean identityLost = new AtomicBoolean(); // 任一账号或会话校验观察到失效后，不允许本实例重新取得旧许可。
    private final Object readLock = new Object(); // 串行化请求替换、回执认领与最终交付，不持锁调用宿主查询。
    private ReadAttempt active; // 只在读锁内访问；旧代理不能再取得消费者或读取回执数据。

    private TimChatHistory(Abi abi, Object session, Object contact, int chatType, String peerUid, Supplier<String> currentUid, String boundUid) { // 保存已经验证的单会话绑定，不在构造函数请求数据。
        this.abi = abi; // 复用已校验的公开反射成员。
        this.session = session; // 只重新核对这个宿主会话，不从全局寻找替代目标。
        this.contact = contact; // 使用宿主按当前 AIO 构造的对象。
        this.chatType = chatType; // 固定本页的会话类型。
        this.peerUid = peerUid; // 固定本页的原始会话标识。
        this.currentUid = currentUid; // 允许读取前后重新验证运行时身份。
        this.boundUid = boundUid; // 所有回执都以建立连接时的同一身份为准。
    }

    static TimChatHistory create(ClassLoader loader, Object aioSession, Supplier<String> currentUid) throws ReflectiveOperationException { // 在宿主类加载器中验证签名和会话；此方法不查询任何历史。
        if (loader == null || aioSession == null || currentUid == null) throw unavailable(); // 缺少可信输入时不上线这个历史数据源。
        try { // 反射和运行时失败统一交付不含宿主异常原文的错误。
            String owner = currentUid.get(); // 只取主线确认过的运行时 UID，不从会话对端或消息推断账号。
            if (!present(owner)) throw unavailable(); // 缺失或全空白的 UID 不能用于核验收发方向。
            Abi abi = new Abi(loader); // 逐一确认参数、返回类型、成员可见性和静态属性。
            if (!abi.sessionType.isInstance(aioSession) || !owner.equals(currentUid.get())) throw unavailable(); // 拒绝其他加载器的会话或已变化的身份。
            Object contact = abi.toContact(aioSession); // 沿用 AIOUtil 的转换，不改动宿主对象。
            if (!abi.contactType.isInstance(contact)) throw unavailable(); // 缺少正确类型的 Contact 时禁止请求历史。
            int type = (int) abi.contactChatType.invoke(contact); // 读取 Contact 的实际 NT 类型。
            String peer = (String) abi.contactPeer.invoke(contact); // 读取由宿主生成且未规范化的目标标识。
            String guild = (String) abi.contactGuild.invoke(contact); // 普通私聊和群聊不应携带频道域。
            if ((type != C2C && type != GROUP) || !present(peer) || !noGuild(guild)) throw unavailable(); // 非当前支持范围或会话标识无效时拒绝建立桥接。
            abi.service(); // 只确认 QRoute 能解析为预期的服务，不在创建时调用历史查询。
            TimChatHistory source = new TimChatHistory(abi, aioSession, contact, type, peer, currentUid, owner); // 建立固定绑定，后续不随其他页面改变目标。
            if (!source.sameBinding()) throw unavailable(); // 建立连接期间发生账号或会话变化时使本实例不可用。
            return source; // 仅在校验完成时返回可交给只读页面的数据源。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不将宿主错误、参数原文或堆栈带到主线。
            throw unavailable(); // 保留对外约定的异常类别，并用固定原因说明未能建立桥接。
        }
    }

    @Override // 旧调用方没有通道表明结果未完整。
    public void read(Consumer<List<ChatState.Message>> callback) { // 沿用同一读取流程，但仅交付明确完整的列表。
        if (callback == null) return; // 没有结果消费者时不访问宿主。
        readHistory(result -> callback.accept(result == null || result.incomplete() ? null : result.rows())); // 部分成功对旧契约仍是失败，完整的空列表保留。
    }

    @Override // 兼容旧调用方；没有共享截止时刻时只交付原本可核实的本地结果。
    public void readHistory(Consumer<ChatController.History> callback) { // 旧契约不能提供控制器已经消耗的时间预算。
        readHistory(callback, 0L); // 零仅表示未提供共享截止时刻，不会作为宿主参数或延长等待。
    }

    public void readHistory(Consumer<ChatController.History> callback, long deadlineNanos) { // 主线传入控制器原始 System.nanoTime 截止值，避免 ABI 解析时间被重新计时。
        if (callback == null) return; // 忽略没有接收方的调用，不取消正在正常进行的读取。
        ReadAttempt attempt; // 当前尝试与之后可能重复发起的读取具有不同的对象标识。
        synchronized (readLock) { // 更换请求和清理旧消费者需要一起完成。
            if (active != null) retireLocked(active); // 旧回执即使仍被宿主持有，也不能再解码或交付。
            attempt = new ReadAttempt(callback); // 从接受本次读取开始计算单调时间预算。
            attempt.deadlineNanos = deadlineNanos; // 保存主线原始截止时刻，零表示旧契约尚未协调而不启动漫游。
            active = attempt; // 先登记身份，再调用可能同步返回的宿主 API。
        }
        try { // 服务不可用或请求失败时只交付控制器规定的失败。
            if (!isCurrent(attempt) || !sameBinding()) throw unavailable(); // 不为旧轮次、失效账号或变化后的会话取数据。
            Object service = abi.service(); // 每次从 QRoute 取得宿主业务服务，不跨运行时缓存服务实例。
            Object listener = Proxy.newProxyInstance(abi.callbackType.getClassLoader(), new Class<?>[] {abi.callbackType}, (proxy, method, args) -> { // 只实现已校验的首屏回调，不注册全局监听。
                if (abi.onResult.equals(method)) { // 只接收首屏回调完全相同的签名。
                    receive(attempt, args); // 认领回执与核验身份都先于解析消息。
                    return null; // 宿主的 onResult 没有返回值。
                }
                if (method.getDeclaringClass() != Object.class) return null; // 不为未知宿主方法实现数据访问或其他行为。
                return switch (method.getName()) { // 代理的对象方法不得显示或格式化请求字段。
                    case "equals" -> args != null && args.length == 1 && proxy == args[0]; // 代理只使用对象身份进行相等比较。
                    case "hashCode" -> System.identityHashCode(proxy); // 不把账号、会话或消息参与对象散列。
                    case "toString" -> "TimChatHistory.Callback"; // 只返回固定名称，不带任何回执内容。
                    default -> null; // 其他不受支持的对象方法不执行操作。
                }; // 结束与业务数据无关的对象方法处理。
            }); // 代理在宿主尚未回调时也不能保活已被替换的消费者。
            if (!sameBinding() || !isCurrent(attempt)) throw unavailable(); // 在真正调用前再次核对目标、账号及轮次。
            abi.query.invoke(service, contact, PAGE_COUNT, listener); // 只调用正常的首屏消息历史业务入口。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不传递宿主异常原文，也不在失败后补发请求。
            if (claimFirst(attempt)) finish(attempt, null); // 宿主同步回调若已经认领，不能被调用后的异常覆盖。
        }
    }

    @Override // 此阶段没有经授权并验收的发送能力。
    public void send(String exactText, Consumer<ChatController.Delivery> callback) { // 不检查、保存或处理输入正文，不触及宿主。
        deliver(callback, ChatController.Delivery.REJECTED); // 无论请求内容和当前状态如何，发送始终明确拒绝。
    }

    private Long roamAppId; // 仅由显式工厂在发布数据源前写入已经核实的导航 appid，缺值不能猜零。

    static TimChatHistory create(ClassLoader loader, Object aioSession, Supplier<String> currentUid, long appid) throws ReflectiveOperationException { // 主线必须从真实导航提供 appid，不从账号或普通会话类型推导。
        TimChatHistory source = create(loader, aioSession, currentUid); // 先沿用原有 ABI、会话和账号校验。
        source.roamAppId = appid; // 在工厂返回前固定这份导航参数，读取过程中不再变更。
        return source; // 只有同时使用共享截止时刻读取时才会启动漫游。
    }

    private static final class Deadlines { // 只提供一次性截止任务，不轮询宿主和消息。
        static final java.util.concurrent.ScheduledThreadPoolExecutor TIMER = timer(); // 按需初始化一个模块专用的守护调度线程。

        private static java.util.concurrent.ScheduledThreadPoolExecutor timer() { // 创建可清理已取消任务的有界线程数调度器。
            java.util.concurrent.ScheduledThreadPoolExecutor timer = new java.util.concurrent.ScheduledThreadPoolExecutor(1, task -> { // 所有请求共享一个调度线程，各轮独立取消自己的任务。
                Thread thread = new Thread(task, "TOT-HistoryDeadline"); // 线程名称不携带账号、会话或消息标识。
                thread.setDaemon(true); // 不因仅等待截止任务而保活进程。
                return thread; // 交给标准调度器管理这一个线程。
            }); // 此处尚未提交任务，不读取任何宿主数据。
            timer.setRemoveOnCancelPolicy(true); // 新请求或正常回执取消后立即移除任务，释放其引用。
            return timer; // 不提供循环调度或自动重试入口。
        }
    }

    private void receive(ReadAttempt attempt, Object[] args) { // 首批先独立验证；只有不完整且参数齐备时才续取一次。
        if (!claimFirst(attempt)) return; // 重复、旧轮次与超时回执不读取消息内容。
        ChatController.History result = null; // 无法核验的首批仍是失败，不能伪装成空历史。
        try { // 原有首批成功码、集合及继续标志均保持验证。
            if (sameBinding() && isCurrent(attempt) && args != null && args.length == 4 // 两批均以同一账号、绑定和请求为前提。
                    && Integer.valueOf(0).equals(args[0]) && args[3] instanceof Boolean incomplete // 不读取错误文本，不推测缺失标志。
                    && args[2] instanceof ArrayList<?> records) { // 仅接收确切的原生记录列表。
                result = new ChatController.History(decode(attempt, records), incomplete); // 先完成整批解码，不保留宿主可变列表。
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 首批损坏时不启动后续查询。
            result = null; // 不向上游泄露宿主异常和消息字段。
        }
        if (result == null || !result.incomplete() || roamAppId == null || attempt.deadlineNanos == 0L) { // 缺少主线导航参数或共享截止值时沿用真实本地回执。
            finish(attempt, result); // 不把尚未接线的旧调用方算成漫游已启用。
            return; // 本轮不会再自动寻找其他会话或参数。
        }
        synchronized (readLock) { // 保存本地快照与新请求互斥，随后优先安装截止任务。
            if (!isCurrentLocked(attempt)) return; // 已过期的本地快照不能重新激活请求。
            attempt.local = result; // 只在当前尝试内保留已核实首批，退役时释放。
        }
        try { // ABI 不匹配、调度失败及宿主调用异常都应保留本地。
            synchronized (readLock) { // 先安装单次兜底，避免后续反射耗时吞掉本地交付机会。
                if (!isCurrentLocked(attempt)) return; // 本地快照保存后重发或超时则停止。
                long now = System.nanoTime(); // 用同一时刻计算上下层两个剩余预算。
                long remaining = Math.min(READ_WINDOW_NANOS - (now - attempt.started), attempt.deadlineNanos - now) - 250_000_000L; // 按更早的截止值预留 250 毫秒，不延长任一预算。
                attempt.fallback = Deadlines.TIMER.schedule(() -> finishLocal(attempt), Math.max(0L, remaining), java.util.concurrent.TimeUnit.NANOSECONDS); // 截止前仅执行一次本地兜底，不重复查询。
            }
            if (!isCurrent(attempt)) return; // 零延时兜底可能已终结本轮，此时不再解析宿主类型。
            RoamAbi roam = new RoamAbi(abi.callbackType.getClassLoader()); // 按归档逐项核验正常漫游接口，失败不猜替代重载。
            Object listener = Proxy.newProxyInstance(roam.callback.getClassLoader(), new Class<?>[] {roam.callback}, (proxy, method, values) -> { // 不注册全局监听，只接收本轮请求结果。
                if (roam.onResult.equals(method)) { // 仅处理精确匹配的四参数回调。
                    receiveRoam(attempt, roam, values); // 状态、归属与合并均在本轮闸门之后检查。
                    return null; // 原生回调无返回值。
                }
                if (method.getDeclaringClass() != Object.class) return null; // 不实现其他宿主行为。
                return switch (method.getName()) { // 对象方法不格式化账号或消息。
                    case "equals" -> values != null && values.length == 1 && proxy == values[0]; // 仅比较代理身份。
                    case "hashCode" -> System.identityHashCode(proxy); // 使用对象身份散列。
                    case "toString" -> "TimChatHistory.RoamCallback"; // 返回固定无隐私名称。
                    default -> null; // 未知对象方法无副作用。
                }; // 结束代理对象方法。
            }); // 宿主即使保留此代理，也不能取回已退役的本地列表。
            if (!sameBinding() || !isCurrent(attempt)) return; // 真正取服务及请求前复核账号、Contact 和轮次。
            Object service = roam.service(); // 与归档原生调用相同，从 f.e() 取得当前内核消息服务。
            Object request = roam.request.newInstance(contact, 0L, 0L, PAGE_COUNT, true, false, roamAppId.longValue()); // 参数按构造赋值证据依次为目标、消息锚点、时间锚点、数量、方向、自身包含和导航 appid。
            if (!sameBinding() || !isCurrent(attempt)) return; // 构造请求期间切号或新请求也不能进入宿主。
            roam.query.invoke(service, request, listener); // 每个首批处理权只允许到达这里一次，不翻页、不重试。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 所有续取失败都回收本地快照而非清空。
            finishLocal(attempt); // 同步回调若已完成，此调用会被 active 身份拦截。
        }
    }

    private void receiveRoam(ReadAttempt attempt, RoamAbi roam, Object[] args) { // 过程状态继续等待，只有明确终态才领取解码权。
        if (!isCurrent(attempt) || !sameBinding()) return; // 读取状态前仍核验当前请求、账号和会话绑定。
        TimHistoryMerge.RoamSignal signal = args != null && args.length == 4 // 只分类完整的原生四参数回执。
                ? roam.statuses.classify(args[0] instanceof Integer code ? code : null, args[2]) : TimHistoryMerge.RoamSignal.WAIT; // 损坏或未知状态等待原兜底，不猜成终态。
        synchronized (readLock) { // 状态分类之后再与重发、截止和重复终态排序。
            if (!isCurrentLocked(attempt) || attempt.local == null || !attempt.roamGate.claimRemote(signal)) return; // WAIT 不修改闸门，后续同请求 KDONE 仍可进入。
        }
        ChatController.History result = localOf(attempt); // 明确失败和末态错误默认保留本地。
        try { // 完成记录仍复用原来的绑定、账号、消息和合并校验。
            if (signal == TimHistoryMerge.RoamSignal.DONE && sameBinding() && isCurrent(attempt) && result != null // 只有 KDONE 终态可以消费消息列表。
                    && args[3] instanceof ArrayList<?> records && !records.isEmpty()) { // 完成但空列表仍保留本地部分结果。
                List<ChatState.Message> remote = decode(attempt, records); // 过程状态绝不会到达此处读取或解码消息。
                result = TimHistoryMerge.firstPage(result, remote); // 单页成功保留本地独有项和不完整标志。
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 终态消息损坏或合并冲突保留本地。
            result = localOf(attempt); // 若截止兜底已赢，当前尝试已无可交付快照。
        }
        finish(attempt, result); // 与兜底共用唯一最终交付权，不重发宿主请求。
    }

    private ChatController.History localOf(ReadAttempt attempt) { // 不让旧代理持有可重新发布的历史快照。
        synchronized (readLock) { // 与替换请求和最终释放采用同一锁。
            return isCurrentLocked(attempt) ? attempt.local : null; // 只允许仍在窗口内的当前尝试取本地数据。
        }
    }

    private void finishLocal(ReadAttempt attempt) { // 截止任务和异常分支共用本地兜底入口。
        finish(attempt, localOf(attempt)); // 最终仍经绑定、账号、截止与消费者单次交付检查。
    }

    private static final class RoamAbi { // 归档 class9 调用、class17 构造及回调的精确运行时验证。
        final Class<?> callback, serviceType; // 限定回调接口及内核消息服务类型。
        final Constructor<?> request; // 只绑定 Contact、JJIZZJ 的公开构造器。
        final Method source, query, onResult; // 服务工厂、唯一查询和四参数回调。
        final TimHistoryMerge.RoamStatuses statuses; // 保存四个已核实的状态实例，过程状态不能占用最终权。

        RoamAbi(ClassLoader loader) throws ReflectiveOperationException { // 不在无法验证的版本放宽反射权限。
            String kernel = "com.tencent.qqnt.kernel.nativeinterface."; // 与已证实记录和回调使用同一宿主命名空间。
            Class<?> record = Abi.load(loader, kernel + "GetMsgsAndStatusRecord"); // 绑定真实漫游请求模型。
            Class<?> status = Abi.load(loader, kernel + "GetMsgsStatusEnum"); // 按精确枚举类型核验状态参数。
            callback = Abi.load(loader, kernel + "IGetMsgWithStatusCallback"); // 回调名为单数 Msg，不猜其他拼法。
            serviceType = Abi.load(loader, "com.tencent.qqnt.kernel.api.u"); // 原生调用实际使用的公开接口。
            Class<?> factory = Abi.load(loader, "com.tencent.qqnt.msg.f"); // class1 中公开静态 e() 提供当前内核服务。
            if (!callback.isInterface() || !Modifier.isPublic(callback.getModifiers()) || !serviceType.isInterface() || !status.isEnum() || !Modifier.isPublic(record.getModifiers())) throw unavailable(); // 类型、公开性和枚举属性必须同时匹配。
            request = record.getDeclaredConstructor(Abi.load(loader, "com.tencent.qqnt.kernelpublic.nativeinterface.Contact"), long.class, long.class, int.class, boolean.class, boolean.class, long.class); // 按构造器字段赋值证据固定七个实参顺序。
            if (!Modifier.isPublic(request.getModifiers())) throw unavailable(); // 不使用私有构造器或 setAccessible。
            source = Abi.method(factory, "e", serviceType, true); // 只接受公开静态零参数 e(): u。
            query = Abi.method(serviceType, "getMsgsWithStatus", void.class, false, record, callback); // 只绑定一次正常历史读取。
            onResult = Abi.method(callback, "onResult", void.class, false, int.class, String.class, status, ArrayList.class); // 精确核对状态和列表的位置。
            statuses = new TimHistoryMerge.RoamStatuses(enumValue(status, "KDONE"), enumValue(status, "KMSGSGETTING"), // 精确加载完成和获取过程枚举常量，不使用 ordinal。
                    enumValue(status, "KGETDONEBUTIMPORTING"), enumValue(status, "KGETDONEBUTOTHERERROR")); // 精确加载导入过程和末态错误，四项均成功才允许查询。
        }

        private static Object enumValue(Class<?> status, String name) throws ReflectiveOperationException { // 四个已知常量采用同一套严格 ABI 验证。
            Field field = status.getDeclaredField(name); // 仅绑定归档证实的完整常量名。
            int flags = field.getModifiers(); // 逐项检查类型、可见性、静态和最终属性。
            if (field.getType() != status || !Modifier.isPublic(flags) || !Modifier.isStatic(flags) || !Modifier.isFinal(flags) || !field.isEnumConstant()) throw unavailable(); // 拒绝同名普通字段或其他加载器类型。
            Object value = field.get(null); // 取得当前宿主加载器的真实枚举实例。
            if (!status.isInstance(value)) throw unavailable(); // 缺少任何一项时不能猜状态映射。
            return value; // 只供生产分类器按身份比较。
        }

        Object service() throws ReflectiveOperationException { // 每次续取重新获取服务，不跨账号缓存。
            Object value = source.invoke(null); // 沿归档 f.e() 的正常服务路径。
            if (!serviceType.isInstance(value)) throw unavailable(); // 服务未就绪时保留本地，不走替代账号或服务。
            return value; // 交给已核验的方法句柄调用。
        }
    }

    private boolean isCurrent(ReadAttempt attempt) { // 用同一把锁在宿主回执和上层调用之间核对尝试。
        synchronized (readLock) { // 与重新读取、认领和最终交付使用同一顺序。
            return isCurrentLocked(attempt); // 超时判断使用单调时钟，不受设备时间校准影响。
        }
    }

    private boolean isCurrentLocked(ReadAttempt attempt) { // 仅在持有读锁时检查或退役当前尝试。
        if (active != attempt) return false; // 已被替换或完成的代理不可影响当前尝试。
        long now = System.nanoTime(); // 同一时刻同时比较源内窗口和上层原始截止值。
        if (now - attempt.started < READ_WINDOW_NANOS && (attempt.deadlineNanos == 0L || now - attempt.deadlineNanos < 0L)) return true; // 两个截止限制取更早者，不因续取重新计时。
        retireLocked(attempt); // 超时后释放消费者，不让晚回执产生任何历史结果。
        return false; // 未响应的错误提示由控制器自己的超时负责。
    }

    private boolean claimFirst(ReadAttempt attempt) { // 首屏回调与宿主抛错争用一次处理权。
        synchronized (readLock) { // 认领先与退役和新轮次排序。
            if (!isCurrentLocked(attempt) || attempt.firstClaimed) return false; // 不为同一请求再读一次回执。
            attempt.firstClaimed = true; // 先标记已认领，才允许读取宿主返回的列表。
            return true; // 解码不持锁，超时或新轮次仍可撤销交付许可。
        }
    }

    private void finish(ReadAttempt attempt, ChatController.History result) { // 最终只交付当前轮的一份可信值或失败。
        if (!isCurrent(attempt)) return; // 旧轮次不再核对宿主对象，也不会更新页面。
        if (result != null && !sameBinding()) result = null; // 解析期间账号或会话变化时撤掉整批结果。
        synchronized (readLock) { // 终结与消费者提交保持同一顺序，避免在新一轮开始后交付旧批次。
            if (!isCurrentLocked(attempt) || !attempt.roamGate.claimDelivery()) return; // 原身份和截止仍有效时，完成、失败或兜底仅能有一个交付赢家。
            Consumer<ChatController.History> callback = attempt.callback; // 只暂存当前轮消费者，旧代理随后无需保留它。
            retireLocked(attempt); // 先作废所有重复回执，再分发；消费者只向控制器队列提交结果。
            deliver(callback, identityLost.get() ? null : result); // 其他线程已观测失效时也不能分发历史。
        }
    }

    private void retireLocked(ReadAttempt attempt) { // 仅在持有读锁且尝试仍为 active 时清理。
        active = null; // 使正在解码或将来才到达的回执失去交付资格。
        attempt.roamGate.retire(); // 永久撤销旧轮的终态解码和交付许可，不能影响新轮独立闸门。
        if (attempt.fallback != null) attempt.fallback.cancel(false); // 正常完成、超时或新请求均移除本轮一次性截止任务。
        attempt.fallback = null; // 已取消的任务不再由尝试引用。
        attempt.local = null; // 宿主保留旧代理时也不会继续保活已解析的本地历史。
        attempt.callback = null; // 即便宿主暂时保留代理，也不从尝试保活消费者。
    }

    private boolean sameBinding() { // 核实当前已绑定的账号、宿主会话和查询对象，不寻找新的目标。
        if (!sameAccount()) return false; // 未经账号许可时不再检查会话或解码记录。
        try { // 会话转换失败与会话变化一样，都撤销这次绑定的许可。
            if (owns(contact, abi.contactChatType, abi.contactPeer, abi.contactGuild)) { // 先核对实际用于查询的原 Contact。
                Object live = abi.toContact(session); // 用 P2 已核实的转换重新读取原 AIOSession 的目标。
                if (abi.contactType.isInstance(live) && owns(live, abi.contactChatType, abi.contactPeer, abi.contactGuild)) return sameAccount(); // 同类型、同对端且非频道才允许，再复核账号。
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不暴露会话字段或宿主异常，不从其他入口补救。
        }
        identityLost.set(true); // 异常或不匹配都永久作废本页源，防止旧会话变回后复活。
        return false; // 只让控制器看到失败，不交付绑定不明的数据。
    }

    private static final class ReadAttempt { // 单轮只保留已校验本地快照，结束或撤销时立即清理。
        final long started = System.nanoTime(); // 保存本轮开始的单调时刻，用差值判断超时。
        long deadlineNanos; // 主线传入的同一单调时钟截止值，发布 active 前写入。
        ChatController.History local; // 仅在读锁内访问的本地部分结果，不能跨请求使用。
        java.util.concurrent.ScheduledFuture<?> fallback; // 本轮唯一的截止前兜底任务，无轮询或循环调度。
        final TimHistoryMerge.RoamGate roamGate = new TimHistoryMerge.RoamGate(); // 单轮共享终态解码与唯一交付闸门，过程回执不认领。
        Consumer<ChatController.History> callback; // 在读锁内访问，终结或替换时释放。
        boolean firstClaimed; // 在读锁内标记首屏处理权，防止宿主重复回调。

        ReadAttempt(Consumer<ChatController.History> callback) { // 每次读取使用独立对象作为票据。
            this.callback = callback; // 只在本轮仍有交付资格时保留接收方。
        }
    }

    private List<ChatState.Message> decode(ReadAttempt attempt, ArrayList<?> records) throws ReflectiveOperationException { // 校验首批记录，不修改或缓存宿主列表。
        ArrayList<ChatState.Message> result = new ArrayList<>(records.size()); // 每个真实记录最多产生一个自有数据项。
        Set<Long> keys = new HashSet<>(); // 稳定键只在本会话的当前批次内检查，不对外保存。
        for (Object record : records) { // 顺序遍历回传集合，并在读正文之前核验本条会话。
            if (!isCurrent(attempt) || !sameAccount()) throw unavailable(); // 账号失效、重发或超时即终止继续读记录。
            if (!abi.recordType.isInstance(record) || !owns(record, abi.recordChatType, abi.recordPeer, abi.recordGuild)) throw unavailable(); // 异形或串会话条目拒绝整批，不读其中的发件人和正文。
            long id = (long) abi.recordId.invoke(record); // 使用本会话真实 msgId，不从位置、昵称或时间生成键。
            long seconds = (long) abi.recordTime.invoke(record); // 原生时间组件将此值乘以一千，本页契约直接保存秒。
            String sender = (String) abi.recordSender.invoke(record); // 只使用与主线运行时 UID 同一命名空间的发送者标识。
            if (id == 0L || seconds <= 0L || seconds > LAST_SECOND || !present(sender) || !keys.add(id)) throw unavailable(); // 缺稳定键、可信日期、发送者或出现重键时，整批不能报完整成功。
            Object raw = abi.recordElements.invoke(record); // 取得这一条真实消息的元素列表，无需原版行或布局。
            if (!(raw instanceof ArrayList<?> elements)) throw unavailable(); // 缺少可核验的元素列表，不把读取失败伪装成不支持的真实消息。
            String body = plainText(elements); // 仅纯文字记录保留正文；混合或非文字记录仍保留原行。
            String name = senderName(record, sender); // 采用已证实的群成员名或真实昵称，不用 UID 作为显示名。
            ChatState.Kind kind = body == null ? ChatState.Kind.OTHER : ChatState.Kind.TEXT; // OTHER 只标识真实记录的未支持格式，不添加假消息。
            result.add(new ChatState.Message(Long.toString(id), sender, name, body == null ? "" : body, seconds, boundUid.equals(sender), kind)); // 方向只按完整 UID 精确比较，不从布局或发送状态猜测。
        }
        result.sort(Comparator.comparingLong(ChatState.Message::seconds)); // 自绘时间线要求从旧到新；稳定排序保留同秒的宿主回调顺序。
        return Collections.unmodifiableList(result); // 只有经确认的真实零条回执才交付空列表。
    }

    private String plainText(ArrayList<?> elements) throws ReflectiveOperationException { // 先验证全部元素类型，再判断页面是否支持本条格式。
        boolean textOnly = !elements.isEmpty(); // 零元素的真实记录是未支持格式，不伪造文字正文。
        for (Object element : elements) { // 检查整条消息，包括混合消息中较后的元素。
            if (!abi.elementType.isInstance(element)) throw unavailable(); // 空对象或异常类型不能静默过滤后冒充完整消息。
            if ((int) abi.elementKind.invoke(element) != TEXT_ELEMENT) textOnly = false; // 收到任何非文字元素时整行保留为 OTHER。
        }
        if (!textOnly) return null; // 不读取媒体或混合格式的载荷，也不展示其不完整文字片段。
        StringBuilder text = new StringBuilder(); // 按元素原序拼接现有文字，不创造分隔符或占位文案。
        for (Object element : elements) { // 已确定整条消息只含已知的文字元素。
            Object payload = abi.elementText.invoke(element); // 只读取被类型标识为文字的公开属性。
            if (!abi.textType.isInstance(payload)) throw unavailable(); // 文字标签与真实载荷不一致时拒绝批次。
            String content = (String) abi.textContent.invoke(payload); // 保留原文本中的空格、换行和其他字符。
            if (content == null) throw unavailable(); // 正文缺失与宿主明确返回空字符串不同，不猜测内容。
            text.append(content); // 无损拼接此元素的原始内容。
        }
        return text.toString(); // 空字符串仍是已证实的文字内容，由自绘页决定其显示提示。
    }

    private String senderName(Object record, String sender) throws ReflectiveOperationException { // 只选择真实名称字段，不推测宿主设置中的备注优先级。
        if (chatType == GROUP) { // 群聊先取原生群昵称组件所用的成员名称。
            String member = (String) abi.recordMemberName.invoke(record); // 从本条记录直接取群成员名称。
            if (present(member) && !sender.equals(member)) return member; // 显示有效群名片，不把原始 UID 当作缺省昵称。
        }
        String nick = (String) abi.recordNick.invoke(record); // 私聊或没有有效群成员名时才取记录本身的昵称字段。
        return present(nick) && !sender.equals(nick) ? nick : ""; // 保留缺名状态，不复用邻居或对端名称。
    }

    private boolean owns(Object value, Method type, Method peer, Method guild) throws ReflectiveOperationException { // Contact 和 MsgRecord 都必须属于已绑定的普通会话。
        return (int) type.invoke(value) == chatType && peerUid.equals(peer.invoke(value)) && noGuild((String) guild.invoke(value)); // 类型、原始对端标识和非频道域同时成立才通过。
    }

    private boolean sameAccount() { // 主线需保证运行时快照可在请求和宿主回调线程重读。
        if (identityLost.get()) return false; // 已观察到失效的旧数据源不能因重新登录而恢复。
        try { // 运行时 UID 无法取得也按失效处理，不读取其他身份接口作为后备。
            if (boundUid.equals(currentUid.get())) return !identityLost.get(); // 用原样精确比较，拒绝其他线程刚刚作废的身份。
        } catch (RuntimeException | LinkageError ignored) { // 运行时异常的原文不得进入回执或日志。
            identityLost.set(true); // 立即终止旧身份的后续取数。
            return false; // 交由控制器处理不可用状态。
        }
        identityLost.set(true); // 空值或与创建时不同的 UID 都永久作废此实例。
        return false; // 不接受任何跨账号回执。
    }

    private static boolean present(String value) { // 只识别空值和纯空白，不去掉有效字段的字符。
        if (value == null) return false; // 缺失字段不能成为名称、身份或会话标识。
        for (int i = 0; i < value.length(); i++) { // 包含全角空格的纯空白也视为缺失。
            char ch = value.charAt(i); // 检查原串字符，不生成裁切或大小写改写后的副本。
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch)) return true; // 任一非空白字符足以保留原值。
        }
        return false; // 空字符串和全空白字符串均不可用。
    }

    private static boolean noGuild(String value) { // 普通群和私聊只接受明确没有频道域的对象。
        return value == null || value.isEmpty(); // 允许未设置的两种表示，不把非空频道域裁切掉。
    }

    private static ReflectiveOperationException unavailable() { // 为各处失败生成同一条安全的诊断，不携带宿主异常。
        return new ReflectiveOperationException("TIM 历史接口、会话或回执不可核验"); // 不拼接账号、会话、正文或异常原文。
    }

    private static <T> void deliver(Consumer<T> callback, T result) { // 把真实结果、失败或拒绝交给控制器，不向宿主透出消费者异常。
        if (callback == null) return; // 没有接收方时不执行回调。
        try { // 控制器可能已经退出，接收方错误也不得传入宿主回调栈。
            callback.accept(result); // 只分发规定的数据形状，线程切换由调用方完成。
        } catch (RuntimeException | LinkageError ignored) { // 不传播或记录回调异常，不重试向同一接收方交付。
        }
    }

    private static final class Abi { // 将此 APK 已证实的类名和公开签名集中到同一版本边界。
        final Class<?> sessionType, contactType, serviceType, callbackType; // 保存会话、公开 Contact、路由接口和首屏回调的宿主类型。
        final Class<?> recordType, elementType, textType; // 按宿主类型校验记录、元素及文字对象，不接受任意同名成员。
        final Field utilSingleton; // 只允许读取已知的 AIOUtil 公开静态单例。
        final Method contactOf, route, query, onResult; // 缓存转换、取服务、取首屏和处理回执的方法。
        final Method contactChatType, contactPeer, contactGuild; // 缓存请求目标所需的三个公开属性。
        final Method recordChatType, recordPeer, recordGuild, recordId, recordTime, recordSender; // 缓存归属、稳定键、时间及方向需要的公开属性。
        final Method recordMemberName, recordNick, recordElements, elementKind, elementText, textContent; // 缓存实际用于自绘昵称及正文的公开属性。

        Abi(ClassLoader loader) throws ReflectiveOperationException { // 用调用者提供的加载器绑定每个精确版本类型。
            String kernel = "com.tencent.qqnt.kernel.nativeinterface."; // 数据和首屏回调共用这个实际包名。
            sessionType = load(loader, "com.tencent.aio.data.AIOSession"); // 只接受原生 AIO 会话对象。
            contactType = load(loader, "com.tencent.qqnt.kernelpublic.nativeinterface.Contact"); // 联系人类型来自 kernelpublic，而非 kernel。
            serviceType = load(loader, "com.tencent.qqnt.msg.api.IMsgService"); // 仅解析宿主公开的消息业务路由接口。
            callbackType = load(loader, kernel + "IGetAioFirstViewLatestMsgCallback"); // 绑定带完整性标志的首屏回调接口。
            if (!serviceType.isInterface() || !callbackType.isInterface() || !Modifier.isPublic(callbackType.getModifiers())) throw unavailable(); // 类型不符时不创建代理、不请求历史。
            recordType = load(loader, kernel + "MsgRecord"); // 供每个回传记录做类型和类加载器核验。
            elementType = load(loader, kernel + "MsgElement"); // 供各条记录的元素做真实类型核验。
            textType = load(loader, kernel + "TextElement"); // 仅接受原生文字模型作为可读载荷。
            Class<?> utilType = load(loader, "com.tencent.mobileqq.aio.utils.AIOUtil"); // 复用 AIO 正常查询使用的会话转换类。
            utilSingleton = utilType.getDeclaredField("b"); // 原生代码从此字段取 AIOUtil 单例。
            int flags = utilSingleton.getModifiers(); // 检查字段访问属性，不尝试放宽反射权限。
            if (utilSingleton.getType() != utilType || !Modifier.isPublic(flags) || !Modifier.isStatic(flags) || !Modifier.isFinal(flags)) throw unavailable(); // 仅匹配已核实的公开静态最终单例字段。
            contactOf = method(utilType, "g", contactType, false, sessionType); // 只接受实例方法 g(AIOSession): Contact。
            Class<?> qRoute = load(loader, "com.tencent.mobileqq.qroute.QRoute"); // 使用宿主正常业务的路由入口。
            Class<?> routeApi = load(loader, "com.tencent.mobileqq.qroute.QRouteApi"); // 按已核实的擦除返回类型校验 api 方法。
            route = method(qRoute, "api", routeApi, true, Class.class); // 只接受公开静态 api(Class): QRouteApi。
            query = method(serviceType, "getAioFirstViewLatestMsgs", void.class, false, contactType, int.class, callbackType); // 只解析首屏业务查询，不解析发送或协议方法。
            onResult = method(callbackType, "onResult", void.class, false, int.class, String.class, ArrayList.class, boolean.class); // 明确校验结果码、错误文本类型、记录列表和继续获取标志的位置。
            contactChatType = method(contactType, "getChatType", int.class, false); // 用公开 getter 验证请求会话类型。
            contactPeer = method(contactType, "getPeerUid", String.class, false); // 用公开 getter 验证请求对端标识。
            contactGuild = method(contactType, "getGuildId", String.class, false); // 用公开 getter 拒绝频道域。
            recordChatType = method(recordType, "getChatType", int.class, false); // 用公开 getter 验证记录会话类型。
            recordPeer = method(recordType, "getPeerUid", String.class, false); // 用公开 getter 验证记录归属，区别于发送者。
            recordGuild = method(recordType, "getGuildId", String.class, false); // 记录不能携带其他域的消息。
            recordId = method(recordType, "getMsgId", long.class, false); // 使用宿主的会话内消息键，不将序号当作 ID。
            recordTime = method(recordType, "getMsgTime", long.class, false); // 使用原生已核实的纪元秒字段。
            recordSender = method(recordType, "getSenderUid", String.class, false); // 使用同一 UID 空间的发件人标识。
            recordMemberName = method(recordType, "getSendMemberName", String.class, false); // 使用原生群昵称组件所读的成员名字段。
            recordNick = method(recordType, "getSendNickName", String.class, false); // 绑定记录提供的原生昵称字段。
            recordElements = method(recordType, "getElements", ArrayList.class, false); // 按擦除签名取列表，具体元素在读取时逐项检查。
            elementKind = method(elementType, "getElementType", int.class, false); // 只有已核实的文字类型才读取正文。
            elementText = method(elementType, "getTextElement", textType, false); // 必须返回正确的文字模型，不展开其它媒介。
            textContent = method(textType, "getContent", String.class, false); // 只取文字内容，不处理附加协议字段。
        }

        Object toContact(Object aioSession) throws ReflectiveOperationException { // 使用真实 AIO 会话取得宿主所需的 Contact。
            Object util = utilSingleton.get(null); // 读取已验证公开静态字段上的单例。
            if (!utilSingleton.getType().isInstance(util)) throw unavailable(); // 单例尚未准备好时不继续创建数据源。
            return contactOf.invoke(util, aioSession); // 按原来的实例方法转换，不改动会话内容。
        }

        Object service() throws ReflectiveOperationException { // 从宿主 QRoute 读取当前业务服务对象。
            Object service = route.invoke(null, serviceType); // 参数固定为已校验的 IMsgService.class。
            if (!serviceType.isInstance(service)) throw unavailable(); // 服务为空或类型不符时拒绝进入消息读取。
            return service; // 不在实例中缓存服务，也不访问宿主运行时的其他功能。
        }

        private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException { // 用明确的宿主类型名查找，不搜寻回退实现。
            return Class.forName(name, false, loader); // 签名核对时不主动初始化目标类。
        }

        private static Method method(Class<?> owner, String name, Class<?> returns, boolean staticCall, Class<?>... parameters) throws ReflectiveOperationException { // 按确切的声明类和参数顺序绑定方法。
            Method method = owner.getDeclaredMethod(name, parameters); // 不枚举兼容名称，也不选宽泛重载。
            int flags = method.getModifiers(); // 公开性和静态属性必须与静态证据一致。
            if (method.getReturnType() != returns || !Modifier.isPublic(flags) || Modifier.isStatic(flags) != staticCall) throw unavailable(); // 不匹配即失败，不使用 setAccessible 或替换接口。
            return method; // 保留合法可调用的原始方法句柄供当前会话使用。
        }
    }
}
