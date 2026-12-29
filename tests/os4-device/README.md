# OS4 作用域版本对照

在仓库根目录运行。指定已授权的 ADB 设备。脚本只读五个系统属性和 scope.list 中目标包的版本，不读取用户内容，不安装应用或修改设置。device.json 不写入设备序列号和连接地址。若已有第一台手机的快照，第二台可直接这样比较。

```sh
python tests/os4-device/scope_matrix.py --serial "$FIRST" --out first
python tests/os4-device/scope_matrix.py --serial "$SECOND" --reference first/device.json --out second
```

第一份快照可以用离线固件清单作为参照。固件 JSON 是由 package 与 versionName 组成的对象数组。可选的组件 CSV 使用 package、versionName、sha256 三列。缺少某个包的记录只代表这套清单未提供版本。设备 APK 目录可省略，指定时只使用与目标设备本次系统和应用版本相符的本地样本，文件名为包名加 .apk，工具不主动拉取 APK。

```sh
python tests/os4-device/scope_matrix.py --serial "$FIRST" --firmware apk-manifest-inventory.json --firmware-android 17 --components component-inventory.csv --device-apks samples --out first
python tests/os4-device/scope_matrix.py --snapshot second/device.json --reference first/device.json --out offline
python -B tests/os4-device/test_scope_matrix.py
```

输出的 scopes.csv 区分版本文字、实际样本摘要和缺失数据。摘要只覆盖提供的文件，不包含其他拆分包、插件及业务配置。即便摘要相同，也要在对应系统上核验加载和实际效果。快照必须使用同一套作用域。
