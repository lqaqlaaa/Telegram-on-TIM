package io.github.lqaqlaaa.tot; // 供工厂与正文适配器共用同一套宿主配色规则。

import android.content.Context; // 仅在宿主主题不可用时读取当前界面的资源。
import android.content.res.Configuration; // 提取资源配置中的夜间模式位。
import android.content.res.ColorStateList; // 归还控件原始状态色，避免列表复用时把上条颜色带到下一条。
import android.view.View; // 将可逆前景调整限制在已确认的正文或文件表面。
import android.view.ViewGroup; // 仅在限定深度内遍历已确认的卡片。
import android.widget.TextView; // 使用公开颜色接口，不读取文字内容。
import java.util.ArrayDeque; // 按修改的逆序恢复文字颜色。
import java.lang.reflect.Method; // 缓存主题查询入口，不缓存查询结果。
import java.lang.reflect.Modifier; // 确认入口无需宿主实例即可调用。

final class HostPalette { // 隔离 TIM 主题查询与不依赖 Android 的底色计算。
    private static volatile Method nightQuery; // 跨线程发布校验后的方法，空值表示改读资源。

    private static volatile int lastSignal; // 仅去重主题来源和昼夜变化的诊断，不用于决定下一次配色。

    private HostPalette() {} // 配色不持有界面状态，无需实例化。

    static void install(ClassLoader loader) { // 只在安装时解析 TIM 4.1.0 的公开主题接口。
        try { // 主题接口不可用时不阻断其他界面适配。
            Class<?> theme = loader.loadClass("com.tencent.mobileqq.utils.QQTheme"); // 使用宿主加载器定位主题类，不主动初始化。
            Method query = theme.getMethod("isNowThemeIsNight"); // 只查找公开且无参数的同名方法。
            nightQuery = Modifier.isStatic(query.getModifiers()) && query.getReturnType() == boolean.class ? query : null; // 只接受静态且返回原始布尔值的入口。
        } catch (Throwable ignored) { // 隔离宿主类加载器和反射解析的失败，安装不向外抛出。
            nightQuery = null; // 重装失败时不得沿用旧加载器的方法。
        }
    }

    static boolean night(Context context) { // 每次绘制重新判断，跟随 TIM 独立换肤。
        Method query = nightQuery; // 本次只取一次方法引用，避免检查和调用之间被替换。
        if (query != null) { // 仅在入口已通过签名校验时询问宿主。
            try { // 宿主主题可能尚未初始化完成。
                return signal((boolean) query.invoke(null), true); // 直接采用本次结果，日间也优先于资源配置。
            } catch (Throwable ignored) { // 本次调用失败就回退资源，下次仍允许重试。
            }
        }
        if (context == null) return signal(false, false); // 没有可查询的界面时按非夜间处理。
        int mode = context.getResources().getConfiguration().uiMode; // 读取此刻的窗口配置，不持有上下文。
        return signal((mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES, false); // 忽略设备类型位，仅明确的夜间标志为真。
    }

    private static boolean signal(boolean night, boolean tim) { // 每次读取均采用新结果，切换来源时也要让用户看见。
        int state = (tim ? 1 : 3) + (night ? 1 : 0); // 四种组合不与未初始化的零值重合。
        if (lastSignal != state) { // 连续消息不逐条报告相同结果。
            lastSignal = state; // 即使下一次换肤仍须重新向 TIM 查询，不能用该标记替代查询。
            TotEntry.log((tim ? "主题来源 TIM QQTheme：" : "TIM 主题查询不可用，按窗口配置回退：") + (night ? "深色。" : "浅色。")); // 不输出主题编号或会话信息。
        }
        return night; // 回传刚刚实际取得的模式，不根据旧气泡亮度猜测开关。
    }

    static int standardFill(boolean outgoing, boolean night, int source) { // 仅对已验证的标准气泡允许深色接收端的半透明叠色。
        if (!outgoing && night && (source >>> 24) != 0) return Appearance.current().fill(false, true); // 即使强制日间也以同一份用户设置为准。
        return fill(outgoing, night, source); // 对透明占位和其他方向继续保留保护条件。
    }

    static int fill(boolean outgoing, boolean night, int source) { // 已核对且能一起调整前景的普通文字、文件和引用共用该路径。
        return (source >>> 24) == 255 ? Appearance.current().fill(outgoing, night) : source; // 空底、动画和半透明皮肤不强制补色。
    }

    static int fallback(boolean outgoing, boolean night, int source) { // 未取得正文控件时，必须假设原生白字仍在。
        if (!outgoing && night && (source >>> 24) != 0) return BubbleTheme.color(false, true); // 夜间接收只在非空槽铺暗底。
        if ((source >>> 24) != 255) return source; // 其他半透明底保留原样。
        if (night) return BubbleTheme.color(outgoing, true); // TIM 夜间仍可能交付白底或默认蓝底，不能再按原底亮度筛选。
        double red = linear(source >>> 16); // 将红通道移至最低八位并解码。
        double green = linear(source >>> 8); // 将绿通道移至最低八位并解码。
        double blue = linear(source); // 蓝通道已经位于最低八位。
        float y = (float) (0.2126 * red + 0.7152 * green + 0.0722 * blue); // 按线性 sRGB 权重求相对亮度，与主题阈值使用相同精度。
        if (!outgoing && y <= 0.40f) return BubbleTheme.color(false, true); // 按现有深底上限为接收侧保留可搭配白字的暗底。
        return BubbleTheme.forSurface(outgoing, false, source, y); // 日间浅底、深绿发送及中间亮度保护均由原规则决定。
    }

    private static double luminance(int argb) { // 使用线性 sRGB 比较实际底色与字体，无需读取绘制内容。
        return 0.2126 * linear(argb >>> 16) + 0.7152 * linear(argb >>> 8) + 0.0722 * linear(argb); // 解码三个分量并按视觉权重合成。
    }

    static int ink(int fill) { // 比较黑、白两种纯色正文的可读性。
        double y = luminance(fill) + 0.05; // 对比度公式要求在两个亮度上各加 0.05。
        return y / 0.05 >= 1.05 / y ? 0xFF000000 : 0xFFFFFFFF; // 取对比更高的一侧，兼容自选中灰色。
    }

    static Runnable recolor(View target, int fill) { // 调用方在重绑前执行返回的清理动作。
        ArrayDeque<Runnable> undo = new ArrayDeque<>(); // 仅为本次实际改色的控件登记恢复操作。
        Runnable restore = () -> { // 可重复清理同一批，避免已恢复控件再次被修改。
            while (!undo.isEmpty()) { // 一项失效不影响同卡片其他控件。
                try { undo.pop().run(); } catch (RuntimeException | LinkageError ignored) { /* 失效的宿主控件交回原生重绑。 */ }
            }
        };
        try { // 只处理标准文字、已知快速文字或其卡片直属子树。
            paint(target, fill, ink(fill), 0, undo); // 从已核过的局部入口向下找，不跨行。
            return restore; // 交给绑定持有者，在换人前归还。
        } catch (RuntimeException | LinkageError error) { // 失败时回滚已写的部分。
            restore.run(); // 不能留下半张已改色卡片。
            throw error; // 由上层按类型限次诊断。
        }
    }

    private static ColorStateList foreground(ColorStateList original, int color) { // 创建本次绑定专有的对象，避免 valueOf 缓存让同色重写冒充本次改动。
        if (!original.isStateful()) return new ColorStateList(new int[][]{new int[0]}, new int[]{color}); // 静态颜色也以独立对象做归还凭据。
        int enabled = android.R.attr.state_enabled; // 保留原生禁用态与按压反馈所需的选择条件。
        int[] special = {android.R.attr.state_pressed, android.R.attr.state_selected, android.R.attr.state_activated, android.R.attr.state_focused}; // 不把普通阅读色硬套给操作中的控件。
        int[][] states = new int[special.length + 2][]; // 首项禁用，中间为交互态，末项为普通正文。
        int[] palette = new int[states.length]; // 逐项构造与状态条件等长的颜色表。
        states[0] = new int[]{-enabled}; // 禁用状态优先于当前选中状态。
        int normal = original.getColorForState(new int[]{enabled}, original.getDefaultColor()); // 先取得正常启用时的实际基色。
        int disabled = original.getColorForState(new int[0], normal); // 保留宿主专门给禁用态的变化。
        palette[0] = disabled == normal ? color : disabled; // 没有独立禁用色才同步新前景。
        for (int i = 0; i < special.length; i++) { // 分别保留按压、选择、激活和焦点颜色。
            states[i + 1] = new int[]{enabled, special[i]}; // 当前操作仅对已启用的控件生效。
            int before = original.getColorForState(states[i + 1], normal); // 不复制或读取任何文字内容。
            palette[i + 1] = before == normal ? color : before; // 无特殊反馈时使用对比度更高的阅读色。
        }
        states[states.length - 1] = new int[0]; // 末项匹配所有剩余状态。
        palette[palette.length - 1] = color; // 普通正文随用户选择的气泡底反转。
        return new ColorStateList(states, palette); // 保存独立身份，重绑时只恢复仍属于本次的对象。
    }

    private static boolean keep(ColorStateList original, int color, int fill, int depth) { // 标准和快速控件共用前景保护条件。
        if (original == null) return true; // 缺失原色时不做不可逆写入。
        int base = original.getColorForState(new int[]{android.R.attr.state_enabled}, original.getDefaultColor()); // 不拿按下瞬间的颜色当常态。
        if (base == color || (base >>> 24) == 0) return true; // 不重复改色或显示刻意隐藏的内容。
        double fg = luminance(base) + 0.05; // 取线性前景亮度。
        double bg = luminance(fill) + 0.05; // 使用实际快照的气泡亮度。
        return depth > 0 && Math.max(fg, bg) >= 4.5 * Math.min(fg, bg); // 内卡强调色仍可读时保留。
    }

    private static void paint(View view, int fill, int color, int depth, ArrayDeque<Runnable> undo) { // 深度和数量有界，避免误入整页。
        if (view == null || depth > 7 || (depth > 0 && view.getVisibility() != View.VISIBLE)) return; // 主体可先于显示完成绑定，子树则只处理可见项。
        if (view instanceof TextView text) { // 标准控件使用颜色表公开接口。
            ColorStateList original = text.getTextColors(); // 保存完整状态表，复用时无损归还。
            if (keep(original, color, fill, depth)) return; // 可保留的基色不动。
            ColorStateList applied = foreground(original, color); // 创建仅属于本次设置的状态表。
            undo.push(() -> { // 先登记撤销以覆盖写入异常。
                if (text.getTextColors() == applied) text.setTextColor(original); // 宿主后续写入即使同色也不覆盖。
            });
            text.setTextColor(applied); // 同步前景色，不修改富文本内容。
        } else if ("com.tencent.qqnt.aio.widget.AIOMsgFasterTextView".equals(view.getClass().getName()) || "com.tencent.qqnt.aio.widget.SelectableFasterTextView".equals(view.getClass().getName())) { // 引用和普通快速文字都不是标准 TextView。
            try { // TIM 4050 的 FasterTextView 公开的是成对的颜色表方法。
                Method read = view.getClass().getMethod("getTextColors"); // 不调用该继承链不存在的 getCurrentTextColor。
                Method write = view.getClass().getMethod("setTextColor", ColorStateList.class); // 使用不丢状态的重载。
                if (read.getReturnType() != ColorStateList.class || write.getReturnType() != void.class) throw new NoSuchMethodException(); // 不同版本的接口不得盲写。
                ColorStateList original = (ColorStateList) read.invoke(view); // 取得当前控件的真实状态表。
                if (keep(original, color, fill, depth)) return; // 跳过透明占位和未变化的颜色。
                ColorStateList applied = foreground(original, color); // 使用独占状态表以允许条件归还。
                undo.push(() -> { // 让原生后续重绑优先。
                    try { // 控件失效时不打断其他恢复项。
                        if (read.invoke(view) == applied) write.invoke(view, original); // 仅撤销本次写入。
                    } catch (ReflectiveOperationException ignored) { /* 反射接口不可用时由原生重绑接管。 */ }
                });
                write.invoke(view, applied); // 与标准文字采用同一颜色规则。
            } catch (ReflectiveOperationException failure) { // 不允许更换浅底后遗留快速白字。
                throw new IllegalStateException(failure); // 外层会一起撤回本次前景和底板。
            }
        } else if (view instanceof ViewGroup group && group.getChildCount() <= 24) { // 限制递归范围为小型卡片内容。
            for (int i = 0; i < group.getChildCount(); i++) paint(group.getChildAt(i), fill, color, depth + 1, undo); // 共享局部撤销栈。
        }
    }

    private static double linear(int channel) { // 将低八位的 sRGB 编码转换为线性光强。
        double s = (channel & 0xFF) / 255.0; // 屏蔽高位其他通道并归一化到零至一。
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4); // 暗部用线性段，其余按标准幂函数解码。
    }
}
