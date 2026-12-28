package io.github.lqaqlaaa.tot; // 在同包测试固定接口和与 Android 解耦的文件逻辑。

import static org.junit.Assert.assertArrayEquals; // 对照实际文件字节，验证只保存模式记录。
import static org.junit.Assert.assertEquals; // 断言稳定编号、底色和临时文件数量。
import static org.junit.Assert.assertFalse; // 检查无效保存不报告成功。
import static org.junit.Assert.assertNull; // 验证严格解析不会把坏数据等同于真实默认记录。
import static org.junit.Assert.assertSame; // 用枚举身份核对当前、保存和冷读结果。
import static org.junit.Assert.assertTrue; // 验证合法写入、目录保留及模式名称。

import java.io.IOException; // 测试遇到真正文件错误时让 JUnit 报告。
import java.nio.ByteBuffer; // 独立构造固定字节序的合法及损坏记录。
import java.nio.file.Files; // 在 JUnit 临时目录使用实际文件系统而非磁盘替身。
import java.nio.file.Path; // 直接调用无 Android 运行时依赖的快照逻辑。
import java.util.Arrays; // 生成截断与带尾部数据的不同长度样本。
import java.util.HashSet; // 检查所有选项的编号和名称不重复。
import java.util.Set; // 分别收集可见名称和持久编号。
import java.util.stream.Stream; // 用可关闭的目录遍历检查本次暂存清理结果。
import org.junit.Rule; // 让每个测试获得独立的目录生命周期。
import org.junit.Test; // 使用项目已有 JUnit 4，不调用 Android 图形方法。
import org.junit.rules.TemporaryFolder; // 测试结束由 JUnit 清除测试目录及文件。

public final class ChatWallpaperTest { // 仅测试文件契约与纯计算，不声称真机画面已验收。
    private static final int FORMAT_V1 = 0x54575001; // 固定独立期望，生产格式意外改变时测试会报错。

    @Rule // 测试记录只写入运行器分配的临时目录。
    public final TemporaryFolder temp = new TemporaryFolder(); // 每个测试保有独立的快照和文件，不影响真实宿主。

    @Test // 钉住已有持久编号，同时检查未来新增选项是否重复。
    public void stableIdsAndLabels() { // 固定 ID 不等于固定枚举排列顺序。
        assertEquals(0, ChatWallpaper.THEME.id()); // 首次使用的主题编号保持为零。
        assertEquals(1, ChatWallpaper.SOLID.id()); // 固定岩青纯色的记录编号。
        assertEquals(2, ChatWallpaper.GRADIENT.id()); // 固定静态渐变的记录编号。
        assertEquals(3, ChatWallpaper.PATTERN.id()); // 固定原创图案的记录编号。
        assertEquals(4, ChatWallpaper.SAND.id()); // 固定暖沙纯色的记录编号。
        Set<Integer> ids = new HashSet<>(); // 收集所有已发放编号，避免新人覆盖旧值。
        Set<String> labels = new HashSet<>(); // 收集可见名称，确保各选项能在面板中区分。
        for (ChatWallpaper mode : ChatWallpaper.values()) { // 每个可见设置都必须能够准确持久化。
            assertTrue(ids.add(mode.id())); // 同一编号不可映射到第二个模式。
            assertTrue(!mode.label().trim().isEmpty() && labels.add(mode.label())); // 拒绝空名称和重名。
            assertSame(mode, ChatWallpaper.fromId(mode.id())); // 在公开解析路径确认往返一致。
            assertSame(mode, ChatWallpaper.knownId(mode.id())); // 严格解析也必须认出全部已发放编号。
        }
    }

    @Test // 同时断言可展示回退与严格读验的差别。
    public void unknownIdsAreNotVerifiedTheme() { // 坏记录绝不能凭回退值让保存默认项误报成功。
        for (int id : new int[]{-1, Integer.MIN_VALUE, Integer.MAX_VALUE}) { // 检查负值和整数范围边界。
            assertSame(ChatWallpaper.THEME, ChatWallpaper.fromId(id)); // 展示可安全回到经典主题。
            assertNull(ChatWallpaper.knownId(id)); // 文件读验明确拒绝未知编号。
        }
        assertSame(ChatWallpaper.THEME, ChatWallpaper.knownId(0)); // 真正写入的零号配置仍是合法模式。
    }

    @Test // 锁住 THEME 的 P2 兼容行为，不在 JVM 构造 Android Drawable。
    public void followsExistingLightAndDarkColors() { // 仅执行工厂使用的纯颜色选择函数。
        assertEquals(0xFFD6E4E8, ChatWallpaperDrawable.themeColor(false)); // 浅色继续使用旧自绘页底色。
        assertEquals(0xFF17212B, ChatWallpaperDrawable.themeColor(true)); // 深色继续使用旧自绘页底色。
    }

    @Test // 验证每种模式都能真实落盘，下一次打开可解析一致。
    public void savesAndReadsEveryMode() throws IOException { // 循环也覆盖多次原子替换现有正式文件。
        Path file = temp.getRoot().toPath().resolve("wallpaper.bin"); // 记录位于本测试目录，不访问 TIM。
        ChatWallpaperStore.Snapshot state = new ChatWallpaperStore.Snapshot(); // 独立模拟当前进程快照。
        for (ChatWallpaper mode : ChatWallpaper.values()) { // 包括编号为零的显式恢复默认请求。
            assertTrue(state.save(file, mode)); // 成功必须包含写盘、重新打开、解析和比较。
            assertArrayEquals(record(FORMAT_V1, mode.id(), ~mode.id()), Files.readAllBytes(file)); // 检查正式文件只有约定的三个整数。
            assertSame(mode, ChatWallpaperStore.loadFile(file)); // 独立显式读盘确认刚才写入的模式。
            assertSame(mode, state.current(ChatWallpaperTest::unexpectedLookup)); // 发布后不再次查找磁盘路径。
            assertSame(mode, new ChatWallpaperStore.Snapshot().current(() -> file)); // 模拟下一次启动从正式文件取值。
        }
    }

    @Test // 明确分开运行快照、显式读盘和之后的成功保存。
    public void currentCachesAndExplicitReadDoesNotPublish() { // 单次冷读以后，文件变化不会隐式改变聊天背景。
        Path file = temp.getRoot().toPath().resolve("wallpaper.bin"); // 两个测试快照共用同一个正式记录。
        ChatWallpaperStore.Snapshot writer = new ChatWallpaperStore.Snapshot(); // 模拟另一个独立进程修改文件。
        ChatWallpaperStore.Snapshot reader = new ChatWallpaperStore.Snapshot(); // 代表已经打开聊天的进程。
        assertTrue(writer.save(file, ChatWallpaper.GRADIENT)); // 先提供非默认记录，证明冷读实际取值。
        assertSame(ChatWallpaper.GRADIENT, reader.current(() -> file)); // 读者第一次打开时采用文件记录。
        assertTrue(writer.save(file, ChatWallpaper.PATTERN)); // 改动正式记录使两个数据来源不同。
        assertSame(ChatWallpaper.PATTERN, ChatWallpaperStore.loadFile(file)); // 显式打开可以取到新的磁盘选择。
        assertSame(ChatWallpaper.GRADIENT, reader.current(ChatWallpaperTest::unexpectedLookup)); // 旧进程仍用快照，不跟随读盘偷偷换背景。
        assertTrue(reader.save(file, ChatWallpaper.SAND)); // 读者主动保存并重新读验以后可发布更新。
        assertSame(ChatWallpaper.SAND, reader.current(ChatWallpaperTest::unexpectedLookup)); // 保存发布后无需再次访问磁盘。
    }

    @Test // 没有路径和没有记录是两种不同的初始化情形。
    public void missingDoesNotReadAgainButUnavailableCanRetry() { // 启动暂不具备上下文也可以稍后读取真实设置。
        Path file = temp.getRoot().toPath().resolve("not-created.bin"); // 指向尚未写入的正式路径。
        ChatWallpaperStore.Snapshot missing = new ChatWallpaperStore.Snapshot(); // 已有合法路径但尚无保存记录。
        ChatWallpaperStore.Snapshot unavailable = new ChatWallpaperStore.Snapshot(); // 初次启动没有可用路径。
        assertSame(ChatWallpaper.THEME, missing.current(() -> file)); // 新用户看到未更改的主题底色。
        assertSame(ChatWallpaper.THEME, unavailable.current(() -> null)); // 空路径只临时展示默认颜色。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.load(null)); // Context 入口缺少宿主时不给出虚假记录。
        assertFalse(ChatWallpaperStore.save(null, ChatWallpaper.SAND)); // 无宿主不允许保存至其他位置。
        assertTrue(new ChatWallpaperStore.Snapshot().save(file, ChatWallpaper.SOLID)); // 利用真实保存令文件变为可用。
        assertSame(ChatWallpaper.THEME, missing.current(ChatWallpaperTest::unexpectedLookup)); // 缺失已固定回退，不在之后反复尝试冷读。
        assertSame(ChatWallpaper.SOLID, unavailable.current(() -> file)); // 初次没有路径时不会阻止现在完成初始化。
    }

    @Test // 将损坏文件真实写入并走严格的磁盘解析分支。
    public void malformedRecordsFallBackToTheme() throws IOException { // 包括版本不符、缺字节、额外字节及坏编号。
        Path file = temp.getRoot().toPath().resolve("wallpaper.bin"); // 每个样本覆盖同一个测试记录，不触碰工程文件。
        byte[] valid = record(FORMAT_V1, 3, ~3); // 手写非默认的正确记录，确保损坏案例不是天然默认项。
        assertFallback(file, new byte[0]); // 拒绝空文件。
        assertFallback(file, Arrays.copyOf(valid, valid.length - 1)); // 拒绝截断记录。
        assertFallback(file, Arrays.copyOf(valid, valid.length + 1)); // 拒绝附加字节的记录。
        assertFallback(file, record(0x54575002, 3, ~3)); // 不把未来版本读成当前版本。
        assertFallback(file, record(FORMAT_V1, 3, ~4)); // 编号与其反码不对应即视为损坏。
        assertFallback(file, record(FORMAT_V1, -1, ~(-1))); // 格式和反码正确也不得接受未知编号。
        assertTrue(new ChatWallpaperStore.Snapshot().save(file, ChatWallpaper.THEME)); // 显式保存仍能原子替换损坏记录。
        assertArrayEquals(record(FORMAT_V1, 0, ~0), Files.readAllBytes(file)); // 确认回到默认项是有效写入而非展示回退。
    }

    @Test // 制造实际替换失败，既不发布新模式也不破坏其他内容。
    public void failedReplacementPreservesSnapshotAndCleansTempFile() throws IOException { // 用非空目录占位，不依赖运行者是否有管理员权限。
        Path root = temp.getRoot().toPath(); // 目录需独立，便于统计暂存清理后的条目。
        Path real = root.resolve("wallpaper.bin"); // 正确记录用于证明已有文件不会受错误保存影响。
        Path blocked = Files.createDirectory(root.resolve("blocked")); // 此位置不能用文件原子替换。
        Path marker = Files.write(blocked.resolve("keep"), new byte[]{42}); // 保证占位目录非空，并标记其原有内容。
        ChatWallpaperStore.Snapshot state = new ChatWallpaperStore.Snapshot(); // 准备已发布且非默认的快照。
        assertTrue(state.save(real, ChatWallpaper.SOLID)); // 首次成功保存提供前值。
        byte[] before = Files.readAllBytes(real); // 捕获合法持久文件的真实旧内容。
        assertFalse(state.save(real, null)); // 无模式请求不得覆盖现有记录。
        assertFalse(state.save(blocked, ChatWallpaper.PATTERN)); // 移动失败后不能把草稿当作已发布。
        assertSame(ChatWallpaper.SOLID, state.current(ChatWallpaperTest::unexpectedLookup)); // 失败后当前进程仍保留原值。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.loadFile(blocked)); // 目录不是合法记录，显式读取安全回退。
        assertArrayEquals(before, Files.readAllBytes(real)); // 当前有效配置文件未被错误保存影响。
        assertArrayEquals(new byte[]{42}, Files.readAllBytes(marker)); // 占位目标及其内容没有被删除或覆盖。
        try (Stream<Path> children = Files.list(root)) { // 核查真实目录，不依赖保存返回值判断清理。
            assertEquals(2L, children.count()); // 只应剩正式文件与占位目录，没有本次遗留的 .tmp。
        }
    }

    private static Path unexpectedLookup() { // 用作已发布快照的目录回调，确保回调不再被调用。
        throw new AssertionError("已发布的快照不应再次解析路径"); // 若发生额外读盘流程让用例直接失败。
    }

    private static byte[] record(int format, int id, int inverse) { // 独立生成测试记录，不调用生产写入器。
        return ByteBuffer.allocate(12).putInt(format).putInt(id).putInt(inverse).array(); // 依序写入版本、编号和反码三项。
    }

    private static void assertFallback(Path file, byte[] malformed) throws IOException { // 让不同坏样本共用真正的读盘断言。
        Files.write(file, malformed); // 实际替换测试文件内容，不模拟解析器的返回值。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.loadFile(file)); // 无效输入不可影响经典默认展示。
    }
}
