package io.github.lqaqlaaa.tot; // 将会话视图限制在 TOT 自有窗口所在包内。

import android.content.Context; // 仅从挂载方取得窗口服务与显示资源。
import android.content.res.ColorStateList; // 为系统进度条与触摸反馈明确提供自有颜色。
import android.content.res.Configuration; // 识别 Android 系统昼夜及字体配置变化。
import android.content.res.Resources; // 创建不继承宿主样式的空白平台主题。
import android.graphics.Color; // 使用透明色关闭系统默认列表选中底板。
import android.graphics.Typeface; // 区分会话标题和普通摘要的字重。
import android.graphics.drawable.ColorDrawable; // 为自有列表提供不透明底板和分隔线。
import android.graphics.drawable.GradientDrawable; // 绘制字符占位与未读数量的简单圆角底板。
import android.graphics.drawable.RippleDrawable; // 使用无模糊、无玻璃效果的原生触摸反馈。
import android.os.Build; // 仅在支持的 Android 版本禁用额外强制变暗。
import android.os.Handler; // 将数据桥的后台回执切回 Android 主线程。
import android.os.Looper; // 判断并指定唯一的视图更新线程。
import android.text.TextUtils; // 判断缺失字符串并为较长摘要设置尾部省略。
import android.view.ContextThemeWrapper; // 保留窗口服务但替换为独立的平台控件主题。
import android.view.Gravity; // 对齐标题、状态、时间与未读计数。
import android.view.View; // 控制列表、状态及缺失字段的可见性。
import android.view.ViewGroup; // 为列表回收行提供父容器和布局参数。
import android.widget.BaseAdapter; // 仅使用 Android 自带的可见行回收机制。
import android.widget.FrameLayout; // 在相同内容区域互斥显示状态与真实列表。
import android.widget.LinearLayout; // 纵向排列导航栏和自有会话内容。
import android.widget.ListView; // 只创建可见会话行，避免一次生成整份列表控件。
import android.widget.ProgressBar; // 以明确进度状态表示真实数据仍在读取。
import android.widget.ScrollView; // 使放大字体和长失败信息仍可滚动阅读。
import android.widget.TextView; // 使用原生纯文本组件呈现真实字段和明确的状态说明。
import java.time.Instant; // 仅按契约将真实毫秒值转换为时间点。
import java.time.ZoneId; // 每次绑定使用当前设备时区，不缓存旧时区。
import java.time.format.DateTimeFormatter; // 根据已有外观选项显示真实时间。
import java.util.ArrayList; // 复制数据桥给出的列表，隔离后续列表结构变化。
import java.util.Collections; // 发布只读快照，不生成示例会话。
import java.util.List; // 约束对外渲染入口及内部数据快照的类型。
import java.util.Locale; // 让时间格式采用当前系统语言。
import java.util.Objects; // 缺少真实导航或重试回调时立即暴露接线错误。
import java.util.concurrent.atomic.AtomicLong; // 阻止较旧的排队状态覆盖较新的真实结果。
import java.util.function.Consumer; // 将点击的原始条目交还窗口，不在视图内打开宿主页面。

final class ClientConversationView extends LinearLayout { // 全部布局和适配器均由 TOT 创建，不复用 TIM 视图。
    record Item(int chatType, String peerId, String title, String preview, long unread, long timeMillis, boolean navigable, String unavailableReason) { // 保留源许可、拒绝原因和完整长整型未读；时间固定为毫秒，零或负数代表缺失。
        Item(int chatType, String peerId, String title, String preview, long unread, long timeMillis) { // 保留六参源码兼容入口，原 int 未读调用可无损提升为 long。
            this(chatType, peerId, title, preview, unread, timeMillis, validTarget(chatType, peerId), ""); // 仅兼容调用按严格 UID 或群号推导许可；主线八参传入的源裁定不在这里重写。
        }
    }
    private static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT; // 用于占满所属导航栏或内容区域。
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT; // 让行高随文字和系统字体缩放自然增长。
    private final Handler main = new Handler(Looper.getMainLooper()); // 所有异步发布均投递到同一主线程。
    private final AtomicLong revision = new AtomicLong(); // 每次状态发布递增，丢弃已过期的排队操作。
    private final Consumer<Item> open; // 仅把支持类型且标识存在的真实条目交回主线。
    private final Runnable retry; // 重试只通知调用方重新读取，不访问任何账号或消息服务。
    private final LinearLayout header; // 导航栏不随列表滚动，始终保留设置入口。
    private final TextView title, settings, legend, status, detail, retryButton; // 保留所有非列表文字以便统一重新着色。
    private final ListView list; // 页面只持有自有列表，不接入宿主适配器。
    private final ScrollView stateScroll; // 加载、失败与真实空列表使用同一个可滚动状态区域。
    private final ProgressBar progress; // 只在加载期间显示，不用虚构列表占位。
    private final Rows adapter = new Rows(); // 同一页面始终复用一个原生适配器实例。
    private List<Item> items = Collections.emptyList(); // 构造阶段没有会话数据，也不宣称已读取到空列表。
    private Appearance appearance; // 本轮颜色和时间格式均取自同一份已发布外观快照。
    private ClientTheme palette; // 用现有主题解析器统一导航、列表、状态与动作配色。

    ClientConversationView(Context context, Consumer<Item> open, Runnable settings, Runnable retry) { // 按固定集成契约创建实际 Android 页面，不读取业务数据。
        super(platform(context)); // 在创建任何子控件前隔离宿主主题，避免首帧套用 TIM 样式。
        this.open = Objects.requireNonNull(open, "缺少会话打开回调"); // 不允许用空导航伪装可点击会话。
        this.retry = Objects.requireNonNull(retry, "缺少会话重试回调"); // 重试必须接到主线的真实读取动作。
        Objects.requireNonNull(settings, "缺少设置回调"); // 设置入口始终有实际接线，不放置空操作。
        setOrientation(VERTICAL); // 顶部导航固定，下方内容获得剩余高度。
        setClickable(true); // 空白区域也由自有页面接收触摸，不穿透到背后控件。
        setSaveFromParentEnabled(false); // 不把会话内容交给外部窗口的视图层级保存。
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS); // 会话名称和摘要不交给自动填充服务。
        if (Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false); // 已按自有色板绘制，不接受系统二次反色。
        header = new LinearLayout(getContext()); // 导航栏由自有原生容器创建。
        header.setGravity(Gravity.CENTER_VERTICAL); // 大字体下仍使标题与设置动作垂直对齐。
        header.setMinimumHeight(dp(56)); // 只约束最小高度，放大字体后允许导航栏增高。
        header.setPadding(dp(16), dp(4), dp(4), dp(4)); // 给标题留边，同时保留足够的设置触摸区。
        title = label(20); // 导航标题使用可随系统缩放的字号。
        title.setText("会话"); // 这是页面名称，不是虚构会话或账号身份。
        title.setTypeface(Typeface.DEFAULT_BOLD); // 用字重建立经典平面导航层级。
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f)); // 标题只占设置按钮以外的可用宽度。
        this.settings = action("设置", settings); // 点击后只交回已有自有设置导航。
        this.settings.setContentDescription("打开 TOT 设置"); // 明确操作对象，不暗示进入 TIM 原生设置页。
        header.addView(this.settings, new LinearLayout.LayoutParams(WRAP, WRAP)); // 按按钮实测尺寸保留完整文字。
        addView(header, FULL, WRAP); // 固定导航栏但不固定其实际字体放大后的高度。
        legend = label(12); // 字符头像的说明与会话数据分开呈现。
        legend.setText("圆形字符仅为标题占位，不是真实头像。"); // 对有视觉能力的使用者也明确占位性质。
        legend.setPadding(dp(16), dp(6), dp(16), dp(6)); // 说明可换行且不与首条会话挤在一起。
        addView(legend, FULL, WRAP); // 仅在真实列表非空时显示占位说明。
        FrameLayout content = new FrameLayout(getContext()); // 状态区与列表共用整块不透明内容区。
        addView(content, new LinearLayout.LayoutParams(FULL, 0, 1f)); // 除导航外的高度全部用于可滚动内容。
        list = new ListView(getContext()); // 仅使用 Android 平台列表，不访问宿主控件或数据对象。
        list.setDividerHeight(dp(1)); // 用简单细线分隔会话，避免阴影和复杂特效。
        list.setCacheColorHint(Color.TRANSPARENT); // 滚动回收期间不显示额外缓存底色。
        list.setSelector(new ColorDrawable(Color.TRANSPARENT)); // 触摸反馈由每条自有行显式提供。
        list.setAdapter(adapter); // 适配器只读取本页冻结后的真实条目。
        list.setOnItemClickListener((parent, view, position, id) -> { // 每次点击重新检查当前快照，不闭包持有旧会话。
            if (position < 0 || position >= items.size()) return; // 数据刚替换时不按过期位置打开其他条目。
            Item item = items.get(position); // 只取得这次点击所在的真实记录。
            if (!(view instanceof Row row) || row.bound != item) return; // 列表已换快照而旧点击尚未取消时拒绝导航，避免打开同位置的另一会话。
            if (available(item)) this.open.accept(item); // 不支持类型或缺标识的行不触发打开回调。
        }); // 列表不会在视图层解析、发送或请求聊天消息。
        content.addView(list, new FrameLayout.LayoutParams(FULL, FULL)); // 列表拥有独立的滚动视口。
        stateScroll = new ScrollView(getContext()); // 长状态文字和放大字体可滚动，不被固定高度裁掉。
        stateScroll.setFillViewport(true); // 简短状态可在剩余内容区域居中。
        LinearLayout state = new LinearLayout(getContext()); // 将进度、状态文字与重试操作一起垂直排列。
        state.setOrientation(VERTICAL); // 错误信息换行不挤压重试按钮。
        state.setGravity(Gravity.CENTER); // 空内容时提供稳定、清楚的居中状态。
        state.setPadding(dp(24), dp(24), dp(24), dp(24)); // 避免状态文字贴近窗口边缘。
        progress = new ProgressBar(getContext()); // 使用独立平台主题提供的标准加载动画。
        state.addView(progress, new LinearLayout.LayoutParams(dp(40), dp(40))); // 进度动画不占用整块阅读空间。
        status = label(18); // 状态标题比说明更醒目。
        status.setGravity(Gravity.CENTER); // 多行状态标题保持居中。
        status.setPadding(0, dp(16), 0, dp(8)); // 与进度和说明保持阅读间隔。
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE); // 状态改变时温和通知无障碍服务。
        state.addView(status, FULL, WRAP); // 标题实际行数决定高度。
        detail = label(14); // 失败原因或空列表说明不冒充会话摘要。
        detail.setGravity(Gravity.CENTER); // 说明文字与状态标题采用相同对齐。
        detail.setPadding(0, 0, 0, dp(16)); // 在重试按钮前留出可读间距。
        state.addView(detail, FULL, WRAP); // 长失败信息可完整换行并随状态区域滚动。
        retryButton = action("重试", this::requestRetry); // 只有用户明确点击才发出重试通知。
        retryButton.setContentDescription("重新读取真实会话列表"); // 区分重新读取与打开或发送消息。
        state.addView(retryButton, new LinearLayout.LayoutParams(WRAP, WRAP)); // 保持不小于标准触摸目标的自适应尺寸。
        stateScroll.addView(state, new ScrollView.LayoutParams(FULL, WRAP)); // 使用滚动容器的单个直接子项。
        content.addView(stateScroll, new FrameLayout.LayoutParams(FULL, FULL)); // 状态覆盖整个内容区，不露出旧列表。
        syncAppearance(); // 首次显示前完成自有主题和所有文本颜色设置。
        showState("正在读取会话", "等待真实会话数据，不显示示例列表。", true); // 构造默认是加载态，不把未知结果伪装成空列表。
    }

    void loading() { // 主线开始或重新开始读取时切换到明确加载态。
        publish(() -> showState("正在读取会话", "等待真实会话数据，不显示示例列表。", true)); // 旧列表清除，后台调用也只在主线程改视图。
    }

    void failed(String message) { // 主线报告真实失败时显示原因和可操作的重试。
        String reason = missing(message) ? "无法读取会话列表，请重试。" : message; // 未提供原因时使用明确的错误说明，不编造成功状态。
        publish(() -> showState("会话读取失败", reason, false)); // 失败不回退到 TIM 原界面，也不显示过期会话。
    }

    void render(List<Item> rows) { // 唯一数据入口；调用方负责从真实桥接结果映射固定记录。
        if (rows == null) { // 未取得列表与已确认的空列表是不同结果。
            failed("没有收到会话列表，请重试。"); // 不把缺失回执当作真实空列表。
            return; // 缺失数据不得继续进入成功渲染。
        }
        List<Item> snapshot = new ArrayList<>(rows); // 复制记录顺序，不自行排序、补造、筛除未知类型。
        if (snapshot.contains(null)) { // 坏记录必须暴露，不静默跳过导致列表看似完整。
            failed("会话列表包含缺失条目，请重新读取。"); // 保留真实错误状态而不是制造可点击的假记录。
            return; // 全部条目可信后才发布新的成功列表。
        }
        publish(() -> showRows(Collections.unmodifiableList(snapshot))); // 只把不可变列表结构交给实际平台适配器。
    }

    private void publish(Runnable change) { // 将状态与数据发布统一串行化，并丢弃已过时的排队调用。
        long ticket = revision.incrementAndGet(); // 同一个视图内最后一次发布拥有最终显示权。
        Runnable guarded = () -> { // 主线程执行前再核对版本，防止旧加载覆盖新结果。
            if (ticket == revision.get()) change.run(); // 只改变视图，不代替主线判断不同网络请求的业务先后。
        }; // 版本作用域仅限这个页面实例，不创建线程或业务任务。
        if (Looper.myLooper() == Looper.getMainLooper()) guarded.run(); // 已在主线程时立即显示，减少无谓的一帧延迟。
        else main.post(guarded); // 数据桥后台回执不得直接操作 Android 控件。
    }

    private void showState(String heading, String message, boolean busy) { // 加载与失败共用布局，但保留不同的进度和动作状态。
        items = Collections.emptyList(); // 立即释放上一份会话快照，不在错误或加载页面保留旧可点数据。
        adapter.notifyDataSetChanged(); // 使回收列表同步知道当前没有可点条目。
        syncAppearance(); // 状态切换也补取设置页刚发布的外观配置。
        list.setVisibility(GONE); // 不允许状态背后继续显示旧会话行。
        legend.setVisibility(GONE); // 没有字符占位时不显示头像说明。
        stateScroll.setVisibility(VISIBLE); // 独立状态区域始终是实际 Android 控件。
        progress.setVisibility(busy ? VISIBLE : GONE); // 只有读取中才显示进度，不用动画掩盖失败。
        status.setText(heading); // 页面只显示主线状态或明确的系统说明。
        detail.setText(message); // 不访问任何账号标识或消息服务以补齐原因。
        retryButton.setVisibility(busy ? GONE : VISIBLE); // 加载期间不提供可重复排队的重试入口。
        retryButton.setText("重试"); // 从真实空列表返回失败时恢复准确的动作名称。
    }

    private void showRows(List<Item> snapshot) { // 成功结果为空与非空都只能来自真实渲染调用。
        syncAppearance(); // 同一份外观同时决定本次列表颜色与时间显示方式。
        int first = list.getFirstVisiblePosition(); // 保存当前可见位置，避免每次桥接更新都跳到顶部。
        View child = list.getChildAt(0); // 记录旧首行相对于视口的真实偏移。
        int top = child == null ? 0 : child.getTop(); // 没有旧可见行时从自然顶部开始。
        Item anchor = first >= 0 && first < items.size() ? items.get(first) : null; // 只使用真实旧条目寻找滚动锚点。
        items = snapshot; // 原子替换列表结构，不混合两次读取结果。
        adapter.notifyDataSetChanged(); // Android 只在需要时创建或重绑可见行。
        boolean empty = items.isEmpty(); // 只有收到零条的成功结果才进入真实空列表态。
        list.setVisibility(empty ? GONE : VISIBLE); // 非空时才显示实际列表内容。
        legend.setVisibility(empty ? GONE : VISIBLE); // 字符占位说明只服务当前真实列表。
        stateScroll.setVisibility(empty ? VISIBLE : GONE); // 空列表和滚动行互斥，不叠加假占位。
        progress.setVisibility(GONE); // 成功空结果不再冒充持续加载。
        status.setText("暂无会话"); // 该标题只在已确认的真实空列表中可见。
        detail.setText("已读取的真实会话列表为空。"); // 不建议或生成虚构会话填充页面。
        retryButton.setText("重新读取"); // 空结果仍允许用户主动要求主线重新读取。
        retryButton.setVisibility(VISIBLE); // 此按钮位于状态区，非空列表时随父区域隐藏。
        if (!empty && anchor != null) { // 已有列表更新时优先按身份恢复，而不是按变化后的数组下标猜测。
            int position = Math.min(Math.max(first, 0), items.size() - 1); // 旧条目被移除时保留最邻近的合法位置。
            for (int index = 0; index < items.size(); index++) { // 只查找当前快照，不读取任何真实账号库。
                Item item = items.get(index); // 取得待比较的桥接记录。
                if (item.chatType() == anchor.chatType() && Objects.equals(item.peerId(), anchor.peerId())) { // 类型和原始标识共同确定同一会话。
                    position = index; // 新增置顶会话后仍保留用户正在浏览的旧会话。
                    break; // 第一个身份匹配足以恢复原滚动锚点。
                }
            }
            list.setSelectionFromTop(position, top); // 不主动跳到最新会话，也不改变数据排序。
        }
    }

    private void requestRetry() { // 先呈现加载再通知主线，防止连续点按重复请求。
        loading(); // 同步隐藏重试按钮并清除旧列表。
        retry.run(); // 读取、失败和成功的业务裁定全部由调用方负责。
    }

    private static boolean missing(String value) { // 仅将空或纯空白字符串视为缺失，不修改真实显示原文。
        return value == null || value.trim().isEmpty(); // 不用默认昵称、摘要或标识伪造缺失字段。
    }

    private static boolean validTarget(int chatType, String peerId) { // 仅按现有 NT 契约校验原始目标，不裁剪、补零或转换旧类型。
        if (peerId == null) return false; // 缺少原始标识时不能根据名称或摘要猜测目标。
        return chatType == 1 ? peerId.matches("u_[a-zA-Z0-9_-]+") : chatType == 2 && peerId.matches("[1-9][0-9]*"); // 私聊必须是完整 UID，群聊必须是无前导零的正十进制群号。
    }

    private static boolean available(Item item) { // 源许可为必要条件；界面不能将源已拒绝的行重新标成可打开。
        return item.navigable() && validTarget(item.chatType(), item.peerId()); // 同时通过真实许可与严格目标校验，点击、回收行启用和反馈共用此结果。
    }

    private static String notice(Item item) { // 行内提示与真实可打开条件保持一致，优先保留源提供的拒绝原因。
        if (available(item)) return ""; // 只有源允许且目标合法的会话才显示点按打开语义。
        if (!missing(item.unavailableReason())) return item.unavailableReason(); // 原样展示主线传入的真实限制，不覆盖为笼统类型提示。
        if (item.chatType() != 1 && item.chatType() != 2) return "此会话类型暂不支持打开（类型 " + item.chatType() + "）"; // 源未提供原因时仍明确保留未知类型及其真实值。
        if (!validTarget(item.chatType(), item.peerId())) return "会话标识缺失或格式不受支持，暂时无法打开"; // 合法类型也不能仅凭非空标识冒充可导航。
        return "数据源未允许打开此会话"; // 标识合法但源拒绝且原因缺失时明确保持不可打开，不反推许可。
    }

    private String timestamp(long millis) { // 固定毫秒语义，不把短时间戳自动解释成秒。
        if (millis <= 0 || appearance.clock == 4) return ""; // 缺失值与用户隐藏时间时都不保留假时间占位。
        String pattern = switch (appearance.clock) { // 复用已有五档外观设置，不增加新的偏好字段。
            case 1 -> "HH:mm:ss"; // 二十四小时制保留真实秒数。
            case 2 -> "h:mm a"; // 十二小时制采用系统语言的上午下午标记。
            case 3 -> "h:mm:ss a"; // 十二小时制同时保留真实秒数。
            default -> "HH:mm"; // 默认按既有时分档位显示。
        }; // 不以当前时间补齐缺失的会话时间。
        try { // 时间值超出平台可格式化范围时只隐藏该字段。
            return DateTimeFormatter.ofPattern("yyyy/M/d " + pattern, Locale.getDefault()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis)); // 日期和时间均来自同一个真实毫秒值，并使用当前时区。
        } catch (RuntimeException invalid) { // 单条异常时间不应导致整份会话列表退出。
            return ""; // 不显示原始垃圾值或伪造的当前时刻。
        }
    }

    private TextView label(float size) { // 每个文本组件都从独立平台主题创建。
        TextView view = new TextView(getContext()); // 不查询宿主资源或已有控件。
        view.setTextSize(size); // 使用 sp，使系统字体缩放生效。
        view.setTextDirection(TEXT_DIRECTION_FIRST_STRONG); // 让真实昵称与摘要根据文本本身决定阅读方向。
        return view; // 调用方决定实际文字、颜色和可见性。
    }

    private TextView action(String text, Runnable click) { // 用轻量文本控件实现自有可访问按钮。
        TextView view = label(16); // 不继承宿主按钮样式或首字母转换规则。
        view.setText(text); // 只放置已明确接线的操作名称。
        view.setGravity(Gravity.CENTER); // 多行按钮文字居中且不会裁切底部。
        view.setMinWidth(dp(64)); // 保持大于四十八 dp 的水平触摸目标。
        view.setMinHeight(dp(48)); // 小字体也不缩小标准垂直触摸目标。
        view.setPadding(dp(12), dp(8), dp(12), dp(8)); // 字体放大后按钮自然增高、增宽。
        view.setFocusable(true); // 键盘和无障碍导航均可到达操作入口。
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() { // 保留轻量文本绘制但明确按钮的语义角色。
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) { // 不依赖视觉外观推断控件作用。
                super.onInitializeAccessibilityNodeInfo(host, info); // 保留系统提供的文本、焦点与点击动作。
                info.setClassName(android.widget.Button.class.getName()); // 屏幕阅读器按可操作按钮朗读。
            }
        }); // 委托只修改无障碍语义，不创建新的业务行为。
        view.setOnClickListener(ignored -> click.run()); // 只在真实点击时通知相应的主线回调。
        return view; // 配色由统一主题同步过程明确设置。
    }

    private RippleDrawable ripple(int background) { // 使用现有主题色生成平面按压反馈。
        int feedback = (palette.accent & 0x00FFFFFF) | 0x26000000; // 从自有强调色派生低透明度反馈，不读取 TIM 色值。
        return new RippleDrawable(ColorStateList.valueOf(feedback), new ColorDrawable(background), new ColorDrawable(Color.WHITE)); // 不透明背景阻止触摸动画期间露出宿主。
    }

    private GradientDrawable rounded(int color, int radius) { // 仅绘制简单纯色圆角，不使用位图头像或模糊。
        GradientDrawable shape = new GradientDrawable(); // 每个使用者持有自己的可变背景实例。
        shape.setColor(color); // 使用已解析的自有主题颜色。
        shape.setCornerRadius(dp(radius)); // 固定轻量几何，不引入液态或实时特效。
        return shape; // 背景仅用于明确标注的占位字符与真实未读计数。
    }

    private void syncAppearance() { // 首帧、挂载、窗口返回与系统配置变化共用同一主题入口。
        appearance = Appearance.current(); // 只读模块的内存快照，不读写偏好或账号库。
        boolean dark = (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; // 只认 Android 系统夜间位，不跟随 TIM 主题。
        palette = ClientTheme.resolve(appearance, dark); // 固定主题和跟随系统均交由现有解析器决定。
        setBackgroundColor(palette.surface); // 根区域始终不透明，不露出底层原界面。
        header.setBackgroundColor(palette.header); // 导航底色使用现有官方色板。
        title.setTextColor(palette.text); // 标题与导航背景使用同一明暗快照。
        title.setTextSize(20); // 配置变化时重新按最新 sp 比例计算字号。
        legend.setTextColor(palette.secondary); // 占位说明与真实正文保持清楚的视觉区分。
        legend.setTextSize(12); // 系统字体缩放后说明也重新测量。
        settings.setTextColor(palette.accent); // 设置入口沿用现有主题动作色。
        settings.setTextSize(16); // 返回页面或字体变化后同步按钮字号。
        settings.setBackground(ripple(palette.header)); // 导航动作不用宿主主题提供的选中样式。
        status.setTextColor(palette.text); // 加载、失败和空列表状态使用可读主文字色。
        status.setTextSize(18); // 大字体变化对状态标题即时生效。
        detail.setTextColor(palette.secondary); // 辅助说明使用现有主题次要文字色。
        detail.setTextSize(14); // 长原因在放大字体后仍以真实高度换行。
        retryButton.setTextColor(palette.accent); // 重试使用与设置一致的明确动作色。
        retryButton.setTextSize(16); // 保持重试入口与系统字体缩放一致。
        retryButton.setBackground(ripple(palette.surface)); // 重试触摸反馈同样不依赖 TIM 样式。
        progress.setIndeterminateTintList(ColorStateList.valueOf(palette.accent)); // 明确覆盖平台加载动画的主题着色。
        list.setBackgroundColor(palette.surface); // 滚动和空隙均只显示自有底板。
        list.setDivider(new ColorDrawable(palette.divider)); // 分隔线也来自现有统一色板。
        list.setDividerHeight(dp(1)); // 更换分隔线实例后重新确定其实际像素高度。
        adapter.notifyDataSetChanged(); // 可见行和后续回收行均按最新色板及字体重新绑定。
    }

    private static Context platform(Context context) { // 从空主题开始，避免包装样式时合并宿主主题。
        Resources.Theme theme = context.getResources().newTheme(); // 只使用资源服务，不复制传入上下文的 Theme。
        theme.applyStyle(android.R.style.Theme_Material_Light_NoActionBar, true); // 以系统公开基础样式创建控件，实际昼夜颜色全部显式覆盖。
        return new ContextThemeWrapper(context, theme); // 保留当前窗口令牌与显示密度，但不使用 TIM 控件主题。
    }

    private int dp(int value) { // 所有几何尺寸按当前显示密度转换。
        return Math.round(value * getResources().getDisplayMetrics().density); // 不用字体缩放冒充触摸目标的物理密度。
    }

    @Override protected void onAttachedToWindow() { // 页面重新挂载时补取设置或系统配置变化。
        super.onAttachedToWindow(); // 先建立正常平台窗口关系。
        syncAppearance(); // 只重绘当前真实状态，不发起业务读取。
    }

    @Override public void onWindowFocusChanged(boolean focused) { // 从自有设置返回时同步已发布的主题和时间格式。
        super.onWindowFocusChanged(focused); // 保留 Android 原有焦点处理。
        if (focused && list != null) syncAppearance(); // 构造尚未结束时不访问未初始化控件。
    }

    @Override protected void onConfigurationChanged(Configuration configuration) { // 支持不重建窗口时的系统深浅和字体变化。
        super.onConfigurationChanged(configuration); // 先让 Android 更新视图资源配置。
        if (list != null) syncAppearance(); // 不读取 TIM 明暗状态，也不重新请求会话数据。
    }

    private final class Rows extends BaseAdapter { // 原生回收适配器仅服务这个自有视图，不引用任何 TIM Adapter。
        @Override public int getCount() { return items.size(); } // 行数严格等于桥接传入的真实条目数量。
        @Override public Item getItem(int position) { return items.get(position); } // 点击与绘制读取同一份真实快照。
        @Override public long getItemId(int position) { return position; } // 不声明稳定编号，避免重排后把数组位置误当会话身份。
        @Override public boolean areAllItemsEnabled() { return false; } // 允许同一列表保留不可打开的未知类型。
        @Override public boolean isEnabled(int position) { return available(getItem(position)); } // 未知类型或缺目标的记录依然显示，但不触发导航。
        @Override public View getView(int position, View convertView, ViewGroup parent) { // 平台只要求创建或更新可见的会话行。
            Row row = convertView instanceof Row existing ? existing : new Row(); // 复用本页的原生行，不接收宿主控件。
            row.bind(getItem(position)); // 每次完整覆写文字、可见性、颜色和无障碍说明，防止回收串行。
            return row; // 实际交付可挂载的 Android 控件，而不是预览或占位实现。
        }
    }

    private final class Row extends LinearLayout { // 每条真实会话使用可自适应高度的轻量横排布局。
        private final TextView avatar, name, preview, warning, time, unread; // 每个字段独立清理，缺值不借用上一次绑定内容。
        private Item bound; // 记录当前行最后一次实际绑定的真实条目，用于拒绝快照替换前遗留的点击。
        Row() { // 仅在原生列表回收池不足时创建新行。
            super(ClientConversationView.this.getContext()); // 全部子项继承本页已隔离的平台主题。
            setGravity(Gravity.CENTER_VERTICAL); // 字体放大导致行增高时仍使占位字符与正文居中。
            setMinimumHeight(dp(76)); // 常规行大于四十八 dp 触摸目标，但不固定最大高度。
            setPadding(dp(16), dp(12), dp(16), dp(12)); // 上下内边距为多行摘要与放大字体保留空间。
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES); // 整条会话作为一个清楚的阅读与点击单元。
            avatar = label(22); // 占位字符按真实标题生成，不请求或伪造头像图片。
            avatar.setGravity(Gravity.CENTER); // 字符在纯色圆形占位内居中。
            avatar.setMinWidth(dp(48)); // 正常尺寸下保持经典列表头像栏的触摸视觉比例。
            avatar.setMinHeight(dp(48)); // 保证纯字符占位不会因单字符而缩成小点。
            avatar.setAutoSizeTextTypeUniformWithConfiguration(12, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP); // 占位字符在有限圆形空间内适配，不挤压真实姓名。
            addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48))); // 只有非交互占位固定尺寸，实际文字和行高仍可增长。
            LinearLayout words = new LinearLayout(getContext()); // 名称、摘要和不可用说明共用可增长的正文列。
            words.setOrientation(VERTICAL); // 让长名称和多行摘要自然增加真实行高。
            LinearLayout.LayoutParams wordParams = new LinearLayout.LayoutParams(0, WRAP, 1f); // 所有可用横向空间优先保留给真实文字。
            wordParams.setMarginStart(dp(12)); // 字符占位与真实内容之间保留清晰间距。
            addView(words, wordParams); // 不让时间长字符串抢占整个行宽。
            name = label(16); // 会话名称采用可缩放的主要字号。
            name.setTypeface(Typeface.DEFAULT_BOLD); // 经典列表以粗体名称区分普通摘要。
            words.addView(name, FULL, WRAP); // 名称不强制单行，不裁掉放大字体下的真实名称。
            preview = label(14); // 仅呈现桥接给出的真实摘要。
            preview.setMaxLines(2); // 摘要最多两行，完整原文仍保留在行的无障碍描述中。
            preview.setEllipsize(TextUtils.TruncateAt.END); // 长摘要明确省略而不是覆盖右侧计数。
            words.addView(preview, FULL, WRAP); // 缺失摘要绑定时完全隐藏该字段。
            warning = label(13); // 不可打开原因使用独立的可换行文字。
            words.addView(warning, FULL, WRAP); // 未知类型仍占实际列表行并显示明确限制。
            LinearLayout meta = new LinearLayout(getContext()); // 把完整日期时间和真实未读计数放在正文下方。
            meta.setGravity(Gravity.CENTER_VERTICAL); // 未读徽标与时间在同一基线区域内垂直对齐。
            time = label(12); // 日期时间使用次要字号，不代替真实字段。
            meta.addView(time, new LinearLayout.LayoutParams(0, WRAP, 1f)); // 时间可换行，不挤出未读计数或标题。
            unread = label(12); // 未读数量直接显示真实正整数，不制造小红点。
            unread.setGravity(Gravity.CENTER); // 多位计数在圆角纯色徽标内居中。
            unread.setPadding(dp(7), dp(2), dp(7), dp(2)); // 徽标按真实数字宽度和字体放大自然扩展。
            meta.addView(unread, new LinearLayout.LayoutParams(WRAP, WRAP)); // 不截为九十九加，保留真实未读数量。
            words.addView(meta, FULL, WRAP); // 两个字段都缺失时自身不占有效文字高度。
            for (TextView text : new TextView[] {avatar, name, preview, warning, time, unread}) text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // 由整行统一朗读，避免同一摘要与数量重复播报。
        }

        void bind(Item item) { // 每次回收重绑都完整更新，不保留其他会话的任何字段。
            bound = item; // 点击必须对应本行实际绑定的同一条记录，不能只依据可能已变化的位置。
            boolean titled = !missing(item.title()); // 没有真实名称时不能用标识或虚构昵称顶替。
            name.setText(titled ? item.title() : "名称未提供"); // 缺名仅显示明确的数据缺失说明。
            name.setTextSize(16); // 每次重绑按最新系统字体配置重新换算 sp。
            name.setTextColor(palette.text); // 标题使用主题的主要字色。
            avatar.setVisibility(titled ? VISIBLE : GONE); // 缺少真实标题时连初始字符也不制造。
            String initial = titled ? new String(Character.toChars(item.title().trim().codePointAt(0))) : ""; // 按首个完整 Unicode 码点生成占位，不拆坏代理字符。
            avatar.setText(initial); // 只显示标题首字符，不代表真实头像或账号照片。
            avatar.setTextColor(palette.accent); // 占位文字沿用现有强调色。
            avatar.setBackground(rounded(palette.page, 24)); // 仅用简单圆形底板明确字符占位。
            preview.setText(item.preview()); // 原样展示真实摘要，不生成示例消息或发送状态。
            preview.setVisibility(missing(item.preview()) ? GONE : VISIBLE); // 缺失摘要不显示编造的占位消息。
            preview.setTextSize(14); // 放大字体后重新计算摘要的实际高度。
            preview.setTextColor(palette.secondary); // 摘要与标题采用现有主题的层级色。
            String reason = notice(item); // 未知类型和缺失目标均取得明确不可打开原因。
            warning.setText(reason); // 限制说明是页面诊断，不混入真实会话摘要。
            warning.setVisibility(reason.isEmpty() ? GONE : VISIBLE); // 支持的正常会话不展示虚假的限制。
            warning.setTextSize(13); // 大字体下限制说明允许自然换行。
            warning.setTextColor(palette.accent); // 用可读动作色提高不可打开提示的辨识度。
            String clock = timestamp(item.timeMillis()); // 时间只从本条真实毫秒字段和当前外观设置生成。
            time.setText(clock); // 缺失值或隐藏档位使用空字符串，防止回收残留。
            time.setVisibility(clock.isEmpty() ? GONE : VISIBLE); // 不为缺失时间保留假标签。
            time.setTextSize(12); // 配置变化后时间仍遵守字体缩放。
            time.setTextColor(palette.secondary); // 元数据使用现有次要文字色。
            unread.setText(item.unread() > 0 ? Long.toString(item.unread()) : ""); // 正未读按 long 原值完整显示，不转 int、不截断；零或负数不伪造计数。
            unread.setVisibility(item.unread() > 0 ? VISIBLE : GONE); // 没有真实未读时完全隐藏徽标。
            unread.setTextSize(12); // 真实未读数字随系统字体放大。
            unread.setTextColor(palette.surface); // 浅色强调底配深色文字、深色强调底配浅色文字，沿用同一主题色板。
            unread.setBackground(rounded(palette.accent, 12)); // 仅对真实计数提供轻量纯色圆角底板。
            setBackground(available(item) ? ripple(palette.surface) : new ColorDrawable(palette.surface)); // 不可打开的行不显示误导性的可点触摸反馈。
            String kind = item.chatType() == 1 ? "私聊" : item.chatType() == 2 ? "群聊" : "其他会话"; // 私聊群聊语义来自真实类型，未知类型不猜测。
            String description = kind + "，" + (titled ? item.title() : "名称未提供"); // 不把内部对端标识读作联系人姓名。
            if (titled) description += "，标题首字符占位，非真实头像"; // 屏幕阅读器也明确字符不是真实头像。
            if (!missing(item.preview())) description += "，摘要：" + item.preview(); // 无障碍读取完整真实摘要，不受视觉两行限制。
            if (item.unread() > 0) description += "，" + item.unread() + " 条未读"; // 只在存在真实正计数时朗读未读状态。
            if (!clock.isEmpty()) description += "，时间：" + clock; // 缺失时间或隐藏时间时不产生伪造朗读。
            description += reason.isEmpty() ? "，点按打开" : "，" + reason; // 不能打开的会话明确说明限制而非静默失效。
            setContentDescription(description); // 整行以一个完整、可操作性明确的语义单元呈现。
        }
    }
}
