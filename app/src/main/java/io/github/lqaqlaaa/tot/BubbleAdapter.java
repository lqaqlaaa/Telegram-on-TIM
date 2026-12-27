package io.github.lqaqlaaa.tot; // 将宿主 Android 绘制逻辑与纯 Java 主题隔离。

import android.content.Context; // 使用气泡自身的资源配置，不缓存页面。
import android.content.res.ColorStateList; // 识别纯色填充并保留有状态的宿主皮肤。
import android.content.res.Configuration; // 区分已知的日间与夜间标志。
import android.content.res.Resources; // 读取当前密度并按同一资源环境复制图层。
import android.graphics.Color; // 使用 Android 的 sRGB 亮度和透明度计算。
import android.graphics.Rect; // 传递原图形的内容内边距。
import android.graphics.drawable.Drawable; // 检查原图形可否通过常量状态复制。
import android.graphics.drawable.GradientDrawable; // 检查宿主原图是否为标准纯色矩形。
import android.graphics.drawable.LayerDrawable; // 在独立图层上调整绘制边界而不改变布局参数。
import android.graphics.drawable.ShapeDrawable; // 承载与设置页相同的分组轮廓。
import java.util.concurrent.atomic.AtomicBoolean; // 共享启用状态并限制日志频率。
import de.robv.android.xposed.XC_MethodHook; // 只处理原工厂正常返回的结果。

final class BubbleAdapter extends XC_MethodHook { // 收发两侧各有一个独立回调，不共享可变 Drawable。
    private final boolean outgoing; // 注册时确定方向，不通过消息内容猜测。
    private final AtomicBoolean ready; // 两侧注册完成后才可替换结果。
    private final AtomicBoolean applied = new AtomicBoolean(); // 每个方向只记录第一次实际应用。
    private final AtomicBoolean skipped = new AtomicBoolean(); // 避免不兼容的图层在滚动时反复刷屏。

    BubbleAdapter(boolean outgoing, AtomicBoolean ready) { // 绑定固定方向和共享的就绪闸门。
        this.outgoing = outgoing; // 为本回调固定配色方向。
        this.ready = ready; // 任何一侧注册失败都不影响原绘制。
    }

    @Override // 使用原工厂返回后事件，保留原生布局参数。
    protected void afterHookedMethod(MethodHookParam param) { // 不访问输入文字、账号或消息记录。
        if (!ready.get() || param.hasThrowable()) return; // 未启用或宿主已有异常时保持不变。
        try { // 仅在副本制作完全成功后替换返回值。
            Context context = (Context) param.args[0]; // 使用原方法绘制时收到的上下文。
            Object result = param.getResult(); // 获取本次背景而非持有整个消息控件。
            if (context == null || !(result instanceof LayerDrawable)) { // 未识别的背景包括空值与其他模块的自定义返回。
                skip("背景并非预期图层"); // 为用户提供排查其他气泡模块的线索。
                return; // 不将未识别类型替换成默认图形。
            }
            BubblePosition position = BubblePosition.from(param.args[1]); // 按本行的宿主样式分组，不依赖列表回调的先后顺序。
            LayerDrawable styled = copy((LayerDrawable) result, context.getResources(), position); // 在隔离副本上绘制当前行的连接边。
            if (styled == null) return; // 无法安全修改时沿用 TIM 原对象。
            param.setResult(styled); // 不改变调用参数，只交付经过检查的新背景。
            if (applied.compareAndSet(false, true)) TotEntry.log(side() + "工厂已按分组返回背景，等待正文绑定。"); // 只确认工厂交付，不声称界面已显示。
        } catch (RuntimeException | LinkageError error) { // 禁止异常沿正常 UI 绘制路径传播。
            skip("绘制适配异常：" + error.getClass().getSimpleName()); // 仅记录类型，不输出可能包含数据的异常文本。
        }
    }

    private LayerDrawable copy(LayerDrawable original, Resources res, BubblePosition position) { // 仅复制本版确认的单层矩形气泡。
        int mode = res.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK; // 逐次读取日夜模式，避免切换后颜色残留。
        float density = res.getDisplayMetrics().density; // 让圆角、分组外间距和正文使用同一屏幕密度。
        BubbleLayout layout = BubbleLayout.of(outgoing, position, density); // 一次计算绝对留白，不对旧内缩继续加减。
        float radius = BubbleTheme.radiusPx(density); // 尺寸规则与设置页预览共用一份实现。
        if (layout == null || radius <= 0f || (mode != Configuration.UI_MODE_NIGHT_YES && mode != Configuration.UI_MODE_NIGHT_NO)) { // 未知配置不推断正文颜色。
            skip("密度或日夜模式未知"); // 标识资源配置问题。
            return null; // 交回宿主背景。
        }
        if (original.getClass() != LayerDrawable.class || original.getNumberOfLayers() != 1 || original.isStateful()) { // 多层、按压状态或自定义皮肤不可扁平化。
            skip("自定义、多层或有状态背景"); // 指明样式没有覆盖的原因。
            return null; // 不损坏选择态或其他插件的皮肤。
        }
        Drawable base = original.getDrawable(0); // 仅检查单层中的图形，不读取宿主界面数据。
        Drawable.ConstantState state = original.getConstantState(); // 取得复制原图层所需的常量状态。
        if (state == null || base == null || base.getClass() != GradientDrawable.class) { // 不复制无法还原的资源或自定义图形。
            skip("图层不可复制或不是标准形状"); // 未知图形仅提醒一次。
            return null; // 继续返回原始对象。
        }
        LayerDrawable clone = (LayerDrawable) state.newDrawable(res).mutate(); // 断开共享状态，避免其他列表项跟着变色。
        GradientDrawable shape = (GradientDrawable) clone.getDrawable(0); // 在副本上查找唯一填充形状。
        ColorStateList colors = shape.getColor(); // API 24 起即可读取纯色；渐变没有可用的纯色填充。
        if (shape == base || shape.getShape() != GradientDrawable.RECTANGLE || colors == null || colors.isStateful()) { // 不替换有状态或非矩形图形。
            skip("非独立的纯色矩形"); // 复用检测与形状检测使用同一类诊断。
            return null; // 对不安全的图层不做任何改写。
        }
        int source = colors.getDefaultColor(); // 仅查看背景色，不查找正文视图或读取文字。
        if (Color.alpha(source) != 255 || base.getAlpha() != 255 || base.getColorFilter() != null) { // 保留透明占位、过渡动画和已有滤镜效果。
            skip("半透明或带滤镜的气泡"); // 说明没有强制覆盖该背景的原因。
            return null; // 不把透明消息区域填成实色。
        }
        boolean night = mode == Configuration.UI_MODE_NIGHT_YES; // 使用绘制上下文而非设置应用的日夜状态。
        int fill = BubbleTheme.forSurface(outgoing, night, source, Color.luminance(source)); // 根据原底色亮度保守选色，不把浅色正文直接放到浅绿底上。
        ShapeDrawable bubble = ClassicBubble.create(outgoing, fill, radius, position); // 仅独立消息和组末绘尾。
        bubble.setIntrinsicWidth(base.getIntrinsicWidth()); // 不改变宿主依据背景测量得到的宽度。
        bubble.setIntrinsicHeight(base.getIntrinsicHeight()); // 保留原有固有高度，包括未指定时的负值。
        Rect padding = new Rect(); // 仅在生成背景时读取一次原形状内边距。
        if (base.getPadding(padding)) bubble.setPadding(padding); // 沿用原形状的内容内距，正文绑定完成后再单独设置控件。
        clone.setDrawable(0, bubble); // 只替换副本的唯一底图，不改宿主共享资源或触摸范围。
        clone.setLayerInset(0, 0, layout.insetTop, 0, layout.insetBottom); // 移除左右各 10 dp 的重复内缩，纵向只保留分组间距。
        return clone; // 上层只接收已完整配置的新图层。
    }

    private void skip(String why) { // 区分不兼容与未开启开关。
        if (skipped.compareAndSet(false, true)) TotEntry.log(side() + "气泡保留原样：" + why); // 同一方向只报首次跳过，避免逐条记录行为。
    }

    private String side() { // 用用户可识别的名称标记日志方向。
        return outgoing ? "发送" : "接收"; // 不记录具体联系人或会话标识。
    }
}
