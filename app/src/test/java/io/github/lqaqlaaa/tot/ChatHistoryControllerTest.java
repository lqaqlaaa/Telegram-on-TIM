package io.github.lqaqlaaa.tot; // 与生产控制器同包，直接测试包内的历史契约。

import java.util.ArrayDeque; // 按入队顺序消费零延时回执。
import java.util.ArrayList; // 保存每轮历史回执，以便按原轮次投递。
import java.util.Arrays; // 构造含空元素的损坏回执，测试中不提前拒绝它。
import java.util.List; // 使用生产接口的列表类型和不可变测试记录。
import java.util.function.Consumer; // 由测试持有并投递来源回执。
import org.junit.Test; // 由工程现有的 JUnit 4 发现并执行用例。
import static org.junit.Assert.assertEquals; // 比较实际阶段、历史内容与发送权限。
import static org.junit.Assert.assertNotNull; // 确认超时动作来自控制器实际排队。
import static org.junit.Assert.assertNull; // 检查关闭后取消了本轮等待。
import static org.junit.Assert.assertSame; // 确认过期回执没有发布替换快照。
import static org.junit.Assert.assertTrue; // 核对显示不完整的原因和范围。

public class ChatHistoryControllerTest { // 只实例化模块自己的控制器、状态和三个测试端口。
    private static final ChatState.Message FIRST = new ChatState.Message("local", "peer", "", "本地条目", 1L, false, ChatState.Kind.TEXT); // 构造独立的已核实本地记录。
    private static final ChatState.Message SECOND = new ChatState.Message("next", "peer", "", "后续条目", 2L, false, ChatState.Kind.TEXT); // 构造能区分完整、过期和损坏结果的第二条记录。
    private static final List<ChatState.Message> LOCAL = List.of(FIRST); // 只含来源已核实的部分记录。
    private static final List<ChatState.Message> FULL = List.of(FIRST, SECOND); // 完整回执保留来源给出的条目顺序。

    @Test // 通过真实刷新入口验证八秒预算只交给带截止时间的来源方法。
    public void refreshUsesDeadlineEntryWithinItsEightSecondWindow() { // 来源替身拒绝旧入口，避免兼容默认方法掩盖接线错误。
        List<Long> deadlines = new ArrayList<>(); // 只记录生产控制器实际传来的截止时间，不在替身中计算预算。
        ChatController.Source source = new ChatController.Source() { // 明确的来源端口替身，只投递合成完整回执。
            @Override // 禁止控制器绕过历史契约调用旧列表入口。
            public void read(Consumer<List<ChatState.Message>> callback) { // 该入口没有截止时间，不能满足本用例。
                throw new AssertionError("刷新不应调用旧列表入口"); // 误接线必须直接导致用例失败。
            }
            @Override // 禁止控制器只调用不带截止时间的历史入口。
            public void readHistory(Consumer<ChatController.History> callback) { // 该入口仅用于发现遗漏新重载的生产调用。
                throw new AssertionError("刷新应调用带截止时间的入口"); // 不提供后备结果掩盖错误。
            }
            @Override // 只在本轮约定的新入口接受生产请求。
            public void readHistory(Consumer<ChatController.History> callback, long deadlineNanos) { // 保留控制器给出的原始单调时钟值。
                deadlines.add(deadlineNanos); // 每次调用追加一次，便于检测重复读取。
                callback.accept(new ChatController.History(FULL, false)); // 立即回执仍须经控制器的零延时队列才能绘制。
            }
            @Override // 本用例不授权替身执行任何发送。
            public void send(String text, Consumer<ChatController.Delivery> callback) { // 仅验证历史入口，不构造发送结果。
                throw new AssertionError("读取测试不应发起发送"); // 意外副作用直接失败。
            }
        };
        Harness f = new Harness(); // 仅复用此测试替身的 UI 和 Screen 端口，不启动其自带控制器。
        ChatController controller = new ChatController("测试会话", false, true, source, f, f); // 由真实控制器连接上述来源和现有手动队列。
        long before = System.nanoTime(); // 在刷新调用之前记录实际单调时间下界。
        controller.refresh(); // 唯一一次触发生产历史请求，不直接调用来源的新入口。
        long after = System.nanoTime(); // 在刷新返回后记录实际单调时间上界。
        assertEquals(1, deadlines.size()); // 本轮只能向带截止时间入口发起一次请求。
        assertTrue(deadlines.get(0) - before >= 8_000_000_000L); // 截止时间不得早于刷新前时刻加八秒。
        assertTrue(deadlines.get(0) - after <= 8_000_000_000L); // 截止时间不得晚于刷新后时刻加八秒。
        f.assertState(ChatState.Phase.LOADING, List.of()); // 同步来源回执仍不能绕过 UI 队列发布就绪态。
        f.drain(); // 消费控制器实际排队的回执，不休眠或推进真实时间。
        f.assertState(ChatState.Phase.READY, FULL); // 新入口必须保留完整回执的条目、阶段和发送权限。
        assertNull(f.deadline); // 成功回执须取消控制器登记的历史超时任务。
    }

    @Test // 旧单参来源依靠真实接口默认方法兼容双参入口，不在替身中复刻委托。
    public void defaultDeadlineEntryCallsLegacyHistoryOnceAndPreservesReceipts() { // 同时检查不完整对象身份和失败空回执。
        Harness f = new Harness(); // 此来源替身仅覆写单参 readHistory，双参实现来自生产接口。
        ChatController.Source source = f; // 通过生产端口调用默认重载，避免测试自行编写转发逻辑。
        List<ChatController.History> received = new ArrayList<>(); // 保存默认方法实际交付的回执对象。
        source.readHistory(received::add, 1L); // 截止值是明确的测试输入，旧源不应重新解释它。
        assertEquals(1, f.reads.size()); // 一次双参请求必须且只能调用一次旧单参方法。
        assertTrue(received.isEmpty()); // 默认方法不能抢先合成成功或失败回执。
        ChatController.History partial = new ChatController.History(LOCAL, true); // 合成含完整性标志的回执以检查无损转发。
        f.reads.get(0).accept(partial); // 从旧单参来源持有的真实消费者交付结果。
        assertEquals(1, received.size()); // 一份旧回执只向双参调用者交付一次。
        assertSame(partial, received.get(0)); // 必须原样保留回执对象，包括列表与不完整标志。
        source.readHistory(received::add, 2L); // 独立发起下一次默认委托以检查失败语义。
        assertEquals(2, f.reads.size()); // 第二次调用也只增加一次旧入口请求。
        f.reads.get(1).accept(null); // 旧来源明确报告读取失败，不能被包装为完整空历史。
        assertEquals(2, received.size()); // 失败回执也只交付一次。
        assertNull(received.get(1)); // 默认重载必须保持失败空值的原语义。
    }

    @Test // 证明有数据不等于读全；只有完整回执允许正常就绪。
    public void partialRowsAreVisibleWithoutSendingUntilComplete() { // 从实际刷新入口依次投递部分、完整非空和完整空结果。
        Harness f = new Harness(); // 初始会话有发送授权，无已显示记录。
        f.controller.refresh(); // 发起首轮历史读取。
        f.deliver(0, new ChatController.History(LOCAL, true)); // 模拟只能核实本地记录的来源。
        f.assertState(ChatState.Phase.ERROR, LOCAL); // 部分记录必须可见，但不是可发送的就绪态。
        assertEquals("聊天记录读取不完整，仅显示已核实的记录，可刷新重试。", f.shown.status()); // 精确核对部分记录提示，适用于来源已核实的本地或漫游条目。
        f.controller.send("待发草稿"); // 即使绕过按钮调用入口，也不能触发提交或清稿。
        f.controller.refresh(); // 用户再次读取，不自动重试发送。
        f.deliver(1, new ChatController.History(FULL, false)); // 由新一轮回执提供完整历史。
        f.assertState(ChatState.Phase.READY, FULL); // 恢复正常历史和已有的发送权限。
        f.controller.refresh(); // 再验证合法的完整空回执不会被降级。
        f.deliver(2, new ChatController.History(List.of(), false)); // 本轮来源确认没有任何条目。
        f.assertState(ChatState.Phase.READY, List.of()); // 只有这种空回执才应覆盖旧记录并正常就绪。
        assertEquals("", f.shown.status()); // 完整空结果不能沿用不完整提示。
    }

    @Test // 未完整的真实零条和已读全的空历史不是同一种结果。
    public void incompleteEmptyIsNotSuccessAndDoesNotEraseVerifiedRows() { // 分别检查无旧记录、保留完整记录和保留部分记录。
        Harness f = new Harness(); // 初始化无历史的控制器。
        f.controller.refresh(); // 开始首次加载。
        f.deliver(0, new ChatController.History(List.of(), true)); // 首轮零条但读取未完成。
        f.assertState(ChatState.Phase.ERROR, List.of()); // 没有可显示记录也不能冒充成功。
        assertEquals("聊天记录读取不完整，暂无已核实的记录，可刷新重试。", f.shown.status()); // 精确核对零条且未读全的提示，不将其误报为完整空历史。
        f.controller.refresh(); // 再读以建立可信记录基线。
        f.deliver(1, new ChatController.History(FULL, false)); // 提供一份已确认完整的历史。
        f.assertState(ChatState.Phase.READY, FULL); // 确认第三轮之前确实已加载过历史。
        f.controller.refresh(); // 开始带现存记录的再次读取。
        f.deliver(2, new ChatController.History(List.of(), true)); // 本轮仍是未完整的真实零条。
        f.assertState(ChatState.Phase.ERROR, FULL); // 保留已有可信记录而不是覆盖成空列表。
        assertEquals("聊天记录读取不完整，保留上次已核实的记录，可刷新重试。", f.shown.status()); // 不把旧完整快照称为本轮本地记录。

        Harness partial = withLocalHistory(); // 独立建立只有上次部分记录的页面。
        partial.controller.refresh(); // 在仍有部分记录时发起下一轮读取。
        partial.deliver(1, new ChatController.History(List.of(), true)); // 本轮未完整且没有核实到新条目。
        partial.assertState(ChatState.Phase.ERROR, LOCAL); // 保留上次部分记录且仍禁止发送。
        assertEquals("聊天记录读取不完整，保留上次已核实的记录，可刷新重试。", partial.shown.status()); // 即使旧记录是本地条目，也要明确这是上次的结果。
    }

    @Test // 用实际排队的超时动作复现旧轮在新轮开始之后迟到。
    public void timeoutKeepsVerifiedRowsAndLateEmptyCannotReplaceThem() { // 检查部分历史经过超时仍可用，且不阻碍后续成功。
        Harness f = withLocalHistory(); // 先通过真实回执得到已核实的部分记录。
        f.controller.refresh(); // 发起一轮故意挂起的读取。
        f.assertState(ChatState.Phase.LOADING, LOCAL); // 再读期间不先清空已核实列表。
        f.expireRead(); // 触发控制器注册的本轮读取超时，不等待实际时间。
        f.assertState(ChatState.Phase.ERROR, LOCAL); // 超时只能改状态，不能清掉核实过的条目。
        f.controller.refresh(); // 开始新一轮，旧轮已不能再参与状态更新。
        ChatState.Snapshot before = f.shown; // 保存新一轮已发布的加载快照。
        f.deliver(1, new ChatController.History(List.of(), false)); // 让上一轮此时才返回足以清空历史的完整空列表。
        assertSame(before, f.shown); // 旧回执不能清空记录、渲染新状态或提前结束新一轮。
        f.deliver(2, new ChatController.History(FULL, false)); // 投递属于当前轮次的完整回执。
        f.assertState(ChatState.Phase.READY, FULL); // 新一轮仍可成功结束。
    }

    @Test // 损坏数据不能冒充可展示的部分结果，也不能覆盖可信历史。
    public void malformedHistoryLeavesVerifiedRowsUntouched() { // 同时检查列表缺失和列表夹杂空元素。
        Harness f = withLocalHistory(); // 保留一条能识别覆盖行为的可信记录。
        f.controller.refresh(); // 发起可能返回损坏列表的读取。
        f.deliver(1, new ChatController.History(Arrays.asList(SECOND, null), true)); // 有一个看似有效的条目但整份列表校验失败。
        f.assertState(ChatState.Phase.ERROR, LOCAL); // 不采用该批数据的任意条目，也不清空已有数据。
        assertTrue(f.shown.status().contains("格式不受支持")); // 格式错误与合法的部分读取有不同提示。
        f.controller.refresh(); // 校验失败后仍允许再读。
        f.deliver(2, new ChatController.History(null, true)); // 损坏的空引用也不等于合法空列表。
        f.assertState(ChatState.Phase.ERROR, LOCAL); // 保留上一份可信历史并继续禁发。
    }

    @Test // 关闭页面时作废已经入队但尚未消费的读取回执。
    public void closeDoesNotRenderQueuedEmptyResult() { // 对关闭前最后一帧检查是否发生置空重绘。
        Harness f = withLocalHistory(); // 先展示已核实的部分记录。
        f.controller.refresh(); // 让下一轮处于加载中并继续显示已核实的记录。
        ChatState.Snapshot before = f.shown; // 捕获退出前快照供身份比较。
        f.reads.get(1).accept(new ChatController.History(List.of(), false)); // 先把可清空列表的成功结果排入 UI 队列。
        f.controller.close(); // 在回执消费前终止页面生命周期。
        assertNull(f.deadline); // 检查关闭确实取消了本轮等待。
        f.drain(); // 模拟已排队的结果在关闭后才执行。
        assertSame(before, f.shown); // 关闭和迟到消费都不能用空快照重绘页面。
    }

    private static Harness withLocalHistory() { // 用生产刷新入口建立可复用的部分历史基线。
        Harness f = new Harness(); // 每个用例占有独立的控制器和手动队列。
        f.controller.refresh(); // 向测试来源发起首次读取。
        f.deliver(0, new ChatController.History(LOCAL, true)); // 先交付核实过的部分结果。
        f.assertState(ChatState.Phase.ERROR, LOCAL); // 验证该基线确实展示了正确记录。
        return f; // 将已经持有可信历史的夹具交给边界用例。
    }

    private static final class Harness implements ChatController.Source, ChatController.Ui, ChatController.Screen { // 合并三个最小测试端口，不替控制器实现任何状态规则。
        private final List<Consumer<ChatController.History>> reads = new ArrayList<>(); // 按轮次保存新版历史回执。
        private final ArrayDeque<Runnable> queued = new ArrayDeque<>(); // 零延时任务仍需显式消费，不能同步绘制。
        private Runnable deadline; // 只留一个在途读取的截止任务，供用例显式触发或检查取消。
        private ChatState.Snapshot shown; // 只记录控制器真实绘制的最后一个快照。
        private final ChatController controller = new ChatController("测试会话", false, true, this, this, this); // 固定放开静态授权，隔离历史阶段是否禁发。

        @Override // 保留旧接口以满足跨组契约。
        public void read(Consumer<List<ChatState.Message>> callback) { // 此夹具必须通过新版历史入口接收请求。
            throw new AssertionError("控制器未使用 readHistory"); // 误走旧接口时直接失败，不向生产逻辑提供兜底数据。
        }

        @Override // 实现新历史接口，允许用例回传完整性。
        public void readHistory(Consumer<ChatController.History> callback) { // 不抢先返回，给超时和关闭用例留下等待窗口。
            reads.add(callback); // 用例按读取次序投递相应回执。
        }

        @Override // 接收控制器实际触达的提交调用。
        public void send(String text, Consumer<ChatController.Delivery> callback) { // 新用例只在不完整态尝试提交。
            throw new AssertionError("不完整历史不应发起发送"); // 一旦发到来源就使断言失败，不生成虚假回执。
        }

        @Override // 响应控制器排入 UI 队列的两类任务。
        public void post(Runnable task, long milliseconds) { // 到期任务由用例决定何时执行，不使用真机时钟。
            if (milliseconds == 0L) queued.addLast(task); // 零延时回执排队，保留关闭和迟到的竞态窗口。
            else { // 本夹具只接受一个在途历史超时任务。
                assertNull(deadline); // 不允许由替身悄悄覆盖尚未结束的截止任务。
                deadline = task; // 保存控制器登记的真实超时动作。
            }
        }

        @Override // 只取消当前保留的那个超时动作。
        public void cancel(Runnable task) { // 按对象身份处理，不影响已排队的回执。
            if (deadline == task) deadline = null; // 当前超时已取消，不会在以后调用。
        }

        @Override // 接收真实控制器发布的帧。
        public void render(ChatState.Snapshot snapshot) { // 不改变阶段、列表或发送权限。
            shown = snapshot; // 断言只读取生产快照。
        }

        @Override // 监测不应发生的草稿清除调用。
        public void clearSent(String exactText) { // 本夹具没有任何获确认的发送。
            throw new AssertionError("没有发送回执，不应清除草稿"); // 即便待发文本未存入测试屏幕，清稿调用也会失败。
        }

        private void deliver(int index, ChatController.History result) { // 明确区分来源回执与 UI 处理两个时机。
            ChatState.Snapshot before = shown; // 保存投递前实际显示的快照。
            reads.get(index).accept(result); // 从指定轮次的来源回调交付结果。
            assertSame(before, shown); // 回执不能绕过 UI 队列同步绘制。
            drain(); // 允许控制器在正确队列上处理该轮结果。
        }

        private void drain() { // 只运行已排队的零延时任务，不推进超时。
            while (!queued.isEmpty()) queued.removeFirst().run(); // 按实际入队顺序消费回执。
        }

        private void expireRead() { // 手动推进到真正登记的读取截止点。
            Runnable task = deadline; // 取出控制器排入队列的动作而不是调用私有逻辑。
            assertNotNull(task); // 未登记超时应导致用例失败。
            deadline = null; // 执行前移出队列，模拟任务已到期。
            task.run(); // 执行实际生产超时分支。
        }

        private void assertState(ChatState.Phase phase, List<ChatState.Message> rows) { // 用同一帧核对数据、阶段和能否发送。
            assertNotNull(shown); // 必须收到控制器绘制，而不是推断状态。
            assertEquals(phase, shown.phase()); // 检查没有把部分或错误结果标成就绪。
            assertEquals(rows, shown.messages()); // 检查可见消息的内容和顺序不丢失、不伪造。
            assertEquals(phase == ChatState.Phase.READY, shown.canSend()); // 固定授权的夹具中只有就绪才能发送。
        }
    }
}
