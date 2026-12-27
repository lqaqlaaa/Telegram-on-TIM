package io.github.lqaqlaaa.tot; // 供同包的消息标记和本地单元测试调用。

import java.time.Instant; // 将两种单位的时间戳还原为同一时间轴上的瞬间。
import java.time.ZoneId; // 接收本次绑定时取得的本地时区及其规则。
import java.time.format.DateTimeFormatter; // 用不可变的格式器生成两位小时和两位分钟。
import java.util.Locale; // 让时分格式不依赖宿主的语言设置。

final class MessageClock { // 只负责普通消息的时分换算，不依赖视图或消息对象。
    private static final long FIRST_SECOND = 946_684_800L; // 以 UTC 2000 年元旦零点为有效纪元秒下界，包含该秒。
    private static final long END_SECOND = 4_102_444_800L; // 以 UTC 2100 年元旦零点为上界，排除该秒及之后的时间。
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT); // 只复用二十四小时格式，不缓存时间值或时区。

    private MessageClock() {} // 禁止实例化，换算不需要跨消息保存状态。

    static String format(long timestamp, ZoneId zone) { // 由调用方在每次绑定时提供原始时间戳和当前时区。
        if (zone == null) return null; // 缺少时区时不猜测本地偏移，也不回退到世界时。
        try { // 将时间解析和时区换算的失败限制在当前标记内。
            Instant instant; // 仅在本次调用中保留通过范围校验的瞬间。
            if (timestamp >= FIRST_SECOND && timestamp < END_SECOND) { // 先匹配秒区间，兼容九位秒值和超出有符号整数上限的秒值。
                instant = Instant.ofEpochSecond(timestamp); // 直接按秒解析，不把外部输入乘以一千。
            } else if (timestamp >= FIRST_SECOND * 1000L && timestamp < END_SECOND * 1000L) { // 仅放大已知安全的界限，毫秒区间与秒区间不相交。
                instant = Instant.ofEpochMilli(timestamp); // 保留毫秒精度，避免临近下一分钟时向上取整。
            } else { // 两个区间之间的数值也可能是单位错误，不能只凭位数推断。
                return null; // 拒绝占位值、越界时间和不支持的单位。
            }
            return FORMAT.format(instant.atZone(zone)); // 使用消息发生时的实际偏移处理跨日及夏令时，再输出本地时分。
        } catch (RuntimeException ignored) { // 时区规则不可用或格式化失败时不向宿主传播异常。
            return null; // 放弃这条标记，不输出原始时间或异常详情。
        }
    }
}
