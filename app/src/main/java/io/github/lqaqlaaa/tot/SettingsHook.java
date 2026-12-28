package io.github.lqaqlaaa.tot; // 与宿主入口、主题和设置对话框共享包内接口。

import android.app.Activity; // 只使用当前设置窗口的宿主打开对话框。
import android.app.Application; // 用进程内的标准生命周期回调观察页面恢复。
import android.content.res.ColorStateList; // 为设置项的按压反馈提供单色状态表。
import android.graphics.drawable.ColorDrawable; // 给入口单独绘制不透明底色。
import android.graphics.drawable.RippleDrawable; // 将点击反馈限制在新增行内。
import android.os.Bundle; // 仅用于实现生命周期签名，不读取页面状态。
import android.os.Handler; // 只在主线程排队，允许按任务身份取消旧回调。
import android.os.Looper; // 明确选择宿主界面线程的消息队列。
import android.view.Gravity; // 把入口固定在设置页底部而不是标题栏上。
import android.view.View; // 核对宿主控件的类型、位置和窗口归属。
import android.view.ViewGroup; // 复用系统布局尺寸常量。
import android.view.WindowInsets; // 按实际窗口底部安全区避开系统导航。
import android.widget.Button; // 使用有按钮语义和键盘焦点的原生入口。
import android.widget.FrameLayout; // 匹配 TIM 设置片段的直接根布局。
import java.lang.ref.WeakReference; // 等待片段恢复时不强持有活动。
import java.util.WeakHashMap; // 按活动隔离多窗口中各自的恢复轮次。

final class SettingsHook implements Application.ActivityLifecycleCallbacks { // 只在受支持的 TIM 主进程注册，不持有任何页面实例。
    private static final String HOST = "com.tencent.mobileqq.activity.QPublicFragmentActivity"; // 4050 的 SettingApiImpl.startMainSettingPage 经三参数 start 启动此容器。
    private static final String MAIN = "com.tencent.mobileqq.setting.main.MainSettingFragment"; // 同一容器也承载子页，必须再核实当前片段。
    private static final String LIST = "com.tencent.mobileqq.setting.widget.SettingOverScrollRecyclerView"; // 仅认可 r/i/tk.xml 中的原生设置列表。
    private static final String BAR = "com.tencent.biz.qui.quisecnavbar.QUISecNavBar"; // 标题及返回区域只作位置校验，保留宿主操作。
    private static final int LIST_ID = 0x72010005; // 4050 的 qq_setting_impl:id/bhp，tk.xml 与 BaseSettingFragment.F6 一致。
    private static final int BAR_ID = 0x72010006; // 同一布局的 id/bhq，只校验导航栏，不改返回操作。
    private static final int SHIELD_ID = 0x72010007; // 同一布局的 id/bhu，保留标题栏触摸保护区。
    private static final int RETRIES = 5; // 首查之后最多再等 32、64、128、256 和 512 毫秒。
    private static final int LAYOUT_LIMIT = 3; // 未排好时最多请求三次重排，避免持续刷新宿主。
    private final Handler main = new Handler(Looper.getMainLooper()); // 让检查和清理都离开当前布局遍历执行。
    private final WeakHashMap<Activity, Probe> sessions = new WeakHashMap<>(); // 每个活动仅保留最近一次恢复的弱引用任务。
    private static boolean installed; // 在类锁内记录注册成功状态，避免多次监听同一进程。

    private SettingsHook() {} // 只允许安装方法构造无页面状态的回调对象。

    static void install(Application app) { // TotEntry 已校验包名、进程和版本，此处不依赖外观开关。
        synchronized (SettingsHook.class) { // 串行检查与注册，避免重复回调同时通过。
            if (installed) return; // 已成功安装时保持原来的监听器。
            app.registerActivityLifecycleCallbacks(new SettingsHook()); // 注册异常交由 TotEntry 处理，不能把失败标为就绪。
            installed = true; // 只有系统接受回调后才置位。
        }
        TotEntry.log("已监听 TIM 设置主页，等待页面恢复。"); // 区分回调注册成功与入口实际显示。
    }

    @Override // 每次恢复建立独立的有限检查轮次，不延用上次剩余的任务。
    public void onActivityResumed(Activity host) { // 不读取页面标题、意图参数或业务数据。
        if (!HOST.equals(host.getClass().getName())) return; // 其他活动不进入检查队列。
        cancel(host); // 先取消旧轮次，避免快速往返后重复排队。
        Probe probe = new Probe(host); // 为这个窗口单独计数，分屏时不互相取消。
        sessions.put(host, probe); // 发布本轮身份，旧回调即使已出队也不能继续操作。
        main.post(probe); // 等本次恢复回调结束再访问片段。
    }

    private void cancel(Activity host) { // 在暂停、销毁或新一轮恢复时使旧任务失效。
        Probe old = sessions.remove(host); // 移除令牌后，旧入口也不能发起补挂。
        if (old != null) main.removeCallbacks(old); // 只撤回该窗口尚未执行的重试。
    }

    private final class Probe implements Runnable { // 一次恢复共享一个重试预算，不依赖宿主视图是否已经挂接。
        private final WeakReference<Activity> owner; // 不让应用级回调或延迟任务延长窗口生命周期。
        private int retries; // 按实际排入队列的补查次数计数。
        private boolean repaired; // 同一轮至多补挂一次，持续冲突让宿主优先。

        Probe(Activity host) { // 只记录本轮的目标窗口。
            owner = new WeakReference<>(host); // 弱引用与弱键配合，避免值反向持有键。
        }

        private boolean active() { // 排队和执行之前都验证轮次与窗口有效性。
            Activity host = owner.get(); // 单次判断期间保持宿主引用稳定。
            return host != null && sessions.get(host) == this && !host.isFinishing() && !host.isDestroyed(); // 暂停、重建和窗口退出立即使任务失效。
        }

        private void repair() { // 旧入口已清理后才能尝试重新识别锚点。
            if (repaired || !active()) return; // 不与持续改写边距的宿主争抢，也不补挂过期页面。
            repaired = true; // 补挂沿用本轮剩余的片段重试预算。
            main.postDelayed(this, 64L); // 给宿主一次完成列表替换和排版的机会。
        }

        @Override // 所有片段判断与实际插入都在主线程串行完成。
        public void run() { // 首次检查、有限补查和失效补挂共用同一条路径。
            Activity host = owner.get(); // 获取当前任务自己的窗口，不使用全局前台页面。
            if (host == null || !active()) return; // 不访问已结束的活动。
            try { // 隔离宿主公开方法变化与界面异常。
                Object page = fragment(host); // 先区分片段尚未创建和已经进入其他页面。
                if (page != null && !MAIN.equals(page.getClass().getName())) { // 确定是其他片段后立即停止，不等它变成设置页。
                    cancel(host); // 不在共用容器中的其他页面继续探测。
                    return; // 不读取非目标片段的视图。
                }
                FrameLayout root = current(host, page); // 每次都重新核对恢复状态、根视图和窗口身份。
                if (root != null && root.isLaidOut() && !root.isInLayout() && attach(host, root, this)) return; // 仅在排版之外复用或插入入口。
                if (retries < RETRIES) { // 片段未恢复、根尚未挂接或锚点未齐时才允许补查。
                    main.postDelayed(this, 32L << retries); // 逐次延长等待间隔，避免连续占用主线程。
                    retries++; // 一次实际排队消耗一次预算。
                } else { // 当前轮次到达上限，等下一次页面恢复再检查。
                    cancel(host); // 解除已耗尽的任务身份。
                    if (page != null) TotEntry.log("TIM 设置主页或布局尚未就绪，已停止本轮补查，请重新进入设置。"); // 不把未知片段误报成设置页。
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { // 接口不兼容时不盲目重试。
                cancel(host); // 阻止该轮已排队的任务再次访问失败接口。
                TotEntry.log("设置入口检查失败：" + failure.getClass().getSimpleName()); // 只报告阶段与错误类型。
            }
        }
    }

    private static Object fragment(Activity host) throws ReflectiveOperationException { // 使用 classes9.dex 中公开的无参接口。
        return host.getClass().getMethod("getFragment").invoke(host); // 不读私有字段，也不解析启动参数。
    }

    private static FrameLayout current(Activity host, Object fragment) throws ReflectiveOperationException { // 插入与点击共用同一组页面身份校验。
        if (host.isFinishing() || host.isDestroyed()) return null; // 延迟回调不得访问已退出的窗口。
        if (fragment == null || !MAIN.equals(fragment.getClass().getName())) return null; // 排除共用布局的深色模式等设置子页。
        Class<?> type = fragment.getClass(); // 通过宿主自身的类型取得公开 AndroidX 接口，避免引入第二份依赖。
        if (type.getMethod("getActivity").invoke(fragment) != host) return null; // 重建期间旧片段不能借用新窗口。
        if (!Boolean.TRUE.equals(type.getMethod("isResumed").invoke(fragment))) return null; // 已暂停的片段不接受插入或点击。
        Object view = type.getMethod("getView").invoke(fragment); // 只取该片段自己的根，不扫描整棵窗口树。
        if (!(view instanceof FrameLayout)) return null; // BaseSettingFragment.onCreateView 使用 0x72020000，根类型变化时不猜测。
        FrameLayout root = (FrameLayout) view; // 后续只检查这个容器的直接子控件。
        if (!root.isAttachedToWindow() || !root.isShown()) return null; // 跳过已移除或隐藏的设置视图。
        return root.getRootView() == host.getWindow().getDecorView() ? root : null; // 避免跨窗口挂载。
    }

    private boolean attach(Activity host, FrameLayout root, Probe probe) { // 只处理刚验证过的主设置片段及其直接子控件。
        View list = root.findViewById(LIST_ID); // 从片段根查找本版唯一的设置列表编号。
        View bar = root.findViewById(BAR_ID); // 查找原生导航栏，不修改其行为。
        View shield = root.findViewById(SHIELD_ID); // 查找与导航栏配套的保护层。
        Entry keep = null; // 只允许保留一个仍有效且绑定当前锚点的入口。
        for (int i = root.getChildCount() - 1; i >= 0; i--) { // 倒序检查，允许安全移除失效的自有控件。
            View child = root.getChildAt(i); // 不读取列表行的文字、标签或业务对象。
            if (!(child instanceof Entry)) continue; // 绝不移除或重排宿主控件。
            Entry old = (Entry) child; // 仅模块自己的类型可参与去重与回收。
            if (keep == null && old.list == list && old.bar == bar && old.shield == shield && old.valid()) { // 失效、已撤监听或锚点更换的旧项不能阻塞补挂。
                keep = old; // 保留仍在监听且边距归属未变化的实例。
            } else { // 替换前先释放失效项，以免新项继承旧的预留空间。
                old.release(); // 只还原仍属于自己的增量并移除旧按钮。
                if (old.getParent() == root) return false; // 若清理未完成，禁止叠加第二个入口。
            }
        }
        if (list == null || bar == null || shield == null) return false; // 原生控件尚未就绪时交给本轮有限补查。
        if (list.getParent() != root || bar.getParent() != root || shield.getParent() != root) return false; // 三个锚点必须与 tk.xml 一样都是直接子控件。
        if (!LIST.equals(list.getClass().getName()) || !BAR.equals(bar.getClass().getName())) return false; // 不因编号相同就向其他布局插入。
        if (!(list.getLayoutParams() instanceof FrameLayout.LayoutParams)) return false; // 仅适配核实过的列表布局参数。
        if (keep != null && keep.valid()) { // 重复恢复复用同一按钮，并重新检查布局。
            keep.probe = probe; // 换成本轮有效令牌，旧轮次不能再触发补挂。
            keep.tint(host); // 同步用户可能刚切换的主题。
            keep.queue(); // 即使根大小没有变化也重新确认是否可见。
            return true; // 复用成功后不重复增加边距。
        }
        if (keep != null) keep.release(); // 清理其他失效项时若边距归属变化，放弃旧项。
        Entry item = new Entry(host, root, list, bar, shield, probe); // 用宿主此刻的下边距重新建立基准。
        try { // 添加与注册必须一并成功，防止留下没有监听器的隐藏按钮。
            root.addView(item, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)); // 不替换原生列表、适配器和导航。
            root.addOnLayoutChangeListener(item); // 只监听该片段根的排版完成事件。
            main.postDelayed(item, 64L); // 首次排版回调未及时到达时也能有限检查。
            return true; // 已挂载不等于已显示，实际显示由排版核验报告。
        } catch (RuntimeException | LinkageError failure) { // 添加中途失败也要撤掉本次的部分结果。
            item.release(); // 清除自有监听与按钮，不影响原生视图。
            throw failure; // 让本轮任务统一处理故障和取消。
        }
    }

    private final class Entry extends Button implements View.OnLayoutChangeListener, Runnable { // 排版回调只调度检查，实际改动在布局遍历之外执行。
        private final FrameLayout root; // 所有校验与清理都限定在原片段根内。
        private final FrameLayout.LayoutParams params; // 保留原列表参数身份，防止误还原后来替换的参数。
        private Probe probe; // 仅关联最近一次确认该入口的窗口轮次。
        private boolean retired; // 先标记失效再清理，阻止迟到回调和旧点击。
        private int checks; // 限制未完成排版时的复查次数。
        private final View list; // 保留同根的原生列表用于预留入口空间。
        private final View bar; // 不修改导航栏，只测量下沿。
        private final View shield; // 不拦截原触摸保护层。
        private final int original; // 记录初始下边距，防止多次布局累加。
        private final int minimum; // 留给原生列表至少一行可操作高度。
        private final int[] location = new int[2]; // 复用窗口坐标缓冲，不记录任何内容。
        private int reserved; // 跟踪仅由本行增加的空间，避免覆盖后续宿主修改。
        private boolean reported; // 同一实例首次确认可见后才记录一次成功。

        Entry(Activity host, FrameLayout root, View list, View bar, View shield, Probe probe) { // 为当前设置页创建入口；独立窗口必须经显式选路。
            super(host, null, 0); // 使用当前活动的主题和窗口，不沿用默认凸起按钮样式。
            this.root = root; // 固定本行所归属的片段视图，不借用其他窗口布局。
            this.probe = probe; // 仅在本轮恢复期间允许异步更新。
            this.list = list; // 只绑定已核实的原生列表。
            this.bar = bar; // 保存本次布局的标题栏引用。
            this.shield = shield; // 保存该页原触摸保护层引用。
            params = (FrameLayout.LayoutParams) list.getLayoutParams(); // 只操作已核实的列表参数对象。
            original = params.bottomMargin; // 获取未经本入口改动的基准边距。
            float density = getResources().getDisplayMetrics().density; // 用当前窗口密度换算可点击区域。
            minimum = Math.round(48 * density); // 保证按钮与剩余列表各自具备基本触摸高度。
            int pad = Math.round(10 * density); // 为放大字体和换行保留上下留白。
            setVisibility(INVISIBLE); // 在确认原列表已让出空间以前不接管任何点击。
            boolean independent = ClientWindowRouting.ready(); // 只在已安装独立窗口路由的进程中提供明确的新入口。
            setText(independent ? "TOT 独立外观（长按旧版设置）" : "TOT 外观设置"); // 分开两种路径，避免把旧设置称为独立页。
            setTextSize(16); // 字号使用系统缩放的 sp。
            setGravity(Gravity.CENTER); // 让按钮文字与整行触摸范围居中对齐。
            setMinHeight(minimum); // 保证常规字号下的最小触摸高度。
            setPaddingRelative(pad, pad, pad, pad); // 允许控件随文字实际高度增长。
            setAccessibilityTraversalAfter(list.getId()); // 原生导航与列表顺序不变，入口排在列表之后。
            tint(host); // 使用与模块其他控件一致的主题来源。
            setOnClickListener(view -> openAt(host, independent)); // 点击只选择一个入口，失败时不会改走另一条路线。
            if (independent) { // 为已经启用的旧开关提供显式选项，而非独立页的回退。
                setOnLongClickListener(view -> { // 用户主动选择旧版设置时保留之前的配置能力。
                    openAt(host, false); // 明确调用旧版面板，不尝试打开独立窗口。
                    return true; // 消费长按，避免松手时又打开独立页。
                });
            }
        }

        private void openAt(Activity host, boolean independent) { // 在片段和窗口身份未过期时才响应用户动作。
            try { // 窗口检查失败时仅记录，不启动其他页面。
                if (!isShown() || !hasWindowFocus() || getParent() == null) return; // 忽略已经离开窗口或被其他界面挡住的入口。
                if (!valid() || !probe.active() || current(host, fragment(host)) != root) return; // 再核对本轮真实片段及页面归属。
                if (independent) { // 新路径启动前不构造旧版对话框。
                    if (!ClientWindowRouting.open(host)) android.widget.Toast.makeText(host, "暂时无法打开 TOT 独立外观。", android.widget.Toast.LENGTH_SHORT).show(); // 启动被拒绝时只提示，不自动恢复或启动旧页。
                } else { // 旧入口仅在未开放独立窗口或用户明确长按时使用。
                    SettingsActivity.show(host); // 保留原有配置和关闭旧功能的路径。
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { // 不把宿主生命周期问题抛出到点击分发。
                TotEntry.log("无法打开 TOT 外观设置：" + failure.getClass().getSimpleName()); // 仅记录异常类别，不收集输入或用户数据。
            }
        }

        private void tint(Activity host) { // 只更新新增行，不改变宿主的配色与背景。
            boolean night = HostPalette.night(host); // 优先跟随 TIM 自身的深色模式。
            setTextColor(night ? 0xff87caff : 0xff146da7); // 在对应的明暗底色上保持名称可辨。
            ColorDrawable base = new ColorDrawable(night ? 0xff1d2c3b : 0xffffffff); // 使用不透明纯色，不采样屏幕或添加模糊。
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x33176ca5), base, null)); // 提供有边界的按压反馈。
        }

        private boolean ownsMargin() { // 不把宿主后来写入的边距认作模块的旧值。
            return list.getParent() == root && list.getLayoutParams() == params && params.bottomMargin == original + reserved; // 同时验证列表归属、参数身份与实际数值。
        }

        private boolean valid() { // 隐藏等待排版与永久失效是两种不同状态。
            return !retired && getParent() == root && bar.getParent() == root && shield.getParent() == root && ownsMargin(); // 仅仍在原布局且边距未冲突的实例可以复用。
        }

        private void release() { // 只在主线程且不处于布局遍历时清理旧项。
            retired = true; // 先阻断点击和迟到的排版通知。
            main.removeCallbacks(this); // 取消待执行的核验与兜底计时。
            root.removeOnLayoutChangeListener(this); // 撤销本项监听，避免视图移除后再次占位。
            setVisibility(INVISIBLE); // 清理期间不再拦截触摸。
            try { // 即使恢复参数失败也应清理按钮。
                if (reserved != 0 && ownsMargin()) { // 只撤回仍可证明归属的增量，绝不回写宿主新值。
                    params.bottomMargin = original; // 还原挂载前的实际列表下边距。
                    reserved = 0; // 后续重复清理不得再次还原。
                    list.setLayoutParams(params); // 让原生列表恢复完整视口。
                }
            } finally { // 不允许隐藏且失去监听的旧按钮占据去重位置。
                if (getParent() == root) root.removeView(this); // 只移除本实例，永不移除原生子控件。
            }
        }

        private void queue() { // 合并布局回调和定时复查，避免同一实例重复排队。
            if (retired || !probe.active()) return; // 暂停和已清理的页面不再调度。
            main.removeCallbacks(this); // 真实排版到达时取消旧的超时兜底。
            main.post(this); // 等本轮布局遍历退出后再读写参数。
        }

        @Override // 根尺寸相同的第二次排版也必须重新核验。
        public void onLayoutChange(View root, int l, int t, int r, int b, int oldL, int oldT, int oldR, int oldB) { // 只观察当前设置片段根。
            queue(); // 不在宿主遍历内部修改边距或删除子项。
        }

        private void confirmLater() { // 边距已写入并不意味着列表当帧已让出空间。
            setVisibility(INVISIBLE); // 核验之前保持可测量但不可点击。
            if (checks >= LAYOUT_LIMIT) { // 连续多次仍未形成安全区域时停止请求布局。
                release(); // 撤销本项占位，下一次恢复允许重新挂载。
                TotEntry.log("设置入口排版未确认，已撤回入口，请重新进入设置。"); // 不把隐藏状态误报成显示成功。
                return; // 防止在异常布局上无限刷新。
            }
            checks++; // 仅计算等待真实排版的复查次数。
            root.requestLayout(); // 显式请求下一轮排版，使列表和按钮按新边距定位。
            main.removeCallbacks(this); // 保证最多只有一份延迟核验。
            main.postDelayed(this, 64L); // 即使根尺寸未变而没有回调，也会核实真实几何位置。
        }

        @Override // 实际排版通知和延迟复查都通过本入口核验。
        @SuppressWarnings("deprecation") // Android 8 至 15 都提供此兼容底部窗口边距接口。
        public void run() { // 在宿主当前布局遍历以外调整边距、判断重叠与决定显示。
            if (retired || !probe.active()) return; // 丢弃旧页面和已撤销入口的待办。
            try { // 只允许正常布局影响本行，不把错误传给原生页面。
                if (!valid()) { // 列表更换、边距冲突或入口被移除时不得继续使用旧实例。
                    release(); // 只清理自己的按钮和可确认的占位。
                    probe.repair(); // 最多自动补挂一次，后续可在下一轮恢复重新匹配。
                    return; // 绝不继续使用失效的原参数。
                }
                if (!isLaidOut() || !list.isLaidOut() || getHeight() <= 0) { // 首次测量还没有可靠高度。
                    confirmLater(); // 有界等待首次排版，避免把零高度当成可用区域。
                    return; // 尚未占用列表的下边距。
                }
                WindowInsets insets = root.getRootWindowInsets(); // 只读窗口边距，不替换原生分发回调。
                root.getLocationInWindow(location); // 核实片段是否已避开系统底栏。
                int edge = root.getHeight() - root.getPaddingBottom(); // 获取根容器内可布局的底部边界。
                int outside = Math.max(0, root.getRootView().getHeight() - location[1] - edge); // 扣除宿主已经保留的空间。
                int safe = insets == null ? 0 : Math.max(0, insets.getSystemWindowInsetBottom() - outside); // 仅补足尚未避开的系统栏距离。
                int space = safe + getHeight(); // 使用实际行高，适应字体变化和换行。
                boolean fits = edge - space - original >= Math.max(bar.getBottom(), shield.getBottom()) + minimum; // 至少给原生列表留出一行，不挤占顶部导航。
                int next = fits ? space : 0; // 小窗口容不下时归还本行空间。
                FrameLayout.LayoutParams own = (FrameLayout.LayoutParams) getLayoutParams(); // 只移动新增按钮的底部锚点。
                if (next != reserved || own.bottomMargin != safe) { // 仅在实际目标值变化时调整布局。
                    setVisibility(INVISIBLE); // 当前几何仍属上一次排版，暂不接收点击。
                    if (next != reserved) { // 只在预留量变化时更新列表。
                        params.bottomMargin = original + next; // 从原始基准计算，重复进入不会叠加。
                        reserved = next; // 记录当前增量，用于下次冲突检查与清理。
                        list.setLayoutParams(params); // 交给原生列表调整视口，不换适配器。
                    }
                    if (own.bottomMargin != safe) { // 不重复设置已有的系统安全距离。
                        own.bottomMargin = safe; // 令新增行位于系统导航上方。
                        setLayoutParams(own); // 由 FrameLayout 在下一次布局确定实际位置。
                    }
                    confirmLater(); // 参数改动后必须重新排版并核实，不能当帧判定成功。
                    return; // 禁止用旧坐标继续执行可见性判断。
                }
                if (!fits) { // 小窗口下只保留可测量的入口，等待下次尺寸变化。
                    checks = 0; // 已确认空间不足，无须主动重试布局。
                    setVisibility(INVISIBLE); // 留出原生列表和返回栏的操作区域。
                    return; // 不在极小窗口内反复刷新。
                }
                if (isLayoutRequested() || list.isLayoutRequested() || getBottom() > edge - safe || list.getBottom() > getTop()) { // 等待两个控件实际完成排版并且没有重叠。
                    confirmLater(); // 对迟到的排版采取有限复核。
                    return; // 不让按钮覆盖列表最后一项。
                }
                checks = 0; // 本次布局已确认，未来尺寸变化重新计数。
                setVisibility(VISIBLE); // 仅在真实几何安全时启用入口。
                if (!reported) { // 避免每次窗口布局都打印成功记录。
                    reported = true; // 每个有效实例只报告首次就绪。
                    TotEntry.log("TIM 设置主页已显示 TOT 外观设置入口。"); // 报告实际通过重叠检查的位置。
                }
            } catch (RuntimeException | LinkageError failure) { // 宿主意外调整布局时停止本项更新。
                try { // 清理操作自身也可能遇到已被宿主替换的视图。
                    release(); // 避免只隐藏旧项却永久阻止后续挂载。
                } catch (RuntimeException | LinkageError ignored) { // 入口已标记失效，下次恢复仍会重查并清理。
                    TotEntry.log("设置入口清理未完成，将在下次进入时复核。"); // 不虚报已经恢复原布局。
                }
                TotEntry.log("设置入口排版失败：" + failure.getClass().getSimpleName()); // 保留故障阶段，不输出用户数据。
            }
        }
    }

    @Override public void onActivityCreated(Activity host, Bundle state) {} // 创建时片段可能尚未安装，不提前访问视图。
    @Override public void onActivityStarted(Activity host) {} // 等恢复完成后统一判断页面身份。
    @Override public void onActivityPaused(Activity host) { // 暂停后不允许先前轮次继续探测页面。
        if (HOST.equals(host.getClass().getName())) cancel(host); // 只使目标容器的本轮任务失效。
    }
    @Override public void onActivityStopped(Activity host) {} // 不改变原生停止流程或返回栈。
    @Override public void onActivitySaveInstanceState(Activity host, Bundle state) {} // 不向宿主状态写入模块数据。
    @Override public void onActivityDestroyed(Activity host) { // 销毁时兜底取消尚未执行的补查。
        if (HOST.equals(host.getClass().getName())) cancel(host); // 即使未收到暂停回调也不能重访已销毁窗口。
    }
}
