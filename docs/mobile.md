# 食盘双端维护指南

## 在 Windows 上改一次，两端一起验证

1. 从最新的 `main` 建立 `codex/功能名` 分支。修改共用页面、算法或文案时，优先打开 `shared/src/commonMain/kotlin/cn/shipan/app/`。
2. 用 JDK 17 和 Android SDK 36 运行 `.\gradlew.bat :shared:testAndroidHostTest :app:assembleDebug`。电脑只需安卓工具链。第一次下载依赖要联网。
3. 推送分支。打开 [Shipan mobile](https://github.com/rrrjqy66/shipan/actions/workflows/mobile.yml)，按提交号找到这次运行，查看 Android 和 iOS 两个结果。也可点 **Run workflow** 选择分支手动重跑。
4. 在运行详情底部的 **Artifacts** 下载结果，检查两端页面，确认测试通过再合入 `main`。主分支会再次验证。构建产物保留 7 天，工作流不会自动向商店发布或上传私钥。
5. 准备新版本时，在仓库根目录的 `version.xcconfig` 同时改 `VERSION_NAME` 和递增的 `VERSION_CODE`。Android 和 Xcode 读取同一文件。版本号变化不会自动更新已安装的应用。

### 常用位置

| 要改的内容 | 文件或目录 |
| --- | --- |
| 主题、导航、首页 | `Shipan.kt`、`Dashboard.kt`、`Boards.kt` |
| K 线、指标、分时归因 | `Charts.kt`、`MarketData.kt`、`Attribution.kt` |
| 营养、运动和计划 | `Engine.kt`、`Activity.kt`、`PersonalPlan.kt` |
| 记餐、复盘、我的 | `Editor.kt`、`Pages.kt`、`Profile.kt` |
| 账本读写、备份校验 | `MarketModel.kt`、`Backup.kt`、`Types.kt` |
| 两端共用测试 | `shared/src/commonTest/` |
| Android 系统接口 | `app/src/main/java/cn/shipan/app/`、`shared/src/androidMain/` |
| iPhone 系统接口 | `iosApp/Sources/`、`shared/src/iosMain/` |
| 构建、签名设置 | `.github/workflows/mobile.yml`、`app/build.gradle`、`iosApp/project.yml` |

新增系统能力时，在 `Platform.kt` 约定接口，再分别接入 `AndroidHost` 和 `AppleHost`。修改 Android 矢量图标后，运行 `.\gradlew.bat exportAppleIcon`，把生成的 AppIcon.png 与原图标一同提交。

## iPhone 模拟器实测

以下为 1.0.1 的模拟器截图，使用独立的演示账本。[查看对应构建](https://github.com/rrrjqy66/shipan/actions/runs/50809263352)

| 初始设置 | 大盘 | 行情 |
| --- | --- | --- |
| ![初始设置](ios/first.png) | ![大盘](ios/0.png) | ![行情](ios/1.png) |

| 记一餐 | 复盘 | 我的 |
| --- | --- | --- |
| ![记餐](ios/2.png) | ![复盘](ios/3.png) | ![我的](ios/4.png) |

## 下载与安装

| 产物 | 用途 |
| --- | --- |
| `Shipan-Android-debug` | GitHub 临时调试签名的 APK，适合测试机。与已发布版本的签名可能不同，请勿为安装它卸载有数据的旧版。 |
| `Shipan-iOS-simulator` | Apple Silicon Mac 上的模拟器应用和 Kotlin 测试报告。 |
| `Shipan-iPhone-screens` | 首次启动和五个主页面的截图。Windows 可以直接查看 PNG。 |

在原安卓签名电脑上，运行 `.\gradlew.bat -PinternalSigning=true :shared:testAndroidHostTest :app:assembleRelease`。生成的 `app/build/outputs/apk/release/app-release.apk` 延续早期内测签名，只用于内部升级。正式商店分发应单独管理发布签名。切勿把密钥库、签名证书、API Key 或真实账本提交到公开仓库。

iOS 模拟器应用不能安装到 iPhone。用 Apple Silicon Mac 调试时先安装 Xcode、iOS 模拟器运行时、JDK 17、Android SDK 36 和 XcodeGen，并设置 `ANDROID_HOME` 或 `local.properties`。在仓库根目录执行以下命令。

```bash
cd iosApp
xcodegen generate
open Shipan.xcodeproj
```

选中 Shipan 和 iPhone 模拟器，点 Run。项目按 `project.yml` 生成，工程设置应改在该文件中。Xcode 的构建阶段会自动调用 Gradle 编译共享框架。如需复现云端截图流程，在仓库根目录运行以下命令。

```bash
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64 :shared:compileKotlinIosArm64 :shared:iosSimulatorArm64Test
bash iosApp/simulator.sh
```

真机调试还要在 Xcode 的 Signing & Capabilities 选择自己的 Team，使用该团队可用的 Bundle ID，连接已授权的 iPhone 后运行。通过 TestFlight 分发需要开发者团队、App Store Connect 应用记录和有效签名。当前自动化只做无签名模拟器构建，不会申请证书或发布应用。

## 换手机与版本回归

两端使用同一套算分和备份规则，账本保存在各自设备上。要换手机，先在旧机的「我的 → 账本备份」导出 JSON，在新设备完成初始设置，切到同类账本，导入并确认替换。导入前备份新机原有记录。备份为明文，包含体重、餐食、运动与计划，不含账户密钥、个人资料或看盘偏好。两个设备不会自动互相覆盖。

发布前在真实设备上核对首次建档、记一餐、修改份量、收盘、重启、跨端导入与导出。另测相机、相册、语音权限和拒绝权限后的回退。AI 请求需用户确认，使用个人密钥的服务联调不在公开 CI 中执行。模拟器截图采用隔离的演示数据，只能验证指定页面能启动，无法替代真机交互测试。
