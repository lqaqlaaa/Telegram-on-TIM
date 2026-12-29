package io.github.lqaqlaaa.tot; // 与宿主资料卡适配层同包，提供可直接调用的纯 Java 作用域规则。

final class ProfileCardScope { // 仅限制资料卡定点美化资格，不创建或替换宿主页面及导航。
    static final String ACTIVITY = "com.tencent.mobileqq.profilecard.activity.TimFriendProfileCardActivity"; // 仅允许精确的 TIM 好友资料卡页面类名。
    static final String ADAPTER = "com.tencent.mobileqq.profilecard.ProfileCardAdapter"; // 仅允许精确的资料卡列表适配器类名。

    private ProfileCardScope() {} // 禁止实例化，避免误将无状态判断器当作页面状态持有者。

    static boolean page(String activityName, boolean enabled, boolean finishing, boolean destroyed) { // 根据本次传入的开关、生命周期与实际页面类名重新判断资格。
        return enabled && !finishing && !destroyed && ACTIVITY.equals(activityName); // 开关开启且页面未结束、未销毁并精确匹配才放行；常量接收 equals 可安全拒绝空值。
    }

    static boolean row(String activityName, String adapterName, boolean enabled, boolean finishing, boolean destroyed) { // 将条目美化限制在当前有效的目标资料卡及其唯一适配器内。
        return page(activityName, enabled, finishing, destroyed) && ADAPTER.equals(adapterName); // 复用生产页面规则并精确核对适配器，拒绝空值、子类后缀及其他页面借用适配器。
    }
}
