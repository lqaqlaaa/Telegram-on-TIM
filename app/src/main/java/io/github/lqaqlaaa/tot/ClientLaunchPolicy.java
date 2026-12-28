package io.github.lqaqlaaa.tot; // 以纯 Java 约束确切的应用和独立设置入口。

final class ClientLaunchPolicy { // 仅给 Android 适配层提供选路判断，不读 Intent 或宿主对象。
    static final String PACKAGE = "com.tencent.tim"; // 支持本轮核对的 Android TIM 主进程。
    static final String CARRIER = "com.tencent.mobileqq.activity.QPublicFragmentActivity"; // 只核对已用于 TIM 设置的 Activity 声明。
    static final String ACTION = "io.github.lqaqlaaa.tot.action.OPEN_APPEARANCE"; // 与普通 TIM 设置、聊天和外链动作互不相同。

    private ClientLaunchPolicy() {} // 不持有静态会话、页面或账户对象。

    static boolean carrier(String packageName, String className, String processName, boolean enabled, boolean exported, boolean alias, boolean multiple) { // 只有清单已声明的同包私有标准窗口才可承载新 Activity。
        return PACKAGE.equals(packageName) && CARRIER.equals(className) && PACKAGE.equals(processName) // 明确核对应用、组件和实际执行进程。
                && enabled && !exported && !alias && multiple; // 禁止把对外、跨组件或会复用旧 Activity 的启动声明用作入口。
    }

    static boolean appearance(String loadedClass, String componentPackage, String componentClass, String restrictedPackage, String action, boolean sameLoader, boolean hasOtherInput) { // 只识别模块创建的显式无数据设置启动参数。
        return sameLoader && !hasOtherInput && ACTION.equals(action) // 预期类加载器、动作和纯配置入口必须同时成立。
                && CARRIER.equals(loadedClass) && CARRIER.equals(componentClass) // 实际创建类和 Intent 组件必须精确一致，不能是别名或近似类。
                && PACKAGE.equals(componentPackage) && PACKAGE.equals(restrictedPackage); // 显式组件和独立包限定都须指向 TIM。
    }
}
