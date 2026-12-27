package io.github.lqaqlaaa.tot; // 将分组与内边距规则限制在模块包内，供绘制和预览共用。

enum BubblePosition { // 只描述当前气泡在组内的位置，不保存上一行或控件状态。
    SINGLE, // 单条上下均不连接，保留尾巴。
    HEAD, // 首条只连接下方，不画尾巴。
    MID, // 中间条连接上下两侧，不画尾巴。
    TAIL; // 末条只连接上方，保留尾巴。

    private static final int SIDE_DP = 12; // 正文与气泡主体的左右边缘各隔 12 dp。
    private static final int TAIL_DP = 6; // 整组在物理尾侧额外留 6 dp，使无尾行也对齐正文。

    static BubblePosition from(Object raw) { // 从宿主样式枚举解析当前行，不依赖宿主类或枚举序号。
        if (!(raw instanceof Enum<?>)) { // 空值和非枚举对象都没有可信的样式名。
            return SINGLE; // 不把同名字符串或旧控件状态当作分组依据。
        }
        switch (((Enum<?>) raw).name()) { // 只按声明名匹配，避免被重写的显示文本干扰。
            case "STYLE_MERGE_MSG_HEAD": // 宿主标记为连续气泡的起点。
                return HEAD; // 仅向下连接下一条。
            case "STYLE_MERGE_MSG_MID": // 宿主标记为连续气泡的中段。
                return MID; // 同时连接上一条和下一条。
            case "STYLE_MERGE_MSG_TAIL": // 宿主标记为连续气泡的终点。
                return TAIL; // 仅向上连接并结束本组。
            case "STYLE_SINGLE_MSG_BUBBLE": // 宿主明确指定独立气泡。
                return SINGLE; // 回收后重新绑定单条时不沿用原来的连接方向。
            default: // 新增或未识别的枚举名称没有可靠的连接信息。
                return SINGLE; // 保留独立轮廓，避免误连相邻行。
        }
    }

    boolean joinTop() { // 判断上边缘是否与上一条气泡相接。
        return this == MID || this == TAIL; // 只有中间条和末条具有同组前项。
    }

    boolean joinBottom() { // 判断下边缘是否与下一条气泡相接。
        return this == HEAD || this == MID; // 只有首条和中间条具有同组后项。
    }

    boolean hasTail() { // 判断当前轮廓是否需要绘制尾巴。
        return this == SINGLE || this == TAIL; // 独立气泡和组末气泡各保留一个尾巴。
    }

    static int leftPx(boolean outgoing, float density) { // 按物理左边计算内边距，不随文字方向翻转。
        return pixels(outgoing ? SIDE_DP : SIDE_DP + TAIL_DP, density); // 接收气泡的左侧始终为尾巴留位。
    }

    static int rightPx(boolean outgoing, float density) { // 按物理右边计算内边距，与左侧镜像。
        return pixels(outgoing ? SIDE_DP + TAIL_DP : SIDE_DP, density); // 发送气泡的右侧始终为尾巴留位。
    }

    static int verticalPx(float density) { // 返回上边和下边各自使用的内边距。
        return pixels(8, density); // 每侧留 8 dp，与收发方向和分组位置无关。
    }

    private static int pixels(int dp, float density) { // 对整侧距离只取整一次，避免分开换算产生像素偏差。
        double scaled = dp * (double) density; // 提升精度后再乘，避免用浮点近似值判断整数上限。
        if (!(scaled > 0.0 && scaled <= Integer.MAX_VALUE)) { // 同时排除非正数、非数、无穷大和超出整数范围的结果。
            return 0; // 异常密度不产生负边距或饱和到最大整数的边距。
        }
        return (int) Math.round(scaled); // 在可表示范围内四舍五入到最接近的整像素。
    }
}
