package io.github.lqaqlaaa.tot; // 将宿主 Android 绘制逻辑与纯 Java 主题隔离。

import android.content.Context; // 使用气泡自身的资源配置，不缓存页面。
import android.content.res.ColorStateList; // 识别纯色填充并保留有状态的宿主皮肤。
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
    private final AtomicBoolean day = new AtomicBoolean(); // 记录本方向日间首次交付。
    private final AtomicBoolean dark = new AtomicBoolean(); // 夜间换肤后独立报告实际改色。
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
            LayerDrawable styled = copy((LayerDrawable) result, context, position); // 以本次界面上下文查主题并生成独立图层。
            if (styled == null) return; // 无法安全修改时沿用 TIM 原对象。
            param.setResult(styled); // 不改变调用参数，只交付经过检查的新背景。
        } catch (RuntimeException | LinkageError error) { // 禁止异常沿正常 UI 绘制路径传播。
            skip("绘制适配异常：" + error.getClass().getSimpleName()); // 仅记录类型，不输出可能包含数据的异常文本。
        }
    }

    private LayerDrawable copy(LayerDrawable original, Context context, BubblePosition position) { // 只处理标准纯色气泡，不接管其他皮肤。
        Resources res = context.getResources(); // 保留当前窗口的物理密度和图层资源。
        float density = res.getDisplayMetrics().density; // 让圆角、分组外间距和正文使用同一屏幕密度。
        BubbleLayout layout = BubbleLayout.of(outgoing, position, density); // 一次计算绝对留白，不对旧内缩继续加减。
        float radius = BubbleTheme.radiusPx(density); // 尺寸规则与设置页预览共用一份实现。
        if (layout == null || radius <= 0f) { // 不因系统与 TIM 的日夜开关不同而跳过。
            skip("气泡尺寸无效"); // 密度异常时保留宿主图层。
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
        boolean night = HostPalette.night(context); // 先采样 TIM 当前开关，不能让接收底的叠色提前跳过查询。
        int fill = HostPalette.standardFill(outgoing, night, source); // 只在已验证的单层纯色矩形上启用夜间接收特例。
        if (Color.alpha(fill) != 255 || base.getAlpha() != 255 || base.getColorFilter() != null || original.getColorFilter() != null) { // 填充色透明度不等同于图层动画或滤镜。
            skip("透明占位、动态透明度、滤镜或受保护皮肤"); // 与找不到主题入口分开报告。
            return null; // 不覆盖动态效果和完全透明的占位图。
        }
        ShapeDrawable bubble = ClassicBubble.create(outgoing, fill, radius, position, source); // 保留工厂原底，正文复用夜间图形时可按新主题重新选色。
        bubble.setIntrinsicWidth(base.getIntrinsicWidth()); // 不改变宿主依据背景测量得到的宽度。
        bubble.setIntrinsicHeight(base.getIntrinsicHeight()); // 保留原有固有高度，包括未指定时的负值。
        Rect padding = new Rect(); // 仅在生成背景时读取一次原形状内边距。
        if (base.getPadding(padding)) bubble.setPadding(padding); // 沿用原形状的内容内距，正文绑定完成后再单独设置控件。
        clone.setDrawable(0, bubble); // 只替换副本的唯一底图，不改宿主共享资源或触摸范围。
        clone.setLayerInset(0, 0, layout.insetTop, 0, layout.insetBottom); // 移除左右各 10 dp 的重复内缩，纵向只保留分组间距。
        AtomicBoolean once = night ? dark : day; // 日夜首个成功结果分别报告。
        if (once.compareAndSet(false, true)) TotEntry.log(side() + (night ? "夜间" : "日间") + (fill == source ? "工厂同色换形。" : "工厂已改色换形。")); // 明确区分同色和改色，不当作最终显示。
        return clone; // 上层只接收已完整配置的新图层。
    }

    private void skip(String why) { // 区分不兼容与未开启开关。
        if (skipped.compareAndSet(false, true)) TotEntry.log(side() + "气泡保留原样：" + why); // 同一方向只报首次跳过，避免逐条记录行为。
    }

    private String side() { // 用用户可识别的名称标记日志方向。
        return outgoing ? "发送" : "接收"; // 不记录具体联系人或会话标识。
    }
}
