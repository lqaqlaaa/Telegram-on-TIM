package io.github.lqaqlaaa.tot; // 让自有窗口直接挂载外观页并复用模块存储。

import android.app.AlertDialog; // 用系统对话框承载草稿选择和放弃确认。
import android.content.Context; // 只使用挂载方提供的窗口与应用上下文。
import android.content.res.ColorStateList; // 为可点选的平面设置行配置触摸反馈。
import android.content.res.Configuration; // 根据 Android 系统配置判定自动主题的昼夜。
import android.content.res.Resources; // 从系统资源创建独立主题，不继承 TIM 主题。
import android.graphics.drawable.ColorDrawable; // 提供不透明的行底色。
import android.graphics.drawable.RippleDrawable; // 提供原生触摸反馈，不做模糊或折射。
import android.os.Bundle; // 只编码模块自己的外观草稿，不保存宿主视图或聊天数据。
import android.os.Handler; // 将读写结果交回创建页面的主线程。
import android.os.Looper; // 明确绑定主线程消息队列。
import android.text.InputType; // 为六位十六进制输入关闭拼写建议。
import android.view.ContextThemeWrapper; // 以独立平台主题创建原生控件。
import android.view.Gravity; // 对齐标题、按钮和设置行的当前值。
import android.view.View; // 创建分隔线并注册点击和无障碍状态。
import android.view.Window; // 让选择窗附在当前自有页面的窗口上。
import android.view.WindowManager; // 指定子窗口类型并处理窗口令牌失效。
import android.widget.EditText; // 接受收发两侧独立的自定义颜色。
import android.widget.LinearLayout; // 排列平面标题栏、分组和设置项。
import android.widget.ScrollView; // 让小屏和大字体都能滚动到最后一项。
import android.widget.TextView; // 使用原生文字控件显示名称、数值和结果。
import java.util.Locale; // 固定 RGB 十六进制值的显示格式。
import java.util.concurrent.Executor; // 将同步磁盘操作隔离在工作线程。
import java.util.concurrent.Executors; // 让此页面发出的读写串行执行。
import java.util.function.Consumer; // 将本页预览色板独立通知窗口，不与两份配置的保存成败绑定。
import java.util.function.IntConsumer; // 只在确认选项后，把整数值交回草稿。

final class ClientAppearanceView extends LinearLayout { // 页面由 TOT 自有窗口挂载，不查找或修改 TIM 控件。
    private static final String[] THEMES = {"跟随系统", "经典日间", "深蓝", "日间蓝"}; // 顺序与 Appearance.theme 的四档一致。
    private static final String[] CLOCKS = {"24 小时 · 时分", "24 小时 · 含秒", "12 小时 · 时分", "12 小时 · 含秒", "隐藏时间"}; // 顺序与 MessageClock 的五档一致。
    private static final ChatWallpaper[] WALLPAPERS = ChatWallpaper.values(); // 选择时保留枚举本身，不把列表下标写进配置。
    private static final Executor IO = Executors.newSingleThreadExecutor(task -> new Thread(task, "tot-client-appearance")); // 串行等待读盘和同步，主线程不持有配置锁。
    private enum Field { THEME, INCOMING, OUTGOING, RADIUS, CLOCK } // 将界面可编辑项与总开关、媒体尺寸隔离。

    private final Handler main = new Handler(Looper.getMainLooper()); // 后台只提交回执，不直接操作控件。
    private final Context storage; // 保存时优先使用应用上下文，不依赖 TIM 页面或账号。
    private final Runnable back, applied; // 前者返回上一级，后者只通知已完整读验的提交。
    private final Consumer<ClientTheme> recolor; // 窗口栏随草稿和读验结果换色，壁纸失败不阻止外观同步。
    private Appearance saved, draft = Appearance.current(); // 首帧用已发布的模块配色，磁盘基线仍须独立读取后才能编辑。
    private ChatWallpaper savedWallpaper, wallpaper; // 按壁纸存储的独立基线判断是否有待提交的选择。
    private boolean started, busy = true, saving; // 首次挂载才读取；保存期间拦截重复点击和页内返回。
    private String status = "正在读取本地设置。"; // 区分读写中、草稿、失败和已读验结果。
    private ClientTheme palette; // 每次按草稿与系统昼夜重新解析自有控件配色。
    private ScrollView scroll; // 草稿变化后恢复原滚动位置。
    private AlertDialog dialog; // 脱离窗口时可收起仍未确认的选择窗。
    private int[] pendingAppearance, pendingWallpaper; // 先保留已校验的旧基线与草稿，待读取最新磁盘再合并。
    private int restoredScroll = -1; // 负数表示没有重建锚点，避免加载提示消耗真正的滚动恢复。
    private boolean resumedWrite; // 标记重建前可能仍在保存，只核对结果而不重新提交。

    ClientAppearanceView(Context context, Runnable back, Runnable applied, Consumer<ClientTheme> recolor) { // 挂载方在主线程创建，构造时不读取磁盘。
        super(platform(context, systemDark())); // 根视图从空白的 Android 平台主题创建，不复制 TIM 主题。
        Context app = context.getApplicationContext(); // 取得同一应用的私有存储上下文，不读取业务状态。
        this.storage = app != null ? app : context; // 无应用上下文时仍由存储层检查传入上下文的私有目录。
        this.back = back; // 仅确认离开后交还自有导航。
        this.applied = applied; // 只有本次选中的全部保存项通过读验才通知调用方。
        this.recolor = recolor; // 每次实际渲染都让所属窗口采用同一色板，不报告保存成功。
        setOrientation(VERTICAL); // 固定标题和状态，下方提供滚动内容。
        render(); // 首次显示使用独立外观和读取提示，不借用旧页面作为占位。
    }

    @Override protected void onAttachedToWindow() { // 真正挂载后才发起一次初读。
        super.onAttachedToWindow(); // 让 Android 先建立页面的窗口关系。
        if (started) return; // 暂时脱离再挂载时保留草稿，不重复覆写。
        started = true; // 同一实例只排队一次初始读取。
        readSettings(); // 后续只有用户点击重新读取才会再次对账，不自动轮询。
    }

    private void readSettings() { // 初读与明确重试共用，只读盘且保留每个已确认的草稿差异。
        if (saving) return; // 已经提交的写入必须先接收结果，读取不冒充取消保存。
        if (saved != null) pendingAppearance = ClientAppearanceDraft.capture(saved, draft); // 重读前冻结已有可信外观基线与本页编辑。
        if (savedWallpaper != null) pendingWallpaper = new int[] {savedWallpaper.id(), wallpaper.id()}; // 已可编辑的壁纸同样保留差异，未知项继续持有原pending。
        busy = true; // 这次只读对账期间禁用编辑与重复重试。
        status = "正在重新读取设置，已保留本页选择。"; // 读取不表示已保存，不会重交上一笔写入。
        render(); // 在发出后台任务前显示明确的只读状态。
        IO.execute(() -> { // 两类配置独立读取，其中一类失败不阻断另一类。
            Appearance current = readAppearance(); // 只接受可信基线，以保留非外观字段。
            ChatWallpaper background = readWallpaper(); // 壁纸编辑基线须可信，坏记录不能用展示回退值代替。
            main.post(() -> { // 只在主线程更新页面模型和控件。
                saved = current; // 无法确认外观时禁止写入，避免覆盖未知配置。
                if (current != null) { // 有最新可信基线才恢复旧窗口确实编辑过的字段。
                    draft = ClientAppearanceDraft.restore(pendingAppearance, current); // 保存已生效时不会再制造相同的待写差异。
                    pendingAppearance = null; // 成功对账后只保留本实例的新基线与草稿。
                }
                savedWallpaper = wallpaper = background; // 先以重新打开的壁纸文件建立最新基线。
                if (background != null && pendingWallpaper != null) { // 壁纸可读时单独对账，不因外观文件不可读而丢其选择。
                    if (pendingWallpaper[0] != pendingWallpaper[1]) wallpaper = ChatWallpaper.knownId(pendingWallpaper[1]); // 只恢复确实改变的壁纸，不回滚未编辑的新值。
                    pendingWallpaper = null; // 之后由本实例基线判断是否仍有待保存修改。
                }
                busy = false; // 读取结束后恢复已取得可信值的选项。
                status = (current == null ? "外观无法完整读取，已禁用外观编辑。" : "选择先留在本页，点击保存后写入。") // 外观损坏或不可用不能当作未曾保存。
                        + (background == null ? "壁纸暂不可读取。" : ""); // 壁纸接口异常只影响壁纸项。
                if (resumedWrite) status += current != null && background != null ? "已重新读取保存状态，未自动重复提交。" : "保存结果暂不能完全核对，未自动重复提交。"; // 读失败不能宣称已核实旧写入的结果。
                if (appearanceDirty() || wallpaperDirty() || pendingDirty()) status += "已保留尚未保存的选择。"; // 尚未取得磁盘基线的待恢复差异同样需要保留。
                resumedWrite = resumedWrite && (current == null || background == null); // 完整读盘前继续标明旧保存结果未确认。
                render(); // 即使暂时未挂载也更新本页模型的显示状态。
            });
        });
    }

    Bundle saveDraftState() { // 由自有 Activity 保存已确认的选项，不保存未确认的弹窗输入。
        Bundle state = new Bundle(); // 只创建明确字段的模块记录，不透传来源 Bundle。
        state.putInt("version", 1); // 版本不匹配时整份记录不用于恢复。
        int[] appearance = saved == null ? pendingAppearance : ClientAppearanceDraft.capture(saved, draft); // 初读未结束时继续保留上一份有效恢复记录。
        if (appearance != null) state.putIntArray("appearance", appearance.clone()); // 输出独立数组，避免窗口保存后又被调用方改动。
        int[] background = savedWallpaper == null ? pendingWallpaper : new int[] {savedWallpaper.id(), wallpaper.id()}; // 用稳定壁纸编号保存基线和选择。
        if (background != null) state.putIntArray("wallpaper", background.clone()); // 壁纸是否编辑由前后编号决定。
        state.putInt("scroll", restoredScroll >= 0 ? restoredScroll : scroll == null ? 0 : scroll.getScrollY()); // 连续重建仍沿用未消耗的滚动锚点。
        state.putBoolean("writing", saving || resumedWrite); // 恢复只用于对账，绝不能把此标记当作重新保存命令。
        return state; // 不包含 Activity、Context、账号、标题或聊天记录。
    }

    void restoreDraftState(Bundle state) { // 仅在构造后、首次挂载前由自有窗口调用。
        if (state == null || started) return; // 已开始读盘的页面不再混入其他窗口状态。
        try { // 损坏的系统恢复记录只影响草稿恢复，不阻止模块页面显示。
            if (state.getInt("version", 0) != 1) return; // 不把未知格式解释为当前字段。
            int[] appearance = state.getIntArray("appearance"); // 只读取本模块写入的整数数组，不反序列化任意对象。
            if (ClientAppearanceDraft.valid(appearance)) pendingAppearance = appearance.clone(); // 两组字段合法才等待最新基线进行差异合并。
            int[] background = state.getIntArray("wallpaper"); // 壁纸使用独立的双编号记录。
            if (background != null && background.length == 2 && ChatWallpaper.knownId(background[0]) != null && ChatWallpaper.knownId(background[1]) != null) pendingWallpaper = background.clone(); // 拒绝未知编号，不用默认壁纸伪装恢复成功。
            restoredScroll = Math.max(0, state.getInt("scroll", 0)); // Android 在实际布局后再把锚点限制到可滚动范围。
            resumedWrite = state.getBoolean("writing", false); // 不恢复 saving 状态，也不调用保存方法。
        } catch (RuntimeException unavailable) { // 类型不匹配或解包失败时丢弃本次恢复的全部字段。
            pendingAppearance = pendingWallpaper = null; // 避免部分坏状态与有效新基线混合。
            restoredScroll = -1; // 无可信锚点时从顶部显示读取状态。
            resumedWrite = false; // 不把无法核验的记录当成在途保存。
            TotEntry.log("独立外观草稿恢复记录无效，改为重新读取设置。"); // 不输出状态原文或异常内容。
        }
        draft = ClientAppearanceDraft.restore(pendingAppearance, draft); // 合法草稿先用于首帧预览，磁盘基线仍未知，不能因此启用保存。
        render(); // 挂载前重画待恢复主题，后续异步读盘只负责对账。
    }

    ClientTheme currentTheme() { // 供系统配置变化时同步窗口栏，不要求本页已经保存。
        return ClientTheme.resolve(draft, systemDark()); // 使用此页当前实际预览的草稿和系统夜间位。
    }

    @Override protected void onDetachedFromWindow() { // 页面移除后不保留选项对话框。
        if (dialog != null) dialog.dismiss(); // 关闭即放弃对话框中尚未确认的输入。
        super.onDetachedFromWindow(); // 交由 Android 释放视图窗口关联。
    }

    @Override protected void onConfigurationChanged(Configuration configuration) { // 在窗口保留时也跟上 Android 的昼夜变化。
        super.onConfigurationChanged(configuration); // 先应用系统布局和字体配置。
        render(); // 仍用同一份草稿重新解析自有配色，不触发写入。
    }

    private static Context platform(Context window, boolean dark) { // 为视图和对话框创建不继承 TIM 主题的上下文。
        Resources.Theme theme = Resources.getSystem().newTheme(); // 创建独立的系统主题，不查找宿主资源。
        theme.applyStyle(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar, true); // 只应用 Android 自带的标准控件样式。
        return new ContextThemeWrapper(window, theme); // 保留窗口服务，明确使用刚创建的主题。
    }

    private static boolean systemDark() { // 只取 Android 系统当前的昼夜配置。
        return (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; // 屏蔽设备类型位，不向 TIM 查询夜间状态。
    }

    private void render() { // 从同一草稿重画经典平面设置，不修改任何持久化值。
        int position = !busy && restoredScroll >= 0 ? restoredScroll : scroll == null ? 0 : scroll.getScrollY(); // 初读结束才消耗重建锚点，其余渲染保持当前滚动位置。
        if (!busy) restoredScroll = -1; // 加载态没有完整设置行，不能提前丢弃待恢复位置。
        palette = currentTheme(); // 页面与窗口栏统一使用本页草稿和系统昼夜解析结果。
        recolor.accept(palette); // 预览、读盘对账和部分保存成功均同步系统栏，不调用全部保存成功回调。
        removeAllViews(); // 只替换本页创建的控件。
        setBackgroundColor(palette.page); // 整页保持不透明的平面底色。
        LinearLayout bar = new LinearLayout(getContext()); // 创建同一行的返回、标题和保存按钮。
        bar.setGravity(Gravity.CENTER_VERTICAL); // 按钮与标题沿同一中线排列。
        addView(bar, -1, -2); // 固定标题栏，不跟内容一起滚动。
        bar.addView(button("返回", !saving, this::requestBack), -2, -2); // 页内返回与宿主可调用的返回入口共用保护。
        TextView title = text("外观", 20, palette.text); // 标题只展示当前设置页的名称。
        bar.addView(title, new LayoutParams(0, -2, 1f)); // 标题占余量，保存键在窄屏仍可用。
        if (!busy && (saved == null || savedWallpaper == null || resumedWrite)) bar.addView(button("重新读取", true, () -> { if (!busy) readSettings(); }), -2, -2); // 未知基线可明确重试，只读对账且不重复提交保存。
        bar.addView(button("保存", !busy && (appearanceDirty() || wallpaperDirty()), this::save), -2, -2); // 无改动或正在读写时不能提交。
        line(this); // 以一像素分隔线标记标题栏边界。
        TextView notice = text(status, 13, palette.secondary); // 固定显示最新读写或草稿状态。
        notice.setPadding(dp(16), dp(8), dp(16), dp(8)); // 保留边距并允许长提示换行。
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // 让读屏能播报状态更新。
        addView(notice, -1, -2); // 保存失败时不必滚动寻找提示。
        ScrollView next = new ScrollView(getContext()); // 所有设置项都保留在可滚动区域内。
        scroll = next; // 下次渲染从本次的滚动位置恢复。
        addView(next, new LayoutParams(-1, 0, 1f)); // 让滚动区域占用固定标题下的剩余空间。
        LinearLayout rows = new LinearLayout(getContext()); // 用原生布局纵向排列分区与项目。
        rows.setOrientation(VERTICAL); // 不依赖宿主已有的布局或控件。
        next.addView(rows, -1, -2); // 内容按实际高度测量，长列表可滚动。
        boolean editable = !busy && saved != null; // 只允许从确认读到的外观基线编辑。
        section(rows, "主题与气泡"); // 将同一外观文件中的设置排在一组。
        row(rows, "主题", shown(THEMES[draft.theme]), editable, () -> choose("主题", THEMES, draft.theme, n -> edit(Field.THEME, n))); // 确认主题仅重画本页草稿。
        row(rows, "接收气泡颜色", shown(colorLabel(draft.incoming)), editable, () -> colorPicker("接收气泡颜色", draft.incoming, Field.INCOMING)); // 收色可单独自定义或恢复主题色。
        row(rows, "发送气泡颜色", shown(colorLabel(draft.outgoing)), editable, () -> colorPicker("发送气泡颜色", draft.outgoing, Field.OUTGOING)); // 发送色不会改写接收色。
        row(rows, "气泡圆角", shown(draft.radius + " dp"), editable, this::chooseRadius); // 匹配持久化支持的零至二十四 dp。
        row(rows, "消息时间", shown(CLOCKS[draft.clock]), editable, () -> choose("消息时间", CLOCKS, draft.clock, n -> edit(Field.CLOCK, n))); // 支持既有四种格式和隐藏档。
        section(rows, "聊天背景"); // 将壁纸与外观设置的存储边界分开呈现。
        row(rows, "壁纸", wallpaper == null ? "未确认" : wallpaper.label(), !busy && wallpaper != null, this::chooseWallpaper); // 当前模式来自存储或当前草稿，不读取聊天背景视图。
        if (wallpaper != null) { // 有可显示的模式时才绘制一块实际背景，不构造聊天样本。
            View preview = new View(getContext()); // 只预览壁纸本身，不生成消息、昵称或头像。
            preview.setBackground(ChatWallpaperDrawable.create(getContext(), wallpaper, palette.dark)); // 与自绘聊天复用实际背景工厂。
            rows.addView(preview, -1, dp(48)); // 固定小幅预览，不按页面尺寸分配位图。
        }
        if (position > 0) next.post(() -> next.scrollTo(0, position)); // 等待测量后恢复位置，由 Android 限制到实际范围。
    }

    private int dp(int value) { // 只使用 Android 提供的显示密度换算布局尺寸。
        return Math.round(value * getResources().getDisplayMetrics().density); // 保持当前窗口的 dp 比例，不查询 TIM 资源项。
    }

    private TextView text(String value, int size, int ink) { // 用明确字号和颜色创建普通文字。
        TextView view = new TextView(getContext()); // 从独立系统主题创建。
        view.setText(value); // 不通过宿主字符串资源取文案。
        view.setTextSize(size); // 采用 sp，随系统字体缩放。
        view.setTextColor(ink); // 前景色只用 ClientTheme 的解析值。
        view.setGravity(Gravity.CENTER_VERTICAL); // 行内文字随行高垂直居中。
        return view; // 将完成的文字控件交给调用者排版。
    }

    private TextView button(String name, boolean enabled, Runnable press) { // 创建可被读屏和键盘操作的平面文字动作。
        TextView button = text(name, 16, enabled ? palette.accent : palette.secondary); // 禁用状态不使用强调色。
        button.setMinHeight(dp(48)); // 保留最小触摸高度。
        button.setPadding(dp(16), dp(6), dp(16), dp(6)); // 避免大字体紧贴标题边缘。
        bind(button, palette.page, enabled, press); // 提供贴合平面栏的原生触摸反馈。
        return button; // 由标题栏决定按钮宽度。
    }

    private void bind(View view, int fill, boolean enabled, Runnable press) { // 统一设置行与动作按钮的点击状态。
        ColorStateList ripple = ColorStateList.valueOf(0x26000000 | (palette.accent & 0x00FFFFFF)); // 从强调色生成低透明度反馈。
        view.setBackground(new RippleDrawable(ripple, new ColorDrawable(fill), null)); // 底层为实色，反馈不读取后方内容。
        view.setEnabled(enabled); // 让辅助服务也能识别禁用状态。
        if (enabled) view.setOnClickListener(ignored -> press.run()); // 禁用时不注册可排队的点击。
        view.setFocusable(enabled); // 键盘焦点跳过目前不可操作的项目。
    }

    private void section(LinearLayout parent, String name) { // 创建页面底色上的分区标题。
        TextView header = text(name, 14, palette.accent); // 经典强调色区分设置组。
        header.setPadding(dp(16), dp(14), dp(16), dp(8)); // 以留白而不是卡片阴影区分组距。
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) header.setAccessibilityHeading(true); // Android 9 起允许读屏按标题跳转，Android 8 继续显示普通标题。
        parent.addView(header, -1, -2); // 区标题在列表内随组滚动。
    }

    private void row(LinearLayout parent, String name, String value, boolean enabled, Runnable press) { // 显示项名和当前值，整行可点击。
        LinearLayout item = new LinearLayout(getContext()); // 使用两段能换行的系统文字排版。
        item.setGravity(Gravity.CENTER_VERTICAL); // 允许文字换行时仍垂直居中。
        bind(item, palette.surface, enabled, press); // 设置存储未就绪时不会开启编辑弹窗。
        item.setMinimumHeight(dp(48)); // 用 View 的最小高度为整个设置行保留 48dp 点击区域。
        item.setPadding(dp(16), dp(8), dp(16), dp(8)); // 让文字与行边缘保持距离。
        item.addView(text(name, 16, palette.text), new LayoutParams(0, -2, 1f)); // 名称与数值各留可换行的空间。
        TextView detail = text(value, 14, palette.secondary); // 次级字体展示模式、颜色或状态。
        detail.setGravity(Gravity.END | Gravity.CENTER_VERTICAL); // 数值靠末端，兼容从右向左的布局方向。
        detail.setPaddingRelative(dp(8), 0, 0, 0); // 换行或窄屏时仍与名称留缝。
        item.addView(detail, new LayoutParams(0, -2, 1f)); // 避免超长数值把左侧文字挤没。
        parent.addView(item, -1, -2); // 设置行铺满宽度而不固定内容高度。
        line(parent); // 用细线分隔，不附加阴影或玻璃材质。
    }

    private void line(LinearLayout parent) { // 绘制一物理像素的平面分割线。
        View divider = new View(getContext()); // 分隔线不承载动作或可读数据。
        divider.setBackgroundColor(palette.divider); // 深浅都沿用实际 ClientTheme 颜色。
        parent.addView(divider, -1, 1); // 保持细线，不随显示密度变成粗边框。
    }

    private String shown(String value) { // 避免读取失败时把默认草稿展示成已存数据。
        return saved == null ? "未确认" : value; // 只有可信基线才显示当前外观值。
    }

    private static String colorLabel(int color) { // 将存储色值显示为用户可抄录的六位 RGB。
        return color == 0 ? "使用主题色" : String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF); // 透明零是跟随主题，不与不透明黑色混淆。
    }

    private void chooseRadius() { // 直接展示存储允许的所有圆角档位。
        String[] values = new String[25]; // 包含 0 dp 直角以及 24 dp 最大值。
        for (int n = 0; n < values.length; n++) values[n] = n + " dp"; // 列表位置与实际 dp 完全一致。
        choose("气泡圆角", values, draft.radius, n -> edit(Field.RADIUS, n)); // 只在按下确认后更新草稿。
    }

    private void chooseWallpaper() { // 把既有壁纸模式映射到界面，不添加无法保存的假选项。
        String[] labels = new String[WALLPAPERS.length]; // 枚举变化后显示范围随存储契约更新。
        int selected = 0; // 查找当前枚举所在位置，仅用于对话框选中态。
        for (int n = 0; n < labels.length; n++) { // 使用枚举文案和对象，不假定持久化编号连续。
            labels[n] = WALLPAPERS[n].label(); // 对话框显示各模式的中文名称。
            if (WALLPAPERS[n] == wallpaper) selected = n; // 初始勾选真实的当前模式。
        }
        choose("聊天壁纸", labels, selected, n -> { // 确认只替换本页壁纸草稿。
            wallpaper = WALLPAPERS[n]; // 从选择位置恢复实际枚举对象。
            edited(); // 重画预览，但不碰壁纸文件。
        });
    }

    private void choose(String name, String[] labels, int selected, IntConsumer accept) { // 让弹窗取消和页面保存有独立语义。
        int[] choice = {selected}; // 对话框先暂存选中位置，不修改页面草稿。
        show(new AlertDialog.Builder(platform(getContext(), palette.dark)).setTitle(name) // 以 Android 平台主题创建单选弹窗。
                .setSingleChoiceItems(labels, selected, (window, which) -> choice[0] = which) // 点选只更新对话框的暂存值。
                .setNegativeButton("取消", null) // 取消不触发任何草稿修改。
                .setPositiveButton("确认", (window, which) -> accept.accept(choice[0])) // 确认选择才交给草稿，不写盘。
                .create()); // 将已配置的选择窗挂在本页所属窗口。
    }

    private void colorPicker(String name, int color, Field field) { // 编辑不透明 RGB；空白不是误触即可提交的值。
        Context ui = platform(getContext(), palette.dark); // 让输入框和弹窗使用同一独立深浅主题。
        EditText input = new EditText(ui); // 只在本次弹窗中保存输入中的原文。
        input.setSingleLine(true); // 颜色值固定为一行。
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); // 接受十六进制字母，不触发拼写建议。
        input.setHint("例如 #EFFFDE"); // 空输入时提示实际支持的格式。
        if (color != 0) input.setText(colorLabel(color)); // 回填显式颜色，主题色仍单独处理。
        LinearLayout box = new LinearLayout(ui); // 为输入框提供弹窗内边距。
        box.setPadding(dp(20), 0, dp(20), 0); // 不让输入框紧贴对话框两侧。
        box.addView(input, -1, -2); // 使输入框在可用宽度内单行显示。
        AlertDialog picker = new AlertDialog.Builder(ui).setTitle(name).setView(box) // 原生输入弹窗不借用宿主视图。
                .setNegativeButton("取消", null) // 取消不改变当前颜色。
                .setNeutralButton("使用主题色", (window, which) -> edit(field, 0)) // 零是用户明确选择的主题色哨兵。
                .setPositiveButton("确认", null).create(); // 显示后接管确认，避免格式错误时关闭输入框。
        if (!show(picker)) return; // 窗口失效时不继续绑定或提交。
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> { // 在关闭前验证六位十六进制颜色。
            String raw = input.getText().toString().trim(); // 接受粘贴值两端的空白。
            String rgb = raw.startsWith("#") ? raw.substring(1) : raw; // 允许省略井号，但不允许多余的透明通道。
            if (!rgb.matches("[0-9a-fA-F]{6}")) { // 拒绝空值、无效字符和长度错误。
                input.setError("请输入六位十六进制颜色"); // 保留原输入供用户纠正。
                return; // 格式错误不关闭弹窗，也不改变草稿。
            }
            picker.dismiss(); // 仅在输入通过校验后退出弹窗。
            edit(field, 0xFF000000 | Integer.parseInt(rgb, 16)); // 加入不透明通道，黑色仍是有效自选颜色。
        });
    }

    private boolean show(AlertDialog next) { // 只在本页已挂载的自有窗口上显示子对话框。
        Window window = next.getWindow(); // 取得待显示的独立对话框窗口。
        if (window == null || !isAttachedToWindow() || getWindowToken() == null) return false; // 没有令牌时不向系统挂载。
        if (dialog != null) dialog.dismiss(); // 一个页面只保留一个选择窗。
        WindowManager.LayoutParams attributes = window.getAttributes(); // 为弹窗指定当前页的窗口关系。
        attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG; // 使用普通应用子窗口，不需要新增权限。
        attributes.token = getWindowToken(); // 显式绑定 TOT 页所在窗口，不依赖 TIM 页面令牌。
        window.setAttributes(attributes); // 在显示前提交子窗口参数。
        dialog = next; // 记录本页拥有的当前弹窗。
        next.setOnDismissListener(ignored -> { if (dialog == next) dialog = null; }); // 只清除关闭的那个弹窗引用。
        try { // 页面或显示器可能在取得令牌后失效。
            next.show(); // 仅此时将原生对话框挂到所属窗口。
            return true; // 成功显示后才允许调用方绑定实际按钮。
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException unavailable) { // 窗口不可用不应导致草稿丢失或宿主退出。
            dialog = null; // 不再持有未成功显示的对话框。
            status = "窗口暂不可用，未提交修改。"; // 明确这次弹窗动作没有提交。
            render(); // 在本页保留现有草稿和提示。
            return false; // 让调用方跳过尚未创建的按钮。
        }
    }

    private void edit(Field field, int value) { // 仅替换被确认的草稿值，保留其他配置字段。
        draft = new Appearance(draft.enabled, // 总开关不在本页编辑。
                field == Field.THEME ? value : draft.theme, // 只在选了主题时切换主题。
                field == Field.INCOMING ? value : draft.incoming, // 接收色不受另一侧影响。
                field == Field.OUTGOING ? value : draft.outgoing, // 发送色单独保留。
                field == Field.RADIUS ? value : draft.radius, // 由 Appearance 再应用圆角范围校验。
                field == Field.CLOCK ? value : draft.clock, // 时间格式与隐藏档使用既有整数协议。
                draft.size); // 媒体尺寸不在本页编辑。
        edited(); // 重画实际草稿效果并提示尚未保存。
    }

    private void edited() { // 确认选择不等于保存，恢复原值也不产生待写入操作。
        status = appearanceDirty() || wallpaperDirty() || pendingDirty() ? "修改尚未保存。" : "没有待保存的修改。"; // 未能读盘的待恢复差异同样属于尚未保存的选择。
        if (resumedWrite) status += "此前保存结果尚未确认，可重新读取核对。"; // 编辑另一类配置不能掩盖旧写入结果仍未知。
        render(); // 只更新本页；不向调用方发送已应用通知。
    }

    private boolean appearanceDirty() { // 只比较本页能改的五项外观字段。
        return saved != null && (draft.theme != saved.theme || draft.incoming != saved.incoming || draft.outgoing != saved.outgoing // 主题或任一侧颜色改变需要保存。
                || draft.radius != saved.radius || draft.clock != saved.clock); // 圆角与时间改变同样需要保存。
    }

    private boolean wallpaperDirty() { // 背景独立判断，不迫使外观文件重写。
        return savedWallpaper != null && wallpaper != savedWallpaper; // 回到初读值等于没有新修改。
    }

    private boolean pendingDirty() { // 初读或某类读失败时，旧窗口确认过的差异仍须参与离开保护。
        if (pendingAppearance != null) { // 恢复入口已完整校验十整数协议，不能把这份草稿当作没有修改。
            for (int field = 0; field < 5; field++) { // 逐项比较旧基线和旧草稿，不依赖尚未取得的新基线。
                if (pendingAppearance[field] != pendingAppearance[field + 5]) return true; // 任一真实差异就需要确认放弃。
            }
        }
        return pendingWallpaper != null && pendingWallpaper[0] != pendingWallpaper[1]; // 壁纸读失败时同样保留其待恢复选择。
    }

    void requestBack() { // 工具栏和挂载方的系统返回可共用此入口。
        if (saving || (busy && resumedWrite) || !isAttachedToWindow()) return; // 旧保存尚待串行初读对账时也不能伪装成可取消。
        if (!appearanceDirty() && !wallpaperDirty() && !pendingDirty() && !resumedWrite) { // 未完成对账与待恢复差异也纳入离开判断。
            back.run(); // 由自有窗口处理返回，不触发宿主原生设置入口。
            return; // 不再创建无意义的确认对话框。
        }
        show(new AlertDialog.Builder(platform(getContext(), palette.dark)).setTitle(resumedWrite ? "保存结果尚未确认，仍要返回？" : "放弃未保存的修改？") // 已提交的写入不能宣称放弃即撤销。
                .setMessage(resumedWrite ? "离开不会撤销已经提交的保存。重新打开后将再次读取实际设置。" : null) // 结果不明时明确说明返回与撤销的区别。
                .setNegativeButton("继续编辑", null) // 取消返回时所有草稿保持原样。
                .setPositiveButton(resumedWrite ? "返回" : "放弃并返回", (window, which) -> back.run()).create()); // 仅退出页面，不再写入或重复提交。
    }

    private static Appearance readAppearance() { // 工作线程调用；无法确认的记录不用于全量写回。
        try { // 存储不可用时仍保留可独立操作的壁纸区。
            AppearanceStore.Result result = Appearance.disk(); // 重开实际配置，允许现有存储识别旧版记录。
            return switch (result.status) { // 只接受可用的完整配置或明确的新装默认值。
                case FILE, LEGACY, MISSING -> result.value; // 完整文件、完整旧模块设置或确认没有配置。
                default -> null; // 损坏、部分有效或不可读时禁止覆盖未知字段。
            };
        } catch (RuntimeException | LinkageError failure) { // 读取异常不阻碍界面获得结束状态。
            return null; // 明确未获得可信配置。
        }
    }

    private ChatWallpaper readWallpaper() { // 工作线程重新打开壁纸文件，不使用进程缓存冒充读盘。
        try { // 确认缺失时允许默认模式，坏记录或读取失败保持未确认。
            return ChatWallpaperStore.editable(storage); // 只有有效记录或可确认的新装缺失才建立编辑基线，读失败不套用展示回退值。
        } catch (RuntimeException | LinkageError failure) { // 存储接口异常不能显示为已读取。
            return null; // 仅这一项暂不可编辑。
        }
    }

    private static Appearance writeAppearance(Appearance base, Appearance edited) { // 合并并保存用户实际修改的字段。
        try { // 异常时保留草稿，不冒充持久化完成。
            synchronized (Appearance.class) { // 排除本进程其他 Appearance 保存插入重读与写入之间。
                Appearance latest = readAppearance(); // 以最新的磁盘快照保留非本次编辑字段。
                if (latest == null) return null; // 不能确认最新值时不写入默认回退。
                Appearance merged = ClientAppearanceDraft.merge(base, edited, latest); // 与重建恢复使用同一差异规则，保留最新未编辑字段。
                AppearanceStore.Result result = merged.save(); // 由现有存储原子替换并重新打开文件逐项核对。
                return result.verified() ? result.value : null; // 只回填从磁盘复核通过的快照。
            }
        } catch (RuntimeException | LinkageError failure) { // 回执异常时不宣称文件未改动或已回滚。
            return null; // 告知主线程结果未能确认。
        }
    }

    private boolean writeWallpaper(ChatWallpaper requested) { // 壁纸走自己独立的落盘与读验，不触碰 Appearance。
        try { // 保存失败时允许保留本页选择稍后重试。
            return ChatWallpaperStore.save(storage, requested); // 该入口严格回读正式记录，默认回退值不能通过验收。
        } catch (RuntimeException | LinkageError failure) { // 异常不应将草稿当成进程已应用值。
            return false; // 交给界面显示未能确认。
        }
    }

    private void save() { // 主线程冻结草稿，工作线程只接受不可变的提交值。
        boolean appearance = appearanceDirty(); // 只有本页发生真实差异才提交外观文件。
        ChatWallpaper background = wallpaperDirty() ? wallpaper : null; // 未改壁纸时绝不写它的文件。
        if (busy || (!appearance && background == null)) return; // 禁止连点提交，也不写无变化的设置。
        Appearance base = saved, edited = draft; // 为后台合并保留本次编辑的起点和请求值。
        busy = saving = true; // 读验期间禁止编辑和页内返回，避免丢失本次回执。
        status = "正在写入并回读核对。"; // 直到两类结果回来才显示成功或失败。
        render(); // 立刻刷新本页控件，不等待磁盘同步。
        IO.execute(() -> { // 分别调用两份真实的本地存储。
            Appearance confirmed = appearance ? writeAppearance(base, edited) : null; // 只有已独立读验的结果才带回基线。
            boolean wallpaperOk = background != null && writeWallpaper(background); // 外观失败不掩盖独立的壁纸结果。
            main.post(() -> complete(appearance, confirmed, background, wallpaperOk)); // 主线程统一处理实际回执。
        });
    }

    private void complete(boolean appearance, Appearance confirmed, ChatWallpaper background, boolean wallpaperOk) { // 独立呈现两份文件的提交结果。
        if (confirmed != null) saved = draft = confirmed; // 外观已核对则更新基线，包括合并进来的其他最新值。
        if (wallpaperOk) savedWallpaper = wallpaper = background; // 仅壁纸确实保存时清除其草稿差异。
        busy = saving = false; // 失败部分保留草稿，重试只写剩余改动。
        status = (appearance ? (confirmed != null ? "外观已保存并回读。" : "外观保存未能确认，草稿已保留。") : "") // 明确外观是否通过正式文件核对。
                + (background != null ? (wallpaperOk ? "壁纸已保存并回读。" : "壁纸保存未能确认，草稿已保留。") : ""); // 明确壁纸结果，不掩盖部分成功。
        if (resumedWrite) status += "此前保存结果尚未完全核对，可重新读取。"; // 当前已确认项不能掩盖重建前仍未知的其他写入结果。
        if (pendingDirty()) status += "读取失败项的选择仍已保留。"; // 一类保存完成不能把另一类尚未恢复的差异说成已消失。
        render(); // 先展示可信回执，再交还应用通知。
        if (isAttachedToWindow() && (!appearance || confirmed != null) && (background == null || wallpaperOk)) applied.run(); // 本次所有待写项确认且页面仍有效时才通知挂载方。
    }
}