package io.github.lqaqlaaa.tot; // 让预览、聊天背景和存储在模块包内共用一套模式。

/** 聊天背景模式；保存协议不依赖枚举顺序或显示文案。 */
enum ChatWallpaper { // 仅包内调用方可选择固定背景，不接收外部图片。
    THEME(0, "跟随主题"), // 使用当前经典主题原有的聊天底色，也是无配置时的默认项。
    SOLID(1, "岩青纯色"), // 浅深各用一块不透明的青灰色。
    GRADIENT(2, "海雾渐变"), // 浅深均使用静态对角渐变，不随时间变化。
    PATTERN(3, "纸鸢星纹"), // 使用本模块绘制的纸鸢和点纹，不加载素材。
    SAND(4, "暖沙纯色"); // 第二种独立纯色，给不喜欢冷色的用户选择。

    private static final ChatWallpaper[] MODES = values(); // 只创建一次查询表，编号仍来自每项的显式值。
    private final int id; // 已发放编号不得因排序、改名或新增项而复用。
    private final String label; // 此文案仅用于设置或预览，不写入磁盘。

    ChatWallpaper(int id, String label) { // 为每个枚举值绑定不可变编号与文案。
        this.id = id; // 固定持久化协议中的整数值。
        this.label = label; // 保留界面直接可显示的名称。
    }

    String label() { // 设置界面不需要依赖枚举英文名。
        return label; // 返回当前模式的中文名称。
    }

    int id() { // 存储只取显式编号，不取 ordinal()。
        return id; // 返回与代码顺序无关的稳定编号。
    }

    static ChatWallpaper fromId(int id) { // 普通调用方解析未知编号时保留现有主题。
        ChatWallpaper mode = knownId(id); // 先区分显式的默认值和不认识的整数。
        return mode == null ? THEME : mode; // 未知值不映射成任意其他有效壁纸。
    }

    static ChatWallpaper knownId(int id) { // 持久化校验必须拒绝未知值，不能拿回退结果充当读验成功。
        for (ChatWallpaper mode : MODES) { // 逐项匹配固定编号，允许重新排列或跳号。
            if (mode.id == id) return mode; // 仅在编号确切相等时返回相应选择。
        }
        return null; // 无合法记录；调用方决定是否显示主题默认值。
    }
}
