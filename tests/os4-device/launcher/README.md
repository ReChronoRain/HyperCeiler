# 小米桌面可见区域测量

在已授权的测试机上对照桌面边距。探针只读取当前桌面可见的工作区、文件夹、组件、图标和底栏矩形，不读取名称或保存截图。目标是探针自身，无需给桌面重新签名。运行前需解锁、回到桌面并等待动画结束。

在 Linux 或 WSL 中使用 Android SDK 37.0、Build Tools 37.0.0、JDK 17 或更高版本，并准备本机默认的 Android 调试签名。将 ANDROID_HOME 设为 SDK 目录，SERIAL 设为已核对型号的测试机序列号。

```sh
bash tests/os4-device/launcher/build.sh
# 将输出的临时 APK 路径填入 APK
adb -s "$SERIAL" install -t "$APK"
adb -s "$SERIAL" shell am instrument -w -r org.hyperceiler.tests.launcher/.Inspect
adb -s "$SERIAL" uninstall org.hyperceiler.tests.launcher
```

逐项记录关闭、开启、恢复原值并分别重启桌面后的同一页。每行 view 后依次为控件类型和屏幕像素坐标 left、top、right、bottom。dock_icon 属于底栏，应与工作区 icon_icon 分开比较。仅在返回 INSTRUMENTATION_CODE 为 -1、页序和控件数量相同且布局稳定时比较。无工作区、其他前台应用、隐藏控件或动画中途的结果均不能判定通过。涉及文件夹时还要打开、关闭后再次测量。坐标一致仅能证明可见布局归位，拖放命中和动画仍需单独验证。

## 观察控件内部的缩放

默认模式只读取矩形。部分版本缩放内容时仍沿用原网格的触摸区域。若获准在无敏感信息的测试桌面上测量，可选用以下模式。在桌面处于前台时，探针将屏幕帧短暂保存在设备内存中，仅回传边缘位置和强度，不保存或传出画面。请先关闭通知浮层并等待桌面动画结束。

```sh
adb -s "$SERIAL" shell am instrument -w -r -e measureEdges yes org.hyperceiler.tests.launcher/.Inspect
```

`edge 序号 左 右 左强度 右强度 上 下 上强度 下强度` 对应输出顺序中仅包含 icon_icon、dock_icon、folder、widget_container 的子序列，序号从 0 开始。边缘坐标以对应矩形的左上角为原点，单位为像素。强度范围为 0 至 64。坐标 -1 表示证据不足。无法完整取样的矩形会缺少对应行。

先测量关闭时的宽度，再调整单项比例并复测，最后关闭并核对原宽度。比较相同页面、相同对象的两侧差值，同时检查其他对象。边缘估计可能受阴影、墙纸、相邻内容、圆角、裁剪和文字影响。遇到单边缺失、内部纹理干扰或测量超出原网格时保留待复核状态。不要用矩形或单次边缘测量推断整组功能通过。

底栏相邻图标的触摸矩形可能有交叠。估计水平边缘时，探针在同一行相邻矩形的重叠区中点划分采样范围，避免把邻近图标的边缘算入当前图标。坐标仍相对于原始触摸矩形。若图形已越过分界线，仍需用其他证据核对。

如果普通图标两侧的分数都达到 64，相邻位置可能同分，最外侧峰值可能高估图标宽度。可在同一帧加测中央带各行的梯度重心，保留原始 `edge` 输出作对照。

```sh
adb -s "$SERIAL" shell am instrument -w -r -e measureEdges yes -e measureIconWidths yes org.hyperceiler.tests.launcher/.Inspect
```

新增的 `icon-width` 行依次记录与 `edge` 相同的序号、宽度中位数、四分位距和有效行数。两个宽度统计量的单位均为千分之一像素。只测工作区普通图标。有效行数为零表示无法测量。用相同布局和相同方法分别测基准与目标宽度，按桌面实际编码倍率计算预期值，例如 120% 对应 19/16。宽度离散或边缘缺失时要另行复核。

在该目录运行以下命令可离线测试边缘估计。

```sh
classes=$(mktemp -d)
javac -d "$classes" EdgeSpan.java EdgeSpanTest.java
java -cp "$classes" org.hyperceiler.tests.launcher.EdgeSpanTest
```
