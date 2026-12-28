package io.github.lqaqlaaa.tot; // 只在已适配 TIM 主进程内处理模块专用的独立外观窗口。

import android.app.Activity; // 核对来源窗口并返回模块自己的 Activity。
import android.app.Application; // 保存同一进程的宿主上下文，重新核对加载器与清单。
import android.app.Instrumentation; // 在系统启动与 Java Activity 实例化入口实施双层保护。
import android.content.ActivityNotFoundException; // 启动验证失败始终返回固定拒绝异常。
import android.content.ComponentName; // 只把清单真实声明的同包载体交给系统解析。
import android.content.Context; // 精确定位 Activity 使用的系统启动重载。
import android.content.Intent; // 模块请求只携带动作、类别及显式包组件。
import android.content.pm.ActivityInfo; // 只读核对真实组件属性，不伪造或改写系统声明。
import android.content.pm.PackageManager; // 读取同包组件及其实际启用状态。
import android.content.pm.ResolveInfo; // 独立确认显式 Intent 能解析到同一个真实组件。
import android.os.Build; // 新版 Intent 标识与公开进程名接口按系统版本调用。
import android.os.Bundle; // 精确定位无 options 的普通 Activity 启动签名。
import android.os.IBinder; // 限定正常系统启动所需的上下文与窗口令牌类型。
import android.os.Looper; // 两层钩子及入口均只接受主线程。
import android.os.Process; // 确认真实组件属于当前进程的应用 UID。
import java.lang.reflect.Field; // 只读来源窗口和 ActivityThread 的系统 Instrumentation 字段。
import java.lang.reflect.Method; // 逐个核验系统方法与对应挂钩回执。
import java.util.HashMap; // 部分安装失败时保留已成功的保护，不重复挂钩。
import java.util.Map; // 按完整方法签名记录创建与启动保护。
import java.util.Set; // 核对模块 Intent 中唯一允许的类别。
import de.robv.android.xposed.XC_MethodHook; // 在原始创建方法执行前设置拒绝或模块结果。
import de.robv.android.xposed.XposedBridge; // 注册保护，并在完整验证后显式执行系统原启动方法。

final class ClientWindowRouting { // 真实声明仅供系统解析，原生载体对象不属于模块的允许创建结果。
    private static final ComponentName CARRIER_COMPONENT = new ComponentName(ClientLaunchPolicy.PACKAGE, ClientLaunchPolicy.CARRIER); // ATMS 接收真实已声明组件，不再接收虚拟类名。
    private static final String REFUSED = "暂时无法打开 TOT 独立外观：运行条件未通过校验。"; // 固定拒绝可供用户理解，不包含导航参数或宿主异常。
    private static final Map<Method, XC_MethodHook.Unhook> guards = new HashMap<>(); // 安装线程串行维护每个方法的真实成功回执。
    private static volatile boolean installed; // 仅表示全部目标方法已获回执，不等同于运行时不会被其他模块干预。
    private static Application host; // 仅持有应用上下文，不缓存窗口、Intent、账号或业务对象。
    private static Method creationMethod; // 只有标准加载器创建重载允许返回 TOT 窗口。
    private static Method launchMethod; // 只有普通 Activity 无结果启动重载可以执行系统原方法。

    private ClientWindowRouting() {} // 不允许外部构造选路器或替换保护状态。

    static synchronized void install(Application app) { // 仍由 TotEntry 的包、进程和版本前置检查调用。
        if (installed || app == null || !ClientLaunchPolicy.PACKAGE.equals(app.getPackageName())) return; // 不重复安装，也不处理其他应用。
        try { // 方法解析失败保持安装状态关闭，运行时核验不使用发布常量。
            creationMethod = Instrumentation.class.getDeclaredMethod("newActivity", ClassLoader.class, String.class, Intent.class); // 定位 API 26 至 35 的标准 Activity 创建签名。
            launchMethod = Instrumentation.class.getDeclaredMethod("execStartActivity", Context.class, IBinder.class, IBinder.class, Activity.class, Intent.class, int.class, Bundle.class); // 仅为来源 Activity 的普通启动提供候选允许路径。
            int creations = 0; // 统计当前系统实际声明的创建重载，而非假定一个回执已经覆盖全部。
            int launches = 0; // 统计单启动、多启动及 AsUser、AsCaller、FromAppTask 等实际启动重载。
            boolean complete = true; // 任一方法失败都禁止将部分注册报告成完整安装。
            for (Method method : Instrumentation.class.getDeclaredMethods()) { // 只枚举系统 Instrumentation，不扫描宿主实现或业务对象。
                boolean creation = "newActivity".equals(method.getName()); // 两个创建重载均受保护，非标准重载只拒绝模块请求。
                if (!creation && !method.getName().startsWith("execStartActivit")) continue; // 同时保护 execStartActivity 与 execStartActivities 方法族，不放过数组启动。
                if (creation) creations++; else launches++; // 将每个待保护的真实重载计入验收数量。
                if (guards.containsKey(method)) continue; // 部分失败后的重装复用已取得的回执。
                try { // 每个注册独立失败，后续保护仍继续安装。
                    XC_MethodHook.Unhook receipt = XposedBridge.hookMethod(method, new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) { // 模块身份判断在输入验证之前执行。
                        @Override // 没有模块标识且身份可读的调用不更改任何参数、结果或异常。
                        protected void beforeHookedMethod(MethodHookParam hook) { // 回调内部捕获验证与构造异常，避免 Xposed 恢复原生执行。
                            if (creation) guardCreation(hook); else guardLaunch(hook); // 每类钩子自行先设置固定拒绝结果。
                        }
                    });
                    if (receipt == null || !method.equals(receipt.getHookedMethod())) complete = false; // 空回执或签名不符不能计作有效保护。
                    else guards.put(method, receipt); // 成功后立即保留，后续方法失败也不卸除当前拒绝保护。
                } catch (Throwable failure) { // 一次挂钩失败不撤除其余已成功的方法保护。
                    complete = false; // 整体安装失败，入口保持关闭。
                }
            }
            host = app; // 先发布验证所需的应用上下文，再通过 volatile 发布完整安装状态。
            installed = complete && creations > 0 && launches > 0 && guards.containsKey(creationMethod) && guards.containsKey(launchMethod); // 遍历中的全部重载与两个允许签名均须真实取得回执。
            diagnostic(installed ? "独立外观创建与单项、多项启动保护已注册；入口将按实际运行条件核验。" : "独立外观保护回执不完整；入口保持关闭。"); // 注册成功仅允许进入运行时核验，不表示窗口已经显示。
        } catch (Throwable failure) { // 解析、链接或环境异常均不开放入口。
            installed = false; // 保留已有保护回执，后续只补缺失注册。
            diagnostic("独立外观系统方法解析失败；入口保持关闭。"); // 只记录固定阶段，不输出异常原文。
        }
    }

    static boolean ready() { // 设置入口根据当前保护、真实载体和系统 Instrumentation 决定是否可请求启动。
        try { // PackageManager 与隐藏框架字段不可用时只关闭独立入口。
            if (!installed || host == null || !mainThread()) return false; // 尚未完整安装或不在界面线程时不查询载体。
            Intent request = new Intent(ClientLaunchPolicy.ACTION).addCategory(ClientLaunchPolicy.MARKER).setComponent(CARRIER_COMPONENT).setPackage(ClientLaunchPolicy.PACKAGE); // 用与点击入口相同的纯配置请求核验实际解析结果。
            boolean usable = validRequest(ClientLaunchPolicy.CARRIER, request, host.getClassLoader()); // 不用常量审批替代当前进程、加载器、组件和 Instrumentation 检查。
            if (!usable) diagnostic("独立外观运行条件未通过校验；独立入口未开放。"); // 返回 false 前给出固定可读诊断，不输出环境细节。
            return usable; // 就绪只表示允许尝试普通系统启动，不代表已经显示窗口。
        } catch (Throwable failure) { // 反射、系统查询或链接失败不能开放入口。
            diagnostic("独立外观运行环境无法核验；独立入口未开放。"); // 不记录系统异常原文或宿主输入。
            return false; // 不修改宿主对象或伪造查询结果补齐条件。
        }
    }

    static boolean open(Activity owner) { // 只响应已校验 TIM 设置页中的明确点击。
        try { // 所有查询和启动异常均在本入口结束，不兑换原生页面。
            if (!ready() || !mainThread() || !ownerMatches(owner, null)) throw new ActivityNotFoundException(REFUSED); // 来源与当前系统 Instrumentation 不一致时明确拒绝，不发启动请求。
            Intent request = new Intent(ClientLaunchPolicy.ACTION).addCategory(ClientLaunchPolicy.MARKER).setComponent(CARRIER_COMPONENT).setPackage(ClientLaunchPolicy.PACKAGE); // 仅使用真实组件、模块动作与独立类别，不带 extras 或栈标志。
            if (!validRequest(ClientLaunchPolicy.CARRIER, request, owner.getClassLoader())) throw new ActivityNotFoundException(REFUSED); // 点击时重验真实声明和输入，失配统一交给固定失败提示。
            owner.startActivity(request); // 按 Android 正常入口经过启动钩子及系统 Activity 解析。
            return true; // 只代表调用正常返回，不代表系统监视器未阻止启动或窗口已经显示。
        } catch (Throwable failure) { // 失败后不重试、不打开原生载体或旧设置页。
            diagnostic("独立外观启动条件或系统调用未通过；未执行备用页面启动。"); // 固定诊断不包含宿主参数，调用方继续显示已有失败提示。
            return false; // 交由既有设置入口提示失败。
        }
    }

    private static void guardCreation(XC_MethodHook.MethodHookParam hook) { // 在任何原生载体构造或 AppComponentFactory 调用之前执行。
        String loaded = hook.args.length > 1 && hook.args[1] instanceof String name ? name : null; // 标准重载只读取类名，不加载宿主类。
        if (hook.args.length > 0 && hook.args[0] instanceof Class<?> type) loaded = type.getName(); // 单元测试用途的旧创建重载同样识别旧虚拟类。
        if (ClientLaunchPolicy.reserved(loaded, null, null, null)) { // 旧虚拟创建类本身已经足以确认模块身份，不再依赖 Intent 解析成功。
            hook.setThrowable(new ClassNotFoundException(REFUSED)); // 先固定拒绝，禁止旧虚拟类或其失配请求继续进入任何原生构造。
            diagnostic("独立外观旧虚拟创建请求已拒绝；未调用原生构造。"); // 仅说明固定失败阶段，不打印类名参数。
            return; // 虚拟类永远不是本轮真实载体允许路径。
        }
        RequestScan scan = moduleInputs(hook.args); // 同时检查直接 Intent 和 Intent 数组，各身份 getter 失败均保留拒绝标记。
        if (scan.request == null && !scan.unreadable) return; // 可读且没有模块身份的普通 TIM 创建保持系统原行为。
        Intent request = scan.request; // 只使用本次扫描找到的模块请求，不缓存到后续生命周期。
        ClassNotFoundException denied = new ClassNotFoundException(REFUSED); // 模块或不可核验输入立即进入固定拒绝。
        hook.setThrowable(denied); // 后续任何失配或异常都不能恢复原方法及原生类构造。
        try { // 只在拒绝状态下进行会失败的输入、清单及构造检查。
            if (scan.unreadable || scan.array || scan.count != 1 || !ready() || !creationMethod.equals(hook.method) || hook.thisObject == null || hook.thisObject != currentInstrumentation()) return; // 不可读、多请求、非标准重载或非当前精确系统对象均维持拒绝。
            if (hook.args.length != 3 || !(hook.args[0] instanceof ClassLoader loader) || hook.args[2] != request || !validRequest(loaded, request, loader)) return; // 创建与重建都重新核验唯一原始 Intent 和宿主加载器，不借旧窗口或一次性票据放行。
            Activity result = new ClientWindow(true); // 直接构造 TOT 外观 Activity，完全不调用宿主工厂或载体构造器。
            hook.setResult(result); // 只有 TOT 对象构造成功才用结果替换预设异常。
            diagnostic("独立外观已前置创建 TOT Activity；等待系统 attach 与生命周期。"); // 构造成功不冒充首帧或真机验收。
        } catch (Throwable failure) { // 包括解析、链接、构造及运行时异常，均留在受控拒绝路径。
            hook.setThrowable(denied); // 再次确认固定拒绝，不调用原始 newActivity。
        } finally { // 早返回和异常共享诊断，不遗漏普通校验失败。
            if (hook.getThrowable() != null) diagnostic("独立外观创建输入或运行环境无法核验；未调用原生载体构造。"); // 仅在仍处拒绝状态时报告固定原因，不泄漏宿主输入。
        }
    }

    private static void guardLaunch(XC_MethodHook.MethodHookParam hook) { // 在系统启动 Binder 请求发出前识别模块专用 Intent。
        RequestScan scan = moduleInputs(hook.args); // 遍历所有直接 Intent 与 Intent 数组，不能只看第一项或命中即停止。
        if (scan.request == null && !scan.unreadable) return; // 可读且没有模块身份的普通 TIM 单项及批量导航完全保留。
        Intent request = scan.request; // 模块身份与扫描失败状态分别保留，失败不能被后续 getter 覆盖。
        ActivityNotFoundException denied = new ActivityNotFoundException(REFUSED); // 识别后先准备固定拒绝异常，再进行任何放行验证。
        hook.setThrowable(denied); // 即使验证代码抛出异常，也不能隐式继续系统原启动。
        try { // 只有下面全部条件成立才显式进入正常系统解析。
            if (scan.unreadable || scan.array || scan.count != 1 || !ready() || !launchMethod.equals(hook.method) || hook.thisObject == null || hook.thisObject != currentInstrumentation()) return; // 含模块身份的整批启动及 AsUser、AsCaller、FromAppTask 等非标准入口一律在原方法前拒绝。
            if (hook.args.length != 7 || !(hook.args[0] instanceof Activity owner) || hook.args[3] != owner || hook.args[4] != request) return; // 来源、目标与唯一 Intent 必须是普通 Activity 启动的同一组对象。
            if (!(hook.args[1] instanceof IBinder) || !(hook.args[2] instanceof IBinder) || !(hook.args[5] instanceof Integer code) || code != -1 || hook.args[6] != null) return; // 不支持无令牌、结果请求或带 options 的变体。
            if (!ownerMatches(owner, hook.thisObject) || !validRequest(ClientLaunchPolicy.CARRIER, request, owner.getClassLoader())) return; // 载体清单、来源加载器、实际 Instrumentation 和纯输入逐项重验。
            Object result = XposedBridge.invokeOriginalMethod(hook.method, hook.thisObject, hook.args); // 显式执行原方法保留 Android 权限与 ActivityInfo 解析；清空 throwable 不会恢复原方法。
            if (result != null) return; // 同步拦截结果不能被报告成真实窗口启动，仍返回固定拒绝。
            hook.setResult(null); // 系统原启动正常返回后才替换拒绝结果，不把异步创建当成已验收。
        } catch (Throwable failure) { // 包括系统解析拒绝和反射调用异常，均不再次调用原方法。
            hook.setThrowable(denied); // 固定拒绝保留，不回退原生窗口或其他启动形式。
        } finally { // 整批拒绝、条件失配和系统异常都给出可读固定诊断。
            if (hook.getThrowable() != null) diagnostic("独立外观启动输入或系统环境未通过校验；整次请求已拒绝，不启动备用页面。"); // 不输出 Intent、组件参数或异常原文。
        }
    }

    private static final class RequestScan { // 扫描结果只活在当前钩子栈中，不持有跨窗口状态。
        Intent request; // 保存第一个有模块身份的请求，供标准单启动核对参数身份。
        int count; // 统计所有非空 Intent，防止同时混入第二个请求。
        boolean array; // 任何 Intent 数组均属于禁止放行的批量入口。
        boolean unreadable; // 任一身份 getter 失败永久标记本次不可核验。
    }

    private static RequestScan moduleInputs(Object[] arguments) { // 身份检查不解析 extras，不读取宿主字段或其他容器。
        RequestScan scan = new RequestScan(); // 每次调用独立收集模块身份与失败状态。
        if (arguments == null) { // 非法的参数数组不能被当作无模块身份。
            scan.unreadable = true; // 将缺失参数交给调用层固定拒绝。
            return scan; // 不继续访问空数组。
        }
        for (Object argument : arguments) { // 扫完全部参数，命中一个模块请求后仍检查剩余项。
            if (argument instanceof Intent request) inspect(request, scan); // 直接请求同样接受三种独立身份检查。
            if (argument instanceof Intent[] requests) { // 多启动使用的真实数组也纳入身份识别。
                scan.array = true; // 即使数组只有一项也不能冒充标准单启动。
                for (Intent request : requests) if (request != null) inspect(request, scan); // 任意位置命中或不可读都将拒绝整批，不执行已扫描的普通项。
            }
        }
        return scan; // 普通可读请求保持 request 为空，调用层不会接管。
    }

    private static void inspect(Intent request, RequestScan scan) { // getter 独立捕获失败，前一项异常不能阻止后一项识别模块身份。
        scan.count++; // 同时统计普通与模块请求，不只统计命中项。
        boolean marked = false; // 每个请求独立判断动作、类别与旧虚拟组件。
        try { marked |= ClientLaunchPolicy.reserved(null, null, null, request.getAction(), false); } catch (Throwable failure) { scan.unreadable = true; } // 动作读取失败仍继续检查类别，但整次调用不能再获放行。
        try { marked |= ClientLaunchPolicy.reserved(null, null, null, null, request.hasCategory(ClientLaunchPolicy.MARKER)); } catch (Throwable failure) { scan.unreadable = true; } // 类别独立于动作识别，异常不会交回原生方法。
        try { // 组件读取失败不能抹去前面已经发现的模块身份。
            ComponentName component = request.getComponent(); // 不为识别身份解包 extras 或加载任何宿主类。
            marked |= component != null && ClientLaunchPolicy.reserved(null, component.getPackageName(), component.getClassName(), null); // 旧虚拟组件只负责识别拒绝，不作为可启动载体。
        } catch (Throwable failure) { // 所有组件 getter 相关异常都留在本次扫描结果中。
            scan.unreadable = true; // 即使没有读出动作或类别，也不能猜成普通 TIM 请求继续执行。
        }
        if (marked && scan.request == null) scan.request = request; // 保留首次模块请求，后续项只累积计数和失败状态。
    }

    private static boolean validRequest(String loaded, Intent request, ClassLoader loader) throws ReflectiveOperationException, PackageManager.NameNotFoundException { // 启动与创建分别调用同一严格规则，不共享一次性豁免。
        if (host == null || request == null || loader == null || loader != host.getClassLoader()) return false; // 缺失或不同宿主加载器均不能放行。
        if (request.getClass() != Intent.class) return false; // 只接受精确平台 Intent，禁止子类在多次 getter 间切换输入含义。
        ComponentName component = request.getComponent(); // 已经识别并拒绝后才进行完整显式目标核对。
        if (component == null) return false; // 专用动作没有组件时也不能作为隐式启动放行。
        Set<String> categories = request.getCategories(); // 类别仅用于保留模块身份，不承载业务数据。
        boolean extraInput = request.getExtras() != null || request.getData() != null || request.getType() != null || request.getSelector() != null || request.getClipData() != null || request.getSourceBounds() != null || request.getFlags() != 0; // 任何 extras（包括空 Bundle）、数据、转发、选择器或栈标志都拒绝。
        extraInput |= categories == null || categories.size() != 1 || !categories.contains(ClientLaunchPolicy.MARKER); // 允许路径必须同时保留唯一模块类别，身份缺失只拒绝。
        if (Build.VERSION.SDK_INT >= 29 && request.getIdentifier() != null) extraInput = true; // 新版系统的额外 Intent 标识也不能改变解析含义。
        if (!ClientLaunchPolicy.appearance(loaded, component.getPackageName(), component.getClassName(), request.getPackage(), request.getAction(), true, extraInput)) return false; // 类名、包、组件、动作和纯输入必须全部精确匹配。
        String processName = Build.VERSION.SDK_INT >= 28 ? Application.getProcessName() : (String) Class.forName("android.app.ActivityThread", false, Application.class.getClassLoader()).getDeclaredMethod("currentProcessName").invoke(null); // 旧版仅只读系统当前进程名，不读取宿主业务状态。
        if (!ClientLaunchPolicy.PACKAGE.equals(processName)) return false; // 主进程约定在每次创建和启动时重新核对。
        PackageManager manager = host.getPackageManager(); // 只使用宿主真实的系统包管理入口。
        ActivityInfo declared = manager.getActivityInfo(CARRIER_COMPONENT, PackageManager.MATCH_DISABLED_COMPONENTS); // 包含禁用声明，避免把不可用组件误判成可用。
        ResolveInfo resolved = manager.resolveActivity(request, 0); // 显式 Intent 必须正常解析，不伪造 ActivityInfo 或绕过系统解析。
        boolean carrierUsable = validInfo(declared) && resolved != null && validInfo(resolved.activityInfo) && enabled(manager.getComponentEnabledSetting(CARRIER_COMPONENT)) && enabled(manager.getApplicationEnabledSetting(ClientLaunchPolicy.PACKAGE)); // 保留原有清单、实际解析和运行时启用状态检查，将实际结果交给最终生产门禁。
        boolean runtimeApproved = currentInstrumentation() != null; // 审批位来自当前进程的精确系统对象核验，不再来自永假发布常量。
        return ClientLaunchPolicy.transition(loaded, component.getPackageName(), component.getClassName(), request.getPackage(), request.getAction(), loader == host.getClassLoader(), extraInput, installed, runtimeApproved, mainThread(), carrierUsable); // 将实际保护、环境、线程及载体结果交给既有纯 Java 合同，不改变测试调用签名。
    }

    private static boolean validInfo(ActivityInfo info) { // 每次只读核对 PackageManager 返回的真实声明。
        if (info == null || info.applicationInfo == null) return false; // 不完整的 ActivityInfo 不能补默认值继续启动。
        return ClientLaunchPolicy.carrier(info.packageName, info.name, info.processName, info.enabled && info.applicationInfo.enabled, info.exported, info.targetActivity != null, info.launchMode == ActivityInfo.LAUNCH_MULTIPLE) // 精确要求同包、主进程、启用、私有、非别名与标准多实例。
                && ClientLaunchPolicy.PACKAGE.equals(info.applicationInfo.packageName) && info.applicationInfo.uid == Process.myUid() && info.documentLaunchMode == ActivityInfo.DOCUMENT_LAUNCH_NONE; // 同一应用 UID 且没有文档复用语义，禁止绕到旧原生实例。
    }

    private static boolean enabled(int setting) { // 显式禁用状态不能被清单中的 enabled 值掩盖。
        return setting == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT || setting == PackageManager.COMPONENT_ENABLED_STATE_ENABLED; // 只接受沿用清单或明确启用两种状态。
    }

    private static boolean ownerMatches(Activity owner, Object instrumentation) throws ReflectiveOperationException { // 来源限制只用于启动，系统重建不会依赖已销毁的旧 Activity。
        if (owner == null || host == null || owner.isFinishing() || owner.isDestroyed() || owner.getApplication() != host || owner.getClassLoader() != host.getClassLoader()) return false; // 旧窗口、异应用和异加载器均拒绝。
        if (!ClientLaunchPolicy.PACKAGE.equals(owner.getPackageName()) || !ClientLaunchPolicy.CARRIER.equals(owner.getClass().getName())) return false; // 来源仍精确限定为既有 TIM 设置载体。
        Field field = Activity.class.getDeclaredField("mInstrumentation"); // 只读取框架固定字段，防止来源窗口使用覆盖创建方法的自定义 Instrumentation。
        field.setAccessible(true); // 字段不可访问时由调用层保持拒绝，不猜测或替换对象。
        Object actual = field.get(owner); // 不改字段，不改变宿主 Instrumentation。
        Instrumentation current = currentInstrumentation(); // 来源保存的对象必须与 ActivityThread 此刻实际使用的对象相同。
        return current != null && actual == current && (instrumentation == null || current == instrumentation); // 启动前及钩子内分别核对来源、线程对象与实际接收者的同一身份。
    }

    private static Instrumentation currentInstrumentation() throws ReflectiveOperationException { // 只读框架当前对象，不按历史缓存或类名相似性批准启动。
        Class<?> type = Class.forName("android.app.ActivityThread", false, Application.class.getClassLoader()); // 从平台加载器取得真正的 ActivityThread 类型。
        Method currentThread = type.getDeclaredMethod("currentActivityThread"); // 定位当前进程的真实框架线程入口。
        currentThread.setAccessible(true); // 访问受限时抛回上层固定拒绝，不改系统字段。
        Object thread = currentThread.invoke(null); // 不创建 ActivityThread，不触碰其他进程。
        Method currentApplication = type.getDeclaredMethod("currentApplication"); // 独立核对本进程应用对象而非只信任包名。
        currentApplication.setAccessible(true); // 系统不允许读取时不能补造环境。
        if (thread == null || host == null || currentApplication.invoke(null) != host) return null; // 应用或线程身份无法确认时不开放路由。
        Field field = type.getDeclaredField("mInstrumentation"); // 创建链实际使用的是 ActivityThread 当前字段，不是旧 Activity 的缓存。
        field.setAccessible(true); // 仅读取，拒绝替换或包装系统 Instrumentation。
        Object actual = field.get(thread); // 每次放行重新获取，避免其他模块替换后仍沿用旧批准。
        return actual != null && actual.getClass() == Instrumentation.class ? (Instrumentation) actual : null; // 精确基类才具备已挂钩的方法集合，自定义子类即使同名也拒绝。
    }

    private static boolean mainThread() { // 安装回执之外独立校验当前线程。
        return Looper.getMainLooper() != null && Looper.myLooper() == Looper.getMainLooper(); // 未建立主 Looper 或后台线程均拒绝。
    }

    private static void diagnostic(String message) { // 诊断失败不能抛回 Xposed 导致钩子状态被恢复。
        try { TotEntry.log(message); } catch (Throwable ignored) {} // 只记录调用点给出的固定文本，不接触宿主异常与用户数据。
    }
}
