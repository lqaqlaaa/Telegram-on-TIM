package io.github.lqaqlaaa.tot; // 直接测试与两处绘制路径共用的实际选色函数。

import org.junit.Test; // 用现有 JUnit 4 运行纯 Java 配色用例。
import static org.junit.Assert.assertEquals; // 逐位核对包含透明度的完整 ARGB 值。

public class HostPaletteTest { // 不依赖 TIM 进程、控件或 Android 颜色工具。
    @Test // 复现 08 阶段确认的默认接收白底与发送蓝底。
    public void timDefaultsFollowCurrentTheme() { // 原底不变时切换日夜，不能复用上次配色。
        assertEquals(0xFFFFFFFF, HostPalette.fill(false, false, 0xFFFFFFFF)); // 日间接收沿用白底。
        assertEquals(0xFF23734B, HostPalette.fill(true, false, 0xFF508FFF)); // 默认蓝底的白字需要深绿发送底。
        assertEquals(0xFF182533, HostPalette.fill(false, true, 0xFFFFFFFF)); // 夜间即使收到纯白原底也要切为暗蓝灰。
        assertEquals(0xFF2B5278, HostPalette.fill(true, true, 0xFF508FFF)); // 夜间默认蓝底按发送方向直接换深蓝。
    }

    @Test // 检查深色皮肤以及工厂已换色后正文再次绑定的情况。
    public void darkSurfacesStayReadableWithWhiteText() { // 两侧均须兼容白字，日间发送仍区别于夜间发送。
        assertEquals(0xFF182533, HostPalette.fill(false, false, 0xFF202124)); // 日间深底接收应换为夜间接收色。
        assertEquals(0xFF23734B, HostPalette.fill(true, false, 0xFF202124)); // 同一深底用于发送时应换深绿。
        assertEquals(0xFF182533, HostPalette.fill(false, false, 0xFF182533)); // 接收暗底二次绑定不得变白。
        assertEquals(0xFF23734B, HostPalette.fill(true, false, 0xFF23734B)); // 发送深绿二次绑定不得变浅绿。
        assertEquals(0xFF2B5278, HostPalette.fill(true, true, 0xFF202124)); // 夜间深底发送不应沿用日间深绿。
    }

    @Test // 用跨越两个亮度阈值的相邻八位灰度检查实际 sRGB 解码。
    public void daylightPreservesAmbiguousSurfacesOnly() { // 不直接传入亮度，防止错误的通道算法漏检。
        assertEquals(0xFF182533, HostPalette.fill(false, false, 0xFFA9A9A9)); // 亮度约 0.397，仍属深底接收。
        assertEquals(0xFFAAAAAA, HostPalette.fill(false, false, 0xFFAAAAAA)); // 亮度约 0.402，不再推断正文为白字。
        assertEquals(0xFFD9D9D9, HostPalette.fill(true, false, 0xFFD9D9D9)); // 亮度约 0.694，尚不满足日间浅底阈值。
        assertEquals(0xFFE1FFC7, HostPalette.fill(true, false, 0xFFDADADA)); // 亮度约 0.701，日间发送启用浅绿。
        assertEquals(0xFFFFFFFF, HostPalette.fill(false, false, 0xFFDADADA)); // 同一浅底接收换为纯白。
        assertEquals(0xFF2B5278, HostPalette.fill(true, true, 0xFFD9D9D9)); // 夜间不受日间中间亮度保护限制。
    }

    @Test // 透明度保护应早于任何日夜配色分支。
    public void nonOpaqueSourcesKeepEveryChannel() { // 覆盖透明占位、半透明蓝和仅差一级不透明的白底。
        for (int source : new int[]{0x00000000, 0x80508FFF, 0xFEFFFFFF}) { // 同一原底分别传入四种方向与主题组合。
            assertEquals(source, HostPalette.fill(false, false, source)); // 日间接收保留原色。
            assertEquals(source, HostPalette.fill(true, false, source)); // 日间发送不得补足透明度。
            assertEquals(source, HostPalette.fill(false, true, source)); // 夜间接收不得强制铺暗底。
            assertEquals(source, HostPalette.fill(true, true, source)); // 夜间发送不得强制铺深蓝。
        }
    }
}
