package io.github.lqaqlaaa.tot; // 从 TIM 已存在的运行态读取消息方向所需的账号标识。

import java.lang.ref.WeakReference; // 旧窗口不能把已退出的宿主运行时保活。
import java.lang.reflect.Field; // 限定只读的内存 UID，避免宿主 getter 在缺值时查存储并记日志。
import java.lang.reflect.InvocationTargetException; // 区分宿主调用失败与不应吞掉的虚拟机错误。
import java.lang.reflect.Method; // 只读取经过版本证据核实的公开方法。
import java.lang.reflect.Modifier; // 核对已验证的方法和字段属性，不匹配时停止。
import java.util.Objects; // 不使用空加载器搜索其他进程或系统的实现。
import java.util.function.Supplier; // 让导航、历史回执和页面共享一次真实运行态的检查入口。

final class TimChatAccount implements Supplier<String> { // 每次打开页面新建，既不改变宿主登录，也不读取认证资料。
    private final Method getApplication, peekRuntime, isLoggedIn; // 只访问 TIM 4.1.0 已存在的 AppRuntime，不创建登录态。
    private final Field parent, memoryUid; // 只绑定宿主普通消息 UID 的内存字段与实际归属链。
    private final WeakReference<Object> origin, uidOwner; // 固定打开时的活动与所属运行时实例，登出后不保活。

    private TimChatAccount(Method app, Method peek, Method login, Field parent, Field uid, Object runtime, Object owner) { // 保存已验证的成员和弱绑定，不复制账号字符串。
        getApplication = app; // 通过公开单例访问当前进程的宿主应用。
        peekRuntime = peek; // 只窥探已有运行时，不等待或创建。
        isLoggedIn = login; // 登录状态只作读取前后的有效性判断。
        this.parent = parent; // 与原生 getter 一样以顶层所属运行时的内存值为准。
        memoryUid = uid; // 不调用可能查持久化、写宿主身份日志的 UID getter。
        origin = new WeakReference<>(runtime); // 登出释放后，窗口不额外保留旧活动运行时。
        uidOwner = new WeakReference<>(owner); // UID 所属运行时发生替换时同样撤销旧页许可。
    }

    static TimChatAccount resolve(ClassLoader loader) throws ReflectiveOperationException { // 从已经按版本筛选的宿主类加载器绑定运行态查询。
        Objects.requireNonNull(loader); // 调用者须提供当前 TIM 进程的加载器。
        Class<?> mobile = Class.forName("mqq.app.MobileQQ", false, loader); // 核对 TIM 使用的 Application 基类。
        Class<?> runtimeType = Class.forName("mqq.app.AppRuntime", false, loader); // UID 查询必须来自该运行时的确切字段。
        Method app = publicMethod(mobile, "getMobileQQ", mobile, true); // classes.dex 公开静态单例 getter。
        Method peek = publicMethod(mobile, "peekAppRuntime", runtimeType, false); // 用非阻塞的现有运行时字段访问器。
        Method login = publicMethod(runtimeType, "isLogin", boolean.class, false); // 读取宿主运行时的登录状态，不尝试登录。
        Field parent = runtimeType.getDeclaredField("parentRuntime"); // 原生 getCurrentUid 先委托给同类的所属运行时。
        if (parent.getType() != runtimeType || !Modifier.isPublic(parent.getModifiers()) || Modifier.isStatic(parent.getModifiers())) throw unavailable(); // 不读取其他版本中同名但不同语义的字段。
        Field uid = runtimeType.getDeclaredField("uid"); // 原生 getter 实际返回的同一个进程内字符串字段。
        if (uid.getType() != String.class || !Modifier.isPrivate(uid.getModifiers()) || Modifier.isStatic(uid.getModifiers())) throw unavailable(); // 只容许已核实的一个实例字段，不搜索兼容字段。
        uid.setAccessible(true); // 仅使本地反射句柄可读该内存字段，不写值、不触及存储或认证接口。
        Object currentApp = app.invoke(null); // 查当前进程已有 Application，未就绪时不继续访问。
        if (!mobile.isInstance(currentApp)) throw unavailable(); // 空应用或错位类加载器不能绑定一个窗口。
        Object runtime = peek.invoke(currentApp); // 不用启动阶段可能等待的 AppRuntime 工厂。
        if (!runtimeType.isInstance(runtime)) throw unavailable(); // 空运行时不能为聊天分配账号。
        Object owner = ownerOf(parent, runtime); // 只选真实所属运行时，不以活动页面或对端身份推断。
        if (!Boolean.TRUE.equals(login.invoke(owner))) throw unavailable(); // 未就绪或已退出的账号不交给页面。
        return new TimChatAccount(app, peek, login, parent, uid, runtime, owner); // 之后每次读取仍复核运行时的两级身份。
    }

    @Override // 允许历史服务的回执线程与页面线程分别复核同一份只读运行态。
    public String get() { // 没有当前有效 UID 时交给页面收回账号许可，而不是跨账号重连。
        try { // 不向 UI、日志或回执传出宿主账号、异常原文或调用栈。
            Object runtime = origin.get(); // 不能恢复已被宿主释放的活动运行时。
            Object owner = uidOwner.get(); // 不能恢复已退出登录的 UID 所属运行时。
            if (runtime == null || owner == null || !live(runtime, owner)) return null; // 取 UID 前确认仍是原运行时且已经登录。
            String first = (String) memoryUid.get(owner); // 内存未就绪时不调用可能写日志的原生后备。
            if (first == null || first.isEmpty() || !live(runtime, owner)) return null; // 切换发生在取值期间时不接受残存 UID。
            if (!first.equals(memoryUid.get(owner))) return null; // 同一运行时更新身份期间不使用瞬态值。
            return first; // 调用方再用本页打开时的固定 UID 检查一致性。
        } catch (InvocationTargetException error) { // 宿主反射包装的故障不等同于一个正常的账号变化。
            if (error.getCause() instanceof VirtualMachineError vm) throw vm; // 不以普通聊天错误掩盖内存等虚拟机故障。
            return null; // 其他不可核验的结果只撤销当前页面的许可。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 版本、运行态或加载故障只影响独立页。
            return null; // 不记录字段值、不尝试其他账号来源。
        }
    }

    private boolean live(Object runtime, Object owner) throws ReflectiveOperationException { // 前后都查的是原先绑定的应用运行态和内存 UID 归属。
        Object app = getApplication.invoke(null); // 不复用已经被替换的 Application 引用。
        return app != null && peekRuntime.invoke(app) == runtime && ownerOf(parent, runtime) == owner && Boolean.TRUE.equals(isLoggedIn.invoke(owner)); // 运行时身份、归属和登录同时成立才放行。
    }

    private static Object ownerOf(Field parent, Object runtime) throws ReflectiveOperationException { // 复现经静态确认的正常父关系，但不执行 UID 后备业务。
        Object current = runtime; // 从 MobileQQ 当前持有的运行时开始查归属。
        for (int depth = 0; depth < 8; depth++) { // 限制异常父链的读取，不让循环或无界层级阻塞窗口。
            Object next = parent.get(current); // 只读宿主正常定义的同类型引用。
            if (next == null) return current; // 没有上层时才是本次账号的字段归属。
            current = next; // 若仍有上层，继续核对宿主实际持有的引用。
        }
        throw unavailable(); // 不为不能安全走完的引用链猜 UID。
    }

    private static Method publicMethod(Class<?> owner, String name, Class<?> returns, boolean staticCall) throws ReflectiveOperationException { // 精确校验零参数的 ABI，拒绝形似重载。
        Method method = owner.getDeclaredMethod(name); // 不搜索未知替代类型或方法。
        int flags = method.getModifiers(); // 只调用宿主本来公开的接口。
        if (method.getReturnType() != returns || !Modifier.isPublic(flags) || Modifier.isStatic(flags) != staticCall) throw unavailable(); // 不符即失败，不调用 setAccessible。
        return method; // 可用的方法仍只在本进程出现。
    }

    private static ReflectiveOperationException unavailable() { // 启动失败只记录固定说明，不附带 UID 或应用状态原文。
        return new ReflectiveOperationException("TIM 当前会话账号尚不可确认"); // 上层可以画独立错误态，绝不回退到 TIM 聊天页。
    }
}
