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
}
