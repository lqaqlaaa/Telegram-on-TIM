package io.github.lqaqlaaa.tot; // 这个 Activity 只挂载 TOT 自己构建的界面。

import android.app.Activity; // 使用系统生命周期，不继承 TIM 的窗口类型。
import android.content.Intent; // 独立聊天仅接收已获准的当前导航。
import android.content.res.Configuration; // 用系统的明暗模式确定默认外观。
import android.content.res.Resources; // 清空由宿主清单预设的窗口主题。
import android.graphics.Insets; // 分开取得系统栏和输入法的避让区域。
import android.graphics.drawable.ColorDrawable; // 在内容出现前为窗口提供不透明底色。
import android.os.Build; // 仅在支持的 Android 版本调用新版窗口接口。
import android.os.Bundle; // 不恢复来源不明的原生窗口视图状态。
import android.view.View; // 组装属于本窗口的内容根。
import android.view.Window; // 独立设置窗口系统栏和导航行为。
import android.view.WindowInsets; // 输入法和刘海均由模块窗口消化。
import android.view.WindowInsetsController; // 根据模块主题设置系统栏图标明暗。
import android.view.WindowManager; // 保留旧系统的键盘尺寸调整。
import android.widget.FrameLayout; // 为本窗口的所有内容提供同一不透明背景。
import android.widget.LinearLayout; // 构造发生问题时的可返回页面。
import android.widget.TextView; // 只显示固定诊断，不展示宿主异常或路由参数。
import android.content.ComponentName; // 仅为模块内部会话转换封装已核实的目标，不启动宿主活动。
import android.os.Handler; // 将会话列表的后台通知交给窗口主线程。
import android.os.Looper; // 固定窗口回执使用 Android 主队列。
import java.util.ArrayList; // 按真实回执顺序生成列表显示模型。
import java.util.IdentityHashMap; // 将每个显示项对应到源实际发布的同一行实例。

public final class ClientWindow extends Activity { // 由选路器在宿主 Activity 创建前构造，不复用宿主对象。
    private final boolean appearance; // 构造时固定窗口是否以外观设置为初始页面。
    private final boolean home; // 主界面用途由模块路由构造，不能由外部参数自行切换。
    private FrameLayout root; // 保留自己的窗口根，用于应用主题及清理。
    private StandaloneChatPage chat; // 当前聊天页退出时立即清除自己的记录和回执。
    private ClientConversationView conversations; // 自有主页的真实列表视图，不挂载 TIM 控件。
    private TimConversationSource conversationSource; // 当前窗口独有的真实会话读取和监听生命周期。
    private final Handler main = new Handler(Looper.getMainLooper()); // 后台源只能通过主线程操作本窗口。
    private final IdentityHashMap<ClientConversationView.Item, ConversationState.Row> routes = new IdentityHashMap<>(); // 点击只认当前显示模型对应的原始行实例。
    private Runnable unregisterBack; // 只记录此窗口注册的现代返回回调，不改宿主的回退栈。

    ClientWindow(boolean appearance) { // 保留独立外观路由已有的单参数构造合同。
        this(appearance, false); // 旧调用方不被隐式改成主界面用途。
    }

    ClientWindow(boolean appearance, boolean home) { // 由主路由明确区分主界面和聊天入口。
        this.appearance = appearance; // 外观用途固定于本次窗口创建。
        this.home = home && !appearance; // 外观窗口不能同时成为主界面入口。
    }

    @Override // 只建立系统 Activity 和模块自己的内容。
    protected void onCreate(Bundle savedState) { // 只恢复有限外观草稿，不恢复宿主视图或聊天内容。
        boolean systemDark = isSystemDark(); // 首次窗口配色只读取 Android 系统明暗。
        Bundle appearanceState = null; // 恢复记录仅允许包含模块外观整数草稿。
        boolean restoreAppearance = appearance; // 独立设置窗口始终以设置为初页。
        Appearance firstAppearance = Appearance.current(); // 没有合法草稿时使用已发布的模块配置。
        if ((appearance || home) && savedState != null) { // 主窗口中的设置页也应保留未提交草稿。
            try { // 错型恢复记录不能使窗口回落原版。
                restoreAppearance = appearance || savedState.getBoolean("tot.appearance.open", false); // 只恢复模块设置页身份，不反序列化聊天目标。
                if (restoreAppearance) appearanceState = savedState.getBundle("tot.appearance.draft"); // 非设置页不取外观草稿。
                if (appearanceState != null && appearanceState.getInt("version", 0) == 1) firstAppearance = ClientAppearanceDraft.restore(appearanceState.getIntArray("appearance"), firstAppearance); // 合法草稿仅决定首帧预览。
            } catch (RuntimeException invalidState) { // 取消损坏草稿，不恢复系统内容树。
                appearanceState = null; // 清除部分解包记录。
                restoreAppearance = appearance; // 主窗口恢复失败时重新核对普通入口。
                TotEntry.log("模块外观草稿无法恢复，将重新读取设置。"); // 固定诊断不含原始恢复记录。
            }
        }
        ClientTheme colors = ClientTheme.resolve(firstAppearance, systemDark); // 内容出现前先决定不透明底色。
        Resources.Theme clean = getResources().newTheme(); // 不复制 TIM 清单预设的窗口主题。
        clean.applyStyle(colors.dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar, true); // 以平台无标题主题建立基础窗口行为。
        getTheme().setTo(clean); // 当前窗口不再沿用宿主控件样式。
        super.onCreate(null); // 履行平台生命周期，不恢复上一棵视图树。
        root = new FrameLayout(this); // 所有内容从模块自己的根创建。
        root.setSaveFromParentEnabled(false); // 不让系统层级状态保存会话摘要或消息。
        try { // 成功和失败始终留在模块内容中。
            configureWindow(); // 系统栏和输入法避让只作用于本窗口。
            applyColors(colors); // 安装首棵内容前设置不透明背景。
            setContentView(root); // 只把 TOT 的根交给 Android。
            if (restoreAppearance) showAppearance(appearanceState); // 设置草稿在控件挂载前恢复。
            else if (home && !chatNavigation(getIntent())) showHome(); // 普通主页启动真正挂载自有会话列表。
            else showChat(getIntent()); // 已有聊天导航通过正常会话转换独立取数。
            TotEntry.log("TOT 自有窗口内容已装配；实际首帧和业务仍需真机验证。"); // 不把挂载回执当作完整接管成功。
        } catch (RuntimeException | LinkageError error) { // 部分构造失败也不恢复 TIM 原页面。
            navigationFailure(); // 首次装配也使用有界恢复，清理或错误页构造失败不能再次逃出。
        }
    }

    private boolean failurePage, recoveringNavigation; // 区分受控故障页并限制恢复重入，防止失败导航递归重建。

    private void guardedNavigation(Runnable action) { // 点击、系统返回和后台界面交付共用非致命异常边界。
        if (root == null || isDestroyed() || isFinishing() || recoveringNavigation) return; // 已退出或正在恢复时不再创建页面或重入恢复。
        try { // 页面构造、挂载及同步业务接线必须处在同一保护内。
            action.run(); // 不改账号围栏、导航许可或设置草稿确认标准。
        } catch (RuntimeException | LinkageError failure) { // 不捕获 VirtualMachineError、ThreadDeath 或其他致命错误。
            navigationFailure(); // 只显示固定页面故障类别，不传递异常、路由或账号参数。
        }
    }

    private void releaseSafely(Runnable release) { // 单项非致命清理失败不能阻断其余资源的撤销。
        try { // 清理仅执行一次，不自动重试有外部影响的释放。
            release.run(); // 调用方在释放前先撤销当前引用和回填身份。
        } catch (RuntimeException | LinkageError failure) { // 隔离已撤销对象的清理故障，不声称底层释放成功。
            // 不记录异常原文或参数；继续执行其他独立清理，避免旧聊天留在窗口中。
        }
    }

    private void navigationFailure() { // 一个导航故障只进入一次有界恢复，不递归调用受保护导航。
        if (recoveringNavigation || root == null || isDestroyed()) return; // 旧窗口和恢复重入不再装配故障树。
        recoveringNavigation = true; // 在清理可能触发脱离窗口回调前封闭重入。
        failurePage = true; // 故障页的系统返回与页内返回保持相同目的地。
        try { // 即使关闭或错误页构造失败也必须解除恢复标记。
            releaseSafely(() -> root.setVisibility(View.INVISIBLE)); // 先遮住旧聊天，清理或挂载失败期间不继续展示其内容。
            releaseSafely(this::closeChat); // 撤销聊天引用并尽力释放独立控制器。
            releaseSafely(this::closeConversations); // 独立撤销列表源与映射，不受聊天清理异常阻断。
            conversations = null; // 故障后不复用持有旧摘要或半成品控件的列表。
            root.removeAllViews(); // 在构造错误页前先清除所有旧内容。
            installFailure(ClientTheme.resolve(Appearance.current(), isSystemDark())); // 故障说明只使用固定文案和现有主题。
            root.setVisibility(View.VISIBLE); // 只有错误树完整挂载后才重新允许显示。
        } catch (RuntimeException | LinkageError failure) { // 故障页自身失败也不再次递归恢复或崩出应用。
            releaseSafely(() -> root.removeAllViews()); // 再尽力移除不完整错误树，不留下旧聊天内容。
            releaseSafely(() -> root.setVisibility(View.INVISIBLE)); // 最后保留不透明窗口底色及系统返回，不暴露残留控件。
        } finally { // 单次恢复完成后允许用户明确返回并重新尝试主页。
            recoveringNavigation = false; // 失败不永久锁住系统返回或下一次用户操作。
        }
    }

    private void mount(View content) { // 所有导航只替换当前模块根的直接子项。
        root.removeAllViews(); // 不复用上一页面的控件树或残留内容。
        root.addView(content, new FrameLayout.LayoutParams(-1, -1)); // 新模块页独占安全内容区。
        applyBars(); // 设置预览和已发布配置分别沿用对应系统栏颜色。
        failurePage = false; // 只有正常页面完整挂载才离开故障返回分支。
        root.setVisibility(View.VISIBLE); // 从故障隐藏回退后也只展示已完整挂载的新页面。
    }

    private static Intent homeIntent() { // 自有主页入口不携带旧会话目标或聊天正文。
        return new Intent().setComponent(new ComponentName("com.tencent.tim", "com.tencent.mobileqq.activity.SplashActivity")); // 只表示已有主页身份，不启动宿主 Activity。
    }

    private static Intent navigationIntent(Intent received) { // 接受导航时只保留既有严格校验会读取的参数。
        Intent snapshot = new Intent(received); // 独立复制组件、包、动作与数据，不改写路由身份判断。
        Bundle extras = snapshot.getExtras(); // 仅在内存中筛出导航白名单，不写恢复 Bundle 或磁盘。
        if (extras != null) { // 缺少参数的导航仍交原有严格会话校验拒绝。
            for (String key : new ArrayList<>(extras.keySet())) { // 遍历独立键快照，安全移除正文及其他无关载荷。
                boolean keep = switch (key) { // 保留键的原始类型和值，不把错型参数转换成合法参数。
                    case "key_chat_type", "key_peerId", "key_chat_name", "key_notify_app_id" -> true; // 保留普通会话与漫游标识的原始导航输入。
                    case "open_chatfragment", "isFromMainTab", "isBack2Root", "uin", "uintype", "uinname" -> true; // 保留主页聊天标记及既有旧群校验输入。
                    case "key_is_scale_chat", "key_is_miniaio", "KEY_OPEN_MINI_CHAT", "key_babyQ_need_show_video" -> true; // 拒绝非普通聊天所需的标记不能因筛选而丢失。
                    default -> false; // 不保留聊天正文、附件或无关业务对象。
                }; // 白名单不增加任何导航许可或猜测性参数。
                if (!keep) extras.remove(key); // 从副本删除无关字段，不修改收到的原 Intent。
            }
            snapshot.replaceExtras(extras); // 重建仅含导航字段的副本，保留缺键和错型的原始区别。
        }
        snapshot.setClipData(null); // 不把可能包含正文或附件的剪贴载荷留作重建入口。
        if (received.getSelector() != null) snapshot.setSelector(new Intent()); // 保留存在选择器即拒绝的语义，但不保留选择器中的业务载荷。
        return snapshot; // 后续仍由 TimChatSession 校验原有组件、类型和目标标准。
    }

    private void showHome() { // 从聊天或设置返回时仍由同一自有主页接管。
        if (!home || root == null || isDestroyed()) { // 非主页用途或失效窗口不能建立新的主页入口。
            finish(); // 保留独立聊天及独立设置窗口原有退出语义。
            return; // 窗口结束后不得继续构造列表。
        }
        setIntent(homeIntent()); // 接受回主页后立即清除旧聊天入口，旋转不能重新打开先前会话。
        closeChat(); // 退出聊天后不保留旧消息和迟到回执。
        if (conversations == null) { // 只在没有可复用自有列表时创建控件。
            conversations = new ClientConversationView(this, item -> guardedNavigation(() -> openConversation(item)), () -> guardedNavigation(() -> showAppearance(null)), () -> guardedNavigation(this::retryConversations)); // 打开、设置与重试全部经过相同异常边界，不改真实接线。
        }
        mount(conversations); // 从首次挂载起列表即为模块自建视图。
        if (conversationSource == null) startConversations(); // 仅在没有数据源时绑定本次账号并真实初读。
    }

    private void startConversations() { // 创建或重试都建立一个有独立生命周期的数据源。
        conversations.loading(); // 未得到业务成功回执前不能显示空列表。
        routes.clear(); // 刷新来源时旧行立即失去点击映射。
        try { // ABI 或账号尚未就绪只产生模块失败态。
            TimConversationSource source = TimConversationSource.open(getClassLoader()); // 只解析正常业务接口与固定账号围栏。
            conversationSource = source; // 在启动前发布引用，兼容同步状态通知。
            source.start(state -> main.post(() -> guardedNavigation(() -> { // 真正执行回执时才进入受保护的主线程更新。
                if (root == null || isDestroyed() || conversationSource != source || !source.isCurrent(state)) return; // UI 真正执行时再拒绝关闭、换源和过时状态。
                renderConversations(state); // 只把当前不可变状态映射到列表。
            }))); // 保护覆盖许可复核和实际渲染，不把后台入队当成仍然有效。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { // 不显示宿主异常、账号或目标参数。
            closeConversations(); // 部分启动失败也关闭已有源并取消回填。
            conversations.failed("会话接口或当前账号尚未就绪，请重试。"); // 失败不冒充真实零条会话。
            TotEntry.log("自有会话列表未接通：接口或账号不可用。"); // 仅使用固定故障类别，不输出异常名称或参数。
        }
    }

    private void retryConversations() { // 用户重试时连初始化失败的源也能真正重建。
        if (root == null || isDestroyed()) return; // 已销毁窗口不能继续绑定账号或服务。
        closeConversations(); // 先封闭原源回填，再建立新实例。
        startConversations(); // 不对已永久失败的旧实例反复调用无效刷新。
    }

    private void renderConversations(ConversationState state) { // 列表成功、失败与账号失效分别处理。
        routes.clear(); // 当前状态更新后旧显示项不得继续取得导航许可。
        if (state.phase() == ConversationState.Phase.LOADING) { // 加载状态单独处理，不与返回语句合写。
            conversations.loading(); // 加载期间清除可点击旧数据。
            return; // 尚无成功结果时不得建立导航映射。
        }
        if (state.phase() == ConversationState.Phase.ACCOUNT_INVALID) { // 已通过主线程源复核的账号失效必须清除当前聊天，而非只更新隐藏列表。
            boolean editing = root.getChildAt(0) instanceof ClientAppearanceView; // 设置草稿不是聊天内容，失效时保留原表单与确认状态。
            if (!editing) root.setVisibility(View.INVISIBLE); // 关闭控制器和重挂错误列表前先遮挡旧账号内容。
            releaseSafely(this::closeChat); // 先撤销聊天引用并关闭控制器，关闭异常不阻断其他清理。
            releaseSafely(this::closeConversations); // 撤销旧源和点击映射；本次已认领的清屏流程仍直接执行。
            if (home) setIntent(homeIntent()); // 失效后重建不能再从旧账号会话入口打开聊天。
            conversations.failed(state.status()); // 原样显示源的固定账号失效说明，并清除旧列表数据。
            if (!editing) mount(conversations); // 不再经过依赖已关闭源的二次保护，立即展示自有失效列表及重试入口。
            return; // 账号失效不建立新映射，也不在通知内部绑定另一个账号。
        }
        if (state.phase() == ConversationState.Phase.ERROR) { // 普通读取故障仍与账号失效区分，不无故撤销当前聊天或设置草稿。
            conversations.failed(state.status()); // 不把保留在源内部的旧快照显示成当前成功列表。
            return; // 失败状态不建立任何导航映射。
        }
        ArrayList<ClientConversationView.Item> items = new ArrayList<>(); // 只为真实成功回执建立显示集合。
        for (ConversationState.Row row : state.rows()) { // 保留全部行和业务回执顺序，不静默筛除未知类型。
            ClientConversationView.Item item = new ClientConversationView.Item(row.chatType(), row.peerUid(), row.title(), row.preview(), row.unreadCount(), row.messageTimeMillis(), row.navigable(), row.unavailableReason()); // 已核实毫秒、长计数和导航许可原样进入视图。
            items.add(item); // 一条真实行对应一条实际可见记录。
            routes.put(item, row); // 使用对象身份而不是位置或标题确定点击归属。
        }
        conversations.render(items); // 只有成功零条才显示真正空列表。
    }

    private void openConversation(ClientConversationView.Item item) { // 视图点击仍须重新取得真实源的当前行许可。
        TimConversationSource source = conversationSource; // 固定本次点击对应的源实例。
        ConversationState.Row row = routes.get(item); // 不接受调用方自行构造的等值条目。
        if (source == null || !source.canOpen(row)) { // 过时列表、换号和不支持类型都不能打开聊天。
            TotEntry.log("会话点击已拒绝：条目过期、账号变化或导航未接通。"); // 不记录私聊标题或标识。
            return; // 不根据屏幕位置猜测另一个目标。
        }
        Intent route = new Intent().setComponent(new ComponentName("com.tencent.tim", "com.tencent.mobileqq.activity.ChatActivity")); // 仅作本地转换数据封套，不调用 startActivity。
        route.putExtra("key_chat_type", row.chatType()); // 沿用已核实的 NT 普通会话类型。
        route.putExtra("key_peerId", row.peerUid()); // 使用同一真实行的 UID 或群号原串。
        route.putExtra("key_chat_name", row.title()); // 标题只用于显示，不作为目标身份。
        StandaloneChatPage next = TimStandaloneChat.prepare(this, route, this::returnHome); // 准备过程中仍由正常转换和独立账号围栏核验。
        try { // 候选页尚未转交窗口时，任何校验或清理异常都必须释放它。
            if (conversationSource != source || !source.canOpen(row)) { // 准备前后再次核对原源许可，避免跨账号接入旧行。
                TotEntry.log("会话准备已取消：原列表许可不再有效。"); // 固定说明不泄露变化前后的账号。
                return; // 候选页由 finally 统一关闭，不启动历史或宿主页面。
            }
            setIntent(navigationIntent(route)); // 列表点击已通过前后许可核验，先把重建入口切到本次会话，禁止旋转回旧目标。
            closeChat(); // 切换前撤销上一聊天的回填。
            chat = next; // 仅保存已经通过前后核验的页面。
            mount(chat.view()); // 模块布局直接替换自己的列表区域。
            chat.start(); // 实际挂载后才启动正常历史读取，不伪造漫游标识。
        } finally { // 已转交的页面由窗口故障恢复或正常返回关闭。
            if (chat != next) releaseSafely(next::close); // 未转交的候选即使在二次校验抛错时也不遗留控制器和视图。
        }
    }

    private void showChat(Intent route) { // 处理主路由已经接到的普通聊天请求。
        closeChat(); // 新请求不能继续使用上一会话。
        chat = TimStandaloneChat.prepare(this, route, this::returnHome); // 所有参数与账号仍经过既有严格校验。
        mount(chat.view()); // 错误路由也只展示模块自己的错误页。
        chat.start(); // 不等待 TIM 控件创建或刷新。
    }

    private void showAppearance(Bundle state) { // 自有主页内直接进入模块配置，不启动原版设置。
        closeChat(); // 不在设置背后保留可见消息内容。
        ClientAppearanceView settings = new ClientAppearanceView(this, this::returnHome, () -> guardedNavigation(this::applyBars), colors -> guardedNavigation(() -> applyColors(colors))); // 保存和预览回调也隔离非致命窗口异常，未保存确认仍由设置页负责。
        settings.restoreDraftState(state); // 挂载前准备合法外观草稿。
        mount(settings); // 设置和列表共享同一独立窗口根。
    }

    private void returnHome() { // 页内工具栏与系统返回使用一致目的地和异常边界。
        guardedNavigation(() -> { // 确认离开设置或退出聊天后才执行真实导航。
            if (home) showHome(); // 主页内打开的聊天和设置回到自有列表。
            else finish(); // 独立聊天或外观窗口只退出本次窗口。
        }); // 主页重建失败留在受控故障态，不递归重试。
    }

    private void closeChat() { // 关闭页面要先断开窗口引用，避免释放回调重入旧页。
        StandaloneChatPage previous = chat; // 固定这次需要释放的页面。
        chat = null; // 后续回调不能再使用它作为当前聊天。
        if (previous != null) previous.close(); // 释放失败由导航或销毁边界独立隔离，不阻止其他资源撤销。
    }

    private void closeConversations() { // 先撤回显示与点击许可，再异步注销原监听。
        TimConversationSource previous = conversationSource; // 保留原实例用于关闭，不重新寻找服务。
        conversationSource = null; // 在途主队列回执立即失效。
        routes.clear(); // 旧条目无法在关闭或换源后导航。
        if (previous != null) previous.close(); // close 不等于注销成功，源中单独保留真实释放状态。
    }

    @SuppressWarnings("deprecation") // 用原始对象类型核对布尔入口，不做字符串或数字转换。
    private static boolean chatNavigation(Intent intent) { // Splash 的普通启动和打开聊天必须在自有窗口内分流。
        if (intent == null) return false; // 缺少聊天描述时按普通主页处理。
        try { // 解包异常宁进入受控聊天错误页，不把未知参数伪装成正常列表。
            Bundle extras = intent.getExtras(); // 只检查已经证实的有限导航键。
            if (extras == null) return false; // 普通无参数主页启动不构造聊天。
            return Boolean.TRUE.equals(extras.get("open_chatfragment")) || (Boolean.TRUE.equals(extras.get("isFromMainTab")) && Boolean.TRUE.equals(extras.get("isBack2Root"))) || extras.containsKey("key_chat_type") || extras.containsKey("key_peerId") || extras.containsKey("uin"); // 已带聊天目标但标记损坏的请求也交严格聊天校验拒绝。
        } catch (RuntimeException | LinkageError error) { // 未知载荷不能触发原版页面恢复。
            return true; // 后续会话转换给出模块自己的固定错误态。
        }
    }

    private boolean isSystemDark() { // 默认昼夜信号来自 Android，不问 TIM 配色。
        return (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; // 与自绘聊天和设置统一读取全局夜间位。
    }

    @SuppressWarnings("deprecation") // 旧版 Android 仍用 Window 标志控制软键盘和状态栏。
    private void configureWindow() { // 仅配置新 Activity，不拦截系统窗口或其他应用。
        Window window = getWindow(); // 测量与主题操作限定在本窗口。
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN); // 输入法默认关闭，编辑时缩小内容区域。
        if (Build.VERSION.SDK_INT >= 30) Api30.edges(window, root); // 新系统由自有根适配全屏和输入法。
        if (Build.VERSION.SDK_INT >= 33) unregisterBack = Api33.back(this, this::handleBack); // 打开手势回调的系统同样经过设置页的未保存校验。
    }

    @SuppressWarnings("deprecation") // 旧系统需要直接指定系统栏颜色和可读性标志。
    private void applyBars() { // 系统配置或完整保存通知按当前页面主题同步，不重造会话或设置。
        ClientTheme colors = root != null && root.getChildAt(0) instanceof ClientAppearanceView settings ? settings.currentTheme() : ClientTheme.resolve(Appearance.current(), isSystemDark()); // 外观页延续当前草稿，其他用途采用已发布配置。
        applyColors(colors); // 复用与页面预览相同的窗口着色路径。
    }

    @SuppressWarnings("deprecation") // Android 8 至 10 仍由系统栏直接绘制指定颜色。
    private void applyColors(ClientTheme colors) { // 明确色板不代表配置已保存，只同步本窗口的可见外观。
        if (root == null || isDestroyed()) return; // 旧窗口销毁后到达的只读或保存回执不能再触碰窗口根。
        Window window = getWindow(); // 不访问原 TIM 页面。
        window.setBackgroundDrawable(new ColorDrawable(colors.page)); // 首次布局或弹层切换期间都只有不透明的模块底色。
        root.setBackgroundColor(colors.page); // 系统栏内边距使用同一个不透明底色。
        if (Build.VERSION.SDK_INT >= 30) { // 只在新版系统使用控制器设置图标。
            Api30.icons(window, colors.dark); // 深色背景用亮图标，反之亦然。
        } else { // Android 8–10 仍由系统栏本身绘制背景。
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS); // 让本窗口的系统栏配色按下列显式值应用。
            window.setStatusBarColor(colors.page); // 让状态栏延续窗口底色。
            window.setNavigationBarColor(colors.page); // 避免导航区露出宿主背景。
            window.getDecorView().setSystemUiVisibility(colors.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); // 仅设系统图标明暗，不改变返回栈。
        }
    }

    private void installFailure(ClientTheme colors) { // 模块失败页不显示私人信息，也不回落到原版。
        root.removeAllViews(); // 移除可能只完成部分构建的模块控件。
        LinearLayout failure = new LinearLayout(this); // 从零建立明确的故障页。
        failure.setOrientation(LinearLayout.VERTICAL); // 错误说明和返回动作纵向排列。
        int pad = Math.round(20 * getResources().getDisplayMetrics().density); // 给放大字体及小窗口留出阅读边距。
        failure.setPadding(pad, pad, pad, pad); // 不依赖来源不明的背景和内边距。
        TextView description = new TextView(this); // 展示固定故障文案，不用原版错误页。
        description.setText("TOT 暂时无法打开这个页面。请返回后重试。"); // 明确未完成，不把失败伪装为空数据。
        description.setTextColor(colors.text); // 使用当前自有配色，深浅主题下均可读。
        failure.addView(description); // 错误原因与退出按钮保持独立。
        android.widget.Button back = new android.widget.Button(this); // 提供可访问的原生 Android 按钮语义。
        back.setText(home ? "返回会话列表" : "返回"); // 主窗口明确返回自有列表，只有独立窗口退出，不跳转宿主聊天。
        back.setOnClickListener(view -> returnHome()); // 主窗口故障可回自有主页，独立窗口则由用户退出。
        failure.addView(back); // 系统返回之外仍有明确的可点击路径。
        root.addView(failure, new FrameLayout.LayoutParams(-1, -1)); // 故障页依然占满模块窗口。
        if (root.getParent() == null) setContentView(root); // 首次装配时若未挂载，直接安装这棵错误树。
    }

    @Override // 复用中的主页也只在模块内容间分流。
    protected void onNewIntent(Intent intent) { // 不采用宿主 Activity 的页面恢复或原生导航。
        super.onNewIntent(intent); // 保留 Android 通知契约。
        if (appearance || (root != null && root.getChildAt(0) instanceof ClientAppearanceView)) { // 新请求不能静默丢弃外观编辑草稿。
            TotEntry.log("新导航暂未替换当前外观编辑页，请先完成保存或返回。"); // 明确拒绝，不宣称新导航已执行。
            return; // 保持当前自有表单及未保存状态。
        }
        if (root == null || isDestroyed()) return; // 已销毁窗口不能再装配页面。
        guardedNavigation(() -> { // 只有通过草稿拒绝和窗口存活检查的请求才接受为新入口。
            Intent accepted = navigationIntent(intent); // 只复制导航白名单，保持严格会话校验所需的原始参数及拒绝标记。
            setIntent(accepted); // 在真正接受的保护分支更新重建入口，销毁、finishing 或设置拒绝均不会执行。
            if (home && !chatNavigation(accepted)) showHome(); // 普通主页请求随后统一为不含旧聊天目标的自有主页入口。
            else showChat(accepted); // 新会话仍交既有 TimChatSession 校验，不因更新入口而放宽许可。
        }); // 构造、挂载或接线失败不能越过 Activity 回调崩出应用。
    }

    @Override // 主题和系统设置变化不改变页面身份。
    public void onConfigurationChanged(Configuration configuration) { // 若平台不重建本窗口，则同步自有颜色。
        super.onConfigurationChanged(configuration); // 保留 Android 的显示配置更新。
        if (root != null) applyBars(); // 刷新系统栏而不重取历史或重置设置草稿。
    }

    @Override // 只把模块外观草稿交给 Android，不保存聊天记录或宿主页面状态。
    protected void onSaveInstanceState(Bundle state) { // 旋转、系统回收与多窗口重建共用同一受限记录。
        super.onSaveInstanceState(state); // 根已禁止父级自动保存，仍履行 Activity 的生命周期契约。
        if (root != null && root.getChildAt(0) instanceof ClientAppearanceView settings) { // 主页内和独立窗口的设置页采用同一受限恢复合同。
            state.putBoolean("tot.appearance.open", true); // 只保存模块页类型，不保存聊天或账号。
            state.putBundle("tot.appearance.draft", settings.saveDraftState()); // 仅保存有限外观整数草稿。
        }
    }

    @Override // 恢复时不采用上一实例保存的页面层级，不涉及 Android 截取的任务画面。
    protected void onRestoreInstanceState(Bundle ignoredState) { // 进程重建由入口重新确认会话。
        super.onRestoreInstanceState(new Bundle()); // 保留 Android 回调契约，不恢复旧聊天内容或宿主视图。
    }

    @Override // Android 8–12 和未启用预测返回的系统从传统 Activity 回调进入。
    @SuppressWarnings("deprecation") // 新系统同时注册独立的 OnBackInvokedCallback。
    public void onBackPressed() { // 保留工具栏同一套未保存确认，不直接结束独立设置。
        handleBack(); // 所有系统返回交给同一个导航分支。
    }

    private void handleBack() { // 新旧系统返回都先进入同一非致命异常边界。
        guardedNavigation(this::navigateBack); // 不绕过设置页的未保存确认，也不直接调用宿主返回。
    }

    private void navigateBack() { // 只依据当前自有页面决定返回目的地。
        if (failurePage) { // 受控错误树或其挂载失败均不能被当成正常主页退出。
            returnHome(); // 主窗口故障回自有列表，独立窗口保留退出语义。
        } else if (root.getChildAt(0) instanceof ClientAppearanceView settings) { // 正常设置页始终先执行真实草稿确认。
            settings.requestBack(); // 未保存先确认，已提交而未收回执时不伪装成可取消。
        } else if (chat != null) { // 当前聊天由页面先关闭请求和画面回写。
            chat.back(); // 关闭聊天后执行 returnHome：主页聊天回自有列表，独立聊天才结束窗口。
        } else { // 已处于正常自有主页时才允许系统返回退出本窗口。
            finish(); // 不自行创建或恢复其他 TIM 页面。
        }
    }

    @Override // Android 与模块返回最终走同一释放路径。
    protected void onDestroy() { // 各项清理独立隔离，单项异常不能遗留其余窗口资源。
        Runnable previousBack = unregisterBack; // 先固定本次需要注销的系统返回回调。
        unregisterBack = null; // 注销前撤销窗口引用，避免释放回调重入。
        if (previousBack != null) releaseSafely(previousBack); // 系统注销失败不能阻断聊天与列表清理。
        releaseSafely(this::closeChat); // 先撤销聊天身份，尽力清除历史和迟到回执。
        releaseSafely(this::closeConversations); // 与聊天清理独立撤销列表回填身份和映射。
        releaseSafely(() -> main.removeCallbacksAndMessages(null)); // 只清除此窗口 Handler 中的排队状态。
        conversations = null; // 释放可能包含真实摘要的自有列表引用。
        if (root != null) releaseSafely(() -> root.removeAllViews()); // 引用释放前尽力撤下旧聊天和设置控件。
        root = null; // 销毁的 Activity 不继续持有模块内容树。
        super.onDestroy(); // 即使前述单项清理异常仍履行 Android 销毁契约。
    }

    @android.annotation.TargetApi(33) // 此类只在 Android 13 或更高版本进入。
    private static final class Api33 { // 将现代返回 API 留在有系统版本门槛的类里。
        private Api33() {} // 只提供此窗口的注册与清理操作。

        static Runnable back(Activity activity, Runnable action) { // 取得当前窗口的 Android 返回分发器。
            android.window.OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher(); // 不替换系统或宿主应用级分发器。
            android.window.OnBackInvokedCallback callback = action::run; // 将这次返回交给自有页面。
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback); // 用普通优先级保留系统输入法的返回处理。
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback); // 在销毁时解绑同一个回调对象。
        }
    }

    @android.annotation.TargetApi(30) // 仅在 Android 11 或更高版本设置边距和系统栏。
    @SuppressWarnings("deprecation") // 新版系统继续由自有根绘制底色，旧版仍需显式设置透明栏。
    private static final class Api30 {
        private Api30() {} // 不提供实例或额外持久状态。

        static void edges(Window window, FrameLayout root) { // Android 11+ 由模块根统一处理边距。
            window.setDecorFitsSystemWindows(false); // 使根背景延伸到系统栏，同时内容仍避开它们。
            window.setStatusBarColor(android.graphics.Color.TRANSPARENT); // 在受支持的系统上让状态栏显示自有根底色。
            window.setNavigationBarColor(android.graphics.Color.TRANSPARENT); // 不保留来自系统默认主题的深浅条带。
            root.setOnApplyWindowInsetsListener((view, insets) -> { // 每次屏幕方向、系统栏或输入法改变时读取真实边距。
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); // 计算状态栏、手势区和刘海的外边界。
                Insets ime = insets.getInsets(WindowInsets.Type.ime()); // 计算当前输入法实际占用的高度。
                view.setPadding(edges.left, edges.top, edges.right, Math.max(edges.bottom, ime.bottom)); // 底部只保留两者较大的边界，不重复增加键盘高度。
                return WindowInsets.CONSUMED; // 子控件已经全在安全区，禁止二次套用系统边距。
            });
        }

        static void icons(Window window, boolean dark) { // 设置系统栏的图标外观，不控制系统栏显示状态。
            WindowInsetsController controller = window.getInsetsController(); // 控制器可能要等窗口附着才可用。
            if (controller == null) return; // 不在初始化异常时访问不存在的控制器。
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; // 仅修改影响图标明暗的两个位。
            controller.setSystemBarsAppearance(dark ? 0 : mask, mask); // 明色底配深图标，深色底保持亮图标。
        }
    }
}
