package io.github.lqaqlaaa.tot; // 只给已适配 TIM 主进程安装窄范围的独立设置入口。

import android.app.Activity; // 从 TIM 内部设置的确切窗口发起打开动作。
import android.app.Application; // 用已校验的同一宿主上下文核对清单。
import android.app.Instrumentation; // 使用 Android 创建 Activity 前的公开方法签名。
import android.content.ActivityNotFoundException; // 用固定异常明确拒绝尚未接通的模块启动。
import android.content.ComponentName; // 显式限定模块虚拟目标，禁止把真实宿主组件作为启动目标。
import android.content.Intent; // 仅传模块定义的无数据动作。
import android.content.pm.PackageManager; // 查询本应用的公开 Activity 声明，不改变声明或权限。
import android.os.Looper; // 所有窗口调用只接受主线程。
import java.util.Set; // 保留各 execStartActivity 重载的真实注册回执，避免重复挂钩。
import de.robv.android.xposed.XC_MethodHook; // 在限定入口原 Java 对象创建前替换结果。
import de.robv.android.xposed.XposedBridge; // 在已成功加载的模块进程内绑定框架回调。

final class ClientWindowRouting { // 启动路径未获批准时，只安装模块专用请求的拒绝保护。
    private static final ComponentName VIRTUAL_COMPONENT = new ComponentName(ClientLaunchPolicy.PACKAGE, ClientLaunchPolicy.VIRTUAL); // 系统只会看到宿主内不存在的模块类名，不准备真实载体回退。
    private static final boolean HOST_TRANSITION_APPROVED = false; // 未证实对宿主的代建不会漏到原版；不随本阶段包开放这条路径。
    private static final String REFUSED = "TOT private window route unavailable"; // 所有拒绝只携带固定原因，不拼入组件、导航或用户数据。
    private static volatile boolean installed; // 仅表示两类拒绝保护取得回执，不代表虚拟组件已经能通过系统解析。
    private static XC_MethodHook.Unhook creationGuard; // 保留已注册的创建保护，部分失败后重试不会重复安装。
    private static Set<XC_MethodHook.Unhook> launchGuards; // 启动重载仅拦截模块标记，普通 TIM 导航继续原流程。

    private ClientWindowRouting() {} // 不缓存 Activity、账号、Intent 或用户数据。

    static synchronized void install(Application app) { // 由 TotEntry 在匹配包、进程和版本后调用。
        if (installed || app == null || !ClientLaunchPolicy.PACKAGE.equals(app.getPackageName())) return; // 不重复挂钩，也不为其他应用装配拒绝保护。
        try { // 一处注册失败仍保持门禁关闭，并保留已经取得回执的拒绝保护。
            if (creationGuard == null) creationGuard = XposedBridge.hookMethod(Instrumentation.class.getDeclaredMethod("newActivity", ClassLoader.class, String.class, Intent.class), new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) { // 在宿主构造前识别专用动作或虚拟组件，不以前置加载器失配放行。
                @Override // 未建立安全的系统路由前，模块标记一律明确拒绝。
                protected void beforeHookedMethod(MethodHookParam hook) { // 普通 TIM 创建不改变参数、结果或生命周期。
                    String loaded = hook.args[1] instanceof String name ? name : null; // 只取得系统准备创建的类名，不加载该类。
                    Intent request = hook.args[2] instanceof Intent intent ? intent : null; // 不解包附加参数，也不访问会话或账号。
                    if (reserved(loaded, request)) hook.setThrowable(new ClassNotFoundException(REFUSED)); // 固定异常作为方法结果交回框架，不能 return 后再构造真实 TIM Activity。
                }
            });
            if (launchGuards == null || launchGuards.isEmpty()) launchGuards = XposedBridge.hookAllMethods(Instrumentation.class, "execStartActivity", new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) { // 覆盖系统已有同名重载，不兑换成真实组件，也不跳过 ATMS 校验。
                @Override // 在正常 startActivity 的 Binder 请求发出前阻止模块专用启动。
                protected void beforeHookedMethod(MethodHookParam hook) { // 不依赖各 Android 版本的重载参数位置。
                    for (Object argument : hook.args) { // 只检查启动方法直接收到的 Intent 引用，不扫描宿主业务对象。
                        if (argument instanceof Intent request && reserved(null, request)) { // 专用动作或虚拟组件任一命中即禁止落到系统原调用。
                            hook.setThrowable(new ActivityNotFoundException(REFUSED)); // 显式阻断原方法，旧载体形式的模块请求同样不能启动 TIM。
                            return; // 拒绝结果已经设置，此处不会恢复原方法执行。
                        }
                    }
                }
            });
            installed = creationGuard != null && launchGuards != null && !launchGuards.isEmpty(); // 两类保护均有回执才报告注册完成，发布门禁另行判断。
            TotEntry.log(installed ? "独立外观拒绝保护已注册；系统虚拟路由未接通，入口仍关闭。" : "独立外观拒绝保护回执不完整；入口仍关闭。"); // 不把保护钩子误报成独立窗口已可用。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 未解析到系统方法时不尝试真实载体或扩大作用域。
            TotEntry.log("独立外观拒绝保护注册失败：" + error.getClass().getSimpleName()); // 部分保护保留，当前门禁仍关闭，不输出宿主异常原文。
        }
    }

    static boolean ready() { // 设置页只有在保护注册和启动审批均成立时才显示独立入口。
        return HOST_TRANSITION_APPROVED && installed; // 当前常量为 false；仅翻转常量不能补齐 ATMS 的 ActivityInfo 路由。
    }

    static boolean open(Activity owner) { // 仅响应已验证的 TIM 设置界面上的用户点击。
        if (!ready() || owner == null || Looper.myLooper() != Looper.getMainLooper() || owner.isFinishing() || owner.isDestroyed()) return false; // 未开放、后台或旧窗口均不发出任何启动请求。
        if (!ClientLaunchPolicy.PACKAGE.equals(owner.getPackageName()) || !ClientLaunchPolicy.CARRIER.equals(owner.getClass().getName())) return false; // 真实组件名只校验来源设置页，不用于构造启动目标。
        try { // 虚拟组件必须不存在，且禁止用真实组件补救失败。
            if (!virtualAbsent(owner.getPackageManager())) return false; // 连禁用的同名声明也拒绝，避免未来宿主新增同名组件后被误启动。
            Intent request = new Intent(ClientLaunchPolicy.ACTION).setComponent(VIRTUAL_COMPONENT).setPackage(ClientLaunchPolicy.PACKAGE); // 不带额外参数、外链或栈标志，也不指向任何真实 TIM 类。
            owner.startActivity(request); // 当前保护会固定拒绝；全部钩子均未命中时由系统按未声明组件拒绝。
            return true; // 仅保留系统接受请求的语义，当前拒绝路径不会把这行当作窗口已显示的证据。
        } catch (RuntimeException | LinkageError error) { // 拒绝后不重试、不兑换载体，也不自动打开旧版页面。
            TotEntry.log("独立外观启动被拒绝：" + error.getClass().getSimpleName()); // 只说明失败阶段与错误类别。
            return false; // 让既有设置按钮显示失败，不改变原设置页或返回栈。
        }
    }

    private static boolean reserved(String loaded, Intent request) { // 模块身份先于加载器和参数完整性检查，避免失配时放回宿主。
        if (ClientLaunchPolicy.reserved(loaded, null, null, null)) return true; // 虚拟创建类即使缺失 Intent 仍属于拒绝范围。
        if (request == null) return false; // 普通且缺少 Intent 的调用保持原系统行为。
        if (ClientLaunchPolicy.reserved(null, null, null, request.getAction())) return true; // 专用动作命中即拒绝，包括仍指向旧真实载体的请求。
        ComponentName component = request.getComponent(); // 只有动作未命中时再读取显式组件，不解包任何额外参数。
        return component != null && ClientLaunchPolicy.reserved(null, component.getPackageName(), component.getClassName(), null); // 动作丢失但虚拟组件保留时也不能落回原工厂。
    }

    @SuppressWarnings("deprecation") // Android 8 至 15 均提供整数标志的同包组件查询。
    private static boolean virtualAbsent(PackageManager manager) { // 只核对虚拟目标不存在，不读取或推测真实载体的清单属性。
        try { // 查询必须包含禁用组件，避免把暂时禁用误判成不存在。
            manager.getActivityInfo(VIRTUAL_COMPONENT, PackageManager.MATCH_DISABLED_COMPONENTS); // 不修改本地 ActivityInfo，也不伪造 ATMS 所需的系统声明。
            return false; // 任何同名声明都取消这条虚拟尝试，绝不启动它。
        } catch (PackageManager.NameNotFoundException absent) { // 只有系统明确报告不存在才符合虚拟目标约定。
            return true; // 无创建 Hook 时系统仍会以同一未声明组件拒绝请求。
        }
    }
}
