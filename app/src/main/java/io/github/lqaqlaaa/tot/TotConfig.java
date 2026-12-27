package io.github.lqaqlaaa.tot; // 将设置页与宿主入口的纯数据约定放在同一包。

final class TotConfig { // 集中控制最小作用范围，避免对其他客户端或版本误用绘制接口。
    static final String MODULE = "io.github.lqaqlaaa.tot"; // 指向独立的 TOT 偏好所有者。
    static final String PREFS = "tot_appearance"; // 单独存放可共享的非敏感外观选项。
    static final String ENABLED = "classic_bubbles"; // 开关缺省值为关闭，防止首次加载改变界面。
    private static final String TIM = "com.tencent.tim"; // 只支持 TIM，不匹配手机 QQ。

    static boolean isTarget(String pkg, String process) { // 只在用户使用的主进程装配界面逻辑。
        return TIM.equals(pkg) && TIM.equals(process); // 忽略推送进程、其他包与空进程名。
    }

    static boolean supported(String name, long code) { // 对齐用户提供的安装包清单，而非仅凭文件名猜测。
        return "4.1.0".equals(name) && code == 4050L; // 两个版本字段必须同时匹配。
    }

    private TotConfig() {} // 该配置只含静态值与判断，不允许创建实例。
}
