package io.github.lqaqlaaa.tot; // 与真实控制器和状态模型同包，直接测试包内接口。

import java.util.ArrayList; // 按调用顺序记录端口交互和待执行任务。
import java.util.List; // 使用生产接口的消息集合类型和只读测试数据。
import java.util.function.Consumer; // 由测试显式投递数据源回执，不借用控制器实现。
import org.junit.Test; // 让工程现有的 JUnit 4 测试任务发现这些用例。
import static org.junit.Assert.assertEquals; // 逐项核对快照、原始草稿和端口调用次数。
import static org.junit.Assert.assertTrue; // 核对不应发生的调用和不应出现的气泡。
import static org.junit.Assert.fail; // 防止异常的任务重排导致测试无限推进。

public class ChatControllerTest { // 直接实例化生产控制器，只替换外部三个端口。
    private static final String TITLE = "测试群聊"; // 用非空标题区分真实传递与默认值。
    private static final String DRAFT = "  第一行\n第二行  "; // 带首尾空格和换行，检验发送及清稿都不改写正文。
    private static final List<ChatState.Message> OLD_HISTORY = List.of(new ChatState.Message("old", "peer", "测试成员", "原有消息", 42L, false, ChatState.Kind.TEXT)); // 固定一条已存在的源记录，便于发现旧消息丢失。
    private static final List<ChatState.Message> NEW_HISTORY = List.of(OLD_HISTORY.get(0), new ChatState.Message("source-new", "self", "", DRAFT, 43L, true, ChatState.Kind.TEXT)); // 新消息只由数据源回执提供，带可核对的真实读取标识。

    @Test // 构造阶段不接触外部端口，两种合法的历史读取结果都能就绪。
    public void constructorIsInertAndRefreshQueuesNonEmptyAndEmptySuccess() { // 观察数据源回执前后，而不是直接调用控制器内部逻辑。
        Fixture f = new Fixture(true); // 准备允许发送的真实控制器。
        assertTrue(f.source.reads.isEmpty()); // 构造不读取历史。
        assertTrue(f.source.sends.isEmpty()); // 构造不提交消息。
        assertTrue(f.screen.snapshots.isEmpty()); // 构造不绘制页面。
        assertTrue(f.screen.clears.isEmpty()); // 构造不要求清稿。
        assertEquals(0, f.ui.calls); // 构造不排队也不取消任何 UI 任务。

        f.refresh(); // 显式发起第一次读取并处理当前 UI 工作。
        assertEquals(ChatState.Phase.LOADING, f.screen.last().phase()); // 历史未返回时对外显示正在加载。
        assertEquals(1, f.source.reads.size()); // 第一次刷新只向来源发起一次读取。
        f.deliverRead(0, OLD_HISTORY); // 检查回执入队后再呈现非空历史。
        f.assertReady(OLD_HISTORY, true); // 留存标题、群标记、历史和发送权限。

        f.refresh(); // 请求下一份历史，独立于第一次的成功结果。
        assertEquals(ChatState.Phase.LOADING, f.screen.last().phase()); // 再次刷新也进入加载阶段。
        assertEquals(2, f.source.reads.size()); // 该轮只追加一次真实读取。
        f.deliverRead(1, List.of()); // 空列表不是读取失败，仍须在 UI 队列上处理。
        f.ui.expireAll(); // 推进剩余计时任务，检验旧超时不会覆盖成功结果。
        f.assertReady(List.of(), true); // 空历史替换旧内容，页面仍然就绪。
    }

    @Test // null 表示读取失败，不等同于空历史。
    public void readFailureKeepsHistoryAndRecoversOnRefresh() { // 在已经呈现过历史的情况下模拟读取失败和恢复。
        Fixture f = new Fixture(true); // 提供正常的读取和发送能力。
        f.loadOldHistory(); // 先让控制器拥有一份有效历史。
        f.refresh(); // 发起会返回错误的下一次读取。
        f.deliverRead(1, null); // 检查错误回执也通过 UI 队列生效。
        f.assertReadError(); // 错误不能清除旧历史或开放发送。
        f.send(DRAFT); // 尝试从错误阶段显式发出正文。
        assertTrue(f.source.sends.isEmpty()); // 错误阶段不能触达发送端口。
        f.refresh(); // 用户再次刷新，开始一轮独立的读取。
        f.deliverRead(2, NEW_HISTORY); // 由来源提供恢复后的完整历史。
        f.assertReady(NEW_HISTORY, true); // 新的成功回执替换旧快照并恢复发送能力。
    }

    @Test // 已超时的历史读请求不能抢占后发的请求。
    public void readTimeoutKeepsHistoryAndIgnoresStaleResult() { // 虚拟时钟触发真实控制器注册的定时任务。
        Fixture f = new Fixture(true); // 准备允许发送的控制器，便于核对失败后的禁发状态。
        f.loadOldHistory(); // 让超时发生时页面已有历史可保留。
        f.refresh(); // 故意暂不交付第二次读取的回执。
        f.ui.expireAll(); // 执行实际排入队列的超时任务，不等待真实时间。
        f.assertReadError(); // 读取超时与显式错误一样保留原历史。

        f.refresh(); // 在旧请求已结束后开启新一轮读取。
        int renders = f.screen.snapshots.size(); // 捕获新一轮加载后的绘制次数。
        f.deliverRead(1, List.of()); // 此时才收到过期请求的空历史。
        assertEquals(renders, f.screen.snapshots.size()); // 过期回执不能清空画面，也不能用额外渲染覆盖加载状态。
        assertEquals(ChatState.Phase.LOADING, f.screen.last().phase()); // 下一轮请求仍在等待自己的回执。
        f.deliverRead(2, NEW_HISTORY); // 交付真正属于当前请求的数据。
        f.assertReady(NEW_HISTORY, true); // 当前回执仍可正常完成。
    }

    @Test // 分别核对未就绪、没有发送授权和空文本三种边界。
    public void sendRequiresReadyPermissionAndNonEmptyText() { // 不借助 UI 控件过滤，直接调用控制器入口。
        Fixture blocked = new Fixture(false); // 该会话允许读但不允许发送。
        blocked.loadOldHistory(); // 先达到 READY，隔离权限与阶段两个条件。
        blocked.assertReady(OLD_HISTORY, false); // 界面也必须反映缺少发送授权。
        blocked.send(DRAFT); // 授权关闭时尝试发送有效文本。
        assertTrue(blocked.source.sends.isEmpty()); // 未获授权的动作不会到达来源。

        Fixture allowed = new Fixture(true); // 单独检查已有授权但不满足其他条件的页面。
        allowed.send(DRAFT); // 尚未刷新，不能凭构造时的授权发送。
        allowed.refresh(); // 建立尚未完成的历史请求。
        allowed.send(DRAFT); // 正在加载时仍不接受发送。
        allowed.deliverRead(0, List.of()); // 正常空历史也可以打开输入。
        allowed.assertReady(List.of(), true); // 确认下面的空文本用例在 READY 下执行。
        allowed.send(null); // 缺失文字不是明确的非空输入。
        allowed.send(""); // 长度为零的输入不能触发发送。
        allowed.send(" \t\n "); // 只有空白的输入也不是明确的消息正文。
        assertTrue(allowed.source.sends.isEmpty()); // 所有上述动作都未提交到数据源。
    }

    @Test // 成功路径验证禁止并发、清稿顺序和真实数据源重读。
    public void confirmedSendBlocksParallelActionsAndRendersOnlySourceHistory() { // 待确认阶段故意再发一条并触发刷新。
        Fixture f = new Fixture(true); // 启用可读写会话。
        f.startSend(); // 在有旧历史时提交原始草稿，暂不回执。
        f.send("第二次点击"); // 模拟仍在等待确认时再次点击发送。
        f.refresh(); // 模拟同一时段用户手动刷新。
        assertEquals(1, f.source.sends.size()); // 第二次发送不排队也不提交。
        assertEquals(List.of("read"), f.events); // 忙时不读取，也不提前清稿。
        assertEquals(DRAFT, f.screen.draft); // 回执未到时保留原样草稿。

        f.deliverSend(ChatController.Delivery.CONFIRMED); // 明确成功必须先经 UI 队列才影响页面与来源。
        assertEquals(List.of(DRAFT), f.screen.clears); // 清稿端口只收到一次原封不动的已发送文本。
        assertEquals("", f.screen.draft); // 夹具中的草稿仍相同，因此响应清稿请求。
        assertEquals(List.of("read", "clear", "read"), f.events); // 先清相同草稿，再读取实际历史。
        for (ChatState.Snapshot snapshot : f.screen.snapshots) { // 检查收到下一份历史之前的每一次可见输出。
            assertTrue("真实历史回执之前不得出现合成气泡", snapshot.messages().isEmpty() || OLD_HISTORY.equals(snapshot.messages())); // 只能显示已读旧记录或空列表。
        }
        f.deliverRead(1, NEW_HISTORY); // 由数据源明确提供第二条消息及其真实读取标识。
        f.ui.expireAll(); // 确认结束后推进剩余计时任务，检查没有补发或误超时。
        f.assertReady(NEW_HISTORY, true); // 不额外插入副本，且已结束的发送不再阻塞。
        assertEquals(1, f.source.sends.size()); // 忙时拒绝的第二次点击不能在稍后自动执行。
    }

    @Test // 异步确认只针对发出时的草稿，不针对当前输入框内容。
    public void confirmationLeavesEditedDraftUntouched() { // 用实现明确的屏幕替身验证 clearSent 的精确参数。
        Fixture f = new Fixture(true); // 在有发送授权的页面模拟继续编辑。
        f.startSend(); // 捕获发出时的多行原始文本。
        f.screen.draft = "随后编辑的新草稿"; // 在回执到达前改写输入框。
        f.deliverSend(ChatController.Delivery.CONFIRMED); // 让真实控制器处理成功回执。
        assertEquals(List.of(DRAFT), f.screen.clears); // 控制器不能把新文本或整理后的文本作为清稿依据。
        assertEquals("随后编辑的新草稿", f.screen.draft); // 相等才清除的屏幕替身保留后续编辑。
        assertEquals(2, f.source.reads.size()); // 保留编辑内容不影响确认后的实际历史重读。
    }

    @Test // 明确拒绝不丢草稿，且后续发送必须来自用户。
    public void rejectionPreservesDraftAndAllowsExplicitRetry() { // 把手动重试与任何隐式重发区分开。
        Fixture f = new Fixture(true); // 允许正常发送的页面。
        f.startSend(); // 发出第一次显式发送。
        f.deliverSend(ChatController.Delivery.REJECTED); // 模拟来源明确拒绝此次投递。
        f.ui.expireAll(); // 推进所有计时任务，观察是否藏有重试。
        f.assertDraftKeptWithoutRetry(); // 拒绝不能清稿或以任何方式自动再投递。
        f.send(f.screen.draft); // 由用户用同一份原始草稿明确发起第二次尝试。
        assertEquals(2, f.source.sends.size()); // 允许重试必须表现为真实的第二次端口调用。
        assertEquals(DRAFT, f.source.sends.get(1).text()); // 重试提交的仍是未丢失的原始正文。
    }

    @Test // 不明确的回执触发本页持续禁发，不以重新加载历史解除。
    public void unknownPreservesDraftAndLocksSendingAfterRefresh() { // 验证投递结果为 UNKNOWN 的入口。
        Fixture f = new Fixture(true); // 以初始可发送的会话排除静态权限影响。
        f.startSend(); // 提交一条结果暂不可知的消息。
        f.deliverSend(ChatController.Delivery.UNKNOWN); // 让控制器在 UI 队列收到不确定回执。
        f.assertPageRemainsLocked(); // 先验证回执本身的效果，避免发送超时替它触发禁发而误通过。
        f.ui.expireAll(); // 再推进剩余任务，观察是否延迟重发。
        f.assertDraftKeptWithoutRetry(); // 虚拟时间推进后也不能发出第二次请求或清除草稿。
    }

    @Test // 发送没有回执时走与 UNKNOWN 一致的安全边界。
    public void sendTimeoutPreservesDraftAndRejectsLateConfirmation() { // 完全以控制器实际安排的定时任务触发超时。
        Fixture f = new Fixture(true); // 准备带有旧历史的可发送页面。
        f.startSend(); // 回执暂时不给数据源端口返回。
        f.ui.expireAll(); // 结束这次挂起的发送，不做真实等待。
        f.assertPageRemainsLocked(); // 证明超时后并非仍忙：刷新可完成但发送仍被禁止。
        f.deliverSend(ChatController.Delivery.CONFIRMED); // 投递刚才已超时的旧发送回执。
        f.assertDraftKeptWithoutRetry(); // 迟到的确认不能清掉本页保留的草稿或触发补发。
        f.send(DRAFT); // 再验证旧确认不能解除禁发。
        assertEquals(1, f.source.sends.size()); // 从首次显式发起到关闭之前都只投递这一条。
    }

    @Test // 关闭使已经发出的历史请求失效，即使来源仍然回调。
    public void closeRejectsReadResultArrivingAfterClose() { // 数据源不模拟主动取消，以验证控制器的关闭边界。
        Fixture f = new Fixture(true); // 创建尚未取数的页面。
        f.refresh(); // 开始读取但保留其回执。
        f.controller.close(); // 关闭真实控制器。
        f.ui.runReady(); // 处理关闭当轮已到期的 UI 工作。
        int renders = f.screen.snapshots.size(); // 记录关闭完成后的绘制次数。
        f.deliverRead(0, NEW_HISTORY); // 在关闭完成后才交付实际数据。
        f.ui.expireAll(); // 连同可能仍在队列中的定时任务一起验收。
        assertEquals(renders, f.screen.snapshots.size()); // 回执或定时任务都不能再次呈现关闭的页面。
        assertTrue(f.screen.clears.isEmpty()); // 关闭后的读回执也不能改变输入。
    }

    @Test // 已经进入 UI 队列但尚未执行的确认也不能越过关闭边界。
    public void closeRejectsSendConfirmationAlreadyQueued() { // 让关闭精确发生在回执入队与处理之间。
        Fixture f = new Fixture(true); // 模拟提交后立即退出聊天页。
        f.startSend(); // 先将草稿交给数据源并保持等待状态。
        f.source.sends.get(0).callback().accept(ChatController.Delivery.CONFIRMED); // 确认只入队，不在这一行推进 UI。
        f.controller.close(); // 先于队列消费关闭页面。
        f.ui.expireAll(); // 再尝试执行挂起回执和相关计时任务。
        f.assertDraftKeptWithoutRetry(); // 已关闭的页面不得清稿或补发。
        assertEquals(1, f.source.reads.size()); // 关闭后也不因旧确认再次读取历史。
    }

    private static final class Fixture { // 将真正的控制器与三个可观测端口放在同一测试夹具。
        private final List<String> events = new ArrayList<>(); // 只记录读取与清稿顺序，不记录正文。
        private final HeldSource source = new HeldSource(events); // 记录端口调用，由测试控制所有回执。
        private final ManualUi ui = new ManualUi(); // 以虚拟时钟保存 UI 队列，不启动线程。
        private final RecordingScreen screen = new RecordingScreen(events); // 记录快照并模拟精确清稿条件。
        private final ChatController controller; // 被测对象始终是项目中的实际生产控制器。

        private Fixture(boolean allowSend) { // 让每个测试得到独立会话和独立回执队列。
            controller = new ChatController(TITLE, true, allowSend, source, ui, screen); // 按生产构造契约连接三个端口。
        }

        private void refresh() { // 不假定用户操作入口是否也需要排入 UI 队列。
            controller.refresh(); // 发起真实的控制器刷新入口。
            ui.runReady(); // 执行当前任务，但不使虚拟时间前进。
        }

        private void send(String text) { // 直接驱动控制器，不依赖屏幕替身决定能否输入。
            controller.send(text); // 通过真实发送入口提交测试正文。
            ui.runReady(); // 让已到期工作完成，保留未到期的发送计时器。
        }

        private void deliverRead(int index, List<ChatState.Message> messages) { // 同时检查正常、出错和迟到的读取回执。
            int renders = screen.snapshots.size(); // 记录来源回调发生前的画面次数。
            source.reads.get(index).accept(messages); // 由指定的一次数据源读取提交回执。
            assertEquals("读取回执不能在 UI 队列之外绘制", renders, screen.snapshots.size()); // 回执返回时还未消费 UI 任务。
            ui.runReady(); // 只在明确推进队列之后才允许变更画面。
        }

        private void deliverSend(ChatController.Delivery delivery) { // 通用于三个投递结果和首次发送的迟到确认。
            int renders = screen.snapshots.size(); // 留住回执投递前的绘制次数。
            int clears = screen.clears.size(); // 留住已发生的清稿次数。
            int reads = source.reads.size(); // 留住已发起的读取次数。
            source.sends.get(0).callback().accept(delivery); // 用最初的发送回调交付真实控制器。
            assertEquals("发送回执不能在 UI 队列之外绘制", renders, screen.snapshots.size()); // 任何投递状态都不能同步改画面。
            assertEquals("发送回执不能在 UI 队列之外清稿", clears, screen.clears.size()); // 明确成功也必须等切回 UI。
            assertEquals("发送回执不能先于 UI 处理就重读", reads, source.reads.size()); // 保证重读不抢在清稿之前。
            ui.runReady(); // 允许控制器执行当前到期的回执处理。
        }

        private void loadOldHistory() { // 从真实的刷新入口建立各个用例需要的基线。
            refresh(); // 先注册初次历史回调。
            deliverRead(0, OLD_HISTORY); // 以数据源回执把旧历史交给真实控制器。
            assertEquals(ChatState.Phase.READY, screen.last().phase()); // 确认初始化成功，避免后续断言在错误阶段误通过。
        }

        private void startSend() { // 在有历史且允许发送的情况下发起一次用户操作。
            loadOldHistory(); // 预先让页面进入 READY，避免测试从空白状态提交。
            screen.draft = DRAFT; // 模拟用户输入，不由发送替身预先修改它。
            send(DRAFT); // 从真实发送入口发出一次明确操作。
            assertEquals(1, source.sends.size()); // 必须触及一次真实控制器的来源端口。
            assertEquals(DRAFT, source.sends.get(0).text()); // 发送正文保留每个空格与换行。
        }

        private void assertReady(List<ChatState.Message> messages, boolean canSend) { // 从最新的整个快照验收，而非只看单一字段。
            ChatState.Snapshot shown = screen.last(); // 以真实覆盖到屏幕的快照为准。
            assertEquals(ChatState.Phase.READY, shown.phase()); // 成功回执后必须可展示已确认的历史。
            assertEquals(messages, shown.messages()); // 比较完整消息和顺序，不只比较条数。
            assertEquals(canSend, shown.canSend()); // 同时校验普通就绪、无权限以及不确定投递后的持续禁发。
            assertEquals(TITLE, shown.title()); // 快照持续使用构造时给定的标题。
            assertTrue(shown.group()); // 群聊标记必须透传到页面快照。
        }

        private void assertReadError() { // 验证读取失败或超时后应维持的页面状态。
            ChatState.Snapshot shown = screen.last(); // 读取最后一次实际呈现的状态。
            assertEquals(ChatState.Phase.ERROR, shown.phase()); // 不得误判为成功空历史。
            assertEquals(OLD_HISTORY, shown.messages()); // 已呈现过的历史不能因本次错误丢失。
            assertEquals(false, shown.canSend()); // 加载错误时不得开放发送。
        }

        private void assertDraftKeptWithoutRetry() { // 同时检查草稿内容和端口是否被触及。
            assertEquals(DRAFT, screen.draft); // 原始多行草稿必须完整保留。
            assertTrue(screen.clears.isEmpty()); // 即使清错文本没有改变草稿，也要识别错误清稿调用。
            assertEquals(1, source.sends.size()); // 该阶段只能有最初一次明确发送。
        }

        private void assertPageRemainsLocked() { // 验证不确定投递结束之后仍可刷新，但发送被本页锁定。
            assertDraftKeptWithoutRetry(); // 结果未确定的发送不会清稿或自动重试。
            send(DRAFT); // 即使用户在刷新之前主动重复提交，也不能再次投递。
            assertDraftKeptWithoutRetry(); // 禁发检查不得用清稿来代替。
            int priorReads = source.reads.size(); // 记录当前读取次数，以便定位新的显式请求。
            refresh(); // 发起用户允许的历史刷新，验证发送已不再处于忙碌中。
            assertEquals(priorReads + 1, source.reads.size()); // 刷新必须确实进入数据源。
            deliverRead(priorReads, OLD_HISTORY); // 来源返回有效历史，让页面重新达到 READY。
            assertReady(OLD_HISTORY, false); // 读取成功不解除本页的发送保护。
            send(DRAFT); // 从已重新就绪的页面再次尝试手动发送。
            assertDraftKeptWithoutRetry(); // 确认锁定针对发送，而不是由历史失败造成。
        }
    }

    private static final class HeldSource implements ChatController.Source { // 数据源不模拟业务策略，只保留真实的请求与回调。
        private final List<String> events; // 与屏幕使用同一顺序记录，以核对确认后的先清后读。
        private final List<Consumer<List<ChatState.Message>>> reads = new ArrayList<>(); // 允许按请求编号投递迟到的读取回执。
        private final List<PendingSend> sends = new ArrayList<>(); // 每次发送都单独保存正文和自己的回调。

        private HeldSource(List<String> events) { // 接收当前用例的顺序记录器。
            this.events = events; // 保存共同的记录对象，不复制成另一条时间线。
        }

        @Override // 按实际生产 Source 的读接口进入夹具。
        public void read(Consumer<List<ChatState.Message>> callback) { // 保留回调，允许测试按需要决定何时完成。
            events.add("read"); // 标记数据源有一次实实在在的读取请求。
            reads.add(callback); // 不立即回调，才能区分加载和读取结果。
        }

        @Override // 按实际生产 Source 的发接口进入夹具。
        public void send(String text, Consumer<ChatController.Delivery> callback) { // 只观测控制器向端口提交的内容。
            sends.add(new PendingSend(text, callback)); // 不重试、不合成历史，也不替控制器发布投递状态。
        }
    }

    private record PendingSend(String text, Consumer<ChatController.Delivery> callback) {} // 将原始发送文本与该次回执绑定，避免测试串用回调。

    private static final class RecordingScreen implements ChatController.Screen { // 记录真实渲染输出，不模拟控制器状态迁移。
        private final List<String> events; // 与读取端口共享可验证的动作先后顺序。
        private final List<ChatState.Snapshot> snapshots = new ArrayList<>(); // 留住所有渲染结果，查找一闪而过的合成气泡。
        private final List<String> clears = new ArrayList<>(); // 记录每次清稿收到的精确值，包括未匹配的值。
        private String draft = ""; // 模拟输入框当前内容，与已发送正文分开。

        private RecordingScreen(List<String> events) { // 接收本用例的数据源与屏幕共用记录器。
            this.events = events; // 让读与清稿能够在同一列表中核对顺序。
        }

        @Override // 接收控制器实际发布的完整快照。
        public void render(ChatState.Snapshot snapshot) { // 不修改快照中的任何阶段或消息。
            snapshots.add(snapshot); // 保留每帧输出供断言，而不是只看最后一帧。
        }

        @Override // 按接口约定只清除仍与确认文本完全相等的草稿。
        public void clearSent(String exactText) { // 用精确相等模拟屏幕条件，不假装验证实际 Android 控件。
            events.add("clear"); // 标记清稿相对于后续读取的发生顺序。
            clears.add(exactText); // 保留控制器指定的文本，便于发现截断或改写。
            if (draft.equals(exactText)) draft = ""; // 已经编辑过的草稿不能被旧回执清除。
        }

        private ChatState.Snapshot last() { // 给出控制器最后一次实际绘制的快照。
            assertTrue("控制器应已发布至少一个快照", !snapshots.isEmpty()); // 缺少渲染时给出明确的断言失败。
            return snapshots.get(snapshots.size() - 1); // 总是从真实记录取值，不用替身补造快照。
        }
    }

    private static final class ManualUi implements ChatController.Ui { // 单线程虚拟队列，不依赖设备负载或系统计时。
        private final List<Scheduled> pending = new ArrayList<>(); // 保留入队顺序，相同到期时间按先入先出执行。
        private long now; // 仅由测试主动推进的虚拟毫秒值。
        private int calls; // 统计两个 UI 端口的调用，便于识别构造阶段的隐性副作用。

        @Override // 以生产 Ui 接口安排普通回执和定时任务。
        public void post(Runnable task, long milliseconds) { // 延时为零也必须正常入队，不能当场运行。
            calls++; // 记录每一次排队动作，即使它随后被取消。
            pending.add(new Scheduled(task, now + Math.max(0L, milliseconds))); // 用虚拟时间计算到期点并排在同批任务之后。
        }

        @Override // 响应生产控制器按 Runnable 对象取消定时任务的请求。
        public void cancel(Runnable task) { // 仅移除仍在队列中的同一对象，不替控制器结束请求。
            calls++; // 记录取消动作，构造阶段也不得调用它。
            pending.removeIf(entry -> entry.task() == task); // 按对象身份取消，避免误删其他请求的任务。
        }

        private void runReady() { // 只执行当前虚拟时刻已经到期的 UI 工作。
            for (int steps = 0; steps < 128; steps++) { // 限制单轮步数，防止意外的零延迟自循环拖死 CI。
                Scheduled next = earliest(); // 找到按时间和入队顺序最早应该执行的任务。
                if (next == null || next.due() > now) return; // 没有到期任务时不偷偷推进时钟。
                pending.remove(next); // 执行前从队列移除，允许回调安全追加或取消其他任务。
                next.task().run(); // 真正执行控制器提交到 UI 端口的任务。
            }
            fail("UI 队列在当前虚拟时刻未能收敛"); // 对不断新增当前任务的实现给出明确失败。
        }

        private void expireAll() { // 跳到下一项任务的到期时刻，而不是猜测控制器超时时长。
            for (int steps = 0; steps < 128; steps++) { // 限制推进次数，将反复预约也表现为可重复失败。
                Scheduled next = earliest(); // 从真实排入夹具的任务查找下一个截止点。
                if (next == null) return; // 只有队列无剩余时才结束虚拟时间推进。
                now = Math.max(now, next.due()); // 单调地跳到下一截止点，不调用系统时钟。
                runReady(); // 执行该时刻的所有任务，包括由其排入的零延时任务。
            }
            fail("虚拟时钟推进后仍有定时任务"); // 避免控制器反复重排定时器而让测试挂起。
        }

        private Scheduled earliest() { // 在不修改待执行任务的前提下选出下一项。
            Scheduled earliest = null; // 用空值表示队列尚没有可选任务。
            for (Scheduled candidate : pending) { // 按实际插入顺序扫描任务。
                if (earliest == null || candidate.due() < earliest.due()) earliest = candidate; // 相同截止点保留先入队者。
            }
            return earliest; // 把最早任务交给调用者决定是否推进时间并执行。
        }
    }

    private record Scheduled(Runnable task, long due) {} // 记录真实提交的工作和虚拟截止点，不为控制器生成回执。
}
