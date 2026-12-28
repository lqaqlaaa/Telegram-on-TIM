package io.github.lqaqlaaa.tot; // 同包调用昵称标题的生产规则，不依赖宿主控件或真实聊天数据。

import java.util.WeakHashMap; // 与实际入口一致地弱记曾见过的标签对象。
import org.junit.Test; // 由现有 JVM 单测任务发现本组用例。
import static org.junit.Assert.assertEquals; // 检查恢复后的确切布局值。
import static org.junit.Assert.assertFalse; // 错行、残留和越界必须拒绝。
import static org.junit.Assert.assertTrue; // 验证实际允许的同源填充和边界值。

public class SenderHeaderTest { // 用对象身份模拟主标签，不伪造 Android 布局或宿主消息查询结果。
    @Test // 主线已核实首次绑定时，原生标签可能早于观察器完成填充。
    public void firstVisibleValueCanBeClaimedOnlyOnce() { // 真实首次现值和首次遇见非空控件不是同一条件。
        WeakHashMap<Object, Boolean> seen = new WeakHashMap<>(); // 这组用例独享控件观察历史。
        Object label = new Object(); // 同一原生标签在各阶段保持身份不变。
        assertFalse(SenderHeader.Fill.first(null, true, true, seen)); // 空槽不能成为交接凭据。
        assertFalse(SenderHeader.Fill.first(label, false, true, seen)); // 已有文字但原生显示链隐藏时不主动显示。
        assertFalse(SenderHeader.Fill.first(label, true, false, seen)); // 空标签不能提前消耗首次就绪机会。
        assertTrue(SenderHeader.Fill.first(label, true, true, seen)); // 可见、非空且未在别行见过才允许首次交接。
        SenderHeader.Fill<Object> binding = new SenderHeader.Fill<>(); // 模拟首次候选交给当前行的独立观察状态。
        assertTrue(binding.sample(label, true, label)); // 探针开始前已经就绪，无需再发生写入通知。
        assertFalse(SenderHeader.Fill.first(label, true, true, seen)); // 同一控件换行后不得再次使用首次现值。
        assertTrue(SenderHeader.Fill.first(new Object(), true, true, seen)); // 不同原生行的首次机会相互独立。
    }

    @Test // 同步探针和异步预绘制都使用这条真实空态转换规则。
    public void silentFillRequiresAnObservedEmptyValue() { // 只有亲自看见空再见到非空才替代文字通知。
        SenderHeader.Fill<Object> binding = new SenderHeader.Fill<>(); // 使用一次独立绑定的生产状态机。
        Object label = new Object(); // 模拟同一个未替换的原生主标签。
        assertFalse(binding.sample(label, true, null)); // 一开始就是非空的旧值没有证明。
        assertFalse(binding.sample(label, true, null)); // 再过一帧不能把旧值变成新消息的姓名。
        assertFalse(binding.sample(label, false, null)); // 无通知清空只建立空态，不绘制空白标题。
        assertTrue(binding.sample(label, true, null)); // 同一控件无通知地从空转为非空可申请确认。
        assertFalse(binding.sample(label, true, null)); // 稳定值不反复触发消息核验。
        assertFalse(binding.sample(label, false, label)); // 有改写通知但最终为空，同样不能显示。
        assertTrue(binding.sample(label, true, null)); // 同项清空后允许真实无通知回填。
    }

    @Test // 换主标签、从父级摘下后挂回均会终止旧空态。
    public void replacementRejectsOldSignalsAndEmptyHistory() { // 即便值相等也必须校验对象引用。
        SenderHeader.Fill<Object> binding = new SenderHeader.Fill<>(); // 模拟同一槽内的先后两个控件。
        Object old = new String("slot"); // 测试替身仅用于区分引用和值，不代表姓名。
        Object next = new String("slot"); // 同值但不同引用，不能接收上一对象的通知。
        assertFalse(binding.sample(old, false, null)); // 旧控件先出现空态。
        assertFalse(binding.sample(next, true, old)); // 新对象不能借用旧空态或旧监听的改写信号。
        assertTrue(binding.sample(next, true, next)); // 新对象自己的明确写入可申请确认。
        assertFalse(binding.sample(next, false, null)); // 同一对象准备下一次填充。
        assertFalse(binding.sample(null, false, null)); // 临时移除使该次未完成的观察作废。
        assertFalse(binding.sample(next, true, null)); // 原对象再次出现不能沿用摘下前的空态。
    }

    @Test // 同一标签上的同项重绑可以有真实弱交接，换项重绑没有该凭据。
    public void rebindDoesNotBorrowPreviousProof() { // 不把先前一轮的确认保存在新一轮中。
        Object label = new Object(); // 模拟持有者复用的同一个原生标签。
        SenderHeader.Fill<Object> prior = new SenderHeader.Fill<>(); // 初次绑定的真实确认状态。
        assertTrue(prior.sample(label, true, label)); // 原消息有自己的交接证明。
        SenderHeader.Fill<Object> same = new SenderHeader.Fill<>(); // 同一持有者和消息经主线核验后局部换肤。
        assertTrue(same.sample(label, true, label)); // 同项的真实交接无须重写文字。
        SenderHeader.Fill<Object> rebound = new SenderHeader.Fill<>(); // 不同消息重新建立独立状态。
        assertFalse(rebound.sample(label, true, null)); // 换项没有交接，旧姓名不能内绘。
        assertTrue(rebound.sample(label, true, label)); // 只有本轮同一控件重新填充才可确认。
    }

    @Test // 原生可点击横排必须完整位于标题带和所属行内。
    public void hitBoxMustFitBothBandAndRow() { // 与布局分支调用同一热区判据。
        assertTrue(SenderHeader.Placement.fits(12, 8, 68, 16, 80, 24, 68, 16)); // 刚好贴到允许边界时保留整排。
        assertFalse(SenderHeader.Placement.fits(12, 8, 68, 16, 80, 24, 67, 16)); // 气泡内部少一像素也不能截断可点击身份块。
        assertFalse(SenderHeader.Placement.fits(12, 8, 68, 16, 80, 24, 68, 15)); // 即使行仍有高度也不能侵入正文。
        assertFalse(SenderHeader.Placement.fits(13, 8, 68, 16, 80, 24, 68, 16)); // 横向越过当前消息行必须回退。
        assertFalse(SenderHeader.Placement.fits(12, 9, 68, 16, 80, 24, 68, 16)); // 纵向越过当前消息行必须回退。
        assertFalse(SenderHeader.Placement.fits(-1, 8, 68, 16, 80, 24, 68, 16)); // 左侧负偏移不能形成可点击区域。
        assertFalse(SenderHeader.Placement.fits(12, 8, 0, 16, 80, 24, 68, 16)); // 未测量宽度不能视作成功。
        assertFalse(SenderHeader.Placement.fits(Integer.MAX_VALUE, 8, 68, 16, 80, 24, 68, 16)); // 右边界回绕不能绕过本行限制。
    }

    @Test // 离窗、清空或换绑时按参数对象和最后写值分别保护宿主变化。
    public void restoreOnlyPropertiesStillOwnedByThisBinding() { // 真实槽折叠时写入单像素高度及零顶部外距。
        Object params = new Object(); // 用同一对象标记本次已接管的原始布局参数。
        assertTrue(SenderHeader.Placement.owns(params, params, 1, 0)); // 同对象且折叠写值未变才可继续定位。
        assertFalse(SenderHeader.Placement.owns(params, new Object(), 1, 0)); // 即使数值一致也不接管新对象。
        assertFalse(SenderHeader.Placement.owns(null, null, 1, 0)); // 没有登记的对象不能获得所有权。
        assertFalse(SenderHeader.Placement.owns(params, params, 2, 0)); // 原生改高度后应停止定位。
        assertFalse(SenderHeader.Placement.owns(params, params, 1, 5)); // 单独改外距也会使当前几何失效。
        assertEquals(-2, SenderHeader.Placement.restore(1, 1, -2)); // 本轮折叠的高度归还原自适应值。
        assertEquals(6, SenderHeader.Placement.restore(0, 0, 6)); // 本轮收起的顶部外距应归还。
        assertEquals(24, SenderHeader.Placement.restore(24, 1, -2)); // 宿主后来写入的高度不能被初值覆盖。
        assertEquals(5, SenderHeader.Placement.restore(5, 0, 6)); // 宿主后来写入的外距也必须保留。
        assertEquals(-2, SenderHeader.Placement.restore(-2, 1, -2)); // 重复交还不产生第二次偏移。
    }

    @Test // 视频和多图的实际图像必须整体位于标题下方，不靠裁剪腾空间。
    public void mediaKeepsItsWholeSurfaceBelowTheTitle() { // 与媒体外壳留位后的核对使用同一生产判据。
        assertTrue(MediaAnchor.fitsHeader(4, 20, 96, 80, 100, 20, 80, 80)); // 图像刚好填满标题下方净空允许通过。
        assertTrue(MediaAnchor.fitsHeader(4, 24, 96, 76, 100, 20, 80, 80)); // 包装层有额外上空隙但画面完整时仍可使用。
        assertFalse(MediaAnchor.fitsHeader(4, 19, 96, 80, 100, 20, 80, 80)); // 顶部不能与昵称重叠。
        assertFalse(MediaAnchor.fitsHeader(4, 21, 96, 80, 100, 20, 80, 80)); // 即使顶部避开标题，底边被截一像素也必须退出。
        assertFalse(MediaAnchor.fitsHeader(5, 20, 96, 80, 100, 20, 80, 80)); // 横向不能超出媒体外壳。
        assertFalse(MediaAnchor.fitsHeader(4, 20, 96, 79, 100, 20, 79, 80)); // 不用缩短原有画面来换取标题。
        assertFalse(MediaAnchor.fitsHeader(4, 20, 96, 0, 100, 20, 80, 80)); // 零高度的未就绪媒体不作留位依据。
        assertFalse(MediaAnchor.fitsHeader(Integer.MAX_VALUE, 20, 96, 80, 100, 20, 80, 80)); // 拒绝异常横向坐标引发的加法溢出。
    }
}
