package io.github.lqaqlaaa.tot; // 与纯 Java 历史合并实现同包，直接测试生产方法。

import java.util.ArrayList; // 验证生产方法不会修改可变输入。
import java.util.Arrays; // 构造夹杂空消息的异常输入。
import java.util.List; // 为用例建立独立的固定批次。
import org.junit.Test; // 交由主线现有 JUnit 4 云端任务执行。
import static org.junit.Assert.assertEquals; // 比较实际合并的稳定键、内容和顺序。
import static org.junit.Assert.assertSame; // 核验同键更新采用的真实消息对象。

public class TimHistoryMergeTest { // 只测试纯 Java 合并边界，不冒充宿主或真机验证。
    private static final ChatState.Message LOCAL = message("1", "旧文字", 10L, ChatState.Kind.TEXT); // 本地与漫游重叠的可信文字条目。
    private static final ChatState.Message EXTRA = message("2", "本地独有", 20L, ChatState.Kind.TEXT); // 用于检验漫游较少时不会丢失本地。
    private static final ChatState.Message REMOTE = message("3", "漫游新增", 5L, ChatState.Kind.TEXT); // 更早的漫游消息应按时间排到前面。

    @Test // 漫游首屏可能比本地少，合并仍须保留本地独有条目。
    public void smallerRemotePageKeepsLocalOnlyRows() { // 避免按原生替换语义直接丢弃本地数据。
        assertEquals(List.of(LOCAL, EXTRA), TimHistoryMerge.combine(List.of(LOCAL, EXTRA), List.of(LOCAL))); // 两条本地消息都必须存在且不重键。
    }

    @Test // 正常新增应合并为从旧到新的同一份列表。
    public void remoteAdditionsAreSortedWithoutMutatingInputs() { // 同时验证列表复制与时间顺序。
        ArrayList<ChatState.Message> local = new ArrayList<>(List.of(LOCAL, EXTRA)); // 建立可变本地输入以便检查副作用。
        ArrayList<ChatState.Message> remote = new ArrayList<>(List.of(REMOTE)); // 建立独立可变漫游输入。
        assertEquals(List.of(REMOTE, LOCAL, EXTRA), TimHistoryMerge.combine(local, remote)); // 较早的新增只改变结果排序。
        assertEquals(List.of(LOCAL, EXTRA), local); // 合并不会排序或清空本地原列表。
        assertEquals(List.of(REMOTE), remote); // 合并不会消费或改写漫游原列表。
    }

    @Test // 同一真实消息的漫游文字更新应覆盖旧文字而不增加重复行。
    public void matchingKeyUsesRemoteTextUpdate() { // 保留宿主已核实的新正文。
        ChatState.Message update = message("1", "新文字", 10L, ChatState.Kind.TEXT); // 同键、同发送者和方向，只有正文变化。
        assertEquals(List.of(update, EXTRA), TimHistoryMerge.combine(List.of(LOCAL, EXTRA), List.of(update))); // 替换重叠项并保留本地独有项。
    }

    @Test // 漫游只识别为其他格式时，已读本地文字仍可显示。
    public void unsupportedRemoteDoesNotEraseLocalText() { // 未支持格式不能造成已确认正文损失。
        ChatState.Message opaque = message("1", "", 10L, ChatState.Kind.OTHER); // 构造同一消息的未支持格式表示。
        assertSame(LOCAL, TimHistoryMerge.combine(List.of(LOCAL), List.of(opaque)).get(0)); // 保留完整本地文字对象。
    }

    @Test // 漫游提供了可读文字时可以提升本地未支持格式。
    public void remoteTextUpgradesUnsupportedLocal() { // 验证防降级规则不会阻止正常补齐。
        ChatState.Message opaque = message("1", "", 10L, ChatState.Kind.OTHER); // 本地只有未知格式。
        assertSame(LOCAL, TimHistoryMerge.combine(List.of(opaque), List.of(LOCAL)).get(0)); // 漫游真实文字替代未知表示。
    }

    @Test // 成功空漫游也不能擦掉本地首批。
    public void emptyRemoteKeepsEveryLocalRow() { // 结果包含本地并保持真实时间顺序。
        assertEquals(List.of(LOCAL, EXTRA), TimHistoryMerge.combine(List.of(LOCAL, EXTRA), List.of())); // 不以空页代替已有条目。
    }

    @Test // 同秒没有足够精确的次序证据，应保持稳定插入顺序。
    public void equalSecondsKeepLocalThenRemoteOrder() { // 避免按消息键字典序重排真实回调。
        ChatState.Message peer = message("0", "同秒新增", 10L, ChatState.Kind.TEXT); // 消息键更小但属于后加入批次。
        assertEquals(List.of(LOCAL, peer), TimHistoryMerge.combine(List.of(LOCAL), List.of(peer))); // 本地相对次序不被键大小改变。
    }

    @Test(expected = IllegalArgumentException.class) // 同批重键应拒绝，不能静默去重。
    public void duplicateRemoteKeysAreRejected() { // 生产解码和纯合并均坚持同批唯一。
        TimHistoryMerge.combine(List.of(LOCAL), List.of(REMOTE, REMOTE)); // 损坏批次必须抛出固定异常类别。
    }

    @Test(expected = IllegalArgumentException.class) // 即使键重复于本地，发送者冲突也不能采用。
    public void matchingKeyWithDifferentSenderIsRejected() { // 验证稳定键不能掩盖消息归属异常。
        ChatState.Message conflict = new ChatState.Message("1", "other", "", "冲突", 10L, false, ChatState.Kind.TEXT); // 仅测试内构造不同发送者。
        TimHistoryMerge.combine(List.of(LOCAL), List.of(conflict)); // 整次合并失败，输入本地列表仍未变化。
    }

    @Test(expected = NullPointerException.class) // 缺少列表与成功零条不能混淆。
    public void nullRemoteIsNotAnEmptySuccess() { // 桥接失败应在调用方保留本地，不伪造空批次。
        TimHistoryMerge.combine(List.of(LOCAL), null); // 缺失列表在边界明确失败。
    }

    @Test(expected = NullPointerException.class) // 不过滤列表中损坏的消息。
    public void nullRecordRejectsWholeBatch() { // 防止只显示合法子集却漏报损坏。
        TimHistoryMerge.combine(List.of(LOCAL), Arrays.asList(REMOTE, null)); // 包含空条目的批次不得返回结果。
    }

    @Test(expected = UnsupportedOperationException.class) // 结果不受下游消费者的原地修改影响。
    public void returnedSnapshotCannotBeCleared() { // 防止单份最终回执在交付后被清空。
        TimHistoryMerge.combine(List.of(LOCAL), List.of(REMOTE)).clear(); // 标准只读集合应拒绝清空操作。
    }

    @Test // 短于请求数量的一页也没有全会话结束证据。
    public void shortRoamPageRemainsIncompleteAndKeepsLocal() { // 验证桥实际调用的首屏合并契约。
        ChatController.History result = TimHistoryMerge.firstPage(new ChatController.History(List.of(LOCAL, EXTRA), true), List.of(REMOTE)); // 一条漫游与两条本地形成单份部分历史。
        assertEquals(List.of(REMOTE, LOCAL, EXTRA), result.rows()); // 不能用较短漫游页替掉本地独有消息。
        assertEquals(true, result.incomplete()); // 单页成功不能使历史变为全量完成。
    }

    @Test // 满页同样只表明完成本次分页请求。
    public void fullRoamPageDoesNotBecomeWholeHistory() { // 防止以后按固定页大小错误改变完整性标志。
        ArrayList<ChatState.Message> remote = new ArrayList<>(); // 构造互不重键的十五条测试消息。
        for (int index = 0; index < 15; index++) remote.add(message("remote-" + index, "测试条目", index + 1L, ChatState.Kind.TEXT)); // 每条都具有独立稳定键和正时间。
        ChatController.History result = TimHistoryMerge.firstPage(new ChatController.History(List.of(LOCAL), true), remote); // 通过生产首屏合并函数处理满页。
        assertEquals(16, result.rows().size()); // 漫游十五条之外仍保留本地独有条目。
        assertEquals(true, result.incomplete()); // 满页也不能宣称已读完全会话。
    }

    @Test // 远端合法零条不能清空本地或改成完整成功。
    public void emptyRoamPagePreservesLocalAndIncompleteFlag() { // 覆盖首屏合并的空页边界。
        ChatController.History result = TimHistoryMerge.firstPage(new ChatController.History(List.of(LOCAL), true), List.of()); // 向同一生产契约提供真实空集合。
        assertEquals(List.of(LOCAL), result.rows()); // 本地条目保留。
        assertEquals(true, result.incomplete()); // 无结束证据仍须标记不完整。
    }

    @Test(expected = IllegalArgumentException.class) // 已经完整的首批不应再走此续取路径。
    public void completeLocalSnapshotCannotEnterRoamMerge() { // 保护一次首屏继续标志的触发条件。
        TimHistoryMerge.firstPage(new ChatController.History(List.of(LOCAL), false), List.of(REMOTE)); // 错误接线必须明确失败，不能偷偷翻页。
    }

    private enum RoamToken { DONE, GETTING, IMPORTING, FAILED, UNKNOWN } // 仅替代反射提供的状态身份令牌，不伪造宿主接口、消息或计时器。

    private static TimHistoryMerge.RoamStatuses roamStatuses() { // 测试直接实例化生产状态分类器。
        return new TimHistoryMerge.RoamStatuses(RoamToken.DONE, RoamToken.GETTING, RoamToken.IMPORTING, RoamToken.FAILED); // 与运行时 ABI 提供的四项语义逐一对应。
    }

    @Test // 复现 P1：获取和导入过程都不能吞掉同请求后续完成。
    public void progressThenDoneCanClaimAndDeliver() { // 全程使用生产分类器与生产交付闸门。
        TimHistoryMerge.RoamStatuses statuses = roamStatuses(); // 建立明确的四状态映射。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 对应同一个真实请求的闸门。
        assertEquals(false, gate.claimRemote(statuses.classify(0, RoamToken.GETTING))); // 获取过程不占终态权。
        assertEquals(false, gate.claimRemote(statuses.classify(0, RoamToken.IMPORTING))); // 导入过程同样继续等待。
        assertEquals(true, gate.claimRemote(statuses.classify(0, RoamToken.DONE))); // 同一请求后续完成仍能进入解码。
        assertEquals(true, gate.claimDelivery()); // 最终结果可以交付一次。
        assertEquals(false, gate.claimDelivery()); // 重复完成不能再次交付。
    }

    @Test // 非零错误码应优先于随附的过程状态。
    public void explicitFailureTerminatesEvenWithProgressStatus() { // 防止已明确失败仍无谓等到兜底。
        TimHistoryMerge.RoamSignal signal = roamStatuses().classify(7, RoamToken.GETTING); // 构造明确失败与过程枚举同时出现的回执。
        assertEquals(TimHistoryMerge.RoamSignal.FAILURE, signal); // 生产分类器必须判为失败。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 为本轮建立独立闸门。
        assertEquals(true, gate.claimRemote(signal)); // 明确失败可以结束远端处理。
        assertEquals(false, gate.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 失败后不能再消费迟到完成。
        assertEquals(true, gate.claimDelivery()); // 本地兜底结果仍能交付。
    }

    @Test // 归档明确的末态错误可以立即保留本地并结束。
    public void terminalErrorIsARealTerminalSignal() { // 不把末态错误与导入过程混淆。
        assertEquals(TimHistoryMerge.RoamSignal.FAILURE, roamStatuses().classify(0, RoamToken.FAILED)); // 零结果码不覆盖明确的末态错误。
    }

    @Test // 未知状态和缺失结果码不能伪装成完成或提前失败。
    public void unknownAndMalformedStatusLeaveDoneAvailable() { // 同一截止兜底仍可结束这些不可信回执。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 建立仍可等待的真实生产闸门。
        assertEquals(false, gate.claimRemote(roamStatuses().classify(0, RoamToken.UNKNOWN))); // 未知状态不占终态权。
        assertEquals(false, gate.claimRemote(roamStatuses().classify(null, RoamToken.DONE))); // 结果码缺失不能宣称成功。
        assertEquals(true, gate.claimRemote(roamStatuses().classify(0, RoamToken.DONE))); // 后续完整完成回执仍可消费。
    }

    @Test // 完成先提交时，原截止任务不能再交付第二份本地结果。
    public void doneDeliveryBeatsFallbackExactlyOnce() { // 检查完成先赢的确定顺序。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 对应本轮共享交付闸门。
        assertEquals(true, gate.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 完成回执先领取解码权。
        assertEquals(true, gate.claimDelivery()); // 完成结果先提交。
        assertEquals(false, gate.claimDelivery()); // 随后到达的截止兜底不得覆盖。
    }

    @Test // 解码已经开始也不能阻止截止任务保住本地。
    public void fallbackCanWinWhileDoneIsBeingDecoded() { // 检查完成已认领但尚未提交的竞态窗口。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 完成与兜底共享此生产闸门。
        assertEquals(true, gate.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 模拟完成开始解码。
        assertEquals(true, gate.claimDelivery()); // 截止兜底在解码提交前赢得交付。
        assertEquals(false, gate.claimDelivery()); // 已在解码的完成不能晚回填。
    }

    @Test // 截止结果已经交付后，不应再开始迟到完成的解码。
    public void fallbackBeforeDoneRejectsLateCompletion() { // 覆盖兜底先赢的另一种顺序。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 建立本轮闸门。
        assertEquals(true, gate.claimDelivery()); // 截止任务先提交本地。
        assertEquals(false, gate.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 迟到完成不能再领取消息读取权。
    }

    @Test // 新请求退役旧轮后，旧轮既不能解码也不能交付。
    public void retiredAttemptCannotAffectNewAttempt() { // 直接使用生产 retire 和新轮独立实例。
        TimHistoryMerge.RoamGate old = new TimHistoryMerge.RoamGate(); // 旧轮可能已经开始解码。
        assertEquals(true, old.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 建立旧轮正在解码的边界。
        old.retire(); // 与生产新请求替换时执行相同的退役动作。
        TimHistoryMerge.RoamGate next = new TimHistoryMerge.RoamGate(); // 新轮拥有完全独立的许可。
        assertEquals(false, old.claimDelivery()); // 旧轮的在途解码不能回填。
        assertEquals(false, old.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 旧轮晚回执也不能重新认领。
        assertEquals(true, next.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 旧轮退役不损害新轮。
        assertEquals(true, next.claimDelivery()); // 新轮仍能正常交付。
    }

    @Test // 两个真实线程同时争用生产交付闸门，必须恰有一个赢家。
    public void concurrentDoneAndFallbackHaveOneWinner() throws Exception { // 仅验证纯 Java 竞争，不模拟 Android 调度或真实宿主回调。
        TimHistoryMerge.RoamGate gate = new TimHistoryMerge.RoamGate(); // 两个提交方共用生产对象。
        assertEquals(true, gate.claimRemote(TimHistoryMerge.RoamSignal.DONE)); // 允许完成已开始解码而兜底也能竞争。
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2); // 等待两个提交线程均到达起跑点。
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1); // 同时放行，不使用睡眠或轮询。
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2); // 限定两个测试线程并在结束后回收。
        try { // 任一断言失败也会释放等待者并回收线程。
            java.util.concurrent.Callable<Boolean> submit = () -> { // 两个方向都调用生产实际使用的唯一交付方法。
                ready.countDown(); // 通知测试主线程本方向已经就绪。
                if (!go.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("等待并发起点超时"); // 有界等待避免测试挂起。
                return gate.claimDelivery(); // 竞争真实生产闸门，不写测试替身状态机。
            }; // 结束共享的提交动作。
            java.util.concurrent.Future<Boolean> done = pool.submit(submit); // 提交完成方向。
            java.util.concurrent.Future<Boolean> fallback = pool.submit(submit); // 提交截止兜底方向。
            assertEquals(true, ready.await(2, java.util.concurrent.TimeUnit.SECONDS)); // 两个方向都应进入竞争窗口。
            go.countDown(); // 一次性释放两个方向。
            assertEquals(true, done.get(2, java.util.concurrent.TimeUnit.SECONDS) ^ fallback.get(2, java.util.concurrent.TimeUnit.SECONDS)); // 两个结果必须一真一假，不能双交付或都失败。
        } finally { // 即使测试超时也不能残留线程。
            go.countDown(); // 释放尚未开始的等待者。
            pool.shutdownNow(); // 回收仅供本用例创建的两个线程。
            assertEquals(true, pool.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS)); // 有界确认线程已结束。
        }
    }

    @Test(expected = IllegalArgumentException.class) // 错把过程状态绑定成完成时应在映射建立处失败。
    public void aliasingProgressAndDoneStatesIsRejected() { // 防止 ABI 常量接线错误被分类器悄悄接受。
        new TimHistoryMerge.RoamStatuses(RoamToken.DONE, RoamToken.DONE, RoamToken.IMPORTING, RoamToken.FAILED); // 完成和获取过程不得使用同一身份令牌。
    }

    private static ChatState.Message message(String key, String body, long seconds, ChatState.Kind kind) { // 用固定非私人测试身份建立消息。
        return new ChatState.Message(key, "peer", "", body, seconds, false, kind); // 生产模型仍参与时间和空字段归一化。
    }
}
