package io.github.lqaqlaaa.tot; // 正式启动、面板和独立 JVM 使用同一套文件处理逻辑。

import java.io.DataInputStream; // 逐项读取定长整数，截断时不会获得伪造的零值。
import java.io.DataOutputStream; // 用固定字节序输出字段和逐项校验值。
import java.io.EOFException; // 将不完整的记录与一般读取错误区分开。
import java.io.File; // 接收启动时已选定的绝对文件名。
import java.io.FileOutputStream; // 在替换前通过文件描述符同步暂存内容。
import java.io.IOException; // 识别系统拒绝或中断的读写操作。
import java.nio.file.Files; // 使用 Android 8 起提供的文件检查与原子移动。
import java.nio.file.LinkOption; // 不将链接误作模块的普通配置文件。
import java.nio.file.NoSuchFileException; // 仅正式文件确实缺失时查询旧版偏好。
import java.nio.file.StandardCopyOption; // 禁止降级为先删旧文件再复制。
import java.nio.file.attribute.BasicFileAttributes; // 区分目录、普通文件和访问失败。
import java.util.Arrays; // 比较全部七项，包括零值和带符号的颜色。
import java.util.Map; // 只转换旧版模块专属的键值快照。
import java.util.function.Supplier; // 延迟取得旧值，正常读写不再调用宿主偏好接口。

final class AppearanceStore { // 正式文件只含格式标识和七对整数，不存宿主业务数据。
    private static final int FORMAT = 0x544F5401; // TOT 和格式版本 1，防止把其他内容解释成开关。
    private static final String[] KEYS = {TotConfig.ENABLED, "theme", "incoming", "outgoing", "radius", "clock", "size"}; // 固定旧键与新字段的对应顺序。
    private final File file; // 宿主目录不可用时留空，绝不写相对路径。
    private final Supplier<Map<String, ?>> legacy; // 只在没有正式文件时访问 0.3.0 的专用偏好。

    enum Status { // 来源和结果分开表达，避免把默认值当成读盘成功。
        FILE, MISSING, LEGACY, PARTIAL, CORRUPT, READ_FAILED, WRITE_FAILED, VERIFY_FAILED, UNAVAILABLE // 只有 FILE 可报告正式文件完整可用。
    }

    static final class Result { // 把同一次操作的状态和不可变快照一并传给调用方。
        final Status status; // 供启动、表单及测试区分具体阶段。
        final Appearance value; // 即使出错也给出安全的展示值，保存失败时不会发布它。

        private Result(Status status, Appearance value) { // 统一封装读取来源或失败原因。
            this.status = status; // 固定本次操作的结论。
            this.value = value; // 文件成功时只保留重新解析出的对象。
        }

        boolean verified() { // 旧值和局部回退都不能充当写后校验凭据。
            return status == Status.FILE; // 保存时另需与七项请求完全一致才返回这一状态。
        }

        String description() { // 面板和运行日志共用诊断，不暴露路径、配置原文或异常消息。
            String state = value.enabled ? "开启" : "关闭"; // 仅输出排查本次问题所需的总开关状态。
            return switch (status) { // 各失败分支不声称已经写入或已经生效。
                case FILE -> "已从文件核对七项，下次启动：" + state + "。"; // 明确读回的开关而不是当前聊天效果。
                case MISSING -> "尚无保存记录，默认关闭。"; // 首次打开不冒充读取失败。
                case LEGACY -> "读取到旧版设置：" + state + "。保存后改用新文件。"; // 兼容但不自动重写用户的旧配置。
                case PARTIAL -> "部分设置无效，已逐项恢复默认，总开关：" + state + "。请检查后保存。"; // 显示其余可用项。
                case CORRUPT -> "配置文件不完整或格式不符，按关闭处理。请检查后重新保存。"; // 新文件损坏时不能复活旧开关。
                case READ_FAILED -> "无法读取配置，未确认已保存的值。请检查存储后重试。"; // 未知不等于明确关闭。
                case WRITE_FAILED -> "无法写入或替换配置，请检查存储空间后重试。"; // 不引导使用未写入的草稿重启。
                case VERIFY_FAILED -> "替换后未能核对全部设置，请重新打开面板检查。"; // 已替换但可能无法读取，不能承诺已回滚。
                case UNAVAILABLE -> "TIM 私有目录不可用，无法确认配置。"; // 不切换到第二个不一致的位置。
            };
        }
    }

    AppearanceStore(File target, Supplier<Map<String, ?>> legacy) { // 由启动入口绑定一次，保存时不再询问 Activity。
        file = target != null && target.isAbsolute() ? target : null; // 拒绝把缺失的宿主目录解释为当前工作目录。
        this.legacy = legacy; // 只有明确的缺失分支才会取旧快照。
    }

    private static Result failed(Status status) { // 构造未能得到可靠记录的结果。
        return new Result(status, Appearance.defaults()); // 启动失败默认关闭，面板仍有合法的编辑起点。
    }

    private static int[] fields(Appearance a) { // 将开关、主题、收发色、圆角、时间、尺寸统一排序。
        return new int[]{a.enabled ? 1 : 0, a.theme, a.incoming, a.outgoing, a.radius, a.clock, a.size}; // 写入和比较都使用同一份契约。
    }

    private static Result decoded(int[] raw, boolean partial, Status source) { // 新旧格式共用原有的范围和颜色校验。
        Appearance value = new Appearance(raw[0] == 1, raw[1], raw[2], raw[3], raw[4], raw[5], raw[6]); // 非明确开启值一律关闭，其他项独立处理。
        boolean changed = partial || !Arrays.equals(raw, fields(value)); // 即便校验对完整也要标出越界值被规范化的情况。
        return new Result(changed ? Status.PARTIAL : source, value); // 允许其余有效字段生效，但不宣称全量一致。
    }

    private Result readLegacy() { // 不调用逐键强转的 getInt，防止某个旧值类型错误清掉总开关。
        if (legacy == null) return failed(Status.MISSING); // 无旧版入口时保留初次使用的默认配置。
        Map<String, ?> map = legacy.get(); // 只访问本模块旧偏好快照，获取失败交给外层报告。
        if (map == null) return failed(Status.READ_FAILED); // 无快照不能证明旧配置为空。
        if (map.isEmpty()) return failed(Status.MISSING); // 空偏好不伪装为已迁移。
        int[] raw = fields(Appearance.defaults()); // 没有写过的字段沿用默认值。
        boolean partial = false; // 记录旧字段的局部异常，不丢弃好值。
        for (int i = 0; i < KEYS.length; i++) { // 不遍历或记录模块七项之外的值。
            try { // 即使宿主映射在某一项读取时报错也继续下一项。
                if (!map.containsKey(KEYS[i])) continue; // 未提供的键不覆盖当前默认值。
                Object v = map.get(KEYS[i]); // 先取未强转对象，核对旧字段实际类型。
                if (i == 0 && v instanceof Boolean on) raw[i] = on ? 1 : 0; // 仅布尔值可决定旧开关。
                else if (i != 0 && v instanceof Integer n) raw[i] = n; // 六项外观只接受旧版整数。
                else partial = true; // 错误类型只退回当前键的默认值。
            } catch (RuntimeException badField) { // 单个旧键访问异常不会覆盖已读的开关。
                partial = true; // 提醒用户检查并重新保存。
            }
        }
        return decoded(raw, partial, Status.LEGACY); // 明确区分兼容读取与正式文件校验。
    }

    Result read() { // 冷启动和重开面板都重新打开正式文件。
        return read(true); // 缺失时才考虑旧格式。
    }

    private Result read(boolean allowLegacy) { // 写后复核必须彻底排除旧偏好和内存回填。
        if (file == null) return failed(Status.UNAVAILABLE); // 宿主未能提供稳定位置。
        try { // 存储异常只影响配置结果，不阻止用户再进设置。
            BasicFileAttributes info; // 先确认文件类型及长度再读取固定数量的字节。
            try { // 仅目录项查找允许报告文件不存在。
                info = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); // 不把访问失败笼统当作缺失。
            } catch (NoSuchFileException missing) { // 已存在但打不开或损坏不能借旧值冒充新配置。
                if (!allowLegacy || file.getParentFile() == null || !file.getParentFile().isDirectory()) return failed(Status.READ_FAILED); // 无法核实父目录或写后文件消失均是错误。
                return readLegacy(); // 只有新记录确实缺失才查旧值。
            }
            if (!info.isRegularFile()) return failed(Status.READ_FAILED); // 目录和其他非常规对象不能用作配置。
            if (info.size() != 4L + 8L * KEYS.length) return failed(Status.CORRUPT); // 拒绝截断、额外数据以及未知长度的格式。
            try (DataInputStream in = new DataInputStream(Files.newInputStream(file.toPath()))) { // 避免复用提交前的描述符或缓存。
                if (in.readInt() != FORMAT) return failed(Status.CORRUPT); // 核对文件头和版本再解释后续值。
                int[] raw = fields(Appearance.defaults()); // 某项校验失败时只保留该项默认值。
                boolean partial = false; // 跟踪损坏的字段，供面板和保存复核判断。
                for (int i = 0; i < KEYS.length; i++) { // 每项占八字节，互不影响后续偏移。
                    int n = in.readInt(); // 取出完整的有符号值。
                    if (in.readInt() == ~n) raw[i] = n; // 反码仅用于检测意外破损，不是安全认证。
                    else partial = true; // 坏掉的颜色或尺寸不连带关闭聊天开关。
                }
                if (in.read() != -1) return failed(Status.CORRUPT); // 也拒绝检查长度后出现的尾部数据。
                return decoded(raw, partial, Status.FILE); // 完整核对后交还独立解码的七项快照。
            }
        } catch (EOFException shortFile) { // 检查过长度但实际读取时记录已经截断。
            return failed(Status.CORRUPT); // 不发布读到一半的开关。
        } catch (IOException | RuntimeException error) { // 区分系统读取异常与没有保存过记录。
            return failed(Status.READ_FAILED); // 不向面板或日志转发异常路径。
        }
    }

    Result write(Appearance request) { // 调用方串行执行整个保存、复核与内存发布流程。
        if (file == null) return failed(Status.UNAVAILABLE); // 禁止退回 Activity 或临时目录作为正式位置。
        File parent = file.getParentFile(); // 暂存与正式文件必须在同一目录。
        if (parent == null) return failed(Status.WRITE_FAILED); // 缺少有效父目录不能创建暂存文件。
        File temp = null; // 只跟踪本次实际创建且尚未移交的文件。
        int[] expected = fields(request); // 保存请求的七项预期值用于独立复核。
        try { // 在替换成功之前保留上一份正式记录。
            temp = File.createTempFile("tot-appearance-", ".tmp", parent); // 排他创建同目录暂存文件，避免并发重名。
            try (FileOutputStream stream = new FileOutputStream(temp); DataOutputStream out = new DataOutputStream(stream)) { // 关闭全部写入句柄后再替换。
                out.writeInt(FORMAT); // 在新记录首部写入明确的版本。
                for (int n : expected) { // 按固定顺序逐项落盘。
                    out.writeInt(n); // 零值、黑色和关闭状态也必须显式写入。
                    out.writeInt(~n); // 每项单独附加反码，避免整份配置因单项损坏被废弃。
                }
                out.flush(); // 先将输出流中的字节交给文件描述符。
                stream.getFD().sync(); // 等待本次内容同步，失败则不替换旧文件。
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); // 原子替换不受支持时直接报错，不先删旧记录。
            temp = null; // 替换后不再操作已经移交的路径。
        } catch (IOException | RuntimeException error) { // 暂存、同步、关闭或替换失败均不得报告成功。
            return failed(Status.WRITE_FAILED); // 调用方保留上一份内存状态和当前表单草稿。
        } finally { // 失败时仅尝试清理本次的临时文件。
            if (temp != null) { // 绝不删除正式记录或其他写入者的文件。
                try { // 清理失败不得遮盖原写入错误。
                    Files.deleteIfExists(temp.toPath()); // 不扫描宿主目录，缺失时无需操作。
                } catch (IOException | RuntimeException ignored) { // 暂存残留不是有效的启动配置。
                    // 保留原有写入失败结果，不在 finally 中覆盖异常或返回值。
                }
            }
        }
        Result actual = read(false); // 独立打开正式文件，严禁回落到旧偏好通过验证。
        if (!actual.verified() || !Arrays.equals(expected, fields(actual.value))) return failed(Status.VERIFY_FAILED); // 七项任一不符都不提交到内存。
        return actual; // 唯一成功结果来自磁盘，不是表单传入的对象。
    }
}
