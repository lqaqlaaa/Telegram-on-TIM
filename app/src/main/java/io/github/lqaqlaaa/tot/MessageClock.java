package io.github.lqaqlaaa.tot; // 供同包的消息标记和本地单元测试调用。

import java.time.Instant; // 将两种单位的时间戳还原为同一时间轴上的瞬间。
import java.time.ZoneId; // 接收本次绑定时取得的本地时区及其规则。
import java.time.format.DateTimeFormatter; // 按外观设置复用不可变的本地时间格式器。
import java.util.Locale; // 固定数字和 AM、PM，不依赖宿主的语言设置。

final class MessageClock { // 负责时间换算与时间字色计算，不持有视图或消息对象。
    private static final long FIRST_SECOND = 946_684_800L; // 以 UTC 2000 年元旦零点为有效纪元秒下界，包含该秒。
    private static final long END_SECOND = 4_102_444_800L; // 以 UTC 2100 年元旦零点为上界，排除该秒及之后的时间。
    private static final DateTimeFormatter[] FORMATS = { // 数组索引与外观选项零至三一致，不缓存时区和时刻。
        DateTimeFormatter.ofPattern("HH:mm", Locale.US), // 默认显示两位小时和分钟，与原版一致。
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US), // 二十四小时制追加两位秒数。
        DateTimeFormatter.ofPattern("h:mm a", Locale.US), // 十二小时制不补小时的前导零，末尾标注上下午。
        DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US) // 十二小时制同时保留秒和上下午。
    };

    private MessageClock() {} // 禁止实例化，换算不需要跨消息保存状态。

    static int timeColor(boolean outgoing, int fill, int bodyInk) { // 按本行最终底色和方向选时间色，强制主题或单侧自选时不再猜测宿主昼夜。
        if (outgoing) { // 发送与接收分别匹配，防止把接收白底误当作发送预设。
            if (fill == 0xFFEFFFDE) return 0xFF70B15C; // Telegram Android 的 ThemeColors.java：经典浅绿对应 chat_outTimeText。
            if (fill == 0xFF3E618A) return 0xFF8FBCDF; // darkblue.attheme 的发送时间为浅蓝，不复用正文白字。
            if (fill == 0xFFE6F2FC) return 0xF78CAABD; // bluebubbles.attheme 的发送时间保留原有 F7 透明通道。
        } else { // 经典与日间蓝共用白色接收气泡。
            if (fill == 0xFFFFFFFF) return 0xFFA1AAB3; // ThemeColors.java 的 chat_inTimeText 与黑色正文分层。
            if (fill == 0xFF232E3B) return 0xD98091A0; // darkblue.attheme 的接收时间须保留 D9 透明通道。
        }
        return bodyInk == 0xFF000000 ? 0xB3000000 : 0xCCFFFFFF; // 自选底色沿用正文的黑白对比方向，深底白字保留较高的不透明度。
    }

    static int scaledAlpha(int original, int overall) { // 由绘制端传入零至二百五十五的原始通道和外部整体透明度。
        return (original * overall + 127) / 255; // 每次从原通道四舍五入，不让重复渐变叠乘，也不把半透明主题复原为实色。
    }

    static String format(long timestamp, ZoneId zone) { // 保留旧入口供默认格式及既有回归调用。
        return format(timestamp, zone, 0); // 两种入口共享单位判定、边界和时区规则。
    }

    static String format(long timestamp, ZoneId zone, int clock) { // 由绑定端传入本次显示档位，不在纯计算层访问偏好。
        if (zone == null || clock == 4) return null; // 禁用或缺失时区时不生成标签，也不为其留位。
        int index = clock >= 0 && clock < FORMATS.length ? clock : 0; // 未知档位安全恢复默认时分，避免越界。
        try { // 将时间解析和时区换算的失败限制在当前标记内。
            Instant instant; // 仅在本次调用中保留通过范围校验的瞬间。
            if (timestamp >= FIRST_SECOND && timestamp < END_SECOND) { // 先匹配秒区间，兼容九位秒值和超出有符号整数上限的秒值。
                instant = Instant.ofEpochSecond(timestamp); // 直接按秒解析，不把外部输入乘以一千。
            } else if (timestamp >= FIRST_SECOND * 1000L && timestamp < END_SECOND * 1000L) { // 仅放大已知安全的界限，毫秒区间与秒区间不相交。
                instant = Instant.ofEpochMilli(timestamp); // 保留毫秒精度，避免临近下一分钟时向上取整。
            } else { // 两个区间之间的数值也可能是单位错误，不能只凭位数推断。
                return null; // 拒绝占位值、越界时间和不支持的单位。
            }
            return FORMATS[index].format(instant.atZone(zone)); // 使用消息发生时的实际偏移处理跨日及夏令时，再按选项输出。
        } catch (RuntimeException ignored) { // 时区规则不可用或格式化失败时不向宿主传播异常。
            return null; // 放弃这条标记，不输出原始时间或异常详情。
        }
    }
}
