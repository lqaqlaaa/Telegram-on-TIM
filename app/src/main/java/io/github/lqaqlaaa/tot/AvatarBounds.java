package io.github.lqaqlaaa.tot; // 将头像几何计算与列表适配放在同包，普通 JVM 也能直接测试。

final class AvatarBounds { // 所有坐标都相对列表，区间包含上边界但不包含下边界。
    static final long HIDDEN = Long.MIN_VALUE; // 让不可绘制的结果与任意合法的整数坐标都不同。

    private AvatarBounds() { // 只提供无状态计算，滚动时不创建结果对象。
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

    static long nearest(long target, int low, int high) { // 在原生头像仍能接收触摸的区间内选离目标最近的纵坐标。
        if (target == HIDDEN || low > high) return HIDDEN; // 保留无交集标志，空父槽也不能产生伪坐标。
        return Math.max(low, Math.min(target, high)); // 不要求完整落入视口，边缘露出的部分交给原生父级裁剪。
    }

    static boolean joins(BubblePosition upper, BubblePosition lower, int upperBottom, int lowerTop) { // 只拼接屏幕上相邻且两端确认的接收行。
        return upper != null && lower != null && upper.joinBottom() && lower.joinTop() && upperBottom <= lowerTop; // 未知行或换位重叠仅切断此处，不中止整个列表。
    }

    static int coveredUntil(int cursor, int end, int rowTop, int rowBottom) { // 把可见头像热区按实际行边界拆成无缝的半开区间。
        if (rowTop > cursor || rowBottom <= cursor || end <= cursor) return cursor; // 空行、间隙和已覆盖的行都不能虚增可点击面积。
        return Math.min(end, rowBottom); // 本行最多负责到头像可见底边，剩余部分由下一行接力。
    }
}
