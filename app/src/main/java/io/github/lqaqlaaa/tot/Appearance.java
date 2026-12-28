package io.github.lqaqlaaa.tot; // 让设置面板和绘制回调共用同一份不可变快照。

import android.content.Context; // 只使用已经确认的 TIM 主进程上下文。
import android.content.SharedPreferences; // 在 TIM 沙箱内单独存储模块外观，不依赖共享文件权限。

final class Appearance { // 不保留页面、账号或任何聊天内容。
    private static volatile Appearance active = defaults(); // 一次替换全部字段，避免绘制读到一半新一半旧的配置。
    final boolean enabled; // 总开关在下次启动决定是否安装聊天回调。
    final int theme; // 0 跟随、1 经典、2 深蓝、3 日间蓝。
    final int incoming, outgoing; // 两侧独立覆盖，零代表使用所选主题。
    final int radius; // 气泡外圆角以 dp 存储，允许直角。
    final int clock; // 时分、秒、十二小时制及隐藏共五个选项。
    final int size; // 单图或表情的目标长边，零保留原始尺寸。

    Appearance(boolean enabled, int theme, int incoming, int outgoing, int radius, int clock, int size) { // 从表单或本地偏好进入时统一校验。
        this.enabled = enabled; // 保留显式的启用意愿。
        this.theme = theme >= 0 && theme <= 3 ? theme : 0; // 未知主题退回跟随 TIM。
        this.incoming = opaque(incoming); // 不接受会透出壁纸的半透明接收色。
        this.outgoing = opaque(outgoing); // 发送侧同样拒绝损坏的透明度。
        this.radius = radius >= 0 && radius <= 24 ? radius : 12; // 超界回退到默认圆角，避免挤压内容。
        this.clock = clock >= 0 && clock <= 4 ? clock : 0; // 未知格式继续显示时分。
        this.size = size == 0 || (size >= 72 && size <= 240) ? size : 144; // 保留原图选项并限制放大范围。
    }

    private static int opaque(int color) { // 仅允许完整 RGB 覆盖或主题色哨兵。
        return color >>> 24 == 255 ? color : 0; // 黑色由不透明 ARGB 表示，不与零混淆。
    }

    static Appearance defaults() { // 新装与恢复默认使用相同初始值。
        return new Appearance(false, 0, 0, 0, 12, 0, 144); // 默认不改变 TIM，保留可发现的设置入口。
    }

    static Appearance current() { // 热路径只读内存，不在滚动时访问磁盘。
        return active; // 调用者取得这一个版本的所有字段。
    }

    int fill(boolean sent, boolean hostNight) { // 预览与真正的气泡共享同一优先级。
        int override = sent ? outgoing : incoming; // 接收和发送色可以分别恢复主题。
        if (override != 0) return override; // 显式选择的纯色优先于预设。
        if (theme == 3 && sent) return 0xFFE6F2FC; // 取 Telegram Android bluebubbles.attheme 的 chat_outBubble。
        return BubbleTheme.color(sent, theme == 2 || (theme == 0 && hostNight)); // 只有跟随模式读取 TIM 的明暗选择。
    }

    private static SharedPreferences store(Context context) { // 限定键空间，不读写宿主原有设置。
        return context.getSharedPreferences(TotConfig.PREFS, Context.MODE_PRIVATE); // 不导出模块配置，也不保留传入页面。
    }

    static void load(Context context) { // 仅在宿主初始化时加载一次持久值。
        try { // 设置损坏时仍须保留恢复默认值的入口。
            SharedPreferences p = store(context); // 所有字段来自同一专用文件。
            boolean on = p.getBoolean(TotConfig.ENABLED, false); // 不继承旧模块应用的跨进程开关。
            int theme = p.getInt("theme", 0); // 缺失时跟随宿主。
            int incoming = p.getInt("incoming", 0); // 缺失时使用接收预设。
            int outgoing = p.getInt("outgoing", 0); // 缺失时使用发送预设。
            int radius = p.getInt("radius", 12); // 读取与密度无关的圆角。
            int clock = p.getInt("clock", 0); // 用格式编号而非任意格式表达式。
            active = new Appearance(on, theme, incoming, outgoing, radius, clock, p.getInt("size", 144)); // 最后合并媒体长边后发布完整快照。
        } catch (RuntimeException failure) { // 包括值类型不符和存储暂不可用。
            active = defaults(); // 在设置可重新保存前不接管宿主绘制。
            TotEntry.log("外观读取失败，已关闭聊天改动；请到 TIM 设置重新保存。"); // 不记录外观内容或异常详情。
        }
    }

    boolean save(Context host) { // 在面板后台线程提交并向界面返回真实写入结果。
        synchronized (Appearance.class) { // 不允许并发保存倒序发布旧快照。
            try { // 只有成功落盘才更新聊天界面使用的值。
                SharedPreferences.Editor edit = store(host).edit(); // 所有选项作为一批更新，保留其他键。
                edit.putBoolean(TotConfig.ENABLED, enabled); // 下一次 TIM 启动采用该开关。
                edit.putInt("theme", theme); // 保存主题编号。
                edit.putInt("incoming", incoming); // 保存接收侧覆盖或跟随标志。
                edit.putInt("outgoing", outgoing); // 保存发送侧覆盖或跟随标志。
                edit.putInt("radius", radius); // 保留 0 dp 直角选项。
                edit.putInt("clock", clock); // 保存时间格式或隐藏选项。
                edit.putInt("size", size); // 保存统一长边或关闭尺寸调整。
                if (!edit.commit()) return false; // 后台等待磁盘结果，不能把写入请求当作保存成功。
                active = this; // 后续重新绑定直接取新快照。
                return true; // 通知面板按保存结果回显。
            } catch (RuntimeException failure) { // 应对宿主存储不可写等异常。
                return false; // 保留上一份仍可使用的内存快照。
            }
        }
    }
}
