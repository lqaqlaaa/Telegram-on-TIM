package io.github.lqaqlaaa.tot; // 供工厂与正文适配器共用同一套宿主配色规则。

import android.content.Context; // 仅在宿主主题不可用时读取当前界面的资源。
import android.content.res.Configuration; // 提取资源配置中的夜间模式位。
import java.lang.reflect.Method; // 缓存主题查询入口，不缓存查询结果。
import java.lang.reflect.Modifier; // 确认入口无需宿主实例即可调用。

final class HostPalette { // 隔离 TIM 主题查询与不依赖 Android 的底色计算。
    private static volatile Method nightQuery; // 跨线程发布校验后的方法，空值表示改读资源。

    private static volatile int lastSignal; // 仅去重主题来源和昼夜变化的诊断，不用于决定下一次配色。

    private HostPalette() {} // 配色不持有界面状态，无需实例化。

    static void install(ClassLoader loader) { // 只在安装时解析 TIM 4.1.0 的公开主题接口。
        try { // 主题接口不可用时不阻断其他界面适配。
            Class<?> theme = loader.loadClass("com.tencent.mobileqq.utils.QQTheme"); // 使用宿主加载器定位主题类，不主动初始化。
            Method query = theme.getMethod("isNowThemeIsNight"); // 只查找公开且无参数的同名方法。
            nightQuery = Modifier.isStatic(query.getModifiers()) && query.getReturnType() == boolean.class ? query : null; // 只接受静态且返回原始布尔值的入口。
        } catch (Throwable ignored) { // 隔离宿主类加载器和反射解析的失败，安装不向外抛出。
            nightQuery = null; // 重装失败时不得沿用旧加载器的方法。
        }
    }

    static boolean night(Context context) { // 每次绘制重新判断，跟随 TIM 独立换肤。
        Method query = nightQuery; // 本次只取一次方法引用，避免检查和调用之间被替换。
        if (query != null) { // 仅在入口已通过签名校验时询问宿主。
            try { // 宿主主题可能尚未初始化完成。
                return signal((boolean) query.invoke(null), true); // 直接采用本次结果，日间也优先于资源配置。
            } catch (Throwable ignored) { // 本次调用失败就回退资源，下次仍允许重试。
            }
        }
        if (context == null) return signal(false, false); // 没有可查询的界面时按非夜间处理。
        int mode = context.getResources().getConfiguration().uiMode; // 读取此刻的窗口配置，不持有上下文。
        return signal((mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES, false); // 忽略设备类型位，仅明确的夜间标志为真。
    }

    private static boolean signal(boolean night, boolean tim) { // 每次读取均采用新结果，切换来源时也要让用户看见。
        int state = (tim ? 1 : 3) + (night ? 1 : 0); // 四种组合不与未初始化的零值重合。
        if (lastSignal != state) { // 连续消息不逐条报告相同结果。
            lastSignal = state; // 即使下一次换肤仍须重新向 TIM 查询，不能用该标记替代查询。
            TotEntry.log((tim ? "主题来源 TIM QQTheme：" : "TIM 主题查询不可用，按窗口配置回退：") + (night ? "深色。" : "浅色。")); // 不输出主题编号或会话信息。
        }
        return night; // 回传刚刚实际取得的模式，不根据旧气泡亮度猜测开关。
    }

    static int standardFill(boolean outgoing, boolean night, int source) { // 仅供工厂和正文已验证的静态单色底图使用。
        if (!outgoing && night && (source >>> 24) != 0) return BubbleTheme.color(false, true); // 夜间接收底可由半透明色叠成，与引用接收底保持一致。
        return fill(outgoing, night, source); // 完全透明占位、日间和发送侧仍执行原有保护与选色。
    }

    static int fill(boolean outgoing, boolean night, int source) { // 只改变气泡底色，不读取或改写正文颜色。
        if ((source >>> 24) != 0xFF) return source; // 优先保留透明占位、半透明皮肤和过渡色的全部通道。
        if (night) return BubbleTheme.color(outgoing, true); // TIM 夜间仍可能交付白底或默认蓝底，不能再按原底亮度筛选。
        double red = linear(source >>> 16); // 将红通道移至最低八位并解码。
        double green = linear(source >>> 8); // 将绿通道移至最低八位并解码。
        double blue = linear(source); // 蓝通道已经位于最低八位。
        float y = (float) (0.2126 * red + 0.7152 * green + 0.0722 * blue); // 按线性 sRGB 权重求相对亮度，与主题阈值使用相同精度。
        if (!outgoing && y <= 0.40f) return BubbleTheme.color(false, true); // 按现有深底上限为接收侧保留可搭配白字的暗底。
        return BubbleTheme.forSurface(outgoing, false, source, y); // 日间浅底、深绿发送及中间亮度保护均由原规则决定。
    }

    private static double linear(int channel) { // 将低八位的 sRGB 编码转换为线性光强。
        double s = (channel & 0xFF) / 255.0; // 屏蔽高位其他通道并归一化到零至一。
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4); // 暗部用线性段，其余按标准幂函数解码。
    }
}
