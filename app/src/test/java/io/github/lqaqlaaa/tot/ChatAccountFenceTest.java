package io.github.lqaqlaaa.tot; // 与生产账号栅栏同包，直接使用包内绑定入口。

import java.util.ArrayDeque; // 在测试线程里按顺序投递已经捕获的回执。
import java.util.ArrayList; // 记录每次回执在执行时拿到的许可，允许记录空值。
import java.util.Deque; // 将回执入队和执行分开，不依赖系统调度。
import java.util.List; // 保存重复回执的观测结果并核对调用次数。
import java.util.function.Supplier; // 使用与真实账号源及消费者相同的接口。
import org.junit.Test; // 让工程现有的 JUnit 4 任务发现回归用例。
import static org.junit.Assert.assertEquals; // 比较账号值和来源读取次数，不依赖字符串引用。
import static org.junit.Assert.assertFalse; // 核对诊断文本不含账号或来源错误原文。
import static org.junit.Assert.assertNotNull; // 初始不可用也必须返回一个明确拒绝读取的栅栏。
import static org.junit.Assert.assertNull; // 无许可时只能取到空值，不能沿用缓存账号。
import static org.junit.Assert.assertSame; // 核对虚拟机错误是原样传播，不是包装或吞掉。
import static org.junit.Assert.assertThrows; // 把合成虚拟机错误限制在断言内，不触发实际运行环境故障。

public class ChatAccountFenceTest { // 每个场景均绑定真实的生产账号栅栏，只替换账号来源。
    private static final String UID_A = "917400100001"; // 合成首个账号标识，不读取设备中的真实账号。
    private static final String UID_B = "917400100002"; // 用独立的合成标识模拟切换账号。
    private static final String[] BAD_UIDS = {null, "", " \t\n", " " + UID_A, UID_A + "\t"}; // 分别覆盖缺失、空串、全空白、首空白与尾空白。

    @Test // 稳定账号既需要初始快照，也需要在后续每次读取时重新确认。
    public void stableUidIsReadOnceAtBindAndRecheckedOnEveryGet() { // 使用内容相等但来源对象不同的账号标识。
        ActiveUid active = new ActiveUid(UID_A); // 将活动账号设为合成标识。
        Supplier<String> fence = ChatAccountFence.bind(active); // 从实际消费者使用的 Supplier 接口读取生产对象。
        assertEquals(1, active.reads); // 绑定当下必须只取一次账号快照，不能懒到第一个回执才读取。
        assertEquals(UID_A, fence.get()); // 第一次确认许可后返回初始账号的值。
        assertEquals(2, active.reads); // 第一次读取需重新确认，没有直接返回绑定时的缓存。
        active.set(new String(UID_A)); // 模拟来源返回内容相同、引用不同的字符串。
        assertEquals(UID_A, fence.get()); // 字符串对象不同不构成账号变化。
        assertEquals(3, active.reads); // 第二次读取仍然需要一次独立确认。
    }

    @Test // 捕获自旧账号的回执必须在实际执行时重新确认，且相同回执不能复活旧页面。
    public void queuedAndRepeatedReceiptsStayRevokedAfterObservedSwitch() { // 以手动队列模拟回执先入队、后执行，不启动线程。
        ActiveUid active = new ActiveUid(UID_A); // 录制回执时页面属于首个账号。
        Supplier<String> fence = ChatAccountFence.bind(active); // 回执持有页面最初绑定的同一个栅栏。
        Deque<Runnable> waiting = new ArrayDeque<>(); // 明确保留入队与交付之间的操作窗口。
        List<String> observed = new ArrayList<>(); // 保留每次交付时得到的账号许可。
        Runnable receipt = () -> observed.add(fence.get()); // 回执只有执行时才向栅栏取值，不提前缓存账号。
        waiting.addLast(receipt); // 在账号切换前排入第一个迟到回执。
        waiting.addLast(receipt); // 同一个回执再次入队，模拟上游重复交付。

        active.set(UID_B); // 在第一个回执执行前切换账号，不直接调用栅栏。
        waiting.removeFirst().run(); // 让迟到回执成为第一次观察到变化的读取。
        assertNull("旧页不能放行切号后才执行的回执", observed.get(0)); // 不允许返回旧账号或新账号。
        active.set(UID_A); // 在剩余回执执行前恢复到原账号。
        waiting.removeFirst().run(); // 在账号恢复后实际执行重复回执。
        receipt.run(); // 再交付一次，确认永久失效而不只是丢弃了一次回执。
        assertEquals(3, observed.size()); // 三次交付都实际执行了同一个检查。
        assertNull(observed.get(1)); // 切回原账号时第二次交付仍无许可。
        assertNull(observed.get(2)); // 多次读取仍不能解除该页面的失效状态。
        assertEquals(UID_A, ChatAccountFence.bind(active).get()); // 新页面显式重新绑定可以取得新的许可。
        assertNull(fence.get()); // 新绑定也不能重新打开旧页面的栅栏。
    }

    @Test // 初始账号不合法时，后续即使能够读到合法账号也不得补绑定。
    public void initiallyUnavailableUidCannotBecomeUsable() { // 各无效输入都创建新的页面栅栏，互不影响。
        for (String uid : BAD_UIDS) { // 逐项覆盖缺失、空、全空白以及两侧填充。
            ActiveUid active = new ActiveUid(uid); // 将无效读数设置为绑定时的实际输入。
            ChatAccountFence fence = ChatAccountFence.bind(active); // 使用生产入口捕获无效初始快照。
            assertNotNull(fence); // 无效账号返回不可用的对象，而不是空引用。
            assertEquals(1, active.reads); // 初始未就绪也必须已经尝试读取一次。
            assertNull(fence.get()); // 无效输入保持不变时也不能被误判为稳定账号。
            active.set(UID_A); // 模拟数据源随后准备就绪。
            assertNull(fence.get()); // 不允许旧页面在来源恢复时补发许可。
        }
    }

    @Test // 已放行的页面也会被任何实际观察到的无效账号立即且永久收回。
    public void invalidObservedUidPermanentlyRevokesReadyFence() { // 用相同的输入矩阵验证绑定之后的失效路径。
        for (String uid : BAD_UIDS) { // 每种失效原因都从独立的正常绑定开始。
            ActiveUid active = new ActiveUid(UID_A); // 初始来源是合法的合成账号。
            ChatAccountFence fence = ChatAccountFence.bind(active); // 将生产栅栏绑定到合法快照。
            assertEquals(UID_A, fence.get()); // 证明故障发生前页面确实能使用该账号。
            active.set(uid); // 将本轮待观察的无效账号交给来源。
            assertNull(fence.get()); // 无效值不能继续使用此前的有效账号，也不能裁剪后放行。
            active.set(UID_A); // 模拟故障后再次看到同一合法账号。
            assertNull(fence.get()); // 已撤销的许可不能因来源恢复而复活。
        }
    }

    @Test // 单列全角空格，避免只用 ASCII 用例遗漏中文输入里的首尾空白。
    public void ideographicBoundarySpacesAreNotValidUids() { // 让填充空格的输入持续不变，检查格式而不是账号是否变化。
        ChatAccountFence leading = ChatAccountFence.bind(() -> "\u3000" + UID_A); // 绑定前置全角空格的账号字符串。
        ChatAccountFence trailing = ChatAccountFence.bind(() -> UID_A + "\u3000"); // 另行绑定后置全角空格的账号字符串。
        assertNull("首部全角空格不能作为账号内容放行", leading.get()); // 字符串相等也不能让有前置空白的账号通过。
        assertNull("尾部全角空格不能作为账号内容放行", trailing.get()); // 尾空白同样不能绕过账号格式限制。
    }

    @Test // 运行时读取异常在绑定和后续确认时都必须失效，且不能进入诊断。
    public void runtimeFailureAtBindOrReadFailsClosed() { // 用合成异常复现来源暂时不可用。
        String marker = "fixture-runtime-detail-" + UID_A; // 将可识别的合成账号放入故障原文，便于验证不回显。
        assertSourceFailureRevokes(() -> { throw new IllegalStateException(marker); }, marker); // 分别触发绑定前和已绑定后的运行时异常。
    }

    @Test // 连接到不兼容的运行环境时也不能沿用上次账号。
    public void linkageFailureAtBindOrReadFailsClosed() { // 不依赖设备上的实际类加载故障。
        String marker = "fixture-linkage-detail-" + UID_B; // 放置独立的合成异常文本，检查诊断遮蔽。
        assertSourceFailureRevokes(() -> { throw new NoClassDefFoundError(marker); }, marker); // 注入真实 LinkageError 子类，但不触发实际类加载异常。
    }

    @Test // 封闭账号读取不能掩盖不属于可恢复来源故障的虚拟机错误。
    public void virtualMachineErrorPropagatesUnchangedAtBindAndGet() { // 使用手工构造的错误，不消耗真实虚拟机资源。
        InternalError fatal = new InternalError("fixture-vm-error"); // InternalError 属于 VirtualMachineError，不属于 LinkageError。
        Supplier<String> broken = () -> { throw fatal; }; // 固定抛出同一个对象以验证原样传出。
        assertSame(fatal, assertThrows(InternalError.class, () -> ChatAccountFence.bind(broken))); // 绑定不能吞掉或包装虚拟机错误。
        ActiveUid active = new ActiveUid(UID_A); // 先通过合法来源取得生产栅栏。
        ChatAccountFence fence = ChatAccountFence.bind(active); // 绑定成功后再切到故障响应。
        active.response = broken; // 只替换来源，不改变被测栅栏的状态。
        assertSame(fatal, assertThrows(InternalError.class, fence::get)); // 已绑定栅栏的读取也必须传播同一个错误对象。
    }

    @Test // 诊断既不能泄露初始账号，也不能泄露使页面失效的新账号。
    public void defaultDiagnosticOmitsAccountsBeforeAndAfterRevocation() { // 用真实栅栏对象的默认字符串，而不是自造诊断文本。
        ActiveUid active = new ActiveUid(UID_A); // 从首个合成账号开始。
        ChatAccountFence fence = ChatAccountFence.bind(active); // 保留已绑定页面用于输出诊断。
        assertEquals(UID_A, fence.get()); // 保证第一次检查时栅栏确实持有合法账号。
        assertRedacted(fence, UID_A, UID_B); // 有效状态不可把账号写进默认字符串。
        active.set(UID_B); // 模拟切换为另一个账号。
        assertNull(fence.get()); // 先让生产栅栏确实观察到切换并撤销许可。
        assertRedacted(fence, UID_A, UID_B); // 撤销状态也不能保留任何所见账号的可打印文本。
    }

    private static void assertSourceFailureRevokes(Supplier<String> fault, String detail) { // 复用故障前后场景，但实际失效逻辑仍由生产栅栏执行。
        ActiveUid atBind = new ActiveUid(UID_A); // 准备用于初始读取失败的独立来源。
        atBind.response = fault; // 在绑定之前让此来源抛出故障。
        ChatAccountFence neverReady = ChatAccountFence.bind(atBind); // 初次来源异常也必须创建失效对象。
        assertNotNull(neverReady); // 调用方无需用空引用表达初始未就绪。
        assertEquals(1, atBind.reads); // 绑定失败时也只能尝试读取一次。
        atBind.set(UID_A); // 在第一次 get 之前就恢复到正常来源。
        assertNull(neverReady.get()); // 确认失效来自绑定阶段，而不是后来观察到故障。
        assertRedacted(neverReady, UID_A, UID_B, detail); // 初始失败的默认诊断不能保存错误原文。

        ActiveUid atRead = new ActiveUid(UID_A); // 用另一份来源模拟正常页面在运行时遇到故障。
        ChatAccountFence revoked = ChatAccountFence.bind(atRead); // 此次绑定从正常账号快照开始。
        assertEquals(UID_A, revoked.get()); // 证明它在故障前正常允许读取。
        atRead.response = fault; // 让下一次确认抛出当前用例要求的错误。
        assertNull(revoked.get()); // 可恢复的来源错误不能逃出，且栅栏不允许继续使用旧账号。
        assertRedacted(revoked, UID_A, UID_B, detail); // 故障处理后既不能泄露账号也不能回显异常。
        atRead.set(UID_A); // 模拟原账号恢复。
        assertNull(revoked.get()); // 来源恢复不解除旧页面的永久撤销状态。
    }

    private static void assertRedacted(ChatAccountFence fence, String... privateText) { // 不要求固定的默认输出格式，只限制它不披露内容。
        String diagnostic = fence.toString(); // 直接调用生产对象的可打印表示。
        for (String raw : privateText) { // 每项合成账号或故障原文都应排除在诊断之外。
            assertFalse("默认诊断泄露了账号或来源错误原文", diagnostic.contains(raw)); // 失败消息也不拼接被检查的原文。
        }
    }

    private static final class ActiveUid implements Supplier<String> { // 可编排的账号源只提供读数或故障，不实现任何绑定规则。
        private Supplier<String> response; // 当前响应可切换为标识、空值或抛错函数。
        private int reads; // 记录所有实际读取，包括随后抛异常的调用。

        private ActiveUid(String initial) { // 仅准备初始响应，不妨碍测试测量真实绑定读取次数。
            set(initial); // 设好绑定时应该返回的原始字符串。
        }

        private void set(String uid) { // 更换此后读取使用的值，不同步通知栅栏。
            response = () -> uid; // 拒绝与否交给真实栅栏，来源不清理输入值。
        }

        @Override // 通过生产使用的标准 Supplier 接口向栅栏返回活动账号。
        public String get() { // 测试可以观察账号何时真正被查询。
            reads++; // 先计数，确保抛错读取也被准确记录。
            return response.get(); // 原样执行当前脚本，故障和空值都不在替身里处理。
        }
    }
}
