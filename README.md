# PickleWatch

OPPO Watch X3 匹克球记录应用与 Android 手机伴侣。Java 开发，无 Gradle、无第三方运行时依赖。

- 手表 `com.iamzz.picklewatch`：1.6.25（versionCode 78）
- 手机 `com.iamzz.picklewatch.phone`：2.7.14（versionCode 59）
- 当前支持：国行 OPPO Watch X3 / OWW261。旧 OPPO Watch 2 不再支持。
- 公开测试版，非 OPPO 官方应用。

## 功能和使用

三秒静止校准，左右手设置，挥拍、节奏、强度、拍头估速、心率和手动每球得分。下一局、结束按住 850ms 后松开触发。支持暂停、历史、统计、逐拍趋势、单局与当天分享/导出数据。没有手机拍摄或视频复核。

运动期间只本地记录；“下一局”和结束保存均不自动同步。首页保持 GO 和齿轮设置两个按钮；结束后在首页向下拉动至少 48dp 并松手，一次发送全部待同步记录。下拉时显示跟随手势的进度环和“下拉同步／松手同步”提示，达到触发距离轻震；未触发时松手回弹。同步中标题显示“同步中”并持续转圈，完成、失败或没有待同步记录均给出实际结果提示，不新增按钮。非首页、未回到滚动顶部、短拖动和取消操作不触发同步。同步期间暂不可开始运动，完成或失败后即可开始；未确认的记录仍保留。

安装两端 APK，打开蓝牙并授予权限；沿用系统蓝牙配对，无需再次应用内绑定。手机持久接收服务可在后台接收。手表每包最多 16 局 / 1 MiB，经一次加密 GATT 连接发送，手机逐局保存。只有持久保存和完整 ACK 确认后才清理手表对应记录，失败保留、手动重试；不清除配对或历史。

普通页面支持右滑返回：设置返回主页、持拍手编辑取消未保存更改并返回设置、历史详情返回列表、历史列表和运动总结返回主页。校准、记录、暂停及运动中的确认页不增加返回退出；原运动数据/控制页左右切换保留。

## X3 运动保护

当前使用本项目自己的 WorkoutActivity、运动前台服务、运动期间屏幕锁与 `oplus.screen_off_go_watch_timeout_ms` 元数据。不包含第三方应用命名空间 Activity 或旧表超时恢复路径。

公开版保留此前 X3 的亮屏锁、页面恢复、返回保护和传感器采样逻辑。用户报告此前这套 X3 实现已在夜间实际使用中测试熄屏正常。此报告不等于所有固件、长时佩戴或物理手势均已系统验收；运动亮屏保护可能增加耗电，也不承诺屏幕一定熄灭或所有省电状态均连续采样。重要训练前请自行验证。运动结束释放保护。

## 数据、导出与安全边界

- 拍速是手腕陀螺仪 × 0.75 m 有效半径估算的拍头速度，不是球速或雷达测速。正反手、回合、热量为训练参考估算，不是医疗或经验证的生物力学测量。热量采用 6.0 MET、会话体重和活跃时长估算。
- 心率外圈当前是固定示例预设：96–106 / 107–130 / 131–149 / 150–168 / ≥169 bpm，不会自动读取 OPPO 账户个人配置，不是通用医疗区间；尚无自定义区间设置。缺失/过期心率不显示指针。
- 每局保存汇总及最多 512 条逐拍事件，超过后标记截断并继续更新汇总。不保存连续原始 IMU、GPS 或心率曲线。
- 单局与当天导出 TCX。当天合并为一个运动，时长取各局活跃时间之和，不含局间休息；不编造轨迹、连续心率或缺失指标。OPPO 健康手动导入已由用户确认识别匹克球（612）、时长、热量；挥拍、正反手、拍速、比分详情仍在 PickleWatch 中查看。没有自动上传 OPPO 云端接口。
- BLE 依赖 `BOND_BONDED` 和加密 GATT，使用 PERMISSION_READ_ENCRYPTED / PERMISSION_WRITE_ENCRYPTED，不额外要求 MITM 配对级别。UUID、发现标记和 SHA-256 数据绑定不是秘密。没有所有安装共用的固定认证 secret。任何已配对且兼容本协议的对端都可能发起空闲连接，请管理系统中信任的配对设备。
- 同一活动连接只接受确切对端与传输代次，整包持久保存后才返回完整 ACK；重试按 ID 和内容幂等去重，冲突拒绝。手机最多保存 2,000 条、总计 64 MiB，页面渲染最新 500 条。

## 隐私

手表不申请 INTERNET。数据默认在两端应用私有目录，蓝牙广播不含运动数据。手机 INTERNET 用于用户主动配置的 HTTPS WebDAV 备份/恢复；备份包含记录和体重，不上传 WebDAV 密码或系统配对密钥。分享、导出由用户主动执行。公开仓库不含私钥、个人记录、设备日志或反编译的第三方材料。

## 构建与测试

需要 JDK（建议 17）、Python 3、Android SDK android-35、build-tools 35.0.0 或 36.0.0、zip。

```sh
./scripts/run_tests.sh
./scripts/build_apk.sh       # 默认且仅支持 X3
./scripts/build_phone_apk.sh
./scripts/verify_watch_release.sh
./scripts/verify_ble_release.sh
```

产物：`dist/picklewatch-watch-x3.apk`、`dist/picklewatch-phone-v2.7.14.apk`。最低 API 23 / 编译目标 API 35 不代表支持所有手表。

签名私钥不公开。自行构建时在 `keystore/picklewatch-release.keystore` 创建自己的密钥，alias 为 `picklewatch-release`，通过 PICKLEWATCH_KEYSTORE_PASSWORD 环境变量提供密码；macOS 也支持本地 Keychain。不要把密码写入脚本或提交 Git。

```sh
mkdir -p keystore
keytool -genkeypair -keystore keystore/picklewatch-release.keystore \
  -alias picklewatch-release -keyalg RSA -keysize 3072 -validity 10000
```

在交互提示中设置相同的 store/key 密码。自签构建不能覆盖官方发布包；发布验证脚本默认核对官方证书，自签构建需独立核对自己的证书。

测试覆盖运动指标、时钟/比分/历史、心率过滤、圆屏布局/按住交互、BLE 分帧/整包 ACK/超时/幂等、导出和文件读回。离线渲染为测试数据，不代表实机运动精度。主机测试不等于完整佩戴或真实 BLE 验收。
