package io.github.lqaqlaaa.tot; // 壁纸只在模块包内暴露读取、保存和进程快照。

import android.content.Context; // 从调用方提供的 TIM 上下文取得宿主持久私有目录。
import java.io.DataInputStream; // 按固定字节序读取版本、编号和反码。
import java.io.DataOutputStream; // 按同一格式写入定长记录。
import java.io.File; // 接收 Android 提供的不备份私有目录。
import java.io.FileOutputStream; // 取暂存文件描述符以同步内容。
import java.io.IOException; // 将读写故障转换为回退值或保存失败。
import java.nio.file.Files; // 在同一目录下建暂存文件并原子替换。
import java.nio.file.LinkOption; // 校验和打开时都拒绝把符号链接当作壁纸文件。
import java.nio.file.NoSuchFileException; // 仅用明确的目标缺失异常识别尚未保存，不把访问失败当作缺失。
import java.nio.file.Path; // 将文件逻辑与 Android 上下文分开，以便 JVM 测试。
import java.nio.file.StandardCopyOption; // 要求原子移动，不降级为删除后复制。
import java.nio.file.attribute.BasicFileAttributes; // 拒绝非普通文件和长度不符的记录。
import java.util.function.Supplier; // 只在未取得进程快照时才解析宿主目录。

/** 宿主私有文件只存壁纸模式；不写主题、总开关或会话数据。 */
final class ChatWallpaperStore { // 外部只用静态接口；进程内共用独立快照。
    private static final String FILE_NAME = "tot-chat-wallpaper.bin"; // 与现有外观偏好分开，避免保存壁纸时覆盖其他字段。
    private static final int FORMAT = 0x54575001; // TWP 与格式版本 1，拒绝错档和未知版本。
    private static final int RECORD_BYTES = 3 * Integer.BYTES; // 版本、稳定编号及其反码恰好三个整数。
    private static final Snapshot PROCESS = new Snapshot(); // 每个进程单独初始化，不持有 Activity 或账号对象。

    private ChatWallpaperStore() {} // 不为界面或聊天创建额外的存储实例。

    static ChatWallpaper current(Context context) { // 首次绑定从宿主私有文件读取，以后直接返回进程快照。
        ChatWallpaper active = PROCESS.active; // 已有值时只做一次 volatile 读取，不解析目录或分配回调。
        return active != null ? active : PROCESS.current(() -> resolve(context)); // 只在尚未初始化时走串行冷读。
    }

    static ChatWallpaper load(Context context) { // 显式打开正式文件，供需要重新核对磁盘的调用方使用。
        return loadFile(resolve(context)); // 缺失或无效返回 THEME；不改变本进程已发布的快照。
    }

    static ChatWallpaper editable(Context context) { // 编辑基线必须来自可信磁盘状态，不使用展示回退或进程快照。
        return editableFile(resolve(context)); // 仅解析宿主私有目标，目录不可用时返回 null 供调用方保留草稿。
    }

    static ChatWallpaper editableFile(Path file) { // JVM 测试与设置页共用可信读取，不创建目录或写入文件。
        if (!hasTarget(file)) return null; // 没有绝对目标及父路径时不能确认尚未保存。
        try { // 把所有访问失败保留为未知状态，只有明确的目标缺失可以采用主题基线。
            Path parent = file.getParent(); // 固定本次需要验证的父目录，不回退到进程工作目录。
            BasicFileAttributes directory = Files.readAttributes(parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); // 先确认直接父路径真实存在且不是链接。
            if (!directory.isDirectory()) return null; // 普通文件、链接和其他节点不能作为可信父目录。
            try { // 将目标属性检查与父目录检查分开，避免把父目录缺失当作未保存。
                Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); // 目标存在则继续严格解析，目录或链接不会被当成缺失。
            } catch (NoSuchFileException absent) { // 仅处理目标属性读取明确报告的缺失，不接收权限或其他 I/O 故障。
                BasicFileAttributes verified = Files.readAttributes(parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); // 再次确认父目录仍有效，排除父目录消失造成的缺失。
                return verified.isDirectory() ? ChatWallpaper.THEME : null; // 只有真实目录下的明确缺失才代表尚未保存的主题基线。
            }
            return readRecord(file); // 复用版本、类型、长度、反码和编号校验，坏记录或中途失败均返回 null。
        } catch (IOException | RuntimeException unreadable) { // 父目录缺失、拒绝访问及提供方故障都不构成可信默认值。
            return null; // 调用方必须保留未知基线，不能因此清除尚未保存的壁纸草稿。
        }
    }

    static boolean save(Context context, ChatWallpaper requested) { // 由设置的明确保存动作调用，不在绘制过程中写入。
        return requested != null && PROCESS.save(resolve(context), requested); // 空模式不是默认值请求，不触碰存储。
    }

    private static Path resolve(Context context) { // 仅接受调用方提供的宿主上下文，不寻找外部或模块独立目录。
        if (context == null) return null; // 没有宿主时不构造相对路径。
        try { // 宿主私有目录暂不可用时保持页面可打开。
            Context app = context.getApplicationContext(); // 优先使用宿主进程的应用上下文，避免窗口级变体。
            File dir = (app != null ? app : context).getNoBackupFilesDir(); // 沿用现有外观配置的不备份私有目录。
            return dir != null && dir.isAbsolute() ? new File(dir, FILE_NAME).toPath() : null; // 只绑定已经解析的绝对私有位置。
        } catch (RuntimeException unavailable) { // 目录不可访问或宿主未就绪，不泄露异常消息或路径。
            return null; // 下一次有有效上下文时仍能冷读。
        }
    }

    static ChatWallpaper loadFile(Path file) { // JVM 测试与 Context 入口共用同一磁盘解析路径。
        ChatWallpaper mode = readRecord(file); // 严格结果先区分合法的 THEME 与无记录。
        return mode == null ? ChatWallpaper.THEME : mode; // 只在展示边界做默认回退，不在写后验收中回退。
    }

    private static boolean hasTarget(Path file) { // 冷读和写入均只允许已选定的绝对文件路径。
        return file != null && file.isAbsolute() && file.getParent() != null; // 拒绝空路径、相对路径与根目录自身。
    }

    private static ChatWallpaper readRecord(Path file) { // 每次独立打开正式记录，不读临时文件或内存替身。
        if (!hasTarget(file)) return null; // 目录未选定时不访问进程当前目录。
        try { // 缺失、权限异常或坏记录对调用方都是未取得可靠值。
            BasicFileAttributes info = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); // 只检查正式文件本身的类型和长度。
            if (!info.isRegularFile() || info.size() != RECORD_BYTES) return null; // 不读目录、链接、截断记录或额外字段。
            try (DataInputStream in = new DataInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) { // 重新打开文件，不跟随被替换成的链接。
                if (in.readInt() != FORMAT) return null; // 仅按固定版本解释后续八个字节。
                int id = in.readInt(); // 读取原始模式编号，不自动规范化未知编号。
                if (in.readInt() != ~id || in.read() != -1) return null; // 检出编号损坏及打开后可见的尾部数据。
                return ChatWallpaper.knownId(id); // 只有合法编号才返回可用于发布的模式。
            }
        } catch (IOException | RuntimeException unreadable) { // 包括中途截断、文件缺失或存储访问被拒绝。
            return null; // 不把默认模式误标成由磁盘成功读回的结果。
        }
    }

    private static boolean replaceRecord(Path file, ChatWallpaper requested) { // 仅处理完整记录的同步与原子替换。
        Path temp = null; // 只追踪本次排他创建、尚未移交的暂存文件。
        try { // 正式文件在换入完整内容前一直保持原状。
            temp = Files.createTempFile(file.getParent(), "tot-chat-wallpaper-", ".tmp"); // 同目录保证暂存记录与正式文件可做原子移动。
            try (FileOutputStream stream = new FileOutputStream(temp.toFile()); DataOutputStream out = new DataOutputStream(stream)) { // 只有输出流正常关闭后才允许替换。
                int id = requested.id(); // 读取稳定编号，不使用枚举位置或界面文案。
                out.writeInt(FORMAT); // 最前面的固定标识区分其他文件与不兼容版本。
                out.writeInt(id); // 唯一保存的配置字段是壁纸模式。
                out.writeInt(~id); // 反码只用于检出意外损坏，不是认证信息。
                out.flush(); // 先提交输出流中的字节，再同步文件描述符。
                stream.getFD().sync(); // 暂存内容同步失败时不得触碰正式文件。
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); // 不支持原子替换时失败，绝不先删旧设置。
            temp = null; // 文件已经移交，不再尝试清理该路径。
            return true; // 只表示替换完成，发布前仍须独立读验。
        } catch (IOException | RuntimeException failed) { // 无法创建、写入、同步或替换时由保存入口返回失败。
            return false; // 不因临时记录存在就宣称已经保存。
        } finally { // 失败时只清理本次暂存文件，不碰正式记录。
            if (temp != null) { // 替换成功后没有需要清理的路径。
                try { // 清理失败不覆盖真实的保存结果。
                    Files.deleteIfExists(temp); // 仅删除自己创建的暂存文件，不扫描私有目录。
                } catch (IOException | RuntimeException ignored) { // 暂存残留不会被当作正式记录读取。
                    // 保留原失败，不在此处误报成功或尝试非原子回退。
                }
            }
        }
    }

    static final class Snapshot { // 与 Context 无关，测试可以使用独立的快照和临时目录。
        private volatile ChatWallpaper active; // 空表示尚未读过有效的私有路径，非空值可无锁用于绘制。

        synchronized ChatWallpaper current(Supplier<Path> locate) { // 首次读盘与保存复核串行，避免冷读覆盖刚保存的值。
            if (active != null) return active; // 并发调用取得锁后重新检查，避免重复访问文件。
            Path file = locate.get(); // 只有冷读需要选择宿主路径，且不长期持有调用方。
            if (!hasTarget(file)) return ChatWallpaper.THEME; // 宿主目录未解析时暂用主题，不锁死后续初始化。
            active = loadFile(file); // 读到合法值则发布该值，否则固定为主题回退，避免滚动反复访问磁盘。
            return active; // 相同进程在下次成功保存前保持此快照。
        }

        synchronized boolean save(Path file, ChatWallpaper requested) { // 将写入、重新读验和发布串为一次进程内事务。
            if (requested == null || !hasTarget(file)) return false; // 未选择或无私有目录时不修改快照和文件。
            if (!replaceRecord(file, requested)) return false; // 原子替换前失败不写入新快照。
            ChatWallpaper actual = readRecord(file); // 必须重新打开正式文件，严格校验而非使用默认回退。
            if (actual != requested) return false; // 替换后未读验成功时保留进程快照；不盲目覆盖磁盘回滚。
            active = actual; // 只发布从磁盘重新解析且与请求一致的模式。
            return true; // 该模式已确认持久化，调用方可以据此刷新自有界面。
        }
    }
}
