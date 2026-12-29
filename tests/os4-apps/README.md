# OS4 应用与小窗回归

在仓库根目录使用 JDK 21 或更高版本、Python 3 和 Kotlin 编译器运行。将 JAVA_HOME 指向 JDK，确保 java、javac 和 kotlinc 处于 PATH。也可设置 KOTLINC 指向 kotlinc 可执行文件。

```sh
python tests/os4-apps/run.py
python tests/os4-apps/sticky.py
```

两个脚本在临时目录中编译仓库的生产代码，使用宿主机夹具模拟 Android、系统服务和 Hook 回调。不会连接、写入或重启手机。它们验证了回调逻辑，实际 Hook 是否安装、系统是否调用以及最终的交互效果均需在设备上复核。

`run.py` 会直接编译 `ChargeInfoRefresh.kt` 和 `ChargeTemperatureUpdates.kt`，一并运行 `MoreBatteryInfoTest.kt` 与温度监听测试，无需预编译的模块 JAR。测试会反复创建、替换和销毁 50 轮页面，检查后台热重载、旧广播延迟送达以及注册被拒绝后再次绑定。测试结束时，模拟环境的注册和注销次数必须一致，接收器数量必须为零。

## 控制中心磁贴与安全模式配置

```sh
python tests/os4-apps/fix_tiles.py
python tests/os4-apps/safe_mode_config.py --kotlin-home "$KOTLIN_HOME"
```

第一个用例直接执行 `FixTilesList` 的回调，核对手机和平板资源合并、原始顺序、自定义磁贴及重复项处理。第二个用例用实际的安全模式页面 XML 对照 `CrashScope`，检查五个开关、系统设置新旧键的九种组合、单项和全局重置范围，以及崩溃属性的独立性。`KOTLIN_HOME` 为包含 `lib/kotlin-compiler.jar` 的 Kotlin 编译器目录。两个用例均在主机临时目录运行，不读写设备设置。

## 天气启动配置通道

在仓库根目录将 `CXX` 指向 Android NDK 的 `aarch64-linux-android35-clang++`，使用以下命令编译独立测试。

```sh
"$CXX" -std=c++20 -Wall -Wextra -Werror -static-libstdc++ \
    -Iapp/src/main/cpp/targets/weather tests/os4-apps/weather_transport_test.cpp \
    -lbinder_ndk -ldl -o weather_transport_test
```

在测试机上运行该程序，默认仅验证内存中的模拟输入和 Parcel 读写。启动阶段首次查不到窗口服务时，原有工作线程可以在一秒总时限内再次查询。服务查询接口缺失、描述符不匹配、事务错误、格式错误和过期答复均不会启用功能。进入运行阶段后保持原有轮询频率。

可选参数 `--shell-neutral` 仅供普通 ADB shell 使用。它在上述测试后向已安装的系统端发送一次 HWS1 查询，要求返回完整的 48 字节无授权默认值。输出只含阶段和结果。该对照不能证明天气进程已发送请求。调试构建可对照 `HCWeather` 的系统端记录和 `HyperCeiler.Weather` 的原生启动记录。系统端日志有次数上限。伴生库单独构建，更新模块 APK 不会替换已安装的伴生库。

## 跨版本 DEX 检查

使用 JADX 1.5.6 所带的 dexlib2 检查已提取的应用和框架文件，无需启动 Android。

```sh
java -cp /path/to/jadx-1.5.6-all.jar tests/os4-apps/CheckBatteryTargets.java /path/to/MIUISecurityCenter.apk
java -cp /path/to/jadx-1.5.6-all.jar tests/os4-camera-black-leica/CheckLeicaTargets.java /path/to/MiuiCamera.apk
java -cp /path/to/jadx-1.5.6-all.jar tests/os4-apps/CheckExplorerTargets.java /path/to/com.android.fileexplorer.apk /path/to/framework.jar
```

| OS4 样本 | 手机管家 | 电池页 / 充电保护页温度 | 今日充电次数 | 相机 | 徕卡背景 / 模式 |
| --- | --- | --- | --- | --- | --- |
| 小米 17 Pro Max 固件 | 13.5.8-260908.0.1 | N0 / M0 | ChargeProtectFragment$c.d() | 6.6.000570.5 | v.J0 / v.E |
| 小米 14 Pro Ti 设备 | 13.8.1-261023.0.1 | N0 / N0 | ChargeProtectFragment$d.c() | 6.7.000620.4 | w.O0 / w.F |

两份样本的 DEX 都匹配以上入口。方法名是核验结果，模块依照调用关系和方法签名识别回调。静态检查无法验证实际拍摄结果或页面交互。

## 已核对的设备组件

基于 shennong，HyperOS OS4.0.2.0.XNBCNXM，Android 17。标识列为对应 APK 或 JAR 的 SHA-256 前 16 位。

| 组件 | 标识 | 检查结果 |
| --- | --- | --- |
| 手机管家 13.8.1-261023.0.1 | `42e25c3763adda41` | classes3.dex 中 BatteryFragment 和 nightcharge.ChargeProtectFragment 的 N0(Context) 均为 private static String。它们调用 Math.abs(int) 和 Context.getString(int)，按 10、31、43、46 分段。J0、I0 是同签名的合成转发方法。两个页面分别更新 current_temperature_state 和 reference_current_temp。 |
| 文件管理 9.3.1.0 | `238dd3d245f00107` | FileListItem、FileGridItem 和 DocsGridItemWithFav 分别声明 onFinishInflate()V 和 TextView 类型的 mFileNameTextView。NewFileListItem 继承列表入口。「最近」页 RecentAdapter 通过 FileItemListChildDelegate 和 FileItemChildDelegate 绑定 ListItemView 和 GridItemView。二者均在 onFinishInflate()V 中把 R.id.file_name 保存为 mFileName。 |
| 截屏 RELEASE-1.6.3.47-11051508 | `2f0c6c180f7e1138` | ShellResourceFetcher 有两个 getResId 重载。无参静态入口返回 long，内置 sResIdMap 区分 houji_PK 和 shennong_GY 等颜色。 |
| miui-services.jar | `55d8a8fd5cdf3d32` | MiuiFreeformServiceImpl.modifyLaunchActivityOptionIfNeed 的三参形态存在。ActivityStarterInjector 的八参形态在本机未找到，仅测试模拟形态。窗口事件选用 dispatchFreeFormStackModeChanged(int, MiuiFreeFormActivityStack)，排除双 int 重载。 |
| services.jar | `6333deea4ecb5f5f` | RootWindowContainer.mService 指向 ActivityTaskManagerService。SafeActivityOptions 保存原调用 PID、UID 和 final 类型的原始选项，构造器形态为 ActivityOptions、int、int。 |
| miui-framework.jar、framework.jar | `5d6243c23a5889e1`、`29a2de6405b2348a` | 存在小窗限制列表、 getFreeformRect(Context)、ActivityOptions 注入器以及 setFreeformScale(float)。 |
| 天气 18.0.1.5-R | `f94721d6e486cde7` | 无 DEX。libweather_app.so 的 app_entry_point 在 0x2aff00，上游固定为 0x2a56a8。11 组天气静态字节检查中有 10 组与实机不同。Dart 指令快照位置也发生变化。仅修复天气偏好刷新和框架提示，本版 native 功能仍未适配。 |
| 相册 5.4.3.14-1211-cn、相册编辑 2.10.43.3.4 | `3662899d2d486073`、`14d932baa1d335d7` | 相册无 DEX，原有的证件照、魔法抠图、视频海报和 Vlog 四个请求名在相册与编辑器两侧均有对应字符串。照片电影只在编辑器查到请求名，不能据此断定相册会发起请求。 |
| 音效 16-4.0-4-20261013 | `6573d6dc220405a5` | 旧采样率逻辑试图把字符串写入 int 字段，且旧的 mihearingassist.h 类型在该包不存在。保留上游的 OS4 禁用条件。 |

## 真机复核步骤

1. 分别开启文件名单行、长按选择，再同时开启。检查普通列表、网格、文档网格和「最近」页。用下载目录中无隐私的长文件名测试，滚动后长按标签内的文字，观察文本选择手柄和「复制」动作。部分选中时点「全选」，确认选择范围。取消后，长按文件图标应仍能进入文件多选。Android 17 的只读可选文字没有自定义长按监听时，无障碍节点可以显示 long-clickable=false，需按实际触摸结果判断。仅观察菜单无需读写剪贴板。
2. 在带壳截屏配置中分别填写 `houji_PK`、`shennong_GY` 和不存在的代号。检查预览与导出是否一致，未知代号应保持系统原有选择。
3. 开启小窗记忆后，将普通应用转为小窗，移动并缩放，退出后重新从桌面或最近任务打开。核实同应用跳转、显式全屏、系统排除项保持原行为。手动切换回全屏时检查该应用的记忆能否清除。
4. 在不支持的天气原生镜像上保留原校验。天气主机测试覆盖偏好失效、换进程后的限次重试和权限隔离。卡片颜色和材质需要在对应应用页面单独验证。
5. 开启手机管家电池温度显示后，重启手机管家，检查电池和充电保护页面。13.8.1 上的温度应与同一时刻 `adb shell dumpsys battery` 的 temperature 除以 10 一致，保留一位小数并只带一个 ℃。反复进入充电保护页，确认温度在广播送达后继续更新。关闭功能并重启手机管家，应恢复原有的温度描述。DexKit 扫描、手机管家实际生命周期及热重载后的接收器数量仍需通过设备验证。

## 通知渠道设置

在仓库根目录用 Python 3 和 JDK 17 或更高版本运行 `python -B tests/os4-apps/channels.py`。脚本在临时目录编译实际 Hook 和最小 JVM 测试替身，检查旧版与新版渠道页面同时存在、单独存在、已有监听器、重要程度、角标及锁屏设置的处理。无需设备或系统 APK。

真机验收应使用测试应用自己的独立渠道。分别从系统设置和通知菜单进入，核对初始值，修改单项后重新进入，并用测试应用的 `getNotificationChannel` 回读重要程度和角标。恢复原值后再清理测试包。应用级锁屏显示关闭时，渠道选项应保持不可用。

## 手机管家应用管理排序

在仓库根目录运行 `python -B tests/os4-apps/app_sort.py`。需要 JDK 17 或更高版本。测试覆盖含两个标签页和只有一个混淆类的页面，核对 Bundle 参数、排序值边界、原有状态保留和中文排序名称。

实机对照时记录原值，从应用管理入口依次冷启动默认排序、最近使用时间、存储占用、安装时间和应用名称。只核对排序栏的标题和辅助说明，避免保存应用列表。恢复原值再打开一次。要检查列表顺序，需另备可独立辨认、安装时间和占用均不同的测试应用。

## 弹窗背景与位置

在仓库根目录使用 Python 3 和 JDK 17 或更高版本分别执行以下检查。无需手机或厂商 APK。

- `python -B tests/os4-apps/background_editor.py` 遍历 XML 内的每个背景入口，核对五项缺省值、颜色透明度、显式白色和零值、键隔离与重开。不带来源键的页面应退出，不能写入临时键。
- `python -B tests/os4-apps/dialog_blur.py` 核对 MIUIX 作用域、默认位置、面板背景和窗口后景模糊相互独立。
- `python -B tests/os4-apps/dialog_panel.py` 覆盖两代控制器、回调先于或晚于挂载、重复回调、重新挂载和热重载后的原背景恢复。

真机上先保留默认位置，记录同一宿主弹窗原始位置、面板颜色和背景细节。只开自定义背景，改变颜色及圆角，确认位置与边距未动。再在面板内外均有固定图案的场景中单独开关模糊，改变半径，检查面板内的细节变化。圆角按 dp 设置，模糊半径按 px 传入。退出弹窗后恢复五项和原窗口设置，在同一页面重开确认。仅编辑页保存和回显通过时，仍需验证外部弹窗的实际效果。
