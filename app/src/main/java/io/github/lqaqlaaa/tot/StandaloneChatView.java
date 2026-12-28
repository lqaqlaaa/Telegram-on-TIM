package io.github.lqaqlaaa.tot; // 只与同包的会话契约、时间线和纯外观计算共享数据。

import android.content.Context; // 构建本页自己的控件。
import android.content.res.Configuration; // 跟随系统昼夜模式。
import android.graphics.Color; // 计算自选气泡与正文的对比度。
import android.graphics.Rect; // 保存本窗口扣除遮挡后的可见范围。
import android.graphics.Typeface; // 区分标题、昵称和普通正文。
import android.graphics.drawable.GradientDrawable; // 独立绘制气泡与日期底板。
import android.os.Looper; // 把异步返回的状态移交主线程。
import android.text.Editable; // 监听用户输入后的真实文本。
import android.text.InputType; // 保留多行编辑和换行能力。
import android.text.TextUtils; // 比较未裁剪的草稿并处理标题省略。
import android.text.TextWatcher; // 输入变化只更新发送按钮，不触发发送。
import android.view.ContextThemeWrapper; // 使用系统控件主题，隔离外部控件样式。
import android.view.Gravity; // 控制左右气泡、标题与日期的对齐。
import android.view.View; // 提供列表复用与动作入口的基础类型。
import android.view.ViewGroup; // 接收列表适配器的父容器参数。
import android.view.ViewTreeObserver; // 跟踪键盘开闭后本页的实际可见区域。
import android.view.inputmethod.EditorInfo; // 只接受输入法明确选择的发送动作。
import android.view.inputmethod.InputMethodManager; // 返回前关闭本页唤起的软键盘。
import android.widget.BaseAdapter; // 让列表只创建并复用可见行。
import android.widget.EditText; // 由页面独立持有草稿。
import android.widget.FrameLayout; // 充当独立页面根容器。
import android.widget.LinearLayout; // 排列栏位、消息元素与输入区。
import android.widget.ListView; // 使用系统的惰性布局、滚动和回收机制。
import android.widget.TextView; // 直接呈现纯文本，不解析外来布局或富文本。
import java.time.Instant; // 把有效纪元秒转换为日期。
import java.time.ZoneId; // 分组和显示共享本轮时区。
import java.time.format.DateTimeFormatter; // 复用不可变日期格式器。
import java.util.Collections; // 发布只读的列表版本。
import java.util.List; // 约束消息和分组行的顺序。
import java.util.Locale; // 固定中文日期格式。
import java.util.Objects; // 构造时校验必需的回调。
import java.util.concurrent.atomic.AtomicLong; // 防止旧的排队渲染覆盖新快照。

final class StandaloneChatView extends FrameLayout { // 页面完全由模块创建，不依赖原聊天控件。
    interface Actions { // 将交互交给外层，视图不碰会话服务。
        void back(); // 用户要求退出当前会话。
        void refresh(); // 用户主动重新请求真实消息。
        void send(String text); // 传递未裁剪的草稿，不在此推断发送成功。
    }

    private static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT; // 让页面或栏位占满可用空间。
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT; // 按文字实测尺寸安排气泡高度。
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA); // 跨年时仍能区分同月同日。
    private final Actions actions; // 仅持有此页约定的三个动作。
    private final AtomicLong version = new AtomicLong(); // 每次发布快照分配递增序号。
    private final LinearLayout header, composer; // 标题区和编辑区不随列表一起回收。
    private final TextView title, status, send; // 保存页面级文字和发送入口。
    private final TextView readOnlyNotice; // 只读提示独占底栏，不覆盖会话状态或历史列表。
    private final EditText draft; // 所有状态共用同一个输入框。
    private final ListView messages; // 保留滚动和可见子项。
    private final TimelineAdapter adapter = new TimelineAdapter(); // 单个适配器负责本页的行回收。
    private final Rect visible = new Rect(); // 重用可见矩形，避免布局期间反复分配。
    private final int[] origin = new int[2]; // 只测量本页在屏幕中的位置。
    private final ViewTreeObserver.OnGlobalLayoutListener fitWindow = this::fitVisibleArea; // 以同一实例注册和解除键盘观察。
    private List<ChatTimeline.Row> rows = Collections.emptyList(); // 初始没有任何虚构消息。
    private ZoneId zone = ZoneId.systemDefault(); // 时间线首次发布前使用本地时区。
    private Appearance style = Appearance.current(); // 读模块内存配置，不访问布局资源。
    private ChatWallpaper appliedWallpaper; // 记录已装到本页的模式；首次为 null，保证构造时安装背景。
    private boolean wallpaperDark; // 记录当前背景对应的明暗状态，用于判断是否需要替换。
    private boolean dark, canSend; // 区分本轮主题和桥授予的发送能力。
    private boolean readOnly; // 只允许由本页的创建方永久开启，不随快照变化。
    private String submitted; // 只跟踪最近一次用户实际提交的原文。

    StandaloneChatView(Context context, Actions actions) { // 入口只需上下文和会话动作。
        super(new ContextThemeWrapper(context, android.R.style.Theme_Material_Light_NoActionBar)); // 使用系统基础样式创建独立树。
        this.actions = Objects.requireNonNull(actions); // 不允许缺少真实回调时假装可用。
        setClickable(true); // 空白处也由本页接收触摸，避免触发背后的界面。
        setSaveFromParentEnabled(false); // 不将消息与输入框状态写入外部页面的层级状态。
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS); // 不把聊天内容交给自动填充服务。
        setLayoutDirection(LAYOUT_DIRECTION_LTR); // 固定接收在左、发送在右，正文仍按内容判断文字方向。
        LinearLayout page = column(); // 自上而下分配标题、状态、列表和输入区。
        addView(page, new FrameLayout.LayoutParams(FULL, FULL)); // 让自有背景和内容覆盖整个挂载区域。
        header = bar(); // 构建轻量的经典蓝色标题栏。
        page.addView(header, FULL, dp(56)); // 固定导航高度，消息区获得剩余空间。
        header.addView(action("返回", this::leave), dp(64), FULL); // 无消息或失败时也始终能返回。
        title = label(18); // 标题使用较大的字号。
        title.setTypeface(Typeface.DEFAULT_BOLD); // 让会话名与两侧动作区分开。
        title.setTextColor(Color.WHITE); // 浅色与深色标题栏都使用白色文字。
        title.setGravity(Gravity.CENTER_VERTICAL); // 会话名在栏内垂直居中。
        singleLine(title); // 超长名称只省略尾部，不挤出刷新按钮。
        header.addView(title, new LinearLayout.LayoutParams(0, FULL, 1f)); // 把两个按钮之间的宽度分给会话名。
        header.addView(action("刷新", actions::refresh), dp(64), FULL); // 刷新只发通知，不改动本页草稿。
        status = label(14); // 页面状态不作为会话消息插入。
        status.setGravity(Gravity.CENTER); // 无记录时居中，已有记录时位于顶部。
        status.setPadding(dp(16), dp(10), dp(16), dp(10)); // 边缘留出状态文字的阅读空间。
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE); // 状态变化时不打断正在进行的朗读。
        page.addView(status, FULL, WRAP); // 后续按是否有消息切换状态区权重。
        messages = new ListView(getContext()); // 只使用本页的消息行，不接入其他适配器。
        messages.setDivider(null); // 用气泡间距代替系统分割线。
        messages.setSelector(android.R.color.transparent); // 不绘制整行的系统选中底色。
        messages.setCacheColorHint(Color.TRANSPARENT); // 快速滚动时仍露出本页背景。
        messages.setStackFromBottom(true); // 短会话从输入框上方开始排列。
        messages.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL); // 键盘改变高度时仅在原本触底的情况下跟随末尾。
        messages.setPadding(0, dp(5), 0, dp(5)); // 避开首尾栏的边界。
        messages.setAdapter(adapter); // 全部刷新沿用这个回收池。
        page.addView(messages, new LinearLayout.LayoutParams(FULL, 0, 1f)); // 将可用高度留给滚动视口。
        composer = bar(); // 输入区与滚动列表分离。
        composer.setPadding(dp(12), dp(4), dp(4), dp(4)); // 让文字与屏幕边缘保持间距。
        draft = new EditText(getContext()); // 仅创建一次，错误与刷新都不重建。
        draft.setBackground(null); // 不依赖主题提供的编辑框下划线。
        draft.setHint("输入消息"); // 提示文字不是可提交的正文。
        draft.setTextSize(16); // 输入与消息使用一致的正文尺寸。
        draft.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE); // 允许输入多行而不将换行误当发送。
        draft.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); // 请求明确的发送键并减少输入内容留存。
        draft.setMaxLines(5); // 超长草稿改为内部滚动，避免占满消息区。
        draft.setMinHeight(dp(44)); // 单行也保留足够的触摸高度。
        draft.setPadding(dp(4), dp(8), dp(4), dp(8)); // 防止多行输入时上下裁字。
        draft.setOnEditorActionListener((view, id, event) -> { // 区分明确的输入法动作和普通硬件按键。
            if (id != EditorInfo.IME_ACTION_SEND || event != null) return false; // 回车及组合输入由编辑器自行处理。
            sendDraft(); // 与按钮复用完全相同的发送门槛。
            return true; // 已处理明确动作，不额外插入换行。
        });
        composer.addView(draft, new LinearLayout.LayoutParams(0, WRAP, 1f)); // 保留右侧发送入口的固定宽度。
        send = action("发送", this::sendDraft); // 仅由用户操作触发提交。
        composer.addView(send, dp(64), dp(48)); // 保持发送触摸区域稳定。
        page.addView(composer, FULL, WRAP); // 输入栏在键盘上方按内容增高。
        readOnlyNotice = label(13); // 只读提示是独立文字栏，不插入消息列表。
        readOnlyNotice.setText("仅查看聊天记录，暂不支持发送"); // 明确说明本页能力，不误导用户可以重试。
        readOnlyNotice.setGravity(Gravity.CENTER); // 在可用宽度内居中，字体放大时允许自然换行。
        readOnlyNotice.setPadding(dp(12), dp(10), dp(12), dp(10)); // 让提示与历史列表和屏幕边缘保持间距。
        readOnlyNotice.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES); // 让读屏将纯文字作为独立提示读取。
        readOnlyNotice.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE); // 切换时不打断正在朗读的内容。
        readOnlyNotice.setVisibility(GONE); // 普通页面不占位，也不朗读这条提示。
        page.addView(readOnlyNotice, FULL, WRAP); // 只读时在原输入栏位置显示，不遮挡加载、错误或空态。
        draft.addTextChangedListener(new TextWatcher() { // 仅更新动作可用性，绝不在输入过程中发消息。
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { /* 修改前保留当前按钮状态。 */ }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { /* 等输入法完成本次编辑后再判断。 */ }
            @Override public void afterTextChanged(Editable text) { updateSend(); } // 只读取最终编辑内容来更新按钮。
        });
        applyTheme(); // 第一次显示前完成整页着色。
        showState("会话", "正在加载消息…", false); // 在首份快照到达前展示自有加载页并禁止发送。
    }

    private int dp(int value) { // 所有布局尺寸遵循当前显示密度。
        return Math.round(value * getResources().getDisplayMetrics().density); // 以像素整数交给布局参数。
    }

    private LinearLayout column() { // 复用自有纵向容器的初始化规则。
        LinearLayout box = new LinearLayout(getContext()); // 每次创建独立容器，不跨父项共享。
        box.setOrientation(LinearLayout.VERTICAL); // 先排顶部元素，后排正文或列表。
        return box; // 返回尚未挂载的容器。
    }

    private LinearLayout bar() { // 标题栏和输入栏共享横排规则。
        LinearLayout box = new LinearLayout(getContext()); // 使用本页的系统主题。
        box.setOrientation(LinearLayout.HORIZONTAL); // 将动作放在内容两侧。
        box.setGravity(Gravity.CENTER_VERTICAL); // 多行输入时按钮仍保持垂直居中。
        return box; // 各栏独立设置底色。
    }

    private TextView label(int size) { // 以纯文本构造标签，不解析消息中的链接或标记。
        TextView text = new TextView(getContext()); // 不使用应用资源 ID。
        text.setTextSize(size); // 以 sp 跟随用户字体缩放。
        text.setIncludeFontPadding(false); // 紧凑排列昵称、正文与时间。
        return text; // 由各用途单独设置对齐、颜色和内容。
    }

    private void singleLine(TextView text) { // 限制标题、昵称和操作文字的横向空间。
        text.setSingleLine(true); // 避免换行挤压相邻内容。
        text.setEllipsize(TextUtils.TruncateAt.END); // 空间不足时保留便于识别的开头。
    }

    private TextView action(String name, Runnable run) { // 用轻量文字按钮承载明确动作。
        TextView button = label(15); // 统一各按钮字号。
        singleLine(button); // 大字号下不让操作栏换行。
        button.setGravity(Gravity.CENTER); // 整个分配区域可点击。
        button.setTextColor(Color.WHITE); // 默认匹配标题栏，发送键由主题覆盖。
        button.setText(name); // 显式文字同时供辅助功能朗读。
        button.setFocusable(true); // 支持键盘焦点导航。
        button.setOnClickListener(view -> run.run()); // 不在创建或状态刷新时执行动作。
        return button; // 宽高按所在栏单独指定。
    }

    private void leave() { // 用户主动返回时先结束当前输入。
        InputMethodManager ime = getContext().getSystemService(InputMethodManager.class); // 获取系统输入法服务。
        if (ime != null && draft.hasFocus()) ime.hideSoftInputFromWindow(draft.getWindowToken(), 0); // 仅收起本页正在使用的键盘。
        actions.back(); // 外部决定如何退出当前会话。
    }

    void showReadOnly() { // 由创建方在主线程调用；本页没有恢复可写的入口。
        if (readOnly) return; // 重复调用不重新触发焦点或布局变化。
        readOnly = true; // 先封住按钮和输入法共用的发送入口，再切换控件。
        if (draft.hasFocus() && draft.getWindowToken() != null) { // 仅收起由本页编辑器占用的键盘。
            InputMethodManager ime = getContext().getSystemService(InputMethodManager.class); // 通过系统服务关闭当前输入法。
            if (ime != null) ime.hideSoftInputFromWindow(draft.getWindowToken(), 0); // 在编辑器仍持有窗口焦点时请求收起。
        }
        draft.setShowSoftInputOnFocus(false); // 不再允许本页草稿框唤起软键盘。
        draft.setOnEditorActionListener(null); // 移除原有输入法发送动作，迟到的回调仍受只读门槛约束。
        draft.setEnabled(false); // 停止编辑但不改动已有草稿内容。
        draft.setFocusable(false); // 不再进入硬件键盘导航或接管输入焦点。
        submitted = null; // 不让切换前的迟到确认改动隐藏的草稿。
        updateSend(); // 现在及后续快照都不能重新启用提交按钮。
        composer.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS); // 输入框和发送按钮退出无障碍遍历。
        composer.setVisibility(GONE); // 整个输入栏腾出布局空间。
        readOnlyNotice.setVisibility(VISIBLE); // 仅展示只读能力说明，不改动会话状态和时间线。
    }

    private boolean writable() { // 判断当前快照和草稿是否同时允许发送。
        if (readOnly || !canSend) return false; // 永久只读优先于快照；普通页临时禁发时仍保留输入和草稿。
        Editable text = draft.getText(); // 直接读取文本，避免每次按键复制整篇草稿。
        for (int i = 0; i < text.length(); i++) { // 找到首个非空白字符即可结束。
            char ch = text.charAt(i); // 逐字符判断普通及全角空白。
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch)) return true; // 仅非空白内容可提交。
        }
        return false; // 空内容不能从输入法绕过按钮限制。
    }

    private void updateSend() { // 让禁用状态既不可点击又清晰可辨。
        send.setEnabled(writable()); // 只更新发送动作，不冻结草稿。
        send.setAlpha(send.isEnabled() ? 1f : 0.45f); // 淡化不可用的发送入口。
    }

    private void sendDraft() { // 只供发送按钮和输入法明确动作调用。
        if (!writable()) return; // 点击时再次检查桥的最新授权。
        submitted = draft.getText().toString(); // 先记原文，兼容桥同步返回确认。
        actions.send(submitted); // 不清框、不造本地消息，等待外部确认。
    }

    void clearSent(String text) { // 外部只在桥明确确认成功后回调此方法。
        if (Looper.myLooper() != Looper.getMainLooper()) { // 不允许异步服务线程直接写编辑器。
            post(() -> clearSent(text)); // 在真正执行时重新比较用户当前草稿。
            return; // 后台线程不再接触控件。
        }
        if (text == null || !text.equals(submitted)) return; // 拒绝其他提交的确认或重复回调。
        submitted = null; // 一次确认只能消费一次。
        if (TextUtils.equals(text, draft.getText())) draft.getText().clear(); // 原文逐字相同才清除，保留用户后续编辑。
    }

    void render(ChatState.Snapshot snapshot) { // 每次只接收完整不可变快照，不持有外部列表引用。
        long ticket = version.incrementAndGet(); // 后来的快照使较早排队的更新失效。
        if (Looper.myLooper() == Looper.getMainLooper()) display(ticket, snapshot); // 主线程首帧同步替换。
        else post(() -> display(ticket, snapshot)); // 异步返回统一改由主线程操作页面。
    }

    private void display(long ticket, ChatState.Snapshot snapshot) { // 先整理本次数据，再一次性发布给适配器。
        if (ticket != version.get()) return; // 忽略已被新状态替换的排队回调。
        applyTheme(); // 刷新同步读取当前主题、时间和圆角设置。
        if (snapshot == null || snapshot.phase() == null || snapshot.messages() == null) { // 缺少必要信息时不显示旧会话。
            replace(Collections.emptyList()); // 清空可见行，不改输入框。
            showState("会话", "无法读取会话，请刷新重试", false); // 自有故障态不允许发送。
            return; // 失效数据不送入时间线。
        }
        zone = ZoneId.systemDefault(); // 以同一时区计算分组、日期和时钟。
        List<ChatTimeline.Row> next; // 完整时间线验证通过后才替换当前列表。
        try { // 将数据异常限制在独立页面内。
            next = ChatTimeline.rows(snapshot.messages(), snapshot.group(), zone); // 原样接收只读时间线，不重排或替换任何真实行。
            if (next.size() != snapshot.messages().size()) throw new IllegalStateException(); // 行数不符属于显示失败，不能冒充空会话或悄悄丢弃记录。
        } catch (RuntimeException invalid) { // 异常详情可能含会话信息，不直接输出。
            replace(Collections.emptyList()); // 不发布半份或已过期的消息集合。
            showState(snapshot.title(), "消息无法显示，请刷新重试", false); // 保持返回和刷新入口可用。
            return; // 不使用错误状态授予发送能力。
        }
        replace(next); // 直接使用原行的日期、接缝和昵称标志。
        String note = snapshot.status(); // 优先展示外层提供的用户可读说明。
        if (TextUtils.isEmpty(note)) { // 外层未附说明时提供真实的状态提示。
            note = switch (snapshot.phase()) { // 明确区分加载、失败和已完成。
                case LOADING -> "正在加载消息…"; // 刷新已有消息时可在列表上方继续提示。
                case ERROR -> "消息加载失败，请刷新重试"; // 提示可执行的恢复动作。
                case READY -> rows.isEmpty() ? "暂无消息" : ""; // 只有真实零行才进入空态，不支持的行也占原位置。
            };
        }
        showState(snapshot.title(), note, snapshot.phase() == ChatState.Phase.READY && snapshot.canSend()); // 非就绪或桥禁发时仅允许编辑。
    }

    private void showState(String name, String note, boolean allowed) { // 状态切换不重建页面或清除草稿。
        title.setText(TextUtils.isEmpty(name) ? "会话" : name); // 标题缺失时不露出上次会话名。
        boolean empty = rows.isEmpty(); // 真实行数决定状态区是否占据主视口。
        status.setMaxLines(empty ? 5 : 2); // 大段状态说明不挤掉整个列表。
        status.setEllipsize(TextUtils.TruncateAt.END); // 长说明省略尾部。
        status.setText(note); // 不把状态写成发送者消息。
        status.setVisibility(TextUtils.isEmpty(note) ? GONE : VISIBLE); // 正常会话不给空提示占位。
        status.setLayoutParams(new LinearLayout.LayoutParams(FULL, empty ? 0 : WRAP, empty ? 1f : 0f)); // 空态居中，非空态仅占一条说明。
        messages.setVisibility(empty ? GONE : VISIBLE); // 无记录时完全由本页状态区接管。
        canSend = allowed; // 采用这一份快照的真实能力。
        updateSend(); // 根据保留的草稿立即恢复或禁用按钮。
    }

    private void replace(List<ChatTimeline.Row> next) { // 触底时跟随新消息，上翻时按消息键保留阅读位置。
        int first = messages.getFirstVisiblePosition(); // 取可见首行在旧数据中的索引。
        View top = messages.getChildAt(0); // 记录首行像素偏移，以适配部分滚出屏幕的气泡。
        View last = messages.getChildAt(messages.getChildCount() - 1); // 最后一条长消息可能仅露出开头。
        boolean bottom = last == null || (messages.getLastVisiblePosition() == rows.size() - 1 && last.getBottom() <= messages.getHeight() - messages.getPaddingBottom() + 1); // 只有看见最后一行底部才自动跟随。
        String key = first >= 0 && first < rows.size() ? rows.get(first).message().key() : null; // 用稳定消息键跨越前插历史记录。
        int offset = top == null ? 0 : top.getTop() - messages.getPaddingTop(); // 排除列表自身的顶部留白。
        rows = next; // 替换数据后再通知适配器。
        adapter.notifyDataSetChanged(); // 复用已有行并重绑全部可见属性。
        if (rows.isEmpty()) return; // 空状态没有合法选择位置。
        if (bottom) { // 首次显示或用户正在阅读最新消息。
            messages.setSelection(rows.size() - 1); // 滚动到真实消息末尾，不创建占位项。
            return; // 不再恢复上方锚点。
        }
        int anchor = Math.max(0, Math.min(first, rows.size() - 1)); // 锚点已被删除时优先保留相邻位置。
        if (!TextUtils.isEmpty(key)) { // 无有效键时不误认另一条无键消息。
            for (int i = 0; i < rows.size(); i++) { // 只在刷新且上翻时寻找阅读锚点。
                if (key.equals(rows.get(i).message().key())) { // 真实消息键匹配后恢复其相对高度。
                    anchor = i; // 允许前面新增或移除记录。
                    break; // 首个匹配已经足够。
                }
            }
        }
        messages.setSelectionFromTop(anchor, offset); // 恢复上翻位置而非强制跳到底部。
    }

    private void applyTheme() { // 用模块外观、壁纸和与设置相同的昼夜信号统一绘制本页。
        style = Appearance.current(); // 同一轮绑定共享同一份不可变外观配置。
        boolean followsNight = style.theme == 0 && HostPalette.night(getContext()); // 只在跟随模式询问宿主昼夜，不读宿主控件或配色。
        dark = style.theme == 2 || followsNight; // 固定深色始终用深色；两个固定日间主题不随宿主改变。
        applyWallpaper(); // 构造即安装已保存的背景，加载和故障也不显示宿主底图。
        header.setBackgroundColor(dark ? 0xFF242F3D : 0xFF517DA2); // 经典蓝色导航栏与深蓝模式分别着色。
        composer.setBackgroundColor(dark ? 0xFF242F3D : Color.WHITE); // 编辑区域与消息背景分隔。
        readOnlyNotice.setBackgroundColor(dark ? 0xFF242F3D : Color.WHITE); // 只读栏与普通输入栏沿用同一套明暗底色。
        readOnlyNotice.setTextColor(dark ? 0xFFBCD5EA : 0xFF345369); // 浅色、深色主题都能清晰辨认只读提示。
        status.setTextColor(dark ? 0xFFBCD5EA : 0xFF345369); // 保持提示在两种背景下可辨认。
        draft.setTextColor(dark ? Color.WHITE : 0xFF17212B); // 输入文字跟随主题。
        draft.setHintTextColor(dark ? 0xFF9BAEC0 : 0xFF657B8B); // 提示色弱于实际输入。
        send.setTextColor(dark ? 0xFF7BC6F7 : 0xFF2174A8); // 发送动作使用高对比强调色。
    }

    private void applyWallpaper() { // 绘图前读取模块快照，同一配置保留现有背景对象。
        ChatWallpaper next = ChatWallpaperStore.current(getContext()); // 从宿主私有配置初始化，之后使用进程快照。
        if (next == appliedWallpaper && dark == wallpaperDark) return; // 渲染新消息时不重复创建底图或扰动布局。
        setBackground(ChatWallpaperDrawable.create(getContext(), next, dark)); // 与设置预览共用同一不透明绘制实现。
        appliedWallpaper = next; // 仅在实际替换后登记已应用的模式。
        wallpaperDark = dark; // 主题明暗变化会触发重新绘制，即使壁纸选项未变。
    }

    @Override public void onWindowFocusChanged(boolean focused) { // 从设置返回时同步外观和背景，无需重查消息。
        super.onWindowFocusChanged(focused); // 保留系统对 View 焦点的处理。
        if (!focused) return; // 暂时离开窗口时不改当前显示内容。
        Appearance previous = style; // 保留上轮外观引用，以发现独立于昼夜的气泡设置变更。
        boolean wasDark = dark; // 记录当前明暗，供宿主不重建窗口的换肤路径比较。
        applyTheme(); // 背景变化会更新 Drawable，未变化的 Drawable 仍复用。
        if (previous != style || wasDark != dark) adapter.notifyDataSetChanged(); // 只有其他外观变了才重绑气泡，单独换背景不动列表。
    }

    @Override protected void onConfigurationChanged(Configuration config) { // 支持页面未重建时直接切换明暗。
        super.onConfigurationChanged(config); // 交给系统更新视图配置。
        applyTheme(); // 同步更新本页各栏颜色。
        adapter.notifyDataSetChanged(); // 重绑可见气泡的底色与文字。
    }

    @Override protected void onAttachedToWindow() { // 只在本页挂载期间关注窗口遮挡。
        super.onAttachedToWindow(); // 先完成系统窗口关联。
        getViewTreeObserver().addOnGlobalLayoutListener(fitWindow); // 同时覆盖键盘弹出、收起和分屏变化。
    }

    @Override protected void onDetachedFromWindow() { // 保证窗口不持有已退出会话的监听器。
        getViewTreeObserver().removeOnGlobalLayoutListener(fitWindow); // 与挂载时的注册成对解除。
        super.onDetachedFromWindow(); // 继续正常回收整页视图。
    }

    private void fitVisibleArea() { // 用本页与窗口可见矩形的交集处理系统栏和输入法。
        if (getHeight() == 0 || getWidth() == 0) return; // 跳过尚未完成测量的首轮回调。
        getWindowVisibleDisplayFrame(visible); // 读取系统报告的可见区域，不查找任何外部控件。
        getLocationOnScreen(origin); // 使用与可见区域一致的屏幕坐标。
        if (!visible.intersect(origin[0], origin[1], origin[0] + getWidth(), origin[1] + getHeight())) return; // 忽略窗口切换期间的空交集。
        int left = visible.left - origin[0], top = visible.top - origin[1]; // 已由父级扣掉的系统栏不会重复计入。
        int right = origin[0] + getWidth() - visible.right, bottom = origin[1] + getHeight() - visible.bottom; // 已随键盘缩小的页面底部差值为零。
        if (left != getPaddingLeft() || top != getPaddingTop() || right != getPaddingRight() || bottom != getPaddingBottom()) setPadding(left, top, right, bottom); // 仅遮挡发生变化时重新布局，避免循环请求。
    }

    private final class TimelineAdapter extends BaseAdapter { // 列表只消费当前冻结版本的消息行。
        @Override public int getCount() { return rows.size(); } // 不为加载或错误额外增加消息。
        @Override public ChatTimeline.Row getItem(int position) { return rows.get(position); } // 直接读取本轮对应行。
        @Override public long getItemId(int position) { return position; } // 不宣称位置是跨快照稳定 ID。
        @Override public boolean isEnabled(int position) { return true; } // 允许列表在非触摸模式按行定位；本页未注册消息点击动作。

        @Override public View getView(int position, View recycled, ViewGroup parent) { // Android 在可见范围内按需绑定。
            Line line = recycled instanceof Line old ? old : new Line(); // 两种方向共享同一行结构和回收池。
            line.bind(getItem(position)); // 每次完整写入方向、分组、正文和时间。
            return line; // 由列表负责加入和回收。
        }
    }

    private final class Line extends LinearLayout { // 一行仅有可选日期和一个自有气泡。
        private final TextView day = label(12), sender = label(14), body = label(16), clock = label(11); // 各元素独立测量，时间不遮挡长正文。
        private final LinearLayout bubble = column(); // 昵称和时间都位于气泡内部。
        private final GradientDrawable shape = new GradientDrawable(); // 复用本行独占的气泡底板。
        private final GradientDrawable badge = new GradientDrawable(); // 日期徽标不与其他消息共享可变背景。
        private final LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(WRAP, WRAP); // 每次绑定都重设左右对齐与留白。

        Line() { // 仅在回收池无可用行时创建控件。
            super(StandaloneChatView.this.getContext()); // 使用本页的系统主题上下文。
            setOrientation(VERTICAL); // 日期在气泡之上，不覆盖正文。
            day.setBackground(badge); // 连接本行自己的日期背景。
            badge.setCornerRadius(dp(12)); // 圆形端点使日期区别于普通消息。
            day.setTextColor(Color.WHITE); // 日期使用白色小字。
            day.setPadding(dp(10), dp(4), dp(10), dp(4)); // 预留徽标内边距。
            LinearLayout.LayoutParams date = new LinearLayout.LayoutParams(WRAP, WRAP); // 徽标宽度跟随日期。
            date.gravity = Gravity.CENTER_HORIZONTAL; // 日期不跟随消息方向偏移。
            date.setMargins(0, dp(5), 0, dp(8)); // 日期与上下两组消息均留出间距。
            addView(day, date); // 日期隐藏时不占布局空间。
            bubble.setBackground(shape); // 设置可按方向和相邻关系更新的气泡形状。
            bubble.setPadding(dp(11), dp(6), dp(11), dp(5)); // 气泡内部给文字和时间保留独立区域。
            sender.setTypeface(Typeface.DEFAULT_BOLD); // 群昵称使用强调字重。
            singleLine(sender); // 超长昵称只占一行。
            sender.setPadding(0, 0, 0, dp(2)); // 昵称与正文间留小间隙。
            bubble.addView(sender, WRAP, WRAP); // 仅分组首条接收消息会显示此区域。
            bubble.addView(body, WRAP, WRAP); // 正文按剩余宽度自然换行，不截断消息。
            clock.setGravity(Gravity.RIGHT); // 时间在气泡右下角对齐。
            clock.setPadding(0, dp(1), 0, 0); // 与正文末行分开，避免相互覆盖。
            LinearLayout.LayoutParams time = new LinearLayout.LayoutParams(WRAP, WRAP); // 按当前时间格式测量宽度。
            time.gravity = Gravity.RIGHT; // 短时间标签仍贴近右边缘。
            bubble.addView(clock, time); // 隐藏时间时不留下空行。
            addView(bubble, place); // 将气泡直接挂载于自有行容器。
        }

        void bind(ChatTimeline.Row row) { // 同一个回收行可以从接收组首变成发送组尾。
            ChatState.Message item = row.message(); // 获取本条真实消息。
            boolean out = item.outgoing(); // 不通过坐标、控件 ID 或昵称猜测收发方向。
            int fill = style.fill(out, dark); // 应用模块官方主题色或用户的单侧覆盖。
            boolean light = Color.luminance(fill) > 0.179f; // 对自定义背景选择对比度更高的黑白正文。
            int ink = light ? Color.BLACK : Color.WHITE; // 每次重绑都重置正文颜色。
            setPadding(dp(10), dp(row.joinPrevious() ? 1 : 6), dp(10), dp(1)); // 同组缩小纵向间隔，新组重新留白。
            place.gravity = out ? Gravity.RIGHT : Gravity.LEFT; // 发送固定靠右，接收固定靠左。
            place.setMargins(out ? dp(44) : 0, 0, out ? 0 : dp(44), 0); // 长文本在另一侧留出方向识别空间。
            bubble.setLayoutParams(place); // 即使正文长度相同也重新应用方向。
            float r = dp(style.radius), join = Math.min(r, dp(4)); // 保留直角设置并缩小相邻角。
            float upper = row.joinPrevious() ? join : r; // 同组上接时收紧靠外上角。
            float lower = row.joinNext() ? join : Math.min(r, dp(2)); // 组尾以更小外角标明方向。
            float leftTop = out ? r : upper, rightTop = out ? upper : r; // 上角按收发方向镜像。
            float leftBottom = out ? r : lower, rightBottom = out ? lower : r; // 下角按收发方向镜像。
            shape.setCornerRadii(new float[]{leftTop, leftTop, rightTop, rightTop, rightBottom, rightBottom, leftBottom, leftBottom}); // 按系统规定的顺时针顺序成对传入半径。
            shape.setColor(fill); // 独立气泡使用本行真实方向的颜色。
            boolean named = !out && row.showSender() && !TextUtils.isEmpty(item.senderName()); // 只在时间线认可且有真实名称的接收组首显示昵称。
            sender.setText(named ? item.senderName() : null); // 隐藏时顺带清除上一条昵称。
            sender.setVisibility(named ? VISIBLE : GONE); // 私聊、发送侧和连续消息不占昵称空间。
            sender.setTextColor(light ? 0xFF26729F : 0xFF8BD1FF); // 昵称根据本行实际底色选择强调色。
            boolean textKind = item.kind() == ChatState.Kind.TEXT; // 只有数据契约明确标为文字才允许读取正文。
            String text = textKind ? item.body() : null; // 未支持类型的正文不读取，也不拼入界面提示。
            boolean hasBody = hasMessageText(text); // 缺失或纯空白文本仍保留真实行，只改其展示内容。
            body.setTextSize(hasBody ? 16 : 13); // 每次重绑重设字号，较小字号将说明与普通正文区分。
            body.setTextColor(ink); // 正文和说明均保持与实际气泡底色的对比。
            body.setText(hasBody ? text : (textKind ? "此消息无可显示的文本" : "暂不支持此消息类型")); // 只显示已分类的原文或本页固定文案，不冒充媒体内容。
            String stamp = MessageClock.format(item.seconds(), zone, style.clock); // 遵循模块时分、秒、十二小时和隐藏选项。
            clock.setText(stamp); // 无效或禁用时间清掉旧标记。
            clock.setTextColor(MessageClock.timeColor(out, fill, ink)); // 与官方主题时间色和自定义气泡对比规则一致。
            clock.setVisibility(stamp == null ? GONE : VISIBLE); // 关闭时间后不给空标签留位。
            long seconds = item.seconds(); // 日期只接受契约规定的秒值。
            boolean dated = row.newDay(); // 日期有效性及归属由时间线判定，不转移到后一行或套用时钟的窄范围。
            day.setText(dated ? DAY.format(Instant.ofEpochSecond(seconds).atZone(zone)) : null); // 跨天时使用分组所用时区显示真实日期。
            badge.setColor(dark ? 0xFF365067 : 0xFF678697); // 主题切换后同步更新复用日期背景。
            day.setVisibility(dated ? VISIBLE : GONE); // 普通行完全收起旧日期。
        }
    }

    private static boolean hasMessageText(String text) { // 只检查有无可显示文本，不裁剪真实正文或参与发送判断。
        if (text == null) return false; // 缺失正文不作为普通消息内容绘制。
        for (int i = 0; i < text.length(); i++) { // 顺序检查字符，首个非空白即可判定。
            char ch = text.charAt(i); // 读当前字符，不改动消息中的空格或换行。
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch)) return true; // 普通、全角及不换行空格均不能单独构成正文。
        }
        return false; // 空串或全空白只使用本页的无文本说明。
    }
}
