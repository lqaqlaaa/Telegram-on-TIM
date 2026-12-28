package io.github.lqaqlaaa.tot; // 把首屏等待和行归属规则独立出来，允许在普通 JVM 复验。

final class RowWake { // 不接收昵称、正文或会话标识，只比较当前轮对象。
    static final int LIMIT = 7; // 一次真实绑定只允许七次主体或槽位补查。

    private RowWake() {} // 规则无共享可变状态，不需要实例。

    static int delay(int pass) { // 首两次赶在动画帧，后续覆盖入场过渡和约一秒后的组件刷新。
        return switch (pass) { // 次数仅在真实挂窗回调执行时消耗。
            case 0, 1 -> 0; // 连续两个动画帧优先填好首屏。
            case 2 -> 48; // 给异步插入的槽位一次布局机会。
            case 3 -> 120; // 避免在加载期间每帧搜索组件。
            case 4 -> 240; // 等待入场动画释放主体。
            case 5 -> 400; // 覆盖列表二次刷新。
            case 6 -> 520; // 最后一次累计已过一秒，不建立常驻轮询。
            default -> -1; // 非法序号或预算耗尽都不安排回调。
        };
    }

    static boolean current(Object ticket, Object live, Object expected, Object displayed) { // 仅同一轮和同一消息实例都仍有效时允许重新投递。
        return ticket != null && ticket == live && expected != null && expected == displayed; // 旧票、空弱引用和内容相等的不同实例都不能复用。
    }
}
