package io.github.lqaqlaaa.tot; // 与生产草稿类同包，直接验证纯 Java 的公开包内契约。

import java.util.Arrays; // 构造数组切片及写后扰动，不接触文件或 Android 状态。
import org.junit.Test; // 由工程现有 JUnit4 任务发现八个独立用例。
import static org.junit.Assert.assertArrayEquals; // 比较恢复状态的实际字段顺序和数组隔离结果。
import static org.junit.Assert.assertEquals; // 逐项检查不可变外观快照中的七个字段。
import static org.junit.Assert.assertFalse; // 确认损坏状态被完整拒绝。
import static org.junit.Assert.assertNotNull; // 在读取恢复结果字段前明确断言快照存在。
import static org.junit.Assert.assertNotSame; // 确认每次捕获都交付独占数组。
import static org.junit.Assert.assertNull; // 检查缺少基线或最新快照时的返回边界。
import static org.junit.Assert.assertSame; // 要求非法输入原样交回最新对象，防止归一化伪恢复。
import static org.junit.Assert.assertTrue; // 确认合法草稿与不透明黑色均可恢复。

public class ClientAppearanceDraftTest { // 只验证草稿计算，不启动窗口、不读写配置或全局外观。
    @Test public void rotationRestoresEditsAndKeepsConcurrentUneditedFields() { // 模拟旋转时其他窗口已经保存未编辑字段。
        Appearance base = new Appearance(false, 1, 0, 0, 12, 0, 144); // 固定用户打开编辑页时的基线。
        Appearance edited = new Appearance(false, 1, 0xFF102030, 0, 24, 0, 72); // 草稿只编辑接收色和圆角，尺寸不属于可恢复字段。
        Appearance latest = new Appearance(true, 2, 0xFF314151, 0xFF516171, 4, 3, 240); // 其他窗口改了主题、发送色、时间、总开关和尺寸。
        int[] state = ClientAppearanceDraft.capture(base, edited); // 捕获旋转前的基线与草稿，不携带窗口对象。
        Appearance restored = ClientAppearanceDraft.restore(state, latest); // 新窗口使用最新快照恢复本页的真实编辑差异。
        assertSnapshot(new Appearance(true, 2, 0xFF102030, 0xFF516171, 24, 3, 240), restored); // 接收色和圆角取草稿，其余字段逐项保留最新值。
    }

    @Test public void rebuildAfterSaveAlreadyOnDiskHasNoFieldDifference() { // 覆盖保存请求已完成、旧窗口尚未收到回执时发生重建。
        Appearance base = new Appearance(false, 1, 0, 0, 12, 0, 144); // 保留保存开始前的页面基线。
        Appearance requested = new Appearance(false, 3, 0xFF102030, 0xFF405060, 24, 4, 144); // 固定提交时冻结的五项编辑选择。
        int[] pending = ClientAppearanceDraft.capture(base, requested); // 保存中的窗口状态仍引用旧基线。
        Appearance diskAfterSave = new Appearance(true, 3, 0xFF102030, 0xFF405060, 24, 4, 240); // 用已含请求值且保留并发总开关和尺寸的快照表示读盘结果。
        Appearance restored = ClientAppearanceDraft.restore(pending, diskAfterSave); // 重建后以这个最新快照恢复仍在途的草稿。
        assertSnapshot(diskAfterSave, restored); // 七项值应完全一致，恢复本身不制造待保存的字段差异。
        int[] rebased = ClientAppearanceDraft.capture(diskAfterSave, restored); // 按重建后的最新基线重新捕获编辑差异。
        assertArrayEquals("恢复后五项均与新基线相同", Arrays.copyOfRange(rebased, 0, 5), Arrays.copyOfRange(rebased, 5, 10)); // 仅验证无字段差异，Android 的重建和脏标志由主线另验。
    }

    @Test public void mergeOverridesOnlyEditedThemeOutgoingAndClock() { // 保存合并与恢复分别测试，覆盖另一组被编辑字段。
        Appearance base = new Appearance(true, 1, 0xFF111111, 0xFF222222, 12, 0, 72); // 固定主题、两侧颜色、圆角及时间的旧值。
        Appearance edited = new Appearance(true, 3, 0xFF111111, 0, 12, 4, 144); // 编辑主题、发送色和时间，接收色及圆角保持旧值。
        Appearance latest = new Appearance(false, 2, 0xFFABCDEF, 0xFF987654, 24, 2, 240); // 并发保存修改接收色、圆角、总开关和尺寸。
        Appearance merged = ClientAppearanceDraft.merge(base, edited, latest); // 直接调用正式保存使用的纯合并入口。
        assertSnapshot(new Appearance(false, 3, 0xFFABCDEF, 0, 24, 4, 240), merged); // 未编辑项和本页无权编辑的两项都必须取最新值。
    }

    @Test public void opaqueBlackAndThemeSentinelStayDistinctOnBothSides() { // 同时覆盖从主题色改黑色、从黑色恢复主题色的两个方向。
        Appearance base = new Appearance(false, 1, 0, 0xFF000000, 0, 4, 144); // 零是主题哨兵，负整数表示合法的不透明黑。
        Appearance edited = new Appearance(false, 1, 0xFF000000, 0, 0, 4, 144); // 两侧选择对调，避免只验证其中一个颜色槽。
        Appearance latest = new Appearance(true, 2, 0xFFFFFFFF, 0xFF445566, 24, 0, 0); // 最新配置另有主题、圆角、时间和原图尺寸选择。
        int[] state = ClientAppearanceDraft.capture(base, edited); // 捕获两侧原始 ARGB 和主题哨兵，不转换透明通道。
        assertTrue("不透明黑和主题哨兵均合法", ClientAppearanceDraft.valid(state)); // 保证校验不会把所有负色值误判为非法。
        assertSnapshot(new Appearance(true, 2, 0xFF000000, 0, 24, 0, 0), ClientAppearanceDraft.restore(state, latest)); // 黑色与主题色必须按原选择独立保留。
    }

    @Test public void rejectsInvalidFieldsInEitherHalfWithoutNormalizing() { // 在捕获后注入损坏值，绕开 Appearance 构造器原有的回退行为。
        Appearance base = Appearance.defaults(); // 以合法旧基线开始，每次只破坏一个字段。
        Appearance edited = new Appearance(false, 3, 0xFF112233, 0xFF445566, 24, 4, 144); // 其余草稿值均合法且确有编辑。
        Appearance latest = new Appearance(true, 2, 0xFF778899, 0xFFAABBCC, 8, 1, 72); // 用不同的最新值检测错误的默认值回填。
        int[] clean = ClientAppearanceDraft.capture(base, edited); // 保存所有损坏样本共用的合法模板。
        int[][] invalidFields = { // 只选边界两侧和两种无效透明度，不穷举合法值域。
                {0, -1}, // 负主题编号应拒绝，而非恢复成跟随主题。
                {0, 4}, // 超出四档的主题编号应拒绝。
                {1, 0x80112233}, // 接收色含半透明通道，应拒绝整份状态。
                {2, 0x00112233}, // 发送色的非零全透明 RGB 不是主题哨兵。
                {3, -1}, // 负圆角不能由构造器回退成默认圆角。
                {3, 25}, // 超出上界的圆角不能被裁切或回退。
                {4, -1}, // 负时间编号不能被恢复成默认格式。
                {4, 5} // 第六种时间编号不属于当前五档契约。
        };
        for (int offset : new int[] {0, 5}) { // 分别破坏基线半段和草稿半段，禁止只检查后五项。
            for (int[] invalid : invalidFields) { // 每个样本只含一个非法字段，便于定位接受错误。
                int[] state = clean.clone(); // 独立样本防止上个损坏值污染下个判断。
                state[offset + invalid[0]] = invalid[1]; // 将代表性非法输入写入指定半段字段。
                int[] unchanged = state.clone(); // 保留调用前的非法原值，检查拒绝过程不改输入。
                String location = "半段偏移 " + offset + "，字段 " + invalid[0]; // 失败信息只含固定索引，不依赖对象默认输出。
                assertFalse(location, ClientAppearanceDraft.valid(state)); // 校验必须拒绝该坏字段，无论它位于哪一半。
                assertSame(location, latest, ClientAppearanceDraft.restore(state, latest)); // 必须交回同一个最新对象，禁止构造归一化替代品。
                assertArrayEquals(location, unchanged, state); // 非法值保持原样，恢复函数不能悄悄修补调用方数组。
            }
        }
    }

    @Test public void nullAndWrongLengthStateReturnLatestByIdentity() { // 覆盖空引用、空数组及缺项和多项的状态。
        Appearance latest = new Appearance(true, 2, 0xFF123456, 0xFF654321, 8, 2, 240); // 保留能与默认值区分的最新配置。
        int[][] malformed = { // 这几种输入均不能代表两组完整的五字段快照。
                null, // 未保存旋转状态时应保留最新配置。
                new int[0], // 空数组不是合法的空草稿。
                new int[9], // 少一个字段不能使用隐式默认值补齐。
                new int[11] // 多一个字段不能被截断成当前版本。
        };
        for (int[] state : malformed) { // 对每种结构错误使用相同的完整拒绝要求。
            assertFalse("缺失或长度错误的状态不可恢复", ClientAppearanceDraft.valid(state)); // 校验不得接受缺项或扩展数组。
            assertSame("结构错误应原样保留最新对象", latest, ClientAppearanceDraft.restore(state, latest)); // 拒绝应保留对象身份及全部值。
        }
    }

    @Test public void missingSnapshotsDoNotInventDraftsOrLatest() { // 空基线、空草稿和空最新值分别遵守各自边界。
        Appearance value = new Appearance(true, 3, 0xFF010203, 0, 24, 4, 72); // 使用合法快照避免把缺参失败与字段失败混淆。
        assertNull("没有基线不能捕获差异", ClientAppearanceDraft.capture(null, value)); // 不把缺失基线推断为默认配置。
        assertNull("没有草稿不能捕获差异", ClientAppearanceDraft.capture(value, null)); // 不把取消编辑推断为清空设置。
        assertSame("合并缺失基线时保留最新对象", value, ClientAppearanceDraft.merge(null, value, value)); // 保存入口也应完整拒绝不明编辑来源。
        assertSame("合并缺失草稿时保留最新对象", value, ClientAppearanceDraft.merge(value, null, value)); // 保存入口不制造默认草稿。
        assertNull("合法草稿也不能替代缺失的最新配置", ClientAppearanceDraft.restore(ClientAppearanceDraft.capture(value, value), null)); // 总开关和尺寸无可信来源时不构造新对象。
        assertNull("坏状态与最新值都缺失时仍返回空", ClientAppearanceDraft.restore(null, null)); // 双空输入不能产生虚构快照。
        assertNull("合并缺失最新配置时返回空", ClientAppearanceDraft.merge(value, value, null)); // 正式保存合并遵守相同的缺失最新值约束。
    }

    @Test public void captureOwnsArrayAndRestoredSnapshotIgnoresLaterMutation() { // 同时验证捕获数组独占、字段顺序和恢复结果的值隔离。
        Appearance base = new Appearance(false, 1, 0xFF112233, 0, 8, 1, 72); // 用不对称字段检测基线顺序被交换。
        Appearance edited = new Appearance(true, 3, 0xFF000000, 0xFF445566, 24, 4, 240); // 草稿各字段不同于基线，总开关和尺寸不进入数组。
        int[] expected = {1, 0xFF112233, 0, 8, 1, 3, 0xFF000000, 0xFF445566, 24, 4}; // 精确锁定前五项基线、后五项草稿的十整数契约。
        int[] state = ClientAppearanceDraft.capture(base, edited); // 获取第一份可由窗口持有的数组。
        int[] independent = ClientAppearanceDraft.capture(base, edited); // 同一输入再次捕获，不能借用第一份可变数组。
        assertArrayEquals("捕获字段顺序必须准确", expected, state); // 验证数组长度、两半顺序及各字段原值。
        assertNotSame("每次捕获都应独占数组", state, independent); // 拦截静态缓存或复用数组带来的窗口串扰。
        Appearance latest = new Appearance(false, 2, 0, 0, 4, 2, 144); // 恢复结果的总开关和尺寸必须来自独立最新快照。
        Appearance restored = ClientAppearanceDraft.restore(state, latest); // 在输入仍合法时取得不可变恢复结果。
        Arrays.fill(state, -1); // 模拟调用方随后改写整份输入，恢复结果不得追随变化。
        assertArrayEquals("另一份捕获不受输入改写影响", expected, independent); // 证明两次捕获之间没有可变数组别名。
        assertArrayEquals("原始外观快照不受数组改写影响", expected, ClientAppearanceDraft.capture(base, edited)); // 确认改写输入不会倒灌到两份原始不可变快照。
        assertSnapshot(new Appearance(false, 3, 0xFF000000, 0xFF445566, 24, 4, 144), restored); // 改写后七个已恢复字段仍保持原先的正确值。
    }

    private static void assertSnapshot(Appearance expected, Appearance actual) { // 仅逐字段断言结果，不复制生产合并或校验规则。
        assertNotNull("应返回外观快照", actual); // 避免空结果被后续空指针异常掩盖。
        assertEquals("总开关", expected.enabled, actual.enabled); // 确认恢复不会回滚最新的总开关。
        assertEquals("主题", expected.theme, actual.theme); // 按用例明确给出的主题检查结果。
        assertEquals("接收色", expected.incoming, actual.incoming); // 精确区分主题哨兵和负数 ARGB。
        assertEquals("发送色", expected.outgoing, actual.outgoing); // 独立检查发送侧，不借接收侧结果推断。
        assertEquals("圆角", expected.radius, actual.radius); // 保留零值和二十四的合法边界。
        assertEquals("时间格式", expected.clock, actual.clock); // 检查时间选择不会被并发保存误覆盖。
        assertEquals("媒体尺寸", expected.size, actual.size); // 本页无权恢复的尺寸始终按用例要求保留。
    }
}
