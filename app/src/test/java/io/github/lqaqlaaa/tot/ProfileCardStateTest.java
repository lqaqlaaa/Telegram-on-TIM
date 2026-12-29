package io.github.lqaqlaaa.tot; // 与真实资料卡模型同包，直接验证包内生产记录。

import java.util.ArrayList; // 创建可变输入，检查生产快照是否隔离调用方容器。
import java.util.Arrays; // 创建含空元素的列表，避免测试夹具提前抛错。
import java.util.Iterator; // 检查普通迭代器的删除入口是否只读。
import java.util.List; // 使用合同中的有序列表类型和合成输入。
import java.util.ListIterator; // 检查列表迭代器的新增、替换和删除入口。
import org.junit.Test; // 使用项目既有 JUnit4 注解，不引入依赖。
import static org.junit.Assert.assertEquals; // 精确比较生产访问器返回的原文、数量与顺序。
import static org.junit.Assert.assertThrows; // 要求真实生产构造器或列表操作抛出约定异常。
import static org.junit.Assert.assertTrue; // 检查空列表没有隐藏资料或默认动作。

public class ProfileCardStateTest { // 全部输入均为合成模型数据，不代表 TIM 数据读取、界面接管或集成验证。
    @Test // 资料列表必须在构造快照时完成防御复制。
    public void infoInputChangesDoNotAffectSnapshot() { // 同时检查替换、追加、删除及清空输入后的最终内容。
        ProfileCardState.Info first = new ProfileCardState.Info("合成标签一", "合成值一"); // 创建首条真实生产资料记录。
        ProfileCardState.Info second = new ProfileCardState.Info("合成标签二", "合成值二"); // 创建用于核对顺序的第二条资料。
        ArrayList<ProfileCardState.Info> input = new ArrayList<>(List.of(first, second)); // 保留调用方可变列表。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("合成姓名", "合成副标题", input, List.of()); // 直接调用生产构造器建立资料快照。
        input.set(0, new ProfileCardState.Info("替换标签", "替换值")); // 替换调用方元素不得改变已发布资料。
        assertEquals(List.of(first, second), snapshot.info()); // 在清空之前就检查替换没有泄漏。
        input.add(new ProfileCardState.Info("追加标签", "追加值")); // 追加调用方资料不得增加快照行数。
        assertEquals(List.of(first, second), snapshot.info()); // 独立验证追加没有泄漏。
        input.remove(1); // 删除调用方原有资料不得删除快照中的第二条。
        assertEquals(List.of(first, second), snapshot.info()); // 独立验证删除没有泄漏。
        input.clear(); // 清空原容器不得清空快照。
        assertEquals(List.of(first, second), snapshot.info()); // 最终精确保留原数量、原内容及原顺序。
    }

    @Test // 动作列表必须独立防御复制，不能只保护资料列表。
    public void actionInputChangesDoNotAffectSnapshot() { // 对真实动作列表重复四种调用方写入。
        ProfileCardState.Action first = new ProfileCardState.Action("fixture.first", "合成动作一"); // 创建首个明确输入的合成动作。
        ProfileCardState.Action second = new ProfileCardState.Action("fixture.second", "合成动作二"); // 创建键不同的第二个动作。
        ArrayList<ProfileCardState.Action> input = new ArrayList<>(List.of(first, second)); // 使用可变列表暴露引用泄漏。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(), input); // 生产快照只接收显式提供的动作。
        input.set(0, new ProfileCardState.Action("fixture.replaced", "替换动作")); // 替换原动作不能覆盖快照。
        assertEquals(List.of(first, second), snapshot.actions()); // 清空之前确认替换没有泄漏。
        input.add(new ProfileCardState.Action("fixture.added", "追加动作")); // 原列表追加不能产生快照额外动作。
        assertEquals(List.of(first, second), snapshot.actions()); // 独立验证追加隔离。
        input.remove(1); // 删除原有动作不能删除已保存动作。
        assertEquals(List.of(first, second), snapshot.actions()); // 独立验证删除隔离。
        input.clear(); // 清空调用方容器不能清空快照动作。
        assertEquals(List.of(first, second), snapshot.actions()); // 内容、数量及顺序必须保持构造时状态。
    }

    @Test // 资料访问器不得泄漏任何可写列表入口。
    public void infoListRejectsEveryMutator() { // 使用两个不同元素，使排序、删除和批量操作都具有实际修改目标。
        ProfileCardState.Info first = new ProfileCardState.Info("乙", "合成资料二"); // 保留非排序顺序以暴露可变排序实现。
        ProfileCardState.Info second = new ProfileCardState.Info("甲", "合成资料一"); // 第二条与首条不相等。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(first, second), List.of()); // 取得真实生产列表。
        assertEveryMutatorRejected(snapshot.info(), first, second); // 将全部通用写入断言应用于资料集合。
    }

    @Test // 动作访问器必须与资料访问器具有同等只读强度。
    public void actionListRejectsEveryMutator() { // 使用不同键的非空动作列表验证所有写入入口。
        ProfileCardState.Action first = new ProfileCardState.Action("fixture.z", "合成动作二"); // 创建用于删除和替换的首个动作。
        ProfileCardState.Action second = new ProfileCardState.Action("fixture.a", "合成动作一"); // 创建第二个不同动作供交换与排序。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(), List.of(first, second)); // 不依赖资料列表推导动作只读性。
        assertEveryMutatorRejected(snapshot.actions(), first, second); // 对真实动作集合执行同一份完整写入检查。
    }

    @Test // 普通空格、制表符和换行不能被模型修剪或改写。
    public void allTextFieldsPreserveWhitespaceAndNewlines() { // 每个字符串字段分别检查，不只验证姓名。
        String rawName = " \t合成姓名\n "; // 姓名前后均包含需要保留的空白。
        String rawSubtitle = "\n 合成副标题\t "; // 副标题保留开头换行及结尾制表符。
        String rawInfoLabel = " \t合成标签\n "; // 必填标签也不得偷偷修剪。
        String rawInfoValue = "\n 合成资料值\t "; // 资料值不能被格式化成展示默认值。
        String rawKey = " \tfixture.key\n "; // 动作键必须按原始字符串保存。
        String rawActionLabel = "\n 合成动作\t "; // 动作文案需要逐字符保留。
        ProfileCardState.Info info = new ProfileCardState.Info(rawInfoLabel, rawInfoValue); // 原文直接进入真实资料记录。
        ProfileCardState.Action action = new ProfileCardState.Action(rawKey, rawActionLabel); // 原文直接进入真实动作记录。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot(rawName, rawSubtitle, List.of(info), List.of(action)); // 建立真实生产快照。
        assertEquals(rawName, snapshot.name()); // 姓名不得修剪。
        assertEquals(rawSubtitle, snapshot.subtitle()); // 副标题不得修剪。
        assertEquals(rawInfoLabel, snapshot.info().get(0).label()); // 资料标签不得修剪。
        assertEquals(rawInfoValue, snapshot.info().get(0).value()); // 资料值不得修剪。
        assertEquals(rawKey, snapshot.actions().get(0).key()); // 动作键不得修剪。
        assertEquals(rawActionLabel, snapshot.actions().get(0).label()); // 动作文案不得修剪。
    }

    @Test // 可选字段即使全为空白，也必须原样保留而不生成默认值。
    public void optionalWhitespaceOnlyFieldsRemainUnchanged() { // 姓名、副标题和资料值不承担必填入口校验。
        String[] rawValues = {" \t\n ", "\u00A0", "\u3000", "\t\u00A0 \u3000\n"}; // 独立提供普通空白、不换行空格、全角空格及混合原文。
        for (String raw : rawValues) { // 每份合成原文分别进入真实生产构造器。
            ProfileCardState.Info info = new ProfileCardState.Info("合成有效标签", raw); // 使用合法标签，单独验证可选资料值。
            ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot(raw, raw, List.of(info), List.of()); // 不提供动作，避免引入必填动作字段干扰。
            assertEquals(raw, snapshot.name()); // 姓名保留全部空白字符。
            assertEquals(raw, snapshot.subtitle()); // 副标题保留全部空白字符。
            assertEquals(raw, snapshot.info().get(0).value()); // 资料值不能被替换为未提供文案。
            assertTrue(snapshot.actions().isEmpty()); // 纯空白可选字段不能生成隐藏默认动作。
        }
    }

    @Test // 必填标签和动作键必须至少包含一个非空白码点，避免空按钮或虚假动作。
    public void requiredFieldsRejectWhitespaceOnlyText() { // 分别检查三个必填字段，不让其他非法参数掩盖校验遗漏。
        String raw = " \t\n "; // 合成字符串长度非零，但只有普通空格、制表符和换行。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Info(raw, "合成值")); // 必填资料标签不能只有空白。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action(raw, "合成动作")); // 必填动作键不能只有空白。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action("fixture.key", raw)); // 必填动作标签不能只有空白。
    }

    @Test // Unicode 空白和 spaceChar 空格都不能单独构成必填入口。
    public void requiredFieldsRejectUnicodeWhitespaceAndSpaceChars() { // 独立覆盖普通 trim 容易遗漏的不换行空格及全角空格边界。
        String[] rawValues = {"\u00A0", "\u3000", "\u00A0\u3000", "\t \u00A0\u3000\n"}; // 分别覆盖 spaceChar、Unicode 空白、二者组合和混合普通空白。
        for (String raw : rawValues) { // 每种边界都独立验证全部三个必填字段。
            assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Info(raw, "合成值")); // Unicode 纯空白资料标签必须拒绝。
            assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action(raw, "合成动作")); // Unicode 纯空白动作键必须拒绝。
            assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action("fixture.key", raw)); // Unicode 纯空白动作标签必须拒绝。
        }
    }

    @Test // 未提供姓名、副标题和资料值时，模型不得制造身份或在线状态。
    public void emptyOptionalTextDoesNotGenerateFallbacks() { // 空串是合法缺省值，不是伪造展示信息的触发器。
        ProfileCardState.Info info = new ProfileCardState.Info("合成资料标签", ""); // 明确提供空资料值。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(info), List.of()); // 明确不提供姓名、副标题或动作。
        assertEquals("", snapshot.name()); // 不得生成默认姓名。
        assertEquals("", snapshot.subtitle()); // 不得生成在线态或其他副标题。
        assertEquals("", snapshot.info().get(0).value()); // 不得生成默认资料值。
        assertEquals(List.of(info), snapshot.info()); // 保留调用方提供的空值资料，而不添加其他行。
        assertTrue(snapshot.actions().isEmpty()); // 未输入动作时不得生成默认动作。
    }

    @Test // 两个空列表都是合法输入，不能被隐式资料或按钮填充。
    public void emptyCollectionsStayEmptyWithoutDefaultActions() { // 使用非空姓名也不得触发自动动作。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("合成姓名", "合成说明", List.of(), List.of()); // 明确传入空资料及空动作。
        assertTrue(snapshot.info().isEmpty()); // 不生成任何隐藏资料。
        assertTrue(snapshot.actions().isEmpty()); // 不生成发消息、通话或其他默认动作。
        assertThrows(UnsupportedOperationException.class, () -> snapshot.info().add(new ProfileCardState.Info("合成标签", "值"))); // 空资料集合同样禁止追加。
        assertThrows(UnsupportedOperationException.class, () -> snapshot.actions().add(new ProfileCardState.Action("fixture", "合成动作"))); // 空动作集合同样禁止追加。
    }

    @Test // 非空动作列表也不能被追加、过滤或重排隐藏动作。
    public void suppliedActionsAreTheOnlyActions() { // 不借用默认工厂，直接核对生产快照完整输出。
        ProfileCardState.Action action = new ProfileCardState.Action("fixture.only", "仅此合成动作"); // 只有这一项动作是调用方授权输入。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("合成姓名", "", List.of(), List.of(action)); // 非空姓名不能触发其他动作。
        assertEquals(List.of(action), snapshot.actions()); // 精确比较完整集合，而不只查包含该动作。
    }

    @Test // 资料标签相同不代表资料相同，模型不得按标签去重。
    public void equalInfoLabelsKeepDifferentValuesInOrder() { // 两条不同内容必须按输入顺序完整保留。
        ProfileCardState.Info first = new ProfileCardState.Info("合成同标签", "合成值一"); // 首条同标签资料。
        ProfileCardState.Info second = new ProfileCardState.Info("合成同标签", "合成值二"); // 第二条具有不同资料值。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(first, second), List.of()); // 生产快照不能以标签覆盖前值。
        assertEquals(List.of(first, second), snapshot.info()); // 同时检查数量、内容及顺序。
    }

    @Test // 动作唯一性由键而非文案决定。
    public void equalActionLabelsWithDifferentKeysKeepOrder() { // 同文案动作不能按标签合并。
        ProfileCardState.Action first = new ProfileCardState.Action("fixture.second", "合成同文案"); // 特意使用非字典顺序的首键。
        ProfileCardState.Action second = new ProfileCardState.Action("fixture.first", "合成同文案"); // 相同文案但不同键合法。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(), List.of(first, second)); // 生产构造器只能验证键唯一性。
        assertEquals(List.of(first, second), snapshot.actions()); // 不能去重，也不能按键重排。
    }

    @Test // 相同动作键即使文案不同也必须拒绝。
    public void duplicateActionKeysAreRejected() { // 避免只按整个记录相等性检查重复。
        ProfileCardState.Action first = new ProfileCardState.Action("fixture.duplicate", "合成动作一"); // 首次提供此键。
        ProfileCardState.Action second = new ProfileCardState.Action("fixture.duplicate", "合成动作二"); // 使用相同键及不同文案制造真实重复键。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Snapshot("", "", List.of(), List.of(first, second))); // 重复键属于非法内容而非空引用。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Snapshot("", "", List.of(), List.of(first, first))); // 完全相同的重复记录也不能被默默去重接受。
    }

    @Test // 原始键不同就不是重复键，不能 trim 后误合并。
    public void actionKeysDifferingByWhitespaceRemainDistinct() { // 与原文保留用例共同约束键唯一性的比较方式。
        ProfileCardState.Action first = new ProfileCardState.Action("fixture.key", "合成动作"); // 不带空白的原始键。
        ProfileCardState.Action second = new ProfileCardState.Action(" fixture.key\n", "合成动作"); // 带空白的原始键与首键不同。
        ProfileCardState.Snapshot snapshot = new ProfileCardState.Snapshot("", "", List.of(), List.of(first, second)); // 不得通过规范化制造重复键。
        assertEquals(List.of(first, second), snapshot.actions()); // 两键及原顺序都必须保留。
    }

    @Test // 资料记录的两个字段都必须拒绝空引用。
    public void infoRejectsNullFields() { // 用合法对照参数确保异常来自正在检查的字段。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Info(null, "合成值")); // 资料标签不能为 null。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Info("合成标签", null)); // 允许空串的资料值仍不能为 null。
    }

    @Test // 动作记录的键和文案都必须拒绝空引用。
    public void actionRejectsNullFields() { // 不用测试端前置校验代替真实生产校验。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Action(null, "合成动作")); // 动作键不能为 null。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Action("fixture.key", null)); // 动作标签不能为 null。
    }

    @Test // 空串可选文本不等于允许空引用。
    public void snapshotRejectsNullTextFields() { // 分别固定姓名和副标题的非空引用合同。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot(null, "", List.of(), List.of())); // 姓名 null 必须拒绝。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot("", null, List.of(), List.of())); // 副标题 null 必须拒绝。
    }

    @Test // 两个集合引用必须独立拒绝 null。
    public void snapshotRejectsNullLists() { // 不得把 null 列表悄悄改为空列表。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot("", "", null, List.of())); // 资料列表引用不能为 null。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot("", "", List.of(), null)); // 动作列表引用不能为 null。
    }

    @Test // 资料列表内的空元素必须由生产快照拒绝。
    public void snapshotRejectsNullInfoElements() { // Arrays 夹具允许 null，避免 List.of 提前抛错形成假阳性。
        List<ProfileCardState.Info> input = Arrays.asList(new ProfileCardState.Info("合成标签", "合成值"), null); // 明确建立包含合法资料及空元素的输入。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot("", "", input, List.of())); // 异常必须发生在真实生产构造调用中。
    }

    @Test // 动作列表内的空元素也必须由生产快照拒绝。
    public void snapshotRejectsNullActionElements() { // 独立验证动作列表，不能从资料列表推断。
        List<ProfileCardState.Action> input = Arrays.asList(new ProfileCardState.Action("fixture.key", "合成动作"), null); // 先成功构造含 null 的列表夹具。
        assertThrows(NullPointerException.class, () -> new ProfileCardState.Snapshot("", "", List.of(), input)); // 不在 lambda 内用拒绝 null 的集合工厂制造假阳性。
    }

    @Test // 必填资料标签不得接受空字符串。
    public void infoRejectsEmptyLabel() { // 空资料值合法，但空标签属于非法内容。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Info("", "合成值")); // 调用真实记录构造器检查空标签。
    }

    @Test // 必填动作键和文案都不得接受空字符串。
    public void actionRejectsEmptyKeyOrLabel() { // 将两个非法字段分开验证，避免校验顺序掩盖遗漏。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action("", "合成动作")); // 空键必须抛出非法内容异常。
        assertThrows(IllegalArgumentException.class, () -> new ProfileCardState.Action("fixture.key", "")); // 空动作标签同样必须拒绝。
    }

    private static <T> void assertEveryMutatorRejected(List<T> values, T first, T second) { // 对两个生产列表复用全部 Java 17 列表写入入口，不替换生产实现。
        List<T> expected = List.of(first, second); // 保留独立期望列表用于最终检查无任何写入泄漏。
        assertEquals(expected, values); // 确保写入断言针对预期的非空双元素列表。
        assertThrows(UnsupportedOperationException.class, () -> values.add(first)); // 拒绝尾部追加。
        assertThrows(UnsupportedOperationException.class, () -> values.add(0, second)); // 拒绝索引插入。
        assertThrows(UnsupportedOperationException.class, () -> values.addAll(List.of(first))); // 拒绝批量追加。
        assertThrows(UnsupportedOperationException.class, () -> values.addAll(0, List.of(second))); // 拒绝索引批量插入。
        assertThrows(UnsupportedOperationException.class, () -> values.set(0, second)); // 拒绝替换已有元素。
        assertThrows(UnsupportedOperationException.class, () -> values.remove(0)); // 拒绝按有效索引删除。
        assertThrows(UnsupportedOperationException.class, () -> values.remove(first)); // 拒绝按实际存在对象删除。
        assertThrows(UnsupportedOperationException.class, () -> values.removeAll(List.of(first))); // 拒绝批量删除实际存在元素。
        assertThrows(UnsupportedOperationException.class, () -> values.retainAll(List.of(first))); // 拒绝保留首项并删除第二项。
        assertThrows(UnsupportedOperationException.class, () -> values.clear()); // 拒绝清空非空列表。
        assertThrows(UnsupportedOperationException.class, () -> values.removeIf(value -> true)); // 拒绝谓词删除全部元素。
        assertThrows(UnsupportedOperationException.class, () -> values.replaceAll(value -> second)); // 拒绝统一替换为第二项。
        assertThrows(UnsupportedOperationException.class, () -> values.sort((left, right) -> left.equals(right) ? 0 : left.equals(second) ? -1 : 1)); // 拒绝会交换两个不同元素的排序。
        Iterator<T> iterator = values.iterator(); // 获取真实生产列表的普通迭代器。
        iterator.next(); // 先进入允许删除的位置，避免非法迭代状态掩盖只读性。
        assertThrows(UnsupportedOperationException.class, iterator::remove); // 拒绝迭代器删除。
        ListIterator<T> adding = values.listIterator(); // 获取合法插入位置的真实列表迭代器。
        assertThrows(UnsupportedOperationException.class, () -> adding.add(first)); // 拒绝列表迭代器插入。
        ListIterator<T> setting = values.listIterator(); // 单独创建用于替换检查的列表迭代器。
        setting.next(); // 先读取现有元素，使替换操作在可变列表上本来合法。
        assertThrows(UnsupportedOperationException.class, () -> setting.set(second)); // 拒绝列表迭代器替换。
        ListIterator<T> removing = values.listIterator(); // 单独创建用于删除检查的列表迭代器。
        removing.next(); // 进入合法删除状态，避免错误异常类型形成误判。
        assertThrows(UnsupportedOperationException.class, removing::remove); // 拒绝列表迭代器删除。
        assertThrows(UnsupportedOperationException.class, () -> values.subList(0, 1).clear()); // 拒绝通过有效非空子列表间接清除父列表。
        assertEquals(expected, values); // 所有被拒绝的操作之后，内容和顺序必须完全不变。
    }
}
