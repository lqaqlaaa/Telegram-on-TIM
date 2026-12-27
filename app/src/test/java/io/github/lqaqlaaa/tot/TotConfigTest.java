package io.github.lqaqlaaa.tot; // 和受测配置共享包级作用域，不需要 Android 设备。

import org.junit.Test; // 注册独立的作用域和版本回归用例。
import static org.junit.Assert.assertFalse; // 校验所有非目标都被拒绝。
import static org.junit.Assert.assertTrue; // 确认合法目标可达，避免全部跳过造成假通过。

public final class TotConfigTest { // 确认样式只能在指定包、进程和构建中启用。
    @Test // 先验证正常输入与相似名字的边界。
    public void onlyTimMainProcess() { // 逐个改变目标的包名或进程名。
        assertTrue(TotConfig.isTarget("com.tencent.tim", "com.tencent.tim")); // 官方主进程通过。
        assertFalse(TotConfig.isTarget("com.tencent.tim", "com.tencent.tim:push")); // 同包推送服务不改。
        assertFalse(TotConfig.isTarget("com.tencent.mobileqq", "com.tencent.tim")); // 仅进程名相同不够。
        assertFalse(TotConfig.isTarget(null, "com.tencent.tim")); // 包名缺失时无条件放行宿主。
        assertFalse(TotConfig.isTarget("com.tencent.tim", null)); // 未知进程也不能触发显示逻辑。
    }

    @Test // 确保不能只靠公开版本名判断是否启用。
    public void exactBuildOnly() { // 检查目标包及同名不同构建。
        assertTrue(TotConfig.supported("4.1.0", 4050L)); // 实际 APK 对应的版本通过。
        assertFalse(TotConfig.supported("4.1.0", 4051L)); // 新构建须先重新核对绘制接口。
        assertFalse(TotConfig.supported("4.0.95", 4050L)); // 不因内部编号相同而误认版本。
        assertFalse(TotConfig.supported(null, 4050L)); // 缺少版本名时保持原样。
        assertFalse(TotConfig.supported("4.1.0", (1L << 32) + 4050L)); // 防止长版本号被截断误判。
    }
}
