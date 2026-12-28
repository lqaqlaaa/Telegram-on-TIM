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

    @Test // 专用动作即使仍指向旧真实载体，也必须进入模块拒绝保护。
    public void reservedRecognizesModuleActionOnLegacyCarrier() { // 不依赖虚拟组件或成功取得的创建类名来识别旧模块请求。
        assertTrue(ClientLaunchPolicy.reserved(new String(CARRIER), TIM, CARRIER, new String(ACTION))); // 按动作内容识别旧载体请求，不能要求字符串引用相同。
        assertTrue(ClientLaunchPolicy.reserved(null, TIM, CARRIER, ACTION)); // 创建类名缺失时，专用动作仍足以触发拒绝保护。
    }

    @Test // 显式虚拟组件在动作丢失后仍不能落回宿主工厂。
    public void reservedRecognizesVirtualComponentWithoutAction() { // 从独立字面量固定模块虚拟类名，不借生产常量生成预期。
        String virtual = new String("io.github.lqaqlaaa.tot.ClientWindow"); // 构造值相同但引用独立的组件类名，覆盖按内容匹配。
        assertTrue(ClientLaunchPolicy.reserved(null, new String(TIM), virtual, null)); // 没有动作和创建类名时，同包虚拟组件仍属于模块请求。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, TIM, virtual, null)); // 创建类名失配不能掩盖已经确认的虚拟组件标记。
    }

    @Test // 虚拟创建类在 Intent 整体缺失时也必须被拒绝保护识别。
    public void reservedRecognizesVirtualLoadedClassWithoutIntent() { // 以组件包、组件类和动作全部缺失表示没有 Intent 的调用边界。
        assertTrue(ClientLaunchPolicy.reserved(new String("io.github.lqaqlaaa.tot.ClientWindow"), null, null, null)); // 只凭已确认的虚拟创建类触发保护，不要求补出导航参数。
    }

    @Test // 模块拒绝保护不能误拦普通 TIM 设置、启动和聊天。
    public void reservedAllowsOrdinaryTimRequests() { // 直接列出宿主正常请求，不复刻生产方法的布尔表达式。
        assertFalse(ClientLaunchPolicy.reserved(CARRIER, TIM, CARRIER, null)); // 原生设置载体没有模块标记时继续普通 TIM 流程。
        assertFalse(ClientLaunchPolicy.reserved("com.tencent.mobileqq.activity.SplashActivity", TIM, "com.tencent.mobileqq.activity.SplashActivity", "android.intent.action.MAIN")); // 普通桌面启动不属于模块专用请求。
        assertFalse(ClientLaunchPolicy.reserved("com.tencent.mobileqq.activity.ChatActivity", TIM, "com.tencent.mobileqq.activity.ChatActivity", "com.tencent.mobileqq.action.CHAT")); // 普通聊天动作不触发模块拒绝保护。
        assertFalse(ClientLaunchPolicy.reserved(null, null, null, null)); // 所有标记均缺失时不凭空认定模块请求。
    }

    @Test // 同名虚拟类位于其他包时不能单独充当本模块的组件标记。
    public void reservedDoesNotMarkForeignPackageByComponentClassName() { // 固定无动作、无创建类标记，只检查显式组件的包限定。
        String virtual = "io.github.lqaqlaaa.tot.ClientWindow"; // 用独立预期类名检出生产规则漏掉包名约束的回归。
        assertFalse(ClientLaunchPolicy.reserved(null, QQ, virtual, null)); // 异包同类名不能命中同包虚拟组件标记。
        assertFalse(ClientLaunchPolicy.reserved(null, null, virtual, null)); // 缺失组件包名也不能默认属于 TIM。
    }

    @Test // 只有原设置请求完全匹配且四项执行门禁全部成立时才允许转换。
    public void transitionAcceptsExactRequestWithEveryGuardReady() { // 使用值相同但引用独立的输入，直接检验生产新入口。
        assertTrue(ClientLaunchPolicy.transition(new String(CARRIER), new String(TIM), new String(CARRIER), new String(TIM), new String(ACTION), true, false, true, true, true, true)); // 加载器相同、无额外输入且保护、审批、主线程和载体均可用。
    }

    @Test // 四项执行门禁全部开放也不能放宽原设置请求的五个身份条件。
    public void transitionRejectsEachWrongIdentityField() { // 每个反例只替换一个身份字段，其余参数固定为合法值。
        assertFalse(ClientLaunchPolicy.transition(OTHER_CLASS, TIM, CARRIER, TIM, ACTION, true, false, true, true, true, true)); // 实际加载类只有前缀相同也必须拒绝转换。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, QQ, CARRIER, TIM, ACTION, true, false, true, true, true, true)); // 组件包名错误时不能由正确的包限定补救。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, OTHER_CLASS, TIM, ACTION, true, false, true, true, true, true)); // 组件类名失配时不能由正确的加载类补救。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, QQ, ACTION, true, false, true, true, true, true)); // 显式组件正确也不能忽略冲突的包限定。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION + ".OTHER", true, false, true, true, true, true)); // 动作只有前缀相同不能视为模块设置请求。
    }

    @Test // 四项执行门禁不能为缺失的身份字段补出默认值。
    public void transitionRejectsEachMissingIdentityField() { // 分别置空五个必填字段，直接调用生产接口检查拒绝且不抛异常。
        assertFalse(ClientLaunchPolicy.transition(null, TIM, CARRIER, TIM, ACTION, true, false, true, true, true, true)); // 缺少实际加载类时拒绝转换。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, null, CARRIER, TIM, ACTION, true, false, true, true, true, true)); // 缺少组件包名时不能默认指向 TIM。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, null, TIM, ACTION, true, false, true, true, true, true)); // 缺少组件类名时不能沿用加载类代替。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, null, ACTION, true, false, true, true, true, true)); // 缺少包限定时不能只凭组件放行。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, null, true, false, true, true, true, true)); // 缺少专用动作时不能转入模块窗口。
    }

    @Test // 完整身份和全部执行门禁不能掩盖加载器或额外输入失配。
    public void transitionRejectsEachInvalidInputFlag() { // 每次只改变一个原设置入口标志，不在测试中拼装生产谓词。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, false, false, true, true, true, true)); // 加载器不同必须拒绝，不能以载体可用代替一致性。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, true, true, true, true, true, true)); // 任何额外输入都使纯设置请求不再符合合同。
    }

    @Test // 四个新增门禁各自独立生效，任意一项关闭都必须阻止转换。
    public void transitionRejectsEachUnavailableExecutionGuard() { // 每个反例只关闭一个门禁，其余请求与执行条件全部合法。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, true, false, false, true, true, true)); // 两层保护未就绪时拒绝转换。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, true, false, true, false, true, true)); // 未获发布审批时，即使保护已就绪仍拒绝转换。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, true, false, true, true, false, true)); // 非主线程时拒绝转换，不能由审批替代线程条件。
        assertFalse(ClientLaunchPolicy.transition(CARRIER, TIM, CARRIER, TIM, ACTION, true, false, true, true, true, false)); // 载体不可用时拒绝转换，不能忽略最后一个门禁。
    }

    @Test // 标记类别是动作丢失后的独立身份合同，名称不能随内部重构改变。
    public void markerMatchesIndependentCategoryContract() { // 用独立字面量固定生产标记，不从其他生产常量拼出预期。
        assertEquals("io.github.lqaqlaaa.tot.category.PRIVATE_APPEARANCE", ClientLaunchPolicy.MARKER); // 精确锁定实际 Intent 类别名称，防止生产者和识别者同步改错后测试失效。
    }

    @Test // 真实载体上的动作丢失或被改写后，独立类别仍必须保留模块拒绝身份。
    public void reservedMarkerSurvivesMissingOrWrongAction() { // 不使用虚拟类名或正确模块动作，保证结果只能来自类别标记。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, TIM, CARRIER, null, true)); // 动作缺失时不能把带标记的设置请求放回原生载体。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, TIM, CARRIER, "android.intent.action.MAIN", true)); // 动作被改成普通启动动作也必须继续触发模块拒绝保护。
    }

    @Test // 组件未准备好或身份失配不能撤销已经存在的模块类别标记。
    public void reservedMarkerSurvivesEachMissingOrWrongComponentField() { // 固定动作缺失，分别改变组件字段而不借助其他模块身份。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, null, null, null, true)); // 组件整体缺失时仍须识别标记，不能进入隐式原生启动。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, null, CARRIER, null, true)); // 单独缺失组件包名时仍维持模块拒绝身份。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, TIM, null, null, true)); // 单独缺失组件类名时仍维持模块拒绝身份。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, QQ, CARRIER, null, true)); // 错误组件包名只会使后续验证失败，不能把带标记请求当成普通外包请求。
        assertTrue(ClientLaunchPolicy.reserved(CARRIER, TIM, OTHER_CLASS, null, true)); // 错误组件类名不能绕开类别触发的拒绝保护。
    }

    @Test // 除独立类别外所有身份均缺失时，仍不能把模块请求交回原生创建。
    public void reservedMarkerAloneIdentifiesModuleRequest() { // 明确检验只有 marked 的边界，不依赖加载类、组件或动作。
        assertTrue(ClientLaunchPolicy.reserved(null, null, null, null, true)); // 标记本身足以归入拒绝保护，但不表示允许转换或启动。
    }

    @Test // 没有独立类别或其他模块身份时，五参接口不能误拦普通导航。
    public void reservedWithoutMarkerLeavesOrdinaryAndForeignRequestsUnmarked() { // 直接列举普通请求并调用生产五参接口，不复刻身份判断表达式。
        assertFalse(ClientLaunchPolicy.reserved(CARRIER, TIM, CARRIER, null, false)); // 无动作和类别的 TIM 真实载体保持普通宿主身份。
        assertFalse(ClientLaunchPolicy.reserved(CARRIER, TIM, CARRIER, "android.intent.action.MAIN", false)); // 普通启动动作不能单独被认作模块请求。
        assertFalse(ClientLaunchPolicy.reserved(CARRIER, QQ, CARRIER, null, false)); // 外包真实载体在没有模块身份时不应被误标。
        assertFalse(ClientLaunchPolicy.reserved(null, QQ, "io.github.lqaqlaaa.tot.ClientWindow", null, false)); // 外包组件即使类名与旧虚拟目标相同也不构成模块标记。
        assertFalse(ClientLaunchPolicy.reserved(null, null, null, null, false)); // 所有身份与类别都缺失时不凭空生成模块请求。
    }
}
