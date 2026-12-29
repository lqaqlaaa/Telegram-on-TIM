package io.github.lqaqlaaa.tot; // 仅供同包的 TIM 设置入口调用。

import android.app.Activity; // 借用宿主的窗口令牌，不再注册模块页面。
import android.app.AlertDialog; // 用原生对话框固定底部操作栏。
import android.content.Context; // 让控件统一使用面板主题。
import android.graphics.Color; // 设置标题颜色并解析校验过的六位色值。
import android.graphics.Typeface; // 区分标题与普通文字。
import android.graphics.drawable.GradientDrawable; // 绘制媒体示意块的纯色圆角底。
import android.os.Build; // 限定系统自动深色开关的可用版本。
import android.os.Handler; // 将读盘与保存结果送回主线程。
import android.os.Looper; // 识别宿主界面线程。
import android.text.Editable; // 接收输入后的完整字段值。
import android.text.InputType; // 区分颜色键盘与尺寸键盘。
import android.text.TextWatcher; // 键入、粘贴和清空都刷新草稿。
import android.view.Gravity; // 固定收发方向和媒体示例的对齐方式。
import android.view.View; // 管理控件状态与宿主窗口的分离事件。
import android.view.WindowManager; // 处理打开面板时窗口令牌刚失效的情况。
import android.widget.AdapterView; // 监听主题、时间及背景选项。
import android.widget.ArrayAdapter; // 用系统布局展示有序选项。
import android.widget.Button; // 只在对话框显示并取得按钮后控制交互。
import android.widget.EditText; // 接收颜色和尺寸并定位校验错误。
import android.widget.LinearLayout; // 从上至下排列设置与预览。
import android.widget.ScrollView; // 让小屏或大字号下的末项仍可到达。
import android.widget.Spinner; // 按配置编号展示单选项。
import android.widget.Switch; // 提供总开关的原生交互。
import android.widget.TextView; // 展示标签、说明及本地示例。
import android.widget.Toast; // 只通知仍停留在当前面板的用户。
import java.lang.ref.WeakReference; // 不让排队的任务持有窗口或控件树。
import java.util.Locale; // 用固定区域回显十六进制颜色。
import java.util.concurrent.Executor; // 在界面线程外处理文件读写。
import java.util.concurrent.Executors; // 让新面板的读取排在此前的保存之后。

final class SettingsActivity implements TextWatcher, AdapterView.OnItemSelectedListener, View.OnAttachStateChangeListener { // 每个对话框独立持有一份草稿。
    private static final Executor IO = Executors.newSingleThreadExecutor(); // 外观与背景共用串行队列，重开时的读取排在已提交保存之后。
    private static final String[] TIMES = {"21:08", "21:08:05", "9:08 PM", "9:08:05 PM", ""}; // 同一示例时刻对应五种格式，末项隐藏时间。
    private static final ChatWallpaper[] WALLPAPERS = ChatWallpaper.values(); // 选择与回显使用同一枚举顺序，不把下标写盘。
    private final Activity host; // 生命周期只跟随当前 TIM 设置页。
    private final AlertDialog dialog; // 校验和提交时保留当前面板。
    private final Context context; // 统一采用原生日夜对话框样式。
    private final boolean night; // 缓存本次打开时的 TIM 深浅色。
    private final int accent; // 使用经典蓝区分分区标签。
    private final LinearLayout body; // 保存可滚动的表单根布局。
    private final TextView diskStatus; // 展示最近一次读盘或保存复核结果，不随草稿改变。
    private final Switch enabled; // 总开关关闭时也允许编辑下一次启用的配置。
    private final Spinner theme, clock; // 选项下标直接对应主题与时间编号。
    private final Spinner wallpaper; // 所选项只代表当前面板的背景草稿。
    private final TextView wallpaperStatus; // 独立提示背景读写状态，不冒充外观保存结果。
    private final Button saveWallpaperButton; // 仅提交背景的滚动区按钮，不占用原有按钮位。
    private final EditText incoming, outgoing, radius, size; // 收发颜色、圆角和统一长边各自独立编辑。
    private final TextView caption; // 说明预览是否有效，不把草稿当作已保存设置。
    private final LinearLayout previewSurface; // 背景与气泡示例分层，气泡输入无效时仍显示背景。
    private final LinearLayout preview; // 只绘制本地示例，不使用真实消息。
    private ChatWallpaper wallpaperOnDisk; // 仅记已读回的背景；空值表示结果未知，允许再次提交。
    private ChatWallpaper renderedWallpaper; // 缓存预览已绘制的枚举，编辑其他字段时不反复建底图。
    private boolean renderedDark; // 背景选项相同但昼夜改变时仍须重绘。
    private boolean binding = true; // 批量回显结束前不读取半成品。
    private Button resetButton, saveButton; // 显示后取得实际按钮，关闭后不再操作。
    private boolean pending; // 首次读取或保存期间禁止重置与重复提交。

    static void show(Activity host) { // 供 TIM 设置项的点击回调创建原生面板。
        if (host == null) return; // 缺少窗口时不尝试使用应用上下文弹窗。
        if (Looper.myLooper() != Looper.getMainLooper()) { // 非界面线程进入时先切回主线程。
            WeakReference<Activity> owner = new WeakReference<>(host); // 等待主线程时不保活旧窗口。
            host.runOnUiThread(() -> show(owner.get())); // 主线程重新检查宿主是否仍可用。
            return; // 防止在当前线程再创建一次。
        }
        if (host.isFinishing() || host.isDestroyed()) return; // 不为退出中的页面创建窗口。
        try { // 宿主可能在判活后失去窗口令牌。
            new SettingsActivity(host).open(); // 面板实例不存入静态字段。
        } catch (WindowManager.BadTokenException gone) { // 令牌已失效时放弃本次打开。
            return; // 不重试旧窗口，也不影响 TIM 退出。
        }
    }

    private SettingsActivity(Activity host) { // 按宿主配色构建控件，不修改宿主主题。
        this.host = host; // 保留本次窗口的所有者。
        night = HostPalette.night(host); // 以 TIM 的主题而非系统设置为准。
        accent = night ? 0xff83c6f6 : 0xff246da2; // 兼顾日夜背景上的标签对比度。
        AlertDialog.Builder builder = new AlertDialog.Builder(host, night ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert); // 不依赖模块资源或宿主控件库。
        context = builder.getContext(); // 下拉列表与编辑框使用同一套日夜配色。
        ScrollView page = new ScrollView(context); // 内容超高时仅滚动表单，保留底部按钮。
        if (Build.VERSION.SDK_INT >= 29) page.setForceDarkAllowed(false); // 显式选色不再由系统二次反转。
        page.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS); // 样式字段不参与账号自动填充。
        body = column(0); // 让顶部蓝条铺满内容宽度。
        page.addView(body, -1, -2); // 唯一子布局铺满宽度并按内容增高。
        body.setBackgroundColor(night ? 0xff17212b : Color.WHITE); // 使用经典不透明设置底色。
        TextView title = label("Telegram on TIM", 20, Color.WHITE); // 标明当前设置归属。
        title.setBackgroundColor(night ? 0xff242f3d : 0xff517da2); // 用经典蓝标题栏区分宿主设置。
        title.setPadding(dp(18), dp(14), dp(18), dp(14)); // 为标题保留上下留白。
        body.addView(title); // 将模块名置于首行。
        int note = night ? 0xffbacddd : 0xff526779; // 让启动和磁盘说明在日夜背景下都可读。
        row(label("本次启动的资料卡美化总开关：" + (Appearance.startedEnabled() ? "开" : "关"), 14, note)); // 仅报告启动选择，不代表资料卡效果已经验证。
        row(label("本版本仅美化资料卡；主页、聊天及导航保留 TIM 原生页面。总开关变更保存后，须完全结束并重启 TIM。", 14, note)); // 明确当前作用范围与启动安装边界。
        diskStatus = label("磁盘：正在读取。", 14, note); // 未收到读盘结果前不展示推测值。
        row(diskStatus); // 将磁盘状态与下方可编辑的草稿分开。
        enabled = new Switch(context); // 由系统提供点击、滑动及读屏状态。
        enabled.setText("当前草稿：等待读取"); // 初次读盘前不把控件初值说成用户选择。
        enabled.setSwitchPadding(dp(12)); // 分开文字和滑块。
        enabled.setMinHeight(dp(50)); // 提供整行触摸区域。
        row(enabled); // 放在所有外观选项之前。
        theme = choices("资料卡主题", "跟随 TIM 经典", "经典日间", "深色", "日间蓝"); // 保留主题零至三的配置编号，仅供资料卡实际应用。
        row(label("主题保存后供资料卡使用。以下聊天参数保留旧值，可编辑保存及本地预览，但本版本不应用于 TIM 聊天。", 14, note)); // 保留全部配置能力，不将存盘或示例误称为聊天已生效。
        section("聊天参数（仅保留配置与本地预览）"); // 将未启用的聊天适配项与资料卡主题区分。
        incoming = field("接收气泡颜色", "留空跟随主题，如 FFFFFF", false); // 空值与纯黑独立表示。
        outgoing = field("发送气泡颜色", "留空跟随主题，如 D9FDD3", false); // 发送侧可独立恢复主题色。
        radius = field("圆角半径（dp）", "0 至 24", true); // 零表示直角。
        clock = choices("消息时间", "24 小时 · 21:08", "24 小时 · 21:08:05", "12 小时 · 9:08 PM", "12 小时 · 9:08:05 PM", "不显示"); // 与时间格式编号一一对应。
        size = field("图片和表情统一长边（dp）", "0 保留原始，或 72 至 240", true); // 原始尺寸不等同于最小尺寸。
        wallpaper = choices("聊天背景（保留配置）", wallpaperLabels()); // 保留原枚举与独立存储契约，不应用于正式聊天。
        row(label("切换只更新本地预览。背景配置须单独保存；保存不会更换 TIM 聊天背景，也不会提交其他外观草稿。", 14, note)); // 说明保存边界，防止误认为背景按钮提交整份表单。
        caption = section("本地聊天示例（不应用于 TIM 聊天）"); // 在预览前明确不代表真实聊天效果。
        previewSurface = column(0); // 底图只放在 TOT 本地预览的外层。
        previewSurface.setMinimumHeight(dp(96)); // 即使没有气泡示例，也保留可见的背景面积。
        preview = column(10); // 为背景和气泡之间保留固定留白。
        preview.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // 物理左侧接收、右侧发送。
        previewSurface.addView(preview, -1, -2); // 内容可换行增高，隐藏示例时不隐藏背景。
        row(previewSurface); // 单列宽度随小屏收缩，仍在原滚动区内。
        wallpaperStatus = label("背景：正在读取。", 14, note); // 磁盘结果与选择草稿分开显示。
        wallpaperStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // 状态变化可由读屏播报，不夺取焦点。
        row(wallpaperStatus); // 保存按钮附近可查最后一次结果。
        saveWallpaperButton = new Button(context); // 使用系统按钮提供键盘和读屏操作。
        saveWallpaperButton.setText("保存背景配置"); // 仅写入保留参数，不表示已更换 TIM 聊天背景。
        saveWallpaperButton.setMinHeight(dp(48)); // 保证小屏仍有足够的点击高度。
        saveWallpaperButton.setSingleLine(false); // 允许大字号文字换行，不挤占原按钮栏。
        row(saveWallpaperButton); // 保存背景独占一行并随内容滚动。
        body.setPadding(0, 0, 0, dp(16)); // 让预览与按钮栏保持间距。
        dialog = builder.setView(page).setNegativeButton("关闭", null).setNeutralButton("默认", null).setPositiveButton("保存", null).create(); // 显示后接管默认和保存，避免自动关闭。
        enabled.setOnCheckedChangeListener((button, checked) -> refreshSwitch()); // 编辑开关只更新草稿说明与预览。
    }

    private void open() { // 展示成功后才挂接控件与窗口监听。
        View decor = host.getWindow().getDecorView(); // 监听宿主设置页本身的退出。
        dialog.setOnDismissListener(d -> decor.removeOnAttachStateChangeListener(this)); // 正常关闭后解除宿主对面板的引用。
        dialog.show(); // 创建按钮并取得窗口令牌。
        resetButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL); // 显示后才能取得默认按钮。
        saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE); // 接管保存按钮，防止提交时自动关窗。
        if (!live() || resetButton == null || saveButton == null) { // 不在残缺或退出中的窗口启动读盘。
            dialog.dismiss(); // 收起无法安全操作的面板。
            return; // 不安装监听，也不访问缺失的按钮。
        }
        decor.addOnAttachStateChangeListener(this); // 旋转或退出导致窗口分离时主动收起对话框。
        resetButton.setOnClickListener(v -> { // 恢复默认只编辑草稿。
            if (pending || !live()) return; // 忽略读写期间及窗口关闭后排队的点击。
            bind(Appearance.defaults()); // 只回填原七项默认值，不改背景选项。
            notice("已回填默认值，点击保存后写入。"); // 不声称已经持久化。
        });
        saveButton.setOnClickListener(v -> save()); // 校验失败不自动关闭面板。
        saveWallpaperButton.setOnClickListener(v -> saveWallpaper()); // 背景只从自己的提交按钮写入。
        busy("读取中", false); // 先锁定编辑，再把两类配置的读取排队。
        enqueue(new WeakReference<>(this), null, host.getApplicationContext()); // 重开时读两类持久化配置，不把宿主窗口交给后台。
    }

    private boolean live() { // 只在主线程判断回执或点击是否仍属于可操作窗口。
        return dialog.isShowing() && !host.isFinishing() && !host.isDestroyed(); // 关闭或宿主退出后不再更新面板。
    }

    private void bind(Appearance a) { // 打开、恢复默认及保存成功都走同一条回显路径。
        binding = true; // 暂停逐字段刷新。
        enabled.setChecked(a.enabled); // 回填总开关。
        theme.setSelection(a.theme); // 回填主题编号。
        clock.setSelection(a.clock); // 回填时间编号。
        incoming.setText(hex(a.incoming)); // 默认颜色显示为空，纯黑显示六个零。
        outgoing.setText(hex(a.outgoing)); // 独立还原发送侧颜色。
        radius.setText(Integer.toString(a.radius)); // 以整数 dp 回显半径。
        size.setText(Integer.toString(a.size)); // 保留原始尺寸对应的零值。
        binding = false; // 允许后续手工输入触发预览。
        refreshSwitch(); // 即使回填前后开关相同，也要更新文字和预览。
    }

    private void refreshSwitch() { // 开关草稿独立于启动选择与最近的磁盘状态。
        if (binding) return; // 等待整份配置回填完毕。
        enabled.setText(enabled.isChecked() ? "当前草稿：资料卡美化开启（保存后须重启）" : "当前草稿：资料卡美化关闭（保存后须重启）"); // 明示总开关草稿及完整重启要求，不承诺即时启停。
        refresh(); // 同步预览，不触发写盘。
    }

    private static String hex(int color) { // 区分透明哨兵与不透明黑色。
        return color == 0 ? "" : String.format(Locale.ROOT, "%06X", color & 0xffffff); // 去掉固定的不透明通道，补齐六位。
    }

    private static String input(EditText field) { // 统一处理粘贴到各字段的文本。
        return field.getText().toString().trim(); // 只移除首尾空白，不截断多余位数。
    }

    private static int rgb(String value) { // 仅接收已验证的可选井号和六位颜色。
        return value.isEmpty() ? 0 : Color.parseColor(value.startsWith("#") ? value : "#" + value); // 六位色自动补全不透明通道。
    }

    private static int number(EditText field) { // 数值范围最多需要三位十进制数字。
        String text = input(field); // 取当前完整值。
        return text.matches("[0-9]{1,3}") ? Integer.parseInt(text) : -1; // 长串、负号和空值不会触发越界解析。
    }

    private Appearance draft(boolean report) { // 预览与保存共用相同的输入边界。
        String left = input(incoming); // 读取接收色草稿。
        String right = input(outgoing); // 读取发送色草稿。
        int r = number(radius); // 解析整数半径。
        int s = number(size); // 解析统一长边。
        if (!left.isEmpty() && !left.matches("#?[0-9a-fA-F]{6}")) return error(incoming, "请输入六位十六进制颜色或留空", report); // 拒绝透明通道和简写。
        if (!right.isEmpty() && !right.matches("#?[0-9a-fA-F]{6}")) return error(outgoing, "请输入六位十六进制颜色或留空", report); // 发送侧也不可用错误值覆盖原配置。
        if (r < 0 || r > 24) return error(radius, "圆角须为 0 至 24 的整数", report); // 直角和最大半径均可选。
        if (s != 0 && (s < 72 || s > 240)) return error(size, "长边须为 0 或 72 至 240 的整数", report); // 保留原始尺寸的特殊选项。
        return new Appearance(enabled.isChecked(), theme.getSelectedItemPosition(), rgb(left), rgb(right), r, clock.getSelectedItemPosition(), s); // 一次冻结完整草稿，不修改全局配置。
    }

    private Appearance error(EditText field, String reason, boolean report) { // 只在主动保存时打断输入。
        if (report) { // 键入一半时不抢焦点。
            field.requestFocus(); // 滚动定位首个无效字段。
            field.setError(reason); // 原生错误提示关联到对应输入框。
        }
        return null; // 无效草稿不能进入预览或后台队列。
    }

    private ChatWallpaper wallpaperDraft() { // 从控件取得当前背景，不接触持久化配置。
        int position = wallpaper.getSelectedItemPosition(); // 读取当前选项而非可能延迟到达的回调下标。
        return position >= 0 && position < WALLPAPERS.length ? WALLPAPERS[position] : null; // 无有效选择时不允许写入。
    }

    private void refreshWallpaper() { // 背景预览独立于颜色和尺寸字段的合法性。
        ChatWallpaper selected = wallpaperDraft(); // 只使用当前面板中的值。
        if (selected == null) selected = ChatWallpaper.THEME; // 仅预览可回退到主题，不隐式提交。
        int themeId = theme.getSelectedItemPosition(); // 用现有主题的下拉选择判断预览明暗。
        boolean dark = themeId == 2 || (themeId <= 0 && night); // 跟随模式使用宿主昼夜，固定主题保留原判断。
        if (selected == renderedWallpaper && dark == renderedDark) return; // 其他字段变动时保留已有可绘制对象。
        previewSurface.setBackground(ChatWallpaperDrawable.create(context, selected, dark)); // 与自绘聊天使用同一渲染入口，仅设置预览容器。
        renderedWallpaper = selected; // 新底图装入后才记录已绘制选项。
        renderedDark = dark; // 同一选项切换昼夜时仍可重建底图。
    }

    private void refresh() { // 根据草稿即时更新底图、两侧气泡、时间及媒体大小示意。
        if (binding) return; // 等待所有控件完成回填。
        refreshWallpaper(); // 即使气泡字段暂时无效，背景也能随主题即时更新。
        Appearance a = draft(false); // 不因临时空值弹出错误。
        if (a == null) { // 不让旧示例被误解为当前输入的效果。
            caption.setText("本地背景示例 · 颜色或尺寸无效；不应用于 TIM 聊天"); // 明确示例错误与正式聊天无关。
            preview.setVisibility(View.INVISIBLE); // 隐藏无效示例并保留占位，底图仍可见。
            return; // 不绘制未经校验的颜色和尺寸。
        }
        caption.setText("本地聊天示例 · 仅预览保留参数，不应用于 TIM 聊天"); // 总开关只控制资料卡，不暗示开启后聊天示例会生效。
        preview.setVisibility(View.VISIBLE); // 合法输入恢复显示。
        preview.removeAllViews(); // 仅替换本地示例，不累加旧视图。
        bubble(a, false, "到哪儿啦？"); // 左侧显示接收气泡。
        bubble(a, true, "桥上。看到你啦！"); // 右侧显示发送气泡。
        TextView media = label(a.size == 0 ? "图片和表情 · 原始" : "长边 " + a.size + " dp", 12, Color.WHITE); // 标明尺寸示意，不访问真实媒体。
        int side = dp(a.size == 0 ? 120 : a.size); // 原始模式用示意宽度，不改变实际配置。
        media.setWidth(side); // 长边随输入变化，受预览可用宽度约束。
        media.setMinHeight(side / 2); // 以横向缩略图示意等比变化。
        media.setGravity(Gravity.CENTER); // 将尺寸说明置于色块中央。
        media.setBackground(rounded(0xff426884)); // 用不透明蓝灰色示意媒体范围。
        sample(media, false); // 图片与表情使用同一长边示例。
    }

    private void bubble(Appearance a, boolean sent, String text) { // 复用经典气泡外形与实际配色契约。
        int fill = a.fill(sent, night); // 由草稿统一处理主题和自定义颜色优先级。
        String time = TIMES[a.clock]; // 隐藏模式不附加空格或占位符。
        TextView line = label(time.isEmpty() ? text : text + "  " + time, 14, HostPalette.ink(fill)); // 选择与底色对比的示例文字。
        if (a.radius == 0) line.setBackgroundColor(fill); // 直角使用实心矩形，避免旧轮廓半径为零时为空。
        else line.setBackground(ClassicBubble.create(sent, fill, dp(a.radius), BubblePosition.SINGLE)); // 按收发方向显示有尾单条气泡。
        int tail = dp(a.radius) / 2; // 针对较大的圆角留出尾侧空间。
        line.setPadding(dp(12) + (sent ? 0 : tail), dp(9), dp(12) + (sent ? tail : 0), dp(9)); // 左右镜像保护正文。
        sample(line, sent); // 按消息方向贴边。
    }

    private void sample(TextView view, boolean sent) { // 保持预览各行宽高自适应。
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2); // 随示例文字和可用空间换行。
        params.gravity = sent ? Gravity.END : Gravity.START; // 接收在左、发送在右。
        params.topMargin = dp(6); // 分开相邻示例。
        preview.addView(view, params); // 仅添加到本面板的预览区。
    }

    private void save() { // 在主线程校验并冻结完整草稿。
        if (pending || !live()) return; // 读取未完成、重复提交或窗口退出时不写盘。
        Appearance value = draft(true); // 保存前定位第一个错误字段。
        if (value == null) return; // 失败不更改任何配置。
        busy("保存中", false); // 复核完成前禁止编辑，仍允许关闭面板。
        diskStatus.setText("磁盘：正在保存并复核。"); // 不把上次的磁盘状态误当作本次结果。
        enqueue(new WeakReference<>(this), value, null); // 原保存只写七项，不访问背景存储，也不持有宿主窗口。
    }

    private void saveWallpaper() { // 仅冻结和提交背景，不校验或保存其他草稿。
        if (pending || !live()) return; // 读写期间、快速连点或关闭后都不重复排队。
        ChatWallpaper value = wallpaperDraft(); // 以点击当时的枚举值作为独立快照。
        if (value == null || value == wallpaperOnDisk) return; // 忽略无效选择及已确认无需写入的值。
        busy(null, true); // 同步锁定提交入口，保留原外观按钮的名称。
        wallpaperStatus.setText("背景：正在保存并读回复核。"); // 不把请求已排队说成已经保存。
        enqueueWallpaper(new WeakReference<>(this), host.getApplicationContext(), value); // 后台只持有应用上下文、枚举和面板弱引用。
    }

    private static void enqueue(WeakReference<SettingsActivity> target, Appearance value, Context app) { // 原外观写盘只带快照，打开读盘另带应用上下文。
        IO.execute(() -> { // 读写共用串行队列，不在后台持有 Activity。
            boolean writing = value != null; // 区分首次读取与主动保存。
            if (writing) logSave("开始写入并复核。"); // 即使面板随后关闭，也能定位保存起点。
            AppearanceStore.Result r = access(value); // 在工作线程等待读盘或保存复核结束。
            ChatWallpaper initialWallpaper = writing ? null : loadWallpaper(app); // 每次重开都重读背景；原保存不触碰背景。
            String detail = r != null ? r.description() : (writing ? "无法确认保存结果。" : "读取失败，草稿暂用默认值。"); // 异常时仅使用固定说明。
            if (writing) logSave("结果：" + detail); // 在窗口判活前记录结果，不拼接原值或异常。
            new Handler(Looper.getMainLooper()).post(() -> { // 仅在主线程访问窗口与控件。
                SettingsActivity panel = target.get(); // 到回执交付时才尝试取得面板。
                if (panel == null || !panel.live()) return; // 旧窗口关闭后不回绑、不弹提示。
                if (!writing) panel.bindWallpaper(initialWallpaper); // 先回填背景，再由原表单回显统一刷新预览。
                panel.complete(writing, r, detail); // 只向发起本次操作的面板交付。
            });
        });
    }

    private static void enqueueWallpaper(WeakReference<SettingsActivity> target, Context app, ChatWallpaper value) { // 单独提交背景并沿用原队列与弱引用交付方式。
        IO.execute(() -> { // 写入和读回都在同一个后台任务中，后续打开不会插入其间。
            boolean verified = writeWallpaper(app, value); // 先完成持久化复核，不依赖窗口是否仍打开。
            new Handler(Looper.getMainLooper()).post(() -> { // 只在主线程交付背景回执。
                SettingsActivity panel = target.get(); // 排队期间不强持有面板。
                if (panel == null || !panel.live()) return; // 不在已经关闭或销毁的面板上提示。
                panel.completeWallpaper(value, verified); // 只更新背景结果及共用的忙碌状态。
            });
        });
    }

    private static ChatWallpaper loadWallpaper(Context app) { // 只经背景存储契约读取持久化值。
        try { // 读盘故障需回执，不能让界面一直等待。
            return app == null ? null : ChatWallpaperStore.load(app); // 缺应用上下文时不改用 Activity。
        } catch (RuntimeException | LinkageError failure) { // 隔离背景读盘故障，不影响七项回显。
            return null; // 未知值不能当作已确认的默认设置。
        }
    }

    private static boolean writeWallpaper(Context app, ChatWallpaper value) { // 成功条件是存储接受写入且按同一契约读回所选枚举。
        try { // 存储异常和读回复核不一致都交给界面按失败处理。
            return app != null && ChatWallpaperStore.save(app, value) && loadWallpaper(app) == value; // 写入未成功不假报，写成功也须核对读回值。
        } catch (RuntimeException | LinkageError failure) { // 避免异常导致忙碌状态得不到释放。
            return false; // 不自动重试，也不覆盖用户选中的草稿。
        }
    }

    private static AppearanceStore.Result access(Appearance value) { // 不传入宿主，读写使用同一存储入口。
        try { // 正常读写失败由存储层返回带原因的非空结果。
            return value == null ? Appearance.disk() : value.save(); // 打开时重读，保存时等待正式文件复核。
        } catch (RuntimeException | LinkageError failure) { // 意外异常也要让主线程解除锁定。
            return null; // 仅表示未取得结果，不构造虚假的成功回执。
        }
    }

    private static void logSave(String stage) { // 只接收固定阶段与存储层的中文说明。
        try { // 日志通道不参与保存成功判定。
            TotEntry.log("外观保存：" + stage); // 不记录输入内容、文件路径或异常对象。
        } catch (RuntimeException | LinkageError unavailable) { // 隔离宿主日志通道不可用的情况。
            return; // 日志失败不阻断实际写入或界面回执。
        }
    }

    private void complete(boolean writing, AppearanceStore.Result r, String detail) { // 在原窗口内区分初读、保存成功与保存失败。
        boolean verified = r != null && r.verified(); // 只有正式文件完整复核通过才确认保存。
        String hint = ""; // 未复核或开关未变时不提示重启。
        if (verified && r.value.enabled != Appearance.startedEnabled()) hint = "请完全结束 TIM 后重启。"; // 只比较磁盘值与本次启动选择。
        else if (writing && verified && r.value.enabled) hint = "请重新进入或恢复资料页检查主题；聊天参数仅保存，不应用于 TIM 聊天。"; // 资料卡由对应 Hook 在重入或恢复时刷新，不将保存复核视为真机效果验收。
        diskStatus.setText("磁盘：" + detail + hint); // 保留来源或失败原因，不用草稿代替磁盘值。
        if (!writing || verified) bind(r == null ? Appearance.defaults() : r.value); // 初读采用返回值，保存失败则完整保留输入。
        busy(null, false); // 回显完成后才允许编辑和重试。
        if (writing) notice(verified ? "已保存。" + hint : "未能确认保存，当前草稿已保留。"); // 仅复核通过才报告已保存。
    }

    private void bindWallpaper(ChatWallpaper value) { // 打开时单独回显已读到的背景，不被默认或原保存覆盖。
        wallpaperOnDisk = value; // 留作提交去重依据，读取失败时不假定磁盘值。
        wallpaper.setSelection((value == null ? ChatWallpaper.THEME : value).ordinal()); // 未读到值只把选择暂置为跟随主题。
        wallpaperStatus.setText(value == null ? "背景：读取失败，预览暂用跟随主题。" : "背景配置：「" + value.label() + "」。"); // 存储可能回退到主题，不把初始值说成已读验的文件。
    }

    private void completeWallpaper(ChatWallpaper value, boolean verified) { // 保存后台回执不会重填背景选择或其他字段。
        wallpaperOnDisk = verified ? value : null; // 失败时不假定旧值仍在，保留原选择并允许用户手动再提交。
        wallpaperStatus.setText(verified ? "背景：已保存并读回「" + value.label() + "」。" : "背景：未能确认保存，当前选择已保留。"); // 常驻且可播报，只在读回一致后提示成功。
        busy(null, false); // 完成后按磁盘结果恢复编辑及提交状态。
    }

    private void updateWallpaperButton() { // 用当前选择和最近确认的磁盘值决定是否可提交。
        ChatWallpaper selected = wallpaperDraft(); // 读取控件状态，不另取磁盘或更改草稿。
        saveWallpaperButton.setEnabled(!pending && selected != null && selected != wallpaperOnDisk); // 禁止在途、无选择或无需写入的提交。
    }

    private void busy(String progress, boolean wallpaperWriting) { // 任一读写期间锁定编辑，关闭按钮始终可用。
        pending = progress != null || wallpaperWriting; // 同步拦截已排队的重复点击。
        for (View view : new View[]{enabled, theme, incoming, outgoing, radius, clock, size, wallpaper, resetButton, saveButton}) { // 都按原交互规则锁定，避免后台回执覆盖新编辑。
            view.setEnabled(!pending); // 读写未完成时禁止操作。
        }
        saveButton.setText(progress == null ? "保存" : progress); // 原按钮不显示背景保存进度。
        saveWallpaperButton.setText(wallpaperWriting ? "保存背景配置中" : "保存背景配置"); // 始终标明仅提交背景配置，避免读写结束后恢复为误导名称。
        updateWallpaperButton(); // 背景按钮仍受选择是否已落盘的约束。
    }

    private void notice(String message) { // 只发送当前操作的短暂反馈。
        Toast.makeText(host.getApplicationContext(), message, Toast.LENGTH_LONG).show(); // 提示不持有已退出的 Activity。
    }

    private EditText field(String title, String hint, boolean numeric) { // 统一颜色和尺寸输入控件。
        EditText edit = new EditText(context); // 保留原生编辑、粘贴和错误提示。
        edit.setId(View.generateViewId()); // 为读屏标签建立独立目标。
        section(title).setLabelFor(edit.getId()); // 字段已有值时仍保留可读名称。
        edit.setSingleLine(true); // 一个字段只接收一个值。
        edit.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); // 保留负号供校验拒绝，不把负数悄悄变成正数。
        edit.setHint(hint); // 说明字段格式与默认行为。
        edit.addTextChangedListener(this); // 输入后刷新草稿而不写盘。
        row(edit); // 编辑区占满可用行宽。
        return edit; // 供回填和校验定位。
    }

    private static String[] wallpaperLabels() { // 直接从枚举取得真实选项名，与选择下标一一对应。
        String[] labels = new String[WALLPAPERS.length]; // 给每种背景分配一个可读的选项。
        for (int i = 0; i < labels.length; i++) { // 保持与枚举数组的同一顺序。
            labels[i] = WALLPAPERS[i].label(); // 显示契约名称而非内部常量名。
        }
        return labels; // 供系统单选控件呈现和播报。
    }

    private Spinner choices(String title, String... values) { // 构建固定顺序的原生单选列表。
        Spinner spinner = new Spinner(context); // 跟随面板的日夜主题。
        spinner.setId(View.generateViewId()); // 避免与兄弟控件标签混淆。
        section(title).setLabelFor(spinner.getId()); // 让读屏区分主题、时间和背景。
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, values); // 用系统布局显示当前值。
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); // 弹出时显示原生单选条目。
        spinner.setAdapter(adapter); // 固定下标与配置枚举的对应关系。
        spinner.setMinimumHeight(dp(48)); // 保留足够大的点击区域。
        spinner.setOnItemSelectedListener(this); // 选择改变后同步预览。
        row(spinner); // 在字段名下方展示当前值。
        return spinner; // 供回显和构造草稿读取。
    }

    private TextView section(String title) { // 为各分区生成一致的蓝色标签。
        TextView text = label(title, 15, accent); // 与普通说明区分。
        text.setPadding(0, dp(14), 0, dp(2)); // 用留白分隔相邻字段。
        row(text); // 插入当前表单末尾。
        return text; // 返回标签以便关联输入框。
    }

    private void row(View child) { // 给标题栏以外的各行统一左右边距。
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); // 行宽铺满，高度跟随系统字号。
        params.setMargins(dp(18), 0, dp(18), 0); // 与顶部标题对齐。
        body.addView(child, params); // 子控件不覆盖已有行。
    }

    private LinearLayout column(int pad) { // 构建表单或预览的纵向容器。
        LinearLayout column = new LinearLayout(context); // 使用对话框的主题上下文。
        column.setOrientation(LinearLayout.VERTICAL); // 自动按内容高度向下排列。
        column.setPadding(dp(pad), dp(pad), dp(pad), dp(pad)); // 按指定密度无关尺寸留白。
        return column; // 交回独立容器。
    }

    private TextView label(String text, int sp, int color) { // 创建可换行的原生文字。
        TextView view = new TextView(context); // 遵循系统字体。
        view.setText(text); // 填入标签或本地示例。
        view.setTextSize(sp); // 使用系统字号缩放。
        view.setTextColor(color); // 设置对应底色下的文字颜色。
        if (sp >= 15) view.setTypeface(Typeface.DEFAULT_BOLD); // 仅标题和分区标签加粗。
        return view; // 交给调用方定位。
    }

    private GradientDrawable rounded(int fill) { // 创建独立的纯色媒体示意背景。
        GradientDrawable shape = new GradientDrawable(); // 不复用其他视图的可变底图。
        shape.setColor(fill); // 填充指定颜色。
        shape.setCornerRadius(dp(10)); // 仅控制卡片外形，不覆盖气泡半径。
        return shape; // 只供本页媒体示意使用。
    }

    private int dp(int value) { // 将布局和草稿中的 dp 转为当前屏幕像素。
        return Math.round(value * context.getResources().getDisplayMetrics().density); // 避免低密度下直接截断。
    }

    private void wallpaperSelectionChanged() { // 背景选择变化只更新本页底图和提交状态。
        if (binding) return; // 首次回显期间等待两类配置就绪。
        refreshWallpaper(); // 不重建气泡，也不访问存储。
        updateWallpaperButton(); // 选择回磁盘值时立即禁止重复写入。
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {} // 不保留编辑前的输入，只读最终草稿。
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {} // 等待编辑完成再统一刷新。
    @Override public void afterTextChanged(Editable s) { refresh(); } // 每次编辑完成仅更新示例。
    @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { // 按下拉项类别刷新本地示例。
        if (parent == wallpaper) wallpaperSelectionChanged(); // 背景切换不碰气泡字段或磁盘。
        else refresh(); // 主题与时间沿用原示例刷新路径。
    }
    @Override public void onNothingSelected(AdapterView<?> parent) { // 选择暂失不视为一次提交。
        if (parent == wallpaper) wallpaperSelectionChanged(); // 无有效背景时仅回退预览并禁用保存。
    }
    @Override public void onViewAttachedToWindow(View view) {} // 仅观察原窗口分离，不自动重开对话框。
    @Override public void onViewDetachedFromWindow(View view) { dialog.dismiss(); } // 宿主退出时不留下独立窗口。
}
