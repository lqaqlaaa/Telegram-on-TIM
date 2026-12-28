package io.github.lqaqlaaa.tot; // 只约束当前聊天页可使用的账号，不参与宿主登录。

import java.util.Objects; // 拒绝遗漏真实账号提供方的集成调用。
import java.util.function.Supplier; // 与宿主查询和异步历史桥共用无参读取契约。

final class ChatAccountFence implements Supplier<String> { // 一个实例只为一次打开的页面保留账号许可。
    private final Supplier<String> activeUid; // 每次检查都从宿主当前运行态取值，不读取磁盘或聊天字段。
    private String boundUid; // 空值表示从未绑定或已失效；失效后不保存之前的账号字符串。

    private ChatAccountFence(Supplier<String> activeUid) { // 仅在打开页面时绑定一次，不在历史刷新时重新绑定。
        this.activeUid = Objects.requireNonNull(activeUid); // 调用者必须明确提供当前账号来源。
        boundUid = readUid(); // 启动时若账号未就绪，就拒绝这次打开跨账号继续。
    }

    static ChatAccountFence bind(Supplier<String> activeUid) { // 每个窗口均取得独立绑定，不能让新窗口复活旧请求。
        return new ChatAccountFence(activeUid); // 即使未就绪也返回可明确拒绝取数的对象。
    }

    @Override // 历史请求、异步回执和 UI 可以共享同一份永久失效判定。
    public synchronized String get() { // 串行判断并更新绑定，防止旧回执在失效后把许可写回。
        if (boundUid == null) return null; // 不重新查询或恢复已拒绝的窗口。
        if (!boundUid.equals(readUid())) boundUid = null; // 账号不明或切换时立刻丢弃原有许可。
        return boundUid; // 只在当前值与打开时值一致时返回稳定的消息方向依据。
    }

    private String readUid() { // 根据宿主实际结果判断，不以昵称或其他标识填补缺项。
        try { // 取值错误只影响当前独立页，不回退到宿主视图。
            String uid = activeUid.get(); // 此处只读取账号标识，不读取账号资料。
            if (uid == null || uid.isEmpty()) return null; // 缺失的标识无法绑定，不尝试从其他字段补齐。
            if (invalidEdge(uid.codePointAt(0)) || invalidEdge(uid.codePointBefore(uid.length()))) return null; // 拒绝首尾控制符或 Unicode 空格，不裁切身份值。
            return uid; // 以已验证来源的精确值做一致性检查。
        } catch (RuntimeException | LinkageError error) { // 运行态未就绪或版本不符时失效，不吞掉虚拟机故障。
            return null; // 不把账号、宿主错误文本或异常细节放进诊断。
        }
    }

    private static boolean invalidEdge(int point) { // 覆盖普通空格、全角空格和不可见控制字符。
        return Character.isISOControl(point) || Character.isWhitespace(point) || Character.isSpaceChar(point); // Java 的 trim 不涵盖所有 Unicode 空格。
    }
}
