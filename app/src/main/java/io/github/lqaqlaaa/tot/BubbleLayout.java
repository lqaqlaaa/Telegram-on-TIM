package io.github.lqaqlaaa.tot; // 与分组规则同包，直接复用物理边距的像素换算。

final class BubbleLayout { // 保存一次气泡布局的不可变像素值，不依赖 Android 控件。
    final int left; // 正文到控件物理左边的距离，接收侧包含尾部留位。
    final int top; // 正文到控件顶边的距离，包含背景上方的空隙。
    final int right; // 正文到控件物理右边的距离，发送侧包含尾部留位。
    final int bottom; // 正文到控件底边的距离，包含背景下方的空隙。
    final int insetTop; // 背景顶边相对控件顶边向下内缩的距离。
    final int insetBottom; // 背景底边相对控件底边向上内缩的距离。

    private BubbleLayout(int left, int top, int right, int bottom, int insetTop, int insetBottom) { // 仅由工厂传入已核验的整像素距离。
        this.left = left; // 保存按收发方向计算的物理左内距。
        this.top = top; // 保存已加上方空隙的正文上内距。
        this.right = right; // 保存按收发方向计算的物理右内距。
        this.bottom = bottom; // 保存已加下方空隙的正文下内距。
        this.insetTop = insetTop; // 单独保留上方空隙，供背景定位。
        this.insetBottom = insetBottom; // 单独保留下方空隙，供背景定位。
    }

    static BubbleLayout of(boolean outgoing, BubblePosition position, float density) { // 按方向、组内位置和屏幕密度一起计算正文边距与背景内缩。
        if (position == null || !Float.isFinite(density) || density <= 0f) { // 缺少分组位置或密度不是有限正数时无法确定布局。
            return null; // 不猜测位置，也不向调用方交付无效尺寸。
        }
        int left = BubblePosition.leftPx(outgoing, density); // 按物理左侧计算，接收组的无尾行也为尾部留位。
        int right = BubblePosition.rightPx(outgoing, density); // 按物理右侧计算，发送组的无尾行也与末条对齐。
        int vertical = BubblePosition.verticalPx(density); // 取得正文与气泡上下边缘之间各自所需的基础距离。
        if (left <= 0 || right <= 0 || vertical <= 0) { // 任一基础边距舍入为零或换算溢出都不能使用。
            return null; // 整体放弃布局，避免只剩一侧有效的边距。
        }
        long insetTop = Math.round((position.joinTop() ? 1.0 : 5.0) * density); // 上接时留 1 dp，否则留 5 dp，按双精度独立取整。
        long insetBottom = Math.round((position.joinBottom() ? 1.0 : 5.0) * density); // 下接时留 1 dp，否则留 5 dp，不沿用上边的连接状态。
        long top = vertical + insetTop; // 用长整数将上方空隙计入正文上内距，避免提前回绕。
        long bottom = vertical + insetBottom; // 将下方空隙独立计入正文下内距，不重复缩进。
        if (top > Integer.MAX_VALUE || bottom > Integer.MAX_VALUE) { // 基础距离为正，任一内缩超出整型范围也会使对应总内距越界。
            return null; // 拒绝溢出的结果，防止转为负边距。
        }
        return new BubbleLayout(left, (int) top, right, (int) bottom, (int) insetTop, (int) insetBottom); // 仅在六项距离均可表示时构造布局。
    }
}
