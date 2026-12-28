package io.github.lqaqlaaa.tot; // 设置预览和自绘聊天共用一个背景工厂。

import android.content.Context; // 仅用窗口的像素密度换算图案尺度，不保留上下文。
import android.graphics.Bitmap; // 在进程内生成小块图案，不加载图片资源。
import android.graphics.BitmapShader; // 让画布平铺小块图案，不按页面尺寸分配位图。
import android.graphics.Canvas; // 生成纸鸢线稿并绘制固定背景。
import android.graphics.ColorFilter; // 尊重 Drawable 的标准颜色过滤接口。
import android.graphics.Matrix; // 将 96 像素纹样基准换算为 96 dp。
import android.graphics.Paint; // 生成纹样和填充时分别配置画笔。
import android.graphics.Path; // 用少量矢量折线绘制原创纸鸢及其尾线。
import android.graphics.PixelFormat; // 向绘制系统说明壁纸的覆盖状态。
import android.graphics.Shader; // 指定程序化纹样的重复方式。
import android.graphics.drawable.ColorDrawable; // 默认与纯色使用 Android 内置不透明背景。
import android.graphics.drawable.Drawable; // 返回标准 Drawable 以便直接用于 View 背景。
import android.graphics.drawable.GradientDrawable; // 静态渐变交给系统按背景边界建立着色器。

/** 只依赖模式、明暗和绘图密度，不访问存储或聊天数据。 */
final class ChatWallpaperDrawable { // 每次创建独立 Drawable，预览不与聊天共享可变画笔。
    private static final int TILE_SIZE = 96; // 每块缓存只需固定的 96×96 像素，不随屏幕尺寸增加。

    private ChatWallpaperDrawable() {} // 对调用方仅暴露背景工厂，不要求持有实例。

    static Drawable create(Context context, ChatWallpaper mode, boolean dark) { // 在安装或更新背景时调用，而不是逐帧创建。
        ChatWallpaper selected = mode == null ? ChatWallpaper.THEME : mode; // 无模式时依然画现有经典底色。
        return switch (selected) { // 每种选项都用对应的浅色和深色呈现，不取宿主样式。
            case THEME -> new ColorDrawable(themeColor(dark)); // 保持 P2 自绘页的原有颜色语义。
            case SOLID -> new ColorDrawable(dark ? 0xFF202F36 : 0xFFDFEBE8); // 岩青使用不透明的青灰填充。
            case GRADIENT -> new GradientDrawable(GradientDrawable.Orientation.TL_BR, // 海雾的柔和色阶固定从左上到右下。
                    dark ? new int[]{0xFF182533, 0xFF253945} : new int[]{0xFFF0F5F2, 0xFFC9DDE7}); // 每套渐变的两端都不透明，不做动画或模糊。
            case PATTERN -> new PatternDrawable(dark ? Tiles.DARK : Tiles.LIGHT, density(context)); // 重用生成好的色块，按显示密度平铺原创纸鸢。
            case SAND -> new ColorDrawable(dark ? 0xFF322D29 : 0xFFEDE2D1); // 暖色模式有独立的深浅配色，不修改主题或气泡。
        };
    }

    static int themeColor(boolean dark) { // 供纯 JVM 测试锁定 P2 的两套聊天底色。
        return dark ? 0xFF17212B : 0xFFD6E4E8; // 直接等同于原有背景，不重新取样或套用壁纸特效。
    }

    private static float density(Context context) { // 只在创建图案背景时读取窗口资源的密度数值。
        float scale = context == null ? 1f : context.getResources().getDisplayMetrics().density; // 无窗口时按基准像素生成。
        return Float.isFinite(scale) && scale > 0f ? scale : 1f; // 异常密度回到可用尺度，避免不可逆矩阵。
    }

    private static final class Tiles { // 仅首次选择图案时建立两套固定大小的平铺缓存。
        private static final Bitmap LIGHT = makeTile(false); // 浅底和线稿一次绘成，此后只用于读取。
        private static final Bitmap DARK = makeTile(true); // 深色位图独立，不在切换主题时修改另一页面的位图。
    }

    private static Bitmap makeTile(boolean dark) { // 图案完全由本类的坐标和颜色生成，与聊天、网络或主题资源无关。
        Bitmap tile = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888); // 用固定内存容纳不透明底色和抗锯齿线条。
        Canvas canvas = new Canvas(tile); // 只在创建缓存时将图案写到这个小块。
        canvas.drawColor(dark ? 0xFF1C2C39 : 0xFFE1ECF0); // 先覆盖整个小块，平铺时不会洇出宿主背景。
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG); // 低对比线条保持清晰但不与消息正文争抢注意力。
        ink.setColor(dark ? 0xFF2B4050 : 0xFFCDDFE6); // 主题只改变线稿配色，不改变纸鸢形状。
        ink.setStyle(Paint.Style.STROKE); // 纸鸢仅描边，保留图案内的大片留白。
        ink.setStrokeJoin(Paint.Join.ROUND); // 圆化折线交点，避免尖角像素凸出。
        ink.setStrokeCap(Paint.Cap.ROUND); // 为放风筝的尾线绘制柔和收笔。
        ink.setStrokeWidth(1.1f); // 设置基准密度下的细线宽度。
        Path kites = new Path(); // 两只纸鸢共用一次描画的轮廓。
        kite(kites, 25f, 24f, 9f, 1f); // 左上放较大的向右纸鸢，图形不碰小块边缘。
        kite(kites, 69f, 64f, 7f, -1f); // 右下以反向小纸鸢错落重复，减弱网格感。
        canvas.drawPath(kites, ink); // 用一笔绘出纸鸢轮廓和尾线。
        ink.setStyle(Paint.Style.FILL); // 星点使用实心圆，不画成抢眼的光斑。
        canvas.drawCircle(71f, 18f, 1.2f, ink); // 右上留一枚较小的星点。
        canvas.drawCircle(15f, 68f, 1.6f, ink); // 左下补一枚星点，保持空白区域平衡。
        canvas.drawCircle(45f, 86f, 1f, ink); // 靠下的细点打散重复节奏，但仍留有拼接余量。
        tile.setHasAlpha(false); // 底色已填满；图案本身不要求对页面做透明混合。
        return tile; // 着色器只读该共享图块，后续绘制不再生成或修改它。
    }

    private static void kite(Path path, float x, float y, float size, float direction) { // 用局部坐标添加比例一致的风筝与风向尾线。
        float wing = size * direction; // 只镜像横向偏移，不改变纸鸢纵向开口。
        path.moveTo(x, y - size); // 从纸鸢的顶点开始闭合轮廓。
        path.lineTo(x + wing, y - 0.25f * size); // 外侧翼比内侧翼略宽，形成非对称纸面。
        path.lineTo(x, y + size); // 收至纸鸢底点，作为尾线挂点。
        path.lineTo(x - 0.65f * wing, y - 0.25f * size); // 绘出较短的另一侧翼。
        path.close(); // 回到顶点闭合纸鸢外框。
        path.moveTo(x, y + size); // 尾线单独起笔，避免闭合线被当成尾巴。
        path.rQuadTo(0.9f * wing, 0.5f * size, 0.25f * wing, 1.2f * size); // 一段短曲线表示随风的线，不需要随机或动画。
    }

    private static final class PatternDrawable extends Drawable { // 独立的着色器矩阵、透明度与滤色状态不会串到预览或其他窗口。
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG); // 只在初始化时分配画笔，密度换算时保持线稿平滑。

        PatternDrawable(Bitmap tile, float density) { // 把小块纹样转换成可无限平铺的固定着色器。
            BitmapShader shader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); // 横纵均重复，不需要逐块调用画布。
            Matrix scale = new Matrix(); // 仅在创建时分配，不进入绘制循环。
            scale.setScale(density, density); // 让图案在不同像素密度窗口保持相同的 dp 尺寸。
            shader.setLocalMatrix(scale); // 以背景局部坐标为基准，不读取列表位置或消息状态。
            paint.setShader(shader); // 最终在背景边界内一次着色完成。
        }

        @Override // Drawable 交付的边界来自当前预览或聊天容器。
        public void draw(Canvas canvas) { // 滚动或重绘时只有一次填充，不读盘、不生成图案。
            canvas.drawRect(getBounds(), paint); // 只覆盖当前容器边界，不描绘外部控件。
        }

        @Override // 透明度由调用方显式设置，默认壁纸保持完全不透明。
        public void setAlpha(int alpha) { // 对单次图案填充应用同一个透明度。
            int clamped = Math.max(0, Math.min(255, alpha)); // 防止越界参数破坏画笔状态。
            if (paint.getAlpha() == clamped) return; // 相同值不触发额外重绘。
            paint.setAlpha(clamped); // 不修改其他窗口共用的位图。
            invalidateSelf(); // 只通知本 Drawable 的宿主重新绘制。
        }

        @Override // 向调用方返回当前实际的透明度。
        public int getAlpha() { // 与画布正在使用的 Paint 保持一致。
            return paint.getAlpha(); // 其他窗口的背景状态不会影响此值。
        }

        @Override // 遵守系统对 Drawable 的颜色过滤约定。
        public void setColorFilter(ColorFilter filter) { // 过滤器仅用于此背景，不是默认壁纸效果。
            paint.setColorFilter(filter); // 接受 null 以恢复原本的调色。
            invalidateSelf(); // 新的颜色过滤只重绘本实例。
        }

        @Override // 对可能改变 alpha 的滤色保守报告，避免系统误认完全覆盖。
        public int getOpacity() { // 完全不透明的正常背景允许系统应用覆盖优化。
            return getAlpha() == 255 && paint.getColorFilter() == null ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT; // 不对外部传入的过滤器作不透明承诺。
        }
    }
}
