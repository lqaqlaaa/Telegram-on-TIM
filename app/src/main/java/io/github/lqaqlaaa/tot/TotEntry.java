package io.github.lqaqlaaa.tot; // 公开入口名与 assets/xposed_init 的唯一一行对应。

import android.app.Application; // 在目标应用取得上下文后再查询实际版本。
import android.content.Context; // 匹配应用上下文与气泡工厂使用的 Android 参数。
import android.content.pm.PackageInfo; // 读取当前宿主自己的公开版本信息。
import android.graphics.drawable.Drawable; // 在注册前核对两个工厂的返回类型。
import android.os.Build; // 兼容 Android 8 的旧版本号和 Android 9 起的长版本号。
import java.lang.reflect.Method; // 只匹配已确认的两个绘制接口，不扫描业务对象。
import java.util.concurrent.atomic.AtomicBoolean; // 防止重复上下文初始化导致多次注册。
import de.robv.android.xposed.IXposedHookLoadPackage; // 使用兼容传统模块的包加载契约。
import de.robv.android.xposed.XC_MethodHook; // 在原应用完成初始化后才处理界面。
import de.robv.android.xposed.XSharedPreferences; // 只读访问本模块的共享外观开关。
import de.robv.android.xposed.XposedBridge; // 向框架注册收发绘制回调并输出分项诊断。
import de.robv.android.xposed.XposedHelpers; // 精确定位目标进程的应用初始化时点。
import de.robv.android.xposed.callbacks.XC_LoadPackage; // 从框架取得本次加载的包名及进程名。

public final class TotEntry implements IXposedHookLoadPackage { // 框架通过公开无参构造加载该类。
    private final AtomicBoolean started = new AtomicBoolean(); // 每个目标进程只读取一次配置。

    @Override // 实现框架的包加载通知。
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam target) { // 先过滤作用域，避免在其他应用中读取偏好。
        if (!TotConfig.isTarget(target.packageName, target.processName)) return; // 直接放行其他包和 TIM 辅助进程。
        if (!started.compareAndSet(false, true)) return; // 拦住同进程内重复发出的加载通知。
        try { // 隔离偏好读取与框架初始化失败，不阻止 TIM 启动。
            XSharedPreferences prefs = new XSharedPreferences(TotConfig.MODULE, TotConfig.PREFS); // 由框架定位外观配置，不拼装设备目录。
            if (!prefs.contains(TotConfig.ENABLED)) { // 首次安装未设置和共享偏好不可读时均保持关闭。
                log("未读到开关：请在 TOT 中设置经典气泡，再完全重启 TIM。"); // 指明用户可采取的动作。
                return; // 无明确授权时不注册界面回调。
            }
            if (!prefs.getBoolean(TotConfig.ENABLED, false)) { // 仅显式开启时生效。
                log("经典气泡已关闭，沿用 TIM 外观。"); // 将主动关闭与加载失败区分开。
                return; // 关闭后不参与宿主绘制。
            }
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, new XC_MethodHook() { // 在当前进程等待实际宿主上下文。
                @Override // 使用后置事件，不干预应用的原始初始化过程。
                protected void afterHookedMethod(MethodHookParam param) throws Throwable { // 取得已绑定的上下文并一次性安装适配器。
                    if (param.hasThrowable()) return; // 透传原有的初始化失败。
                    Context app = (Context) param.args[0]; // 取 attach 的上下文，不保存 Activity 引用。
                    if (!target.packageName.equals(app.getPackageName())) return; // 不为同一进程中的其他包装配界面。
                    if (!attached.compareAndSet(false, true)) return; // 避免多个 Application 对象重复安装。
                    try { // 局部处理目标版本不符、绘制接口改变或框架不兼容。
                        install(app); // 只在第一个匹配的应用上下文中完成适配。
                    } catch (Exception | LinkageError error) { // 将常规反射和接口链接失败限制在模块内。
                        log("气泡初始化中止，检查 TIM 版本和框架：" + error.getClass().getSimpleName()); // 不打印可能包含用户内容的异常详情。
                    }
                }
                private final AtomicBoolean attached = new AtomicBoolean(); // 本次启动的安装闸门与包加载闸门分离。
            });
            log("经典气泡已开启，等待 TIM 初始化。"); // 尚未匹配到绘制接口，不提前报告已应用。
        } catch (NoSuchMethodError error) { // 先捕获缺失方法，再由下方 LinkageError 处理其余链接问题。
            log("当前系统缺少所需的应用初始化接口。"); // 不尝试更广泛的接口替代。
        } catch (RuntimeException | LinkageError | XposedHelpers.ClassNotFoundError error) { // 配置或初始化接口不可用时不中断启动。
            log("初始化失败，检查 LSPosed 兼容接口：" + error.getClass().getSimpleName()); // 只记录错误类别。
        }
    }

    private static void install(Context app) throws Exception { // 校验安装版本后再解析 UI 工厂。
        PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0); // 仅查询宿主自己的版本，不枚举已安装应用。
        long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode; // 旧系统不调用尚不存在的长版本 API。
        if (!TotConfig.supported(info.versionName, code)) { // 防止同名但不同构建误套接口。
            log("未适配的 TIM 构建 " + code + "，仅支持 4.1.0 (4050)，已跳过。"); // 给出仅与版本有关的诊断。
            return; // 未匹配时完全不触碰绘制链路。
        }
        ClassLoader loader = app.getClassLoader(); // 通过宿主的类加载器解析绘制参数。
        HostPalette.install(loader); // 先解析 TIM 自己的主题开关，确保工厂和正文使用同一信号。
        Class<?> owner = loader.loadClass("com.tencent.mobileqq.aio.utils.ai"); // 仅匹配本版已核实的气泡图形工厂。
        Class<?> style = loader.loadClass("com.tencent.mobileqq.aio.msglist.holder.skin.TimBubbleStyle"); // 校验样式类型，不读取消息数据。
        try { // 普通文字绑定与工厂分开安装，某个入口不可用时仍保留另一条路径。
            TextBubbleAdapter.install(loader, owner, style); // 只在开关、主进程和版本全部匹配后解析正文控件。
        } catch (Exception | LinkageError error) { // 隔离宿主绑定签名变化，不让正文适配阻断工厂注册。
            log("普通文字接口不可用，将尝试气泡工厂：" + error.getClass().getSimpleName()); // 区分间距未生效与整个模块未加载。
        }
        try { // 行级装饰独立于文字和工厂，即使模板不匹配也保留基础气泡。
            ChatRows.install(loader, owner, style); // 在原生整行绑定收尾处理媒体、昵称、头像和时间。
        } catch (Exception | LinkageError error) { // 限制行级适配故障的影响范围。
            log("聊天行接口不可用，仍尝试基础气泡：" + error.getClass().getSimpleName()); // 不输出宿主异常内容。
        }
        try { // 两个工厂仍要求同时注册成功，避免仅装配单侧回调。
            installFactories(owner, style); // 为直接使用原生工厂的消息保留原有适配入口。
        } catch (Exception | LinkageError error) { // 不撤销已独立完成的普通文字适配。
            log("气泡工厂注册失败，普通文字状态见上方：" + error.getClass().getSimpleName()); // 只记录失败阶段和类型。
        }
    }

    private static void installFactories(Class<?> owner, Class<?> style) throws Exception { // 将工厂注册、成对启用与失败清理限制在同一方法内。
        Method incoming = owner.getDeclaredMethod("e", Context.class, style, float.class); // 精确指定接收侧签名而非依赖枚举顺序。
        Method outgoing = owner.getDeclaredMethod("g", Context.class, style, float.class); // 精确指定发送侧签名。
        if (incoming.getReturnType() != Drawable.class || outgoing.getReturnType() != Drawable.class) { // 任一侧类型不符即放弃两侧。
            log("气泡返回类型变化，跳过收发工厂。"); // 说明不生效原因。
            return; // 避免向非图形接口写入结果。
        }
        AtomicBoolean ready = new AtomicBoolean(); // 两侧都成功注册以后才允许改变显示。
        XC_MethodHook.Unhook first = XposedBridge.hookMethod(incoming, new BubbleAdapter(false, ready)); // 先注册未激活的接收侧回调。
        if (first == null) throw new IllegalStateException(); // 未取得回执时另一侧也不注册。
        try { // 如果第二个回调失败，移除首个空闲回调。
            if (XposedBridge.hookMethod(outgoing, new BubbleAdapter(true, ready)) == null) throw new IllegalStateException(); // 没有有效回执不能标记就绪。
            ready.set(true); // 原子启用两侧样式。
        } finally { // 对成功和失败两种路径做一致的清理判断。
            if (!ready.get()) first.unhook(); // 即使卸载失败，闸门也会保持关闭。
        }
        log("TIM 4.1.0 (4050) 收发工厂已就绪，等待实际绘制。"); // 实际绘制成功由各侧首次调用分别记录。
    }

    static void log(String status) { // 统一日志标识便于用户在管理器中筛选。
        XposedBridge.log("[TOT] " + status); // 只传固定诊断、版本码或错误类别。
    }
}
