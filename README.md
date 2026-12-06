# HyperFCMLive (OS3/OS4 适配版)

一句话介绍：**修复澎湃系统对谷歌推送（FCM/GMS）的广播与冻结限制，并内置「一键注册微信 FCM」工具的 LSPosed 模块。**

> **项目来源声明**：本项目原本由 [Howard20181/HyperOS_FCM_Live](https://github.com/Howard20181/HyperOS_FCM_Live) 项目发展而来——本仓库是在其基础上进行**适配**并**添加额外功能**的分支版本，原作者为 Howard20181，License 沿用 GPL-3.0。所有核心思路与大部分代码来自原项目，在此致谢。
>
> **版本适配范围**：原项目本应兼容 **HyperOS 1.0 ~ 3.0**；本适配版**额外适配了 HyperOS 4.x**（`triggerGMSLimitAction` 无参新链路、`ListAppsManager` 静态字段重命名、PowerKeeper 重构等），并**新增了对微信单独一键注册 FCM 的功能**。同一 APK 运行时自动探测系统版本，OS1–OS3 走原有逻辑，OS4 走新适配逻辑。

## 功能

- **解除澎湃对 GMS 推送的系统级限制**（`system_server` + `powerkeeper` 双侧 hook）
  - 放行 GCM/FCM 相关广播（`GCM_RECONNECT`、`HEARTBEAT_ALARM` 等），不再被冻结延迟
  - 阻断 `triggerGMSLimitAction` 快速冻结 GMS，GMS 不再被限速/断网
  - GMS 移出系统黑名单、断网黑名单，加入 Doze 白名单
  - 推送广播自动补 `FLAG_INCLUDE_STOPPED_PACKAGES` 并临时加入电源豁免
- **自适应 HyperOS 1.0 ~ 4.x**（同一 APK，运行时探测）
  - OS1–OS3：原项目本应兼容的范围，走原有 hook 逻辑
  - OS4：**本版额外适配**——`triggerGMSLimitAction` 无参新链路、`ListAppsManager` 静态字段重命名均已适配
  - PowerKeeper 旧 API（`initGmsChain` 等）存在才 hook，缺失时静默跳过
- **一键注册微信 FCM**（**本版新增功能**，桌面图标打开）
- **应用内检查更新**（**本版新增功能**）：读取 GitHub 最新 Release 比对版本，发现新版弹窗提示并可跳转下载；直连失败自动回退 **gh-proxy.com 镜像**，国内网络可用
  - 开关弹窗说明注册成功后的省电配置 → 自动清理旧 token → 重启微信 → 轮询注册结果
  - 注册成功后无需自启动，省电策略设为「智能限制后台运行」即可收到推送

## 安装

1. 需要 Root + LSPosed（KernelSU 可用 ZygiskNext + LSPosed）
2. 安装 `HyperFCMLive-<版本>.apk`
3. LSPosed 中启用模块，作用域勾选 **system** 和 **com.miui.powerkeeper**
4. 重启设备

## 已知适配设备

| 设备 | 系统 | 适配情况 |
|---|---|---|
| Redmi K Pad 2 | HyperOS 4.0.4.0 / Android 17 | 本版额外适配（OS4 新链路） |
| Redmi K60 Ultra | HyperOS 3.0.305.0 / Android 16 | 原项目本应兼容范围 |
| 其他 OS1 ~ OS3 机型 | — | 原项目已兼容 |

## 使用示例：一键注册微信 FCM

前提：微信已登录，网络可直连 `mtalk.google.com`（无需代理）。

> **关于国内版与 Play 版微信**：国内版微信也内置 FCM 通道（`com.tencent.mm.plugin.fcm`），实测在部分设备/版本上（如 8.0.80 / appVersion 3220）**可以成功注册并下发 token，但能否注册成功、注册后推送是否稳定不确定，以实测为准**——本工具检测到 `|T|` 条目即为成功。若国内版注册失败，**建议改用 Google Play 版微信**（Play 商店安装）：Play 版对 FCM 的支持更完整、更稳定。

1. 打开桌面图标「修复澎湃系统谷歌推送重连」
2. 打开 **一键注册微信 FCM** 开关，阅读弹窗提示后确认
3. 等待自动完成（约 25 秒），弹出「注册成功」即完成
4. 微信应用信息中把省电策略改为 **智能限制后台运行**，无需自启动

手动验证注册成功（需 root）：

```bash
grep '|T|' /data/data/com.tencent.mm/shared_prefs/com.google.android.gms.appid.xml
```

有 `|T|` 条目即注册成功；失效（约每月一次）时重复第 2 步即可。

## 目录结构

```
HyperFCMLive/
├── HyperFCMLive/                  # 主模块
│   └── src/main/
│       ├── java/.../fcmlive/
│       │   ├── Hooker.java        # 全部 Xposed hook（系统框架 + powerkeeper 双侧）
│       │   ├── RegisterActivity.java  # 一键注册微信 FCM 界面
│       │   └── Utils.java
│       ├── res/values*/           # 模块名称与描述
│       ├── resources/META-INF/xposed/  # module.prop / scope.list
│       └── AndroidManifest.xml
├── hiddenapi/                     # 隐藏 API 桥接（bridge/stubs）
├── build.gradle / settings.gradle  # AGP 9.2.1 + Gradle 9.6.0
└── .github/workflows/android.yml   # CI 构建
```

## 构建

```bash
./gradlew assembleRelease
```

需要 JDK 21、Android SDK Platform 37、build-tools 37。

## License

GPL-3.0（继承上游 [Howard20181/HyperOS_FCM_Live](https://github.com/Howard20181/HyperOS_FCM_Live)）
