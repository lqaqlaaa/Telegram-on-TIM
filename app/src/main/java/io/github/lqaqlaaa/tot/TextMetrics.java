package io.github.lqaqlaaa.tot; // 在文字绑定期间临时调整排版，不参与背景与选择容器的处理。

import android.graphics.Paint; // 只读取字体尺寸和行距，不测量正文。
import android.os.Build; // 仅在提供字号单位和非线性反算的系统上调用相应接口。
import android.util.DisplayMetrics; // 使用文字控件所在窗口的字体缩放配置。
import android.util.TypedValue; // 让系统完成字号单位与像素之间的换算。
import android.view.View; // 背景承载层和快速控件都支持视图最小高度。
import android.widget.TextView; // 通过公开接口管理标准控件的字号、行距和独立的文字高度下限。
import java.lang.reflect.Method; // 快速控件仅按公开方法名访问排版属性。
import java.lang.reflect.Modifier; // 拒绝把实例排版错误地写成全局设置。
import java.util.ArrayDeque; // 为本次绑定保存可逐项撤销的修改，不把视图放入静态索引。

final class TextMetrics { // 调用方在主线程换好底图和内距后使用本类。
    private static final float SIZE_SP = 16f; // 字号和行框共用同一个缩放起点。
    private static Fast fast; // 仅复用快速控件的公开方法，不持有任何控件实例。

    private interface Undo { // 将反射清理与普通属性清理放入同一个撤销序列。
        void restore() throws Exception; // 允许反射异常交由统一的清理逻辑处理。
    }

    static Runnable apply(View target, View text, BubbleLayout box) throws Exception { // 成功时总是交付非空且可重复调用的清理操作。
        if (target == null || text == null) throw new IllegalArgumentException(); // 缺少任一层都不开始改动。
        DisplayMetrics display = text.getResources().getDisplayMetrics(); // 每次绑定读取当前窗口配置，避免缓存旧字号比例。
        float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SIZE_SP, display); // 保留系统对大字号的非线性缩放。
        LineBox frame = LineBox.of(box, px); // 得到纯文字行框及只计算一次内外间距的完整下限。
        if (frame == null) throw new IllegalArgumentException(); // 让调用方连同已经替换的背景一起回退。
        ArrayDeque<Undo> undo = new ArrayDeque<>(8); // 每次调用独立保存原值，避免复用控件时互相覆盖。
        try { // 所有写入都先登记逆操作，兼容写入一半才抛错的控件。
            int inner = target == text ? frame.minimum : frame.line; // 中间层承担气泡内距时文字层不得再叠加一次。
            if (text instanceof TextView label) { // 标准控件不通过反射访问。
                standard(label, display, px, frame, inner, undo); // 同步字号、行距及文字控件自己的高度模式。
            } else if ("com.tencent.qqnt.aio.widget.AIOMsgFasterTextView".equals(text.getClass().getName())) { // 只对现有适配的快速控件开放反射。
                if (fast == null || fast.type != text.getClass()) fast = new Fast(text.getClass()); // 类加载器变化时重新核对方法。
                fast.apply(text, px, frame, inner, undo); // 仅写入能够保存原值的公开属性。
            } else throw new NoSuchMethodException(); // 未识别的控件交由宿主继续排版。
            if (target != text) minimum(text, inner, undo); // 消除子控件原来的整气泡下限，保留自然多行高度。
            minimum(target, frame.minimum, undo); // 外层下限随上下外间隙变化，不能再与旧固定下限取最大值。
            return () -> restore(undo, null); // 重绑前逐项弹出，重复清理不会再覆盖宿主新值。
        } catch (Exception | Error failure) { // 任一写入失败时不能遗留部分排版。
            restore(undo, failure); // 继续尝试其余恢复动作，不用清理异常掩盖原始故障。
            throw failure; // 交给调用方恢复背景和控件内距。
        }
    }

    private static void minimum(View view, int height, ArrayDeque<Undo> undo) { // 视图最小高度与文字控件的最小行数是独立约束。
        int old = view.getMinimumHeight(); // 保存原始视图下限而不是上一次实际测量高度。
        if (old == height) return; // 未改动的属性不在重绑时回写。
        undo.push(() -> view.setMinimumHeight(old)); // 先记原值，允许撤回设置过程中发生的异常。
        view.setMinimumHeight(height); // 只替换下限，不锁定布局高度或行数。
    }

    private static void standard(TextView view, DisplayMetrics display, float px, LineBox frame, int height, ArrayDeque<Undo> undo) { // 标准路径保留原有换行、最大行数和选区。
        if (view.getAutoSizeTextType() != TextView.AUTO_SIZE_TEXT_TYPE_NONE) throw new IllegalStateException(); // 自动调字号会忽略手动设置，不能擅自关掉宿主策略。
        float oldPx = view.getTextSize(); // 原始字号由公开接口按像素返回。
        float extra = view.getLineSpacingExtra(); // 改字号之前读取宿主额外行距。
        float multiplier = view.getLineSpacingMultiplier(); // 倍率与额外行距必须配对恢复。
        boolean trim = view.getIncludeFontPadding(); // 在调整字号之前记录字体留白的原始状态。
        boolean mayRespace = oldPx != px || trim; // 字号或字体留白变化可能连带重算行距。
        if (mayRespace) undo.addLast(() -> view.setLineSpacing(extra, multiplier)); // 提前登记，字号写入抛错或恰好算到目标行距时也能最后还原。
        if (oldPx != px) { // 已是目标大小时不切换原来的字号单位。
            int unit = Build.VERSION.SDK_INT >= 30 ? view.getTextSizeUnit() : TypedValue.COMPLEX_UNIT_PX; // 旧系统没有公开单位时按原像素恢复。
            float old = Build.VERSION.SDK_INT >= 34 ? TypedValue.deriveDimension(unit, oldPx, display) : oldPx / TypedValue.applyDimension(unit, 1f, display); // 新版按曲线反算，旧版按对应单位的线性倍率还原。
            if (!Float.isFinite(old) || old < 0f) throw new IllegalStateException(); // 不能确定原值时拒绝不可逆的字号调整。
            undo.push(() -> view.setTextSize(unit, old)); // 原单位和数值成对交还，避免把像素当成缩放字号。
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, SIZE_SP); // 使用系统字号接口，不直接改画笔或重新设置文本。
        }
        if (trim) { // 只撤销原先开启的字体附加留白，不改变视图四边内距。
            undo.push(() -> view.setIncludeFontPadding(true)); // 只对原本开启附加留白的控件登记恢复。
            view.setIncludeFontPadding(false); // 单行以自然字身和统一行框为基准。
        }
        int wanted = frame.extra(view.getPaint().getFontMetricsInt(null)); // 在目标字号生效后测量自然行距，较高字体不压缩。
        if (view.getLineSpacingExtra() != wanted || view.getLineSpacingMultiplier() != 1f) { // 不重复提交相同的排版参数。
            if (!mayRespace) undo.addLast(() -> view.setLineSpacing(extra, multiplier)); // 只有未预登记的独立行距写入才需补记一次。
            view.setLineSpacing(wanted, 1f); // 仅补足多行之间的差距，不改变分行和选区策略。
        }
        int pixels = view.getMinHeight(); // 文字控件可能另有独立于视图下限的像素约束。
        if (pixels == height) return; // 像素模式已匹配则保留原设置。
        if (pixels >= 0) { // 原先以像素计量时须替换旧固定值，而不是继续托底。
            undo.push(() -> view.setMinHeight(pixels)); // 清理时恢复原像素下限。
        } else { // 原先以行数计量时不可把负的像素哨兵写回。
            int lines = view.getMinLines(); // 保存原来的行数模式和具体值。
            if (lines < 0) throw new IllegalStateException(); // 两种模式均无法辨认时拒绝覆盖。
            undo.push(() -> view.setMinLines(lines)); // 恢复宿主原有的最少行数，不接触最多行数。
        }
        view.setMinHeight(height); // 只替换文字层下限，不调用会截断多行的固定高度接口。
    }

    private static final class Fast { // 只缓存已知快速控件排版接口，缺少可选方法时保留对应宿主属性。
        final Class<?> type; // 校验方法所属的实际类，避免跨类加载器复用。
        final Method setSize; // 使用与原适配器一致的单位和数值双参数方法。
        final Method getSize; // 优先读取公开像素字号，缺失时使用画笔原值。
        final Method paint; // 仅在返回类型确认为画笔时读取字体度量。
        final Method getPad; // 与开关写方法配对保存字体自带留白。
        final Method setPad; // 不操作视图的四边内距。
        final Method getExtra; // 读取额外行距以支持恢复。
        final Method getMultiplier; // 读取行距倍率以支持恢复。
        final Method setSpacing; // 仅在两项旧值及自然行距均可取得时使用。
        final Method getMin; // 部分快速控件另有独立的文字像素下限。
        final Method setMin; // 只配对覆盖能还原的像素下限。

        Fast(Class<?> type) throws NoSuchMethodException { // 首次遇到该类时集中解析，滚动期间复用签名。
            this.type = type; // 固定本组接口所属的控件类型。
            setSize = method("setTextSize", int.class, float.class); // 只匹配双参数字号接口。
            getSize = method("getTextSize"); // 查找无参字号读取方法，不访问文字内容。
            Method candidate = method("getPaint"); // 优先识别与标准控件同名的公开画笔接口。
            if (candidate == null || !Paint.class.isAssignableFrom(candidate.getReturnType())) candidate = method("getTextPaint"); // 兼容单独提供文字画笔的实现。
            paint = candidate != null && Paint.class.isAssignableFrom(candidate.getReturnType()) ? candidate : null; // 排除同名但并非画笔的返回类型。
            if (setSize == null || (getSize == null && paint == null)) throw new NoSuchMethodException(); // 禁止只改字号却没有恢复途径。
            getPad = method("getIncludeFontPadding"); // 不猜测没有读取接口时的开关默认值。
            setPad = method("setIncludeFontPadding", boolean.class); // 只允许布尔类型的留白开关。
            getExtra = method("getLineSpacingExtra"); // 只获取额外行距数值。
            getMultiplier = method("getLineSpacingMultiplier"); // 只获取原行距倍率。
            setSpacing = method("setLineSpacing", float.class, float.class); // 要求与标准行距接口相同的参数顺序和类型。
            getMin = method("getMinHeight"); // 查找可选的独立文字下限读取接口。
            setMin = method("setMinHeight", int.class); // 不把设置固定高度的方法当成最小高度接口。
        }

        private Method method(String name, Class<?>... params) { // 不访问私有字段或遍历宿主对象。
            try { // 只解析指定签名的公开方法。
                Method found = type.getMethod(name, params); // 同时支持由快速控件基类提供的排版方法。
                return Modifier.isStatic(found.getModifiers()) ? null : found; // 不能对静态方法做逐行改写。
            } catch (NoSuchMethodException absent) { // 可选能力缺失不影响已有的字号与视图下限。
                return null; // 由调用点决定是否具备成对读写条件。
            }
        }

        void apply(View view, float px, LineBox frame, int height, ArrayDeque<Undo> undo) throws Exception { // 快速控件不是标准文字控件，不能强制转换。
            float old = getSize != null ? ((Number) getSize.invoke(view)).floatValue() : ((Paint) paint.invoke(view)).getTextSize(); // 仅读取原像素字号，不持有宿主画笔。
            if (!Float.isFinite(old) || old < 0f) throw new IllegalStateException(); // 无效原值不能用于重绑前恢复。
            boolean trim = getPad != null && setPad != null && Boolean.TRUE.equals(getPad.invoke(view)); // 把可恢复的字体留白状态读在字号写入之前。
            boolean spacing = getExtra != null && getMultiplier != null && setSpacing != null; // 没有完整读写能力时不猜测原行距。
            float extra = spacing ? ((Number) getExtra.invoke(view)).floatValue() : 0f; // 保留调整字号和留白之前的真实额外行距。
            float multiplier = spacing ? ((Number) getMultiplier.invoke(view)).floatValue() : 1f; // 原倍率和额外行距必须来自同一份未修改的快照。
            int original = getMin != null && setMin != null ? ((Number) getMin.invoke(view)).intValue() : -1; // 先保存可还原的像素下限，负值保留宿主计量模式。
            boolean mayRespace = old != px || trim; // 调字号和去留白都可能触发控件内部重排行距。
            if (spacing && mayRespace) undo.addLast(() -> setSpacing.invoke(view, extra, multiplier)); // 即使字号写入中途失败，也在字号回退后恢复原行距。
            if (old != px) { // 字号一致时不触发额外的控件重排。
                undo.push(() -> setSize.invoke(view, TypedValue.COMPLEX_UNIT_PX, old)); // 快速接口返回的像素不能再次按字体比例放大。
                setSize.invoke(view, TypedValue.COMPLEX_UNIT_SP, SIZE_SP); // 与标准路径使用同一个系统缩放字号。
            }
            if (trim) { // 只在开关可读写且原值开启时调整。
                undo.push(() -> setPad.invoke(view, true)); // 清理时恢复原字体留白。
                setPad.invoke(view, false); // 不触碰视图内距和选择容器。
            }
            if (paint != null && spacing) { // 没有自然字体度量时只保留恢复能力，不主动改多行排版。
                float wanted = frame.extra(((Paint) paint.invoke(view)).getFontMetricsInt(null)); // 从新字号下的画笔获得自然行距。
                float currentExtra = mayRespace ? ((Number) getExtra.invoke(view)).floatValue() : extra; // 联动后的额外行距只用于判定是否需要写入。
                float currentMultiplier = mayRespace ? ((Number) getMultiplier.invoke(view)).floatValue() : multiplier; // 重新查询倍率，不覆盖恢复快照。
                if (currentExtra != wanted || currentMultiplier != 1f) { // 以改字号后的实际排版而非旧值判断差异。
                    if (!mayRespace) undo.addLast(() -> setSpacing.invoke(view, extra, multiplier)); // 单独调整行距时也登记且只登记一次逆操作。
                    setSpacing.invoke(view, wanted, 1f); // 不设置固定行数，较高字体仍能撑开多行布局。
                }
            }
            if (original >= 0 && original != height) { // 不覆盖负数表示的其他下限模式。
                undo.push(() -> setMin.invoke(view, original)); // 还原字号调整前记录的宿主像素下限。
                setMin.invoke(view, height); // 子层只用行框，同层使用含间距的总下限。
            }
        }
    }

    private static void restore(ArrayDeque<Undo> undo, Throwable original) { // 失败回退和正常重绑共用一次性恢复序列。
        Throwable failure = original; // 应用失败优先保留原始异常，正常清理则记录首个失败。
        while (!undo.isEmpty()) { // 即使某个属性拒绝还原也继续处理其余属性。
            try { // 每个动作独立处理，避免一次反射失败阻断全部恢复。
                undo.pop().restore(); // 执行前先移除，重复调用时不再写回旧值。
            } catch (Exception | Error error) { // 收集清理过程的异常，不输出控件或正文信息。
                if (failure == null) failure = error; // 正常清理记录第一项失败。
                else if (failure != error) failure.addSuppressed(error); // 其他失败附到原异常，避免异常自引用。
            }
        }
        if (original == null && failure != null) throw new IllegalStateException(failure); // 正常重绑时让调用方感知清理失败，异常回退由外层重抛。
    }
}
