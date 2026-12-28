package io.github.lqaqlaaa.tot; // 公开入口名与 assets/xposed_init 的唯一一行对应。

import android.app.Application; // 在目标应用取得上下文后再查询实际版本。
import android.content.Context; // 接收宿主上下文并读取模块自己的旧配置。
import android.content.pm.PackageInfo; // 读取当前宿主自己的公开版本信息。
import android.os.Build; // 兼容 Android 8 的旧版本号和 Android 9 起的长版本号。
import java.io.File; // 仅在宿主主进程启动时选定模块的私有配置位置。
import java.util.concurrent.atomic.AtomicBoolean; // 防止重复上下文初始化导致多次注册。
import de.robv.android.xposed.IXposedHookLoadPackage; // 使用兼容传统模块的包加载契约。
import de.robv.android.xposed.XC_MethodHook; // 在应用绑定上下文后注册模块自己的窗口入口。
import de.robv.android.xposed.XposedBridge; // 向框架输出不含用户内容的固定阶段诊断。
import de.robv.android.xposed.XposedHelpers; // 精确定位目标进程的应用初始化时点。
import de.robv.android.xposed.callbacks.XC_LoadPackage; // 从框架取得本次加载的包名及进程名。

public final class TotEntry implements IXposedHookLoadPackage { // 框架通过公开无参构造加载该类。
    private final AtomicBoolean started = new AtomicBoolean(); // 每个目标进程只读取一次配置。

    @Override // 实现框架的包加载通知。
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam target) { // 先过滤作用域，避免在其他应用中读取偏好。
        if (!TotConfig.isTarget(target.packageName, target.processName)) return; // 直接放行其他包和 TIM 辅助进程。
        if (!started.compareAndSet(false, true)) return; // 拦住同进程内重复发出的加载通知。
        try { // 隔离框架初始化失败，不阻止 TIM 启动。
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, new XC_MethodHook() { // 在当前进程等待实际宿主上下文。
                @Override // 使用后置事件，不干预应用的原始初始化过程。
                protected void afterHookedMethod(MethodHookParam param) throws Throwable { // 取得已绑定的上下文并一次性安装适配器。
                    if (param.hasThrowable()) return; // 透传原有的初始化失败。
                    if (!(param.thisObject instanceof Application app)) return; // 只在已完成 attach 的宿主 Application 注册生命周期。
                    if (!target.packageName.equals(app.getPackageName())) return; // 不为同一进程中的其他包装配界面。
                    if (!attached.compareAndSet(false, true)) return; // 避免多个 Application 对象重复安装。
                    try { // 局部处理目标版本不符、窗口入口变化或框架不兼容。
                        install(app); // 只在第一个匹配的应用上下文中完成适配。
                    } catch (Exception | LinkageError error) { // 将常规反射和接口链接失败限制在模块内。
                        log("自有界面初始化中止，检查 TIM 版本和框架：" + error.getClass().getSimpleName()); // 不打印可能包含用户内容的异常详情。
                    }
                }
                private final AtomicBoolean attached = new AtomicBoolean(); // 本次启动的安装闸门与包加载闸门分离。
            });
            log("已加载 TOT，等待 TIM 绑定上下文后读取配置。"); // 尚未装配窗口入口，不提前报告界面已接管。
        } catch (NoSuchMethodError error) { // 先捕获缺失方法，再由下方 LinkageError 处理其余链接问题。
            log("当前系统缺少所需的应用初始化接口。"); // 不尝试更广泛的接口替代。
        } catch (RuntimeException | LinkageError | XposedHelpers.ClassNotFoundError error) { // 配置或初始化接口不可用时不中断启动。
            log("初始化失败，检查 LSPosed 兼容接口：" + error.getClass().getSimpleName()); // 只记录错误类别。
        }
    }

    private static File appearanceFile(Application app) { // 统一由已确认的宿主 Application 解析私有文件位置。
        try { // 目录暂不可用时不能阻止设置入口出现。
            File dir = app.getNoBackupFilesDir(); // 使用 TIM 自己的持久私有目录，不随缓存清理或备份迁移。
            return dir == null ? null : new File(dir, TotConfig.PREFS + ".bin"); // 目录不可用时不拼相对路径，不回落到其他位置。
        } catch (RuntimeException unavailable) { // 宿主目录访问异常交给配置状态统一说明。
            return null; // 保持默认关闭，不能宣称已读取或保存。
        }
    }

    private static void install(Application app) throws Exception { // 核实宿主版本与启动配置后，分离安装自有主路由和关闭态设置入口。
        PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0); // 仅查询宿主自己的版本，不枚举已安装应用。
        long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode; // 旧系统不调用尚不存在的长版本 API。
        if (!TotConfig.supported(info.versionName, code)) { // 防止同名但不同构建误套接口。
            log("未适配的 TIM 构建 " + code + "，仅支持 4.1.0 (4050)，已跳过。"); // 给出仅与版本有关的诊断。
            return; // 未匹配时不安装界面创建或样式回调。
        }
        AppearanceStore.Result initial = Appearance.start(appearanceFile(app), () -> app.getSharedPreferences(TotConfig.PREFS, Context.MODE_PRIVATE).getAll()); // 只在新文件缺失时读取旧模块偏好，不读取聊天数据。
        log("启动配置读取：" + (initial.verified() ? "开关已核对为" + (initial.value.enabled ? "开启。" : "关闭。") : initial.description())); // 配置核对不代表页面已接管或保存成功。
        if (!Appearance.startedEnabled()) { // 关闭状态才在原TIM设置主页保留模块自己的入口。
            ClientWindowRouting.install(app); // 关闭态仍需独立外观载体供用户重新开启。
            HostPalette.install(app.getClassLoader()); // 仅为关闭状态下的设置入口辨认宿主配色，不装聊天换肤。
            SettingsHook.install(app); // 保留用户在 TIM 自身设置中管理模块的路径。
            log("本次启动美化关闭，仅注册 TIM 设置内的 TOT 入口。"); // 不把关闭或配置读取失败说成界面已应用。
            return; // 不安装主界面接管或原生聊天样式。
        }
        ClientMainRouting.install(app); // 启用态先保护自有主页与聊天创建，不让无关外观载体失败阻断主路由。
        try { // 自有主页内设置直接挂载，独立外观载体不是其前置条件。
            ClientWindowRouting.install(app); // 保留已核实独立外观请求的保护和兼容入口。
        } catch (Exception | LinkageError error) { // 此项失败不能撤销已经装好的主入口保护。
            log("独立外观入口未就绪，自有主入口保留：" + error.getClass().getSimpleName()); // 固定说明阶段与错误类别，不输出原始异常。
        }
        log("自有界面入口已注册；真实数据状态由各页面显示，尚非全客户端或真机验收结论。"); // 提示实际范围，避免把钩子注册当成功呈现。
    }

    static void log(String status) { // 统一日志标识便于用户在管理器中筛选。
        XposedBridge.log("[TOT] " + status); // 只传固定诊断、版本码或错误类别。
    }
}
