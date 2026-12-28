package io.github.lqaqlaaa.tot; // 让只读历史桥与页面、状态及控制器使用同一份包内契约。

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
    private static final int PAGE_COUNT = 15; // 使用原生首屏仓库未重定向时的页大小，只发起一次查询。
    private static final int TEXT_ELEMENT = 1; // MsgUtil 的原生纯文字构造写入此元素类型。
    private static final long LAST_SECOND = 253_402_300_799L; // 与 ChatState 的日期边界一致，不把异常单位带入时间线。

    private final Abi abi; // 缓存这一版本校验过的反射签名，不逐条搜索方法。
    private final Object contact; // 保留 AIOUtil 从当前会话转换出的 Contact，不自行拼接目标。
    private final int chatType; // 保存绑定时的 NT 会话类型，用于请求和记录的归属校验。
    private final String peerUid; // 只在实例内保存原样会话标识，不写日志或构造公开键。
    private final Supplier<String> currentUid; // 主线须从当前运行时提供线程安全的 UID；无有效会话时返回空值。
    private final String boundUid; // 只在内存中保存创建时的 UID，用于门控和判断消息方向。
    private final AtomicBoolean identityLost = new AtomicBoolean(); // 一旦观察到身份变化或不可用，旧实例不得恢复取数。

    private TimChatHistory(Abi abi, Object contact, int chatType, String peerUid, Supplier<String> currentUid, String boundUid) { // 保存已经验证的单会话绑定，不在构造函数请求数据。
        this.abi = abi; // 复用已校验的公开反射成员。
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
            TimChatHistory source = new TimChatHistory(abi, contact, type, peer, currentUid, owner); // 建立固定绑定，后续不随其他页面改变目标。
            if (!source.sameAccount()) throw unavailable(); // 建立连接期间发生的身份改变使本实例不可用。
            return source; // 仅在校验完成时返回可交给只读页面的数据源。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不将宿主错误、参数原文或堆栈带到主线。
            throw unavailable(); // 保留对外约定的异常类别，并用固定原因说明未能建立桥接。
        }
    }

    @Override // 控制器使用此入口提交一个异步的只读首屏请求。
    public void read(Consumer<List<ChatState.Message>> callback) { // 不等待宿主返回，也不尝试自动找下一页或重试。
        if (callback == null) return; // 没有结果消费者时无需访问宿主。
        AtomicBoolean returned = new AtomicBoolean(); // 同一请求的异常路径和宿主回调共用一次性交付闸门。
        try { // 服务不可用或请求失败时只交付控制器定义的空引用。
            if (!sameAccount() || !owns(contact, abi.contactChatType, abi.contactPeer, abi.contactGuild)) throw unavailable(); // 不为失效身份或变化后的会话取数据。
            Object service = abi.service(); // 每次从 QRoute 取得宿主业务服务，不跨运行时缓存服务实例。
            Object listener = Proxy.newProxyInstance(abi.callbackType.getClassLoader(), new Class<?>[] {abi.callbackType}, (proxy, method, args) -> { // 只实现已校验的回调接口，不注册全局监听。
                if (abi.onResult.equals(method)) { // 仅处理与首屏回调完全相同的签名。
                    receive(returned, callback, args); // 在解析前验身份，之后交给控制器处理线程与生命周期。
                    return null; // 宿主的 onResult 没有返回值。
                }
                if (method.getDeclaringClass() != Object.class) return null; // 不为未知宿主方法实现数据访问或其他行为。
                return switch (method.getName()) { // 代理的对象方法不得显示或格式化请求字段。
                    case "equals" -> args != null && args.length == 1 && proxy == args[0]; // 代理只使用对象身份进行相等比较。
                    case "hashCode" -> System.identityHashCode(proxy); // 不把账号、会话或消息参与对象散列。
                    case "toString" -> "TimChatHistory.Callback"; // 只返回固定名称，不带任何回执内容。
                    default -> null; // 其他不受支持的对象方法不执行操作。
                }; // 结束与业务数据无关的对象方法处理。
            }); // 代理只对应本次首屏请求，不保存在页面或宿主监听表中。
            if (!sameAccount() || !owns(contact, abi.contactChatType, abi.contactPeer, abi.contactGuild)) throw unavailable(); // 在真正调用前再次核对目标和账号。
            abi.query.invoke(service, contact, PAGE_COUNT, listener); // 只调用正常的首屏消息历史业务入口。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不传递宿主异常原文，也不在失败后补发请求。
            if (returned.compareAndSet(false, true)) deliver(callback, null); // 若同步回调已经交付，不让后续异常发第二份回执。
        }
    }

    @Override // 此阶段没有经授权并验收的发送能力。
    public void send(String exactText, Consumer<ChatController.Delivery> callback) { // 不检查、保存或处理输入正文，不触及宿主。
        deliver(callback, ChatController.Delivery.REJECTED); // 无论请求内容和当前状态如何，发送始终明确拒绝。
    }

    private void receive(AtomicBoolean returned, Consumer<List<ChatState.Message>> callback, Object[] args) { // 把一个宿主回调转换为一次完整的历史结果。
        if (!returned.compareAndSet(false, true)) return; // 迟到的重复回调不再次读取数据，也不覆盖已交付结果。
        List<ChatState.Message> rows = null; // 默认失败，只有完整且通过校验的批次才允许显示。
        try { // 校验失败或字段异常都保留控制器上一份已确认的数据。
            if (sameAccount() && owns(contact, abi.contactChatType, abi.contactPeer, abi.contactGuild) // 账号和保存的会话仍一致时才能检查回执数据。
                    && args != null && args.length == 4 && Integer.valueOf(0).equals(args[0]) // 只接受精确回调中的原生成功码，不读取错误文本。
                    && Boolean.FALSE.equals(args[3]) && args[2] instanceof ArrayList<?> records) { // needContinueGetMsg 为真意味着未完整，Source 无法表明部分成功，必须保留 null。
                rows = decode(records); // 即使确证成功，也必须把记录逐条验证完才发布快照。
                if (!sameAccount() || !owns(contact, abi.contactChatType, abi.contactPeer, abi.contactGuild)) rows = null; // 解析过程中身份或会话变化时丢弃整批，不将其交给新页面。
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不记录错误原文、账号、昵称或任何消息内容。
            rows = null; // 无法验证整批时不给出误导性的空成功或部分成功。
        }
        deliver(callback, rows); // 回调可能发生在宿主线程，页面队列和退出抑制由 ChatController 负责。
    }

    private List<ChatState.Message> decode(ArrayList<?> records) throws ReflectiveOperationException { // 只处理完整首屏批次，不修改或缓存宿主列表。
        ArrayList<ChatState.Message> result = new ArrayList<>(records.size()); // 每个真实记录最多产生一个自有数据项。
        Set<Long> keys = new HashSet<>(); // 稳定键只在本会话的当前批次内检查，不对外保存。
        for (Object record : records) { // 顺序遍历回传集合，并在读正文之前核验本条会话。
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
