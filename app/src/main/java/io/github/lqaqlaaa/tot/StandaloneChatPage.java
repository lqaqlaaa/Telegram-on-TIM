package io.github.lqaqlaaa.tot; // 连接 TOT 自己的页面和会话状态机，不从 TIM 的视图读取任何内容。

import android.content.Context; // 在页面打开的当前窗口建立普通 Android 控件。
import android.os.Handler; // 将消息回执和超时处理投递到同一个主队列。
import android.os.Looper; // Android 页面只允许由主线程创建和使用。
import android.view.View; // 导航方只得到一个可安装的模块根节点，不拥有其中布局规则。
import android.view.ViewTreeObserver; // 监听模块窗口的回焦，不探测或等待 TIM 的控件。
import java.util.Collections; // 清除会话时发布真实的空错误态，不复用上次记录。
import java.util.Objects; // 确保导航方提供退出动作和窗口上下文。
import java.util.function.BooleanSupplier; // 由业务接线检查当前窗口还能否显示已绑定账号的数据。

final class StandaloneChatPage implements AutoCloseable, StandaloneChatView.Actions, ChatController.Screen { // 一次打开只创建一个页面和一个单会话状态机。
    private static final ChatController.Ui MAIN = new MainQueue(); // 管理回调的主队列不引用任何会话或窗口。
    private static final String ACCOUNT_UNAVAILABLE = "当前 TIM 账号不可确认或已切换，请返回后重新打开聊天。"; // 不显示账号标识或宿主异常。
    private final StandaloneChatView root; // 挂载的是 TOT 新创建的根，而非对宿主根追加装饰。
    private final ChatController controller; // 入口无法解析时没有可用控制器，不制造假历史。
    private final BooleanSupplier sameAccount; // 取数以外的视觉和操作路径也必须复核账号许可。
    private final String startupError; // 无法建立会话时只显示模块提供的固定说明。
    private Runnable leave; // 只保留当前导航方提供的关闭动作，释放时断开引用。
    private boolean started, revoked; // 窗口只启动一次；账号许可失效后必须重新打开。

    StandaloneChatPage(Context context, String title, boolean group, boolean writable, ChatController.Source source, BooleanSupplier sameAccount, Runnable leave) { // 正常页面仅接受已经校验过的单会话数据源。
        this(context, title, group, writable, Objects.requireNonNull(source), sameAccount, null, leave); // 缺少真实桥不是正常空历史。
    }

    static StandaloneChatPage unavailable(Context context, String note, Runnable leave) { // 不支持的路由或不可用状态仍由模块自行绘制。
        return new StandaloneChatPage(context, "", false, false, null, () -> false, Objects.requireNonNull(note), leave); // 不启动旧页面，不模拟读取成功。
    }

    private StandaloneChatPage(Context context, String title, boolean group, boolean writable, ChatController.Source source, BooleanSupplier sameAccount, String startupError, Runnable leave) { // 正常页和固定错误态共用同一个模块根。
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("chat main thread"); // 防止把视图创建到后台业务线程。
        this.leave = Objects.requireNonNull(leave); // 页面不能在缺少可关闭路径时接管导航。
        this.sameAccount = Objects.requireNonNull(sameAccount); // 正常窗口在展示前必须复核本次账号绑定。
        this.startupError = startupError; // 启动失败原因由入口传入，不显示导航参数或异常原文。
        root = new StandaloneChatView(Objects.requireNonNull(context), this); // 只构建新节点，不复制或遍历 TIM 视图。
        if (!writable) root.showReadOnly(); // 读页和固定错误页不露出不能提交的编辑器。
        controller = source == null ? null : new ChatController(title, group, writable, source, MAIN, this); // 没有真实路由时不登记历史或发送动作。
        root.addOnAttachStateChangeListener(new WindowLifetime()); // 模块根撤下即释放会话，回焦时重新查账号。
    }

    View view() { // 供前置导航挂载到自己的内容窗口。
        return root; // 所有内部绘制仍留在独立页面。
    }

    void start() { // 由导航层在新页面进入前从主线程调用一次。
        if (leave == null || started) return; // 已关闭页或重复进入事件不重复取数。
        started = true; // 先登记本次创建，再同步发布自有状态。
        if (startupError != null) showError(startupError); // 无效路由只有明确错误，没有可用的会话历史。
        else if (validateAccount()) controller.refresh(); // 历史取数不需要等待滑动、布局或宿主控件刷新。
    }

    private boolean validateAccount() { // 调用方只在模块窗口的主线程操作页面对象。
        if (leave == null || controller == null || revoked) return false; // 关闭、固定错误或已失效时不再查宿主。
        if (sameAccount.getAsBoolean()) return true; // 只允许继续使用打开时已核验的账号。
        revoked = true; // 即使之后切回原账号，本页也不能恢复显示旧结果。
        controller.close(); // 使在途读取、超时和发送回执失效，并清理已缓存的历史。
        showError(ACCOUNT_UNAVAILABLE); // 抹掉标题和列表，不把上次会话留在账号错误页。
        return false; // 调用方不得继续显示、读写或清理旧草稿回执。
    }

    private void showError(String note) { // 固定错误态不依赖数据源、不借安装或恢复 TIM 视图。
        root.render(new ChatState.Snapshot("", false, ChatState.Phase.ERROR, Collections.emptyList(), note, false)); // 清除已有记录并禁止发送，保留返回动作。
    }

    @Override // 用户按下模块的返回按钮时先使异步结果失效。
    public void back() { // 外部返回或者窗口销毁也可直接用 close 释放状态。
        Runnable target = leave; // 只保存本次打开的退场动作。
        if (target == null) return; // 同一次返回不能提交两次导航。
        close(); // 先撤销旧请求的显示许可，确保退出期间不会回写。
        target.run(); // 正常退出 TOT 窗口，不把内容替换成原版消息界面。
    }

    @Override // 只查询本次页面自己的数据源，不触发原版页刷新。
    public void refresh() { // 刷新保持同一根视图和同一会话。
        if (started && validateAccount()) controller.refresh(); // 只有账号仍匹配的活窗口允许重新查询。
    }

    @Override // 发送由用户触发，状态与防重规则由控制器强制检查。
    public void send(String text) { // 没有页面或桥不就绪时不会提交动作。
        if (started && validateAccount()) controller.send(text); // 不在加载和刷新时合成发送动作。
    }

    @Override // 从当前绑定接收一份新快照，不借用原版控件。
    public void render(ChatState.Snapshot snapshot) { // 取数回执到主队列之后，还要经过一次账号校验。
        if (validateAccount()) root.render(snapshot); // 账号切换与迟到结果都不能更新可见内容。
    }

    @Override // 只有明确确认后，页面才检查草稿是否仍与提交内容一样。
    public void clearSent(String exactText) { // 这不会清理后来已经修改过的草稿。
        if (validateAccount()) root.clearSent(exactText); // 账号已失效时不改旧窗口的输入或打开键盘。
    }

    @Override // 导航外部关闭、撤下或切会话时与模块返回共用同一清理。
    public void close() { // 在窗口的主线程生命周期回调调用。
        if (leave == null) return; // 主动退场和系统解除挂载可能同一轮到达。
        leave = null; // 首先阻断页面动作与画面回写。
        if (controller != null) controller.close(); // 清除控制器的历史和草稿引用，并作废迟到回执。
        showError("聊天已关闭。"); // 清除模块根中的记录和会话名，不保留离开后的聊天画面。
    }

    private final class WindowLifetime implements View.OnAttachStateChangeListener { // 只观察新建的模块根的窗口事件。
        private ViewTreeObserver observed; // 记录注册时的观察器，避免撤下后误用别的窗口。
        private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> { // 从其他界面返回时在模块窗口检查账号。
            if (focused) validateAccount(); // 不把回焦当成刷新，也不重新开启已失效请求。
        };

        @Override // 显示自己的窗口时建立监听，不借 TIM 绘制过程判断会话就绪。
        public void onViewAttachedToWindow(View view) { // 此处只检查账号且不触发历史或消息提交。
            if (leave == null) return; // 已报废页面不能重新挂载后复用。
            observed = view.getViewTreeObserver(); // 只注册在当前模块根所属窗口。
            observed.addOnWindowFocusChangeListener(focus); // 回焦时验证，不逐帧运行账号查询。
            validateAccount(); // 挂载前可能已换号，此时清除启动所获的内容。
        }

        @Override // 单次聊天根不跨窗口或 Activity 重建复用。
        public void onViewDetachedFromWindow(View view) { // 撤下时先解绑观察器，再永久关闭会话。
            if (observed != null && observed.isAlive()) observed.removeOnWindowFocusChangeListener(focus); // 只移除本模块注册的回调。
            observed = null; // 被销毁的观察器也不再持有。
            close(); // 不在旧窗口接纳后来才到达的消息。
        }
    }

    private static final class MainQueue implements ChatController.Ui { // 只负责和 Android 主线程调度器交接。
        private final Handler handler = new Handler(Looper.getMainLooper()); // 即使服务从后台回调也只在主队列修改视图。

        @Override // 统一延时和普通回执投递，不从业务回调栈同步跳入界面。
        public void post(Runnable task, long milliseconds) { // 毫秒上限由控制器决定。
            handler.postDelayed(task, milliseconds); // 同一 UI 队列按时分发，零延时也先排队。
        }

        @Override // 只移除一个任务，不误删同窗其他会话或界面工作。
        public void cancel(Runnable task) { // 所有超时任务都由当前控制器单独创建。
            handler.removeCallbacks(task); // 不依赖调用方还能访问旧窗口。
        }
    }
}
