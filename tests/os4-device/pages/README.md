# OS4 真机设置页核验

此测试针对本机调试签名的 HyperCeiler。它按照 APK 内置设置页路由创建页面，读取每一层控件的可见、启用和可选择状态。结果只证明控件在当前配置中的状态。确认功能生效还需要在目标应用中对照实际行为。

## 运行

使用专用测试手机，先备份模块设置，并保持解锁。执行测试时不要同时改动模块配置。请使用与目标调试 APK 相同的本机 Android 调试密钥构建测试组件。不要为测试卸载手机上不同签名的正式模块。需要 Android SDK 37、build-tools 37.0.0、JDK 17 以上和 Python 3.10 以上。在仓库根目录执行。

```sh
d=tests/os4-device/pages
apk=$(bash "$d/build.sh")
adb -s "$SERIAL" install -r -t "$apk"
python "$d/run.py" --serial "$SERIAL" --out phone.tsv
adb -s "$SERIAL" uninstall org.hyperceiler.tests.pages
python "$d/compare.py" inventory/settings.csv phone.tsv result
```

settings.csv 使用 tests/os4-lockscreen-shennong/inventory.py 从待测源码生成。可用 --observations 指定独立 JSON，键为包含 prefs_key_ 前缀的完整设置键，值为本次效果观测说明。复核时请用对应构建的实测记录。compare.py 以相同键合并不同页面，主状态优先显示可操作的入口，保留每个页面的原始状态。

仅发现路由可加 --pages index，抽测可用 --pages camera_new,system_ui_lock_screen。compare.py 发现缺页将输出清单并以非零状态结束。此工具不执行偏好项的点击事件，不导出配置值。页面初始化本身可能写入默认项或清理旧值，因此测试结束时会将扫描到的设置键恢复到启动时的值，并报告恢复失败的键。若测试进程被强制终止，恢复步骤可能未执行。动态创建的其他键、外部状态和系统行为不在自动恢复范围内。
