package io.github.lqaqlaaa.tot; // 测试位于同包，只调用对自绘页面开放的入口。

import org.junit.Test; // 使用工程现有的 JUnit 4 任务，不启动 Android 或 TIM。
import static org.junit.Assert.assertEquals; // 用精确 ARGB 核对不透明底色和半透明字色。
import static org.junit.Assert.assertFalse; // 断言固定日间不服从系统夜间位。
import static org.junit.Assert.assertTrue; // 断言固定深色和跟随夜间的暗色标志。

public class ClientThemeTest { // 每个用例用独立配置，不写真实偏好或全局状态。
    @Test public void followsSystemOnlyInModeZero() { // 检查四个档位乘两种系统状态的完整矩阵。
        for (boolean systemDark : new boolean[]{false, true}) { // 显式遍历白天和夜间，排除反向信号和固定档位泄漏。
            ClientTheme follow = ClientTheme.resolve(appearance(0, 0, 0), systemDark); // 跟随的结果只取传入的系统信号。
            assertEquals(systemDark, follow.dark); // 壁纸和窗口使用的是已解析的明暗。
            assertEquals(systemDark ? 0xFF151E27 : 0xFFF1F1F3, follow.page); // 跟随模式的页面底色确实随明暗变。
            assertEquals(systemDark ? 0xFF3E618A : 0xFFEFFFDE, follow.outgoing); // 跟随模式不把气泡留在上一套主题。
            ClientTheme classic = ClientTheme.resolve(appearance(1, 0, 0), systemDark); // 无论系统状态都选经典日间。
            assertFalse(classic.dark); // 固定浅色不受系统夜间影响。
            assertEquals(0xFFEFFFDE, classic.outgoing); // 经典日间发送保留官方浅绿。
            ClientTheme dark = ClientTheme.resolve(appearance(2, 0, 0), systemDark); // 不借用宿主皮肤判定强制深色。
            assertTrue(dark.dark); // 即使系统白天仍为深色。
            assertEquals(0xFF3E618A, dark.outgoing); // 深色发送底与模式匹配。
            ClientTheme blue = ClientTheme.resolve(appearance(3, 0, 0), systemDark); // Blue 选择来自独立档位，不是夜间分支。
            assertFalse(blue.dark); // 系统深色不能把 Blue 变成 Dark Blue。
            assertEquals(0xFFE6F2FC, blue.outgoing); // 固定日间蓝使用官方浅蓝气泡。
        }
        ClientTheme unknown = ClientTheme.resolve(appearance(99, 0, 0), true); // Appearance 将未知存储值正规化为跟随系统。
        assertTrue(unknown.dark); // 回退不能误把无效档位当成固定日间。
    }

    @Test public void exposesOfficialPanelAndChatColors() { // 锁定接线使用的色值，尤其是容易误当实色的透明通道。
        ClientTheme classic = ClientTheme.resolve(appearance(1, 0, 0), false); // 取 ThemeColors.java 默认项的事实色值。
        assertEquals(0xFFF1F1F3, classic.page); // windowBackgroundGray 不是聊天壁纸。
        assertEquals(0xFFFFFFFF, classic.surface); // windowBackgroundWhite 是设置面板的表面色。
        assertEquals(0xFF1A1D21, classic.text); // windowBackgroundWhiteBlackText 不等同于纯黑正文。
        assertEquals(0xFF82868A, classic.secondary); // windowBackgroundWhiteGrayText2。
        assertEquals(0xFF2678B6, classic.accent); // windowBackgroundWhiteBlueText3。
        assertEquals(0xFFD9D9D9, classic.divider); // divider。
        assertEquals(0xFFFFFFFF, classic.header); // actionBarDefault 在此固定版本为白色。
        assertEquals(0xFFFFFFFF, classic.inputSurface); // chat_messagePanelBackground。
        assertEquals(0xFF000000, classic.inputText); // chat_messagePanelText。
        assertEquals(0xFF858A84, classic.inputHint); // chat_messagePanelHint。
        assertEquals(0xFF000000, classic.bubbleText); // chat_messageTextIn 与 chat_messageTextOut。
        assertEquals(0xFFFFFFFF, classic.incoming); // chat_inBubble。
        ClientTheme dark = ClientTheme.resolve(appearance(2, 0, 0), false); // 取 darkblue.attheme 的直接覆盖。
        assertEquals(0xFF151E27, dark.page); // windowBackgroundGray。
        assertEquals(0xFF1D2733, dark.surface); // windowBackgroundWhite 区别于标题和编辑区底色。
        assertEquals(0xFFFFFFFF, dark.text); // windowBackgroundWhiteBlackText。
        assertEquals(0x6FF1FDFF, dark.secondary); // windowBackgroundWhiteGrayText2 保留 6F 通道。
        assertEquals(0xFF64B5EF, dark.accent); // windowBackgroundWhiteBlueText3。
        assertEquals(0x95000000, dark.divider); // divider 保留 95 通道。
        assertEquals(0xFF242D39, dark.header); // actionBarDefault。
        assertEquals(0xFF212D3B, dark.inputSurface); // chat_messagePanelBackground。
        assertEquals(0xFFFFFFFF, dark.inputText); // chat_messagePanelText。
        assertEquals(0x6EDBEFFF, dark.inputHint); // chat_messagePanelHint 保留 6E 通道。
        assertEquals(0xFFFAFAFA, dark.bubbleText); // chat_messageTextIn 与 chat_messageTextOut。
        assertEquals(0xFF232E3B, dark.incoming); // chat_inBubble。
        ClientTheme blue = ClientTheme.resolve(appearance(3, 0, 0), true); // Blue 有直接覆盖的键，其余继承默认表。
        assertEquals(0xFF8C8F91, blue.secondary); // bluebubbles.attheme 的 windowBackgroundWhiteGrayText2。
        assertEquals(0xFFFFFFFF, blue.header); // bluebubbles.attheme 的 actionBarDefault。
        assertEquals(0xFFFFFFFF, blue.incoming); // bluebubbles.attheme 未覆盖 chat_inBubble，继承白色。
    }

    @Test public void appliesIndependentAppearanceOverrides() { // 只修改用户指定的那一侧，透明色仍使用 Appearance 的校验。
        ClientTheme incomingOnly = ClientTheme.resolve(appearance(0, 0xFF000000, 0), true); // 纯黑是合法覆盖，不等于默认哨兵。
        assertEquals(0xFF000000, incomingOnly.incoming); // 接收自选色优先于跟随深色。
        assertEquals(0xFF3E618A, incomingOnly.outgoing); // 发送依然跟随系统深色。
        ClientTheme outgoingOnly = ClientTheme.resolve(appearance(3, 0x80334455, 0xFF336699), true); // 混入非法透明接收色和合法发送色。
        assertEquals(0xFFFFFFFF, outgoingOnly.incoming); // 透明覆盖被 Appearance 过滤并回到日间蓝预设。
        assertEquals(0xFF336699, outgoingOnly.outgoing); // 不让固定主题吞掉发送侧的自选色。
        ClientTheme both = ClientTheme.resolve(appearance(1, 0xFF112233, 0xFF445566), false); // 两侧同时设置不同且合法的颜色。
        assertEquals(0xFF112233, both.incoming); // 接收不受发送覆盖影响。
        assertEquals(0xFF445566, both.outgoing); // 发送不受接收覆盖影响。
        assertEquals(0xFFFFFFFF, both.surface); // 自选气泡不污染普通面板。
    }

    private static Appearance appearance(int mode, int incoming, int outgoing) { // 单测只构造快照，不初始化或改写存储。
        return new Appearance(false, mode, incoming, outgoing, 12, 0, 144); // 关闭总开关时，独立设置预览仍可解析相同的颜色。
    }
}
