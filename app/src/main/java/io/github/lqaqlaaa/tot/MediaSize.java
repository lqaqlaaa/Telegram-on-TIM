package io.github.lqaqlaaa.tot; // 尺寸接管仅供同包的行绑定使用。

import android.graphics.drawable.Drawable; // 仅临时查询图片固有宽高，不留存对象或读取像素。
import android.os.Looper; // 限定安装入口在界面线程。
import android.view.View; // 观察挂窗和实际布局，在离窗时撤销待执行动作。
import android.view.ViewGroup; // 识别容器和原始布局参数，保留宿主外距。
import android.widget.ImageView; // 图片与行动画均使用等比居中，不更换内容。
import android.widget.LinearLayout; // 单表情以绘制层外距补偿等比变换后的实占尺寸。
import android.widget.RelativeLayout; // 复制图片的原始定位规则，保留进度层和按钮锚点。
import java.util.ArrayList; // 只跟踪绘制面到本行之间的短路径，不扫描其他分支。

final class MediaSize implements Runnable, View.OnLayoutChangeListener, View.OnAttachStateChangeListener { // 由本行独占，清理句柄不登记到全局表。
    private static final Runnable NONE = () -> {}; // 未接管时也允许绑定端统一撤销。
    private static int reported; // 仅按原因限次诊断，不记录媒体尺寸或消息标识。
    private final View target, part; // 时间目标和真正改变尺寸的绘制面可能不是同一层。
    private final ViewGroup row; // 以本行实宽代替全屏宽度，支持分屏及浮窗。
    private final ArrayList<View> path = new ArrayList<>(5); // 仅由行及本次清理动作持有，解绑后没有静态引用。
    private final Runnable pending = this::resize; // 与清理入口分离，离窗时可按身份撤队。
    private final int dp; // 固定本轮配置，像素随窗口密度重算。
    private final boolean face; // 单系统表情不能用图片缩放方式改变文字跨度。
    private ViewGroup.MarginLayoutParams original, installed; // 原件始终只读，副本身份用于防止复用误还原。
    private ImageView.ScaleType oldType; // 只在确实改过图片缩放方式时记录旧值。
    private int sourceW, sourceH; // 冻结第一次有效的原生几何，不把调整结果当作新源尺寸。
    private int frameW, frameH; // 上一次提交的外框像素，避免重复触发布局。
    private int column, lastEdge; // 列宽或密度变化后可重新尝试放大。
    private int capW, capH; // 每个方向只接受一次父容器实测纠偏，防止越量越小。
    private float factor = 1f; // 记录实际写入的统一比例，不能撤销后来的宿主变换。
    private boolean queued, closed; // 合并同帧通知，并拒绝解绑后已经出队的旧回调。

    static Runnable apply(View target) { // RowDecor 只在非引用媒体分支、安装时间之前调用。
        if (target == null || Looper.myLooper() != Looper.getMainLooper()) return NONE; // 后台预处理不能读取宿主视图。
        MediaSize state = null; // 便于注册部分成功后也能完整撤销。
        try { // 版本差异不能影响时间层或宿主原有绑定。
            int size = Appearance.current().size; // 读取主线提供的统一长边设置，零表示保持原始。
            if (size == 0) return NONE; // 不注册监听、不改布局、不访问图片。
            ViewGroup slot = MediaAnchor.sizeSlot(target); // 排除其他层级的同号缩略图。
            if (slot == null || !(slot.getParent() instanceof ViewGroup row)) return NONE; // 内容槽必须属于当前消息行。
            View part = MediaAnchor.sizePart(target); // 只允许独立照片、行内动画和单个系统表情。
            if (part == null || pixels(size, target.getResources().getDisplayMetrics().density) == 0) return NONE; // 视频、相册及无效设置完全保留原样。
            state = new MediaSize(target, part, row, size); // 在改动前确定唯一绘制面和完整父链。
            for (View view : state.path) view.addOnLayoutChangeListener(state); // 观察首次测量、外壳重排和窗口变窄。
            part.addOnAttachStateChangeListener(state); // 离屏预绑定的控件要在实际挂窗后测量。
            state.schedule(); // 已经布局且本次未重测时也执行一次。
            return state; // 由行绑定在时间层撤回后同步释放。
        } catch (RuntimeException | LinkageError error) { // 捕获宿主接口变化和不兼容的视图实现。
            if (state != null) state.run(); // 移除已经注册的部分监听。
            notice(1, "媒体尺寸初始化失败，已保留原布局。"); // 固定说明，不输出异常内容。
            return NONE; // 不让当前行的其他装饰失效。
        }
    }

    private MediaSize(View target, View part, ViewGroup row, int dp) { // 仅在已验证的内容槽内生成本次状态。
        this.target = target; // 保留时间锚点用于延迟复核，不写它的内距。
        this.part = part; // 只有此层可以改动布局参数或缩放。
        this.row = row; // 仅用当前行做宽度和父链边界。
        this.dp = dp; // 配置变动由下一次重新绑定接收。
        face = !(part instanceof ImageView); // 非图片分支已由锚点验证为独立表情绘制层。
        for (View node = part; node != row; node = (View) node.getParent()) path.add(node); // 从已核实的直属子项沿父链收集到槽位。
        path.add(row); // 行自身尺寸改变也要重新计算，不以小图初始宽度限宽。
    }

    static int pixels(int dp, float density) { // 只将合法设置换算为 Android 可测量的像素。
        if (dp < 72 || dp > 240 || !Float.isFinite(density) || density <= 0f) return 0; // 原始档和坏配置均不强制改为默认值。
        int px = Math.round(dp * density); // 保留非整数密度对应的最近像素。
        return px > 0 && px <= 0x00ffffff ? px : 0; // 不让异常密度溢入测量状态位。
    }

    static final class Box { // 纯几何结果也供无宿主的单元测试检查。
        final int width, height; // 两个方向始终由同一个缩放系数计算。

        Box(int width, int height) { // 保存已取整且非零的内容区。
            this.width = width; // 不含图片自身左右内距。
            this.height = height; // 不含时间层可能新增的底距。
        }
    }

    static Box fit(int w, int h, int edge, int availableW, int availableH) { // 图片按真实比例，表情以一比一输入得到方框。
        if (w <= 0 || h <= 0 || edge <= 0 || availableW <= 0 || availableH <= 0) return null; // 未完成测量时等待下一次布局，不能生成零宽控件。
        double scale = Math.min((double) edge / Math.max(w, h), Math.min((double) availableW / w, (double) availableH / h)); // 只限制真正超出可用范围的方向，竖图不因列窄而错误缩短。
        int width = Math.max(1, (int) Math.round(w * scale)); // 浮点相乘避开大图整型乘法溢出，极窄边至少保留一像素。
        int height = Math.max(1, (int) Math.round(h * scale)); // 同倍率计算短边，不能分别把宽高拉满。
        return new Box(width, height); // 放大小图和缩小大图使用同一规则。
    }

    static float faceScale(int w, int h, int side) { // 按表情原生盒子等比缩放，不改变文字字号或跨度。
        if (w <= 0 || h <= 0 || side <= 0) return 0f; // 无绘制面积时不安装变换。
        int safe = Math.max(1, side - (((w ^ side) | (h ^ side)) & 1)); // 外距只能整像素分配，奇偶不同时给半像素中心偏差留一像素。
        return (float) safe / Math.max(w, h); // 横纵共用同一倍率，非正方形表情也不拉伸。
    }

    private void schedule() { // 绝不在父布局计算过程中直接修改子项。
        if (closed || queued || !part.isAttachedToWindow()) return; // 多层通知只排一次，未挂窗等待 attach。
        queued = true; // 在投递前登记，防止同帧重复入队。
        part.postOnAnimation(pending); // 交给下一帧在布局回调外统一计算。
    }

    @Override // 只观察本行路径上已注册的视图。
    public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) { // 不缓存屏幕坐标，也不监控每帧绘制。
        schedule(); // 同尺寸重排也可能对应图片固有比例的变化。
    }

    @Override // 兼容预绑定和缓存行重新挂窗。
    public void onViewAttachedToWindow(View view) { // 已撤销的回调由 schedule 拒绝。
        schedule(); // 恢复当前窗口下的限宽检查。
    }

    @Override // 未复用的缓存行可能再次回到原位置。
    public void onViewDetachedFromWindow(View view) { // 暂停排队而非把原生尺寸反复写回。
        queued = false; // 下次挂窗仍有机会重新测量。
        view.removeCallbacks(pending); // 不在离屏缓存中继续更新。
    }

    private void resize() { // 始终基于当前有效的父链和本次绑定保存的原生几何。
        queued = false; // 本次已出队，允许后续真实布局通知。
        if (closed || !part.isAttachedToWindow()) return; // 复用前的迟到动作不能影响新行。
        try { // 延迟操作异常也要回退已经写过的部分。
            for (int i = 0; i < path.size() - 1; i++) { // 逐级验证最初的直接归属，不能只认同一个资源编号。
                if (path.get(i).getParent() != path.get(i + 1)) { // 控件已被移入另一行或包装层。
                    run(); // 释放旧监听，按身份恢复仍属本次的状态。
                    return; // 禁止按旧列宽操作新层级。
                }
            }
            if (!part.isLaidOut() || part.isLayoutRequested() || row.isLayoutRequested() || row.getWidth() <= 0) return; // 不用上一轮复用尺寸，等已注册的布局通知。
            if (MediaAnchor.sizeSlot(target) == null || MediaAnchor.sizePart(target) != part || !owns()) { // 宿主换图层、切换交互布局或另写参数时停止接管。
                run(); // 不与宿主循环争夺尺寸。
                return; // 已经恢复，不再要求重测。
            }
            if (part.getVisibility() != View.VISIBLE || target.getVisibility() != View.VISIBLE) return; // 隐藏状态不以旧尺寸改动布局。
            if (original == null && !capture()) return; // 首次未得到有效几何时等待后续布局。
            int edge = pixels(dp, part.getResources().getDisplayMetrics().density); // 当前窗口的密度变化需要重新换算。
            int width = row.getWidth() - row.getPaddingLeft() - row.getPaddingRight(); // 不使用整屏宽度或随小图一起收缩的包装层宽度。
            if (edge <= 0 || width <= 0) return; // 等待真实可用列宽。
            boolean changed = column != width || lastEdge != edge; // 旋转、分屏或显示密度变化允许重新展开。
            if (changed) capW = capH = 0; // 清掉上一列的缩小纠偏，不能永久锁住小图。
            column = width; // 缓存列宽只为防止同一约束下反复试探。
            lastEdge = edge; // 后续只比较换算后的实际长边。
            int maxW = room(true, changed ? 0 : frameW); // 扣除祖先内外距和行内其他槽位的空间。
            int maxH = room(false, changed ? 0 : frameH); // 按固定高度限高，不把滚动列表的当前行高当作上限。
            if (face) sizeFace(edge, maxW, maxH); // 只改变独立绘制层及其布局占位。
            else sizeImage((ImageView) part, edge, maxW, maxH); // 单图和行内动画共用等比居中策略。
        } catch (RuntimeException | LinkageError error) { // 不传递可能携带宿主详情的异常正文。
            run(); // 归还部分写入的布局参数和显示方式。
            notice(2, "媒体尺寸调整遇到不兼容布局，已停止本次调整。"); // 诊断与聊天内容无关。
        }
    }

    private boolean capture() { // 只在首次完整测量后保存宿主原生参数。
        if (!(part.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)) return false; // 不替换未知参数类型。
        boolean linear = params.getClass() == LinearLayout.LayoutParams.class && ((LinearLayout.LayoutParams) params).weight == 0f; // 权重项不能改为固定像素。
        if (!linear && (face || params.getClass() != RelativeLayout.LayoutParams.class)) { // 复制已知的准确类型，不能丢失子类的自定义约束。
            notice(4, "媒体参数类型或权重不匹配，保留原始尺寸。"); // 解释未接管原因，不输出控件内容。
            run(); // 等待下次绑定再按新结构判断。
            return false; // 不接管未知布局。
        }
        if (face) { // 文字绘制面只接管原始、居中且无其他变换的状态。
            sourceW = part.getWidth(); // 记录原始实测宽，缩小时仍让跨度按原宽排版。
            sourceH = part.getHeight(); // 记录原始实测高，避免文字重新换行。
            if (sourceW <= 0 || sourceH <= 0) return false; // 下次有效布局再测量。
            if (part.getScaleX() != 1f || part.getScaleY() != 1f || part.getTranslationX() != 0f || part.getTranslationY() != 0f) return false; // 保留宿主原有变换。
            if (Math.abs(part.getPivotX() - sourceW * .5f) > .5f || Math.abs(part.getPivotY() - sourceH * .5f) > .5f) return false; // 非中心枢轴无法用对称外距安全补偿。
        } else { // 无图或占位期间用宿主给出的初始内容尺寸兜底。
            if (((ImageView) part).getScaleType() == ImageView.ScaleType.MATRIX) return false; // 不覆盖宿主自定义矩阵或手势缩放。
            sourceW = (params.width > 0 ? params.width : part.getWidth()) - part.getPaddingLeft() - part.getPaddingRight(); // 不把图片边距算入源宽高比。
            sourceH = (params.height > 0 ? params.height : part.getHeight()) - part.getPaddingTop() - part.getPaddingBottom(); // 时间层底距不会被当成图片的一部分。
            if (part == target && (sourceW <= 0 || sourceH <= 0) && ((ImageView) part).getDrawable() == null) return false; // 零尺寸且未加载时不缓存坏比例。
        }
        original = params; // 所有前提均成立才开始本次所有权记录。
        return true; // 以后窗口变化复用此原件，不取本次安装的副本为源。
    }

    private int room(boolean horizontal, int previous) { // 从内到外计算本绘制面可用的总尺寸，包含其自身内距。
        int used = 0; // 只累计外部占位，不计本次用于补偿变换的外距。
        int limit = Integer.MAX_VALUE; // 没有固定限高时允许列表行自然增高。
        int measured = Integer.MAX_VALUE; // 单独记录真实父界，首次不据此限制放大。
        for (int i = 0; i < path.size() - 1; i++) { // 在实际行根停止，不读取同级消息或聊天内容。
            ViewGroup.LayoutParams lp = i == 0 ? original : path.get(i).getLayoutParams(); // 不能重复扣除已写入的表情补偿。
            if (lp instanceof ViewGroup.MarginLayoutParams margins) { // 负外距不用于扩大可用区域。
                used += horizontal ? Math.max(0, margins.leftMargin) + Math.max(0, margins.rightMargin) : Math.max(0, margins.topMargin) + Math.max(0, margins.bottomMargin); // 保留原生间距。
            }
            View parent = path.get(i + 1); // 当前子控件的真实直接父级。
            if (parent == row) break; // 行内距已从列宽扣除，行高不能限制媒体扩展。
            used += horizontal ? parent.getPaddingLeft() + parent.getPaddingRight() : parent.getPaddingTop() + parent.getPaddingBottom(); // 逐层扣除不可绘制区，包括时间层保留的空间。
            ViewGroup.LayoutParams params = parent.getLayoutParams(); // 只有显式正尺寸才是首次布局的硬上限。
            int fixed = horizontal ? params.width : params.height; // 区分宽高方向，不对窄竖图强制方框。
            if (fixed > 0) limit = Math.min(limit, fixed - used); // 不能超出固定外框。
            int actual = (horizontal ? parent.getWidth() : parent.getHeight()) - used; // 等实际重测后再判断包装层是否拒绝扩展。
            if (actual > 0) measured = Math.min(measured, actual); // 未完成布局的空层不能成为永久上限。
        }
        if (horizontal) limit = Math.min(limit, Math.min(column - used, column - column / 5)); // 行内至少预留五分之一给头像和对侧空白，不重复扣减。
        int cap = horizontal ? capW : capH; // 两个方向各自只允许一次被动缩小。
        if (cap == 0 && measured < previous) { // 已提交并重测后仍受限时，按实际空间纠偏一次。
            cap = measured; // 固定此列上限，杜绝包装层收缩和再次放大的循环。
            if (horizontal) capW = cap; // 列宽改变时由 resize 释放。
            else capH = cap; // 独立记录固定高度以外的宿主限制。
        }
        return cap == 0 ? limit : Math.min(limit, cap); // 保留更严格的显式限制。
    }

    private void sizeImage(ImageView image, int edge, int maxW, int maxH) { // 不调用解码、下载、播放或图片替换接口。
        int padW = image.getPaddingLeft() + image.getPaddingRight(); // 左右内距不属于图片内容。
        int padH = image.getPaddingTop() + image.getPaddingBottom(); // 只读取当前底距，时间层可独立增减。
        int w = sourceW, h = sourceH; // 图片未加载时使用本次初始的有效宽高。
        if (part != target) { // 已核实的行动画与单表情使用同一方框。
            w = h = 1; // 内容仍由 FIT_CENTER 等比缩放，不拉成方形。
        } else { // 只有独立图片按固有比例计算外框。
            Drawable drawable = image.getDrawable(); // 局部查询几何，不缓存图片或遍历其内容。
            if (drawable != null && drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0) { // 异步加载后以实际比例代替初始占位。
                w = drawable.getIntrinsicWidth(); // 不依赖被宿主裁切过的控件宽度。
                h = drawable.getIntrinsicHeight(); // 同一绘制对象提供高度。
            }
        }
        Box box = fit(w, h, edge, maxW - padW, maxH - padH); // 先限制可绘制区域，再加回内距。
        if (box == null) return; // 空间尚不足时等待下一次真实布局。
        int width = Math.min(maxW, Math.max(box.width + padW, image.getMinimumWidth())); // 不抵消时间层对极窄图片设置的最小宽度。
        int height = box.height + padH; // 时间底距仅在外框中计一次。
        if (image.getScaleType() != ImageView.ScaleType.FIT_CENTER) { // 禁用拉伸及居中裁切，保留原有图片对象和播放状态。
            oldType = image.getScaleType(); // 在写入之前备份，异常路径也可恢复。
            image.setScaleType(ImageView.ScaleType.FIT_CENTER); // 小图允许等比放大，长图完整居中。
        }
        if (width == frameW && height == frameH) return; // 相同目标尺寸不重复调用 setLayoutParams。
        ViewGroup.MarginLayoutParams next = original instanceof RelativeLayout.LayoutParams relative ? new RelativeLayout.LayoutParams(relative) : new LinearLayout.LayoutParams((LinearLayout.LayoutParams) original); // 按实际类型复制，保留相对定位或线性布局规则。
        next.width = width; // 只改当前绘制面的横向尺寸。
        next.height = height; // 不改外层包装、按钮或进度层。
        install(next, width, height); // 记录本次期望值，下一次布局检查实际约束。
        notice(part == target ? 8 : 16, part == target ? "单图已按配置和行宽等比适配。" : "行内动画表情已按配置设置等比方框。"); // 只报告已执行的类别。
    }

    private void sizeFace(int edge, int maxW, int maxH) { // 用变换处理固定大小的表情跨度，不能靠改变文字控件字号实现。
        Box box = fit(1, 1, edge, maxW, maxH); // 与行动画使用相同内容方框。
        if (box == null || box.width == frameW) return; // 无可用面积或尺寸未变时不触发重排。
        int side = box.width; // 两方向同一边长。
        LinearLayout.LayoutParams base = (LinearLayout.LayoutParams) original; // 已核对无权重的选择框直属子项。
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(base); // 每次从未改动的原件计算，不累积补偿。
        next.width = sourceW; // 固定变换前的原生测量宽，缩小时避免文字重排或被截断。
        next.height = sourceH; // 保留原始基线和完整行高。
        int dx = side - sourceW, dy = side - sourceH; // 放大时扩展外距，缩小时用负差额回收占位。
        int left = dx / 2, top = dy / 2; // 围绕宿主原有的中心枢轴平分占位差。
        next.setMargins(base.leftMargin + left, base.topMargin + top, base.rightMargin + dx - left, base.bottomMargin + dy - top); // 两边合计恰好补足方框，多出的一像素归末边。
        if (base.isMarginRelative()) { // 保留原始布局方向，避免解析相对边距时覆盖补偿。
            next.setMarginStart(base.getMarginStart() + left); // 起始边只加一次对应的差额。
            next.setMarginEnd(base.getMarginEnd() + dx - left); // 结束边补足剩余像素。
        }
        factor = faceScale(sourceW, sourceH, side); // 同一实测盒子决定两个方向的统一缩放系数。
        part.setScaleX(factor); // 仅缩放内容面，时间图层和点击容器原比例保留。
        part.setScaleY(factor); // 不把非正方形绘制面强行拉伸。
        install(next, side, side); // 让父容器按真实显示面积排版，不靠溢出绘制。
        notice(32, "单系统表情已等比缩放并同步布局占位。"); // 说明实际处理的表情类型。
    }

    private void install(ViewGroup.MarginLayoutParams next, int width, int height) { // 将参数副本和期望几何一起登记。
        frameW = width; // 记录实际占位而不是变换前的文字宽度。
        frameH = height; // 下一次重排能检测父容器的真实高度限制。
        installed = next; // 写入前保留归属标识，失败时按实际对象判断是否还原。
        part.setLayoutParams(next); // 只提交一次，不额外请求布局或强制测量。
    }

    private boolean mine() { // 宿主替换参数对象或原地改变宽高后不再拥有它。
        return installed != null && part.getLayoutParams() == installed && installed.width == (face ? sourceW : frameW) && installed.height == (face ? sourceH : frameH); // 不能仅凭尺寸相等回写其他绑定。
    }

    private boolean owns() { // 检测宿主主动接管或其他动画改变显示状态。
        if (installed != null && !mine()) return false; // 不重新抢回已被改写的参数。
        if (installed == null && original != null && part.getLayoutParams() != original) return false; // 初次等待期间已更换的参数也不能覆盖。
        if (face) return part.getScaleX() == factor && part.getScaleY() == factor; // 只继续本次登记的等比变换。
        return installed == null || ((ImageView) part).getScaleType() == ImageView.ScaleType.FIT_CENTER; // 宿主切换显示方式后停止接管。
    }

    @Override // 在 RowDecor 释放时间层之后、宿主重新绑定之前调用。
    public void run() { // 先关闭异步入口，再分别还原仍属于本次的各项状态。
        if (closed) return; // 重复清理不干扰新行。
        closed = true; // 先拦截已出队的旧回调。
        safely(() -> part.removeCallbacks(pending)); // 只撤回本次排队的尺寸动作。
        safely(() -> part.removeOnAttachStateChangeListener(this)); // 不影响宿主或时间层的挂窗处理。
        for (View view : path) safely(() -> view.removeOnLayoutChangeListener(this)); // 每层独立解除，单项异常不会中断其余恢复。
        if (face && factor != 1f) { // 原始缩放已核实为单位比例。
            safely(() -> { if (part.getScaleX() == factor) part.setScaleX(1f); }); // 宿主另改过的横向变换不恢复。
            safely(() -> { if (part.getScaleY() == factor) part.setScaleY(1f); }); // 纵向独立检查，防止部分失败残留。
        }
        if (oldType != null && part instanceof ImageView image) { // 只有实际改过图片显示方式时才归还。
            safely(() -> { if (image.getScaleType() == ImageView.ScaleType.FIT_CENTER) image.setScaleType(oldType); }); // 保留后来设置的其他缩放方式。
        }
        safely(() -> { if (mine()) part.setLayoutParams(original); }); // 归还原始参数对象，连同布局规则、边距与自适应语义一起恢复。
    }

    private static void safely(Runnable restore) { // 每个恢复动作拥有独立异常边界。
        try { // 即使某个宿主控件已销毁也继续处理其他层。
            restore.run(); // 执行调用方指定的单项撤销。
        } catch (RuntimeException | LinkageError error) { // 不泄露异常正文。
            notice(64, "媒体尺寸有部分状态未能恢复，其余清理继续。"); // 首次失败提供可排查提示。
        }
    }

    private static void notice(int bit, String message) { // 仅从界面线程传入固定的非敏感说明。
        if ((reported & bit) != 0) return; // 不按行刷屏。
        reported |= bit; // 写入前去重，避免诊断重入。
        try { // 诊断通道故障不能改变布局结果。
            TotEntry.log(message); // 复用模块统一的诊断入口。
        } catch (RuntimeException | LinkageError ignored) { // 日志通道本身不可用时静默返回。
            return; // 不递归写入失败诊断。
        }
    }
}
