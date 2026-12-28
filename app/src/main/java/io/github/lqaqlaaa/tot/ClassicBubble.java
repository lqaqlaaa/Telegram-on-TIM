package io.github.lqaqlaaa.tot; // 让设置预览和宿主适配器共用相同的气泡轮廓。

import android.graphics.Canvas; // 在系统已经平移到图层原点的画布上绘制。
import android.graphics.Paint; // 沿用 ShapeDrawable 管理的颜色、透明度与滤镜。
import android.graphics.Path; // 用连续曲线将主体和尾巴合成一块填充区。
import android.graphics.drawable.ShapeDrawable; // 由系统处理 Drawable 的边界、回调与状态复制。
import android.graphics.drawable.shapes.Shape; // 仅在尺寸发生变化时重建自定义轮廓。

final class ClassicBubble extends Shape { // 一个实例只服务一个方向，不持有宿主控件或上下文。
    private final boolean outgoing; // 发送侧将尾巴镜像到右下方。
    private final float radius; // 保存按屏幕密度换算的目标圆角半径。
    private final BubblePosition position; // 固定组内位置，尺寸变化时仍按同一组接缝重绘。
    private final int source; // 只保留宿主原始底色，供同一图形在切换主题时重新选色。
    private final int applied; // 保存模块写入的颜色，用于识别宿主之后自行改过的画笔。
    private Path path = new Path(); // 在尺寸变化之间复用路径，避免滚动重绘时分配对象。

    private ClassicBubble(boolean outgoing, float radius, BubblePosition position, int source, int applied) { // 颜色快照随图形复制，不引用控件或消息。
        this.source = source; // 原始填充不能被夜间转换后的深色覆盖。
        this.applied = applied; // 保存生成图形时的实际填充，不在换肤时反推原色。
        this.outgoing = outgoing; // 固定物理方向，不随系统文字方向翻转。
        this.radius = radius; // 保留像素值以便在极窄气泡上等比缩小。
        this.position = position != null ? position : BubblePosition.SINGLE; // 缺少分组信息时回退为单条，避免误连相邻气泡。
    }

    static ShapeDrawable create(boolean outgoing, int fill, float radius, BubblePosition position) { // 按收发方向、填色、半径与组内位置创建背景。
        return create(outgoing, fill, radius, position, fill); // 保留旧入口；没有单独原底的预览和其他调用以当前填色为准。
    }

    int sourceColor(int current) { // 只在画笔仍为模块写入值时取回原底。
        return current == applied ? source : current; // 宿主后来改色或调低透明度时尊重当前画笔。
    }

    static ShapeDrawable create(boolean outgoing, int fill, float radius, BubblePosition position, int source) { // 分开传入本次绘制色和换肤前的宿主原底。
        ShapeDrawable bubble = new ShapeDrawable(new ClassicBubble(outgoing, radius, position, source, fill)); // 各图形独立持有轮廓与两项不可变颜色。
        bubble.getPaint().setAntiAlias(true); // 让分数像素的圆角和尾尖保持平滑。
        bubble.getPaint().setColor(fill); // 填充主题或兼容分支选出的纯色。
        return bubble; // 宿主可继续沿用自身固有尺寸和边距。
    }

    @Override // 在图层的局部坐标系中更新轮廓。
    protected void onResize(float w, float h) { // 宽高均已扣除外层图层的内缩量。
        path.rewind(); // 先清空上一次尺寸的路径，零尺寸时也不能残留旧轮廓。
        float r = Math.min(radius, Math.min(w / 2.5f, h / 2f)); // 宽度同时容纳两个圆角及半个半径的尾巴，高度至少为两倍半径。
        if (!(w > 0f && h > 0f)) return; // 未测量完成时保持空路径。
        if (!(r > 0f)) { // 零圆角是明确选择的直角样式，不能把气泡清空。
            path.addRect(0f, 0f, w, h, Path.Direction.CW); // 直角模式铺满边界，不为已经消失的尾尖留空。
            return; // 不执行依赖半径的贝塞尔曲线计算。
        }
        float x = outgoing ? w : 0f; // 选取带尾一侧的外边界为水平起点。
        float u = outgoing ? -r : r; // 横向单位朝向气泡内部，两侧共用同一套控制点。
        float far = outgoing ? 0f : w; // 不带尾的直边贴合另一侧边界。
        float side = x + .5f * u; // 整组尾侧主体都内缩半个有效半径，不因去尾或缩角而改变。
        float topU = position.joinTop() ? u / 3f : u; // 上接时将尾侧顶角缩至原来的三分之一，保留收发方向。
        float top = Math.abs(topU); // 纵向半径取正值，避免右侧顶角翻出上边界。
        path.moveTo(side + topU, 0f); // 从尾侧顶角与上边缘相切的位置起笔。
        path.lineTo(far - u, 0f); // 画出顶部直线并给远侧圆角留出空间。
        path.cubicTo(far - .448f * u, 0f, far, .448f * r, far, r); // 以接近四分之一圆的曲线转入远侧直边。
        path.lineTo(far, h - r); // 远侧随多行消息自然延长。
        path.cubicTo(far, h - .448f * r, far - .448f * u, h, far - u, h); // 在远侧底角平滑转向底边。
        float bottomU = position.joinBottom() ? u / 3f : u; // 下接时仅缩小尾侧底角，单条和末条保留完整尾根宽度。
        path.lineTo(side + bottomU, h); // 将底边画到尾根或无尾底角的水平切点。
        if (position.hasTail()) { // 单条和组末沿用原有的尾部曲线。
            path.cubicTo(x + 1.27f * u, h, x + 1.1f * u, h - .06f * r, x + .94f * u, h - .17f * r); // 轻提尾根，形成底边与小尾巴之间的浅凹口。
            path.cubicTo(x + .69f * u, h - .02f * r, x + .3f * u, h, x + .08f * u, h); // 向外展开尾巴但不越过背景底边。
            path.quadTo(x, h, x + .04f * u, h - .09f * r); // 在边界内圆化尾尖，避免生硬的三角折角。
            path.cubicTo(x + .37f * u, h - .34f * r, side, h - .62f * r, side, h - r); // 沿尾巴外弧回到固定的主体竖边并与之相切。
        } else { // 首条和中间条以小圆角接回主体，不进入预留的尾部空间。
            float bottom = Math.abs(bottomU); // 去掉横向镜像的符号，让两侧底角都向上转弯。
            path.cubicTo(side + .448f * bottomU, h, side, h - .448f * bottom, side, h - bottom); // 从底边平滑转入尾侧竖边。
        }
        path.lineTo(side, top); // 沿同一条主体竖边上行至顶角切点，避免无尾行向外错位。
        path.cubicTo(side, .448f * top, side + .448f * topU, 0f, side + topU, 0f); // 按实际顶角半径平滑转回顶部起点。
        path.close(); // 只闭合一条轮廓，消除尾巴与主体分开绘制产生的接缝。
    }

    @Override // 使用系统提供的画笔完成一次绘制。
    public void draw(Canvas canvas, Paint paint) { // 不在每帧重新计算曲线或申请位图。
        canvas.drawPath(path, paint); // 一次填充整个对话气泡。
    }

    @Override // 配合 ShapeDrawable.mutate 对不同尺寸的背景副本做隔离。
    public ClassicBubble clone() throws CloneNotSupportedException { // 保留父类已经计算的宽高。
        ClassicBubble copy = (ClassicBubble) super.clone(); // 复制基础尺寸、方向和半径，分组位置是不可变枚举，可安全共享。
        copy.path = new Path(path); // 独立复制可变路径，防止另一条消息改尺寸后互相串形。
        return copy; // 交回可独立调整的形状。
    }
}
