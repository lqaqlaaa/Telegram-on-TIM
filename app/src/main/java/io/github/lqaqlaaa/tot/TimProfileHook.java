package io.github.lqaqlaaa.tot; // 与入口、外观快照及资料页作用域规则共用包内契约。

import android.app.Activity; // 仅接受当前原生资料活动，不创建或替换活动。
import android.content.Context; // 从原控件定位所属窗口，不查询账号或资料。
import android.content.ContextWrapper; // 有界解包控件上下文，排除其他窗口。
import android.content.res.ColorStateList; // 保留按钮禁用态的视觉区分。
import android.graphics.Outline; // 为原头像图像建立圆形裁剪轮廓。
import android.graphics.Typeface; // 给原姓名与资料文字建立清晰层次。
import android.graphics.drawable.ColorDrawable; // 用平面纯色替代原控件装饰背景。
import android.graphics.drawable.RippleDrawable; // 在原点击目标内保留标准按压反馈。
import android.util.TypedValue; // 以系统字体缩放支持的 sp 设置文字大小。
import android.view.View; // 操作原控件的视觉属性，不触碰业务状态。
import android.view.ViewGroup; // 只检查已定位容器的直接子项。
import android.view.ViewOutlineProvider; // 不替换头像图片、加载器或点击对象。
import android.widget.ImageView; // 仅给已核实导航图标着色。
import android.widget.LinearLayout; // 匹配原底部按钮容器的精确类型。
import android.widget.RelativeLayout; // 复用原头部头像的布局参数及相对规则。
import android.widget.TextView; // 原文本继续由 TIM 绑定，不读取或改写内容。
import java.lang.reflect.Method; // 安装前核对所有精确方法签名。
import java.util.ArrayList; // 安装中途失败时撤销本次已注册的钩子。
import java.util.HashSet; // 对固定阶段诊断去重，不保存页面内容。
import java.util.Set; // 日志集合只包含模块自定义的固定字符串。
import de.robv.android.xposed.XC_MethodHook; // 所有修改均在原方法成功返回之后执行。
import de.robv.android.xposed.XposedBridge; // 精确挂接已解析的方法，不替换返回值。
import de.robv.android.xposed.XposedHelpers; // 只读取已核实名称的原生视图字段。

final class TimProfileHook { // 独立实现原生资料页换肤，不复用未接线的自绘资料组件。
    private static final String HEADER = "com.tencent.mobileqq.profilecard.base.view.TimProfileHeaderView"; // 4050 原生头像姓名承载视图。
    private static final String TITLE = "com.tencent.mobileqq.profilecard.container.titlecontainer.BaseTimProfileTitleContainer"; // 4050 原生返回与操作栏组件。
    private static final String BOTTOM = "com.tencent.mobileqq.profilecard.container.bottomcontainer.BaseProfileBottomContainer"; // 4050 原生底部业务按钮组件。
    private static final String CELL = "com.tencent.mobileqq.profilecard.ProfileCellView"; // 只装饰已核实的原资料行。
    private static final String BUTTON = "com.tencent.biz.qui.quibutton.QUIButton"; // 已核实继承 Button，保留其业务对象。
    private static final int HOST_HEADER_CONTAINER_ID = 0x7f091e71; // TIM 4050 的 initProfileCardLayout 与 r/i/azv.xml 核实的头部资源 ID。
    private static final int HOST_CONTENT_CONTAINER_ID = 0x7f091e79; // TIM 4050 的 initProfileCardLayout 与 r/i/azv.xml 核实的资料内容容器资源 ID。
    private static final int HOST_TITLE_CONTAINER_ID = 0x7f093146; // TIM 4050 的 initProfileCardLayout 与 r/i/b0y.xml 核实的标题容器资源 ID。
    private static final int HOST_BOTTOM_CONTAINER_ID = 0x7f09311f; // TIM 4050 的 initProfileCardLayout 与 r/i/b0y.xml 核实的底部容器资源 ID。
    private static final int HOST_PROFILE_LIST_ID = 0x7f090d68; // TIM 4050 的 initProfileCardLayout 与 r/i/b0y.xml 核实的原资料列表资源 ID。
    private static final int HOST_AVATAR_ID = 0x7f091e6b; // TIM 4050 的 TimProfileHeaderView.initHeadUI 与 r/i/e41.xml 核实的 AvatarLayout 资源 ID。
    private static final int HOST_PROFILE_NAME_ID = 0x7f092b50; // TIM 4050 的 TimProfileHeaderView.initHeadUI 与 r/i/e41.xml 核实的姓名资源 ID。
    private static final int HOST_PROFILE_SIGNATURE_ID = 0x7f09445c; // TIM 4050 的 TimProfileHeaderView.initHeadUI 与 r/i/e41.xml 核实的签名资源 ID。
    private static final int HOST_AVATAR_IMAGE_ID = 0x7f090658; // TIM 4050 的 TimProfileHeaderView.initHeadUI 与 r/i/e41.xml 核实的 QQProAvatarView 资源 ID。
    private static final int HOST_TITLE_TEXT_ID = 0x77050040; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包中心标题 ID。
    private static final int HOST_TITLE_BACKGROUND_ID = 0x77050072; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包 mTitleBg ID。
    private static final int HOST_TITLE_BAR_ID = 0x77050052; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包 mProfileCardTitleBar ID。
    private static final int HOST_TITLE_ACTION_TEXT_ID = 0x7705003f; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包右侧文字 ID。
    private static final int HOST_TITLE_BACK_ICON_ID = 0x77050039; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包返回图标 ID。
    private static final int HOST_TITLE_MORE_ICON_ID = 0x7705003b; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包更多图标 ID。
    private static final int HOST_TITLE_SETTINGS_ICON_ID = 0x7705003d; // TIM 4050 的 BaseTimProfileTitleContainer.initViews 核实的宿主动态资源包设置图标 ID。
    private static final int HOST_ROW_NAME_ID = 0x7f093132; // TIM 4050 的 ProfileCellView 构造与 r/i/d3m.xml 核实的资料行标签资源 ID。
    private static final int HOST_ROW_CONTENT_ID = 0x7f093126; // TIM 4050 的 ProfileCellView 构造与 r/i/d3m.xml 核实的资料行内容资源 ID。
    private static final int HOST_ROW_BODY_ID = 0x7f090e44; // TIM 4050 的 ProfileCellView 所加载 r/i/d3m.xml 核实的 ConstraintLayout 根资源 ID。
    private static final int HOST_ROW_SEPARATOR_ID = 0x7f092196; // TIM 4050 的 ProfileCellView 构造与 r/i/d3m.xml 核实的原分隔线资源 ID。
    private static final int HOST_BOTTOM_BUTTONS_ID = 0x7f090943; // TIM 4050 的 BaseProfileBottomContainer.initViews 核实的 mBtnsContainer 资源 ID。
    private static final int HOST_BOTTOM_ACTION_ASSIGNED_ID = 0x77050019; // TIM 4050 的 BaseProfileBottomContainer.getQUIButton 通过 setId 赋给原按钮的固定 ID，非凭布局资源名称推断。
    private static final Set<String> reported = new HashSet<>(); // 不把异常详情、昵称或账号写入日志。
    private static boolean installed; // 仅在本组钩子全部注册后置位。
    private static final ViewOutlineProvider ROUND = new ViewOutlineProvider() { // 共享无页面引用的头像轮廓提供器。
        @Override // 每次尺寸改变后按原图像当前尺寸重新计算。
        public void getOutline(View view, Outline outline) { // 不访问头像数据或 Drawable。
            int edge = Math.min(view.getWidth(), view.getHeight()); // 非正方形图像也只裁剪中心圆。
            int left = (view.getWidth() - edge) / 2; // 横向居中而不是拉伸原图。
            int top = (view.getHeight() - edge) / 2; // 纵向居中且不修改原图像对象。
            outline.setOval(left, top, left + edge, top + edge); // 系统只裁剪显示，不接管加载与点击。
        }
    };

    private TimProfileHook() {} // 不允许创建持有活动的模块实例。

    static synchronized void install(ClassLoader loader) { // 由 TotEntry 在版本与启动开关校验后调用。
        if (installed) return; // 防止同一进程重复注册后置回调。
        ArrayList<XC_MethodHook.Unhook> added = new ArrayList<>(); // 仅追踪本次安装，失败时不影响其他模块。
        try { // 缺失任何必需接口时保留正常 TIM。
            Class<?> page = loader.loadClass(ProfileCardScope.ACTIVITY); // 活动名称直接使用生产作用域合同。
            Class<?> adapter = loader.loadClass(ProfileCardScope.ADAPTER); // 只定位原资料 Adapter，不创建替代实例。
            Class<?> header = loader.loadClass(HEADER); // 原姓名与头像更新后需要恢复视觉层次。
            Class<?> title = loader.loadClass(TITLE); // 原标题组件可能晚于资料根布局创建。
            Class<?> bottom = loader.loadClass(BOTTOM); // 原底部按钮可能按资料类型重新生成。
            Class<?> info = loader.loadClass("com.tencent.mobileqq.profilecard.data.ProfileCardInfo"); // 仅解析 UI 更新方法签名，绝不读取其对象。
            Method[] pages = {page.getDeclaredMethod("initProfileCardLayout"), page.getDeclaredMethod("initProfileFramework"), page.getDeclaredMethod("updateTheme"), page.getDeclaredMethod("doOnResume")}; // 核实创建、组件完成、主题重置和恢复时点。
            Method row = adapter.getDeclaredMethod("getView", int.class, View.class, ViewGroup.class); // 在 getContentView 已绑定监听后装饰返回的同一行。
            Method[] components = {header.getDeclaredMethod("initHeadUI"), header.getDeclaredMethod("onUpdate", info, boolean.class), title.getDeclaredMethod("initViews"), bottom.getDeclaredMethod("initViews"), bottom.getDeclaredMethod("initBottomBtns", LinearLayout.class)}; // 只挂已核实签名的正常 UI 方法。
            XC_MethodHook afterPage = new XC_MethodHook() { // 原活动方法成功后立即处理，不轮询或要求刷新。
                @Override // 保留原异常及原返回值。
                protected void afterHookedMethod(MethodHookParam param) { // 原 Activity 仍处理导航和全部业务。
                    if (!param.hasThrowable() && param.thisObject instanceof Activity) apply((Activity) param.thisObject); // 仅使用原接收者作为页面身份。
                }
            };
            XC_MethodHook afterComponent = new XC_MethodHook() { // 组件晚加载或重建时仍走同一作用域检查。
                @Override // 忽略 UI 方法参数中的所有资料对象。
                protected void afterHookedMethod(MethodHookParam param) { // 不读取资料、标签、意图或数据库。
                    if (param.hasThrowable()) return; // 不覆盖原组件异常。
                    try { // 字段不兼容只能使本次美化跳过。
                        Activity host = param.thisObject instanceof View ? owner(((View) param.thisObject).getContext()) : (Activity) XposedHelpers.getObjectField(param.thisObject, "mActivity"); // mActivity 已在原组件 UI 方法中核实。
                        apply(host); // 每次重核精确活动与已退出状态。
                    } catch (RuntimeException | LinkageError failure) { // 不让换肤错误传播给原业务。
                        report("资料卡组件外观未接入，保留 TIM 原有功能。"); // 只输出固定诊断。
                    }
                }
            };
            XC_MethodHook afterRow = new XC_MethodHook() { // Adapter 的对象、返回值与监听均保持原样。
                @Override // 只接受 getView 已完成的真实控件。
                protected void afterHookedMethod(MethodHookParam param) { // 不读取数据列表或 position 对应资料。
                    if (param.hasThrowable() || !(param.getResult() instanceof View) || !(param.args[2] instanceof ViewGroup)) return; // 不为异常或未知返回类型造行。
                    try { // 布局不兼容不影响原行返回。
                        ViewGroup parent = (ViewGroup) param.args[2]; // 原调用方提供真实列表，不从全局窗口猜测。
                        Activity host = owner(parent.getContext()); // 只解析控件所属 Activity。
                        if (host == null || !ProfileCardScope.row(host.getClass().getName(), param.thisObject.getClass().getName(), enabled(), host.isFinishing(), host.isDestroyed())) return; // 生产回调实际调用规则代理提供的行判定。
                        if (XposedHelpers.getObjectField(host, "mProfileListView") != parent) return; // 同活动其他列表也不得套用资料行样式。
                        styleRow((View) param.getResult(), theme(host)); // 修改同一个返回对象的视觉，不调用 setResult。
                    } catch (RuntimeException | LinkageError failure) { // 保留原 Adapter 绑定及错误处理。
                        report("资料卡原生资料行外观未接入，保留 TIM 原行。"); // 不输出行文本或对象内容。
                    }
                }
            };
            for (Method method : pages) added.add(XposedBridge.hookMethod(method, afterPage)); // 全部签名解析成功后才开始注册。
            for (Method method : components) added.add(XposedBridge.hookMethod(method, afterComponent)); // 监听真实组件创建与重绑定，不扫描其他页面。
            added.add(XposedBridge.hookMethod(row, afterRow)); // 保留原 Adapter，覆盖普通行重用后的视觉恢复。
            installed = true; // 只有整组注册成功才防止重复安装。
            report("原生资料卡外观钩子已注册，等待真实页面；尚未代表真机效果验证。"); // 注册与实际应用分别报告。
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { // 不适配的版本或接口变化不应毁坏客户端。
            for (XC_MethodHook.Unhook hook : added) { // 只撤销本次部分安装，不撤别人的钩子。
                try { hook.unhook(); } catch (RuntimeException | LinkageError ignored) { report("资料卡部分钩子撤回未确认，原业务方法未被替换。"); } // 撤回失败也不抛给宿主启动流程。
            }
            report("资料卡外观接入失败，保留正常 TIM 页面与业务。"); // 固定失败日志，不执行 finish 或失败关闭。
        }
    }

    private static boolean enabled() { // 页面与资料行使用同一个真实开关来源。
        return Appearance.startedEnabled() && Appearance.current().enabled; // 既不能绕过冷启动闸门，也不能忽略当前关闭状态。
    }

    private static ClientTheme theme(Activity host) { // 所有普通表面复用现有四色模型。
        return ClientTheme.resolve(Appearance.current(), HostPalette.night(host)); // 跟随当前 TIM 明暗信号；QQTheme 查询失败才由 HostPalette 回退系统 Resources。
    }

    private static Activity owner(Context context) { // 不保存全局前台活动或跨页引用。
        for (int depth = 0; context != null && depth < 12; depth++) { // 包装链损坏时有界退出。
            if (context instanceof Activity) return (Activity) context; // 只使用原控件自身的窗口。
            if (!(context instanceof ContextWrapper)) return null; // Application 或未知上下文不能推断为资料页。
            Context next = ((ContextWrapper) context).getBaseContext(); // 仅读取公开上下文包装关系。
            if (next == context) return null; // 防止自引用造成循环。
            context = next; // 继续核对下一层而非扫描系统活动。
        }
        return null; // 找不到所属页面时保持原样。
    }

    private static void apply(Activity host) { // 每个入口均重新执行生产页面作用域检查。
        if (host == null || !ProfileCardScope.page(host.getClass().getName(), enabled(), host.isFinishing(), host.isDestroyed())) return; // 不处理非目标、关闭或退出中的活动。
        try { // 不让外观异常改变原页面导航、禁用态或可见性。
            View content = field(host, "mContentView"); // 已核实字段声明为 android.view.View。
            View panel = field(host, "mContentContainerView"); // 已核实运行布局为 ProfileContentView。
            View header = field(host, "mHeaderContainerView"); // 已核实 azv.xml 的 FrameLayout。
            View title = field(host, "mTitleContainerView"); // 已核实 b0y.xml 的 FrameLayout。
            View bottom = field(host, "mBottomContainerView"); // 已核实 b0y.xml 的 FrameLayout。
            View list = field(host, "mProfileListView"); // 已核实字段实际类型为 PullToZoomHeaderListView。
            if (!(content instanceof LinearLayout) || !(header instanceof android.widget.FrameLayout) || !(title instanceof android.widget.FrameLayout) || !(bottom instanceof android.widget.FrameLayout) || !(list instanceof ViewGroup)) return; // 原布局创建尚未结束时不猜类型。
            if (header.getId() != HOST_HEADER_CONTAINER_ID || panel == null || panel.getId() != HOST_CONTENT_CONTAINER_ID || title.getId() != HOST_TITLE_CONTAINER_ID || bottom.getId() != HOST_BOTTOM_CONTAINER_ID || list.getId() != HOST_PROFILE_LIST_ID) { // 字段与精确资源编号必须同时匹配。
                report("资料卡原布局锚点不匹配，保留 TIM 原有功能。"); // 不扩大到泛遍历或其他资料页面。
                return; // 不修改未知布局。
            }
            View avatarAnchor = header.findViewById(HOST_AVATAR_ID); // 写入任何视觉属性前先确认原头像组件已完成加载。
            View nameAnchor = header.findViewById(HOST_PROFILE_NAME_ID); // 只核实原姓名控件类型，不读取姓名内容。
            View signAnchor = header.findViewById(HOST_PROFILE_SIGNATURE_ID); // 原签名即使被宿主隐藏也必须仍是原文本控件。
            View titleAnchor = title.findViewById(HOST_TITLE_TEXT_ID); // 原标题组件未加载时不能报告完整样式已应用。
            if (avatarAnchor == null || !"com.tencent.mobileqq.vas.avatar.AvatarLayout".equals(avatarAnchor.getClass().getName()) || !(avatarAnchor.getParent() instanceof RelativeLayout) || !(avatarAnchor.getLayoutParams() instanceof RelativeLayout.LayoutParams) || !(nameAnchor instanceof TextView) || !(signAnchor instanceof TextView) || !(titleAnchor instanceof TextView)) { // 原创建与原更新事件负责下一次检查，不排队轮询。
                report("资料卡原头部或导航组件尚未就绪，保留原界面并等待原生组件事件。"); // 明确区分等待组件与已经完成视觉赋值。
                return; // 组件未齐时不留下部分蓝头或提前输出成功日志。
            }
            ClientTheme colors = theme(host); // 一个回调内固定同一配色快照。
            int blue = colors.dark ? colors.header : 0xFF517DA2; // 经典 Telegram 蓝色头部；深蓝档使用已有模型头色。
            content.setBackgroundColor(colors.surface); // 原资料内容底板铺平，不添加覆盖层。
            panel.setBackgroundColor(colors.surface); // 原业务组件继续留在原容器内。
            list.setBackgroundColor(colors.page); // 列表间隔使用现有主题灰底。
            list.setPadding(0, list.getPaddingTop(), 0, list.getPaddingBottom()); // 去掉原列表左右卡片留白，保留原顶部及底部业务预留。
            header.setBackgroundColor(blue); // 原头像姓名区域形成连续蓝色头部。
            title.setBackgroundColor(blue); // 原导航与资料头保持同色，不接管返回。
            bottom.setBackgroundColor(colors.surface); // 原底部业务容器使用平面表面色。
            styleHeader(header, blue); // 只定位已核实的原头像、姓名及签名。
            styleTitle(title, blue); // 只处理已核实编号的导航文字与图标。
            styleBottom(bottom, colors); // 不改变按钮出现条件或禁用状态。
            ViewGroup rows = (ViewGroup) list; // 只检查原资料列表已挂接的直接子项。
            for (int index = 0; index < rows.getChildCount(); index++) styleRow(rows.getChildAt(index), colors); // 已显示行在主题变化后也恢复样式，不递归扫描窗口。
            report("资料卡原控件外观已应用；导航、监听、资料绑定与禁止状态仍由 TIM 处理。"); // 只声明执行过视觉赋值，不声明真机验收完成。
        } catch (RuntimeException | LinkageError failure) { // 视觉处理失败也不修改原控制流或返回对象。
            report("资料卡外观应用未完成，保留 TIM 原有页面与业务。"); // 不打印可能包含资料内容的异常详情。
        }
    }

    private static View field(Activity host, String name) { // 只服务固定的六个视图字段。
        Object value = XposedHelpers.getObjectField(host, name); // 不访问 mProfileCardInfo、Card 或任何数据库。
        return value instanceof View ? (View) value : null; // 类型未知时交给调用方停止美化。
    }

    private static void styleHeader(View header, int blue) { // 不移动、重建或替换任何资料控件。
        View avatar = header.findViewById(HOST_AVATAR_ID); // TimProfileHeaderView.initHeadUI 的原 AvatarLayout。
        View name = header.findViewById(HOST_PROFILE_NAME_ID); // 原 EllipsizeWithImageSpanTextView 姓名。
        View sign = header.findViewById(HOST_PROFILE_SIGNATURE_ID); // 原 EllipsizeWithImageSpanTextView 签名。
        if (avatar == null || !"com.tencent.mobileqq.vas.avatar.AvatarLayout".equals(avatar.getClass().getName()) || !(name instanceof TextView) || !(sign instanceof TextView)) return; // 原组件未加载时不创建假姓名或头像。
        if (!(avatar.getParent() instanceof RelativeLayout) || !(avatar.getLayoutParams() instanceof RelativeLayout.LayoutParams)) return; // 只适配核实过的 e41.xml 原布局。
        RelativeLayout hero = (RelativeLayout) avatar.getParent(); // 这是原业务头部，不是新增容器。
        hero.setBackgroundColor(blue); // 覆盖 e41.xml 自带的浅色块，形成完整蓝头。
        hero.setPadding(0, dp(hero, 24), dp(hero, 16), dp(hero, 24)); // 原 wrap_content 头部随系统字体及头像尺寸正常测量。
        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) avatar.getLayoutParams(); // 保留所有原相对定位规则和对象身份。
        params.width = dp(avatar, 72); // 放大原头像容器，不重新加载图片。
        params.height = dp(avatar, 72); // 正方形尺寸与 Telegram 经典头部层次对应。
        params.setMarginStart(dp(avatar, 24)); // 姓名列仍以原 avatar ID 为相对锚点。
        avatar.setLayoutParams(params); // 不更换头像、编辑图标或原点击监听。
        View image = avatar.findViewById(HOST_AVATAR_IMAGE_ID); // initHeadUI 明确绑定的 QQProAvatarView。
        if (image != null && "com.tencent.mobileqq.proavatar.QQProAvatarView".equals(image.getClass().getName())) { // 不裁剪整个 AvatarLayout，避免裁掉原编辑入口。
            image.setOutlineProvider(ROUND); // 只改变原头像图片的显示轮廓。
            image.setClipToOutline(true); // 原图像内容、加载器和触摸仍由宿主拥有。
        }
        text((TextView) name, 0xFFFFFFFF, 22, Typeface.DEFAULT_BOLD); // 保留原姓名文本、Span 和复制动作。
        text((TextView) sign, 0xFFD7E7F3, 14, Typeface.DEFAULT); // 保留原签名内容及宿主控制的隐藏状态。
    }

    private static void styleTitle(View title, int blue) { // 编号来自 BaseTimProfileTitleContainer.initViews。
        View background = title.findViewById(HOST_TITLE_BACKGROUND_ID); // 原 mTitleBg，不能替换整个标题组件。
        if (background != null) background.setBackgroundColor(blue); // 保留原状态栏安全区和滚动行为。
        View bar = title.findViewById(HOST_TITLE_BAR_ID); // 原 mProfileCardTitleBar。
        if (bar != null) bar.setBackgroundColor(blue); // 不改变原高度或点击属性。
        int[] labels = {HOST_TITLE_TEXT_ID, HOST_TITLE_ACTION_TEXT_ID}; // 原中心标题与右侧文字操作。
        for (int id : labels) { // 只处理固定两个文字目标。
            View view = title.findViewById(id); // 不读取标题或操作文案。
            if (view instanceof TextView) text((TextView) view, 0xFFFFFFFF, id == HOST_TITLE_TEXT_ID ? 20 : 16, Typeface.DEFAULT); // 白字保持蓝头可读性。
        }
        int[] icons = {HOST_TITLE_BACK_ICON_ID, HOST_TITLE_MORE_ICON_ID, HOST_TITLE_SETTINGS_ICON_ID}; // 原返回、更多与设置图像。
        for (int id : icons) { // 不增加图标或伪造任何点击动作。
            View view = title.findViewById(id); // 未出现的操作仍由 TIM 决定。
            if (view instanceof ImageView) ((ImageView) view).setImageTintList(states(0xFFFFFFFF)); // 保留原 Drawable 和禁用态区分。
        }
    }

    private static void styleRow(View row, ClientTheme colors) { // Adapter 后置绑定与现有直接行共用此实现。
        if (row == null || !CELL.equals(row.getClass().getName())) return; // 分隔、学校添加及未知行保持原样，不冒充完整适配。
        View name = row.findViewById(HOST_ROW_NAME_ID); // ProfileCellView 构造核实的 mTvProfileName。
        View value = row.findViewById(HOST_ROW_CONTENT_ID); // ProfileCellView 构造核实的 mTvProfileContent。
        if (!(name instanceof TextView) || !(value instanceof TextView)) return; // 不猜测其他布局的标签与内容。
        row.setBackground(ripple(colors.surface, colors.accent)); // 原行变为无圆角平面，监听和返回对象不变。
        View body = row.findViewById(HOST_ROW_BODY_ID); // d3m.xml 的原 ConstraintLayout 根。
        if (body != null) body.setBackgroundColor(colors.surface); // 去掉子布局可能恢复的卡片底色。
        text((TextView) name, colors.accent, 14, Typeface.DEFAULT); // 标签使用 Telegram 蓝色层次。
        text((TextView) value, colors.text, 16, Typeface.DEFAULT); // 真实原绑定值作为较大的主文字。
        View separator = row.findViewById(HOST_ROW_SEPARATOR_ID); // 原分隔线的可见性仍由 Adapter 分组规则控制。
        if (separator != null) separator.setBackgroundColor(colors.divider); // 只改颜色，不调用显示或隐藏接口。
    }

    private static void styleBottom(View bottom, ClientTheme colors) { // 只在精确资料底栏内处理原业务按钮。
        View view = bottom.findViewById(HOST_BOTTOM_BUTTONS_ID); // BaseProfileBottomContainer.initViews 的 mBtnsContainer。
        if (!(view instanceof LinearLayout)) return; // 底部组件尚未创建时不补造按钮。
        LinearLayout buttons = (LinearLayout) view; // 保留原按钮顺序、权重和所有状态。
        buttons.setBackgroundColor(colors.surface); // 平面操作栏不引入阴影或玻璃效果。
        for (int index = 0; index < buttons.getChildCount(); index++) { // 仅枚举这个已核实业务容器的直接项。
            View child = buttons.getChildAt(index); // 不查看文字、标签或业务参数。
            styleButton(child, colors); // 普通操作直接由原 QUIButton 承载。
            if ("com.tencent.mobileqq.tianshu.ui.RedTouch".equals(child.getClass().getName()) && child instanceof ViewGroup) { // 宿主会给自己的按钮增加原红点包装。
                ViewGroup wrapper = (ViewGroup) child; // 不剥离红点或移动按钮。
                for (int nested = 0; nested < wrapper.getChildCount(); nested++) styleButton(wrapper.getChildAt(nested), colors); // 只下探已核实包装的一层，不泛遍历资料树。
            }
        }
    }

    private static void styleButton(View view, ClientTheme colors) { // 类型及固定编号双重限制修改目标。
        if (!BUTTON.equals(view.getClass().getName()) || view.getId() != HOST_BOTTOM_ACTION_ASSIGNED_ID || !(view instanceof TextView)) return; // 不是原资料操作按钮就保持原样。
        view.setBackground(ripple(colors.surface, colors.accent)); // 原按钮只变为平面文字操作，保留按压反馈。
        view.setElevation(0); // 去除原控件阴影，不影响业务状态。
        view.setStateListAnimator(null); // 防止原按钮按压动画重新产生凸起阴影。
        text((TextView) view, colors.accent, 15, Typeface.DEFAULT_BOLD); // 原动作文本与点击处理完全留给 TIM。
    }

    private static void text(TextView view, int color, int size, Typeface face) { // 此方法不读写任何文字内容或交互状态。
        view.setTextColor(states(color)); // 视觉上保留原 enabled=false 的区分。
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size); // 跟随系统字体缩放，不强制像素字号。
        view.setTypeface(face); // 仅修改字体外观，不替换原文本或 Span。
    }

    private static ColorStateList states(int color) { // 状态表只消费系统原状态，不设置 enabled。
        return new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{(color & 0x00FFFFFF) | 0x61000000, color}); // 禁用时降透明度，不能伪装成可操作状态。
    }

    private static RippleDrawable ripple(int surface, int accent) { // 背景无资源复制、无自绘资料或覆盖视图。
        return new RippleDrawable(ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x22000000), new ColorDrawable(surface), new ColorDrawable(0xFFFFFFFF)); // 系统在原触摸目标中绘制轻量反馈。
    }

    private static int dp(View view, int value) { // 所有尺寸只由原控件公开显示密度计算。
        return Math.round(view.getResources().getDisplayMetrics().density * value); // 不访问窗口外的数据或环境。
    }

    private static synchronized void report(String message) { // 固定阶段日志可解释成功、跳过与失败。
        if (reported.add(message)) TotEntry.log(message); // 去重不含任何用户资料的诊断，避免刷新刷屏。
    }
}
