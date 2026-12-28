package io.github.lqaqlaaa.tot; // 会话转换仅供同包自绘页接线，不依赖宿主页面。

import android.content.ComponentName; // 用已接收的组件名限定 TIM 聊天路由。
import android.content.Intent; // 只检查导航快照，不发起新的页面跳转。
import android.os.Bundle; // 在独立容器中保留白名单内的会话参数。
import java.lang.reflect.Method; // 使用宿主类加载器访问已核实的公开数据方法。
import java.lang.reflect.Modifier; // 区分已核实的实例方法与不兼容的静态方法。
import java.util.regex.Pattern; // 仅用已核实的标识字符形态筛除不明确的目标。

final class TimChatSession { // 一次成功结果只代表一个已核对的宿主数据会话。
    private static final String PACKAGE = "com.tencent.tim"; // 使用本版清单的应用包名限定组件范围。
    private static final String SPLASH = "com.tencent.mobileqq.activity.SplashActivity"; // 主页容器须另有真实打开聊天标记。
    private static final String CHAT = "com.tencent.mobileqq.activity.ChatActivity"; // 允许本版清单登记的独立聊天 Activity。
    private static final String LOCAL = "com.tencent.qqnt.aio.localactivity.AIOLocalActivity"; // 允许读取本版局部聊天宿主已经收到的参数。
    private static final String CHAT_ACTION = "com.tencent.mobileqq.action.CHAT"; // 组件未填写时只接包名明确的本版聊天动作。
    private static final String TYPE = "key_chat_type"; // 对应 AIODelegate.c0 读取的 NT 会话类型。
    private static final String PEER = "key_peerId"; // 对应写入 AIOContact 的原始对端标识，不用数字 UIN 代替。
    private static final String NAME = "key_chat_name"; // 仅作为会话显示名，不参与目标判定。
    private static final String NOTIFY_APP_ID = "key_notify_app_id"; // 仅使用 AIOMsgRepo.E0 普通分支实际读取的键，不猜其他别名。
    private static final int PRIVATE = 1; // NT 的普通私聊类型，不包含临时会话。
    private static final int GROUP = 2; // NT 的普通群聊类型，不包含频道。
    private static final Pattern UID = Pattern.compile("u_[a-zA-Z0-9_-]+"); // 私聊仅接宿主校验的 u_ 前缀及字符集，且后缀必须非空。
    private static final Pattern GROUP_ID = Pattern.compile("[1-9][0-9]*"); // 普通群只接正十进制群号原串，不做补零或改写。

    private final Object session; // 保留 AIOParam.u() 实际返回并验过的 AIOSession。
    private final String title; // 仅保存供自绘页显示的标题，不参与诊断输出。
    private final int chatType; // 对外仅返回已与会话对象核对相符的 1 或 2。
    private final boolean roamAppIdPresent; // 单独保存输入键是否存在，不能把缺键与显式零值或空值混为一谈。
    private final Object rawRoamAppId; // 仅在此快照内保留原始对象的类型和值，不转换、不打印或转存。

    private TimChatSession(Object session, String title, int chatType, boolean roamAppIdPresent, Object rawRoamAppId) { // 只在会话回查成功后连同原始漫游参数状态生成结果。
        this.session = session; // 保存实际宿主会话而非输入参数或替代对象。
        this.title = title; // 保存接线端可直接使用的显示标题。
        this.chatType = chatType; // 固定已核验的正常会话类型。
        this.roamAppIdPresent = roamAppIdPresent; // 固定此次导航的存在性，不在后续刷新时重新读取 Intent。
        this.rawRoamAppId = rawRoamAppId; // 保留原始装箱类型，错型值不得经数值或字符串转换变成合法参数。
    }

    Object session() { return session; } // 交付真正的宿主会话对象，不访问历史或原版视图。
    String title() { return title; } // 提供显示标题；无名称时使用不含标识的类型标题。
    int chatType() { return chatType; } // 提供普通私聊或群聊类型，不暴露账号信息。
    Long roamAppId() { return roamAppIdPresent && rawRoamAppId instanceof Long ? (Long) rawRoamAppId : null; } // 只接受原生 Long，显式零值原样保留，缺键、空值及其他数字类型均不补默认值。

    String roamDiagnostic() { // 仅交付缺少漫游能力的固定原因，不输出原始类型名、数值或宿主异常。
        if (!roamAppIdPresent) return "聊天导航缺少漫游应用标识，仅启用本地历史读取。"; // 缺键仍可构造本地会话，不伪造合法零值。
        return roamAppId() == null ? "聊天导航的漫游应用标识类型不正确，仅启用本地历史读取。" : ""; // 显式空值也属错型；合法 Long 无此限制诊断。
    }

    @SuppressWarnings("deprecation") // 使用原始 Bundle getter 核对装箱类型，避免 getLong 的默认值掩盖缺键或错型。
    static TimChatSession fromIntent(ClassLoader loader, Intent intent) throws ReflectiveOperationException { // 只转换宿主已接收的一次导航，失败不返回伪会话。
        if (loader == null || intent == null) throw new Refusal("缺少宿主类加载器或导航参数。"); // 缺少必要输入时不反射、不接触宿主。
        try { // 宿主反射与参数解包异常统一转换为不含原数据的诊断。
            Intent snapshot = new Intent(intent); // 读取独立快照，不修改调用方的 Intent 或其额外参数。
            Bundle extras = snapshot.getExtras(); // 只取导航附加参数，不查询任何已打开会话。
            if (extras == null) throw new Refusal("聊天导航没有会话参数。"); // 缺省参数不能作为有效私聊。
            requireChatRoute(snapshot, extras); // 先证明这是本版 TIM 的普通聊天路由，再接触宿主数据类。
            boolean appIdPresent = extras.containsKey(NOTIFY_APP_ID); // 在规范化前记录真实键的存在性，旧群导航也不例外。
            Object rawAppId = appIdPresent ? extras.get(NOTIFY_APP_ID) : null; // 仅读取该键原始值，不尝试默认值、别名或类型转换。
            return create(loader, normalize(extras), appIdPresent, rawAppId); // 会话白名单与漫游原始状态分开传递，错型漫游参数不阻断本地会话。
        } catch (Refusal refusal) { // 保留明确的路由、类型或目标校验失败原因。
            throw refusal; // 此类异常只带下方固定文字，不附输入或宿主异常。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 不向外传递可能包含对端标识的宿主错误。
            throw new Refusal("宿主会话参数或数据接口不可用。"); // 不附 cause，避免调用方打印堆栈时泄露会话数据。
        }
    }

    private static void requireChatRoute(Intent input, Bundle extras) throws Refusal { // 核对已收路由的作用域、组件和普通聊天标记。
        String scope = input.getPackage(); // 显式包约束存在时必须与本版 TIM 一致。
        if (input.getSelector() != null || (scope != null && !PACKAGE.equals(scope))) throw new Refusal("导航不属于已核实的 TIM 聊天路由。"); // 不接收另有选择器或指向其他包的路由。
        ComponentName component = input.getComponent(); // 检查宿主实际收到的组件，不从附加参数猜组件。
        if (component == null) { // 只额外接受清单证实、已限定 TIM 包的内部聊天动作。
            if (!PACKAGE.equals(scope) || !CHAT_ACTION.equals(input.getAction()) || input.getData() != null) throw new Refusal("导航组件或聊天动作未能核实。"); // 不承接无目标路由或数据 URI。
        } else { // 显式组件可直接按 APK 清单核对。
            if (!PACKAGE.equals(component.getPackageName())) throw new Refusal("导航组件不属于 TIM。"); // 同名类但不同应用不予认可。
            String name = component.getClassName(); // 仅取类名用于本地比对，不向外输出。
            if (SPLASH.equals(name)) { // 主页的普通启动与打开聊天共用同一组件。
                boolean open = flag(extras, "open_chatfragment"); // 识别 SplashActivity.tryOpenAio 的入口标记。
                boolean fromMain = flag(extras, "isFromMainTab") && flag(extras, "isBack2Root"); // 识别已有 SplashActivity 的直接导航分支。
                if (!open && !fromMain) throw new Refusal("主页导航没有已核实的打开聊天标记。"); // 不把打开主页或返回主页当成打开会话。
            } else if (!CHAT.equals(name) && !LOCAL.equals(name)) { // 只接受已证实消费同一组普通参数的聊天宿主。
                throw new Refusal("该聊天宿主不在已核实的路由范围内。"); // 不猜 SDK 同名页或未注册的路由目标。
            }
        }
        if (flag(extras, "key_is_scale_chat") || flag(extras, "key_is_miniaio") || flag(extras, "KEY_OPEN_MINI_CHAT") || flag(extras, "key_babyQ_need_show_video")) { // 宿主有单独的缩放、小窗或视频分支，不按普通聊天处理。
            throw new Refusal("当前导航不是普通聊天页面。"); // 不调用其他页面或尝试替代入口。
        }
    }

    private static Bundle normalize(Bundle extras) throws Refusal { // 只实现已核实的新参数与旧群聊的等价转换。
        Integer type = extra(extras, TYPE, Integer.class); // 严格读取 NT 类型，缺失时不默认成私聊。
        String peer = extra(extras, PEER, String.class); // NT 对端只来自其明确字段，不读取 key_peerUin 作为替代。
        String uin = extra(extras, "uin", String.class); // 旧转换器在 uin 非空时才进入旧参数分支。
        boolean legacy = uin != null && !uin.isEmpty(); // 空的兼容字段不覆盖完整的 NT 参数。
        if (legacy) { // 仅摘取旧转换器已证实且无需解析 UID 的群聊行为。
            Integer oldType = extra(extras, "uintype", Integer.class); // 旧类型是另一套枚举，不和 NT 类型直接比对。
            if (oldType == null || oldType == 0) throw new Refusal("旧私聊导航无法证明 UIN 与目标 UID 的对应关系。"); // 缺省旧类型为私聊；没有可证明对应关系时拒绝，不查账号或关系服务。
            if (oldType != 1) throw new Refusal("该旧会话类型不属于普通群聊。"); // 不把临时、讨论组或其他旧类型并入普通群。
            if ((type != null && type != GROUP) || (peer != null && !peer.isEmpty() && !uin.equals(peer))) throw new Refusal("新旧导航参数指向不同的会话。"); // 旧群与现有新参数必须一致，不复刻宿主可能覆盖目标的配置分支。
            type = GROUP; // 复现 SessionConverterUtils 已证实的旧群 1 到 NT 群 2 映射。
            peer = uin; // 旧群转换把群号写入 key_peerId，并保留其原字符串。
        }
        if (type == null || (type != PRIVATE && type != GROUP)) throw new Refusal("该会话类型不属于普通私聊或群聊。"); // 禁止缺省、频道、临时与其他类型进入构造链。
        if (peer == null || !(type == PRIVATE ? UID : GROUP_ID).matcher(peer).matches()) throw new Refusal("缺少格式可核实的对端标识。"); // 核对完整目标原串，不用数值或标题回填 UID。
        String nick = extra(extras, legacy ? "uinname" : NAME, String.class); // 与旧群转换及新路由各自使用的显示名一致。
        Bundle normalized = new Bundle(); // 只向会话构造链交付这三个白名单字段，漫游参数由会话快照另存。
        normalized.putInt(TYPE, type); // 保存已经严格校验的 NT 普通会话类型。
        normalized.putString(PEER, peer); // 保存已核对的 UID 或群号原串供构造和回查。
        normalized.putString(NAME, nick == null ? "" : nick); // 允许缺少昵称，但保持 AIOContact 的字符串参数非空引用。
        return normalized; // 只返回独占副本，原 Intent 与原 Bundle 均未被修改。
    }

    private static TimChatSession create(ClassLoader loader, Bundle normalized, boolean appIdPresent, Object rawAppId) throws ReflectiveOperationException { // 重走已证实的数据构造，并独立携带导航漫游参数而不触发业务服务。
        Class<?> contactClass = Class.forName("com.tencent.aio.data.AIOContact", false, loader); // 用宿主类加载器解析真正的对端数据类型。
        Class<?> sessionClass = Class.forName("com.tencent.aio.data.AIOSession", false, loader); // 用同一加载器解析宿主会话类型。
        Class<?> paramClass = Class.forName("com.tencent.aio.data.AIOParam", false, loader); // 定位宿主取回 AIOSession 的公开数据接口。
        Class<?> builderClass = Class.forName("com.tencent.aio.data.AIOParam$a", false, loader); // 定位 AIODelegate 调用的实际参数构造器。
        int type = normalized.getInt(TYPE); // 取仅由本类写入的已校验类型用于构造与回查。
        String peer = normalized.getString(PEER); // 取仅由本类写入的对端原串，禁止后续替换。
        String nick = normalized.getString(NAME); // 取安全的非空引用作为该对端的显示名。
        Object contact = contactClass.getConstructor(int.class, String.class, String.class, String.class).newInstance(type, peer, "", nick); // 依照 AIODelegate 的构造实参，普通会话的 guildId 为空。
        Object seed = sessionClass.getConstructor(contactClass).newInstance(contact); // 以已校验的对端作为 AIOSession 的唯一构造参数。
        Object builder = builderClass.getConstructor().newInstance(); // 初始化纯数据构造器，不创建界面、窗口或消息服务。
        Object withExtras = member(builderClass, "a", builderClass, Bundle.class).invoke(builder, normalized); // 仅向宿主参数容器合并独立白名单 Bundle。
        if (withExtras != builder) throw new Refusal("宿主参数构造器返回了不兼容的对象。"); // 本版 a 返回本构造器，不接受其他链路对象。
        Object withSession = member(builderClass, "g", builderClass, sessionClass).invoke(builder, seed); // 让本版构造器按原逻辑复制并保存这个数据会话。
        if (withSession != builder) throw new Refusal("宿主会话构造器返回了不兼容的对象。"); // 若宿主行为变化则拒绝，不绕过实际构造结果。
        Object param = member(builderClass, "c", paramClass).invoke(builder); // 取得宿主完成的 AIOParam，不取用原界面上的实例。
        if (!paramClass.isInstance(param)) throw new Refusal("宿主没有返回有效的会话参数对象。"); // 空值或异类对象不能作为构造成功。
        Object actual = member(paramClass, "u", sessionClass).invoke(param); // 以宿主公开实例方法的实际返回值为会话，而不是返回 seed。
        if (!sessionClass.isInstance(actual)) throw new Refusal("宿主没有返回有效的会话对象。"); // 实际产物必须是预期加载器内的 AIOSession。
        Object target = member(sessionClass, "e", contactClass).invoke(actual); // 读取返回会话持有的真正对端对象，而非重读 Intent。
        if (!contactClass.isInstance(target)) throw new Refusal("返回会话没有可核对的对端对象。"); // 对端缺失时不能声称校验通过。
        Object actualType = member(contactClass, "f", int.class).invoke(target); // 与 AIODelegate 相同，读取对端对象的真实会话类型。
        Object actualPeer = member(contactClass, "b", String.class).invoke(target); // 按已核实的 getter 回查构造器写入的 peerUid 字段。
        Object actualGuild = member(contactClass, "h", String.class).invoke(target); // 核实返回值仍为无频道上下文的普通会话。
        if (!Integer.valueOf(type).equals(actualType) || !peer.equals(actualPeer) || !"".equals(actualGuild)) throw new Refusal("返回会话的类型或目标与导航不一致。"); // 逐项比对实值，任何不符都不交付会话。
        String display = nick.trim().isEmpty() ? (type == GROUP ? "群聊" : "私聊") : nick; // 无显示名时提供类型标签，不用账号标识作为标题。
        return new TimChatSession(actual, display, type, appIdPresent, rawAppId); // 通过会话回查后保存原导航的漫游输入，缺失或错型不丢弃可用本地会话。
    }

    private static Method member(Class<?> owner, String name, Class<?> result, Class<?>... args) throws ReflectiveOperationException { // 精确匹配已核实的公开实例方法，无其他签名回退。
        Method method = owner.getMethod(name, args); // 只在该宿主公开类型中解析固定名称和入参类型。
        if (method.getDeclaringClass() != owner || method.getReturnType() != result || Modifier.isStatic(method.getModifiers())) throw new Refusal("宿主会话方法的实际签名不匹配。"); // 避免误用继承、静态或返回类型不同的同名方法。
        return method; // 保持正常可见性，不更改反射访问权限。
    }

    private static boolean flag(Bundle values, String key) throws Refusal { // 路由标记只能由真正的布尔字段触发。
        return Boolean.TRUE.equals(extra(values, key, Boolean.class)); // 缺省视为关闭，字符串或数值不当作布尔值。
    }

    @SuppressWarnings("deprecation") // Android 旧版也要能读取原始装箱类型，避免带默认值的 getter 混淆错型。
    private static <T> T extra(Bundle values, String key, Class<T> expected) throws Refusal { // 只读取一个已核实字段，不遍历或显示整个 Bundle。
        Object value = values.get(key); // 读取原始装箱对象，应保持该字段真实的 Android 类型。
        if (value == null) return null; // 空字段按缺省处理，由各分支决定是否必填。
        if (!expected.isInstance(value)) throw new Refusal("会话导航参数类型不正确。"); // 不做字符串与数字互转，也不泄露错误值。
        return expected.cast(value); // 返回明确类型，使后续校验不依赖 Bundle 的隐式默认值。
    }

    private static final class Refusal extends ReflectiveOperationException { // 保留受控的固定失败理由，隔离所有宿主异常细节。
        Refusal(String fixedMessage) { super(fixedMessage); } // 所有调用点只传固定文字，不携带会话标识或 cause。
    }
}
