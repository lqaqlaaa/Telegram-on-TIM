package io.github.lqaqlaaa.tot; // 资料卡纯模型只依赖 Java，不绑定 Android、宿主或业务动作。

import java.util.ArrayList; // 发布快照前复制调用方集合，隔离后续增删。
import java.util.Collections; // 向使用者提供不可修改的列表。
import java.util.HashSet; // 按原始动作键检查重复，不更改大小写或空格。
import java.util.List; // 资料字段和真实可用动作保持来源顺序。
import java.util.Objects; // 在模型边界明确拒绝 null 字段及列表元素。
import java.util.Set; // 保存本份快照已经出现过的动作键。

final class ProfileCardState { // 模型不含 Runnable、Drawable 或任何宿主对象。
    private ProfileCardState() {} // 数据通过不可变记录构造，不创建模型容器实例。

    private static String required(String value, String field) { // 校验标签和动作键，不裁剪或重写合法原文。
        Objects.requireNonNull(value, field); // 缺失字段不能用虚构文案补齐。
        boolean meaningful = false; // 空串及全空白标签均不能生成可用入口。
        for (int offset = 0; offset < value.length();) { // 按码点识别 Unicode 空格，不破坏原文字串。
            int point = value.codePointAt(offset); // 读取完整码点，避免拆开代理字符。
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) meaningful = true; // 至少存在一个非空白码点才视为有效。
            offset += Character.charCount(point); // 跳到下一个完整码点。
        }
        if (!meaningful) throw new IllegalArgumentException(field); // 空标签或空键直接拒绝，不生成空按钮。
        return value; // 返回同一原文字串，保留首尾空格及换行。
    }

    record Info(String label, String value) { // 一项真实资料，不解释账号、状态或签名语义。
        Info { // 创建时完成字段验证，视图只负责展示。
            label = required(label, "info label"); // 标签不能为空或纯空白，但合法内容保持原样。
            value = Objects.requireNonNull(value, "info value"); // 允许空值表示未提供，由视图跳过这一行。
        }
    }

    record Action(String key, String label) { // 只描述整合方已经确认支持的动作，不包含业务回调。
        Action { // 不推测任何默认菜单或宿主能力。
            key = required(key, "action key"); // 原始非空键是动作身份，不添加前缀或派生新键。
            label = required(label, "action label"); // 原始非空文案保证每个可点击入口都有说明。
        }
    }

    record Snapshot(String name, String subtitle, List<Info> info, List<Action> actions) { // 一次替换完整资料，不跨不同读取结果拼接身份。
        Snapshot { // 对调用方可变集合做防御复制后才发布。
            name = Objects.requireNonNull(name, "name"); // 空姓名表示未提供，不补造昵称。
            subtitle = Objects.requireNonNull(subtitle, "subtitle"); // 空副标题表示未提供，不伪造在线状态。
            ArrayList<Info> copiedInfo = new ArrayList<>(Objects.requireNonNull(info, "info")); // 保留资料顺序并切断原列表引用。
            for (Info item : copiedInfo) Objects.requireNonNull(item, "info item"); // 拒绝列表中的空对象，不悄悄隐藏坏数据。
            ArrayList<Action> copiedActions = new ArrayList<>(Objects.requireNonNull(actions, "actions")); // 独立保存这一份快照的真实动作对象。
            Set<String> keys = new HashSet<>(); // 重复检测仅作用于当前快照，不创建全局动作注册表。
            for (Action item : copiedActions) { // 按调用方顺序验证每个真实动作。
                Objects.requireNonNull(item, "action item"); // 空动作不是合法的不可用按钮。
                if (!keys.add(item.key())) throw new IllegalArgumentException("duplicate action key"); // 同键入口明确拒绝，不重命名或覆盖其中一项。
            }
            info = Collections.unmodifiableList(copiedInfo); // 外部不能改动已经发布的资料列表。
            actions = Collections.unmodifiableList(copiedActions); // 保留同一 Action 实例，便于视图精确回调。
        }
    }
}
