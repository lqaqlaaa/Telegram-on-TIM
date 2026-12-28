package io.github.lqaqlaaa.tot; // 在已确认的客户端入口构造之前选择模块窗口，不给原生控件换肤。

import android.app.Activity; // 核对平台创建方法返回的实际窗口类型。
import android.app.Application; // 固定当前已校验版本与主进程的宿主上下文。
import android.app.Instrumentation; // 只在系统正常的 Activity 构造链中替换目标实例。
import android.content.ComponentName; // 校验系统已解析的显式组件仍属于当前宿主。
import android.content.Intent; // 只读取当前导航，不额外启动或发送任何请求。
import android.content.pm.ActivityInfo; // 只读核对真实清单声明，不补造系统解析结果。
import android.content.pm.PackageManager; // 同时检查声明和运行时启用状态。
import android.os.Looper; // 不在非界面线程构造模块 Activity。
import android.os.Process; // 要求真实声明属于当前应用 UID。
import java.lang.reflect.Method; // 区分标准工厂与不能安全替代的旧式创建重载。
import java.util.HashMap; // 保留已经核实的回执，失败时不撤掉拒绝保护。
import java.util.Map; // 按完整平台方法身份防止重复注册。
import de.robv.android.xposed.XC_MethodHook; // 在原 Activity 构造之前截断已经认领的入口。
import de.robv.android.xposed.XposedBridge; // 注册精确平台方法并核对实际回执。
import de.robv.android.xposed.XposedHelpers; // 读取当前线程持有的 Instrumentation，不替换系统字段。

final class ClientMainRouting { // 与仅处理外观设置的选路器分工，互不认领对方的组件。
    private static final String HOME = "com.tencent.mobileqq.activity.SplashActivity"; // 该版本的清单明确将此类声明为主启动窗口。
    private static final String CHAT = "com.tencent.mobileqq.activity.ChatActivity"; // 该版本清单中已确认的普通聊天入口。
    private static final String LOCAL = "com.tencent.qqnt.aio.localactivity.AIOLocalActivity"; // 基线清单第712行及普通 doOnCreate 的 AIODelegate.show 调用共同限定该精确局部聊天入口。
    private static final Map<Method, XC_MethodHook.Unhook> guards = new HashMap<>(); // 仅保存本路由取得且方法身份一致的保护回执。
    private static volatile boolean installed; // 所有必需回执完整后才发布，部分安装只能拒绝已覆盖的入口。
    private static boolean registrationUncertain; // 回执缺失或异常后禁止盲目重装，避免重复钩子覆盖拒绝状态。

    private ClientMainRouting() {} // 路由器不保存任何页面或运行账号。

    static synchronized void install(Application app) throws ReflectiveOperationException { // 保留已接入 TotEntry 的安装合同，不向外新增入口。
        if (installed) return; // 不对同一工厂重复叠加模块回调。
        if (registrationUncertain) { // 不凭缺少回执推断上次注册没有生效。
            diagnostic("TOT 主入口注册结果不完整，请重启进程后重试；现有拒绝保护保留。"); // 固定说明恢复方式，不宣称未覆盖方法已受保护。
            throw new IllegalStateException("TOT 主入口注册结果待确认。"); // 不在同一进程盲目重复注册。
        }
        try { // 初始化失败统一给出固定诊断，已取得的保护回执不撤回。
            if (app == null || !ClientLaunchPolicy.PACKAGE.equals(app.getPackageName())) throw new IllegalStateException("TOT 主入口上下文不匹配。"); // 不在其他包安装替代创建逻辑。
            ClassLoader loader = app.getClassLoader(); // 所有被接管的类必须来自此次已校验的宿主加载器。
            if (loader == null) throw new IllegalStateException("TOT 主入口缺少加载器。"); // 缺少加载器不能靠构造成功补偿。
            Object instrumentation = currentInstrumentation(); // 核实正常创建链当前实际使用的对象。
            if (instrumentation == null || instrumentation.getClass() != Instrumentation.class) throw new IllegalStateException("TOT 主入口不支持当前系统工厂。"); // 自定义子类可能绕过基类，不能宣称接管成功。
            Method primary = Instrumentation.class.getDeclaredMethod("newActivity", ClassLoader.class, String.class, Intent.class); // 只允许框架继续正常 attach 的标准三参工厂返回模块窗口。
            boolean complete = true; // 一个回执失败也不能把部分保护当作完整安装。
            for (Method method : Instrumentation.class.getDeclaredMethods()) { // 只枚举平台创建方法，不扫描宿主业务或对象。
                if (!method.getName().equals("newActivity") || method.getReturnType() != Activity.class) continue; // 其余系统方法不拦截。
                if (guards.containsKey(method)) continue; // 已核实回执不重复安装或覆盖。
                boolean standard = method.equals(primary); // 非标准重载只拒绝已认领入口，不恢复原生构造。
                try { // 一次失败后仍尝试保护其他实际存在的创建重载。
                    XC_MethodHook.Unhook hook = XposedBridge.hookMethod(method, new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST - 1) { // 严格排在外观路由之后，由其优先处理模块动作、类别及虚拟身份。
                        @Override // 不覆盖更高优先级回调留下的拒绝或替代对象。
                        protected void beforeHookedMethod(MethodHookParam param) { // 所有构造、输入检查及诊断集中在受控路由中。
                            route(param, app, loader, standard); // 保留原有正常创建调用，不额外启动页面。
                        }
                    });
                    if (hook == null || !method.equals(hook.getHookedMethod())) { // 空回执或错误方法身份不能视为成功保护。
                        complete = false; // 当前安装不能开放任何已认领入口。
                        registrationUncertain = true; // 未知生效状态不能用自动重试叠加第二份回调。
                        diagnostic("TOT 主入口保护回执缺失或不匹配；保留已有保护，不开放替代创建。"); // 不把缺失回执解释成已安全回退。
                    } else guards.put(method, hook); // 立即保存已确认的回执，后续失败不撤回它。
                } catch (Throwable failure) { // 注册异常不代表回调一定尚未生效。
                    complete = false; // 整体失败，但继续安装剩余保护。
                    registrationUncertain = true; // 同进程不再盲目重试未知注册。
                    diagnostic("TOT 主入口部分构造保护注册失败；已取得的拒绝保护继续保留。"); // 固定阶段说明不带宿主异常或输入。
                }
            }
            installed = complete && guards.containsKey(primary); // 标准三参工厂必须有精确回执，非空回执集合本身不够。
            if (!installed) throw new IllegalStateException("TOT 主入口保护尚未完整注册。"); // 已注册回调继续固定拒绝，不卸除保护让目标回到原版。
        } catch (Throwable failure) { // 框架解析、环境或注册问题均不冒充成功。
            installed = false; // 已安装回调只能拒绝，不在部分保护下创建模块窗口。
            diagnostic("TOT 主入口初始化未完成；现有保护保留，未覆盖方法不作接管保证。"); // 明确部分失败的实际边界，不承诺平台仍会回调本路由。
            throw new IllegalStateException("TOT 主入口初始化未完成。"); // 只向主线传固定异常，不附输入或原始 cause。
        }
        diagnostic("TOT 主页、普通聊天及已核实局部聊天创建入口已注册；等待页面与真机验收。"); // 不把三类创建入口夸大为全客户端接管完成。
    }

    private static void route(XC_MethodHook.MethodHookParam param, Application app, ClassLoader loader, boolean standard) { // 只替代正常系统创建，不调用原方法或宿主 Activity 构造器。
        if (param.hasThrowable() || param.getResult() != null) return; // 保留更高优先级钩子的异常或结果，绝不清空后重新执行原方法。
        String name = requestedClass(param.args); // 不读取 extras、账号、对端或宿主页面内容。
        if (!HOME.equals(name) && !CHAT.equals(name) && !LOCAL.equals(name)) return; // 只认领三项精确组件，不按前缀扩展其他页面。
        IllegalStateException denied = new IllegalStateException("TOT 主入口创建被拒绝，请检查固定诊断。"); // 固定异常不泄漏参数、账号或宿主异常。
        try { // 开关读取异常也不能被 Xposed 吞掉后恢复目标原生构造。
            if (!Appearance.startedEnabled()) return; // 本次启动未启用接管时保留原生行为，不动态猜测配置。
        } catch (Throwable failure) { // 配置不可核验不按默认开启或默认放行处理。
            refuse(param, denied, "TOT 主入口无法核验本次启动开关，已阻止目标原生构造。"); // 给出固定原因，不显示配置数据。
            return; // 失败不继续到系统原方法。
        }
        param.setThrowable(denied); // 已认领目标先固定拒绝，再进行任何可能失败的查询或构造。
        try { // 所有拒绝分支都说明具体阶段，不仅在抛异常时记录。
            if (!installed) { refuse(param, denied, "TOT 主入口保护尚未完整注册，已拒绝本次创建。"); return; } // 部分注册时已有回调只承担拒绝保护。
            if (!standard) { refuse(param, denied, "TOT 主入口不支持旧式创建重载，已拒绝本次创建。"); return; } // 不能安全交由框架 attach 的重载不得返回替代对象。
            if (param.args == null || param.args.length != 3 || !(param.args[2] instanceof Intent intent)) { refuse(param, denied, "TOT 主入口创建参数数量或类型不匹配，已拒绝本次创建。"); return; } // 缺少参数不能先索引再依赖异常兜底。
            if (param.args[0] != loader || app.getClassLoader() != loader) { refuse(param, denied, "TOT 主入口宿主加载器发生失配，已拒绝本次创建。"); return; } // 捕获的宿主与本次工厂输入必须仍使用同一个加载器。
            if (Looper.getMainLooper() == null || Looper.myLooper() != Looper.getMainLooper()) { refuse(param, denied, "TOT 主入口创建不在界面线程，已拒绝本次创建。"); return; } // 不在测试线程或其他工作线程构造页面。
            if (param.thisObject == null || param.thisObject.getClass() != Instrumentation.class || param.thisObject != currentInstrumentation()) { refuse(param, denied, "TOT 主入口当前 Instrumentation 身份或类型不匹配，已拒绝本次创建。"); return; } // 同时要求精确类型与 ActivityThread 当前对象身份。
            if (intent.getClass() != Intent.class) { refuse(param, denied, "TOT 主入口导航对象不是精确平台类型，已拒绝本次创建。"); return; } // 自定义 getter 不能在校验后改变目标含义。
            ComponentName component = intent.getComponent(); // 仅读取正常系统解析后传来的显式目标，不改 Intent。
            if (ClientLaunchPolicy.reserved(name, component == null ? null : component.getPackageName(), component == null ? null : component.getClassName(), intent.getAction(), intent.hasCategory(ClientLaunchPolicy.MARKER))) { refuse(param, denied, "TOT 主入口不接管外观专用标记，已保留固定拒绝。"); return; } // 即使外观保护不完整，也不能把其失配请求转成主页或聊天。
            if (component == null || !ClientLaunchPolicy.PACKAGE.equals(component.getPackageName()) || !name.equals(component.getClassName()) || intent.getSelector() != null || (intent.getPackage() != null && !ClientLaunchPolicy.PACKAGE.equals(intent.getPackage()))) { refuse(param, denied, "TOT 主入口组件、包限定或选择器不匹配，已拒绝本次创建。"); return; } // 不能以近似类名、外包组件或冲突选择器绕过正常目标核对。
            ActivityInfo info = app.getPackageManager().getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS); // 只读核对真实清单声明，不伪造 ActivityInfo 或绕过系统解析。
            if (info == null || info.applicationInfo == null || !name.equals(info.name) || !ClientLaunchPolicy.PACKAGE.equals(info.packageName) || !ClientLaunchPolicy.PACKAGE.equals(info.processName) || info.applicationInfo.uid != Process.myUid() || !info.enabled || !info.applicationInfo.enabled || info.targetActivity != null) { refuse(param, denied, "TOT 主入口真实组件声明、进程或启用状态不匹配，已拒绝本次创建。"); return; } // 不替禁用、别名、异进程或异 UID 目标创建模块窗口。
            int componentState = app.getPackageManager().getComponentEnabledSetting(component); // 读取运行时组件状态，不能只信清单 enabled。
            int appState = app.getPackageManager().getApplicationEnabledSetting(ClientLaunchPolicy.PACKAGE); // 同时核对整个应用没有被运行时禁用。
            if (!enabled(componentState) || !enabled(appState)) { refuse(param, denied, "TOT 主入口组件或应用已被禁用，已拒绝本次创建。"); return; } // 任何显式禁用状态均不因已有解析结果而放行。
            param.setResult(new ClientWindow(false, HOME.equals(name))); // HOME 的聊天标记留给 Window 判定，CHAT 与精确 LOCAL 均走既有聊天会话校验。
            diagnostic(HOME.equals(name) ? "主界面创建请求已交给 TOT，等待内容安装。" : "聊天创建请求已交给 TOT，等待会话核对。"); // 只报告路由，不把返回实例当作真机可用证据。
        } catch (Throwable failure) { // getter、框架查询及模块构造异常均回到同一个固定拒绝。
            refuse(param, denied, "TOT 主入口导航、系统查询或构造发生异常，已阻止本次原生窗口创建。"); // 再次设置异常，避免部分结果曾被设置后意外放行。
        }
    }

    private static void refuse(XC_MethodHook.MethodHookParam param, Throwable denied, String fixedStatus) { // 所有已认领拒绝统一同时落异常与固定诊断。
        param.setThrowable(denied); // 不清空异常、不调用原方法，也不启动其他页面兜底。
        diagnostic(fixedStatus); // 调用点仅传固定文字，不拼接任何宿主输入。
    }

    private static boolean enabled(int state) { // 禁用状态不能由已解析的 ActivityInfo 覆盖。
        return state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT || state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED; // 仅接受沿用清单或明确启用，不接受用户禁用等其他状态。
    }

    private static String requestedClass(Object[] args) { // 同时识别标准字符串工厂和旧式 Class 工厂的目标名。
        if (args == null) return ""; // 缺失参数无法认领任何业务入口。
        if (args.length > 1 && args[1] instanceof String name) return name; // 标准三参方法第二个参数为待创建类名。
        return args.length > 0 && args[0] instanceof Class<?> type ? type.getName() : ""; // 旧式重载只识别其已经加载的类型，不实例化它。
    }

    private static Object currentInstrumentation() { // 只读取 Android 当前线程已持有的系统对象。
        Class<?> type = XposedHelpers.findClass("android.app.ActivityThread", null); // 使用系统加载器，不扫描宿主类。
        Object thread = XposedHelpers.callStaticMethod(type, "currentActivityThread"); // 不创建第二个线程管理器或替换它。
        return thread == null ? null : XposedHelpers.getObjectField(thread, "mInstrumentation"); // 仅核对当前对象身份，读取失败由调用方拒绝处理。
    }

    private static void diagnostic(String status) { // 固定诊断不能反过来破坏已经设定的拒绝或返回结果。
        try { TotEntry.log(status); } catch (Throwable ignored) {} // 日志故障不触发原生窗口兜底，也不输出用户内容。
    }
}
