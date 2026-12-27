package io.github.lqaqlaaa.tot; // 让设置预览和宿主适配器共用相同的气泡轮廓。

import android.graphics.Canvas; // 在系统已经平移到图层原点的画布上绘制。
import android.graphics.Paint; // 沿用 ShapeDrawable 管理的颜色、透明度与滤镜。
import android.graphics.Path; // 用连续曲线将主体和尾巴合成一块填充区。
import android.graphics.drawable.ShapeDrawable; // 由系统处理 Drawable 的边界、回调与状态复制。
import android.graphics.drawable.shapes.Shape; // 仅在尺寸发生变化时重建自定义轮廓。

final class ClassicBubble extends Shape { // 一个实例只服务一个方向，不持有宿主控件或上下文。
    private final boolean outgoing; // 发送侧将尾巴镜像到右下方。
    private final float radius; // 保存按屏幕密度换算的目标圆角半径。
    private Path path = new Path(); // 在尺寸变化之间复用路径，避免滚动重绘时分配对象。

    private ClassicBubble(boolean outgoing, float radius) { // 由工厂创建图形，避免调用方重复配置画笔。
        this.outgoing = outgoing; // 固定物理方向，不随系统文字方向翻转。
        this.radius = radius; // 保留像素值以便在极窄气泡上等比缩小。
    }

    static ShapeDrawable create(boolean outgoing, int fill, float radius) { // 只接收显示数据，不接触消息正文。
        ShapeDrawable bubble = new ShapeDrawable(new ClassicBubble(outgoing, radius)); // 每个气泡使用独立的画笔和路径。
        bubble.getPaint().setAntiAlias(true); // 让分数像素的圆角和尾尖保持平滑。
        bubble.getPaint().setColor(fill); // 填充主题或兼容分支选出的纯色。
        return bubble; // 宿主可继续沿用自身固有尺寸和边距。
    }

    @Override // 在图层的局部坐标系中更新轮廓。
    protected void onResize(float w, float h) { // 宽高均已扣除外层图层的内缩量。
        path.rewind(); // 先清空上一次尺寸的路径，零尺寸时也不能残留旧轮廓。
        float r = Math.min(radius, Math.min(w / 2.5f, h / 2f)); // 宽度同时容纳两个圆角及半个半径的尾巴，高度至少为两倍半径。
        if (!(r > 0f)) return; // 空边界或非法半径无需绘制。
        float x = outgoing ? w : 0f; // 选取带尾一侧的外边界为水平起点。
        float u = outgoing ? -r : r; // 横向单位朝向气泡内部，两侧共用同一套控制点。
        float far = outgoing ? 0f : w; // 不带尾的直边贴合另一侧边界。
        path.moveTo(x + 1.5f * u, 0f); // 从尾侧上圆角的水平切点起笔。
        path.lineTo(far - u, 0f); // 画出顶部直线并给远侧圆角留出空间。
        path.cubicTo(far - .448f * u, 0f, far, .448f * r, far, r); // 以接近四分之一圆的曲线转入远侧直边。
        path.lineTo(far, h - r); // 远侧随多行消息自然延长。
        path.cubicTo(far, h - .448f * r, far - .448f * u, h, far - u, h); // 在远侧底角平滑转向底边。
        path.lineTo(x + 1.5f * u, h); // 保持大部分底边平直，仅在尾根附近改变曲率。
        path.cubicTo(x + 1.27f * u, h, x + 1.1f * u, h - .06f * r, x + .94f * u, h - .17f * r); // 轻提尾根，形成底边与小尾巴之间的浅凹口。
        path.cubicTo(x + .69f * u, h - .02f * r, x + .3f * u, h, x + .08f * u, h); // 向外展开尾巴但不越过背景底边。
        path.quadTo(x, h, x + .04f * u, h - .09f * r); // 在边界内圆化尾尖，避免生硬的三角折角。
        path.cubicTo(x + .37f * u, h - .34f * r, x + .5f * u, h - .62f * r, x + .5f * u, h - r); // 顺着外弧收回主体并与竖边相切。
        path.lineTo(x + .5f * u, r); // 为尾巴让出半径一半的宽度，保持尾侧主体竖直。
        path.cubicTo(x + .5f * u, .448f * r, x + .948f * u, 0f, x + 1.5f * u, 0f); // 画完尾侧顶角并平滑接回起点。
        path.close(); // 只闭合一条轮廓，消除尾巴与主体分开绘制产生的接缝。
    }

    @Override // 使用系统提供的画笔完成一次绘制。
    public void draw(Canvas canvas, Paint paint) { // 不在每帧重新计算曲线或申请位图。
        canvas.drawPath(path, paint); // 一次填充整个对话气泡。
    }

    @Override // 配合 ShapeDrawable.mutate 对不同尺寸的背景副本做隔离。
    public ClassicBubble clone() throws CloneNotSupportedException { // 保留父类已经计算的宽高。
        ClassicBubble copy = (ClassicBubble) super.clone(); // 先复制基础尺寸、方向及目标圆角。
        copy.path = new Path(path); // 独立复制可变路径，防止另一条消息改尺寸后互相串形。
        return copy; // 交回可独立调整的形状。
    }
}
