package io.github.lqaqlaaa.tot; // 直接测试与两处绘制路径共用的实际选色函数。

import org.junit.Test; // 用现有 JUnit 4 运行纯 Java 配色用例。
import static org.junit.Assert.assertEquals; // 逐位核对包含透明度的完整 ARGB 值。

public class HostPaletteTest { // 不依赖 TIM 进程、控件或 Android 颜色工具。
    @Test // 复现 08 阶段确认的默认接收白底与发送蓝底。
    public void timDefaultsFollowCurrentTheme() { // 原底不变时切换日夜，不能复用上次配色。
        assertEquals(0xFFFFFFFF, HostPalette.fill(false, false, 0xFFFFFFFF)); // 日间接收沿用白底。
        assertEquals(0xFFEFFFDE, HostPalette.fill(true, false, 0xFF508FFF)); // 文字可同步改色时使用官方默认浅绿。
        assertEquals(0xFF232E3B, HostPalette.fill(false, true, 0xFFFFFFFF)); // 夜间即使收到纯白原底也要切为暗蓝灰。
        assertEquals(0xFF3E618A, HostPalette.fill(true, true, 0xFF508FFF)); // 夜间默认蓝底按发送方向直接换深蓝。
    }

    @Test // 检查深色皮肤以及工厂已换色后正文再次绑定的情况。
    public void darkSurfacesStayReadableWithWhiteText() { // 两侧均须兼容白字，日间发送仍区别于夜间发送。
        assertEquals(0xFF232E3B, HostPalette.fallback(false, false, 0xFF202124)); // 日间深底接收应换为夜间接收色。
        assertEquals(0xFF23734B, HostPalette.fallback(true, false, 0xFF202124)); // 同一深底用于发送时应换深绿。
        assertEquals(0xFF232E3B, HostPalette.fallback(false, false, 0xFF232E3B)); // 接收暗底二次绑定不得变白。
        assertEquals(0xFF23734B, HostPalette.fallback(true, false, 0xFF23734B)); // 发送深绿二次绑定不得变浅绿。
        assertEquals(0xFF3E618A, HostPalette.fallback(true, true, 0xFF202124)); // 夜间深底发送不应沿用日间深绿。
    }

    @Test // 用跨越两个亮度阈值的相邻八位灰度检查实际 sRGB 解码。
    public void daylightPreservesAmbiguousSurfacesOnly() { // 不直接传入亮度，防止错误的通道算法漏检。
        assertEquals(0xFF232E3B, HostPalette.fallback(false, false, 0xFFA9A9A9)); // 亮度约 0.397，仍属深底接收。
        assertEquals(0xFFAAAAAA, HostPalette.fallback(false, false, 0xFFAAAAAA)); // 亮度约 0.402，不再推断正文为白字。
        assertEquals(0xFFD9D9D9, HostPalette.fallback(true, false, 0xFFD9D9D9)); // 亮度约 0.694，尚不满足日间浅底阈值。
        assertEquals(0xFFEFFFDE, HostPalette.fallback(true, false, 0xFFDADADA)); // 亮度约 0.701，日间发送启用浅绿。
        assertEquals(0xFFFFFFFF, HostPalette.fallback(false, false, 0xFFDADADA)); // 同一浅底接收换为纯白。
        assertEquals(0xFF3E618A, HostPalette.fallback(true, true, 0xFFD9D9D9)); // 夜间不受日间中间亮度保护限制。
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

    @Test // 原普通文字在查询主题前就会拒绝这些半透明来源，引用却已经正常配色。
    public void standardNightIncomingAcceptsTranslucentPaintOnlyOnThatPath() { // 使用同一原底来回切换，防止工厂与文字逻辑分叉。
        for (int source : new int[]{0x01000000, 0x33FFFFFF, 0x80182533, 0xFEFFFFFF}) { // 覆盖弱叠色、半透明白、暗底和接近不透明的边界。
            assertEquals(0xFF232E3B, HostPalette.standardFill(false, true, source)); // 只给已核对的普通接收气泡铺完整夜间色。
            assertEquals(source, HostPalette.standardFill(false, false, source)); // 关闭夜间主题后不残留深色覆盖。
            assertEquals(source, HostPalette.standardFill(true, true, source)); // 同一张发送底图不走接收修正。
            assertEquals(source, HostPalette.standardFill(true, false, source)); // 日间发送仍保留半透明皮肤。
        }
    }

    @Test // 保留原有通用透明度测试，并单独覆盖标准气泡的特殊边界。
    public void standardFillNeverPaintsAnEmptySlot() { // 完全透明不等于半透明背景，透明白也必须保留。
        assertEquals(0, HostPalette.standardFill(false, true, 0)); // 未识别结构的哨兵值不能触发换色。
        assertEquals(0x00FFFFFF, HostPalette.standardFill(false, true, 0x00FFFFFF)); // 透明占位不变成实体色块。
        assertEquals(0xFF232E3B, HostPalette.standardFill(false, true, 0xFFFFFFFF)); // 原厂白底在夜间仍跟随 TIM。
        assertEquals(0xFFFFFFFF, HostPalette.standardFill(false, false, 0xFFFFFFFF)); // 切回浅色不得缓存夜间状态。
        assertEquals(0xFF3E618A, HostPalette.standardFill(true, true, 0xFF508FFF)); // 原厂发送侧蓝底继续适配。
    }

    @Test // 用 TIM 4.1.0 默认资源和 tim_night_config.json 的原色对照普通气泡与引用外底。
    public void tim410StandardFillsMatchRepliesAcrossThemeChanges() { // 同时检验换肤后取得新底图和复用旧原底的情况。
        for (boolean night : new boolean[]{false, true, false, true}) { // 连续切换日、夜、日、夜，让两套原底都经历一次往返。
            int replyIn = HostPalette.fill(false, night, BubbleTheme.color(false, night)); // 按 MediaStyle.reply 的接收路径计算引用底色。
            int replyOutBase = night ? BubbleTheme.color(true, true) : 0xFF176CA5; // 发送引用夜间用主题色，日间用适配白字的深蓝基底。
            int replyOut = HostPalette.fill(true, night, replyOutBase); // 通过引用使用的通用选色函数取得发送对照色。
            assertEquals(night ? 0xFF232E3B : 0xFFFFFFFF, replyIn); // 锁定接收引用的夜间蓝灰和日间白色，防止两条路径一起偏色。
            assertEquals(night ? 0xFF3E618A : 0xFFEFFFDE, replyOut); // 锁定发送引用的夜间深蓝和日间浅绿。
            assertEquals(replyIn, HostPalette.standardFill(false, night, 0xFFFFFFFF)); // 复用日间接收白底时，切夜和切回均应与引用同色。
            assertEquals(night ? replyIn : 0x1AFFFFFF, HostPalette.standardFill(false, night, 0x1AFFFFFF)); // 夜间接收叠色应匹配引用，日间复用时保留半透明原底。
            assertEquals(replyOut, HostPalette.standardFill(true, night, 0xFF508FFF)); // 复用日间发送蓝底时，按当前主题匹配引用。
            assertEquals(replyOut, HostPalette.standardFill(true, night, 0xFF314A77)); // 复用夜间发送深蓝底时，切回日间也应恢复引用浅绿。
        }
    }

    @Test public void matchInkToActualFill() { // 对比度在黑白交界两侧应明确反转。
        assertEquals(0xFF000000, HostPalette.ink(0xFFEFFFDE)); // 官方日间浅绿不能沿用 TIM 白字。
        assertEquals(0xFFFFFFFF, HostPalette.ink(0xFF3E618A)); // 官方夜间发送色配白字。
        assertEquals(0xFFFFFFFF, HostPalette.ink(0xFF757575)); // 较暗的中灰优先白字。
        assertEquals(0xFF000000, HostPalette.ink(0xFF767676)); // 亮一级时黑字对比度更高。
        assertEquals(0xFF23734B, HostPalette.fallback(true, false, 0xFF508FFF)); // 工厂独自工作时仍保护原有白字。
    }
}
