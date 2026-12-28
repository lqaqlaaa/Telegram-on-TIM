package io.github.lqaqlaaa.tot; // 仅供同包的 TIM 设置入口调用。

import android.app.Activity; // 借用宿主的窗口令牌，不再注册模块页面。
import android.app.AlertDialog; // 用原生对话框固定底部操作栏。
import android.content.Context; // 让控件统一使用面板主题。
import android.graphics.Color; // 设置标题颜色并解析校验过的六位色值。
import android.graphics.Typeface; // 区分标题与普通文字。
import android.graphics.drawable.GradientDrawable; // 绘制预览区及媒体示意块的纯色圆角底。
import android.os.Build; // 限定系统自动深色开关的可用版本。
import android.os.Handler; // 将保存结果送回主线程。
import android.os.Looper; // 识别宿主界面线程。
import android.text.Editable; // 接收输入后的完整字段值。
import android.text.InputType; // 区分颜色键盘与尺寸键盘。
import android.text.TextWatcher; // 键入、粘贴和清空都刷新草稿。
import android.view.Gravity; // 固定收发方向和媒体示例的对齐方式。
import android.view.View; // 管理控件状态与宿主窗口的分离事件。
import android.view.WindowManager; // 处理打开面板时窗口令牌刚失效的情况。
import android.widget.AdapterView; // 监听主题与时间选项。
import android.widget.ArrayAdapter; // 用系统布局展示有序选项。
import android.widget.EditText; // 接收颜色和尺寸并定位校验错误。
import android.widget.LinearLayout; // 从上至下排列设置与预览。
import android.widget.ScrollView; // 让小屏或大字号下的末项仍可到达。
import android.widget.Spinner; // 按配置编号展示单选项。
import android.widget.Switch; // 提供总开关的原生交互。
import android.widget.TextView; // 展示标签、说明及本地示例。
import android.widget.Toast; // 只通知仍停留在当前面板的用户。
import java.lang.ref.WeakReference; // 不让排队的任务持有窗口或控件树。
import java.util.Locale; // 用固定区域回显十六进制颜色。
import java.util.concurrent.Executor; // 串行执行同步提交。
import java.util.concurrent.Executors; // 避免重开面板时并发写入互相覆盖。

final class SettingsActivity implements TextWatcher, AdapterView.OnItemSelectedListener, View.OnAttachStateChangeListener { // 每个对话框独立持有一份草稿。
    private static final Executor IO = Executors.newSingleThreadExecutor(); // 队列只接收不可变配置和界面弱引用。
    private static final String[] TIMES = {"21:08", "21:08:05", "9:08 PM", "9:08:05 PM", ""}; // 同一示例时刻对应五种格式，末项隐藏时间。
    private static final String EFFECT = "更改总开关后请重启 TIM；其余设置保存后重新进入会话生效。"; // 区分两种生效时机。
    private final Activity host; // 生命周期只跟随当前 TIM 设置页。
    private final AlertDialog dialog; // 校验和提交时保留当前面板。
    private final Context context; // 统一采用原生日夜对话框样式。
    private final boolean night; // 缓存本次打开时的 TIM 深浅色。
    private final int accent; // 使用经典蓝区分分区标签。
    private final LinearLayout body; // 保存可滚动的表单根布局。
    private final Switch enabled; // 总开关关闭时也允许编辑下一次启用的配置。
    private final Spinner theme, clock; // 选项下标直接对应主题与时间编号。
    private final EditText incoming, outgoing, radius, size; // 收发颜色、圆角和统一长边各自独立编辑。
    private final TextView caption; // 说明预览是否有效，不把草稿当作已保存设置。
    private final LinearLayout preview; // 只绘制本地示例，不使用真实消息。
    private boolean binding = true; // 批量回显结束前不读取半成品。
    private boolean saving; // 阻止重复提交以及回显覆盖后续编辑。

    static void show(Activity host) { // 供 TIM 设置项的点击回调创建原生面板。
        if (host == null) return; // 缺少窗口时不尝试使用应用上下文弹窗。
        if (Looper.myLooper() != Looper.getMainLooper()) { // 非界面线程进入时先切回主线程。
            host.runOnUiThread(() -> show(host)); // 真正显示前重新判定宿主状态。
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
        enabled = new Switch(context); // 由系统提供点击、滑动及读屏状态。
        enabled.setText("启用聊天外观"); // 标明总开关影响整个聊天样式。
        enabled.setSwitchPadding(dp(12)); // 分开文字和滑块。
        enabled.setMinHeight(dp(50)); // 提供整行触摸区域。
        row(enabled); // 放在所有外观选项之前。
        row(label(EFFECT, 14, night ? 0xffbacddd : 0xff526779)); // 首次打开即可看到生效条件。
        theme = choices("气泡主题", "跟随 TIM 经典", "经典日间", "深色", "日间蓝"); // 下标依次对应主题零至三。
        incoming = field("接收气泡颜色", "留空跟随主题，如 FFFFFF", false); // 空值与纯黑独立表示。
        outgoing = field("发送气泡颜色", "留空跟随主题，如 D9FDD3", false); // 发送侧可独立恢复主题色。
        radius = field("圆角半径（dp）", "0 至 24", true); // 零表示直角。
        clock = choices("消息时间", "24 小时 · 21:08", "24 小时 · 21:08:05", "12 小时 · 9:08 PM", "12 小时 · 9:08:05 PM", "不显示"); // 与时间格式编号一一对应。
        size = field("图片和表情统一长边（dp）", "0 保留原始，或 72 至 240", true); // 原始尺寸不等同于最小尺寸。
        caption = section("样式预览"); // 在示例前提示草稿状态。
        preview = column(10); // 预览四周保留聊天背景。
        preview.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // 物理左侧接收、右侧发送。
        row(preview); // 将预览放在所有可编辑项之后。
        body.setPadding(0, 0, 0, dp(16)); // 让预览与按钮栏保持间距。
        dialog = builder.setView(page).setNegativeButton("关闭", null).setNeutralButton("默认", null).setPositiveButton("保存", null).create(); // 显示后接管默认和保存，避免自动关闭。
        enabled.setOnCheckedChangeListener((button, checked) -> refresh()); // 关闭时仍保留样式示例并明确状态。
        bind(Appearance.current()); // 进入时只回显当前配置，不写盘。
    }

    private void open() { // 展示成功后才挂接控件与窗口监听。
        View decor = host.getWindow().getDecorView(); // 监听宿主设置页本身的退出。
        dialog.setOnDismissListener(d -> decor.removeOnAttachStateChangeListener(this)); // 正常关闭后解除宿主对面板的引用。
        dialog.show(); // 创建按钮并取得窗口令牌。
        decor.addOnAttachStateChangeListener(this); // 旋转或退出导致窗口分离时主动收起对话框。
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> { // 恢复默认只编辑草稿。
            bind(Appearance.defaults()); // 统一从配置契约读取全部默认值。
            notice("已回填默认值，点击保存后写入。"); // 不声称已经持久化。
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save()); // 校验失败不自动关闭面板。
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
        refresh(); // 使用完整的表单更新示例。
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

    private void refresh() { // 根据草稿即时更新两侧气泡、时间及媒体大小示意。
        if (binding) return; // 等待所有控件完成回填。
        Appearance a = draft(false); // 不因临时空值弹出错误。
        if (a == null) { // 不让旧示例被误解为当前输入的效果。
            caption.setText("预览暂停，请检查颜色和尺寸"); // 提醒用户补全输入。
            preview.setVisibility(View.INVISIBLE); // 保留预览占位，避免编辑时滚动突跳。
            return; // 不绘制未经校验的颜色和尺寸。
        }
        caption.setText(a.enabled ? "样式预览 · 示例对话" : "样式预览 · 总开关已关闭"); // 预览不代表已经启用。
        preview.setVisibility(View.VISIBLE); // 合法输入恢复显示。
        preview.removeAllViews(); // 仅替换本地示例，不累加旧视图。
        boolean dark = a.theme == 2 || (a.theme == 0 && night); // 只有跟随模式使用当前宿主昼夜。
        preview.setBackground(rounded(dark ? 0xff0e1621 : a.theme == 3 ? 0xffc8ddec : 0xffdbe7d3)); // 聊天衬底随所选主题切换。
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

    private void save() { // 主线程完成校验和快照，后台只执行同步写入。
        if (saving) return; // 连续点击不重复入队。
        Appearance value = draft(true); // 保存前定位第一个错误字段。
        if (value == null) return; // 失败不更改任何配置。
        busy(true); // 冻结本次草稿，避免旧回执覆盖新输入。
        WeakReference<SettingsActivity> target = new WeakReference<>(this); // 回调不强持面板。
        WeakReference<Activity> owner = new WeakReference<>(host); // 排队时不延长宿主生命周期。
        IO.execute(() -> { // 仅捕获两份弱引用及不可变值。
            boolean ok = commit(owner.get(), value); // 在工作线程等待真实保存结果。
            new Handler(Looper.getMainLooper()).post(() -> { // 控件更新只回到主线程执行。
                SettingsActivity panel = target.get(); // 到交付时才取面板。
                if (panel == null || !panel.dialog.isShowing() || panel.host.isFinishing() || panel.host.isDestroyed()) return; // 已关闭或重建的窗口不接收通知。
                panel.busy(false); // 成功和失败均恢复操作能力。
                if (ok) panel.bind(value); // 仅回显获确认的快照，失败保留原输入供重试。
                panel.notice(ok ? "已保存。" + EFFECT : "保存失败，请检查存储空间后重试。"); // 不把写盘结果说成会话已刷新。
            });
        });
    }

    private static boolean commit(Activity host, Appearance value) { // 静态方法只在提交期间借用宿主。
        if (host == null) return false; // 窗口已回收时不再启动写入。
        try { // 将存储异常隔离在工作线程内。
            return value.save(host); // 同步布尔值是唯一成功依据。
        } catch (RuntimeException failed) { // 宿主偏好不可用时仍需解除忙碌状态。
            return false; // 不向界面泄露异常细节或偏好内容。
        }
    }

    private void busy(boolean active) { // 保存时暂时锁住表单，仍允许关闭对话框。
        saving = active; // 记住是否已有提交在途。
        for (View view : new View[]{enabled, theme, incoming, outgoing, radius, clock, size, dialog.getButton(AlertDialog.BUTTON_NEUTRAL), dialog.getButton(AlertDialog.BUTTON_POSITIVE)}) { // 覆盖全部能改变草稿的入口。
            view.setEnabled(!active); // 恢复编辑后可再次校验或提交。
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(active ? "保存中" : "保存"); // 让等待状态可见。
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

    private Spinner choices(String title, String... values) { // 构建固定顺序的原生单选列表。
        Spinner spinner = new Spinner(context); // 跟随面板的日夜主题。
        spinner.setId(View.generateViewId()); // 避免与兄弟控件标签混淆。
        section(title).setLabelFor(spinner.getId()); // 让读屏可辨主题与时间。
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

    private GradientDrawable rounded(int fill) { // 创建独立的纯色预览背景。
        GradientDrawable shape = new GradientDrawable(); // 不复用其他视图的可变底图。
        shape.setColor(fill); // 填充指定颜色。
        shape.setCornerRadius(dp(10)); // 仅控制卡片外形，不覆盖气泡半径。
        return shape; // 供媒体和对话预览使用。
    }

    private int dp(int value) { // 将布局和草稿中的 dp 转为当前屏幕像素。
        return Math.round(value * context.getResources().getDisplayMetrics().density); // 避免低密度下直接截断。
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {} // 不保留编辑前的输入，只读最终草稿。
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {} // 等待编辑完成再统一刷新。
    @Override public void afterTextChanged(Editable s) { refresh(); } // 每次编辑完成仅更新示例。
    @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { refresh(); } // 切换主题或时间后更新示例。
    @Override public void onNothingSelected(AdapterView<?> parent) {} // 固定的非空选项不在暂失选择时写入默认值。
    @Override public void onViewAttachedToWindow(View view) {} // 仅观察原窗口分离，不自动重开对话框。
    @Override public void onViewDetachedFromWindow(View view) { dialog.dismiss(); } // 宿主退出时不留下独立窗口。
}
