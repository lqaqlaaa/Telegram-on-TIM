package io.github.lqaqlaaa.tot; // 以纯 Java 约束确切的应用和独立设置入口。

final class ClientLaunchPolicy { // 仅给 Android 适配层提供选路判断，不读 Intent 或宿主对象。
    static final String PACKAGE = "com.tencent.tim"; // 支持本轮核对的 Android TIM 主进程。
    static final String CARRIER = "com.tencent.mobileqq.activity.QPublicFragmentActivity"; // 只核对已用于 TIM 设置的 Activity 声明。
    static final String ACTION = "io.github.lqaqlaaa.tot.action.OPEN_APPEARANCE"; // 与普通 TIM 设置、聊天和外链动作互不相同。
    static final String VIRTUAL = "io.github.lqaqlaaa.tot.ClientWindow"; // 仅保留旧虚拟目标的拒绝识别，不再把未声明类交给系统解析。
    static final String MARKER = "io.github.lqaqlaaa.tot.category.PRIVATE_APPEARANCE"; // 用无需解包 extras 的类别保留模块身份，动作丢失时仍先拒绝。

    private ClientLaunchPolicy() {} // 不持有静态会话、页面或账户对象。

    static boolean reserved(String loadedClass, String componentPackage, String componentClass, String action) { // 保留既有纯 Java 调用合同，旧调用没有独立类别标记。
        return reserved(loadedClass, componentPackage, componentClass, action, false); // 所有模块身份统一交给带标记的生产规则。
    }

    static boolean reserved(String loadedClass, String componentPackage, String componentClass, String action, boolean marked) { // 先按动作、类别或旧虚拟身份触发拒绝，后续验证不能撤销身份。
        return marked || VIRTUAL.equals(loadedClass) || ACTION.equals(action) // 类别和动作各自足以触发拒绝，彼此缺失不放回原生工厂。
                || (PACKAGE.equals(componentPackage) && VIRTUAL.equals(componentClass)); // 旧虚拟组件仍属于模块请求，但不能成为合法系统目标。
    }

    static boolean carrier(String packageName, String className, String processName, boolean enabled, boolean exported, boolean alias, boolean multiple) { // 只有清单已声明的同包私有标准窗口才可承载新 Activity。
        return PACKAGE.equals(packageName) && CARRIER.equals(className) && PACKAGE.equals(processName) // 明确核对应用、组件和实际执行进程。
                && enabled && !exported && !alias && multiple; // 禁止把对外、跨组件或会复用旧 Activity 的启动声明用作入口。
    }

    static boolean transition(String loadedClass, String componentPackage, String componentClass, String restrictedPackage, String action, boolean sameLoader, boolean hasOtherInput, boolean guardsReady, boolean approved, boolean onMain, boolean carrierUsable) { // 保留既有调用签名，approved 由适配层传入本次运行时环境核验结果。
        return guardsReady && approved && onMain && carrierUsable // 完整保护、当前环境、主线程和真实载体缺一不可，approved 不再代表发布常量。
                && appearance(loadedClass, componentPackage, componentClass, restrictedPackage, action, sameLoader, hasOtherInput); // 沿用精确身份及纯输入要求，不复制或放宽原有规则。
    }

    static boolean appearance(String loadedClass, String componentPackage, String componentClass, String restrictedPackage, String action, boolean sameLoader, boolean hasOtherInput) { // 只识别模块创建的显式无数据设置启动参数。
        return sameLoader && !hasOtherInput && ACTION.equals(action) // 预期类加载器、动作和纯配置入口必须同时成立。
                && CARRIER.equals(loadedClass) && CARRIER.equals(componentClass) // 实际创建类和 Intent 组件必须精确一致，不能是别名或近似类。
                && PACKAGE.equals(componentPackage) && PACKAGE.equals(restrictedPackage); // 显式组件和独立包限定都须指向 TIM。
    }
}
