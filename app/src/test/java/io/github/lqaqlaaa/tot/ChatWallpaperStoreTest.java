package io.github.lqaqlaaa.tot; // 在存储同包验证编辑基线，测试不接触真实宿主目录。

import static org.junit.Assert.assertArrayEquals; // 核对读取失败不会修改原始测试记录。
import static org.junit.Assert.assertEquals; // 核对缺失读取没有创建文件或暂存记录。
import static org.junit.Assert.assertNull; // 区分未知基线与真实的 THEME 模式。
import static org.junit.Assert.assertSame; // 使用枚举身份核对合法模式和展示回退。

import java.io.IOException; // 让实际临时文件操作失败时直接报告测试错误。
import java.nio.ByteBuffer; // 独立构造版本、编号和反码，不用生产保存器生成预期样本。
import java.nio.file.Files; // 使用运行器临时目录中的真实文件、目录和符号链接。
import java.nio.file.Path; // 调用与 Android 上下文分离的可信读取接口。
import java.nio.file.Paths; // 构造必须拒绝的相对路径，不访问工作目录。
import java.util.Arrays; // 从合法样本构造截断和多余字节记录。
import java.util.stream.Stream; // 关闭目录遍历资源后核对读取没有写入副作用。
import org.junit.Rule; // 沿用项目已有的 JUnit 4 临时资源生命周期。
import org.junit.Test; // 将实际文件回归交给现有 JUnit 运行器。
import org.junit.rules.TemporaryFolder; // 每个用例独立创建和清理测试目录。

public final class ChatWallpaperStoreTest { // 仅补充可信读取回归，保留既有 ChatWallpaperTest。
    private static final int FORMAT_V1 = 0x54575001; // 独立固定持久格式，生产格式错误变化时不能跟着通过。

    @Rule // 测试只在运行器分配的目录内创建样本。
    public final TemporaryFolder temp = new TemporaryFolder(); // 不使用 Context 或真实 TIM 存储目录。

    @Test // 有效的零号记录与全部非默认记录都必须返回真实模式。
    public void validRecordsRemainEditableIncludingTheme() throws IOException { // 防止实现把所有读取都回退为主题。
        Path file = temp.getRoot().toPath().resolve("wallpaper.bin"); // 每次覆盖本用例自己的正式样本。
        for (ChatWallpaper mode : ChatWallpaper.values()) { // 显式覆盖 THEME 及所有已知持久编号。
            Files.write(file, record(FORMAT_V1, mode.id(), ~mode.id())); // 手写完整有效记录，不依赖生产保存成功。
            assertSame(mode, ChatWallpaperStore.editableFile(file)); // 编辑读取必须取得本次真实模式，不能使用旧快照。
            assertSame(mode, ChatWallpaperStore.loadFile(file)); // 新入口不改变旧展示入口的合法记录行为。
        }
    }

    @Test // 只有父目录真实存在而目标尚未创建时才接受默认编辑基线。
    public void missingRecordInExistingParentIsEditableTheme() throws IOException { // 同时约束可信读取不能写入默认记录。
        Path root = temp.getRoot().toPath(); // TemporaryFolder 已真实创建该父目录。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.editableFile(root.resolve("not-created.bin"))); // 该文件从未创建，应由明确缺失分支返回主题。
        try (Stream<Path> children = Files.list(root)) { // 实际检查目录内容，不把接口返回值当成无副作用证明。
            assertEquals(0L, children.count()); // 可信读取不得创建正式文件、目录或暂存文件。
        }
    }

    @Test // 坏记录的展示回退不能作为可清除待保存草稿的可信基线。
    public void malformedRecordsAreUneditableWhileDisplayStillFallsBack() throws IOException { // 覆盖格式、完整性和模式编号的独立拒绝条件。
        Path file = temp.getRoot().toPath().resolve("wallpaper.bin"); // 所有样本均落入真实临时文件。
        byte[] valid = record(FORMAT_V1, 3, ~3); // 选非默认模式，避免正确样本本身就是默认值。
        assertUneditable(file, new byte[0]); // 空文件不是尚未保存的缺失目标。
        assertUneditable(file, Arrays.copyOf(valid, valid.length - 1)); // 截断记录必须保留未知基线。
        assertUneditable(file, Arrays.copyOf(valid, valid.length + 1)); // 附加字节不能被忽略后接受。
        assertUneditable(file, record(0x54575002, 3, ~3)); // 未知版本不能按当前协议解释。
        assertUneditable(file, record(FORMAT_V1, 3, ~4)); // 编号与反码不匹配必须拒绝。
        assertUneditable(file, record(FORMAT_V1, 99, ~99)); // 完整但未分配的正编号不能回退成可信主题。
        assertUneditable(file, record(FORMAT_V1, -1, ~(-1))); // 负编号同样不能当作合法默认值。
    }

    @Test // 目录占据正式记录路径时不得被视为没有保存过。
    public void directoryTargetIsNotEditable() throws IOException { // 使用真实目录触发普通文件类型检查。
        Path directory = Files.createDirectory(temp.getRoot().toPath().resolve("wallpaper.bin")); // 只在临时目录内制造占位目标。
        assertNull(ChatWallpaperStore.editableFile(directory)); // 目录不是缺失文件，也没有可用于编辑的模式。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.loadFile(directory)); // 旧展示入口继续安全回退。
    }

    @Test // 没有选定绝对文件目标时保持未知，不能凭主题回退清理草稿。
    public void nullRelativeAndRootTargetsAreUneditable() { // 各分支都应在访问文件内容前被拒绝。
        assertNull(ChatWallpaperStore.editable(null)); // Context 尚不可用时没有可信宿主目录。
        assertNull(ChatWallpaperStore.editableFile(null)); // 未绑定文件不等于文件真实缺失。
        assertNull(ChatWallpaperStore.editableFile(Paths.get("wallpaper.bin"))); // 相对路径不能落到测试进程的工作目录。
        assertNull(ChatWallpaperStore.editableFile(temp.getRoot().toPath().getRoot())); // 文件系统根没有父目录，不能成为记录目标。
    }

    @Test // 目标的缺失必须与父目录不存在或类型错误分开处理。
    public void missingOrNonDirectoryParentIsUneditable() throws IOException { // 防止把所有 NoSuchFileException 都当成首次保存。
        Path root = temp.getRoot().toPath(); // 在已创建的隔离目录下组合两类无效父路径。
        assertNull(ChatWallpaperStore.editableFile(root.resolve("absent-parent").resolve("wallpaper.bin"))); // 没有真实父目录时不能确认有效编辑位置。
        Path regularParent = Files.write(root.resolve("parent-file"), new byte[]{1}); // 真实普通文件不能充当父目录。
        assertNull(ChatWallpaperStore.editableFile(regularParent.resolve("wallpaper.bin"))); // 非目录父路径的 I/O 失败不能转换为默认基线。
    }

    @Test // 目标链接和父目录链接均不得取得可信编辑基线。
    public void symbolicLinksAreUneditableEvenWhenDangling() throws IOException { // 使用实际符号链接，避免用替身掩盖跟随行为。
        Path root = temp.getRoot().toPath(); // 所有链接及其目标都限制在本用例临时目录内。
        Path real = Files.write(root.resolve("real.bin"), record(FORMAT_V1, 0, ~0)); // 提供真实的 THEME 记录，防止仅凭内容拒绝链接。
        Path linked = Files.createSymbolicLink(root.resolve("record-link"), real); // 创建指向有效记录的目标链接。
        assertNull(ChatWallpaperStore.editableFile(linked)); // 即使链接指向合法主题，也不能把链接当正式记录。
        Path dangling = Files.createSymbolicLink(root.resolve("dangling-link"), root.resolve("absent.bin")); // 链接节点本身存在，但被指向文件缺失。
        assertNull(ChatWallpaperStore.editableFile(dangling)); // 不得跟随悬空链接后把缺失误当首次使用。
        Path parent = Files.createDirectory(root.resolve("real-parent")); // 为父目录链接提供真实且为空的目录目标。
        Path linkedParent = Files.createSymbolicLink(root.resolve("parent-link"), parent); // 指向已有目录也不能提升为可信父路径。
        assertNull(ChatWallpaperStore.editableFile(linkedParent.resolve("absent.bin"))); // 拒绝链接父目录下看似正常的目标缺失。
    }

    private static byte[] record(int format, int id, int inverse) { // 沿用既有测试的独立三整数样本布局。
        return ByteBuffer.allocate(12).putInt(format).putInt(id).putInt(inverse).array(); // 按固定大端字节序生成恰好十二字节，不调用生产写入器。
    }

    private static void assertUneditable(Path file, byte[] malformed) throws IOException { // 对每个坏样本同时检查新旧读取合同。
        Files.write(file, malformed); // 将本次样本真实写入隔离文件，不模拟读取结果。
        assertNull(ChatWallpaperStore.editableFile(file)); // 未知编辑基线必须保留为 null，不能回退成 THEME。
        assertSame(ChatWallpaper.THEME, ChatWallpaperStore.loadFile(file)); // 展示入口仍按旧合同提供主题回退。
        assertArrayEquals(malformed, Files.readAllBytes(file)); // 两次读取均不得修复、覆盖或删除坏记录。
    }
}
