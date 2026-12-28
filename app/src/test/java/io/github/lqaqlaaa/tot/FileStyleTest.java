package io.github.lqaqlaaa.tot; // 仅检验文件字色筛选，不构造宿主或模拟文件操作。

import org.junit.Test; // 沿用项目已有的本地测试入口。
import static org.junit.Assert.assertFalse; // 验证保留语义颜色和占位色的分支。
import static org.junit.Assert.assertTrue; // 验证可跟随气泡底色的常规文字。

public class FileStyleTest { // 直接调用生产筛选函数，不依赖 Android 颜色计算。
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
}
