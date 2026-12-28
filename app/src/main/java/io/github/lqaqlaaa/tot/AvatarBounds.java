package io.github.lqaqlaaa.tot; // 将头像几何计算与列表适配放在同包，普通 JVM 也能直接测试。

final class AvatarBounds { // 所有坐标都相对列表，区间包含上边界但不包含下边界。
    static final long HIDDEN = Long.MIN_VALUE; // 让不可绘制的结果与任意合法的整数坐标都不同。

    private AvatarBounds() { // 只提供无状态计算，滚动时不创建结果对象。
    }

    enum Motion { // 区分头像跟随滚动、保持当前位置和恢复原位三种动作。
        FOLLOW, // 无人操作头像时，允许它随列表滚动。
        HOLD, // 交互期间保持已有的纯纵向位移。
        RESTORE // 交互期间没有纯纵向位移时，恢复原生位置。
    }

    static Motion motion(float x, float y, boolean pressedHere, boolean keyFocus, boolean assistFocus) { // 根据头像当前位移、按压和两类焦点决定下一步动作。
        if (!pressedHere && !keyFocus && !assistFocus) return Motion.FOLLOW; // 本头像未被按压且没有键盘或无障碍焦点时，允许继续跟随。
        if (x == 0f && y != 0f) return Motion.HOLD; // 交互中仅有纵向位移时保持不动，避免目标在操作中跳走。
        return Motion.RESTORE; // 交互中若存在横向位移或纵向位移为零，返回恢复原位的指令。
    }

    static long top(int groupTop, int groupBottom, int visibleTop, int visibleBottom, int height) { // 返回完整头像的绘制起点，局部露出时由画布裁剪。
        int bottom = Math.min(groupBottom, visibleBottom); // 组尾未进入视口时把头像底边停在可视底部。
        if (height <= 0 || Math.max(groupTop, visibleTop) >= bottom) return HIDDEN; // 空组、空视口、仅接触边缘或无高度时不绘制。
        return Math.max(groupTop, (long) bottom - height); // 先扩宽再减以防下溢；只限制组顶，不让正在滚出的头像反贴视口顶。
    }

    static long anchor(int rowTop, int groupTop, int groupBottom, int visibleTop, int visibleBottom, int height) { // 额外利用组首本行已有的上留白，不侵入上一条。
        long y = top(groupTop, groupBottom, visibleTop, visibleBottom, height); // 正常长组和局部露出仍沿用同一条滚动曲线。
        if (y == HIDDEN || (long) groupBottom - groupTop >= height) return y; // 长组刚入屏时不能为贴视口底而越过组首。
        return Math.max(Math.min(rowTop, groupTop), (long) groupBottom - height); // 短气泡优先对齐底边，空间不足时最多借到本行起点。
    }

    static long railTop(boolean continued, int rowTop, int bubbleTop, int bottom, int visibleTop, int visibleBottom, int height) { // 已滚出首条时，当前第一行上边不是整组上边。
        if (!continued || rowTop > visibleTop) return anchor(rowTop, bubbleTop, bottom, visibleTop, visibleBottom, height); // 真组首或有可见缺口时仍禁止侵入上一行。
        int edge = Math.min(bottom, visibleBottom); // 中段贴可视底，真实尾部入屏后跟随气泡底。
        if (height <= 0 || bottom <= bubbleTop || visibleTop >= edge) return HIDDEN; // 无效气泡或最后一像素已离开时撤销覆盖和热区。
        return Math.max((long) Integer.MIN_VALUE, (long) edge - height); // 上半张可以裁到视口之外，不能把完整头像下推到下一组。
    }

    static boolean preferTail(boolean visibleSource, boolean activeSource, long gap) { // 决定何时把绘制责任从已离屏的原生组首移交可见中尾行。
        return gap != 0 && !visibleSource && !activeSource; // 原生可精确到达、仍在可视范围或正在处理手势时先保留该来源。
    }

    static boolean sameWindowExit(boolean anchored, boolean sameSize, boolean shifted, boolean clipped, boolean translated, boolean fading) { // 同一窗口内的页面退场不一定触发失焦或 Activity 结束。
        return anchored && sameSize && (fading || (shifted && (clipped || translated))); // 需要稳定参照和外层运动证据；普通纵向滚动、键盘重排及单独裁剪都不冻结。
    }

    static long nearest(long target, int low, int high) { // 在原生头像仍能接收触摸的区间内选离目标最近的纵坐标。
        if (target == HIDDEN || low > high) return HIDDEN; // 保留无交集标志，空父槽也不能产生伪坐标。
        return Math.max(low, Math.min(target, high)); // 不要求完整落入视口，边缘露出的部分交给原生父级裁剪。
    }

    static boolean pastEdge(int groupTop, int groupBottom, int visibleTop, int visibleBottom) { // 只把有效气泡刚离开视口的情况与测量失败分开。
        return groupTop < groupBottom && visibleTop < visibleBottom && (groupBottom <= visibleTop || groupTop >= visibleBottom); // 两端相切后不应在仍露出的行留白里重现原头像。
    }

    static long withinRow(int wanted, int height, int rowTop, int rowBottom, int visibleTop, int visibleBottom) { // 目标横跨空隙时寻找同组单行可完整承接的最近落点。
        if (height <= 0 || rowTop >= rowBottom || visibleTop >= visibleBottom) return HIDDEN; // 无效几何不能制造热区。
        long first = Math.max((long) rowTop, visibleTop); // 边缘之外不能借用额外操作面积。
        long last = Math.min((long) rowBottom, visibleBottom) - height; // 先扩大范围再扣除整张头像高度，避免下溢。
        return first > last ? HIDDEN : Math.max(first, Math.min(last, wanted)); // 仅返回可完全落在本行可见范围内的位置。
    }

    static boolean prefer(long gap, long best, boolean candidateActive, boolean currentActive) { // 相同误差优先延续当前手势，其余平局选更靠组尾的候选。
        return gap < best || (gap == best && (candidateActive || !currentActive)); // 更准确的原生交接优先，不能让旧来源长期锁住组尾。
    }
    static boolean joins(BubblePosition upper, BubblePosition lower, int upperBottom, int lowerTop) { // 只拼接屏幕上相邻且两端确认的接收行。
        return upper != null && lower != null && upper.joinBottom() && lower.joinTop() && upperBottom <= lowerTop; // 未知行或换位重叠仅切断此处，不中止整个列表。
    }

    static int coveredUntil(int cursor, int end, int rowTop, int rowBottom) { // 把可见头像热区按实际行边界拆成无缝的半开区间。
        if (rowTop > cursor || rowBottom <= cursor || end <= cursor) return cursor; // 空行、间隙和已覆盖的行都不能虚增可点击面积。
        return Math.min(end, rowBottom); // 本行最多负责到头像可见底边，剩余部分由下一行接力。
    }

    static int retryDelay(int pass) { // 只给一次挂接或重绑提供有限的补帧机会，不用滚动唤醒，也不常驻轮询。
        return switch (pass) { // 参数只统计实际执行过的补帧，不随宿主自己的绘制次数增长。
            case 0 -> 0; // 先赶上紧邻的动画帧，补查晚于本帧预绘制的绑定。
            case 1 -> 48; // 头像尚未就绪时让出几帧，等待原生组件装配。
            case 2 -> 120; // 再核对进场动画和二次布局后的真实尺寸。
            case 3 -> 280; // 最后一次覆盖较慢的入场过渡，之后只响应真实绘制。
            default -> -1; // 用负值明确终止，不能把耗尽预算误当成立即重试。
        };
    }

    static boolean keepExit(boolean committed, boolean finishing, boolean lostFocus, boolean transitioning) { // 只有已验证过的旧画面才可能用于退场，真实解绑优先。
        return committed && (finishing || (lostFocus && transitioning)); // 首次入窗未获焦、单独弹窗失焦和普通滚动都必须照常计算。
    }
}
