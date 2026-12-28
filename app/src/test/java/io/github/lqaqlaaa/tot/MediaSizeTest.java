package io.github.lqaqlaaa.tot; // 与生产几何方法同包，不加载 TIM 或创建 Android 控件。

import org.junit.Test; // 按 JUnit 4 约定执行尺寸边界测试。

import static org.junit.Assert.assertEquals; // 核对整数像素和等比缩放系数。
import static org.junit.Assert.assertFalse; // 验证缺少有效重测请求或已经用尽机会时不阻挡绘制。
import static org.junit.Assert.assertNotNull; // 正常输入必须产生可用尺寸。
import static org.junit.Assert.assertNull; // 不合法或尚未测量的输入应拒绝排版。
import static org.junit.Assert.assertTrue; // 检查居中补偿后每个边界都在方框内部。

public class MediaSizeTest { // 使用合成的尺寸数据，不接触图片、表情内容和消息。
    private static void check(int expectedW, int expectedH, MediaSize.Box box) { // 同时验证预期两边，避免只核长边而漏掉变形。
        assertNotNull(box); // 有效输入必须产生非空外框。
        assertEquals(expectedW, box.width); // 宽度对应可绘制区域，不含时间边距。
        assertEquals(expectedH, box.height); // 高度应按相同倍率取整。
    }

    @Test // 默认值由主线提供，这里只验证尺寸配置到物理像素的转换。
    public void configBoundariesAndDensity() { // 验证原始档、默认档、上下端点和非法密度。
        assertEquals(0, MediaSize.pixels(0, 3f)); // 原始档不能被最小值强制放大。
        assertEquals(0, MediaSize.pixels(71, 1f)); // 小于可选下限时不接管。
        assertEquals(72, MediaSize.pixels(72, 1f)); // 下限本身有效。
        assertEquals(378, MediaSize.pixels(144, 2.625f)); // 默认档按窗口的实际密度换算。
        assertEquals(189, MediaSize.pixels(145, 1.3f)); // 半像素边界按最近像素向上取整。
        assertEquals(720, MediaSize.pixels(240, 3f)); // 上限本身有效。
        assertEquals(0, MediaSize.pixels(241, 1f)); // 超出配置范围不写入布局。
        assertEquals(0, MediaSize.pixels(144, Float.NaN)); // 无效浮点必须拒绝。
        assertEquals(0, MediaSize.pixels(144, Float.POSITIVE_INFINITY)); // 无穷不能变成巨大外框。
        assertEquals(0, MediaSize.pixels(144, 0f)); // 未取得显示密度时不改动宿主。
        assertEquals(0, MediaSize.pixels(144, Float.MAX_VALUE)); // 有限但乘法溢出的异常密度也不能通过。
    }

    @Test // 不区分过小或过大，统一按长边缩放。
    public void enlargeAndReduce() { // 分别检查横图、竖图、奇数短边以及表情方框。
        check(144, 72, MediaSize.fit(12, 6, 144, 320, 400)); // 过小横图允许放大。
        check(96, 144, MediaSize.fit(2000, 3000, 144, 320, 400)); // 过大竖图按原始比例缩小。
        check(145, 73, MediaSize.fit(2, 1, 145, 320, 400)); // 半像素短边取整不丢失一整行。
        check(144, 144, MediaSize.fit(1, 1, 144, 320, 400)); // 动画和单系统表情使用同一方框。
    }

    @Test // 宽度限制只影响实际超宽的内容，独立的限高也要保持比例。
    public void narrowColumnAndHeightLimit() { // 模拟分屏收窄、旋转恢复以及固定父框。
        check(90, 45, MediaSize.fit(8, 4, 240, 90, 500)); // 横图受限后高度同步缩小。
        check(60, 240, MediaSize.fit(1, 4, 240, 90, 500)); // 窄列仍能容纳细长竖图的完整长边。
        check(30, 120, MediaSize.fit(1, 4, 240, 30, 500)); // 真正超宽的竖图按列宽缩小。
        check(80, 80, MediaSize.fit(1, 1, 144, 200, 80)); // 固定高度更小时方框不能挤出父层。
        check(100, 50, MediaSize.fit(8, 4, 240, 160, 50)); // 高度约束比横向更紧，仍按同比例收缩。
        check(240, 120, MediaSize.fit(8, 4, 240, 320, 500)); // 列宽恢复后再次计算可回到指定长边。
    }

    @Test // 预绑定和异常图片都不能生成非法布局值。
    public void rejectsEmptyAndHandlesExtremeInputs() { // 覆盖零尺寸、负内容区与大整数乘法。
        assertNull(MediaSize.fit(0, 1, 144, 100, 100)); // 尚无源宽度。
        assertNull(MediaSize.fit(1, -1, 144, 100, 100)); // 绘制对象未提供有效高度。
        assertNull(MediaSize.fit(1, 1, 0, 100, 100)); // 原始档无目标像素。
        assertNull(MediaSize.fit(1, 1, 144, -1, 100)); // 内距超过列宽。
        assertNull(MediaSize.fit(1, 1, 144, 100, 0)); // 父框没有剩余高度。
        check(240, 1, MediaSize.fit(Integer.MAX_VALUE, 1, 240, 500, 500)); // 极宽图片的最短边不会变成零。
        check(1, 240, MediaSize.fit(1, Integer.MAX_VALUE, 240, 500, 500)); // 极高图片也保留至少一像素。
        check(240, 240, MediaSize.fit(Integer.MAX_VALUE, Integer.MAX_VALUE, 240, 500, 500)); // 两边都很大时仍得到准确方框。
    }

    @Test // 复用同一控件时，新图的外框不能从上一项已经缩放过的实测宽高推算。
    public void bindUsesPairedGeometryBeforeFirstMeasure() { // 合成横图换竖图与自适应布局的两种绑定。
        MediaSize.Box portrait = MediaSize.photoSource(true, 400, 800, 640, 320, 144, 72); // 新消息提供竖向参数，旧横图的固有和实测尺寸都仍存在。
        check(400, 800, portrait); // 在未进入新布局之前选取本次参数的完整一对。
        check(72, 144, MediaSize.fit(portrait.width, portrait.height, 144, Integer.MAX_VALUE, Integer.MAX_VALUE)); // 首轮列宽未知也能预排到配置长边。
        MediaSize.Box landscape = MediaSize.photoSource(true, -2, -2, 1200, 600, 72, 144); // 自适应参数没有提供比例，但本次图片已有固有尺寸。
        check(1200, 600, landscape); // 自适应图片不能使用刚才那条竖图的实测值。
        check(90, 45, MediaSize.fit(landscape.width, landscape.height, 144, 90, 300)); // 实际列宽收窄时用原比例纠偏，不重复压缩先前结果。
    }

    @Test // 宿主只有部分尺寸时，不能跨来源拼出本来不存在的长宽比。
    public void incompleteBindWaitsForThisLayout() { // 模拟预取、占位及随后完成的真实布局。
        assertNull(MediaSize.photoSource(true, 560, -2, 0, 360, 320, 960)); // 旧实测值完整也不能补足本次缺少的高度。
        assertNull(MediaSize.photoSource(true, -2, -2, 0, 0, 400, 200)); // 首次绑定未取得几何，不能把旧行当成当前内容。
        check(300, 150, MediaSize.photoSource(false, 560, -2, 0, 360, 300, 150)); // 新布局完成后整对使用实际内容区，而不是把固定宽和实测高混用。
        check(320, 640, MediaSize.photoSource(false, -2, -2, 320, 640, 300, 150)); // 新图片已加载时以固有比例替代无效参数和占位外框。
        assertNull(MediaSize.photoSource(false, -2, -2, -1, -1, 0, 150)); // 无法确认有效宽度时交还宿主，不产生零宽布局。
    }

    @Test // 参数已于绑定时写入但尚未重测，也属于同一个需要保护的首帧。
    public void changedPhotoCanDeferOnlyOncePerBinding() { // 连续回调、缓存行重挂及新消息绑定分别验证。
        MediaSize.FirstDraw first = new MediaSize.FirstDraw(); // 一个对象代表一轮真实绑定，布局变动不会创建新预算。
        assertTrue(first.defer(true, true, true, 640, 320, 144, 72)); // 可见大图仍待缩小时，只给一次重测机会。
        for (int i = 0; i < 64; i++) { // 模拟父层持续拒绝重排或同一绑定被多次挂回。
            assertFalse(first.defer(true, true, true, 640, 320, 144, 72)); // 即使每次几何都不匹配，也不能重复取消窗口绘制。
        }
        MediaSize.FirstDraw rebound = new MediaSize.FirstDraw(); // 同一个视图下一条消息独立判断，不继承旧绑定的首次状态。
        assertTrue(rebound.defer(true, true, true, 72, 420, 72, 144)); // 只有高度未生效也需要先重测一次。
        assertFalse(rebound.defer(true, true, true, 300, 144, 72, 144)); // 不允许宽高方向各取消一次。
    }

    @Test // 没有真实错帧时不得靠拦截窗口等待图片加载。
    public void readyHiddenOrUnownedPhotosNeverHoldDrawing() { // 每个无效条件都用全新绑定测试，避免前一断言耗尽预算而误通过。
        MediaSize.FirstDraw ready = new MediaSize.FirstDraw(); // 首次测量已正确的图片不能在之后的滚动中突然暂缓。
        assertFalse(ready.defer(true, true, true, 144, 72, 144, 72)); // 参数值与实际外框一致，无需拦帧。
        assertFalse(ready.defer(true, true, true, 144, 72, 90, 45)); // 首帧已通过，后续分屏变化不恢复拦帧资格。
        assertFalse(new MediaSize.FirstDraw().defer(false, true, true, 480, 240, 144, 72)); // 已换绑或宿主接管的参数不能再影响绘制。
        assertFalse(new MediaSize.FirstDraw().defer(true, false, true, 480, 240, 144, 72)); // 没有待执行的布局请求就不能凭尺寸差阻挡窗口。
        assertFalse(new MediaSize.FirstDraw().defer(true, true, false, 480, 240, 144, 72)); // 隐藏的聊天图不能干扰其他可见内容。
        assertFalse(new MediaSize.FirstDraw().defer(true, true, true, 0, 240, 144, 72)); // 空外框没有可见大图，不等待解码。
        assertFalse(new MediaSize.FirstDraw().defer(true, true, true, 480, 240, 144, 0)); // 缺失目标高度时不请求无意义重测。
        assertFalse(MediaSize.holdWindow(null)); // 已失去窗口的回调不能获得暂缓资格。
    }

    @Test // 没有完整比例且已经请求重测时，也要在首次显示前给出受限外框。
    public void pendingLayoutUsesCeilingUntilRealPhotoArrives() { // 验证未知比例、窄列、恢复真图及只允许一次的重测机会。
        MediaSize.PhotoPass pass = new MediaSize.PhotoPass(); // 新绑定没有上一项的布局证明。
        Object params = new Object(); // 只模拟参数对象身份，不创建 Android 视图。
        assertFalse(pass.fresh(params, -2, -2)); // 已复用控件的旧实测值不能在首次回调前被采信。
        MediaSize.Box limit = MediaSize.PhotoPass.frame(0, 0, 144, 360, 500); // 当前没有合法参数对或可用的图片比例。
        check(144, 144, limit); // 先提交长边上限，不能把宿主大图原尺寸送去绘制。
        MediaSize.FirstDraw first = new MediaSize.FirstDraw(); // 模拟本次已经提交临时上限，实际外框尚未重测。
        assertTrue(first.defer(true, true, true, 720, 480, limit.width, limit.height)); // 待重测的大图首帧允许暂缓一次。
        assertFalse(first.defer(true, true, true, 720, 480, limit.width, limit.height)); // 宿主始终报告待布局时不得一直挡帧。
        check(90, 90, MediaSize.PhotoPass.frame(0, 0, 144, 90, 500)); // 分屏时即使占位也受可用宽度限制。
        check(72, 144, MediaSize.PhotoPass.frame(300, 600, 144, 360, 500)); // 真图比例替代临时方框，不能永久锁成正方形。
        assertNull(MediaSize.PhotoPass.frame(0, 120, 144, 360, 500)); // 宽高只有一侧有效时不混入其他来源。
    }

    @Test // 同一参数对象原地改写也必须使此前的实测证明过期。
    public void onlyMeasuredParametersOfThisBindingAreFresh() { // 模拟真实布局、异步后写、离窗和换消息。
        MediaSize.PhotoPass pass = new MediaSize.PhotoPass(); // 本轮独立保存参数证据。
        Object params = new Object(); // 代表初始宿主参数。
        pass.measured(params, 500, -2); // 仅本次真实布局完成时登记。
        assertTrue(pass.fresh(params, 500, -2)); // 同一对象和参数值可提供本次实测宽高。
        assertFalse(pass.fresh(params, 501, -2)); // 宿主原地改宽后不能再使用旧实测高度。
        assertFalse(pass.fresh(new Object(), 500, -2)); // 数值相同而参数对象不同也需要重新布局。
        assertFalse(new MediaSize.PhotoPass().fresh(params, 500, -2)); // 即使视图和参数重用，新消息也不能继承旧项的测量凭据。
        pass.measured(null, 0, 0); // 模拟离窗清空测量凭据。
        assertFalse(pass.fresh(params, 500, -2)); // 重挂必须等本次新布局。
    }

    @Test // 宿主异步替换布局时只接受同项、合法且次数有限的参数回填。
    public void asynchronousPhotoOverridesHaveAFixedBudget() { // 对不合规的重写逐一核查，并模拟持续争用。
        MediaSize.PhotoPass pass = new MediaSize.PhotoPass(); // 一次绑定仅创建一份认领预算。
        assertFalse(pass.reclaim(false, true, 480, 320)); // 过期消息不可以认领其他消息的新图。
        assertFalse(pass.reclaim(true, false, 480, 320)); // 布局类型或权重已经不兼容时退出。
        assertFalse(pass.reclaim(true, true, 0, 320)); // 宿主主动收起的零宽不应被放大。
        assertFalse(pass.reclaim(true, true, -3, 320)); // 不识别的自适应标志不能复制。
        assertFalse(pass.reclaim(true, true, 320, 0x01000000)); // 高度含状态位时不能回写布局。
        assertTrue(pass.reclaim(true, true, -2, -1)); // 首次合法回填可以恢复标准自适应语义。
        pass.measured(null, 0, 0); // 离窗不能重置累计认领次数。
        assertTrue(pass.reclaim(true, true, 240, 480)); // 第二次真图回填可更新恢复基线。
        for (int index = 0; index < 64; index++) { // 模拟宿主连续重写尺寸的极端情况。
            assertFalse(pass.reclaim(true, true, 500 + index, 240)); // 用尽两次后必须永久交还该绑定的后续布局。
        }
    }

    @Test // 表情绘制面只有统一倍率，父层以整数外距补齐显示面积。
    public void faceScaleAndCenteredMargins() { // 用放大、缩小和奇偶尺寸的组合检查两边不越界。
        assertEquals(0f, MediaSize.faceScale(0, 80, 144), 0f); // 没有原始尺寸不应用变换。
        assertEquals(3f, MediaSize.faceScale(48, 32, 144), 0f); // 非正方形表情按原长边放大。
        assertEquals(.5f, MediaSize.faceScale(288, 192, 144), 0f); // 原长边过大时允许缩小。
        int[] sides = {72, 73, 144, 239, 240}; // 包含奇偶边长和两个配置端点。
        int[] sizes = {19, 40, 71, 72, 73, 143, 144, 201, 320}; // 混合原生宽高，覆盖向内和向外补偿。
        for (int side : sides) { // 每个目标方框分别验算。
            for (int w : sizes) { // 改变原始横向测量宽度。
                for (int h : sizes) { // 同时覆盖原始高度与宽度不同的情况。
                    float scale = MediaSize.faceScale(w, h, side); // 只调用生产函数计算一个统一比例。
                    assertTrue(scale > 0f && scale * Math.max(w, h) >= side - 1.001f); // 不能为了避免溢出而无故缩小表情。
                    inside(w, side, scale); // 核对水平方向的两侧净空。
                    inside(h, side, scale); // 核对垂直方向的两侧净空。
                }
            }
        }
    }

    private static void inside(int raw, int side, float scale) { // 独立推导居中缩放后的真实起止位置。
        double center = (side - raw) / 2 + raw * .5; // 布局外距采用整除，绘制层的枢轴在原生盒子中心。
        double radius = raw * scale * .5; // 保留浮点精度，不通过整型截断掩盖越界。
        assertTrue(center - radius >= -.001); // 首边不能溢出，误差仅容许浮点舍入。
        assertTrue(center + radius <= side + .001); // 末边不能被父层裁剪。
    }
}
