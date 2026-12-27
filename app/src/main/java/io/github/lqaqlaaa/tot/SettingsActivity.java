package io.github.lqaqlaaa.tot; // 让设置页直接使用同包的配置契约和气泡主题。

import android.app.Activity; // 使用系统 Activity 承载独立设置页。
import android.content.Context; // 引用框架支持的跨进程可读模式。
import android.content.SharedPreferences; // 只通过偏好接口存取气泡开关。
import android.content.res.ColorStateList; // 按开关状态选择控件颜色。
import android.content.res.Configuration; // 读取系统当前的深浅色配置。
import android.graphics.Color; // 根据气泡亮度确定预览文字的对比色。
import android.graphics.Insets; // 保存新系统返回的四边安全距离。
import android.graphics.Typeface; // 使用系统粗体区分标题和正文。
import android.graphics.drawable.GradientDrawable; // 为设置页卡片绘制纯色圆角背景，气泡单独使用共享绘制器。
import android.os.Build; // 按系统版本选择窗口边距接口。
import android.os.Bundle; // 接收系统重建页面时提供的状态。
import android.view.Gravity; // 在固定从左到右的预览中将接收气泡靠左、发送气泡靠右。
import android.view.View; // 设置旧版系统栏和状态文字的无障碍属性。
import android.view.ViewGroup; // 引用自适应宽高常量。
import android.view.Window; // 设置当前页面的系统栏外观。
import android.view.WindowInsets; // 获取系统栏和屏幕缺口的占用范围。
import android.view.WindowInsetsController; // 调整新系统的状态栏和导航栏图标明暗。
import android.widget.LinearLayout; // 纵向排列预览、设置和帮助信息。
import android.widget.ScrollView; // 允许小屏幕或大字号下滚动到全部内容。
import android.widget.Switch; // 提供原生滑动与无障碍开关。
import android.widget.TextView; // 显示随用户字号缩放的文字。
import java.util.concurrent.Executor; // 将偏好读取和提交移出界面线程。
import java.util.concurrent.Executors; // 创建跨页面重建保持顺序的单线程队列。

@SuppressWarnings("deprecation") // 保留旧版系统栏接口及 LSPosed 所需的公开读取模式。
public final class SettingsActivity extends Activity { // 只管理模块本地配置，不访问 TIM 的消息或运行状态。
    private static final Executor IO = Executors.newSingleThreadExecutor(); // 串行读写，避免旋转后新页面抢在旧提交之前读取。
    private static final String UNCERTAIN = "无法确认写入，开关已禁用。请检查存储空间并重启本设置应用。"; // 提交失败时不把内存值冒充已保存值。
    private static boolean uncertainWrite; // 仅在队列中访问；提交失败后隔离本进程可能已经改变的偏好缓存。
    private boolean night; // 让页面和示例气泡共用当前夜间模式。
    private float density; // 按当前屏幕密度换算尺寸和主题圆角。
    private int accent; // 复用能够在当前底色上辨认的蓝色。
    private int ink; // 保存适合当前卡片背景的正文颜色。
    private Switch toggle; // 保存唯一的气泡配置入口。
    private TextView status; // 显示读取、保存和不可用原因。
    private boolean confirmed; // 保存本页最近一次确认的值，失败时撤回尚未确认的滑动。

    @Override // 在系统创建或重建页面时重新计算尺寸和配色。
    protected void onCreate(Bundle state) { // 由系统启动独立的模块设置页。
        super.onCreate(state); // 完成原生窗口初始化。
        density = getResources().getDisplayMetrics().density; // 只将布局尺寸转换为像素，字体仍使用系统缩放。
        night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; // 提取夜间模式位，排除其他界面标记。
        accent = night ? 0xff87caff : 0xff146da7; // 深色背景使用更亮的蓝色。
        ink = night ? 0xffedf3fa : 0xff192f41; // 分别采用浅色和深色正文。
        int base = night ? 0xff101a24 : 0xfff1f5f9; // 为滚动区和系统栏选用同一底色。
        int surface = night ? 0xff1d2c3b : Color.WHITE; // 以轻微明度差分隔设置卡片。
        int muted = night ? 0xffbfd0df : 0xff506477; // 给解释文字保留足够对比度。
        ScrollView page = new ScrollView(this); // 创建可滚动的全屏容器。
        if (Build.VERSION.SDK_INT >= 29) { // 仅在 Android 10 及以上调用系统自动深色转换接口。
            page.setForceDarkAllowed(false); // 本页已按日夜模式自绘，禁止系统再次转换页面及其子控件的颜色。
        }
        page.setBackgroundColor(base); // 让系统栏后方也呈现页面底色。
        page.setFillViewport(true); // 内容较短时仍填满可见区域。
        LinearLayout body = column(20); // 为页面四周保留独立于系统栏的留白。
        page.addView(body, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); // 允许正文按实际行数增长。
        body.addView(text("Telegram on TIM", 15, accent, true)); // 标明模块名称。
        body.addView(text("经典聊天气泡", 26, ink, true)); // 用主标题说明本页可修改的内容。

        LinearLayout preview = card(body, night ? 0xff0e1621 : 0xffdce9dc); // 夜间用深蓝灰、日间用浅灰绿衬托收发气泡。
        preview.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // 只固定预览的布局方向，让两侧气泡始终与物理尾尖同向。
        preview.addView(text("样式预览 · 示例对话", 14, accent, true)); // 明确对话为示例，不能当作实际启用证据。
        bubble(preview, "到哪儿啦？", false, BubblePosition.SINGLE); // 以独立的接收短句展示左侧尾巴。
        bubble(preview, "桥上。刚才停了一下，湖里的月亮比天上的还圆。", true, BubblePosition.HEAD); // 用可换行的长句开始右侧分组，首条向下连接且不带尾。
        bubble(preview, "拍了张照片。", true, BubblePosition.MID); // 展示右侧中条上下相接的圆角。
        bubble(preview, "你在哪边呀？", true, BubblePosition.TAIL); // 在发送组的最后一条展示右尾。
        bubble(preview, "往左看，我在那棵挂着小灯的树下。", false, BubblePosition.HEAD); // 换到左侧另起一组，展示接收长句的正文留白。
        bubble(preview, "我在挥手。", false, BubblePosition.MID); // 展示左侧中条的紧凑间距和无尾轮廓。
        bubble(preview, "看见了吗？", false, BubblePosition.TAIL); // 用左尾结束接收分组。
        bubble(preview, "看到你了！", true, BubblePosition.SINGLE); // 以独立的发送短句展示完整右侧气泡。
        TextView note = text("仅为示例，非 TIM 真机截图。日间若原发送气泡为深色，会改用深绿色以适配浅色文字。", 14, muted, false); // 说明预览与实际深色发送气泡的配色差异。
        note.setPadding(0, dp(12), 0, 0); // 在说明与最后一条消息之间留出间距。
        preview.addView(note); // 将兼容性说明放在预览卡内，避免被误认成对话。

        LinearLayout controls = card(body, surface); // 将开关与操作结果放在同一张卡片。
        toggle = new Switch(this); // 将整行文字与控件做成一个可点击目标。
        toggle.setText("启用经典气泡"); // 为原生开关提供可朗读的名称。
        toggle.setTextColor(ink); // 避免宿主主题为标签选错颜色。
        toggle.setTextSize(17); // 单参数字号按 sp 缩放。
        toggle.setSingleLine(false); // 允许在大字号或窄窗口下换行。
        toggle.setMinHeight(dp(52)); // 保证触摸区域足够大且允许变高。
        toggle.setSwitchPadding(dp(12)); // 分开标签与滑块。
        toggle.setShowText(false); // 避免滑块内的文字挤占横向空间。
        toggle.setThumbTintList(tint(accent, night ? 0xffbdcbd7 : Color.WHITE)); // 用蓝色滑块表示选中状态。
        toggle.setTrackTintList(tint(night ? 0xff456b8a : 0xff9ccce9, night ? 0xff516170 : 0xffabbac5)); // 让滑轨与卡片保持可见边界。
        controls.addView(toggle, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); // 让整行宽度可触摸且高度自适应。
        status = text("", 14, muted, false); // 为后台操作保留可换行的反馈区域。
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // 让读屏服务在反馈改变时主动播报。
        controls.addView(status); // 将结果放在开关正下方。
        toggle.setOnCheckedChangeListener((button, checked) -> { // 同时响应点击、滑动和无障碍切换。
            if (button.isEnabled()) { // 禁用时的程序回填不得再次触发保存。
                request(checked); // 仅提交这次用户选择的布尔值。
            }
        });

        LinearLayout help = card(body, surface); // 将操作方法与配置状态区分开。
        help.addView(text("如何生效", 16, accent, true)); // 标明需要在模块外完成的操作。
        help.addView(text("在 LSPosed 中启用模块并勾选 TIM。每次更改后，请完全退出并重启 TIM。本页无法确认实际显示效果。", 15, ink, false)); // 说明保存不等同于目标应用已读取。
        help.addView(text("深浅色优先跟随 TIM。连续接收消息共用组尾头像，群昵称放在组首气泡上方。引用、图片、视频、多图和表情时间也由此开关控制。时间按本地时区显示，空间不足时会另起一行或保留原样。", 15, ink, false)); // 提示主题、群组位置及时间的适用边界。
        help.addView(text("仅使用当前行的显示信息，不读取聊天正文或记录昵称、账号和消息时间。可在 LSPosed 日志中搜索 [TOT] 查看生效情况。", 15, ink, false)); // 说明运行诊断的用途与隐私边界。
        TextView conflict = text("气泡模块冲突", 16, accent, true); // 为兼容性提示建立独立标题。
        conflict.setPadding(0, dp(16), 0, 0); // 把兼容性提示与重启说明隔开。
        help.addView(conflict); // 在同一滚动页内展示冲突标题。
        help.addView(text("多个模块同时修改气泡可能互相覆盖。请关闭其他模块的气泡功能，再重启 TIM。", 15, ink, false)); // 提供避免重复覆盖的操作建议。
        setContentView(page); // 将完整的原生控件树交给当前窗口。
        fitWindow(page, base); // 在窗口内容就绪后适配系统栏和屏幕缺口。
        request(null); // 首次进入只读取配置，不把默认值主动写入磁盘。
    }

    private void fitWindow(ScrollView page, int base) { // 分系统版本处理边距，避免重复叠加顶部高度。
        Window window = getWindow(); // 只调整本设置页的系统栏。
        window.setStatusBarColor(base); // 在支持设置状态栏颜色的版本上衔接页面背景。
        window.setNavigationBarColor(base); // 在传统三键导航下衔接底部颜色。
        if (Build.VERSION.SDK_INT < 30) { // Android 8 至 10 保持系统默认的非沉浸式窗口布局。
            window.getDecorView().setSystemUiVisibility(night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); // 浅色底使用深色系统图标并清除延伸布局标记。
            page.setFitsSystemWindows(true); // 由旧系统处理剩余安全边距，不再手动加一次。
            return; // 防止旧设备执行 Android 11 新增的接口。
        }
        window.setDecorFitsSystemWindows(false); // 对 Android 11 至 15 使用一致的边到边布局。
        WindowInsetsController controller = window.getInsetsController(); // 获取现代系统栏外观控制器。
        if (controller != null) { // 窗口暂未提供控制器时仍保留边距处理。
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; // 只修改两类系统图标的明暗位。
            controller.setSystemBarsAppearance(night ? 0 : mask, mask); // 让系统图标与当前底色形成对比。
        }
        page.setOnApplyWindowInsetsListener((view, insets) -> { // 横竖屏、导航方式或分屏改变时重新计算安全区。
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); // 取系统栏与缺口在各边的最大占用量。
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom); // 直接替换四边留白，避免重复回调累加边距。
            return insets; // 不吞掉系统向子视图分发的原始信息。
        });
        page.requestApplyInsets(); // 请求当前窗口首次分发安全区。
    }

    private void request(Boolean target) { // 空值表示读取，非空值表示用户要求保存的开关状态。
        toggle.setEnabled(false); // 检查或写入期间禁止连续切换以及程序回填引发的提交。
        status.setText(target == null ? "正在检查共享配置…" : "正在保存配置…"); // 在磁盘返回前只显示进行中的动作。
        IO.execute(() -> { // 将可能等待磁盘的首次读取和同步提交全部放在后台。
            if (uncertainWrite) { // 提交失败可能只改变进程缓存，重建页面时不能把缓存当作落盘结果。
                deliver(null, UNCERTAIN); // 保持开关禁用并提示如何重新检查。
                return; // 不再读取可能失真的缓存。
            }
            try { // 框架未提供共享模式或偏好内容异常时都应停止设置。
                SharedPreferences prefs = getApplicationContext().getSharedPreferences(TotConfig.PREFS, Context.MODE_WORLD_READABLE); // 每次都请求 LSPosed 可读模式，禁止回退为私有配置。
                if (target == null) { // 首次读取不创建多余的偏好键。
                    deliver(prefs.getBoolean(TotConfig.ENABLED, false), "本地配置："); // 缺少唯一开关键时保持默认关闭。
                    return; // 不让加载操作进入提交分支。
                }
                uncertainWrite = true; // 在编辑开始前标记未确认状态，覆盖提交中抛出异常的情况。
                if (!prefs.edit().putBoolean(TotConfig.ENABLED, target).commit()) { // 在后台取得真实写入结果，只修改约定的布尔键。
                    deliver(null, UNCERTAIN); // 磁盘未确认时回退界面并禁用开关。
                    return; // 不发布保存成功的提示。
                }
                uncertainWrite = false; // 仅在提交成功后允许后续页面信任本进程缓存。
                deliver(target, "配置已保存："); // 只确认配置保存，不推断 TIM 是否读取。
            } catch (SecurityException denied) { // Android 拒绝公开读取模式时不尝试降低访问要求。
                deliver(null, "共享配置不可用，开关已禁用。请确认 LSPosed 已启用本模块，并重启本设置应用。"); // 给出缺少框架支持时的恢复方法。
            } catch (RuntimeException invalid) { // 捕获偏好类型不一致或框架读写异常。
                deliver(null, uncertainWrite ? UNCERTAIN : "无法读取共享配置，开关已禁用。请检查 LSPosed 模块状态和配置。"); // 区分提交未确认与普通读取失败。
            }
        });
    }

    private void deliver(Boolean value, String message) { // 空值表示操作失败，禁止通过失败回调启用控件。
        runOnUiThread(() -> { // 所有视图状态只在界面线程修改。
            if (isFinishing() || isDestroyed()) { // 旋转或退出后不再更新旧页面。
                return; // 新页面会通过同一队列读取最终状态。
            }
            if (value != null) { // 只有成功读取或保存的状态才可用于回填。
                confirmed = value; // 记住最后一次得到确认的开关值。
            }
            toggle.setChecked(confirmed); // 在禁用状态下回填，失败时撤销未确认的操作。
            toggle.setEnabled(value != null); // 共享模式不可用或保存失败时保持禁用。
            status.setText(value == null ? message : message + (confirmed ? "开启。" : "关闭。") + "更改后请重启 TIM。"); // 显示操作原因或已确认的配置值，不声称已生效。
        });
    }

    private void bubble(LinearLayout parent, String sample, boolean outgoing, BubblePosition position) { // 用示例指定的收发方向和分组位置绘制一条本地消息。
        int fill = BubbleTheme.color(outgoing, night); // 按收发方向与当前深浅色获取气泡底色。
        TextView line = text(sample, 16, Color.luminance(fill) > 0.179f ? Color.BLACK : Color.WHITE, false); // 依据相对亮度选取对比度较高的黑色或白色文字。
        float radius = BubbleTheme.radiusPx(density); // 将主题圆角按预览屏幕密度换算为像素。
        line.setBackground(ClassicBubble.create(outgoing, fill, radius, position)); // 按方向和组内位置绘制圆角，仅单条和组末带尾。
        int vertical = BubblePosition.verticalPx(density); // 上下内距共用同一个像素值，给多行正文留出空间。
        line.setPadding(BubblePosition.leftPx(outgoing, density), vertical, BubblePosition.rightPx(outgoing, density), vertical); // 按物理左右留出尾侧空间，使同组无尾行的正文也与末条对齐。
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); // 气泡随文字宽高变化，不限制行数。
        row.gravity = outgoing ? Gravity.END : Gravity.START; // 预览固定从左到右，因此发送贴右、接收贴左，不随系统语言翻转。
        row.topMargin = dp(position.joinTop() ? 2 : 10); // 中条和末条与上一条只隔 2 dp，组首和单条前保留 10 dp。
        row.setMarginStart(outgoing ? dp(24) : 0); // 发送消息较长时仍给另一侧留白。
        row.setMarginEnd(outgoing ? 0 : dp(24)); // 接收消息换行后仍能辨认方向。
        parent.addView(line, row); // 将示例加入聊天预览，不访问真实会话。
    }

    private LinearLayout card(LinearLayout parent, int fill) { // 统一各功能区的圆角、留白和宽度。
        LinearLayout box = column(16); // 在卡片内按内容高度纵向排列控件。
        box.setBackground(rounded(fill, dp(18))); // 设置独立于聊天气泡的卡片外观。
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); // 占满可用宽度并适应字体高度。
        row.topMargin = dp(16); // 在卡片之间保留固定间距。
        parent.addView(box, row); // 将卡片插入正文滚动区域。
        return box; // 交给调用方填入对应内容。
    }

    private LinearLayout column(int spacing) { // 创建带等距留白的纵向容器。
        LinearLayout layout = new LinearLayout(this); // 使用当前 Activity 的窗口主题。
        layout.setOrientation(LinearLayout.VERTICAL); // 子控件从上到下排列。
        int pad = dp(spacing); // 只换算一次四边共用的距离。
        layout.setPadding(pad, pad, pad, pad); // 让内容远离容器边缘。
        return layout; // 返回可继续添加内容的布局。
    }

    private TextView text(String content, int sp, int color, boolean bold) { // 建立可自动换行且遵循系统字号的文本视图。
        TextView label = new TextView(this); // 使用原生文本控件保留系统字体支持。
        label.setText(content); // 显示指定的标题、示例或说明。
        label.setTextSize(sp); // 单参数接口使用 sp，保留大字号和新版非线性缩放。
        label.setTextColor(color); // 应用当前背景对应的文字颜色。
        label.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT); // 用系统字重区分标题和普通说明。
        return label; // 允许调用方继续设置边距或背景。
    }

    private GradientDrawable rounded(int fill, float radius) { // 为每个视图单独创建圆角底图。
        GradientDrawable shape = new GradientDrawable(); // 不共享会被其他视图修改的绘制状态。
        shape.setColor(fill); // 直接采用指定的纯色背景。
        shape.setCornerRadius(radius); // 按已经换算好的像素设置圆角。
        return shape; // 返回可直接赋给视图的背景。
    }

    private ColorStateList tint(int on, int off) { // 为滑块和滑轨建立相同的状态匹配顺序。
        int[][] states = {{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}}; // 优先识别禁用状态，再区分开启与关闭。
        return new ColorStateList(states, new int[]{night ? 0xff627281 : 0xffbbc6d0, on, off}); // 只在可用时展示开关的正常配色。
    }

    private int dp(int value) { // 将布局使用的密度无关尺寸换算为像素。
        return Math.round(value * density); // 四舍五入，减小非整数密度下的边距偏差。
    }
}
