package io.github.lqaqlaaa.tot; // 直接调用生产环境的嵌套判断，不依赖 Android 或框架替身。

import java.util.ArrayList; // 构造值相等但身份不同、且散列值可变的组件标识。
import org.junit.Test; // 沿用工程的 JUnit 4 测试入口。
import static org.junit.Assert.assertFalse; // 核对内层不会重复清理、安装或残留计数。
import static org.junit.Assert.assertThrows; // 检查异常退出后仍能重新绑定。
import static org.junit.Assert.assertTrue; // 核对每个组件最外层的独立处理资格。

public class BindDepthTest { // 复现完整绑定与换肤共用回调时的实际进入、收尾次序。
    @Test // f(A) 内再次 f(A) 并触发 G(A)，只有最外层允许更改绑定。
    public void nestedSameComponentResetsAndAppliesOnlyOnce() { // 同一实例连续重入三层。
        BindDepth depth = new BindDepth(); // 使用正式组件计数器。
        Object a = new Object(); // 三层均传入同一个组件身份。
        assertTrue(depth.enter(a)); // 外层完整绑定应清理上一次布局。
        assertFalse(depth.enter(a)); // 内层完整绑定不能再清理一次。
        assertFalse(depth.enter(a)); // 内层换肤同样不重复清理。
        assertFalse(depth.outermost(a)); // 换肤返回时不能抢先挂监听。
        depth.exit(a); // 退出换肤，仍有两层完整绑定。
        assertFalse(depth.outermost(a)); // 内层完整绑定返回时也不能安装。
        depth.exit(a); // 退出内层完整绑定。
        assertTrue(depth.outermost(a)); // 最外层才可登记唯一的布局快照。
        depth.exit(a); // 完成后释放组件引用。
        assertFalse(depth.outermost(a)); // 栈外的后置调用不能再次安装。
        assertTrue(depth.enter(a)); // 同一组件复用到下一条时获得新的清理机会。
        depth.exit(a); // 结束下一条的调用。
    }

    @Test // f(A) 内的 G(B) 必须独立处理，不能按线程或对象值误判为同一条。
    public void equalComponentsAndInterleavedCallbacksAreIndependent() { // 在 B 中重新进入 A，验证按身份而非仅看栈顶。
        BindDepth depth = new BindDepth(); // 两个组件共用同一回调实例的计数器。
        ArrayList<Integer> a = new ArrayList<>(); // 第一个空列表标识组件 A。
        ArrayList<Integer> b = new ArrayList<>(); // 第二个空列表与 A 值相等但不是同一个实例。
        assertTrue(depth.enter(a)); // 开始 A 的完整绑定。
        assertTrue(depth.enter(b)); // B 的独立换肤必须能够清理自己的旧布局。
        assertFalse(depth.enter(a)); // B 内再次进入 A 仍属于 A 的内层。
        a.add(1); // 改变 A 的普通散列值，不能使身份计数失效。
        assertFalse(depth.outermost(a)); // 内层 A 不能重复安装。
        depth.exit(a); // 返回到 B 的换肤过程。
        assertTrue(depth.outermost(b)); // 外层 A 尚未完成也不得吞掉 B 的换肤结果。
        depth.exit(b); // 仅移除 B 的记录。
        assertFalse(depth.outermost(b)); // 已退出的 B 没有安装资格。
        assertTrue(depth.outermost(a)); // A 的最外层仍可正常收尾。
        depth.exit(a); // 清掉已改变普通散列值的 A。
        assertFalse(depth.outermost(a)); // 确认没有残留深度。
    }

    @Test // 模拟外层收尾抛错及无配对的额外退出。
    public void exceptionalExitDoesNotPoisonReuse() { // 只注入异常，不替换或复制生产计数算法。
        BindDepth depth = new BindDepth(); // 使用与绑定回调一致的状态对象。
        Object a = new Object(); // 用同一实例检查失败后的再次进入。
        assertFalse(depth.enter(null)); // 无组件时不登记状态。
        assertFalse(depth.outermost(null)); // 空值不应得到安装资格。
        assertTrue(depth.enter(a)); // 先进入一次有效的绑定。
        assertThrows(IllegalStateException.class, () -> { // 验证清理不吞掉原异常。
            try { // 模拟最外层安装期间出错。
                throw new IllegalStateException(); // 主动制造失败，确认 finally 仍可退出。
            } finally { // 与真实后置回调采用相同退出时机。
                depth.exit(a); // 释放失败的绑定。
            }
        });
        assertFalse(depth.outermost(a)); // 失败后的状态必须已经清空。
        depth.exit(a); // 没有配对的退出不应产生负计数。
        assertTrue(depth.enter(a)); // 同一实例下一次仍可正常清理。
        assertTrue(depth.outermost(a)); // 新绑定有独立的最终安装机会。
        depth.exit(a); // 释放测试使用的组件。
    }
}
