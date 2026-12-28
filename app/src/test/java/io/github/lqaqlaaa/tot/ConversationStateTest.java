package io.github.lqaqlaaa.tot; // 与真实会话模型同包，直接检查包内模型，不连接宿主业务。

import java.util.ArrayList; // 构造可变输入，验证生产构造器是否真正隔离调用方集合。
import java.util.List; // 构造明确的合成数据集合并读取生产访问器。
import org.junit.Test; // 复用项目已有 JUnit4，不增加依赖或测试运行器。
import static org.junit.Assert.assertEquals; // 精确比较原始字段、列表顺序及长整型边界。
import static org.junit.Assert.assertFalse; // 检查未置顶及明确禁用导航的模型值。
import static org.junit.Assert.assertSame; // 确认防御复制保留不可变元素身份，不丢行或重建字段。
import static org.junit.Assert.assertThrows; // 必须实际抛出只读集合异常，不能以未修改成功代替断言。
import static org.junit.Assert.assertTrue; // 检查真实生产访问器返回的置顶及免打扰状态。

public class ConversationStateTest { // 仅测试真实生产模型；下列字段均为合成输入，不代表账号、数据桥或集成验证。
    @Test // 状态必须与构造时传入的可变行容器隔离。
    public void stateCopiesRowsAndPreservesOrder() { // 修改及清空调用方容器后，生产状态仍应保存原顺序和行身份。
        ConversationState.Row first = row(1L); // 直接创建第一条真实生产行作为合成输入。
        ConversationState.Row second = row(2L); // 以不同原始时间区分第二条行。
        ArrayList<ConversationState.Row> input = new ArrayList<>(List.of(first, second)); // 使用可变容器暴露共享引用错误。
        ConversationState state = new ConversationState(ConversationState.Phase.READY, input, "就绪", 7L); // 调用真实状态构造器建立快照。
        input.set(0, row(3L)); // 调用方替换元素不应更改已发布快照。
        input.add(row(4L)); // 调用方追加元素不应增加已发布行数。
        input.clear(); // 调用方清空也不应清除生产快照。
        assertEquals(List.of(first, second), state.rows()); // 精确固定原始数量、内容和顺序。
        assertSame(first, state.rows().get(0)); // 防御复制的是容器，不应替换首行不可变模型。
        assertSame(second, state.rows().get(1)); // 第二行也必须保留身份和原有位置。
    }

    @Test // 生产状态暴露的行集合必须拒绝调用方写入。
    public void stateRowsRejectMutation() { // 分别检查追加、替换、删除和清空，不能只测空集合的无操作。
        ConversationState.Row first = row(1L); // 创建保证集合非空的生产行。
        ConversationState state = new ConversationState(ConversationState.Phase.READY, List.of(first), "就绪", 1L); // 获得真实生产只读快照。
        assertThrows(UnsupportedOperationException.class, () -> state.rows().add(row(2L))); // 追加必须抛出只读异常。
        assertThrows(UnsupportedOperationException.class, () -> state.rows().set(0, row(2L))); // 已有索引的替换也必须被禁止。
        assertThrows(UnsupportedOperationException.class, () -> state.rows().remove(0)); // 删除实际存在的行必须被禁止。
        assertThrows(UnsupportedOperationException.class, () -> state.rows().clear()); // 非空集合清空不能悄悄生效。
        assertEquals(List.of(first), state.rows()); // 所有失败操作后，生产内容仍应完全一致。
    }

    @Test // 会话行必须隔离调用方传入的摘要容器，并保留未知摘要字段。
    public void rowCopiesAbstractPartsWithoutChangingElements() { // 使用非内置摘要类型证明构造器没有过滤或重写元素。
        ConversationState.AbstractPart part = new ConversationState.AbstractPart(-701, "合成摘要", "合成自定义内容"); // 直接构造真实摘要模型，不模拟数据源。
        ArrayList<ConversationState.AbstractPart> input = new ArrayList<>(List.of(part)); // 保留可变输入以检查别名泄漏。
        ConversationState.Row value = new ConversationState.Row(1L, "parts", 1, "u_fixture", "标题", "预览", input, 1L, 0L, (byte) 0, false, 0, true, ""); // 调用真实行构造器复制摘要。
        input.set(0, new ConversationState.AbstractPart(9, "替换", "替换")); // 替换原容器元素不能影响已构造的行。
        input.clear(); // 清空原容器不能使已保存摘要消失。
        assertEquals(List.of(part), value.abstractParts()); // 摘要数量及原内容必须保留。
        assertSame(part, value.abstractParts().get(0)); // 不可变摘要元素本身应原样保留。
        assertEquals(-701, value.abstractParts().get(0).elementType()); // 未知甚至负数的原始类型也不得被悄悄规范化。
        assertEquals("合成摘要", value.abstractParts().get(0).content()); // 普通内容不能被预览或自定义内容覆盖。
        assertEquals("合成自定义内容", value.abstractParts().get(0).customContent()); // 自定义文本字段独立保留。
    }

    @Test // 行暴露的摘要集合也必须只读，而不只是复制输入。
    public void rowAbstractPartsRejectMutation() { // 对非空摘要执行四种真实写操作并检查异常。
        ConversationState.AbstractPart part = new ConversationState.AbstractPart(9001, "摘要", "自定义"); // 使用明确的合成未知类型摘要。
        ConversationState.Row value = new ConversationState.Row(1L, "readonly", 1, "u_fixture", "标题", "预览", List.of(part), 1L, 0L, (byte) 0, false, 0, true, ""); // 取得真实生产行的摘要访问器。
        assertThrows(UnsupportedOperationException.class, () -> value.abstractParts().add(part)); // 不能追加新摘要。
        assertThrows(UnsupportedOperationException.class, () -> value.abstractParts().set(0, part)); // 即使替换为同一元素，也不能接受集合写操作。
        assertThrows(UnsupportedOperationException.class, () -> value.abstractParts().remove(0)); // 不能删除已保存摘要。
        assertThrows(UnsupportedOperationException.class, () -> value.abstractParts().clear()); // 非空摘要集合不能被清空。
        assertEquals(List.of(part), value.abstractParts()); // 失败写入不能改变原摘要集合。
    }

    @Test // 阶段是显式合同，不能仅凭行数把错误或账号失效折叠为空成功。
    public void statePreservesEveryExplicitPhaseAndMetadata() { // 相同行输入用于隔离阶段保存行为，不在测试端推导生产阶段。
        ConversationState.Phase[] phases = {ConversationState.Phase.LOADING, ConversationState.Phase.READY, ConversationState.Phase.EMPTY, ConversationState.Phase.ERROR, ConversationState.Phase.ACCOUNT_INVALID}; // 独立列出本轮约定的全部阶段。
        for (ConversationState.Phase phase : phases) { // 每个阶段分别通过真实构造器和访问器核对。
            ConversationState state = new ConversationState(phase, List.of(), "合成状态说明", Long.MAX_VALUE); // 模型须保存调用方明确指定的阶段及长整型发布编号。
            assertSame(phase, state.phase()); // 空集合不能将不同阶段改写为 EMPTY。
            assertEquals("合成状态说明", state.status()); // 状态说明不能被阶段默认文案替换。
            assertEquals(Long.MAX_VALUE, state.revision()); // 发布编号不能被截成 int 或重新分配。
            assertTrue(state.rows().isEmpty()); // 模型不能为了匹配阶段擅自生成合成行。
        }
    }

    @Test // 普通读取错误可以保留核实行，账号失效的空状态仍不是空成功。
    public void errorCanKeepRowsWithoutBecomingReadyOrEmpty() { // 只验证真实模型的阶段与内容保存，不冒充数据源清理集成测试。
        ConversationState.Row known = row(9L); // 合成一条调用方已提供的行。
        ConversationState error = new ConversationState(ConversationState.Phase.ERROR, List.of(known), "读取失败", 2L); // 明确构造保留旧行的失败态。
        ConversationState invalid = new ConversationState(ConversationState.Phase.ACCOUNT_INVALID, List.of(), "账号失效", 3L); // 明确构造无旧行的账号失效态。
        ConversationState empty = new ConversationState(ConversationState.Phase.EMPTY, List.of(), "暂无会话", 4L); // 单独构造真正的空成功态作对照。
        assertSame(ConversationState.Phase.ERROR, error.phase()); // 有行不代表 READY。
        assertSame(known, error.rows().get(0)); // 失败阶段仍保留调用方明确提供的行。
        assertSame(ConversationState.Phase.ACCOUNT_INVALID, invalid.phase()); // 无行不代表 EMPTY。
        assertTrue(invalid.rows().isEmpty()); // 失效状态保留传入的真实空集合。
        assertSame(ConversationState.Phase.EMPTY, empty.phase()); // 真正空成功继续具有独立阶段。
    }

    @Test // 生产状态不能筛掉普通私聊和群聊之外的会话类型。
    public void unknownConversationTypesRemainInOriginalOrder() { // 用多个不同非普通类型及整数边界直接检查数量、顺序与字段。
        int[] types = {0, -1, 3, 99, Integer.MIN_VALUE, Integer.MAX_VALUE}; // 明确列出不应被模型过滤的合成类型值。
        ArrayList<ConversationState.Row> input = new ArrayList<>(); // 保存全部不同类型的真实行实例。
        for (int index = 0; index < types.length; index++) input.add(new ConversationState.Row(index + 1L, "type-" + index, types[index], "raw-peer", "未知类型", "摘要", List.of(), 1L, 0L, (byte) 0, false, 0, false, "尚未接通")); // 只提供明确禁用导航的合成行，不假装这些类型已接通业务。
        ConversationState state = new ConversationState(ConversationState.Phase.READY, input, "列表回执", 1L); // 直接交给真实状态容器，不经过任何替身过滤器。
        assertEquals(types.length, state.rows().size()); // 每个输入类型都必须保留，不能只留下类型一和二。
        for (int index = 0; index < types.length; index++) { // 按原位置逐条检查，而不是只比较数量。
            assertSame(input.get(index), state.rows().get(index)); // 保留每个真实行实例及原始顺序。
            assertEquals(types[index], state.rows().get(index).chatType()); // 不把未知类型强制映射为普通聊天。
            assertFalse(state.rows().get(index).navigable()); // 模型不得自行升级调用方明确禁用的导航许可。
            assertEquals("尚未接通", state.rows().get(index).unavailableReason()); // 不支持原因应保持原文。
        }
    }

    @Test // 已核实的秒值必须精确乘一千，不按数值大小猜测它已经是毫秒。
    public void messageTimeMillisUsesSecondsWithoutMagnitudeGuessing() { // 期望值使用独立字面量，不复制生产换算表达式。
        ConversationState.Row value = row(1_700_000_123L); // 使用合成秒值检查正常日期范围。
        assertEquals(1_700_000_123_000L, value.messageTimeMillis()); // 正常秒值应产生准确毫秒值。
        assertEquals(1_700_000_123L, value.messageTime()); // 新访问器不能改写已有原始字段。
        assertEquals(1000L, row(1L).messageTimeMillis()); // 最小正秒也必须换算，不被日期数量级启发式隐藏。
        assertEquals(1_700_000_123_000_000L, row(1_700_000_123_000L).messageTimeMillis()); // 看似毫秒量级的合法秒值仍按已核实单位处理。
    }

    @Test // 缺省或负时间必须返回零隐藏，不能产生负日期或溢出伪时间。
    public void nonPositiveMessageTimesAreHiddenWithoutChangingRawValue() { // 同时覆盖零、一般负数和最小 long。
        long[] times = {0L, -1L, Long.MIN_VALUE}; // 明确给出三个不同的无效边界输入。
        for (long time : times) { // 每个输入独立调用真实生产访问器。
            ConversationState.Row value = row(time); // 生产行仍应保留收到的原始时间。
            assertEquals(0L, value.messageTimeMillis()); // UI 隐藏入口统一返回零。
            assertEquals(time, value.messageTime()); // 无效值不会被构造器或新访问器偷偷改写。
        }
    }

    @Test // 最大安全秒值应包含在允许范围内，不能因边界比较错误而丢失。
    public void largestSafeSecondAndItsPredecessorConvertExactly() { // 使用独立十进制边界常量，避免测试重复生产除法条件。
        assertEquals(9_223_372_036_854_775_000L, row(9_223_372_036_854_775L).messageTimeMillis()); // 最大安全秒乘一千仍可用 long 表示，必须成功。
        assertEquals(9_223_372_036_854_774_000L, row(9_223_372_036_854_774L).messageTimeMillis()); // 安全边界前一秒也必须精确换算。
    }

    @Test // 刚超安全边界和最大 long 都应隐藏，不能让乘法绕回负数。
    public void overflowingPositiveSecondsAreHidden() { // 与安全边界用例分别固定允许和拒绝的两侧。
        long[] times = {9_223_372_036_854_776L, Long.MAX_VALUE}; // 第一项恰好比最大安全秒多一，第二项覆盖极大正数。
        for (long time : times) { // 不通过测试端重算阈值决定预期。
            ConversationState.Row value = row(time); // 直接把边界值交给真实生产模型。
            assertEquals(0L, value.messageTimeMillis()); // 两个正溢出输入都必须返回零。
            assertEquals(time, value.messageTime()); // 隐藏策略只影响毫秒访问器，不改变原始秒字段。
        }
    }

    @Test // 未读字段使用 long，不得被中间 int 转换截断。
    public void unreadCountsKeepValuesAboveIntegerRange() { // 覆盖 int 最大值后一项和 long 最大值。
        long[] counts = {2_147_483_648L, Long.MAX_VALUE}; // 选用足以暴露窄化错误的独立合成计数。
        for (long count : counts) { // 每个大计数独立构造真实行。
            ConversationState.Row value = new ConversationState.Row(1L, "unread", 1, "u_fixture", "标题", "摘要", List.of(), 1L, count, (byte) 0, false, 0, true, ""); // 未读值直接传给生产字段，不经测试端转换。
            assertEquals(count, value.unreadCount()); // 精确保留全部六十四位值。
        }
    }

    @Test // 派生置顶状态不能破坏原始标记或其他业务字段。
    public void pinnedAndAllRawFieldsRemainIntact() { // 一次完整核对非默认字段，再验证多种非零 byte 置顶标记。
        ConversationState.AbstractPart part = new ConversationState.AbstractPart(7001, "原内容", "原自定义"); // 摘要字段同样使用真实生产记录。
        ConversationState.Row value = new ConversationState.Row(9_876_543_210L, "raw-id", 203, "raw-peer", "原标题", "原预览", List.of(part), -71L, 9_876_543_211L, (byte) -3, true, 17, false, "原禁止原因"); // 使用互不混淆的合成字段检测重排、规范化与窄化。
        assertEquals(9_876_543_210L, value.contactId()); // 保留长整型会话标识。
        assertEquals("raw-id", value.id()); // 保留原始业务字符串标识。
        assertEquals(203, value.chatType()); // 不重写原始未知类型。
        assertEquals("raw-peer", value.peerUid()); // 不裁切或替换原始对端字段。
        assertEquals("原标题", value.title()); // 显示标题原样保留。
        assertEquals("原预览", value.preview()); // 预览不覆盖标题或摘要片段。
        assertEquals(List.of(part), value.abstractParts()); // 摘要集合不因未知类型丢失。
        assertEquals(-71L, value.messageTime()); // 原始负时间也应原样保留，隐藏由毫秒访问器负责。
        assertEquals(9_876_543_211L, value.unreadCount()); // 未读计数不与会话标识混淆。
        assertEquals((byte) -3, value.topFlag()); // 派生布尔值不把原始 byte 规范化为一。
        assertTrue(value.muted()); // 免打扰字段独立保留。
        assertEquals(17, value.hiddenFlag()); // 可见性字段不被改写为布尔值。
        assertFalse(value.navigable()); // 不因其他非默认字段自行放开导航。
        assertEquals("原禁止原因", value.unavailableReason()); // 保留禁止导航的原始说明。
        assertTrue(value.pinned()); // 原始负数非零标记也符合生产置顶合同。
        assertFalse(row(1L).pinned()); // 零标记明确表示未置顶。
        byte[] flags = {1, 2, Byte.MAX_VALUE, -1, Byte.MIN_VALUE}; // 覆盖不同正值和负值，不把置顶限定为等于一。
        for (byte flag : flags) { // 对每个明确非零标记直接调用生产访问器。
            ConversationState.Row flagged = new ConversationState.Row(1L, "flag", 1, "u_fixture", "标题", "摘要", List.of(), 1L, 0L, flag, false, 0, true, ""); // 将标记直接传入真实行模型。
            assertTrue(flagged.pinned()); // 所有列出的非零标记都应置顶。
            assertEquals(flag, flagged.topFlag()); // 同时确认原始标记仍未改写。
        }
    }

    private static ConversationState.Row row(long seconds) { // 仅集中创建合成字段值，不实现数据源、时钟或模型逻辑替身。
        return new ConversationState.Row(17L, "fixture", 1, "u_fixture", "合成标题", "合成摘要", List.of(), seconds, 0L, (byte) 0, false, 0, true, ""); // 每次返回真实生产 Row，让所有断言调用实际访问器。
    }
}
