# 澎湃 OS 4 桌面兼容性检查

这些测试在电脑上读取原始系统桌面 APK，调用项目里的 C++ 解析器和 Java 配置读取代码。它们不会运行 APK 中的 ARM64 指令，也不会连接手机或安装模块。

## 使用方法

在仓库根目录运行。原生测试需要 Linux 或 WSL、Python 3、gcc、支持 C++20 的 g++ 和 GNU readelf。可一次传入多个 APK，以便共用编译结果。

```sh
python3 tests/os4-home-shennong/check_launcher.py /path/to/com.miui.home.apk /path/to/old/MiuiHome.apk
python3 tests/os4-home-shennong/check_gestures.py /path/to/com.miui.home.apk /path/to/old/MiuiHome.apk
```

最近任务主入口匹配时，还会分别输出划卡动画的 `recents_group.dismiss` 和关闭振动的 `recents_group.close-haptic`。默认允许可选分组缺失。每组只接受完全缺失或完整匹配，重复角色和设置错位会触发失败。`32/32` 仅统计原有入口。

验收单项修复时可显式要求相应分组，每份传入的 APK 都必须具备所列分组。此检查只确认固件结构，划卡动画仍需在手机上比较开启前后卡片的大小和不透明度，关闭振动需单独实测。

```sh
python3 tests/os4-home-shennong/check_launcher.py --require-recent dismiss /path/to/com.miui.home.apk
python3 tests/os4-home-shennong/check_launcher.py --require-recent close-haptic /path/to/com.miui.home.apk
```

Java 测试需要 JDK 21 或以上及 Git。测试从提交 `56ab745524d596f6d2221d071a15c34ed806f31e` 读取 Android 测试桩。浅克隆必须在本地保留这一提交。测试直接编译工作区的 Provider 和原生端点。

```sh
python3 tests/os4-home-shennong/check_refresh.py
python3 tests/os4-home-shennong/check_home_routes.py
python3 tests/os4-home-shennong/check_clear_action.py
python3 tests/os4-home-shennong/check_recents_inflation.py
python3 tests/os4-home-shennong/check_startup_config.py
```

清理按钮模式测试用独立的内存偏好检查 OS4 下拉框，核对每个存储一次提交、两个布尔键的通知、失败处理和旧值兼容。无需设备，运行时不会清理最近任务。

配置发布测试用可暂停的 Provider 游标模拟图标切换到小组件、读取期间再次写入、短暂失败、持续错误、空配置与热重载。检查旧数据在刷新期间不会作为当前配置返回，恢复查询有次数限制。

启动缓存测试需要 C++20。脚本提取生产代码的缓存结构和两个读取函数，用内存替身模拟 Binder 及磁盘，分别检查加载回调先到、首次实时命中、延迟收到新设置或关闭值、离线回退、缓存缺失与本地发布。上述测试不测量真实进程调度和首屏绘制。

## 已测镜像

| 系统桌面 | libapp.so 的 SHA-256 | 解析检查 | 未匹配 |
|---|---|---|---|
| 小米 14 Pro Ti，OS4.0.2.0.XNBCNXM，桌面 8.01.03.343 | `83b9b818ca00f896edffee283e77cf2ec165e1e86b95b50922475a1f2235e3d0` | 32/32 | 无 |
| S44 旧镜像 | `a37339e922e0dbebda37d0e10aba599bdec449a0bb8d170305b6cb7d5cfec992` | 32/32 | 无 |

两套镜像还分别校验了独立启动计划的 97 个原始字节区域。未知镜像不会套用已知计划。独立 Hyos 伴侣缺少动态帧和字段解析，保持拒绝工作区及文件夹归位的组合重放。

## 检查范围

- 逐项输出图标、文件夹、抽屉、Dock、网格、指示器、动画、小组件及最近任务的解析结果。32 项包含部分子检查，例如文件夹居中常量是否一致。
- 文件夹归位从运行时符号索引获取八个入口，对照完整的单元格和预览坐标方法，模拟五处计算。新版复用工作区独立边距方法的校验，旧版保留内联坐标读取。测试覆盖默认值、调整边距、已绘制网格、恢复默认、单行及无效范围。新版另测宽度不一致和帧记录已满。逐条破坏五处窗口的 20 条指令、改变分支或调用时均应拒绝整组。
- 大文件夹尺寸覆盖工作区水平边距下的宽高、预览和关闭动画，分别验证单独的 Dock 判定方法和旧版内联判定。七处均在模拟栈上重放，测试原始盒装宽度和网格字段不被改写。破坏字段、调用、分支或缩短方法后要求拒绝。
- 大文件夹和标题居中各九个符号均通过项目的 SymbolIndex、CodeView 和 XZ 解码器查找，并与 readelf 结果交叉核对。测试使用内存中的缓存和 APK 文件副本，破坏 Dock 判定方法的十处指令分别验证缓存重新校验。该检查可复现只有 ELF 名称存在、运行时登记遗漏造成的 stage 20 失败。
- 返回手势区域单独使用 `libapp_launcher.so` 检查。新桌面包含 W26/W27 屏幕尺寸和绝对窗口矩形，旧版包含 W24/W28 和独立方向字段。测试两侧几何计算及错误边缘、重复指令、分支跳入和调用被改写的拒绝路径。此检查不计入上表。
- Dock 容量的八处必须全部唯一。8.01.03.343 的拖动判断与矢量动画时长比较共享四条指令，所有版本都需检查列表计数的保存、解箱、手机模式调用和返回序列。离线测试用符号表独立核实选中的拖动方法。仅改变 build-id 时应保持匹配。改变手机模式调用、计数读取或移除真实拖动判断时均应拒绝整组，即使未知版本只剩动画方法符合旧条件。
- Dock 标题检查保留拖动覆盖层判断。自定义文字检查在模拟栈上重放两套寄存器分配，覆盖原名和更名，并验证其他寄存器未被改写。
- Dock 横向边距以真实 cellLayout 方法核对调用。8.01.03.343 直接调用 calculatePositionX 并把结果写入最终偏移，S44 识别旧版布局辅助。两条返回路径合计模拟 72 组索引及边距组合。Java 另测 4 条通知、8 组工作区与 Dock 独立边距，搜索测试核对 46 条原始 XML 路由及 3 个隔离条件。
- 新的工作区横向内边距路径仅对实机 GNU build-id 启用。测试修改 build-id 或破坏调用及运算后要求拒绝匹配，并检查正常和行高不一致时的落点计算。
- 中号文件夹横向和竖向缩放覆盖八种带或不带前缀的设置通知、两个无关键、一个既有键和三组配置快照。
- 工作区上、下、横向边距覆盖 12 种设置通知。Java 测试在图标缩放开启时，逐一核对三个开关的八种组合，分别测试缺省值、调整值与越界值，共 24 组配置快照。
- 启动测试枚举 256 组调节项和 5 种映射时机。仅当工作区边距开启、Dart 库尚未映射且首屏尚未完成时，工作线程才会在 Rust 解析前重试，最多 4 次。所有映射仍须通过相同的来源和布局校验。

这些数字只反映选定的静态解析与模拟测试。它们无法确认 Xposed 作用域、运行时绑定、界面效果和每个开关的实际行为。Dock 容量和横向边距还需在手机上验证拖入、拖出、排序和桌面重启后的布局。文件夹归位需实机验证三项工作区边距变化时的开合落点、跨屏、恢复默认和桌面重启。

## 文件夹归位的实机回归

1. 记录原始设置，开启工作区横向边距，数值从中性值 20 改为 28 dp。冷启动系统桌面并保持亮屏、桌面可见。按同一桌面进程收集 `HyperCeiler.HomeLayout` 日志。
2. `first-render executable discovery ... workspace=1` 说明已识别首屏工作区。让后台扫描继续，等到 `layout executable feature bank` 和 `layout hooks live`。小米 14 Pro Ti 的 r4928 冷启动约 45 秒后采样才看到后两项。采样结束时若只有首屏日志，记为待确认。
3. 检查 `folder geometry bank bound at semantic sites=5`。另两条 `drop geometry bank bound at scanned sites=2` 和 `feature=folder_preview_return` 分别报告拖动归位、选中预览，三者独立。8.01.03.343 采用 Dock 直接计算路径，`knobs=7/8` 中缺的是旧版 Dock 辅助入口。工作区两个布局方法仍需有有效入口，横向增量应为 8。
4. 核对 `workspace layout splice occupied=1` 和 `GridOccupiedCellDelegate.performLayout` 的计数。开合不同位置的工作区文件夹，检查 `folder geometry body kind=` 的 0 至 4、`ready=1`、`valid=1` 和横向增量。仅 0 和 2 查已绘制网格的缓存，未命中时也能按设置完成计算。
5. 比对每轮开合前后同一文件夹的坐标，然后恢复原设置、重启桌面，重新测量。开合前后坐标稳定可确认归位，调整边距和恢复默认后的坐标差异才能确认网格变化。
