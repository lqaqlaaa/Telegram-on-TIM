package io.github.lqaqlaaa.tot; // 只给已适配 TIM 主进程安装窄范围的独立设置入口。

import android.app.Activity; // 从 TIM 内部设置的确切窗口发起打开动作。
import android.app.Application; // 用已校验的同一宿主上下文核对清单。
import android.app.Instrumentation; // 使用 Android 创建 Activity 前的公开方法签名。
import android.content.ComponentName; // 显式限定用途承载窗口，不交给隐式解析。
import android.content.Intent; // 仅传模块定义的无数据动作。
import android.content.pm.ActivityInfo; // 读取启动模式、导出状态与绑定进程。
import android.content.pm.PackageManager; // 查询本应用的公开 Activity 声明，不改变声明或权限。
import android.os.Looper; // 所有窗口调用只接受主线程。
import de.robv.android.xposed.XC_MethodHook; // 在限定入口原 Java 对象创建前替换结果。
import de.robv.android.xposed.XposedBridge; // 在已成功加载的模块进程内绑定框架回调。

final class ClientWindowRouting { // 未获得真实注册回执前，不允许旧设置发起新窗口。
    private static final ComponentName CARRIER = new ComponentName(ClientLaunchPolicy.PACKAGE, ClientLaunchPolicy.CARRIER); // 只有一个已知的同包组件可选。
    private static final boolean HOST_TRANSITION_APPROVED = false; // 未证实对宿主的代建不会漏到原版；不随本阶段包开放这条路径。
    private static volatile boolean installed; // 只在注册成功后发布，不把读取清单等同于可进入。

    private ClientWindowRouting() {} // 不缓存 Activity、账号、Intent 或用户数据。

    static synchronized void install(Application app) { // 由 TotEntry 在匹配包、进程和版本后调用。
        if (!HOST_TRANSITION_APPROVED) { // 当前候选的原生构造退回风险没有排除，先拒绝整个新启动路径。
            TotEntry.log("独立外观尚未开放；未注册独立窗口接管。" ); // 不把源码、清单或云构建当成窗口已经可用。
            return; // 不安装回调，也不使设置页误发宿主窗口启动请求。
        }
        if (installed) return; // 已有回调无需重复安装。
        try { // 组件声明、框架方法和回执的失败均保持启动入口关闭。
            if (!usable(app.getPackageManager())) { // 只允许私有、同进程且不会重用旧 Java 实例的声明。
                TotEntry.log("独立外观入口未启用：窗口声明与预期不符。"); // 仅记入口状态，不输出任何路由附加参数。
                return; // 无法确认时不试用其他组件或改变其权限。
            }
            ClassLoader loader = app.getClassLoader(); // 固定当前 TIM 进程的类加载器标识。
            XC_MethodHook.Unhook handle = XposedBridge.hookMethod(Instrumentation.class.getDeclaredMethod("newActivity", ClassLoader.class, String.class, Intent.class), new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) { // 仅监听已知的系统实例化方法，不改局部 UI。
                @Override // 在 Android 调用宿主的构造函数之前检查路径。
                protected void beforeHookedMethod(MethodHookParam hook) { // 非目标窗口一律按原系统流程创建。
                    if (hook.args[0] != loader || !(hook.args[2] instanceof Intent request)) return; // 类加载器或参数不符时不读 Intent。
                    if (!ClientLaunchPolicy.ACTION.equals(request.getAction())) return; // 普通 TIM 导航不取组件、分类或数据。
                    ComponentName component = request.getComponent(); // 读取这次明确指定的承载组件。
                    if (component == null) return; // 从不按字符串预测隐式路由。
                    boolean other = request.getData() != null || request.getSelector() != null || request.getClipData() != null || request.getCategories() != null || request.getExtras() != null; // 专用入口不允许携带会话、URI、选择器、附件或类别。
                    if (!ClientLaunchPolicy.appearance((String) hook.args[1], component.getPackageName(), component.getClassName(), request.getPackage(), request.getAction(), true, other)) return; // 一次核对所有允许条件，不修改传入数据。
                    hook.setResult(new ClientWindow(true)); // 直接交付 TOT 的 Activity 实例，不创建本次对应的 TIM Activity。
                }
            });
            installed = handle != null; // 仅以框架返回的解绑句柄认定注册成功。
            TotEntry.log(installed ? "独立外观入口已注册，等待从 TIM 设置主动打开。" : "独立外观入口注册未取得回执。" ); // 注册不等同于已显示或首帧通过。
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException | RuntimeException | LinkageError error) { // 框架不兼容时不尝试改用更广的入口。
            TotEntry.log("独立外观入口注册失败：" + error.getClass().getSimpleName()); // 不公开宿主异常文本或应用数据。
        }
    }

    static boolean ready() { // 旧设置只在独立入口回答已注册时提供按钮。
        return installed; // 不因为按钮存在就报告页面可用。
    }

    static boolean open(Activity owner) { // 仅响应已验证的 TIM 设置界面上的用户点击。
        if (!installed || owner == null || Looper.myLooper() != Looper.getMainLooper() || owner.isFinishing() || owner.isDestroyed()) return false; // 不从后台、旧窗口或已损坏的入口打开。
        if (!ClientLaunchPolicy.PACKAGE.equals(owner.getPackageName()) || !ClientLaunchPolicy.CARRIER.equals(owner.getClass().getName())) return false; // 不准其他窗口用无数据动作调用承载组件。
        try { // 开窗前再次核对组件声明，避免组件被停用后尝试启动。
            if (!usable(owner.getPackageManager())) return false; // 失败原路返回，由当前打开动作明确显示未能进入。
            Intent request = new Intent(ClientLaunchPolicy.ACTION).setComponent(CARRIER).setPackage(ClientLaunchPolicy.PACKAGE); // 同时固定包和组件，不传会话或设置数据。
            owner.startActivity(request); // 由 Android 正常创建同包窗口，不放弃正在编辑的设置页的任务历史。
            return true; // 只表示系统接受打开请求，不声称界面完成绘制。
        } catch (PackageManager.NameNotFoundException | RuntimeException | LinkageError error) { // 拒绝时不另行打开旧版页面作为结果。
            TotEntry.log("独立外观启动失败：" + error.getClass().getSimpleName()); // 仅报告固定阶段与异常类别。
            return false; // 通知原按钮真实失败，不自动重试。
        }
    }

    @SuppressWarnings("deprecation") // 兼容 Android 8–12 使用的整型查询标志。
    private static boolean usable(PackageManager manager) throws PackageManager.NameNotFoundException { // 使用系统真实清单而非猜测组件属性。
        ActivityInfo info = manager.getActivityInfo(CARRIER, 0); // 常规查询不包含禁用组件。
        return ClientLaunchPolicy.carrier(info.packageName, info.name, info.processName, info.enabled, info.exported, info.targetActivity != null, info.launchMode == ActivityInfo.LAUNCH_MULTIPLE); // 将清单真实字段交给同一个纯生产判断。
    }
}
