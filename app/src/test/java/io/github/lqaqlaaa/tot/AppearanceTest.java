package io.github.lqaqlaaa.tot; // 独立测试外观快照，不依赖 TIM 或模拟账号。

import org.junit.Test; // 用已有 JVM 测试任务运行配置回归。
import static org.junit.Assert.*; // 对每个有效边界和组合给出明确期望。

public class AppearanceTest { // 不读写真实设备偏好。
    @Test public void defaultsAndManualModes() { // 验证未配置时的行为和强制主题。
        Appearance a = Appearance.defaults(); // 每次取得独立默认值，不污染运行时配置。
        assertFalse(a.enabled); // 默认关闭聊天改动。
        assertEquals(0xFFEFFFDE, a.fill(true, false)); // 跟随白天的官方浅绿发送色。
        assertEquals(0xFF232E3B, a.fill(false, true)); // 跟随夜晚的官方接收色。
        assertEquals(0xFFFFFFFF, new Appearance(true, 1, 0, 0, 0, 0, 0).fill(false, true)); // 深色宿主上强制日间。
        assertEquals(0xFF3E618A, new Appearance(true, 2, 0, 0, 0, 0, 0).fill(true, false)); // 浅色宿主上强制夜间。
        assertEquals(0xFFE6F2FC, new Appearance(true, 3, 0, 0, 0, 0, 0).fill(true, true)); // 日间蓝不跟随夜间。
    }

    @Test public void overridesAndBounds() { // 验证两侧独立选色以及特殊零值。
        Appearance a = new Appearance(true, 2, 0xFF000000, 0xFFCCEEFF, 0, 4, 0); // 同时启用纯黑、直角、隐藏时间和原图。
        assertTrue(a.enabled); // 主开关保持显式开启。
        assertEquals(0xFF000000, a.fill(false, false)); // 纯黑不等同于主题默认。
        assertEquals(0xFFCCEEFF, a.fill(true, true)); // 自定义发送色优先于深蓝。
        assertEquals(0, a.radius); // 不强制给直角增加半径。
        assertEquals(4, a.clock); // 隐藏时间是有效模式。
        assertEquals(0, a.size); // 保留原始尺寸。
        for (int size : new int[]{72, 240}) { // 允许最小与最大长边。
            assertEquals(size, new Appearance(true, 0, 0, 0, 24, 2, size).size); // 两端均不应回退。
        }
    }

    @Test public void invalidFieldsFailIndependently() { // 损坏的字段不影响其他选项。
        Appearance a = new Appearance(true, -1, 0x01111111, 0xFF010203, 25, 5, 71); // 混入越界值和半透明色。
        assertEquals(0, a.theme); // 退回跟随。
        assertEquals(0, a.incoming); // 拒绝半透明覆盖。
        assertEquals(0xFF010203, a.outgoing); // 合法发送色仍保留。
        assertEquals(12, a.radius); // 越界圆角回到十二。
        assertEquals(0, a.clock); // 非法时间编号回时分。
        assertEquals(144, a.size); // 防止过小的目标长边。
    }
}
