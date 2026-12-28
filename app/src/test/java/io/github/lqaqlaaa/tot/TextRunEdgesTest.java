package io.github.lqaqlaaa.tot; // 与断点记录器同包，直接验证包内接口，不加载宿主控件。

import org.junit.Test; // 使用 JUnit 4 分别运行互不依赖的断点场景。

import java.util.ArrayList; // 构造观察后会被清空的可变列表。
import java.util.Arrays; // 按指定顺序混排文字、非文字和显式空元素。
import java.util.Collections; // 构造缺少两侧邻居的单行窗口。
import java.util.List; // 用同一列表引用检验清空前后记录是否稳定。

import static io.github.lqaqlaaa.tot.BubblePosition.HEAD; // 首条原本只向下连接。
import static io.github.lqaqlaaa.tot.BubblePosition.MID; // 中间条原本上下都连接。
import static io.github.lqaqlaaa.tot.BubblePosition.SINGLE; // 独立条没有任何可保留的连接。
import static io.github.lqaqlaaa.tot.BubblePosition.TAIL; // 末条原本只向上连接。
import static org.junit.Assert.assertEquals; // 确认身份隔离用的两个样本按值相等。
import static org.junit.Assert.assertNotSame; // 确认相等样本确实是不同对象。
import static org.junit.Assert.assertSame; // 按枚举实例逐项核对断组结果。

public class TextRunEdgesTest { // 用独立列出的期望位置验证断组，不调用生产代码推导预期。
    private static class Message {} // 模拟 TIM 消息基类，普通 Object 仍代表无法识别的占位。
    private static final class Text extends Message {} // 文字组件只为这一类行登记断点。
    private static final class Picture extends Message {} // 图片是原生消息但不是文字。
    private static final class Face extends Message {} // 独立表情与图片是不同的原生消息子类。
    private final TextRunEdges edges = new TextRunEdges(Message.class); // 新旧场景共用与适配器相同的消息类型判定入口。

    @Test // 在文字间插入非文字，分别检查断点两侧和被夹住的单条。
    public void mixedRowsCutOnlyExistingConnections() { // 窗口端点缺少邻居时不能把未知的一侧也切断。
        String before = "卡片前"; // 该行只有下方的非文字邻居可确定。
        String between = "两张卡片之间"; // 该行上下相邻的都是非文字。
        String after = "卡片后"; // 该行只有上方的非文字邻居可确定。
        edges.observe(Arrays.asList(before, new Object(), between, new Object(), after), String.class); // 一次观察登记三个不同的断点组合。
        check(before, SINGLE, TAIL, TAIL); // 切下边时首条必须变独立条，不能凭空补出上接。
        check(between, SINGLE, SINGLE, SINGLE); // 两侧都遇到非文字，原有连接必须全部移除。
        check(after, HEAD, HEAD, SINGLE); // 切上边时末条必须变独立条，不能凭空补出下接。
    }

    @Test // 列表中实际存在的空元素与窗口外未知的邻居具有不同含义。
    public void explicitNullElementsBreakTextRuns() { // 空元素既可截断前一行，也可截断后一行。
        String first = "空元素后"; // 上方显式为空，下方仍是文字。
        String last = "空元素前"; // 上方仍是文字，下方显式为空。
        String alone = "两空之间"; // 两侧均有明确的空元素。
        edges.observe(Arrays.asList(null, first, last, null, alone, null), String.class); // 保留空槽位，防止过滤空值后误连两段文字。
        check(first, HEAD, HEAD, SINGLE); // 显式空前项只能去掉上接。
        check(last, SINGLE, TAIL, TAIL); // 显式空后项只能去掉下接。
        check(alone, SINGLE, SINGLE, SINGLE); // 两侧空槽位使文字独立成组。
        unchanged(null); // 空行本身不能作为断点键影响查询结果。
    }

    @Test // 纯文字和未观察对象必须保留宿主已有分组。
    public void allTextAndMissingNeighborsNeverInventEdges() { // 在首行、中间行和末行分别尝试所有原始位置。
        List<String> rows = Arrays.asList("窗口首行", "窗口中间", "窗口末行"); // 窗口首尾之外没有可供判断的行。
        edges.observe(rows, String.class); // 三条文字相邻不代表宿主一定允许合组。
        for (String row : rows) { // 同时覆盖双邻居和单邻居的文字行。
            unchanged(row); // 不添加宿主未给出的连接，也不按列表首尾截断。
        }
        unchanged("从未观察的文字"); // 查不到记录时原始位置保持不变。
    }

    @Test // 按对象身份而非相等性索引，避免等值对象之间串用断点。
    public void equalRowsHaveIndependentBreaks() { // 两条等值文字各自只在一侧紧邻非文字。
        String upper = new String("相同文字"); // 显式分配第一个对象，避免字符串常量池合并身份。
        String lower = new String("相同文字"); // 为下方文字单独分配内容相同的第二个对象。
        assertEquals(upper, lower); // 保证按值索引的错误实现会遇到键冲突。
        assertNotSame(upper, lower); // 保证样本代表两条独立记录。
        edges.observe(Arrays.asList(new Object(), upper, lower, new Object()), String.class); // 两端放置非文字，让两个键对应相反的断点。
        check(upper, HEAD, HEAD, SINGLE); // 上方对象只失去上接，不受下方对象覆盖。
        check(lower, SINGLE, TAIL, TAIL); // 下方对象只失去下接，不合并另一个对象的断点。
        unchanged(new String("相同文字")); // 未观察的第三个等值对象不应命中任何旧记录。
    }

    @Test // 对同一个对象重新观察时，用新邻居替换旧断点而非累加。
    public void observingSameInstanceReplacesStaleBreaks() { // 依次模拟双断、单断、换边、单行和纯文字重绑定。
        String row = "重复绑定的同一行"; // 全程复用同一引用，排除对象变化造成的假恢复。
        edges.observe(Arrays.asList(new Object(), row, new Object()), String.class); // 先让上下两侧都形成断点。
        check(row, SINGLE, SINGLE, SINGLE); // 确认旧断点确实已经生效。
        edges.observe(Arrays.asList(row, new Object()), String.class); // 新窗口缺少上邻居，只有下方仍有断点。
        check(row, SINGLE, TAIL, TAIL); // 清除上方旧断点，保留下方新断点。
        edges.observe(Arrays.asList(new Object(), row), String.class); // 再将可见的非文字邻居换至上方。
        check(row, HEAD, HEAD, SINGLE); // 清除下方旧断点，只应用新的上方断点。
        edges.observe(Collections.singletonList(row), String.class); // 单行仍是一次有效观察，但两侧都没有证据。
        unchanged(row); // 缺少两侧邻居时不延续旧断点。
        edges.observe(Arrays.asList(null, row, null), String.class); // 再为同一对象建立两侧显式空断点。
        check(row, SINGLE, SINGLE, SINGLE); // 确认新的空元素记录可独立生效。
        edges.observe(Arrays.asList("上文", row, "下文"), String.class); // 用两条普通文字替换已知的空邻居。
        unchanged(row); // 纯文字重观后不应继续沿用任何断点。
    }

    @Test // 记录应在观察时确定，列表清空和无效观察都不能抹掉已有断点。
    public void clearingRowsAndIgnoringInvalidInputPreserveSnapshot() { // 以同一条文字逐次验证无效输入的处理。
        String row = "保留断点的文字"; // 保持行对象可达，清空列表后仍用原引用查询。
        List<Object> rows = new ArrayList<>(Arrays.asList(new Object(), row, "下方文字")); // 建立可清空且仅上方断开的窗口。
        edges.observe(rows, String.class); // 在列表发生改变之前记录邻接关系。
        rows.clear(); // 在首次解析之前清空原列表，排除延迟读取原列表的实现。
        check(row, HEAD, HEAD, SINGLE); // 清空容器不应丢失先前观察到的上方断点。
        edges.observe(rows, String.class); // 空列表不提供任何新的行信息。
        check(row, HEAD, HEAD, SINGLE); // 空列表不能全局清除旧记录。
        edges.observe(null, String.class); // 缺少列表时应直接忽略本次观察。
        check(row, HEAD, HEAD, SINGLE); // 空引用既不抛异常也不删除已有断点。
        edges.observe(Arrays.asList(row, new Object()), null); // 空类型即使传入相反邻接关系也不能改写状态。
        check(row, HEAD, HEAD, SINGLE); // 忽略空类型后仍然只截断上接。
    }

    @Test // 同一原生组里的文字接图片、独立表情或其他消息，均不能提前画尾巴。
    public void nativeContinuationKeepsRoundBottomAcrossMessageTypes() { // 既检查接缝方向，也核对绘制器选择的无尾分支。
        Text row = new Text(); // 复用同一文字行，避免依赖每次重新创建的身份。
        for (Message next : new Message[]{new Picture(), new Face(), new Message()}) { // 不依赖具体媒体子类白名单。
            edges.observe(Arrays.asList(new Text(), row, next), Text.class); // 提供真实的文字上邻居和非文字消息下邻居。
            unchanged(row); // 原生首、中、末、单条和未知位置都须维持各自的连接限制。
            for (BubblePosition original : new BubblePosition[]{HEAD, MID}) { // 只有 TIM 已下接的位置可跨类型无尾。
                BubblePosition shape = edges.resolve(row, original); // 读取实际交给布局和绘制器的组位。
                assertEquals(true, shape.joinBottom()); // 组内保留底部圆角接缝。
                assertEquals(false, shape.hasTail()); // 文字不得因后项是媒体而提前画尾。
            }
        }
    }

    @Test // 下项即使是原生消息也不能跨换人、时间间隔或真实组尾补连。
    public void nativeEndAndUnknownStyleKeepTailBeforeMedia() { // 同一对象在不同原生组位重绑时不能复用旧的无尾结果。
        Text row = new Text(); // 在原生组位变化期间保持行身份不变。
        edges.observe(Arrays.asList(row, new Picture()), Text.class); // 仅已知下项是图片，不能据此断言发送者相同。
        assertSame(HEAD, edges.resolve(row, HEAD)); // 先确认同组时确实保留下接。
        for (BubblePosition original : new BubblePosition[]{SINGLE, TAIL, null}) { // 独立消息、真实末条和未知组位都不允许下接。
            BubblePosition shape = edges.resolve(row, original); // 每次以本次 TIM 样式为准。
            assertSame(original == null ? SINGLE : original, shape); // 末条保留上接，未知位置安全回退独立条。
            assertEquals(false, shape.joinBottom()); // 不能把相邻的另一组强行接上。
            assertEquals(true, shape.hasTail()); // 组尾和单条仍有尾巴。
        }
    }

    @Test // 前一项的非文字边界与后一项的原生下接相互独立。
    public void mixedNeighborsReplaceOnlyConfirmedCuts() { // 连续修改后项，检查旧槽位和旧媒体不会污染重绑。
        Text row = new Text(); // 所有窗口都包含同一实例。
        edges.observe(Arrays.asList(new Picture(), row, null), Text.class); // 上方图片和下方显式空槽仍各自形成断点。
        check(row, SINGLE, SINGLE, SINGLE); // 明确空槽不能冒充后续消息。
        edges.observe(Arrays.asList(new Picture(), row, new Face()), Text.class); // 下方换成表情，上方仍不是文字。
        check(row, HEAD, HEAD, SINGLE); // 仅清除下断点，中条失去上接但不长尾。
        edges.observe(Arrays.asList(row, new Object()), Text.class); // 未知非消息对象不能享受原生消息待遇。
        check(row, SINGLE, TAIL, TAIL); // 恢复下断点，撤销已离开窗口的上断点。
        edges.observe(Arrays.asList(row, new Picture()), Text.class); // 再次出现原生图片，不能沿用旧占位标记。
        unchanged(row); // 验证所有原生位置均恢复。
        TextRunEdges strict = new TextRunEdges(); // 模拟没有宿主行基类的旧调用方。
        strict.observe(Arrays.asList(row, new Picture()), Text.class); // 仅凭非文字对象不能证明是消息。
        assertSame(TAIL, strict.resolve(row, MID)); // 无类型证据仍按原规则切断下接。
    }

    private void unchanged(Object row) { // 为没有有效断点的行提供完整的原样映射。
        check(row, HEAD, MID, TAIL); // 三种带连接的位置均保留原值，另由公共断言检查独立条与空值。
    }

    private void check(Object row, BubblePosition fromHead, BubblePosition fromMid, BubblePosition fromTail) { // 显式接收三个带连接位置的期望，避免复刻断组算法。
        assertSame("独立条不能扩连", SINGLE, edges.resolve(row, SINGLE)); // 没有原始连接时始终保持独立。
        assertSame("原首条", fromHead, edges.resolve(row, HEAD)); // 首条只能保留下接或变成独立条。
        assertSame("原中间条", fromMid, edges.resolve(row, MID)); // 中间条可以分别失去上接、下接或两者。
        assertSame("原末条", fromTail, edges.resolve(row, TAIL)); // 末条只能保留上接或变成独立条。
        assertSame("空原位置按独立条处理", SINGLE, edges.resolve(row, null)); // 无论行对象是否存在，都不能从空位置推断连接。
    }
}
