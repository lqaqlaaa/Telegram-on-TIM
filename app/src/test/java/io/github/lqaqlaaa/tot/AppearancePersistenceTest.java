package io.github.lqaqlaaa.tot; // 与生产存储同包，直接检查真实的启动、保存和重读入口。

import java.io.File; // 用文件绝对路径在独立进程间指定同一个正式配置。
import java.nio.charset.StandardCharsets; // 明确使用子进程的 UTF-8 编码，避开局部变量 java 对包名的遮蔽。
import java.nio.file.Files; // 读写测试目录内的实际字节，模拟截断、损坏与外部替换。
import java.util.Arrays; // 从真实保存结果截去尾字节，避免硬编码存储长度。
import java.util.HashMap; // 为每次旧配置故障注入分配独立的可变副本。
import java.util.LinkedHashSet; // 按发现顺序去重测试类、生产类和断言库的来源路径。
import java.util.Map; // 使用旧偏好本来的键和值类型，不加载 Android 类。
import java.util.concurrent.TimeUnit; // 限定独立进程运行及强制终止的等待时间。
import java.util.concurrent.atomic.AtomicInteger; // 记录旧偏好回调实际调用次数，识别不必要的回退。
import org.junit.After; // 每例结束后解除静态路径绑定，避免影响同一工作进程的其他测试。
import org.junit.Rule; // 让 JUnit 管理每例的临时文件生命周期。
import org.junit.Test; // 将持久化回归纳入现有的本地 JVM 测试任务。
import org.junit.rules.TemporaryFolder; // 将真实磁盘操作限定在每例独立的临时目录。
import static io.github.lqaqlaaa.tot.AppearanceStore.Status.*; // 对照生产枚举区分正式文件、旧配置和各类失败。
import static org.junit.Assert.*; // 父子进程均使用显式断言，不依赖虚拟机是否开启断言开关。

public final class AppearancePersistenceTest { // 让 JUnit 调度测试，另由独立 Java 进程执行冷启动步骤。
    @Rule public final TemporaryFolder temp = new TemporaryFolder(); // 测试退出时由规则清理配置和子进程输出。
    private static final Appearance BASE = new Appearance(false, 0, 0, 0, 12, 0, 144); // 独立列出缺失或整体损坏时应恢复的七项默认值。
    private static final Appearance ON = new Appearance(true, 2, 0xFF173B69, 0xFFFFDFAD, 0, 4, 240); // 启用时覆盖两侧颜色，并覆盖直角、隐藏时间和最大尺寸边界。
    private static final Appearance OFF = new Appearance(false, 3, 0xFF102034, 0xFFDDEEFF, 24, 2, 72); // 关闭时也替换另外六项，防止只保存开关或误读默认值。

    private File target() { // 每例只绑定其临时目录中的配置文件，避免以目录冒充文件。
        return new File(temp.getRoot(), "appearance test.bin").getAbsoluteFile(); // 文件名含空格，确保进程参数不会被二次拆分。
    }

    @After public void unbind() { // 不让测试目录删除后仍有静态配置指向它。
        Appearance.start(null, Map::of); // 用不可用路径和空旧配置恢复未绑定状态。
    }

    private static void same(Appearance expected, Appearance actual) { // 不依赖对象身份或生产类的相等实现。
        assertNotNull("外观快照", actual); // 禁止用空引用表示缺省或读取失败。
        assertEquals("总开关", expected.enabled, actual.enabled); // 检查开启意愿是否跨启动保留。
        assertEquals("主题", expected.theme, actual.theme); // 检查主题编号没有回到跟随模式。
        assertEquals("接收色", expected.incoming, actual.incoming); // 单独检查接收色，捕获两侧互换。
        assertEquals("发送色", expected.outgoing, actual.outgoing); // 单独检查发送色，捕获覆盖丢失。
        assertEquals("圆角", expected.radius, actual.radius); // 确认合法零值没有被默认圆角覆盖。
        assertEquals("时间格式", expected.clock, actual.clock); // 区分隐藏时间与其他格式。
        assertEquals("媒体长边", expected.size, actual.size); // 确认尾字段有效时保留，损坏时独立回退。
    }

    private static Appearance checked(AppearanceStore.Status expected, AppearanceStore.Result result) { // 统一核验成功和失败的结果契约。
        assertNotNull("存储结果", result); // 各入口都必须给出可诊断的结果。
        assertEquals("配置来源或失败原因", expected, result.status); // 不允许将损坏、缺失和不可读混为一类。
        assertEquals("正式文件完整回读", expected == FILE, result.verified()); // 部分恢复或旧偏好不能冒充落盘验证通过。
        assertNotNull("结果快照", result.value); // 即使写入失败也必须提供非空快照。
        return result.value; // 把本次操作的返回值交给字段断言，不以缓存代替。
    }

    private static void state(Appearance expected, boolean gate) { // 分别观察热更新快照和本次启动门控。
        assertEquals("启动门控", gate, Appearance.startedEnabled()); // 保存或磁盘探测不得改变本次启动的总开关。
        same(expected, Appearance.current()); // 逐项验证已发布的内存配置。
    }

    private static void boot(File file, AppearanceStore.Status status, Appearance expected, Map<String, ?> legacy, int reads) { // 通过生产入口启动并计数旧配置访问。
        AtomicInteger calls = new AtomicInteger(); // 每次重新绑定都从零统计，避免前一次访问掩盖本次错误。
        AppearanceStore.Result loaded = Appearance.start(file, () -> { // 推迟旧数据供应，检测文件存在时是否仍读取旧开关。
            calls.incrementAndGet(); // 即使生产端丢弃回调结果，也能发现意外访问。
            return legacy; // 只提供本例构造的旧键值，不接触宿主偏好。
        });
        assertEquals("旧配置访问次数", reads, calls.get()); // 仅缺失文件允许查询一次旧配置。
        same(expected, checked(status, loaded)); // 启动返回值必须与预期来源及七项设置一致。
        state(expected, expected.enabled); // 重新启动应同时重建门控和内存快照。
    }

    private static void noLegacy(File file, AppearanceStore.Status status, Appearance expected) { // 覆盖有正式文件、文件损坏及路径不可用的启动情形。
        boot(file, status, expected, Map.of(TotConfig.ENABLED, !expected.enabled), 0); // 故意留下相反的旧开关，尤其防止已关闭的配置复活。
    }

    private static void save(File file, Appearance value, boolean gate) { // 成功必须覆盖返回结果、实际文件、热更新和独立重读。
        same(value, checked(FILE, value.save())); // 同步保存必须返回已核验的完整配置。
        state(value, gate); // 在调用磁盘探测之前确认保存本身已更新内存。
        assertTrue("指定文件未落盘", file.isFile() && file.length() > 0); // 排除误写到别处或只更新内存。
        same(value, checked(FILE, Appearance.disk())); // 从同一路径重新读取七项，不重复使用保存结果。
        state(value, gate); // 磁盘探测后仍沿用保存前的启动门控。
    }

    private static byte[] seed(File file) throws Exception { // 用生产保存结果作为破坏性测试的唯一字节来源。
        boot(file, MISSING, BASE, Map.of(), 1); // 在空目录中从关闭状态开始。
        save(file, ON, false); // 写入非默认配置，但本次启动仍未开启。
        return Files.readAllBytes(file.toPath()); // 保留实际格式，避免测试自行实现编解码器。
    }

    private static String childClasspath() throws Exception { // Gradle 工作进程的系统类路径可能只含启动器。
        LinkedHashSet<String> paths = new LinkedHashSet<>(); // 保留来源顺序并合并重复的目录或依赖包。
        for (Class<?> type : new Class<?>[]{AppearancePersistenceTest.class, Appearance.class, AppearanceStore.class, TotConfig.class, org.junit.Assert.class, org.hamcrest.Matcher.class}) { // 只收集测试、纯 Java 生产代码和 JUnit4 断言依赖。
            paths.add(new File(type.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsolutePath()); // 从实际类来源解码空格及中文路径，兼容目录和归档。
        }
        return String.join(File.pathSeparator, paths); // 按宿主系统分隔符构造独立进程的类路径。
    }

    private void fork(String stage, File file) throws Exception { // 每个阶段都启动一个全新的 JVM，不共享上次的静态字段。
        File java = new File(System.getProperty("java.home"), File.separator.equals("/") ? "bin/java" : "bin/java.exe"); // 沿用执行测试的 JDK，避免依赖环境搜索路径。
        File output = temp.newFile(stage + ".txt"); // 使用独立临时输出，避免子进程错误堆栈填满管道后阻塞。
        ProcessBuilder builder = new ProcessBuilder(java.getAbsolutePath(), "-Dfile.encoding=UTF-8", "-cp", childClasspath(), AppearancePersistenceTest.class.getName(), stage, file.getAbsolutePath()); // 仅传阶段名和正式文件路径，不传内存快照。
        Process child = builder.redirectErrorStream(true).redirectOutput(output).start(); // 合并标准错误，保留失败位置供父测试诊断。
        try { // 无论断言失败还是等待被中断，都要回收子进程。
            assertTrue(stage + " 子进程超时", child.waitFor(20, TimeUnit.SECONDS)); // 未按时退出即失败，不能继续下一阶段。
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8); // 进程退出后完整读取输出并按 UTF-8 解码，避免依赖单测编译环境缺少的读取接口。
            assertEquals(stage + " 子进程失败：" + text, 0, child.exitValue()); // 传播子进程断言、类加载和启动错误。
            assertTrue(stage + " 未完成断言：" + text, text.lines().anyMatch(("DONE:" + stage)::equals)); // 即便提前以零退出，也不能视为已完成。
        } finally { // 只处理仍在运行的进程，正常退出无需发出终止请求。
            if (child.isAlive()) { // 超时或中断时禁止遗留继续访问同一配置的写入者。
                child.destroyForcibly(); // 终止本例创建的独立进程。
                assertTrue(stage + " 子进程未终止", child.waitFor(5, TimeUnit.SECONDS)); // 确认终止完成后方可清理临时目录。
            }
        }
    }

    public static void main(String[] args) { // 子进程直接执行真实生产入口，未捕获的断言会产生非零退出码。
        File file = new File(args[1]); // 使用父进程指定的同一个绝对文件路径。
        switch (args[0]) { // 每次进程只完成一个启动阶段。
            case "enable" -> { // 第一次启动时正式文件缺失，旧配置为空。
                boot(file, MISSING, BASE, Map.of(), 1); // 初始门控应关闭。
                save(file, ON, false); // 保存开启后只发布内存，不回改本次门控。
            }
            case "readOn" -> noLegacy(file, FILE, ON); // 第二个进程只读并确认七项及启动门控均已恢复。
            case "disable" -> { // 第三个进程也必须先读回开启值，不能直接覆盖文件。
                noLegacy(file, FILE, ON); // 本次启动的门控已开启。
                save(file, OFF, true); // 保存关闭后本次门控仍开，内存改为关闭。
            }
            case "readOff" -> noLegacy(file, FILE, OFF); // 第四个进程确认关闭及另外六项，并禁止恢复旧的开启值。
            default -> throw new AssertionError("未知启动阶段：" + args[0]); // 参数错误不能造成空跑通过。
        }
        System.out.println("DONE:" + args[0]); // 全部阶段断言完成后才给父进程发送成功标记。
    }

    @Test public void fourColdStartsPersistBothSwitchDirections() throws Exception { // 复现保存开启、完全重启、再关闭并重启的用户路径。
        File file = target(); // 四次启动共享的业务数据仅为此正式文件。
        fork("enable", file); // 进程一从无配置开始写入开启值。
        fork("readOn", file); // 进程二只靠磁盘恢复开启值。
        fork("disable", file); // 进程三重读后覆盖为关闭值。
        fork("readOff", file); // 进程四确认旧开关不能复活。
    }

    @Test public void missingFileAndEmptyLegacyStayUnverified() { // 首次启动不能把缺省值误报为已保存。
        boot(target(), MISSING, BASE, Map.of(), 1); // 仅文件缺失时探测空旧配置。
        same(BASE, checked(MISSING, Appearance.disk())); // 主动重读仍应区分缺失与真实文件。
        state(BASE, false); // 两次读取都不应打开总开关。
    }

    private static Map<String, Object> oldOn() { // 为独立的旧字段用例提供一份完整且可修改的开启配置。
        return new HashMap<>(Map.of(TotConfig.ENABLED, true, "theme", 2, "incoming", 0xFF173B69, "outgoing", 0xFFFFDFAD, "radius", 0, "clock", 4, "size", 240)); // 使用旧版的布尔和整型键值，而不是新文件内容。
    }

    @Test public void formalOffOverridesLegacyOn() { // 验证旧用户能读到原设置，显式关闭后不再回退。
        File file = target(); // 先在不存在的文件上读取旧设置。
        Map<String, Object> old = oldOn(); // 保留同一份旧开启数据供下次启动尝试。
        boot(file, LEGACY, ON, old, 1); // 旧设置可启用门控，但不是已核验的正式文件。
        save(file, OFF, true); // 正式写入关闭后当前进程仍保留原门控。
        boot(file, FILE, OFF, old, 0); // 下次启动必须优先使用新文件且不访问旧数据。
    }

    @Test public void badLegacyTypeAndRangeDoNotDropSwitch() { // 旧版任一整数读取抛错曾可能让整组配置回到关闭。
        Map<String, Object> old = oldOn(); // 其余五项保留可辨认的非默认值。
        old.put("theme", "2"); // 数字字符串不属于整数类型，主题必须单独回退。
        old.put("radius", 25); // 输入超过上界的整数，圆角必须单独回退。
        Appearance expected = new Appearance(true, 0, ON.incoming, ON.outgoing, 12, 4, 240); // 保留开关、双色、时钟和尺寸，只恢复损坏的两项。
        boot(target(), PARTIAL, expected, old, 1); // 逐项核验并确认本次启动仍开启。
    }

    @Test public void badLegacySwitchKeepsOtherSixFields() { // 开关类型损坏时不得连带重置整个外观。
        Map<String, Object> old = oldOn(); // 从七项均合法的旧值开始。
        old.put(TotConfig.ENABLED, "true"); // 字符串不能代替布尔开关。
        Appearance expected = new Appearance(false, 2, ON.incoming, ON.outgoing, 0, 4, 240); // 只有总开关回退为关闭。
        boot(target(), PARTIAL, expected, old, 1); // 核对局部恢复状态和另外六项。
    }

    @Test public void truncatedOrDamagedHeaderCannotReviveLegacy() throws Exception { // 整体结构损坏时必须安全关闭，禁止回读旧开启值。
        File file = target(); // 在本例独有的正式文件上逐次制造故障。
        byte[] intact = seed(file); // 获取实际完整文件，避免假造头部或长度。
        Files.write(file.toPath(), Arrays.copyOf(intact, intact.length - 1)); // 截去最后一字节，破坏固定长度而非仅修改字段内容。
        noLegacy(file, CORRUPT, BASE); // 截断必须整份回退，不能保留旧开关。
        intact[0] ^= 1; // 在原始完整字节上只翻转文件头首位。
        Files.write(file.toPath(), intact); // 恢复完整长度，单独验证头部校验。
        noLegacy(file, CORRUPT, BASE); // 头部损坏也不能信任任何设置。
    }

    @Test public void lastByteDamageOnlyResetsSize() throws Exception { // 文件长度和头部均有效时，单字段损坏不能关闭总开关。
        File file = target(); // 使用本例独立路径，防止误读其他损坏样本。
        byte[] bytes = seed(file); // 先由生产代码写入合法的最大长边。
        bytes[bytes.length - 1] ^= 1; // 只翻转尾字节最低位，不截短文件。
        Files.write(file.toPath(), bytes); // 用同长度的受损文件替换完整字节。
        Appearance expected = new Appearance(true, 2, ON.incoming, ON.outgoing, 0, 4, 144); // 仅尺寸恢复默认，其余六项都必须保留。
        noLegacy(file, PARTIAL, expected); // 检查部分损坏不能被标为正式验证成功。
    }

    @Test public void diskSeesReplacementWithoutPublishingIt() throws Exception { // 用两个有效版本区分磁盘探测与读取缓存。
        File file = target(); // 在同一个路径完成两次正式保存。
        byte[] first = seed(file); // 保存第一份完整的开启字节。
        save(file, OFF, false); // 用第二份配置覆盖，使当前内存和门控都关闭。
        assertEquals("配置长度应固定", first.length, file.length()); // 不同开关和字段组合仍应保持相同文件长度。
        Files.write(file.toPath(), first); // 绕过内存发布，在外部恢复第一份有效字节。
        same(ON, checked(FILE, Appearance.disk())); // 重读必须看见磁盘上的开启值，而非当前缓存。
        state(OFF, false); // 磁盘探测不能把外部内容发布到内存或改变门控。
        noLegacy(file, FILE, ON); // 只有显式重新启动才同时接纳该文件和开启门控。
    }

    @Test public void directoryFailuresDoNotPublishOrFallback() throws Exception { // 不依赖权限位，使用真实目录稳定触发读写失败。
        File file = target(); // 先绑定正常文件，保留可检测的非默认内存。
        seed(file); // 写入完整开启配置。
        noLegacy(file, FILE, ON); // 正式重启使当前门控也开启。
        Files.move(file.toPath(), file.toPath().resolveSibling("previous.bin")); // 仅移开本例创建的配置，为同名目录腾出路径。
        Files.createDirectory(file.toPath()); // 原正式文件路径现在指向目录而非普通文件。
        checked(READ_FAILED, Appearance.disk()); // 路径存在但不可作为配置读取，不得报缺失。
        state(ON, true); // 探测失败不能清空已有快照。
        checked(WRITE_FAILED, OFF.save()); // 写入目录应失败，不能把请求当成成功。
        state(ON, true); // 保存失败必须保留旧内存和启动门控。
        assertTrue("不可覆盖目录", file.isDirectory()); // 确认失败路径没有破坏原目录。
        noLegacy(file, READ_FAILED, BASE); // 再次启动时安全关闭，不能绕回旧偏好。
    }

    @Test public void unavailableBindingCannotReusePreviousFile() throws Exception { // 空路径重新绑定时不可沿用上一份可写文件。
        File file = target(); // 留下一份可核对的原配置。
        seed(file); // 确认旧路径原先保存的是开启值。
        noLegacy(null, UNAVAILABLE, BASE); // 不可用不等于文件缺失，不能访问旧偏好。
        checked(UNAVAILABLE, Appearance.disk()); // 失去路径后不得继续读旧文件。
        checked(UNAVAILABLE, OFF.save()); // 无路径时不能误写到上次使用的文件。
        state(BASE, false); // 未核验的关闭配置不能发布其余六项。
        noLegacy(file, FILE, ON); // 恢复原绑定后仍须读到未被覆盖的旧文件。
    }

    @Test public void mismatchedReadbackDoesNotPublish() { // 用路径替身模拟写后读到另一份有效配置，不代表真机故障复现。
        File control = new File(temp.getRoot(), "size-control.bin").getAbsoluteFile(); // 在本例目录中单独保存对照文件，不提前创建正式目标。
        Appearance differentSize = new Appearance(ON.enabled, ON.theme, ON.incoming, ON.outgoing, ON.radius, ON.clock, 72); // 只把开启配置的长边从 240 改为合法的 72。
        boot(control, MISSING, BASE, Map.of(), 1); // 先将生产存储绑定到尚不存在的对照文件。
        save(control, differentSize, false); // 用生产写入与重读流程确认对照文件的七项都有效。
        File redirected = new File(target().getAbsolutePath()) { // 仅替换测试中的路径选择，不替换生产编解码、落盘或比较逻辑。
            @Override public java.nio.file.Path toPath() { // 依靠真实目标是否已经落盘切换路径，而非假定调用次数。
                return super.isFile() ? control.toPath() : super.toPath(); // 移动前返回原路径，移动成功后将回读指向仅尺寸不同的对照文件。
            }
        };
        boot(redirected, MISSING, BASE, Map.of(), 1); // 重新绑定到空目标，重置对照配置留下的内存和启动门控。
        checked(VERIFY_FAILED, ON.save()); // 即使回读文件完整且开关相同，尺寸不一致也必须拒绝确认保存。
        state(BASE, false); // 验证失败不得发布请求值或对照值，也不得改变本次门控。
        same(differentSize, checked(FILE, Appearance.disk())); // 证实替身回读的是有效对照值，排除文件损坏或读取失败造成的误判。
        noLegacy(target(), FILE, ON); // 解绑替身并用普通路径重新启动，确认原目标确实已经写入开启值。
    }
}
