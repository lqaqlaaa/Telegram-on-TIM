package io.github.lqaqlaaa.tot; // 原创平面资料卡只呈现传入模型，不查询 TIM 或安装业务桥。

import android.content.Context; // 使用整合方提供的窗口上下文创建自有控件。
import android.content.res.Configuration; // 配置变化时同步系统夜间配色。
import android.content.res.Resources; // 读取全局夜间位并创建隔离的控件主题。
import android.graphics.Color; // 头部文字使用明确的不透明白色。
import android.graphics.drawable.Drawable; // 只接受外部提供的真实头像，不下载或合成照片。
import android.graphics.drawable.GradientDrawable; // 仅创建纯色圆形头像底板，不使用渐变或玻璃效果。
import android.os.Build; // 在支持的平台关闭额外的系统强制变暗。
import android.os.Handler; // 后台调用只向主线程投递一次状态更新。
import android.os.Looper; // 验证构造线程并区分主线程渲染入口。
import android.view.ContextThemeWrapper; // 不依赖宿主主题的控件默认样式。
import android.view.Gravity; // 排列头部、头像和返回按钮。
import android.view.View; // 创建细分隔线并绑定明确点击事件。
import android.view.ViewGroup; // 使用标准布局宽高常量。
import android.widget.FrameLayout; // 资料卡及圆头像各自拥有独立容器。
import android.widget.ImageView; // 真实头像在圆形轮廓内居中裁切。
import android.widget.LinearLayout; // 将资料和动作按来源顺序纵向排列。
import android.widget.ScrollView; // 大字体和长签名自然滚动，不截断真实值。
import android.widget.TextView; // 所有内容按纯文字呈现，不把资料当富文本解析。
import java.util.ArrayList; // 跟踪本轮控件以原位换色，不重排滚动内容。
import java.util.List; // 仅保存本轮仍在显示的控件引用。
import java.util.Objects; // 接线缺项明确拒绝，不制造无效按钮。
import java.util.concurrent.atomic.AtomicLong; // 后发状态立即作废旧渲染和旧动作点击。
import java.util.function.Consumer; // 将当前 Action 原对象交回整合方处理。

final class ProfileCardView extends FrameLayout { // 自有资料页组件不接管窗口系统栏。
    private static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT; // 页面和分组占满可用宽度。
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT; // 文字高度随字体和换行增长。
    private final Handler main = new Handler(Looper.getMainLooper()); // 固定主队列，不创建轮询或工作线程。
    private final AtomicLong version = new AtomicLong(); // 所有状态入口共享单调版本号。
    private final Consumer<ProfileCardState.Action> action; // 业务动作只由整合方实现。
    private final LinearLayout toolbar, body; // 返回栏固定，资料正文可以滚动。
    private final List<View> surfaces = new ArrayList<>(); // 当前白色或深色分组在主题变化时原位换色。
    private final List<View> dividers = new ArrayList<>(); // 当前细线不依赖宿主资源。
    private final List<TextView> primary = new ArrayList<>(), accents = new ArrayList<>(); // 分开保存主文字与强调文字，不记录业务内容日志。
    private ProfileCardState.Snapshot current; // 只保留最近一次实际显示的模型。
    private LinearLayout identity; // 加载和失败时整个移除真实身份区。
    private ImageView avatarView; // 清理时解除旧头像 Drawable 的视图引用。
    private GradientDrawable avatarShape; // 当前头像底板只用于主题换色。
    private ClientTheme theme; // 配色统一来自已有外观解析器。

    ProfileCardView(Context context, Runnable back, Consumer<ProfileCardState.Action> action) { // 构造只接 UI 回调，不探测宿主数据。
        super(widgetContext(context)); // 在创建任何控件前验证主线程并隔离控件主题。
        Runnable leave = Objects.requireNonNull(back, "back"); // 返回动作必须真实可用。
        this.action = Objects.requireNonNull(action, "action"); // 不接受没有接收方的动作入口。
        if (Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false); // 自绘配色不再由 Android 二次反转。
        setSaveFromParentEnabled(false); // 不向宿主层级状态保存个人资料文本。
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS); // 资料不交给自动填充服务。
        setClickable(true); // 拦住空白区域触摸，不穿透到背后的宿主页面。
        LinearLayout page = column(); // 固定顶部栏，其余高度分配给滚动区域。
        addView(page, new FrameLayout.LayoutParams(FULL, FULL)); // 自有底板覆盖整个组件区域。
        toolbar = new LinearLayout(getContext()); // 顶部只包含明确返回和固定页面类型。
        toolbar.setGravity(Gravity.CENTER_VERTICAL); // 大字号时保持按钮与标题垂直对齐。
        toolbar.setMinimumHeight(dp(56)); // 使用最小高度而非固定高度，允许字体放大。
        TextView backButton = text("返回", 16, Color.WHITE); // 文字按钮不借用任何宿主图标。
        backButton.setGravity(Gravity.CENTER); // 整个按钮区域都可触发返回。
        backButton.setMinHeight(dp(48)); // 保留足够的无障碍触摸高度。
        backButton.setPadding(dp(16), dp(12), dp(16), dp(12)); // 按实际文字宽度留出触摸空间。
        backButton.setFocusable(true); // 返回始终可由键盘导航访问。
        backButton.setOnClickListener(view -> leave.run()); // 返回不受加载或失败状态限制。
        toolbar.addView(backButton, WRAP, WRAP); // 不用固定窄宽度截断放大的按钮文字。
        TextView heading = text("资料", 19, Color.WHITE); // 固定页面类型不是姓名或伪造身份。
        heading.setPadding(0, dp(12), dp(16), dp(12)); // 标题可在剩余宽度内自然增高。
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, WRAP, 1f)); // 标题不挤出返回按钮。
        page.addView(toolbar, FULL, WRAP); // 状态变化不销毁返回栏。
        ScrollView scroll = new ScrollView(getContext()); // 全部资料与动作共享自然滚动区域。
        scroll.setFillViewport(true); // 短状态也有完整可见背景。
        body = column(); // 每份模型完整替换这一个资料容器的子项。
        scroll.addView(body, new ScrollView.LayoutParams(FULL, WRAP)); // 不限制签名和动作列表的内容高度。
        page.addView(scroll, new LinearLayout.LayoutParams(FULL, 0, 1f)); // 为固定顶部栏保留空间。
        loading(); // 初次显示只有固定加载说明，不显示假身份或假动作。
    }

    void render(ProfileCardState.Snapshot snapshot, Drawable avatar) { // 任意线程都可提交完整模型，但不能直接操作控件。
        Objects.requireNonNull(snapshot, "snapshot"); // 空模型不是一份可展示资料。
        long ticket = version.incrementAndGet(); // 新状态从提交时立即废止旧动作。
        dispatch(ticket, () -> show(snapshot, avatar, ticket)); // 头像和模型在同一次主线程更新中整体替换。
    }

    void loading() { // 固定加载状态不复用旧姓名或旧头像。
        long ticket = version.incrementAndGet(); // 排队中的旧资料和旧点击立即失效。
        dispatch(ticket, () -> showStatus("正在加载资料…")); // 主线程清旧内容后显示页面状态。
    }

    void failed(String fixedStatus) { // 整合方只应传入固定的用户可读错误文案，不传异常或账号原文。
        String note = Objects.requireNonNull(fixedStatus, "fixedStatus"); // 缺少错误说明属于接线错误。
        long ticket = version.incrementAndGet(); // 失败请求覆盖所有更早的资料更新。
        dispatch(ticket, () -> showStatus(note.isEmpty() ? "资料暂不可用" : note)); // 状态位于正文，不冒充姓名。
    }

    private void dispatch(long ticket, Runnable update) { // 一次提交只排队一次，不做布局重试。
        if (Looper.myLooper() == Looper.getMainLooper()) { // 主线程可以在当前调用内完成清理。
            if (ticket == version.get()) update.run(); // 同步入口也必须核对最新版本。
        } else { // 后台线程只接触版本号及线程安全消息队列。
            main.post(() -> { if (ticket == version.get()) update.run(); }); // 迟到更新不接触任何 UI 或旧身份。
        }
    }

    private void clearBody() { // 所有展示状态先撤销旧动作和头像，再安装新内容。
        current = null; // 旧点击不能再匹配当前模型。
        if (avatarView != null) avatarView.setImageDrawable(null); // 解除旧 Drawable 与已移除视图的关联。
        avatarView = null; // 不缓存上个资料的头像控件。
        avatarShape = null; // 不保留上个身份区的圆形背景。
        identity = null; // 旧身份区不再参与换色。
        body.removeAllViews(); // 旧资料、动作、头像及状态全部移除。
        surfaces.clear(); // 释放旧分组的视图引用。
        dividers.clear(); // 释放旧分隔线引用。
        primary.clear(); // 释放旧主文字视图引用。
        accents.clear(); // 释放旧强调文字视图引用。
        syncTheme(); // 每次显示使用当前外观与系统夜间位。
    }

    private void showStatus(String note) { // 状态页只保留返回与固定说明。
        clearBody(); // 不让加载或错误继续暴露上个资料。
        TextView status = text(note, 16, theme.text); // 故障不是姓名，不创建身份区域。
        primary.add(status); // 后续主题变化只更新颜色，不改状态内容。
        status.setPadding(dp(24), dp(40), dp(24), dp(24)); // 给状态文字留出阅读空间。
        status.setGravity(Gravity.CENTER); // 状态与资料行在视觉上区分。
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE); // 固定状态变化不打断当前朗读。
        body.addView(status, FULL, WRAP); // 无任何可点击的假资料按钮。
    }

    private void show(ProfileCardState.Snapshot snapshot, Drawable avatar, long ticket) { // 在同一主线程任务中完整发布新模型。
        clearBody(); // 不将不同账号或不同请求的字段混合展示。
        current = snapshot; // 点击只接受这一份模型里的原始 Action。
        identity = column(); // 头像与已提供身份位于平面蓝色头部。
        identity.setGravity(Gravity.CENTER_HORIZONTAL); // 使用原创居中资料头，不借用宿主布局。
        identity.setPadding(dp(24), dp(16), dp(24), dp(24)); // 大头像与名字之间保留足够空间。
        identity.setBackgroundColor(headerColor()); // 深色使用已有 ClientTheme.header。
        FrameLayout portrait = new FrameLayout(getContext()); // 头像与无头像占位共用真实圆形边界。
        avatarShape = new GradientDrawable(); // 仅绘制不透明纯色底板。
        avatarShape.setShape(GradientDrawable.OVAL); // 圆形轮廓不冒充任何照片内容。
        avatarShape.setColor(theme.dark ? 0xFF35485C : 0xFF6C96B7); // 无头像时显示清晰的中性色底板。
        portrait.setBackground(avatarShape); // 背景同时给系统提供圆形裁切轮廓。
        portrait.setClipToOutline(true); // 真实图片不得溢出圆形边界。
        if (avatar == null) { // 缺少头像时明确说明，不生成照片或默认人物。
            TextView missing = text("无头像", 13, Color.WHITE); // 占位文案只陈述头像未提供。
            missing.setGravity(Gravity.CENTER); // 在圆内居中展示说明。
            portrait.addView(missing, new FrameLayout.LayoutParams(FULL, FULL)); // 无头像占位没有业务点击动作。
        } else { // 只展示整合方提供的真实 Drawable。
            avatarView = new ImageView(getContext()); // 每个模型使用自己的图片控件。
            avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP); // 保持图片比例，不拉伸真实头像。
            Drawable.ConstantState state = avatar.getConstantState(); // 能复制时隔离 Drawable 的可变控件状态。
            avatarView.setImageDrawable(state == null ? avatar : state.newDrawable(getResources()).mutate()); // 不存在可复制状态时使用调用方明确提供的对象。
            avatarView.setContentDescription("头像"); // 不凭图片内容推测人物姓名或身份。
            portrait.addView(avatarView, new FrameLayout.LayoutParams(FULL, FULL)); // 图片受外层圆形轮廓裁切。
        }
        identity.addView(portrait, new LinearLayout.LayoutParams(dp(88), dp(88))); // 大圆头像使用明确的经典尺寸。
        if (!snapshot.name().isEmpty()) { // 未提供姓名时不补造昵称或占位姓名。
            TextView name = text(snapshot.name(), 24, Color.WHITE); // 原样显示真实姓名，允许换行。
            name.setGravity(Gravity.CENTER); // 长名字在资料头内居中自然折行。
            name.setPadding(0, dp(16), 0, 0); // 与头像保留稳定间距。
            identity.addView(name, FULL, WRAP); // 不设置最大行数或省略真实文字。
        }
        if (!snapshot.subtitle().isEmpty()) { // 无副标题时不生成在线状态、人数或号码。
            TextView subtitle = text(snapshot.subtitle(), 15, 0xFFDCE8F3); // 原样展示整合方确认的副标题。
            subtitle.setGravity(Gravity.CENTER); // 多行状态仍能完整读取。
            subtitle.setPadding(0, dp(6), 0, 0); // 与姓名保持独立行距。
            identity.addView(subtitle, FULL, WRAP); // 高度随字体及真实内容增长。
        }
        body.addView(identity, FULL, WRAP); // 身份头与资料都在同一滚动内容内。
        LinearLayout information = null; // 没有非空资料时不画空分组。
        for (ProfileCardState.Info item : snapshot.info()) { // 资料顺序与模型完全一致。
            if (item.value().isEmpty()) continue; // 模型允许空值，但视图不绘制空资料行。
            if (information == null) information = group(); // 第一个真实值才创建资料分组。
            else divider(information); // 只有相邻真实资料之间才绘制细线。
            LinearLayout field = column(); // 标签和值分行，长签名独占足够高度。
            field.setPadding(dp(20), dp(14), dp(20), dp(14)); // 不固定行高，允许大字体自然增加高度。
            TextView label = text(item.label(), 13, theme.accent); // 原始标签使用强调色，不更改字串。
            accents.add(label); // 主题切换时原位换色。
            field.addView(label, FULL, WRAP); // 标签同样允许换行。
            TextView value = text(item.value(), 17, theme.text); // 真实值原样保留空格与换行。
            primary.add(value); // 不在运行日志记录任何字段内容。
            value.setPadding(0, dp(5), 0, 0); // 标签与正文分开，长签名不叠字。
            field.addView(value, FULL, WRAP); // 不省略、不限制最大行数。
            information.addView(field, FULL, WRAP); // 不附加未经声明的业务按钮。
        }
        if (!snapshot.actions().isEmpty()) { // 没有真实支持动作时不创建动作区。
            LinearLayout commands = group(); // 真实动作与资料分为独立平面分组。
            for (ProfileCardState.Action item : snapshot.actions()) { // 只展示模型中明确给出的动作。
                if (commands.getChildCount() > 0) divider(commands); // 相邻动作之间使用细线而非卡片阴影。
                TextView button = text(item.label(), 17, theme.accent); // 文案完全来自当前 Action，不自行添加菜单。
                accents.add(button); // 日间与深色都使用主题强调文字。
                button.setMinHeight(dp(48)); // 每个真实动作的可点击区域至少为 48dp。
                button.setGravity(Gravity.CENTER_VERTICAL); // 多行文字增高时仍保持自然居中。
                button.setPadding(dp(20), dp(14), dp(20), dp(14)); // 大字体或长动作标签不裁剪。
                button.setFocusable(true); // 支持键盘和辅助功能访问真实入口。
                button.setOnClickListener(view -> { // 不在渲染或主题更新时触发业务动作。
                    if (version.get() == ticket && current == snapshot) action.accept(item); // 只回调当前快照中的同一 Action 对象，拒绝旧点击。
                });
                commands.addView(button, FULL, WRAP); // 不为未支持的动作生成空按钮。
            }
        }
    }

    private LinearLayout group() { // 分组只有纯色背景与外部间距。
        LinearLayout box = column(); // 每个分组独立容纳资料或动作。
        box.setBackgroundColor(theme.surface); // 日间白色，深色复用现有面板色。
        surfaces.add(box); // 换色时不重建动作或滚动内容。
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(FULL, WRAP); // 分组高度完全由内容决定。
        place.setMargins(0, dp(12), 0, dp(4)); // 用平面留白区分分组，不增加阴影。
        body.addView(box, place); // 按真实内容出现顺序加入正文。
        return box; // 调用方继续追加本组的真实行。
    }

    private void divider(LinearLayout parent) { // 细线只作视觉分隔，不承担点击行为。
        View line = new View(getContext()); // 不读取宿主分割线资源。
        line.setBackgroundColor(theme.divider); // 复用当前主题的细线颜色。
        dividers.add(line); // 配置变化时原位重新着色。
        parent.addView(line, new LinearLayout.LayoutParams(FULL, 1)); // 一物理像素的平面细线不随字体变粗。
    }

    private LinearLayout column() { // 创建自有纵向容器，不借用 TIM 控件树。
        LinearLayout box = new LinearLayout(getContext()); // 所有控件使用隔离后的窗口上下文。
        box.setOrientation(LinearLayout.VERTICAL); // 内容按来源顺序由上到下排列。
        return box; // 由具体用途决定是否挂载背景。
    }

    private TextView text(String value, int size, int color) { // 纯文本统一允许自然换行。
        TextView label = new TextView(getContext()); // 不使用宿主资源或默认昵称。
        label.setText(value); // 不 trim、不解析 HTML，也不重写真实文案。
        label.setTextSize(size); // 使用 sp，跟随系统字体缩放。
        label.setTextColor(color); // 不依赖宿主主题推测前景色。
        return label; // 不主动开启复制菜单或附加新业务动作。
    }

    private int dp(int value) { // 布局尺寸使用当前窗口密度。
        return Math.round(value * getResources().getDisplayMetrics().density); // 像素整数交给 Android 布局器。
    }

    private int headerColor() { // 经典蓝头与深色页面使用各自明确底色。
        return theme.dark ? theme.header : 0xFF527DA3; // 日间采用原创平面蓝，深色复用 ClientTheme.header。
    }

    private void syncTheme() { // 只在状态、配置或焦点事件读取外观，不轮询。
        int mode = Resources.getSystem().getConfiguration().uiMode; // 不采用可能被宿主覆盖的窗口夜间位。
        theme = ClientTheme.resolve(Appearance.current(), (mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES); // 与现有页面共享主题解析规则。
        setBackgroundColor(theme.page); // 整个资料页使用模块底板色。
        toolbar.setBackgroundColor(headerColor()); // 返回栏与身份头采用同一平面色。
        if (identity != null) identity.setBackgroundColor(headerColor()); // 换色不重建身份或改变滚动位置。
        if (avatarShape != null) avatarShape.setColor(theme.dark ? 0xFF35485C : 0xFF6C96B7); // 占位底板随主题原位更新。
        for (View box : surfaces) box.setBackgroundColor(theme.surface); // 所有资料与动作分组同步明暗。
        for (View line : dividers) line.setBackgroundColor(theme.divider); // 分割线与背景保持主题一致。
        for (TextView label : primary) label.setTextColor(theme.text); // 只更新颜色，不改真实资料文本。
        for (TextView label : accents) label.setTextColor(theme.accent); // 动作文案和字段标签使用同一强调色。
    }

    private static Context widgetContext(Context context) { // 先验证主线程再创建任何 Android UI 对象。
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("profile main thread"); // 后台只能调用提交接口，不能构造 View。
        Resources.Theme widgets = Objects.requireNonNull(context, "context").getResources().newTheme(); // 从空主题开始，不复制宿主样式。
        widgets.applyStyle(android.R.style.Theme_Material_Light_NoActionBar, true); // 仅使用系统公开基础控件样式。
        return new ContextThemeWrapper(context, widgets); // 保留窗口密度与服务，但实际页面配色由模块负责。
    }

    @Override public void onWindowFocusChanged(boolean focused) { // 回到页面时同步已经保存的外观设置。
        super.onWindowFocusChanged(focused); // 保留框架焦点通知。
        if (focused && toolbar != null) syncTheme(); // 原位换色，不请求数据或触发业务动作。
    }

    @Override protected void onConfigurationChanged(Configuration config) { // 系统配置变化不重新读取或拼接资料。
        super.onConfigurationChanged(config); // 让控件处理字体和布局资源变化。
        if (toolbar != null) syncTheme(); // 只同步主题颜色，不做布局重试。
    }
}
