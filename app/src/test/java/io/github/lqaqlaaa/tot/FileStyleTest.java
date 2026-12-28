package io.github.lqaqlaaa.tot; // 检验实际布局约束和字色筛选，不构造宿主或模拟文件操作。

import org.junit.Test; // 沿用项目已有的本地测试入口。
import static org.junit.Assert.assertEquals; // 按真实控件锚点和间距核对两套排版。
import static org.junit.Assert.assertNull; // 验证模板和操作位不匹配时拒绝生成约束。
import static org.junit.Assert.assertFalse; // 验证保留语义颜色和占位色的分支。
import static org.junit.Assert.assertTrue; // 验证可跟随气泡底色的常规文字。

public class FileStyleTest { // 直接调用生产排版和颜色函数，不依赖 Android 视图桩。
    @Test // 这两种色值来自 TIM 4.1.0 文件面板的主、副文字资源。
    public void neutralFileLabelsFollowFill() { // 日间主副字及夜间白字均可调整对比度。
        assertTrue(FileStyle.neutral(0xFF1A1C1E)); // 文件名的轻微偏蓝不是操作提示。
        assertTrue(FileStyle.neutral(0xFF909094)); // 大小字允许保留灰色中的轻微色差。
        assertTrue(FileStyle.neutral(0xFFFFFFFF)); // 深底切浅底后原白字需要适配。
        assertTrue(FileStyle.neutral(0xFF203040)); // 最大色差正好为三十二时仍允许适配。
    }

    @Test // 确保操作色和错误提示不会因更换底图而一律黑白化。
    public void semanticAndHiddenColorsSurvive() { // 同时覆盖颜色阈值和完全透明的边界。
        assertFalse(FileStyle.neutral(0xFF0099FF)); // 在线按钮原生蓝色必须排除。
        assertFalse(FileStyle.neutral(0xFFE53935)); // 失败状态红字仍须醒目。
        assertFalse(FileStyle.neutral(0xFF203041)); // 超过色差界限一个单位即保持原样。
        assertFalse(FileStyle.neutral(0x00FFFFFF)); // 不显露透明占位。
    }

    @Test // 逻辑起止边交给宿主镜像，避免收发方向或 RTL 导致第二行错列。
    public void columnsHaveOneLogicalStart() { // 普通和在线文件的文字都必须位于原图标之后。
        for (boolean online : new boolean[]{false, true}) { // 分别验证两种真实入口使用的约束图。
            FileStyle.Links icon = FileStyle.links(FileStyle.ICON, online, 20, 4); // 以两倍密度时的像素间距生成图标规则。
            FileStyle.Links title = FileStyle.links(FileStyle.NAME, online, 20, 4); // 提取文件名槽位的生产规则。
            FileStyle.Links state = FileStyle.links(FileStyle.SIZE, online, 20, 4); // 提取大小或状态槽位的生产规则。
            assertEquals(0, icon.startToStart); // 图标只与父级起始侧对齐。
            assertEquals(-1, icon.endToEnd); // 不能残留原来的末端吸附。
            assertFalse(icon.wrap); // 不把原生图标的固定命中区改成自适应尺寸。
            assertEquals(FileStyle.ICON, title.startToEnd); // 标题起点依赖原图标末端。
            assertEquals(title.startToEnd, state.startToEnd); // 两行的参考边必须一致。
            assertEquals(20, title.gapStart); // 使用传入的密度换算结果，不写死像素。
            assertEquals(title.gapStart, state.gapStart); // 两行从同一个逻辑横坐标开始。
            assertEquals(0, title.endToEnd); // 长名受面板末边约束。
            assertEquals(0, state.endToEnd); // 状态改变后仍受相同的宽度限制。
            assertTrue(title.wrap && state.wrap); // 两行自然宽度均可根据动态值变化。
            assertEquals(0, title.topToTop); // 标题始终位于首行。
            assertEquals(FileStyle.NAME, state.topToBottom); // 副行按标题的实际下边定位。
            assertEquals(4, state.gapTop); // 双行使用紧凑间隙而非旧按钮的上边距。
        }
    }

    @Test // 进度轨道不能在图标改到起始侧后仍指向图标末边。
    public void nativeTrackFollowsContentBarrier() { // 保留普通卡的原生屏障并与文字列对齐。
        FileStyle.Links bar = FileStyle.links(FileStyle.PROGRESS, false, 30, 6); // 使用另一组密度间距，排除硬编码布局。
        assertEquals(0x7f090651, bar.topToBottom); // 明确断言 4l.xml 中的原生下边界资源。
        assertEquals(FileStyle.ICON, bar.startToEnd); // 轨道不遮挡图标位置。
        assertEquals(30, bar.gapStart); // 进度起点与文字列对齐。
        assertEquals(0, bar.endToEnd); // 末端延伸到内容区末边。
        assertEquals(18, bar.gapTop); // 保留原生轨道的独立高度间隔。
        assertFalse(bar.wrap); // 进度轨道不因自身可绘制内容宽度变短。
        assertEquals(-1, FileStyle.links(FileStyle.SIZE, false, 30, 6).bottomToTop); // 普通副行不允许依赖在线按钮。
    }

    @Test // 在线操作文案会变化，独立的底行不能侵入标题、状态或图标。
    public void onlineButtonHasItsOwnRow() { // 两个上方列必须共同给原按钮留位。
        FileStyle.Links button = FileStyle.links(FileStyle.ACTION, true, 10, 2); // 读取在线操作区布局，不伪造按钮内容。
        assertEquals(0, button.startToStart); // 下载操作与图标同侧。
        assertEquals(0, button.endToEnd); // 长按钮文案最多占据整个底行。
        assertEquals(0, button.bottomToBottom); // 操作区贴近面板底边。
        assertEquals(-1, button.topToBottom); // 不把按钮仅固定在图标下方而忽略文字高度。
        assertTrue(button.wrap); // 保持短按钮原生触摸宽度。
        assertEquals(FileStyle.SIZE, FileStyle.links(FileStyle.NAME, true, 10, 2).bottomToTop); // 标题和状态形成紧凑链。
        for (int id : new int[]{FileStyle.ICON, FileStyle.SIZE}) { // 检查图标和文字列各自的底边。
            FileStyle.Links slot = FileStyle.links(id, true, 10, 2); // 使用实际布局函数生成避让关系。
            assertEquals(FileStyle.ACTION, slot.bottomToTop); // 两列都不能进入按钮区域。
            assertEquals(6, slot.gapBottom); // 可见操作与内容之间保留操作间隙。
        }
    }

    @Test // 错版控件和预览不走文件槽位生成路径。
    public void unknownOrMismatchedSlotsAreRejected() { // 未知 ID 或错误模板均应退回原生。
        assertNull(FileStyle.links(FileStyle.ACTION, false, 10, 2)); // 普通卡不能按在线按钮改动。
        assertNull(FileStyle.links(FileStyle.PROGRESS, true, 10, 2)); // 在线卡不能创建并不存在的进度轨道。
        assertNull(FileStyle.links(0x7f0929d2, false, 10, 2)); // 图片预览根不可用作文件文字或操作区。
        assertNull(FileStyle.links(-1, true, 10, 2)); // 无资源编号的控件不猜测用途。
    }
}
