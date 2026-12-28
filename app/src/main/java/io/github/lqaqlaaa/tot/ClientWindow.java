package io.github.lqaqlaaa.tot; // 这个 Activity 只挂载 TOT 自己构建的界面。

import android.app.Activity; // 使用系统生命周期，不继承 TIM 的窗口类型。
import android.content.Intent; // 独立聊天仅接收已获准的当前导航。
import android.content.res.Configuration; // 用系统的明暗模式确定默认外观。
import android.content.res.Resources; // 清空由宿主清单预设的窗口主题。
import android.graphics.Insets; // 分开取得系统栏和输入法的避让区域。
import android.graphics.drawable.ColorDrawable; // 在内容出现前为窗口提供不透明底色。
import android.os.Build; // 仅在支持的 Android 版本调用新版窗口接口。
import android.os.Bundle; // 不恢复来源不明的原生窗口视图状态。
import android.view.View; // 组装属于本窗口的内容根。
import android.view.Window; // 独立设置窗口系统栏和导航行为。
import android.view.WindowInsets; // 输入法和刘海均由模块窗口消化。
import android.view.WindowInsetsController; // 根据模块主题设置系统栏图标明暗。
import android.view.WindowManager; // 保留旧系统的键盘尺寸调整。
import android.widget.FrameLayout; // 为本窗口的所有内容提供同一不透明背景。
import android.widget.LinearLayout; // 构造发生问题时的可返回页面。
import android.widget.TextView; // 只显示固定诊断，不展示宿主异常或路由参数。

public final class ClientWindow extends Activity { // 由选路器在宿主 Activity 创建前构造，不复用宿主对象。
    private final boolean appearance; // 构造时固定用途，不能由外部 Intent 自行切换。
    private FrameLayout root; // 保留自己的窗口根，用于应用主题及清理。
    private StandaloneChatPage chat; // 只有聊天用途才绑定当前会话。
    private Runnable unregisterBack; // 只记录此窗口注册的现代返回回调，不改宿主的回退栈。

    ClientWindow(boolean appearance) { // 接收选路器已确认的窗口用途。
        this.appearance = appearance; // 同一个窗口既不改用途，也不接受其他页面类名。
    }

    @Override // 只建立系统 Activity 和模块自己的内容。
    protected void onCreate(Bundle savedState) { // 只允许恢复模块定义的草稿，不复用宿主控件或 Activity 状态。
        boolean systemDark = isSystemDark(); // 在创建任何控件前得出当前系统明暗。
        Bundle appearanceState = null; // 只允许外观用途读取本模块的有限恢复记录。
        Appearance firstAppearance = Appearance.current(); // 未取得合法草稿时沿用已经发布的主题。
        if (appearance && savedState != null) { // 聊天用途不读取或恢复外观草稿。
            try { // 外层和子记录的解包异常都不能阻止独立窗口创建。
                appearanceState = savedState.getBundle("tot.appearance.draft"); // 只提取明确的模块子记录，不恢复系统内容树。
                if (appearanceState != null && appearanceState.getInt("version", 0) == 1) firstAppearance = ClientAppearanceDraft.restore(appearanceState.getIntArray("appearance"), firstAppearance); // 合法差异只用于首帧配色，磁盘仍须随后核对。
            } catch (RuntimeException invalidState) { // 损坏或错型记录仅取消这次恢复。
                appearanceState = null; // 不把部分解包结果交给页面。
                TotEntry.log("独立外观窗口未能解包草稿，将重新读取设置。"); // 固定说明不含恢复记录或宿主异常原文。
            }
        }
        ClientTheme colors = ClientTheme.resolve(firstAppearance, systemDark); // 在系统主题和窗口底色首次设置前延续合法草稿配色。
        Resources.Theme clean = getResources().newTheme(); // 使用空主题避免 TIM 清单的窗口属性混进来。
        clean.applyStyle(colors.dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar, true); // 用平台无标题主题提供基础窗口行为。
        getTheme().setTo(clean); // 覆盖系统事先给本 Activity 分配的宿主样式。
        super.onCreate(null); // 履行 Android 生命周期，不载入上一 Activity 的视图状态。
        root = new FrameLayout(this); // 内容根从未挂载宿主控件。
        root.setSaveFromParentEnabled(false); // 禁止把聊天或表单视图交给窗口状态自动保存。
        try { // 窗体设置、内容构造或立即读取失败时，不恢复 TIM 界面。
            configureWindow(); // 从本窗口的系统栏和键盘边距布局，不测量宿主页面。
            applyColors(colors); // 内容挂载前按已校验的首帧主题设置不透明底色和系统栏。
            View content; // 成功和失败都放入同一个模块根。
            if (appearance) { // 设置只使用模块的配置存储。
                ClientAppearanceView settings = new ClientAppearanceView(this, this::finish, this::applyBars, this::applyColors); // 颜色同步与全部保存成功分开，壁纸失败不阻止外观换色。
                settings.restoreDraftState(appearanceState); // 挂载前恢复合法草稿预览，随后读取最新磁盘建立编辑基线。
                content = settings; // 模块页完成恢复准备后才交给窗口挂载。
            } else { // 聊天仍经当前账号与当前会话门控，不打开宿主页面。
                chat = TimStandaloneChat.prepare(this, getIntent(), this::finish); // 准备自有首屏及真实的只读数据源。
                content = chat.view(); // 只从组合层拿新建的 TOT 页面根。
            }
            root.addView(content, new FrameLayout.LayoutParams(-1, -1)); // 让模块页面占满本窗口的内容区域。
            setContentView(root); // 安装本窗口自己的第一棵内容树。
            if (chat != null) chat.start(); // 页面安装后启动正常业务读取，不等宿主布局或滑动。
            TotEntry.log(appearance ? "独立外观窗口已安装 TOT 内容。" : "独立聊天窗口已安装 TOT 内容；真机首帧另验。"); // 不打印消息，不把安装回执当呈现验收。
        } catch (RuntimeException | LinkageError error) { // 安装失败时留在受控的 TOT 错误页。
            if (chat != null) chat.close(); // 作废在途页面状态，不让旧消息进入错误界面。
            chat = null; // 失败后不复用半成品会话。
            installFailure(colors); // 用户自己决定何时返回，不启动原版活动。
            TotEntry.log("独立窗口内容构造失败：" + error.getClass().getSimpleName()); // 只记录错误类别。
        }
    }

    private boolean isSystemDark() { // 默认昼夜信号来自 Android，不问 TIM 配色。
        return (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; // 与自绘聊天和设置统一读取全局夜间位。
    }

    @SuppressWarnings("deprecation") // 旧版 Android 仍用 Window 标志控制软键盘和状态栏。
    private void configureWindow() { // 仅配置新 Activity，不拦截系统窗口或其他应用。
        Window window = getWindow(); // 测量与主题操作限定在本窗口。
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN); // 输入法默认关闭，编辑时缩小内容区域。
        if (Build.VERSION.SDK_INT >= 30) Api30.edges(window, root); // 新系统由自有根适配全屏和输入法。
        if (Build.VERSION.SDK_INT >= 33) unregisterBack = Api33.back(this, this::handleBack); // 打开手势回调的系统同样经过设置页的未保存校验。
    }

    @SuppressWarnings("deprecation") // 旧系统需要直接指定系统栏颜色和可读性标志。
    private void applyBars() { // 系统配置或完整保存通知按当前页面主题同步，不重造会话或设置。
        ClientTheme colors = root != null && root.getChildAt(0) instanceof ClientAppearanceView settings ? settings.currentTheme() : ClientTheme.resolve(Appearance.current(), isSystemDark()); // 外观页延续当前草稿，其他用途采用已发布配置。
        applyColors(colors); // 复用与页面预览相同的窗口着色路径。
    }

    @SuppressWarnings("deprecation") // Android 8 至 10 仍由系统栏直接绘制指定颜色。
    private void applyColors(ClientTheme colors) { // 明确色板不代表配置已保存，只同步本窗口的可见外观。
        if (root == null || isDestroyed()) return; // 旧窗口销毁后到达的只读或保存回执不能再触碰窗口根。
        Window window = getWindow(); // 不访问原 TIM 页面。
        window.setBackgroundDrawable(new ColorDrawable(colors.page)); // 首次布局或弹层切换期间都只有不透明的模块底色。
        root.setBackgroundColor(colors.page); // 系统栏内边距使用同一个不透明底色。
        if (Build.VERSION.SDK_INT >= 30) { // 只在新版系统使用控制器设置图标。
            Api30.icons(window, colors.dark); // 深色背景用亮图标，反之亦然。
        } else { // Android 8–10 仍由系统栏本身绘制背景。
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS); // 让本窗口的系统栏配色按下列显式值应用。
            window.setStatusBarColor(colors.page); // 让状态栏延续窗口底色。
            window.setNavigationBarColor(colors.page); // 避免导航区露出宿主背景。
            window.getDecorView().setSystemUiVisibility(colors.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); // 仅设系统图标明暗，不改变返回栈。
        }
    }

    private void installFailure(ClientTheme colors) { // 模块失败页不显示私人信息，也不回落到原版。
        root.removeAllViews(); // 移除可能只完成部分构建的模块控件。
        LinearLayout failure = new LinearLayout(this); // 从零建立明确的故障页。
        failure.setOrientation(LinearLayout.VERTICAL); // 错误说明和返回动作纵向排列。
        int pad = Math.round(20 * getResources().getDisplayMetrics().density); // 给放大字体及小窗口留出阅读边距。
        failure.setPadding(pad, pad, pad, pad); // 不依赖来源不明的背景和内边距。
        TextView description = new TextView(this); // 展示固定故障文案，不用原版错误页。
        description.setText("TOT 暂时无法打开这个页面。请返回后重试。"); // 明确未完成，不把失败伪装为空数据。
        description.setTextColor(colors.text); // 使用当前自有配色，深浅主题下均可读。
        failure.addView(description); // 错误原因与退出按钮保持独立。
        android.widget.Button back = new android.widget.Button(this); // 提供可访问的原生 Android 按钮语义。
        back.setText("返回"); // 返回前一窗口，而不是由模块跳到另一宿主聊天。
        back.setOnClickListener(view -> finish()); // 退出必须由用户选择。
        failure.addView(back); // 系统返回之外仍有明确的可点击路径。
        root.addView(failure, new FrameLayout.LayoutParams(-1, -1)); // 故障页依然占满模块窗口。
        if (root.getParent() == null) setContentView(root); // 首次装配时若未挂载，直接安装这棵错误树。
    }

    @Override // 不把未经接线的新 Intent 注入已经打开的独立会话。
    protected void onNewIntent(Intent intent) { // 当前窗口持有自己的会话和配置生命周期。
        super.onNewIntent(intent); // 只履行 Android 通知，不采用新路由为当前 Activity 的数据。
        if (appearance) return; // 无关请求不能让外观编辑页丢掉未保存草稿。
        if (chat != null) chat.close(); // 先清除已打开的内容，避免快速重入时看到上一会话。
        finish(); // 不猜测新的导航用途；它需要完整的独立入口。
    }

    @Override // 主题和系统设置变化不改变页面身份。
    public void onConfigurationChanged(Configuration configuration) { // 若平台不重建本窗口，则同步自有颜色。
        super.onConfigurationChanged(configuration); // 保留 Android 的显示配置更新。
        if (root != null) applyBars(); // 刷新系统栏而不重取历史或重置设置草稿。
    }

    @Override // 只把模块外观草稿交给 Android，不保存聊天记录或宿主页面状态。
    protected void onSaveInstanceState(Bundle state) { // 旋转、系统回收与多窗口重建共用同一受限记录。
        super.onSaveInstanceState(state); // 根已禁止父级自动保存，仍履行 Activity 的生命周期契约。
        if (appearance && root != null && root.getChildAt(0) instanceof ClientAppearanceView settings) state.putBundle("tot.appearance.draft", settings.saveDraftState()); // 仅设置页保存有限整数状态，不序列化其他页面内容。
    }

    @Override // 恢复时不采用上一实例保存的页面层级，不涉及 Android 截取的任务画面。
    protected void onRestoreInstanceState(Bundle ignoredState) { // 进程重建由入口重新确认会话。
        super.onRestoreInstanceState(new Bundle()); // 保留 Android 回调契约，不恢复旧聊天内容或宿主视图。
    }

    @Override // Android 8–12 和未启用预测返回的系统从传统 Activity 回调进入。
    @SuppressWarnings("deprecation") // 新系统同时注册独立的 OnBackInvokedCallback。
    public void onBackPressed() { // 保留工具栏同一套未保存确认，不直接结束独立设置。
        handleBack(); // 所有系统返回交给同一个导航分支。
    }

    private void handleBack() { // 仅处理这个窗口自己的页面和故障态。
        if (root != null && root.getChildAt(0) instanceof ClientAppearanceView settings) { // 当前确实在模块外观页时才检查草稿。
            settings.requestBack(); // 未保存先确认，已提交而未收回执时不伪装成可取消。
        } else if (chat != null) { // 独立聊天按页面契约释放在途数据。
            chat.back(); // 关闭当前会话后由该页的返回动作结束窗口。
        } else { // 尚未装配或模块故障页不需要保存。
            finish(); // 让任务返回上一窗口，不自行创建其他 TIM 页面。
        }
    }

    @Override // Android 与模块返回最终走同一释放路径。
    protected void onDestroy() { // 解绑自己的状态，不访问宿主页面。
        if (unregisterBack != null) unregisterBack.run(); // 只注销自己登记的现代返回回调。
        unregisterBack = null; // 销毁后不再保留返回监听器的引用。
        if (chat != null) chat.close(); // 使迟到的历史、图像和事件失效。
        chat = null; // 窗口销毁后不再引用会话。
        root = null; // 不把模块控件树挂在销毁的 Activity 上。
        super.onDestroy(); // 让 Android 完成窗口资源回收。
    }

    @android.annotation.TargetApi(33) // 此类只在 Android 13 或更高版本进入。
    private static final class Api33 { // 将现代返回 API 留在有系统版本门槛的类里。
        private Api33() {} // 只提供此窗口的注册与清理操作。

        static Runnable back(Activity activity, Runnable action) { // 取得当前窗口的 Android 返回分发器。
            android.window.OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher(); // 不替换系统或宿主应用级分发器。
            android.window.OnBackInvokedCallback callback = action::run; // 将这次返回交给自有页面。
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback); // 用普通优先级保留系统输入法的返回处理。
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback); // 在销毁时解绑同一个回调对象。
        }
    }

    @android.annotation.TargetApi(30) // 仅在 Android 11 或更高版本设置边距和系统栏。
    @SuppressWarnings("deprecation") // 新版系统继续由自有根绘制底色，旧版仍需显式设置透明栏。
    private static final class Api30 {
        private Api30() {} // 不提供实例或额外持久状态。

        static void edges(Window window, FrameLayout root) { // Android 11+ 由模块根统一处理边距。
            window.setDecorFitsSystemWindows(false); // 使根背景延伸到系统栏，同时内容仍避开它们。
            window.setStatusBarColor(android.graphics.Color.TRANSPARENT); // 在受支持的系统上让状态栏显示自有根底色。
            window.setNavigationBarColor(android.graphics.Color.TRANSPARENT); // 不保留来自系统默认主题的深浅条带。
            root.setOnApplyWindowInsetsListener((view, insets) -> { // 每次屏幕方向、系统栏或输入法改变时读取真实边距。
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); // 计算状态栏、手势区和刘海的外边界。
                Insets ime = insets.getInsets(WindowInsets.Type.ime()); // 计算当前输入法实际占用的高度。
                view.setPadding(edges.left, edges.top, edges.right, Math.max(edges.bottom, ime.bottom)); // 底部只保留两者较大的边界，不重复增加键盘高度。
                return WindowInsets.CONSUMED; // 子控件已经全在安全区，禁止二次套用系统边距。
            });
        }

        static void icons(Window window, boolean dark) { // 设置系统栏的图标外观，不控制系统栏显示状态。
            WindowInsetsController controller = window.getInsetsController(); // 控制器可能要等窗口附着才可用。
            if (controller == null) return; // 不在初始化异常时访问不存在的控制器。
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; // 仅修改影响图标明暗的两个位。
            controller.setSystemBarsAppearance(dark ? 0 : mask, mask); // 明色底配深图标，深色底保持亮图标。
        }
    }
}
