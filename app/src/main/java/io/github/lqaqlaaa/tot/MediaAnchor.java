package io.github.lqaqlaaa.tot; // 仅向同包的行绑定逻辑提供现成的媒体时间锚点。

import android.os.Looper; // 将组件查询和视图检查限制在主线程。
import android.view.View; // 返回宿主已挂入本行的控件，不创建时间视图。
import android.view.ViewGroup; // 逐层核对内容槽、包装层和直接子控件。
import android.widget.RelativeLayout; // 多图和动画表情使用宿主动态构建的相对布局。
import android.widget.TextView; // 只核对多图、角标与单表情的控件类型，不读取文字。
import java.lang.reflect.Method; // 仅调用已核实的无参槽位访问器，避免触发懒创建。

final class MediaAnchor { // 定位已核验的媒体并判断昵称资格，装饰的安装和撤销仍由行绑定负责。
    private static final String BASE = "com.tencent.mobileqq.aio.msglist.holder.component."; // 限定 TIM 4.1.0 的行组件命名空间。
    private static final String ALBUM = BASE + "multipci.AIOMultiPicContentComponent"; // 宿主包名确为 multipci，不是单图组件。
    private static final String FACE = BASE + "sysface.AIOSingleSysFaceContentComponent"; // 单个系统表情有独立组件，无须检查正文或文字跨度。
    private static final String STICKER = BASE + "anisticker.AIOAniStickerContentComponent"; // 普通超级表情使用独立动画组件。
    private static final String CHAIN = BASE + "chain.ChainAniStickerContentComponent"; // 接龙型只识别行内动画，不追踪全屏播放层。
    private static final String SLOT = "com.tencent.qqnt.aio.holder.template.BubbleLayoutCompatPress"; // 收发模板的内容槽共用同一类型。
    private static final String FRAME = BASE + "text.AIOTextContentComponent$mContentWithForeground$2$1"; // 单表情沿用文字组件的前景包装层。
    private static final String SELECTOR = "com.tencent.qqnt.aio.widget.SelectableLinearLayout"; // 单表情的原生背景与内距位于选择容器。
    private static final String ANIMATION = "com.tencent.qqnt.aio.anisticker.view.AniStickerLottieView"; // 同名资源不能代替真实动画控件。
    static final int STICKER_IMAGE = 0x7f090416; // 定位动画表情外框内的主图，供后续核对动画控件类型。
    static final int FACE_TEXT = 0x7f0902d1; // 标识单个系统表情的文字绘制面，区别于外围选择容器。
    static final int ALBUM_PANEL = 0x7f090e18; // 定位多图内容的内面板，排除外框的空白边距。
    static final int ALBUM_PHOTO = 0x7f0902f4; // 定位多图面板内绘制图片的文字控件，编号与单图共用。
    static final int ALBUM_COUNT = 0x7f094fac; // 标识多图计数角标，仅核对结构，不读取数量。
    private static Method reader; // 仅主线程缓存公共基类的方法，不持有组件、行或消息。

    private MediaAnchor() {} // 不创建携带行状态的实例。

    static boolean standaloneFace(String type) { // 独立表情用宿主组件分类，不靠文字长度、图片尺寸或文件名猜测。
        return FACE.equals(type) || STICKER.equals(type) || CHAIN.equals(type); // 行内表情仍是普通正文，相册与引用也不落入此分支。
    }

    static boolean allowHeader(boolean groupHead, boolean geometry, boolean media, boolean video, int targetId) { // 只对已核实的内容目标判断是否沿用群组首昵称。
        if (!groupHead || geometry) return false; // 非组首、独立表情和只提供头像边界的占位行均不新增标题。
        return !media || video || targetId == ALBUM_PANEL; // 正文、文件和引用沿用旧规则；媒体仅放行已核验视频与多图面板，单图可能承载自定义表情。
    }

    static boolean fitsHeader(int x, int y, int width, int height, int shellWidth, int top, int available, int original) { // 只在已核验的视频、相册留位后检查真实画面，媒体分类仍由 allowHeader 决定。
        if (x < 0 || top < 0 || y < top || width <= 0 || height <= 0 || original <= 0 || available < original) return false; // 拒绝重叠标题、无尺寸、向左越界或原有画面净空被压缩。
        return (long) x + width <= shellWidth && (long) y + height <= (long) top + available; // 真实右边和底边都须落在外壳净空内，长整数避免溢出误放行。
    }

    static View find(View row, Object component) { // 仅在常规文字或既有媒体路径没有目标时查询。
        if (!(row instanceof ViewGroup) || component == null || Looper.myLooper() != Looper.getMainLooper()) return null; // 空行和后台预处理不访问控件树。
        String type = component.getClass().getName(); // 只按完整组件名分流，不使用业务对象或消息类型字段。
        if (!ALBUM.equals(type) && !standaloneFace(type)) return null; // 普通文字缺少底图也不能冒充表情。
        try { // 隔离当前行的宿主接口或视图结构差异。
            ViewGroup frame = content(row, component); // 从组件本次已绑定的槽位取内容，不扫描整行。
            if (frame == null) return null; // 拒绝错行、隐藏及尚未挂入模板的控件。
            if (FACE.equals(type)) return face(frame); // 单表情需要区分绘制面与外围选择容器。
            if (!(frame instanceof RelativeLayout)) return null; // 多图和两类超级表情均应有相对布局外层。
            if (ALBUM.equals(type)) return album(frame); // 计数角标与图片组合成一个时间目标。
            View image = direct(frame, STICKER_IMAGE); // 只认可动画组件加入本行外框的主图。
            return image != null && ANIMATION.equals(image.getClass().getName()) && image.getVisibility() == View.VISIBLE ? frame : null; // 时间跟随稳定外框，不接管动画和点击。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { // 槽位未初始化或版本不符时不传播异常详情。
            return null; // 不以行根或附近任意图片替代未确认的媒体。
        }
    }

    private static ViewGroup content(View row, Object component) throws ReflectiveOperationException { // W1 只读已绑定槽，T1 可能触发内容创建。
        if (reader == null || !reader.getDeclaringClass().isInstance(component)) { // 初次命中或宿主类加载器变化时重新验证访问器。
            Method method = component.getClass().getMethod("W1"); // 从实际组件解析继承的公开无参方法。
            if (!(BASE + "b").equals(method.getDeclaringClass().getName()) || method.getReturnType() != View.class) return null; // 不调用其他类的同名方法。
            reader = method; // 仅在签名和声明类均匹配后复用元数据。
        }
        if (!(reader.invoke(component) instanceof ViewGroup slot) || slot.getParent() != row) return null; // 两套模板均把内容槽直接挂在行根下。
        if (slot.getId() != SenderHeader.BUBBLE_SLOT || !SLOT.equals(slot.getClass().getName()) || slot.getVisibility() != View.VISIBLE) return null; // 编号、类型与可见性必须同时成立。
        if (slot.getChildCount() != 1) return null; // 模板的 A 方法只追加当前正文，过渡期出现多个根时不猜测。
        View child = slot.getChildAt(0); // 读取唯一内容根，不要求已挂窗或完成测量。
        return child instanceof ViewGroup group && group.getVisibility() == View.VISIBLE ? group : null; // 首次绑定的零尺寸由时间层在布局后复核。
    }

    private static View face(ViewGroup frame) { // 仅处理专用系统表情组件的文字包装结构。
        if (!FRAME.equals(frame.getClass().getName())) return null; // 排除普通卡片和无关的选择布局。
        View box = frame.getChildAt(0); // 宿主把 k() 返回的选择容器插入零位，前景位于其后。
        if (!(box instanceof ViewGroup group) || !SELECTOR.equals(box.getClass().getName()) || box.getVisibility() != View.VISIBLE) return null; // 不把前景或隐藏的选择框当作内容。
        View surface = group.getChildAt(0); // TextMsgContent.g 将绘制面直接加入选择框。
        if (surface instanceof ViewGroup extra && "com.tencent.qqnt.aio.widget.TextExtLinearLayout".equals(extra.getClass().getName())) { // h 路径会在选择框内部多放一层扩展布局。
            if (extra.getVisibility() != View.VISIBLE) return null; // 扩展层不可见时不使用残留的内部控件。
            surface = extra.getChildAt(0); // 只取扩展布局的首个绘制面，不触碰附加操作项。
        }
        if (!(surface instanceof TextView) || surface.getId() != FACE_TEXT || surface.getVisibility() != View.VISIBLE) return null; // 只有本版表情的可见主控件可以承载时间。
        if (!"com.tencent.qqnt.aio.widget.AIOMsgTextView".equals(surface.getClass().getName())) return null; // 不根据任意文字控件、尺寸或内容判断纯表情。
        return box; // 已确认表情绘制面，时间层能区分其点击与附加按钮，优先利用选择框内距以免挤在小表情上。
    }

    static ViewGroup sizeSlot(View target) { // 仅供已识别媒体复核本次行内位置，不从列表搜索候选图。
        View child = target; // 动画外框直接入槽，单图或单表情可能隔一层包装。
        for (int depth = 0; depth < 2; depth++) { // 不沿引用、相册或未知卡片继续向上猜测归属。
            if (!(child.getParent() instanceof ViewGroup parent)) return null; // 未挂入本行的旧控件不参与测量。
            if (parent.getId() == SenderHeader.BUBBLE_SLOT && SLOT.equals(parent.getClass().getName())) { // 同时要求本版气泡编号与模板类名。
                return parent.getChildCount() == 1 ? parent : null; // 过渡期若有多个内容根，交还宿主布局。
            }
            child = parent; // 第二次只允许越过已知媒体的直接包装层。
        }
        return null; // 结构过深的控件不参与尺寸接管。
    }

    static View sizePart(View target) { // 调用方只传 MediaStyle.target 或 find 选中的非引用媒体，普通文字不走此路径。
        if (target instanceof android.widget.ImageView && target.getId() == ALBUM_PHOTO && "com.tencent.mobileqq.qqui.widget.RoundBubbleImageView".equals(target.getClass().getName())) return target; // 单图与多图同号，后者是文字绘制面。
        if (target instanceof RelativeLayout frame && frame.getId() != ALBUM_PANEL) { // 只在行动画外框内核对直属主图，不改相册面板。
            View image = direct(frame, STICKER_IMAGE); // 保留外框、操作项和全屏播放层的原始尺寸规则。
            return image instanceof android.widget.ImageView && ANIMATION.equals(image.getClass().getName()) ? image : null; // 视频、角标与普通缩略图均不匹配。
        }
        if (!(target instanceof ViewGroup box) || !SELECTOR.equals(box.getClass().getName())) return null; // 拒绝其他媒体、引用外层与整行容器。
        if (!(box.getParent() instanceof ViewGroup frame) || face(frame) != box || !alone(box)) return null; // 单表情复查原始层级，若另有操作项则保留原布局。
        View part = box.getChildAt(0); // 只缩放选择框内的独立绘制层，不改变承载时间的选择框。
        return part instanceof ViewGroup extra && !alone(extra) ? null : part; // 扩展层也不能含有其他占位或可交互的子项。
    }

    private static boolean alone(ViewGroup parent) { // 首个子项已由 face 验证，只排除其余占位。
        for (int i = 1; i < parent.getChildCount(); i++) { // 不查看附加项的内容或标签。
            if (parent.getChildAt(i).getVisibility() != View.GONE) return false; // 不可见但仍占空间的按钮同样不能随表情缩放。
        }
        return true; // 没有额外占位才允许调整。
    }

    private static View album(ViewGroup frame) { // 只取组合画面，不落在多图外侧的空白边距。
        if (!(direct(frame, ALBUM_PANEL) instanceof RelativeLayout panel) || panel.getVisibility() != View.VISIBLE) return null; // 核对多图专属内面板。
        View picture = direct(panel, ALBUM_PHOTO); // 此编号与单图共用，但多图由 TextView 绘制。
        if (!(picture instanceof TextView) || picture.getVisibility() != View.VISIBLE) return null; // 缺图或仅有角标时不显示时间。
        return direct(panel, ALBUM_COUNT) instanceof TextView ? panel : null; // 计数控件只用于核对结构，不依赖其显示状态或数值。
    }

    private static View direct(ViewGroup parent, int id) { // 将编号匹配限制在已确认容器的第一层。
        View child = parent.findViewById(id); // 不从行根检索，避免头像或引用里的同号控件。
        return child != null && child.getParent() == parent ? child : null; // 不把嵌套缩略图或容器本身当作直接子项。
    }
}
