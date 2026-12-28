package io.github.lqaqlaaa.tot; // 与生产规则同包，直接访问包级接口。

import org.junit.Test; // 交由工程现有的 JUnit4 任务发现和执行用例。
import static org.junit.Assert.assertEquals; // 锁定生产常量的合同原值。
import static org.junit.Assert.assertFalse; // 断言单项失配或缺失时拒绝放行。
import static org.junit.Assert.assertTrue; // 确认合法输入确实可以通过规则。

public final class ClientLaunchPolicyTest { // 只测试纯 Java 规则，不构造 Intent、Activity 或 TIM 对象。
    private static final String TIM = "com.tencent.tim"; // 独立保留合同包名，不从生产常量取预期。
    private static final String CARRIER = "com.tencent.mobileqq.activity.QPublicFragmentActivity"; // 锁定可承载设置的完整类名。
    private static final String ACTION = "io.github.lqaqlaaa.tot.action.OPEN_APPEARANCE"; // 锁定模块专用的设置动作。
    private static final String QQ = "com.tencent.mobileqq"; // 用相邻的宿主包名验证包限定不能放宽。
    private static final String OTHER_CLASS = CARRIER + "$Other"; // 用同前缀的类名验证类名必须完全相等。

    @Test // 将合同常量的回归与布尔规则的回归分开定位。
    public void constantsMatchContract() { // 按独立的期望值核对三项公开约定。
        assertEquals(TIM, ClientLaunchPolicy.PACKAGE); // 目标包和主进程约定必须是 TIM。
        assertEquals(CARRIER, ClientLaunchPolicy.CARRIER); // 承载类不得与其他设置组件混用。
        assertEquals(ACTION, ClientLaunchPolicy.ACTION); // 动作必须仍是模块约定的完整字符串。
    }

    @Test // 确认完全匹配的承载声明不会被规则全部拒绝。
    public void carrierAcceptsExactPrivateComponent() { // 模拟规则接收到值相同但不是同一对象的字符串。
        assertTrue(ClientLaunchPolicy.carrier( // 直接调用生产承载判断，不重新实现谓词。
                new String(TIM), new String(CARRIER), new String(TIM), // 包、类和进程按内容匹配，不能依赖引用相同。
                true, false, false, true)); // 组件必须启用、未导出、非别名，且符合多实例启动条件。
    }

    @Test // 分别验证承载声明的三个身份字段。
    public void carrierRejectsEachWrongIdentityField() { // 每次只替换一个字符串，其余输入保持合法。
        assertFalse(ClientLaunchPolicy.carrier(QQ, CARRIER, TIM, true, false, false, true)); // 包名错误时，即使进程正确也要拒绝。
        assertFalse(ClientLaunchPolicy.carrier(TIM, OTHER_CLASS, TIM, true, false, false, true)); // 类名只有前缀相同不能承载设置。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, TIM + ":push", true, false, false, true)); // 同包子进程不能代替 TIM 主进程。
    }

    @Test // 分别验证承载声明的四个布尔条件。
    public void carrierRejectsEachInvalidManifestFlag() { // 每次只翻转一个合法标志。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, TIM, false, false, false, true)); // 禁用组件不能承载设置。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, TIM, true, true, false, true)); // 导出组件不能充作私有入口。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, TIM, true, false, true, true)); // 即使名称完全匹配，别名也不能放行。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, TIM, true, false, false, false)); // 不符合多实例启动条件时拒绝。
    }

    @Test // 缺失承载声明字段不能成为放行理由，也不能抛出异常。
    public void carrierRejectsEachMissingIdentityField() { // 分别将包名、类名及进程名置空。
        assertFalse(ClientLaunchPolicy.carrier(null, CARRIER, TIM, true, false, false, true)); // 没有应用包名不能识别宿主。
        assertFalse(ClientLaunchPolicy.carrier(TIM, null, TIM, true, false, false, true)); // 没有组件类名不能识别窗口。
        assertFalse(ClientLaunchPolicy.carrier(TIM, CARRIER, null, true, false, false, true)); // 没有进程名不能确认主进程。
    }

    @Test // 确认合法的显式设置请求能通过生产规则。
    public void appearanceAcceptsExactModuleRequest() { // 用独立字符串实例覆盖按值匹配的正常路径。
        assertTrue(ClientLaunchPolicy.appearance( // 直接调用生产设置入口判断，只传字符串与布尔值。
                new String(CARRIER), new String(TIM), new String(CARRIER), // 加载类、组件包名和组件类分别按内容匹配。
                new String(TIM), new String(ACTION), true, false)); // 包限定和动作精确匹配，加载器一致且无额外输入。
    }

    @Test // 分别验证显式设置请求中的五个字符串条件。
    public void appearanceRejectsEachWrongIdentityField() { // 每个反例仅改变一个字符串，加载器和输入标志保持合法。
        assertFalse(ClientLaunchPolicy.appearance(OTHER_CLASS, TIM, CARRIER, TIM, ACTION, true, false)); // 实际加载的类错误时不能仅凭显式组件放行。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, QQ, CARRIER, TIM, ACTION, true, false)); // 组件包名错误时，正确的包限定不能补救。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, OTHER_CLASS, TIM, ACTION, true, false)); // 显式组件类错误时，正确的加载类不能补救。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, QQ, ACTION, true, false)); // 组件指向 TIM 也不能忽略冲突的包限定。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, TIM, ACTION + ".OTHER", true, false)); // 动作必须完全一致，不能按前缀识别。
    }

    @Test // 分别验证加载器和额外输入这两个独立条件。
    public void appearanceRejectsEachInvalidInputFlag() { // 请求的五个字符串完全相同，只改变待验标志。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, TIM, ACTION, false, false)); // 不同类加载器不得进入模块设置。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, TIM, ACTION, true, true)); // 带额外输入的请求不是纯设置入口。
    }

    @Test // 缺失请求标识必须返回拒绝，不能抛出异常或当作默认值。
    public void appearanceRejectsEachMissingIdentityField() { // 依次留空五个必填字符串，其他条件全部匹配。
        assertFalse(ClientLaunchPolicy.appearance(null, TIM, CARRIER, TIM, ACTION, true, false)); // 缺失加载类无法确认实际入口。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, null, CARRIER, TIM, ACTION, true, false)); // 缺失组件包名不是合法显式目标。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, null, TIM, ACTION, true, false)); // 缺失组件类名不是合法显式目标。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, null, ACTION, true, false)); // 显式组件正确也不能替代包限定。
        assertFalse(ClientLaunchPolicy.appearance(CARRIER, TIM, CARRIER, TIM, null, true, false)); // 缺失动作不能当作模块设置请求。
    }
}
