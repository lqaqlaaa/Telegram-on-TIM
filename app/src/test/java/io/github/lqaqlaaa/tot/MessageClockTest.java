package io.github.lqaqlaaa.tot; // 在同包的 JVM 测试里直接调用实际的时间换算方法。

import java.time.Instant; // 用明确的 UTC 日期定位跨日和夏令时切换瞬间。
import java.time.ZoneId; // 指定带真实历史规则的地区时区，不修改进程默认时区。
import java.time.ZoneOffset; // 用固定偏移隔离时间戳边界与地区规则。
import org.junit.Test; // 使用工程已有的 JUnit 4 发现测试方法。

import static org.junit.Assert.assertEquals; // 逐字符核对二十四小时制、前导零和冒号。
import static org.junit.Assert.assertNull; // 验证无效输入不会生成看似有效的时分。

public class MessageClockTest { // 所有预期值均独立给出，不用待测格式器推导答案。
    @Test // 检查同一秒内两种时间单位的输出和下一分钟的起点。
    public void secondsAndMillisPreserveLeadingZerosWithoutRounding() { // 使用 UTC 2024 年元旦凌晨三点零四分的最后一秒。
        assertEquals("03:04", MessageClock.format(1_704_078_299L, ZoneOffset.UTC)); // 小时和分钟都只占一位时仍需补零。
        assertEquals("03:04", MessageClock.format(1_704_078_299_999L, ZoneOffset.UTC)); // 五十九秒九百九十九毫秒不能提前进位。
        assertEquals("03:05", MessageClock.format(1_704_078_300_000L, ZoneOffset.UTC)); // 再过一毫秒才进入下一分钟。
    }

    @Test // 分别检查秒区间的两端以及有符号三十二位秒值的溢出点。
    public void secondsUseUtcBoundsAndRemainLongAfter2038() { // 按 UTC 瞬间判断范围，不按换算后的本地年份判断。
        assertNull(MessageClock.format(946_684_799L, ZoneOffset.UTC)); // 早于二千年元旦一秒时拒绝。
        assertEquals("00:00", MessageClock.format(946_684_800L, ZoneOffset.UTC)); // 下界本身只有九位，仍是合法秒值。
        assertEquals("23:00", MessageClock.format(946_684_800L, ZoneOffset.ofHours(-1))); // 下界在西一区仍是前一天，不能因此被拒绝。
        assertEquals("03:14", MessageClock.format(2_147_483_648L, ZoneOffset.UTC)); // 超出有符号整数上限一秒后仍应正确换算。
        assertEquals("23:59", MessageClock.format(4_102_444_799L, ZoneOffset.UTC)); // 接受二〇九九年最后一秒。
        assertNull(MessageClock.format(4_102_444_800L, ZoneOffset.UTC)); // 到达二一〇〇年元旦时不能改猜毫秒。
    }

    @Test // 用独立毫秒值检查下界包含、上界排除的约定。
    public void millisecondsRespectBothEndpointsExactly() { // 对照首尾各相差一毫秒的输入。
        assertNull(MessageClock.format(946_684_799_999L, ZoneOffset.UTC)); // 十二位毫秒值仍须检查下限。
        assertEquals("00:00", MessageClock.format(946_684_800_000L, ZoneOffset.UTC)); // 不能只认十三位毫秒值。
        assertEquals("23:59", MessageClock.format(4_102_444_799_999L, ZoneOffset.UTC)); // 接受最后一个合法毫秒。
        assertNull(MessageClock.format(4_102_444_800_000L, ZoneOffset.UTC)); // 上界毫秒本身不在允许范围内。
    }

    @Test // 校验无时区、占位值、单位错误和长整数极值。
    public void invalidInputsProduceNoLabel() { // 不用当前时间或默认时区填补无效输入。
        assertNull(MessageClock.format(1_704_067_200L, null)); // 合法秒值也必须配有明确时区。
        assertNull(MessageClock.format(0L, ZoneOffset.UTC)); // 零值不应显示为午夜。
        assertNull(MessageClock.format(-1L, ZoneOffset.UTC)); // 负数占位值不能转成日期。
        assertNull(MessageClock.format(1L, ZoneOffset.UTC)); // 极小正数也不是普通消息时间。
        assertNull(MessageClock.format(17_040_672_000L, ZoneOffset.UTC)); // 位于秒和毫秒有效窗口之间的值不能猜测单位。
        assertNull(MessageClock.format(1_704_067_200_000_000L, ZoneOffset.UTC)); // 不支持的微秒值不能误作毫秒。
        assertNull(MessageClock.format(Long.MIN_VALUE, ZoneOffset.UTC)); // 最小长整数不得因取绝对值而漏检。
        assertNull(MessageClock.format(Long.MAX_VALUE, ZoneOffset.UTC)); // 最大长整数不得溢出成有效时间。
    }

    @Test // 同一瞬间切换本地时区后再切回，检查是否误用了先前的偏移。
    public void localMidnightAndZoneChangesUseEachSuppliedZone() { // 同时覆盖跨日与非整小时偏移。
        ZoneId shanghai = ZoneId.of("Asia/Shanghai"); // 一月的上海比 UTC 快八小时。
        long midnight = Instant.parse("2024-01-01T16:00:00Z").toEpochMilli(); // 此刻上海刚进入一月二日。
        assertEquals("23:59", MessageClock.format(midnight - 1, shanghai)); // 前一毫秒在上海仍是一月一日深夜。
        assertEquals("00:00", MessageClock.format(midnight, shanghai)); // 本地跨日后小时应归零而非二十四。
        assertEquals("08:00", MessageClock.format(midnight, ZoneId.of("America/Los_Angeles"))); // 同一瞬间在洛杉矶仍是一月一日上午。
        assertEquals("21:45", MessageClock.format(midnight, ZoneId.of("Asia/Kathmandu"))); // 加德满都的四十五分钟偏移不能丢失。
        assertEquals("00:00", MessageClock.format(midnight, shanghai)); // 再次传入上海时区时恢复本地午夜。
    }

    @Test // 用纽约春季切换点前后相邻的两个纪元秒验证跳时。
    public void springForwardSkipsTheMissingHour() { // 检查消息发生时的夏令时规则，而非运行测试时的偏移。
        ZoneId newYork = ZoneId.of("America/New_York"); // 使用地区规则而非固定西五区。
        long change = Instant.parse("2024-03-10T07:00:00Z").getEpochSecond(); // 该秒起纽约进入夏令时。
        assertEquals("01:59", MessageClock.format(change - 1, newYork)); // 前一秒仍按西五区换算。
        assertEquals("03:00", MessageClock.format(change, newYork)); // 直接跳过当地不存在的两点整。
    }

    @Test // 用纽约秋季切换点前后相邻的两个毫秒验证回拨。
    public void fallBackRepeatsTheLocalHour() { // 两个不同瞬间可以得到相同的本地时分。
        ZoneId newYork = ZoneId.of("America/New_York"); // 交给地区规则决定何时恢复标准时间。
        long change = Instant.parse("2024-11-03T06:00:00Z").toEpochMilli(); // 此刻纽约从西四区恢复到西五区。
        assertEquals("01:00", MessageClock.format(change - 3_600_000L, newYork)); // 回拨前一小时第一次到达凌晨一点。
        assertEquals("01:59", MessageClock.format(change - 1, newYork)); // 回拨前最后一毫秒仍处在夏令时。
        assertEquals("01:00", MessageClock.format(change, newYork)); // 回拨后应再次显示凌晨一点而非两点。
    }

    @Test // 固定同一瞬间，逐个比对外观设置中四个格式与禁用档。
    public void clockModesUseWholeLabelAndSkipDisabled() { // 凌晨三点测试十二小时制不补小时的前导零。
        long millis = 1_704_078_299_999L; // 接近下一分钟的最后一毫秒，不能四舍五入。
        assertEquals("03:04", MessageClock.format(millis, ZoneOffset.UTC, 0)); // 默认档与两参数入口一致。
        assertEquals("03:04:59", MessageClock.format(millis, ZoneOffset.UTC, 1)); // 毫秒输入保留整秒。
        assertEquals("3:04 AM", MessageClock.format(millis, ZoneOffset.UTC, 2)); // 短格式含空格和大写上午标记。
        assertEquals("3:04:59 PM", MessageClock.format(millis, ZoneOffset.ofHours(12), 3)); // 先换时区再判断下午并输出秒。
        assertNull(MessageClock.format(millis, ZoneOffset.UTC, 4)); // 关闭后无标签，不是空白字符串。
    }

    @Test // 午夜、正午及损坏的配置不能混淆显示模式或绕过原校验。
    public void clockBoundariesAndFallbackRemainSafe() { // 使用整秒核对十二点和双零补齐。
        long midnight = 1_704_067_200L; // 二〇二四年第一天的 UTC 零点。
        assertEquals("12:00:00 AM", MessageClock.format(midnight, ZoneOffset.UTC, 3)); // 午夜按十二点而非零点显示。
        assertEquals("12:00 PM", MessageClock.format(midnight + 43_200, ZoneOffset.UTC, 2)); // 半天后是正午。
        assertEquals("00:00", MessageClock.format(midnight, ZoneOffset.UTC, -1)); // 负档位回退原时分。
        assertEquals("00:00", MessageClock.format(midnight, ZoneOffset.UTC, Integer.MAX_VALUE)); // 过大档位不访问越界元素。
        assertNull(MessageClock.format(midnight, null, 1)); // 带秒选项不能替代缺失时区。
        assertNull(MessageClock.format(4_102_444_800L, ZoneOffset.UTC, 3)); // 末端排除规则也适用于十二小时制。
    }
}
