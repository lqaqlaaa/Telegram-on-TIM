package io.github.lqaqlaaa.tot; // 将头像交付与换绑判断留在同包纯 JVM 代码中。

final class AvatarProof { // 只比较调用时的对象身份，不持有请求、图片或消息。
    private AvatarProof() {} // 禁止实例化无状态判断工具。

    static boolean accepts(Object previousTarget, Object request, Object writer, Object delivered, Object displayed, boolean layers) { // 调用方提供真实交付与图层证据，本方法不生成或加载图片。
        if (request == null || request == previousTarget || request != writer) return false; // 必须由非空的新请求本身写入，拒绝旧请求或其他写入方。
        return delivered != null && delivered == displayed && layers; // 当前展示的必须是本次非空交付实例，同时要求图层已确认。
    }

    static boolean owns(Object expected, Object actual, Object ticket, Object current) { // 检查目标消息和本次绑定票据是否仍然有效。
        return RowWake.current(ticket, current, expected, actual); // 按票据在前的既有顺序核对两组非空引用，不按内容判等。
    }
}
