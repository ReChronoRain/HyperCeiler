# OS4 锁屏充电读数复核

此独立测试应用使用 Android 的 BatteryManager 和 UiAutomation。只输出当前电流、锁屏底部充电文案及边界。其他文案以 [other] 代替。不会修改系统或模块设置。测试结束后卸载。

在装有 Android SDK 37.0 和 JDK 的环境设置 ANDROID_HOME。构建脚本使用本机 Android 默认调试签名。确定测试机序列号并设置 ANDROID_SERIAL。

```sh
apk=$(bash build.sh)
adb install -t "$apk"
# 接入电源，开启模块的锁屏充电信息，并重启系统界面。亮屏停留在锁屏。
adb shell dumpsys battery | grep -E 'powered:|status: |level: |voltage: |temperature: |UPDATES STOPPED'
adb shell am instrument -w -r org.hc14.os4compare/.Inspect
adb uninstall org.hc14.os4compare
```

在测试机分别核对低于 100% 与 100% 的输出，并记录 status。status 5 时电量仍可能低于 100%。确认电量未满、正在显示充电提示、未开启电池保护时，0 微安也能显示电压和零功率。满电、拔线、熄屏或保护充电时应保留原界面。电流、温度和锁屏刷新不同步，瞬时读数会有差异。Android 的模拟电量不能代替真实有负载充电测试。
