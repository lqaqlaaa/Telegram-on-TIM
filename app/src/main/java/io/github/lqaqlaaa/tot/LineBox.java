package io.github.lqaqlaaa.tot; // 与气泡布局共用像素坐标，不引入 Android 依赖。

final class LineBox { // 只计算测量下限，不限制正文实际换行后可以达到的高度。
    final int line; // 保存缩放后的单行高度，供文字行距和独立子控件使用。
    final int minimum; // 保存承载背景的控件所需总高度，含内距和上下接缝。

    private LineBox(int line, int minimum) { // 仅接收已经过取整和边界检查的像素值。
        this.line = line; // 固定同一字号在任意组内位置的行框。
        this.minimum = minimum; // 保留当前接缝对应的测量下限，不能沿用上一条的总高度。
    }

    static LineBox of(BubbleLayout box, float textPx) { // 接收系统换算后的字号，避免自行假定字体缩放是线性的。
        if (box == null || !Float.isFinite(textPx) || textPx <= 0f) return null; // 缺少布局或字号无效时不修改宿主控件。
        long line = Math.round(textPx * 1.25d); // 以十六比二十的比例放大同一个字号，再统一取整到像素。
        if (line <= 0 || line > Integer.MAX_VALUE) return null; // 在相加前排除舍入为零和超大字号，避免长整数回绕。
        long height = line + box.top + box.bottom; // 两侧总内距已各含一次外间隙，不能再用固定的四十二密度像素托底。
        if (height > Integer.MAX_VALUE) return null; // 两边均合法时总和仍可能超出控件高度的整数范围。
        return new LineBox((int) line, (int) height); // 扣除上下外间隙后只剩统一行框和两侧基础内距。
    }

    int extra(int natural) { // 用当前字体的实际行距计算额外行间距，不读取字符或行数。
        if (natural <= 0) throw new IllegalArgumentException(); // 无有效度量时由调用方撤回本次调整。
        return Math.max(0, line - natural); // 只补不足的行距，不用负间距挤压较高字体的多行文字。
    }
}
