package io.github.lqaqlaaa.tot; // 让绘制端与普通 JVM 测试共享同一套像素判定。

final class StampFit { // 提供排版几何和恢复条件判定，不依赖视图、文字内容或时间值。
    final int width; // 时间图形的完整宽度，媒体模式已计入圆底左右留白。
    final int height; // 时间图形的完整高度，包含上下字形空间。
    final int minWidth; // 独立时间行所需的最小控件宽度，不把正文宽度叠加进来。
    final int rowBottom; // 单独留行时所需的绝对下内距，禁止在旧内距上反复累加。
    private final int fromRight; // 从控件物理右边到时间左边的距离。
    private final int fromBottom; // 从控件底边到时间顶边的距离。
    private final int gapX; // 同行时正文与时间之间的最小水平距离。

    private StampFit(int left, int right, int bottom, int width, int height, int gapX, int gapY) { // 仅接收已经过越界检查的整数像素。
        this.width = width; // 保留绘制宽度，避免定位时重新测量。
        this.height = height; // 保留绘制高度，用来确定时间下边界。
        this.gapX = gapX; // 水平净距只用于同行，不扩大独立行。
        fromRight = right + width; // 右边预留与图形宽度只各计一次。
        fromBottom = bottom + height; // 底部预留包括调用方指定的气泡外间距。
        minWidth = left + fromRight; // 给极短正文留下完整的时间行及两侧内距。
        rowBottom = fromBottom + gapY; // 正文下边至时间上边额外留出一段净空。
    }

    static final class Recovery { // 一个时间标记独占，记录实际显示条件的变化，不持有窗口和消息。
        private boolean visible, ready, missing; // 分别记住上次是否可见、测量就绪和已装图形失联，避免重复修复同一状态。
        private int writes, repairs; // 分开限制留位次数和两次健康采样之间的连续清层补挂。
        private int width, height, top; // 只比较未叠加时间尺寸时的几何，避免把自己的增高当作外部变化。
        private boolean blurred, returning, corrected, pending; // 预览回归与迟到重排分开，重排纠偏每次挂窗最多一次。

        boolean observe(boolean shown, boolean settled, boolean lost) { // 来自自然预绘制或定位失败的快照，隐藏期间不相信旧布局和旧回调。
            boolean changed = shown != visible || shown && (settled && !ready || lost && !missing); // 离开时停画，返回、布局恢复或回调首次丢失时复核。
            if (visible && !shown) returning = true; // 只记录从可见到隐藏，须在重新可见且归属通过后才可消费。
            if (!shown || !lost) repairs = 0; // 自然遍历已见正常图层或离开画面，结束上一串连续清层。
            if (shown && !settled && writes >= 2) pending = true; // 两次留位后仍有未决重测，等到布局真正稳定再纠偏。
            visible = shown; // 同一窗口中预览进出也能形成一次新的可见边沿。
            ready = shown && settled; // 真实重测完成可唤醒已耗尽短重试的正文，不要求控件边界改变。
            missing = shown && lost; // 覆盖层持续不可用只报一次，恢复后再丢失仍可重新识别。
            return changed; // 稳态滚动不请求新帧，也不据此断定可以绘制。
        }

        void mounted() { // 仅在覆盖层已交还真实绘制回调时确认本次补挂。
            if (!missing || repairs >= 2) return; // 宿主每帧清层时停止互抢，正常采样或重新可见后再恢复。
            repairs++; // 仅为连续失联计数，不消耗正文尺寸额度。
            missing = false; // 立即复位，不要求下一次清层之前先经过正常预绘制。
        }

        void focus(boolean focused) { // 同窗切换或预览窗口返回可能不改变布局。
            if (focused && blurred) returning = true; // 只有真实失焦再获焦才给一次回归机会。
            blurred = !focused; // 连续获焦通知不能反复补充额度。
        }

        boolean stable(int w, int h, int inset, boolean mediaExhausted) { // 由当前行通过归属及重测检查后调用，不接受本次时间仍占用的几何。
            if (w <= 0 || inset < 0 || h <= inset) return false; // 空槽和无正文高度的临时测量不能消费恢复机会。
            boolean moved = width > 0 && (width != w || height != h || top != inset); // 昵称留白或控件实宽高有变化，列表整体平移不算。
            width = w; // 以下一次不含时间留位的实际宽度为比较基准。
            height = h; // 记录当前未加高的真实高度。
            top = inset; // 单独识别外框不变的昵称重排。
            boolean retry = !corrected && (moved || pending) && (writes >= 2 || mediaExhausted); // 反复切换两种尺寸也只允许一次额外纠偏。
            pending = false; // 同一段未决布局只交付一次。
            if (!returning && !retry) return false; // 仅布局回调、清层或原样重测不得重新开启尺寸申请。
            if (!returning) corrected = true; // 预览进出不消耗潜在的迟到尺寸纠偏。
            returning = false; // 可见与焦点同时恢复也只给一次机会，不累积。
            if (writes >= 2) writes = 1; // 只恢复一次真实留位，禁止重新发满两次。
            return true; // 媒体调用方另行检查宿主是否已接管行底距。
        }

        boolean claimText() { // 只有实际准备改宽度下限或下内距时才调用。
            if (writes >= 2) return false; // 常规两次用尽后，必须先由稳定几何或预览回归核准补偿。
            writes++; // 在调用可能重入的宿主设置方法之前消费本次额度。
            return true; // 本次仍须按实测结果复查，不能据此认定父级已接受留位。
        }

        void detached() { // 只在真实离窗时清空观察状态，不能由布局通知或焦点变化重置。
            observe(false, false, false); // 不把上一窗口最后一次可见状态带到新窗口。
            writes = 0; // 缓存行下次上屏有独立的纠偏机会。
            width = 0; // 新窗口不沿用旧的几何比较基线。
            blurred = returning = corrected = pending = false; // 离窗不是同窗口预览回归，所有旧机会作废。
        }
    }
    static boolean replyFits(int padding, int required) { // 外框尺寸未变也须按当前引用各子项重新计算实际所需底距。
        return padding >= 0 && required == padding; // 无效测量、差一像素或占用时间列的后写正文都不允许沿用旧时间。
    }

    static StampFit of(int left, int right, int bottom, int width, int height, int gapX, int gapY) { // 接受物理像素，未知或异常尺寸直接拒绝。
        if (left < 0 || right < 0 || bottom < 0 || width <= 0 || height <= 0 || gapX < 0 || gapY < 0) return null; // 不让空图形或反向间距穿过边界。
        if ((long) left + right + width > 0x00FFFFFF || (long) bottom + height + gapY > 0x00FFFFFF) return null; // 用长整数先排除超出 Android 测量尺寸低二十四位的请求。
        return new StampFit(left, right, bottom, width, height, gapX, gapY); // 后续各项尺寸加法均在可表示范围内。
    }

    int x(int hostWidth) { // 以实际布局宽度计算物理左坐标。
        return hostWidth - fromRight; // 收发方向或系统文字方向不镜像右边预留。
    }

    int y(int hostHeight) { // 以布局后的高度计算时间顶坐标。
        return hostHeight - fromBottom; // 新留行引起的高度变化自动反映到定位中。
    }

    boolean inside(int hostWidth, int hostHeight, int top) { // 先保护左右边界与昵称已经占用的顶部区域。
        return top >= 0 && hostWidth >= minWidth && hostHeight >= (long) top + fromBottom; // 父控件强制压缩时宁可不画也不裁掉数字。
    }

    boolean reserved(int hostHeight, int top, int paddingBottom) { // 这里只判断时间带能否放下，不能据此推断正文仍有空间。
        return top >= 0 && paddingBottom >= rowBottom && hostHeight >= (long) top + paddingBottom; // 空间不足时不能把名义上的内距当作可绘区域。
    }

    static int bodyHeight(int hostHeight, int top, int paddingBottom) { // 计算昵称和实际下内距之间真正可用的正文高度。
        if (top < 0 || paddingBottom < 0 || (long) top + paddingBottom >= hostHeight) return 0; // 先用长整数排除负数、内距相交及相加回绕。
        return hostHeight - top - paddingBottom; // 上一步已保证减法结果为可表示的正像素数。
    }

    boolean reservedForBody(int hostHeight, int top, int paddingBottom, int required) { // 无可信行框时同时保护实体时间带与正文原有高度。
        if (required < 0 || !reserved(hostHeight, top, paddingBottom)) return false; // 负高度或不完整的底带不得参与绘制。
        return bodyHeight(hostHeight, top, paddingBottom) >= Math.max(height, required); // 即便不曾调整过内距，也至少给正文留一个时间字框的高度。
    }

    static boolean containsBody(int hostHeight, int top, int paddingBottom, double firstTop, double lastBottom) { // 有可靠行框时按重排后的实际范围判断，允许增宽后自然减少行数。
        if (bodyHeight(hostHeight, top, paddingBottom) == 0) return false; // 上下留位挤光正文时不能只凭末行右侧空白放行。
        return firstTop >= top && lastBottom > firstTop && lastBottom <= (double) hostHeight - paddingBottom; // 首尾都须在内容区内，任一非有限坐标也无法通过全部比较。
    }
    boolean clearsLine(int hostWidth, int hostHeight, double lineRight, double lineTop, double lineBottom, boolean rtl) { // 末行边界与图形必须使用同一个控件坐标系。
        if (!Double.isFinite(lineTop) || !Double.isFinite(lineBottom) || lineTop < 0 || lineBottom <= lineTop) return false; // 损坏或未完成的行布局不能作为避让依据。
        if (lineBottom <= (double) hostHeight - rowBottom) return true; // 已有完整底部空间时无需再改内距，右向段落也可单独放下。
        if (rtl || !Double.isFinite(lineRight) || lineRight < 0) return false; // 物理右端可能是起笔位置，禁止猜测右向或无效末行的可用宽度。
        int stampTop = y(hostHeight); // 用当前控件的实际高度定位时间顶边。
        if (stampTop < lineTop || stampTop + height < lineBottom) return false; // 大字号时间不能侵入上一行，也不在被截断的末行旁强行显示。
        return lineRight + gapX <= x(hostWidth); // 保留亚像素右界，净距少一小数像素也要另行。
    }

    static int mediaInset(int extent, int mark, int edge, int end) { // 单轴上优先完整显示圆底，普通留边可收紧，视频底部控制带不可借用。
        if (mark <= 0 || extent < mark || extent > 0x00FFFFFF || edge < 0 || end < 0) return -1; // 未测量、图形本身越界或参数非法时等待下一次真实布局。
        int spare = extent - mark; // 先减图形尺寸，避免极大的预留与图形相加回绕。
        if (end > edge) return end <= spare ? end : -1; // 调用方额外保留了时长和进度条，哪怕差一像素也不得进入。
        return Math.min(end, spare / 2); // 空间紧张时均摊到两侧，奇数余量留给左边或上边。
    }

    boolean mediaCorner(int areaWidth, int areaHeight, int edge, int bottom, boolean face) { // 表情保护主体；图片须在扣除控制带后仍有足够画面。
        if (face || edge < 0 || bottom < 0 || areaWidth > 0x00FFFFFF || areaHeight > 0x00FFFFFF) return false; // 未知边距和异常测量不允许在图内绘制。
        long usableWidth = areaWidth - 2L * edge; // 左右完整保留安全边距，长标签不再硬压成窄字形。
        long usableHeight = (long) areaHeight - edge - bottom; // 上沿留边和视频下方控制带都不供时间占用。
        return usableWidth * 2 >= 3L * width && usableHeight >= 3L * height; // 圆底最多占净宽三分之二、净高三分之一，否则转下方。
    }

    int floatingLeft(int rowWidth, int left, int right, int start, int end, boolean outgoing) { // 下方浮框按物理行坐标定位，允许比媒体本身宽。
        if (rowWidth > 0x00FFFFFF || left < 0 || right < 0 || (long) left + width + right > rowWidth) return -1; // 行内容区容不下完整时间时不能截字。
        if (start < 0 || end <= start || end > rowWidth) return -1; // 失效或已滑出行边界的锚点不能借邻行定位。
        int ideal = outgoing || end - start >= width ? end - width : start; // 一般靠右；窄接收图从左向右伸展以避开头像。
        int x = Math.max(left, Math.min(ideal, rowWidth - right - width)); // 限制在本行实际内距之间，不改变媒体或行宽。
        return x < end && x + width > start ? x : -1; // 钳位后必须仍在原锚点下方，不能漂到另一侧。
    }

    int floatingBottom(int rowHeight, int padding, int anchorBottom, int gap, int limit) { // 从整行已有余量求绝对下内距，与图内的视频控制带无关。
        if (rowHeight > 0x00FFFFFF || anchorBottom <= 0 || anchorBottom > rowHeight || padding < 0 || padding >= rowHeight || gap <= 0 || limit < 0) return -1; // 零尺寸、负间隔和不可靠行边界一律不改。
        int free = rowHeight - anchorBottom; // 下方已有空白包括原行内距，不能重复计入。
        long extra = height + 2L * gap - free; // 浮框上下各留一个净距，仅申请实际缺额。
        if (extra <= 0) return padding; // 已放得下时复用现有空白，重复定位不再增高。
        if (free < padding || extra > limit || rowHeight + extra > 0x00FFFFFF) return -1; // 拒绝内容侵入内距、超过单行增量上限或测量溢出。
        return padding + (int) extra; // 额外高度已经限界，调用方一次写入此绝对值。
    }

    static boolean keptExtent(int before, int now, int extra) { // 比较重测前后的同一轴，行须完整接收增量，媒体不得缩水。
        return before > 0 && extra >= 0 && now <= 0x00FFFFFF && now >= (long) before + extra; // 父级只接收部分增高也不算留位成功。
    }

    static boolean overlaps(int x, int y, int width, int height, int left, int top, int right, int bottom) { // 时间和可操作控件使用同一父级坐标，边界相接不算遮挡。
        return width > 0 && height > 0 && right > left && bottom > top && x < right && y < bottom && (long) x + width > left && (long) y + height > top; // 长整数保护滚动或平移后的右下角，零面积不拦截。
    }

    boolean beside(int hostWidth, int childRight) { // 引用的整块子控件已经靠左时，无需知道其内部如何绘制。
        return hostWidth >= minWidth && childRight >= 0 && (long) childRight + gapX <= x(hostWidth); // 必须连同净距完全落在时间左侧，不能依靠裁切换空间。
    }

    int replyBottom(int hostHeight, int paddingBottom, int contentBottom) { // 按挡住时间列的最下边界计算新下内距，左侧已避开的子项不计入。
        if (paddingBottom < 0 || contentBottom < 0 || paddingBottom > hostHeight || contentBottom > hostHeight) return -1; // 无效边界不能推断空白或发起扩容。
        int free = hostHeight - contentBottom; // 把实体内距和子项本来就有的下方空白一起计入。
        if (free >= rowBottom) return paddingBottom; // 已有的净空足够时连一像素也不追加。
        if (free < paddingBottom || (long) hostHeight + rowBottom - free > 0x00FFFFFF) return -1; // 内容侵入原内距或预期高度越界时不冒险改变选择容器。
        return rowBottom - (free - paddingBottom); // 从整行需求扣除已有额外空白，结果是绝对内距而非反复累加的增量。
    }
}
