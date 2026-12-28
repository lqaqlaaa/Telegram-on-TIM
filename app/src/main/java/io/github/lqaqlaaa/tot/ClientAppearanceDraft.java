package io.github.lqaqlaaa.tot; // 仅对模块外观的编辑差异做恢复与合并，不保存窗口或账号。

final class ClientAppearanceDraft { // 保持为纯 Java，供重建恢复和正式保存共用同一字段规则。
    private static final int FIELDS = 5; // 只记录主题、两侧颜色、圆角和时间，不携带总开关或媒体尺寸。

    private ClientAppearanceDraft() {} // 无实例状态，恢复数组由页面单独持有。

    static int[] capture(Appearance base, Appearance edited) { // 拍下编辑前后值，不把草稿视为已保存配置。
        if (base == null || edited == null) return null; // 没有可信基线时不制造可恢复的编辑记录。
        return new int[] {base.theme, base.incoming, base.outgoing, base.radius, base.clock, // 前五项固定为打开时基线。
                edited.theme, edited.incoming, edited.outgoing, edited.radius, edited.clock}; // 后五项仅为用户已确认的页内选择。
    }

    static boolean valid(int[] state) { // 拒绝残缺、旧版或损坏状态，不让构造器回退值冒充原选择。
        if (state == null || state.length != FIELDS * 2) return false; // 只接受两组完整字段。
        for (int offset = 0; offset < state.length; offset += FIELDS) { // 基线和草稿都须独立合法。
            if (state[offset] < 0 || state[offset] > 3) return false; // 未知主题不能恢复成跟随系统。
            if (!color(state[offset + 1]) || !color(state[offset + 2])) return false; // 两侧只接受主题哨兵或不透明 ARGB。
            if (state[offset + 3] < 0 || state[offset + 3] > 24) return false; // 圆角必须在现有存储允许范围。
            if (state[offset + 4] < 0 || state[offset + 4] > 4) return false; // 时间格式必须对应真实五档。
        }
        return true; // 不修改输入，也不向磁盘写入任何恢复值。
    }

    static Appearance restore(int[] state, Appearance latest) { // 新窗口先重读磁盘，再只恢复确实编辑过的字段。
        if (latest == null || !valid(state)) return latest; // 可信新基线缺失时禁用恢复，坏状态也不覆盖当前值。
        return new Appearance(latest.enabled, // 总开关永远以最新磁盘状态为准。
                changed(state, 0, latest.theme), // 未改主题时保留其他窗口最近的主题选择。
                changed(state, 1, latest.incoming), // 只有接收色与旧基线不同才恢复接收色草稿。
                changed(state, 2, latest.outgoing), // 两侧颜色独立合并，不全量覆写。
                changed(state, 3, latest.radius), // 保留用户未修改的最新圆角。
                changed(state, 4, latest.clock), // 保留用户未修改的最新时间格式。
                latest.size); // 本页不编辑媒体尺寸，恢复也不能把它回滚。
    }

    static Appearance merge(Appearance base, Appearance edited, Appearance latest) { // 正式保存沿用恢复时完全相同的差异规则。
        return restore(capture(base, edited), latest); // 只计算新快照，实际写入仍由存储层完成。
    }

    private static int changed(int[] state, int index, int latest) { // 一项未编辑时返回最新值，编辑过才恢复所选值。
        return state[index] == state[index + FIELDS] ? latest : state[index + FIELDS]; // 已落盘的选择与最新值相同，不会再产生额外差异。
    }

    private static boolean color(int value) { // 与 Appearance 的合法颜色域保持一致。
        return value == 0 || value >>> 24 == 255; // 零是主题色，不透明黑色仍是独立有效选择。
    }
}
