package io.github.lqaqlaaa.tot; // 让设置面板和绘制回调共用同一份不可变快照。

import java.io.File; // 由启动入口传入固定文件，不依赖宿主 Activity。
import java.util.Map; // 用普通键值表示只读的旧版外观快照。
import java.util.function.Supplier; // 只有缺少新记录才获取旧值，独立 JVM 可使用相同入口。

final class Appearance { // 不保留页面、账号或任何聊天内容。
    private static volatile Appearance active = defaults(); // 一次替换全部字段，避免绘制读到一半新一半旧的配置。
    private static volatile boolean bootEnabled; // 启动决策独立于本次运行中随后保存的开关。
    private static AppearanceStore store = new AppearanceStore(null, null); // 绑定前明确不可用，读写均由类锁串行化。
    final boolean enabled; // 总开关在下次启动决定是否安装聊天回调。
    final int theme; // 0 跟随、1 经典、2 深蓝、3 日间蓝。
    final int incoming, outgoing; // 两侧独立覆盖，零代表使用所选主题。
    final int radius; // 气泡外圆角以 dp 存储，允许直角。
    final int clock; // 时分、秒、十二小时制及隐藏共五个选项。
    final int size; // 单图或表情的目标长边，零保留原始尺寸。

    Appearance(boolean enabled, int theme, int incoming, int outgoing, int radius, int clock, int size) { // 从表单或本地偏好进入时统一校验。
        this.enabled = enabled; // 保留显式的启用意愿。
        this.theme = theme >= 0 && theme <= 3 ? theme : 0; // 未知主题退回跟随 TIM。
        this.incoming = opaque(incoming); // 不接受会透出壁纸的半透明接收色。
        this.outgoing = opaque(outgoing); // 发送侧同样拒绝损坏的透明度。
        this.radius = radius >= 0 && radius <= 24 ? radius : 12; // 超界回退到默认圆角，避免挤压内容。
        this.clock = clock >= 0 && clock <= 4 ? clock : 0; // 未知格式继续显示时分。
        this.size = size == 0 || (size >= 72 && size <= 240) ? size : 144; // 保留原图选项并限制放大范围。
    }

    private static int opaque(int color) { // 仅允许完整 RGB 覆盖或主题色哨兵。
        return color >>> 24 == 255 ? color : 0; // 黑色由不透明 ARGB 表示，不与零混淆。
    }

    static Appearance defaults() { // 新装与恢复默认使用相同初始值。
        return new Appearance(false, 0, 0, 0, 12, 0, 144); // 默认不改变 TIM，保留可发现的设置入口。
    }

    static Appearance current() { // 热路径只读内存，不在滚动时访问磁盘。
        return active; // 调用者取得这一个版本的所有字段。
    }

    int fill(boolean sent, boolean hostNight) { // 预览与真正的气泡共享同一优先级。
        int override = sent ? outgoing : incoming; // 接收和发送色可以分别恢复主题。
        if (override != 0) return override; // 显式选择的纯色优先于预设。
        if (theme == 3 && sent) return 0xFFE6F2FC; // 取 Telegram Android bluebubbles.attheme 的 chat_outBubble。
        return BubbleTheme.color(sent, theme == 2 || (theme == 0 && hostNight)); // 只有跟随模式读取 TIM 的明暗选择。
    }

    static synchronized AppearanceStore.Result start(File file, Supplier<Map<String, ?>> legacy) { // 由主进程入口绑定唯一位置并冷读，测试走同一路径。
        store = new AppearanceStore(file, legacy); // 只在启动时选择文件，不因窗口或编辑页面变化而切换。
        AppearanceStore.Result initial = store.read(); // 完整解码后才发布，错误状态同时留给运行日志。
        active = initial.value; // 冷启动时按存储结果初始化快照，失败则退回默认值。
        bootEnabled = initial.value.enabled; // 固定这一进程安装聊天回调的依据。
        return initial; // 供入口说明实际读取来源和是否启用。
    }

    static boolean startedEnabled() { // 面板与安装分支共用本次启动时的开关。
        return bootEnabled; // 后续保存只会改变下次启动的决定。
    }

    static synchronized AppearanceStore.Result disk() { // 打开面板时从后台串行重新读取，避免读到替换中的半成品。
        return store.read(); // 不信任内存回显，也不让读盘错误改动运行中的聊天状态。
    }

    AppearanceStore.Result save() { // 提交只需要表单冻结后的七项值，不再借用 Activity。
        synchronized (Appearance.class) { // 写入、重开、校验、发布必须在同一临界区内完成。
            AppearanceStore.Result saved = store.write(this); // 等待正式文件重新读回并与请求逐项比较。
            if (saved.verified()) active = saved.value; // 只发布已核对的独立快照，失败不改变原内存配置。
            return saved; // 界面按真实结果回填或保留失败草稿。
        }
    }
}
