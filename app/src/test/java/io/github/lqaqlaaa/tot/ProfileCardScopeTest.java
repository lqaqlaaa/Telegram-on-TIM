package io.github.lqaqlaaa.tot; // 与生产规则同包，直接验证包内作用域合同。

import org.junit.Test; // 沿用工程已有的 JUnit 4 测试入口，不引入 Android 环境。
import static org.junit.Assert.assertEquals; // 锁定合同中的两个完整类名，避免生产常量漂移后测试仍误通过。
import static org.junit.Assert.assertFalse; // 核对每个越界输入及失效状态均被生产规则拒绝。
import static org.junit.Assert.assertTrue; // 核对合法页面及合法条目仍被生产规则接受。

public class ProfileCardScopeTest { // 所有断言直接调用生产实现，不复制判断规则或使用宿主替身。
    @Test // 精确锁定调用方依赖的页面与适配器常量。
    public void contractClassNamesAreExact() { // 独立使用合同原文，防止将错误常量当作正确预期。
        assertEquals("com.tencent.mobileqq.profilecard.activity.TimFriendProfileCardActivity", ProfileCardScope.ACTIVITY); // 页面类名必须与 TIM 好友资料卡合同逐字一致。
        assertEquals("com.tencent.mobileqq.profilecard.ProfileCardAdapter", ProfileCardScope.ADAPTER); // 适配器类名必须与资料卡合同逐字一致。
    }

    @Test // 正常页面满足全部必要条件时必须放行。
    public void activeExactPageIsAccepted() { // 直接覆盖生产页面入口的正常路径。
        assertTrue(ProfileCardScope.page(ProfileCardScope.ACTIVITY, true, false, false)); // 已启用、未结束、未销毁的精确目标页面具有资格。
    }

    @Test // 正常条目必须同时处于合法页面和合法适配器中。
    public void activeExactRowIsAccepted() { // 直接覆盖生产条目入口的正常路径。
        assertTrue(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, false, false)); // 目标资料卡内的精确适配器可进行定点美化。
    }

    @Test // 单独关闭开关应拒绝原本有效的页面。
    public void disabledPageIsRejected() { // 其余条件保持有效，以隔离开关条件。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY, false, false, false)); // 页面名称和生命周期正确也不能绕过关闭开关。
    }

    @Test // 条目入口不能绕过关闭开关。
    public void disabledRowIsRejected() { // 页面及适配器保持精确匹配。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, false, false, false)); // 仅开关关闭就必须拒绝条目美化。
    }

    @Test // 单独进入结束状态应使页面失效。
    public void finishingPageIsRejected() { // 保持开关开启且尚未销毁，隔离结束条件。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY, true, true, false)); // 已在结束中的页面不再具有资格。
    }

    @Test // 条目资格必须继承页面结束条件。
    public void finishingRowIsRejected() { // 精确适配器不能挽救正在结束的页面。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, true, false)); // 仅结束状态变化就拒绝条目美化。
    }

    @Test // 单独进入销毁状态应使页面失效。
    public void destroyedPageIsRejected() { // 保持开关开启且未标记结束，隔离销毁条件。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY, true, false, true)); // 不能依赖结束标记间接推断销毁状态。
    }

    @Test // 条目资格必须继承页面销毁条件。
    public void destroyedRowIsRejected() { // 精确适配器不能挽救已销毁的页面。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, false, true)); // 仅销毁状态变化就拒绝条目美化。
    }

    @Test // 页面类名为空时两个生产入口都应安全拒绝。
    public void nullActivityIsRejected() { // 其余条件有效，确认页面空值本身足以拒绝。
        assertFalse(ProfileCardScope.page(null, true, false, false)); // 空页面名不能被页面规则接受，也不应抛出空指针异常。
        assertFalse(ProfileCardScope.row(null, ProfileCardScope.ADAPTER, true, false, false)); // 合法适配器不能扩大空页面的作用域。
    }

    @Test // 适配器类名为空时应安全拒绝条目。
    public void nullAdapterIsRejected() { // 使用有效页面以实际检查适配器空值分支。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, null, true, false, false)); // 不允许缺少适配器身份的条目进入作用域。
    }

    @Test // 两个类名同时缺失也不能获得条目资格。
    public void bothNullNamesAreRejected() { // 验证调用方同时缺少两个身份输入的失败边界。
        assertFalse(ProfileCardScope.row(null, null, true, false, false)); // 双空值应安全返回拒绝。
    }

    @Test // 带内部子类后缀的页面不能当作精确目标。
    public void activitySubclassNameIsRejected() { // 模拟子类名称而不创建任何 Android 页面替身。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY + "$Child", true, false, false)); // 页面不能使用前缀匹配接受子类名称。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY + "$Child", ProfileCardScope.ADAPTER, true, false, false)); // 条目不能通过合法适配器放宽页面匹配。
    }

    @Test // 带内部子类后缀的适配器不能当作精确目标。
    public void adapterSubclassNameIsRejected() { // 单独改变适配器名称以检查精确匹配。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER + "$Child", true, false, false)); // 不接受适配器子类名称。
    }

    @Test // 普通文本后缀同样不能借用目标页面前缀。
    public void activityLookalikeSuffixIsRejected() { // 使用相似但不相等的完整类名。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY + "Extra", true, false, false)); // 拒绝目标类名后追加字符的仿真页面。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY + "Extra", ProfileCardScope.ADAPTER, true, false, false)); // 条目规则也必须拒绝该仿真页面。
    }

    @Test // 普通文本后缀同样不能借用目标适配器前缀。
    public void adapterLookalikeSuffixIsRejected() { // 保持页面完全有效，只改变适配器身份。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER + "Extra", true, false, false)); // 拒绝仅以目标适配器名称开头的其他类。
    }

    @Test // 其他包名前缀不能利用目标类名后缀混入。
    public void prefixedActivityNameIsRejected() { // 防止以包含或后缀匹配替代完整类名比较。
        assertFalse(ProfileCardScope.page("fake." + ProfileCardScope.ACTIVITY, true, false, false)); // 包名前多出一段也不再是合同页面。
        assertFalse(ProfileCardScope.row("fake." + ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, false, false)); // 合法适配器不能使伪装包名获得资格。
    }

    @Test // 其他包名前缀不能伪装成目标适配器。
    public void prefixedAdapterNameIsRejected() { // 页面身份保持正确，独立检查适配器包名。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, "fake." + ProfileCardScope.ADAPTER, true, false, false)); // 拒绝包含目标名称但完整包名不同的适配器。
    }

    @Test // QQ 的其他资料卡类名不能借用 TIM 资料卡规则。
    public void alternateQqProfileActivitiesAreRejected() { // 使用其他完整页面名称验证品牌及路径差异不能被忽略。
        assertFalse(ProfileCardScope.page("com.tencent.mobileqq.profilecard.activity.FriendProfileCardActivity", true, false, false)); // 缺少 Tim 名称限定的资料卡不在页面合同内。
        assertFalse(ProfileCardScope.row("com.tencent.mobileqq.activity.FriendProfileCardActivity", ProfileCardScope.ADAPTER, true, false, false)); // 其他路径的 QQ 资料卡也不能借用精确适配器放行。
    }

    @Test // 相似的 QQ 资料卡适配器不能获得条目资格。
    public void alternateQqAdapterIsRejected() { // 仅适配器名称偏离合同，以验证条目身份独立受限。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, "com.tencent.mobileqq.profilecard.QQProfileCardAdapter", true, false, false)); // 资料卡相关命名不等于合同允许的精确适配器。
    }

    @Test // 空字符串页面不是有效类名。
    public void emptyActivityNameIsRejected() { // 与空引用分开覆盖，避免错误默认值扩大范围。
        assertFalse(ProfileCardScope.page("", true, false, false)); // 页面空文本必须拒绝。
        assertFalse(ProfileCardScope.row("", ProfileCardScope.ADAPTER, true, false, false)); // 合法适配器不能补全空页面身份。
    }

    @Test // 空字符串适配器不是有效类名。
    public void emptyAdapterNameIsRejected() { // 页面保持有效，独立覆盖空适配器文本。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, "", true, false, false)); // 不能将空适配器视作默认允许。
    }

    @Test // 不应通过忽略大小写或自动去空格接受仿真名称。
    public void caseChangesAndWhitespaceAreRejected() { // 精确合同不进行名称归一化。
        assertFalse(ProfileCardScope.page("com.tencent.mobileqq.profilecard.activity.timFriendProfileCardActivity", true, false, false)); // 页面类名首字母大小写不同即拒绝。
        assertFalse(ProfileCardScope.page(ProfileCardScope.ACTIVITY + " ", true, false, false)); // 页面末尾空格也必须拒绝。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, "com.tencent.mobileqq.profilecard.profileCardAdapter", true, false, false)); // 适配器名称大小写不同即拒绝。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, " " + ProfileCardScope.ADAPTER, true, false, false)); // 适配器前导空格也必须拒绝。
    }

    @Test // 主页及聊天页面不得进入资料卡美化作用域。
    public void homeAndChatActivitiesAreRejected() { // 仅传入类名，不启动宿主或验证宿主导航。
        assertFalse(ProfileCardScope.page("com.tencent.mobileqq.activity.SplashActivity", true, false, false)); // 主页名称不能获得资料卡页面资格。
        assertFalse(ProfileCardScope.row("com.tencent.mobileqq.activity.SplashActivity", ProfileCardScope.ADAPTER, true, false, false)); // 主页即使搭配目标适配器名称也必须拒绝。
        assertFalse(ProfileCardScope.page("com.tencent.mobileqq.activity.ChatActivity", true, false, false)); // 聊天页面名称不能获得资料卡页面资格。
        assertFalse(ProfileCardScope.row("com.tencent.mobileqq.activity.ChatActivity", ProfileCardScope.ADAPTER, true, false, false)); // 聊天页面不能借用目标适配器进入作用域。
    }

    @Test // 先前放行不能使后续过期页面或关闭开关继续放行。
    public void previouslyAcceptedScopeIsRechecked() { // 连续直接调用真实规则，验证没有沿用上次允许结果。
        assertTrue(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, false, false)); // 有效输入应先被正常接受。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, true, false)); // 后续结束状态必须立即使同名页面的条目失效。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, true, false, true)); // 后续销毁状态必须独立使同名页面的条目失效。
        assertFalse(ProfileCardScope.row(ProfileCardScope.ACTIVITY, ProfileCardScope.ADAPTER, false, false, false)); // 后续关闭开关不得复用原先允许结果。
    }

    @Test // 精确匹配应比较字符串内容，而非对象引用身份。
    public void equalClassNameValuesAreAccepted() { // 构造独立字符串对象，不构造或替换任何生产规则。
        assertTrue(ProfileCardScope.page(new String(ProfileCardScope.ACTIVITY), true, false, false)); // 内容相等的独立页面名称仍满足合同。
        assertTrue(ProfileCardScope.row(new String(ProfileCardScope.ACTIVITY), new String(ProfileCardScope.ADAPTER), true, false, false)); // 页面及适配器内容都精确一致时条目应放行。
    }
}
