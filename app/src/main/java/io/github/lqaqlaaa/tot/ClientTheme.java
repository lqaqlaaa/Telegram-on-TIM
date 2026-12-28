package io.github.lqaqlaaa.tot; // 供 TOT 自绘聊天、设置和窗口共用，不向包外暴露。

/** 只映射 Telegram Android 13.4.6 (7421) 固定提交 4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7 的色值事实，不载入其实现或资源。 */
final class ClientTheme { // 用同一份不可变配色绘制自有控件，不持有 Android 或 TIM 对象。
    final boolean dark; // 供窗口图标及聊天壁纸选取对应明暗。
    final int page; // 普通自绘页面的底板，不替代聊天壁纸。
    final int surface; // 设置卡片及普通控件的表面色。
    final int text; // 普通面板主文字，也用作聊天导航标题与文字按钮。
    final int secondary; // 面板次要说明文字，深色保留官方透明通道。
    final int accent; // 按文字可读性选取的官方蓝色变体，用于可点击动作。
    final int divider; // 面板分隔线，保留描边的透明度。
    final int header; // 聊天导航底色，深色与普通面板不同。
    final int inputSurface; // 普通编辑栏与只读栏共用的表面色。
    final int inputText; // 编辑框正文，日间区别于面板主文字。
    final int inputHint; // 编辑框占位文字，深色保留透明通道。
    final int bubbleText; // 未自选气泡底色时，两侧使用同一个官方正文字色。
    final int incoming; // 解析后的接收气泡底色，已包含单侧覆盖。
    final int outgoing; // 解析后的发送气泡底色，已包含单侧覆盖。

    private ClientTheme(Appearance appearance, boolean dark) { // 在配置事件处生成一个快照，不在逐条消息绘制时创建。
        boolean blue = appearance.theme == 3; // Blue 的附加键只应用于固定日间蓝档位。
        this.dark = dark; // 记录解析后的明暗，不让调用者再解释档位。
        page = dark ? 0xFF151E27 : 0xFFF1F1F3; // windowBackgroundGray：浅色为 ThemeColors.java，深色为 darkblue.attheme。
        surface = dark ? 0xFF1D2733 : 0xFFFFFFFF; // windowBackgroundWhite：日间蓝继承 ThemeColors.java 的白色。
        text = dark ? 0xFFFFFFFF : 0xFF1A1D21; // windowBackgroundWhiteBlackText；与 actionBarDefaultTitle 和 actionBarDefaultIcon 同色。
        secondary = dark ? 0x6FF1FDFF : blue ? 0xFF8C8F91 : 0xFF82868A; // windowBackgroundWhiteGrayText2：Blue 使用自身覆盖。
        accent = dark ? 0xFF64B5EF : 0xFF2678B6; // windowBackgroundWhiteBlueText3：较深的日间蓝用于文字按钮，Blue 继承默认键。
        divider = dark ? 0x95000000 : 0xFFD9D9D9; // divider：夜间以半透明黑线分隔，不硬化为不透明黑。
        header = dark ? 0xFF242D39 : 0xFFFFFFFF; // actionBarDefault：两个日间档位在此版本均为白色。
        inputSurface = dark ? 0xFF212D3B : 0xFFFFFFFF; // chat_messagePanelBackground：仅编辑区和只读栏使用此底色。
        inputText = dark ? 0xFFFFFFFF : 0xFF000000; // chat_messagePanelText：日间为黑，深色为白。
        inputHint = dark ? 0x6EDBEFFF : 0xFF858A84; // chat_messagePanelHint：保留原位深度与透明度，不由宿主参与混色。
        bubbleText = dark ? 0xFFFAFAFA : 0xFF000000; // chat_messageTextIn 和 chat_messageTextOut 在这些预设内同色。
        incoming = appearance.fill(false, dark); // 接收按 Appearance 的授权覆盖优先，其余保持官方 chat_inBubble。
        outgoing = appearance.fill(true, dark); // 发送覆盖独立，未覆盖时沿用经典绿、深蓝或日间蓝的 chat_outBubble。
    }

    static ClientTheme resolve(Appearance appearance, boolean systemDark) { // 由调用方提供 Android 系统夜间位，不在纯 Java 解析器里查环境。
        int mode = appearance.theme; // 读取经过 Appearance 校验的持久化档位。
        boolean dark = mode == 2 || (mode == 0 && systemDark); // 深色固定；仅跟随档位接受系统信号。
        return new ClientTheme(appearance, dark); // 在一个结果中固定面板、气泡覆盖和壁纸所需的明暗。
    }
}
