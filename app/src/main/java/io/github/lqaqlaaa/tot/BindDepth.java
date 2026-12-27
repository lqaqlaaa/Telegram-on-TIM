package io.github.lqaqlaaa.tot; // 将嵌套判断独立出来，让实际绑定和本地回归使用同一套逻辑。

import java.util.IdentityHashMap; // 只按组件实例区分调用链，不调用宿主的相等或散列方法。

final class BindDepth { // 调用方只在主线程配对进入和退出，完整绑定与换肤共用同一计数。
    private final IdentityHashMap<Object, Integer> active = new IdentityHashMap<>(); // 仅在回调栈内暂存组件身份，不保存消息行。

    boolean enter(Object content) { // 返回真表示本组件第一次进入，调用方应先恢复旧布局。
        if (content == null) return false; // 缺少组件时不登记，也不触发清理。
        Integer count = active.get(content); // 其他组件即使正处于完整绑定，也不影响本次换肤。
        active.put(content, count == null ? 1 : count + 1); // 对同一实例的完整绑定和换肤都累计深度。
        return count == null; // 内层调用不能重复还原外层正在设置的界面。
    }

    boolean outermost(Object content) { // 在退出之前判断本次返回是否可以安装新布局。
        return Integer.valueOf(1).equals(active.get(content)); // 无前置回调或仍在嵌套时都不允许登记监听。
    }

    void exit(Object content) { // 由后置回调在 finally 中调用，异常和提前返回也必须配对退出。
        Integer count = active.get(content); // 仅查询当前组件，不改变同线程其他绑定。
        if (count == null) return; // 没有对应前置回调时不产生负深度。
        if (count == 1) active.remove(content); // 最外层完成即释放组件引用，下一次复用重新建立基线。
        else active.put(content, count - 1); // 内层结束后仍由外层负责唯一一次最终安装。
    }
}
