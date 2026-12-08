# Carrier IMS for Pixel (xposed)

面向运行 Android 17 的 Pixel 设备的运营商配置接管模块，基于 [libxposed API 102](https://github.com/libxposed/api) 开发，UI 使用 [miuix](https://github.com/compose-miuix-ui/miuix) Compose 组件。代码仓库：<https://github.com/AxoNex/carrier-ims-for-pixel-xposed>。

## 为什么不用 Shizuku 方案

`carrier-ims-for-pixel-master`（Shizuku 版）通过 `CarrierConfigManager.overrideConfig()` 写入覆写值，依赖 `MODIFY_PHONE_STATE`。Pixel 的 `CarrierConfigLoader` 额外校验 `isSystemApp()` 与 `isSdkSandboxUidInternal()`，Android 17 上只允许 `persistent = false` 的覆写，因此：

- 覆写只在本次开机内有效，重启即丢；
- 系统更新 / 电话应用更新后常常被清空；
- 需要常驻 Shizuku 与一次性的 shell 授权。

本模块改成**接管读取**：在 `com.android.phone` 进程内 hook `CarrierConfigLoader` 唯一的那条读取汇聚路径 `getConfigForSubIdWithFeature`，在返回给调用方之前把覆写键合并进 `PersistableBundle`。因此不需要任何运行时权限、不落盘、重启与更新后自动生效——只要模块本身仍被框架加载。

## 实现原理

```
UI 进程（也是模块 APK）                 被注入进程
┌──────────────────────────┐            ┌────────────────────────────────────────────┐
│ SettingsStore            │            │ CarrierImsModule (java_init.list 入口)      │
│  本地 SharedPreferences  │            │  ├─ RemoteConfig                            │
│  XposedService           │──remote──▶ │  │   getRemotePreferences("carrier_ims")    │
│  (getRemotePreferences)  │  prefs     │  │   + OnSharedPreferenceChangeListener     │
│  XposedServiceHelper     │            │  ├─ CarrierConfigHook  (carrier config 读取)│
│  .OnServiceListener      │◀─binder─── │  └─ SettingsGlobalHook (强制门户探测 URL)   │
└──────────────────────────┘            └────────────────────────────────────────────┘
```

配置通道用 libxposed 官方的**远程偏好设置**（Remote Preferences）：

- `io.github.libxposed:service:102.0.0` 依赖会把导出的 `XposedProvider`（authority `${applicationId}.XposedService`）merge 进本 App 的 manifest；
- UI 进程 `XposedServiceHelper.registerListener` 拿到 `XposedService` 后 `getRemotePreferences("carrier_ims").edit()` 写入，框架 daemon 负责持久化并把增量推给所有已 hook 进程；
- 被 hook 进程在 `onModuleLoaded` 里取一次 `getRemotePreferences(...)`（**只读活视图**），注册 `OnSharedPreferenceChangeListener`，配置一变立刻生效，不需要重启也不需要额外 IPC；
- 本地 SharedPreferences 只是离线镜像：UI 未连上框架时仍可编辑，连上后按 `version` 决定"以远端为准"还是"推送本地"。
- 运行时守卫：`module.apiVersion >= 102` 且 `frameworkProperties & PROP_CAP_REMOTE != 0` 才使用远程偏好；否则退回内置默认值。

1. 入口类 `dev.axonex.carrierims.xposed.CarrierImsModule` 由 `META-INF/xposed/java_init.list` 声明。
2. hook 在 **`onPackageLoaded`**（目标应用 `Application.onCreate()` 之前）按包名安装，`onPackageReady` 只作为老框架的兜底：
   - `com.android.phone`：只 hook `CarrierConfigLoader.getConfigForSubIdWithFeature` 一个方法（`getConfigForSubId` 与 `getConfigSubsetForSubIdWithFeature` 都委托给它），优先级 `PRIORITY_HIGHEST`，异常模式 `PROTECTIVE`。放早的原因：`PhoneApp.onCreate()` 会在启动时决定 VoLTE/VoNR 是否可用、IMS 栈会读一次配置；等 `onPackageReady` 再装，IMS 那次判定已经用旧值做完了。
   - `com.android.networkstack`（Pixel 上是 GMS 变体 `com.google.android.networkstack`）：`com.android.server.connectivity.NetworkMonitor$Dependencies.getSetting(Context, String, String)`、`Settings.Global.getString` / `getStringForUser`、`ConnectivitySettingsManager.getCaptivePortalHttpUrl`。AOSP 14–17 的探测 URL 就是在 NetworkStack 进程里由 `NetworkMonitor` 构造时经 `Dependencies.getSetting` 读出来的，system_server 只在外层 `ConnectivityManager.getCaptivePortalServerUrl()` 时读一次；system_server 里也装同一套 hook 作为兜底（覆盖 legacy 调用与直接读 `Settings.Global` 的 OEM 分支）。
3. `intercept` 中先 `proceed()` 拿到系统自己算好的 bundle，再按用户配置 `putAll` 覆写键。改动只发生在这份"每次调用新建"的合并结果上，不会写进 `CarrierConfigLoader` 的缓存，所以关掉开关后系统立刻恢复原值。
4. 覆写值来自框架的远程偏好设置（见上方架构图）；`RemoteConfig` 在 `onModuleLoaded` 时绑定一次，并注册 `OnSharedPreferenceChangeListener` 让解码快照失效，读取失败时沿用内置默认值。
5. 首屏状态卡通过 `XposedService` 的 `getFrameworkProperties()` / `getScope()` / `getRunningTargets()` 展示框架是否连上、作用域是否包含 `com.android.phone`、哪些进程已被注入，用来区分"没加载"和"没问题"。
6. 部分运营商的第二层拦截在 `ProvisioningManager` 的 VoIMS opt-in 标志上，`ImsProvisioning` 会反射读取、写入并回读校验（按 subId 去重，最多 10 次尝试，由后续配置读取驱动重试）。
7. 配置变化后通过 `notifyConfigChangedForSubId`（不可用时回退 `CARRIER_CONFIG_CHANGED` 广播）触发电话栈重新加载。

## 功能与覆写键

| 功能 | 关键 carrier config 键 |
| --- | --- |
| VoLTE（4G 语音） | `carrier_volte_available_bool`、`editable_enhanced_4g_lte_bool`、`hide_enhanced_4g_lte_bool`、`hide_lte_plus_data_icon_bool` + `ProvisioningManager` VoIMS opt-in |
| ViLTE（视频通话） | `carrier_vt_available_bool` |
| VoWiFi（Wi-Fi 通话） | `carrier_wfc_ims_available_bool`、`carrier_wfc_supports_wifi_only_bool`、`editable_wfc_mode_bool`、`editable_wfc_roaming_mode_bool`、`show_wifi_calling_icon_in_status_bar_bool`、`wfc_spn_format_idx_int` |
| VoNR（5G 语音） | `vonr_enabled_bool`、`vonr_setting_visibility_bool` |
| 5G NR（NSA/SA） | `carrier_nr_availabilities_int_array = [NSA, SA]` |
| 5G 信号强度 | `5g_nr_ssrsrp_thresholds_int_array`（默认 `-128/-118/-108/-98`，UI 可逐档调整） |
| 5GA / 5G+ 图标 | `nr_advanced_threshold_bandwidth_khz_int`、`include_lte_for_nr_advanced_threshold_bandwidth_bool`、`additional_nr_advanced_bands_int_array`、`5g_icon_configuration_string`、`nr_advanced_capable_pco_id_int` |
| LTE 显示为 4G | `show_4g_for_lte_data_icon_bool` |
| 跨 SIM 通话 | `carrier_cross_sim_ims_available_bool`、`enable_cross_sim_calling_on_opportunistic_data_bool` |
| UT 补充服务 | `carrier_supports_ss_over_ut_bool` |
| 网络验证修复 | 在 NetworkStack 进程内把 `captive_portal_http_url` / `captive_portal_https_url` 的读取结果替换为 `http://connectivitycheck.gstatic.cn/generate_204` 与 `https://www.google.cn/generate_204` |

网络验证的生效时机：`NetworkMonitor` 每个实例（即每条网络、每次开机/重连）构造时读一次 URL 并缓存，所以切换开关后需要重连 Wi-Fi/数据（或重启）才生效；模块本身无法强制触发重新验证。若某个 OEM 把 `config_captive_portal_https_url` 资源覆盖成非空值，资源优先级高于本 hook 的返回值，这是 AOSP 的既有行为。

5GA 相关键仅在「5G NR」与「5GA / 5G+ 图标」同时开启时写入，与参考项目的嵌套条件一致。

### 未包含的能力

以下功能参考项目通过**写入**接口实现（`TelephonyManager.setCarrierTestOverride`、写 `Settings.Global`），只接管读取无法等价覆盖，故本模块不含：

- 运营商名称 / SIM 国家码覆写（`CARRIER_NAME`、`COUNTRY_ISO`）；
- TikTok 无网络修复（把 SIM 国家码换成随机三位数字）；
- APN 与数据开关相关改动。

如需要，可以按同样的 hook 思路在读取侧实现（例如 `KEY_SIM_COUNTRY_ISO_OVERRIDE_STRING` 已经在读路径上），但会与参考项目的行为语义不同，需单独确认。

## UI

界面分两个页面，由底部 `NavigationBar` 全局切换：

- **首页（功能）**：不显示 App 名称，顶栏只有页面标题「功能」；内容自上而下为模块状态卡、`SmallTitle` 分组标题（IMS 通话 / 5G 网络 / 网络与服务）与其下的开关卡片，末尾是推送提示。
- **关于**：顶部居中显示 App 名称与 GitHub 仓库地址，下面是「开源许可」（所用库及协议，点击打开对应仓库）与「鸣谢」（参考项目及其对本项目的启发，点击打开仓库）；两个板块只保留标题，不写说明文案。
- 阈值编辑页是首页的二级页面，从「信号阈值」一行进入，返回键/导航图标回到首页。

- miuix 组件 + `ThemeController`：Android 12+ 走 `MonetSystem`（跟随壁纸取色），更低版本回退到 miuix 默认配色。
- 排版遵循库自身的节奏：`SmallTitle` 分组标题、12dp 页边距、`Card` 16dp 圆角、行内 16dp padding、`HorizontalDivider` 0.75dp；底部导航用 `NavigationBar` + `NavigationBarItem`（`MiuixIcons.Symbol` 转 `ImageVector`）。
- 阈值编辑页用 4 个 `SliderPreference`（-140 ~ -44 dBm，1 dBm 步进），松手才写盘；超出区间或破坏递增顺序时自动夹紧。
- 首页状态卡展示框架名、版本、API、作用域与已注入进程，用于确认模块确实被加载（Xposed 未启用/作用域选错时框架不会报错）。

## 构建

要求：JDK 21、Android SDK Platform 37.2（`android { compileSdk = 37; compileSdkMinor = 2 }` 会解析到 `platforms/android-37.2`）、build-tools 37.0.0。

工具链固定为 **AGP 9.4.0 + Gradle 9.7.1**。原因是 miuix 0.9.5-rc05 依赖 Compose Multiplatform 1.13.0，后者依赖的 `androidx.compose.*:1.13.0` / `androidx.core:1.19.1` / `androidx.lifecycle:2.11.1` 在 AAR 元数据里写死了 `android-gradle-plugin >= 9.1.0`，AGP 8.x 会直接报 `checkDebugAarMetadata` 失败。AGP 9 起内建 Kotlin，不要再 apply `org.jetbrains.kotlin.android`（会与内置扩展重名），Kotlin 版本由 `org.jetbrains.kotlin.plugin.compose` 插件对齐。

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
$env:GRADLE_USER_HOME = "C:\path\to\gradle-home"   # 必须是绝对路径（可选）
.\gradlew.bat :app:assembleDebug
```

`settings.gradle.kts` 会优先使用阿里云镜像（`maven.aliyun.com/repository/{google,public,gradle-plugin}`），本机直连 Maven Central 时单个 POM 需要数秒且连接易被中断，首次构建用镜像可显著加速。产物：`app/build/outputs/apk/debug/app-debug.apk`。

环境注意：若 `$env:GRADLE_USER_HOME` 指向的系统缓存不可写（缺少完整的 9.7.1 发行版时，wrapper 在创建 `gradle-9.7.1-bin.zip.lck` 阶段会失败并提示拒绝访问），构建前改用工作区里的共享缓存：

```powershell
$env:GRADLE_USER_HOME = "<workspace>/.build-env/gradle-home"
.\gradlew.bat :app:assembleDebug :app:assembleRelease --no-daemon
```

构建工具链：AGP 9.4.0 + Gradle 9.7.1 + JDK 21，`compileSdk = 37` 且 `compileSdkMinor = 2`——miuix 带入的 Compose 1.13 在 AAR metadata 里硬性要求 compileSdk 37.2，低于此值 `checkDebugAarMetadata` 会直接失败，因此不能用 AGP 8.x。

代码改完直接提交即可，**不要求**每次改动都提升版本号或立刻构建 APK。需要交付 APK、发版或要区分设备上装的是哪一版时，再同时提升 `app/build.gradle.kts` 里的 `versionCode` 与 `versionName`（前者 +1，后者末位 +1）并构建；版本号是判断"设备上跑的是不是我刚构建的那一版"的唯一依据。

构建完成后应确认 Xposed 描述符确实进了 APK：

```powershell
python -c "import zipfile;print([n for n in zipfile.ZipFile('app/build/outputs/apk/debug/app-debug.apk').namelist() if n.startswith('META-INF/xposed')])"
```

签名：debug 构建使用仓库内的 `app/debug.keystore`（默认 `androiddebugkey`，口令 `android`），避免依赖工作区外的 `~/.android/debug.keystore`；该文件不纳入版本控制，缺失时用下面命令重建：

```powershell
keytool -genkeypair -keystore app/debug.keystore -storepass android -keypass android `
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

存在 `keystore.properties` 时则读取 `storeFile` / `storePassword` / `keyAlias` / `keyPassword`，否则 release 构建回退到 debug 签名（便于直接安装），发布前需确认签名者。

## 安装与验证

1. 设备需已安装支持 libxposed API 102 的框架（Vector 2.2+ / LSPosed 等），并启用本模块。
2. 作用域勾选 `com.android.phone`、`com.android.networkstack`（Pixel 上通常显示为 `com.google.android.networkstack`）。
3. 重启一次（`java_init.list` 只在进程启动时读取）。
4. 打开 App：状态卡应显示"已连接框架"、框架名/版本/API、作用域与已注入进程；此时改动开关会写入框架远程偏好设置，电话栈下一次读取 carrier config 时立即采用新值。
5. 若界面显示"未连接框架"，说明模块未被框架加载（未启用 / 作用域缺失 / 框架不支持 API 102），此时开关只保存在本地，不会推送到注入侧。

命令行验证（需要 root 或 shell 身份）：

```bash
# 模块日志
adb logcat -s CarrierImsX

# 注意：dumpsys carrier_config 看到的是 CarrierConfigLoader 的缓存值，不会显示 hook 合并后的结果
```

注意：App 里只显示模块状态与开关；Xposed 管理器（Vector / LSPosed）需支持 API 102 才会出现"模块已连接"。如果状态卡显示"未连接框架"，说明 App 没被框架识别为模块或框架版本过低。

### 更新 App 之后要不要重启

| 改动内容 | 是否生效 | 说明 |
| --- | --- | --- |
| 只改开关 / 阈值 | 立即生效 | 配置走远程偏好设置，注入侧有 `OnSharedPreferenceChangeListener`；IMS 能力类开关（VoLTE/ViLTE/VoWiFi/VoNR/跨 SIM/UT）会额外触发一次 IMS 重启，见下 |
| 改界面、文案、页面结构 | 重装 APK 即可 | 与注入侧无关，不碰任何已 hook 进程 |
| 改 `xposed/` 下的 hook 代码 | 走热重载，无需重启 | 模块声明了 `autoHotReload=true`，新代码在目标进程里通过 `onHotReloaded` 接管旧 hook 句柄 |

### IMS 注册的自动重启（kick）

改配置只是让下一次读取返回新值，**不会**让 ImsStack 主动重新注册——它的状态机失败后只等外部触发源（IMS PDN 变化、SIM 开关、飞行模式、carrier config 变化）。`xposed/ImsRestarter.kt` 补上了这个触发：

- **开机路径**：`ImsProvisioning` 成功写入 VoIMS opt-in 后 1.5 秒，对每个有卡的 slot kick 一次；
- **设置路径**：远程偏好变化且翻转了 `Feature.affectsIms` 的开关时，防抖 2.5 秒后 kick 一次；
- kick 优先反射调用 `ImsManager.updateImsServiceConfig(context, phoneId, true)`，该方法不存在或失败时退回 `ITelephony.resetIms(slot)`（与原项目磁贴同一入口）。Android 17 上实测 `updateImsServiceConfig` 不可达，成功路径总是 `resetIms(com.android.internal.telephony.ITelephony)`；
- 全局限频 5 秒一次；kick 之后 30 秒内的掉线采样不会触发看门狗，避免"kick → 瞬时掉线 → 再 kick"的抖动；
- 失败只记 `ims-kick(...)` 日志与诊断事件，不重试、不断数据。

日志里能看到的形态：`ims-kick(provisioning subId=4) phoneId=0: resetIms(com.android.internal.telephony.ITelephony)`。

### IMS 注册监测与状态显示

`xposed/ImsMonitor.kt` 在 `com.android.phone` 里每 15 秒采样一次每个活跃订阅的注册状态（启动 4 秒后首采），独立守护线程，只读，不经过 carrier config 读取路径。探测按候选顺序反射 `TelephonyManager.isImsRegistered(subId)` → 无参版本 → `PhoneFactory.getPhone(slot).isImsRegistered()`，命中后记住可用策略，全部失败就如实报 `unknown`。

- **状态显示**：采样结果通过广播（`DiagChannel.ACTION`，`type=status`）发给 App，首页显示 `IMS 注册：SIM1 已注册 · 更新于 08:12`；打开首页时通过 `status.ping` 请求一次即时采样，不必等下一个轮询周期。不用 ContentProvider 是因为 `com.android.phone` 的 uid 不属于本模块包，provider 调用会被 ActivityManager 以调用方包名不匹配拒绝；不用远程偏好是因为注入侧对它只有读权限。
- **广播鉴权**：广播是导出的，任何应用都能伪造。App 首次启动生成一个随机 token（存私有存储），经远程偏好 `status.token` 交给注入侧；注入侧在每个包里回带该 token，App 只接受匹配的包。token 在框架数据库里持久化，重启后注入侧先读到旧 token，因此重启早期的诊断也能被接受。
- **看门狗（开关 `IMS 注册监测`，默认开）**：某张卡从「已注册」掉到「未注册」时触发一次重新注册，60 秒内最多一次（复用 `ImsRestarter` 的 kick 入口）；开机首次注册仍交给 provisioning kick，两路不竞争。
- 日志形态：`ims-monitor: registration lost on slot(s) 0, asking the IMS stack to register again`；同时写入诊断事件 `ims-monitor`。

**注册监测与界面无关**：轮询、看门狗与 kick 全都在 `com.android.phone` 里运行，App 有没有打开都照常工作；App 只决定"能不能看到状态"。关闭首页或杀掉 App 只影响状态行显示，不影响后台的监测与自动重新注册。

**预期时序**：电话进程启动后约 4 秒出现首次采样，之后每 15 秒一次；只有状态变化或打开首页时才会发送新的状态广播（稳定时界面不会每 15 秒抖动）。超过一分钟仍显示「等待首次采样」时，先确认管理器日志里出现 `ims-monitor started`，再确认打开首页时 App 进程在前台（广播只在接收方进程存活时送达）。

热重载由框架驱动，模块侧做了三件事：

1. `module.prop` 里 `autoHotReload=true`（API 102 起支持），App 升级时框架自动触发，也可以用管理器的"重载"或 `XposedService.hotReloadModule(target, extras, callback)` 手动触发；
2. 旧代码的 `onHotReloading` 返回 `true` 之前，会停掉模块自己的线程（IMS provisioning 与 IMS restarter 的调度器）并注销远程偏好设置的监听器 —— 框架约定：返回 `true` 就等于声明"这一代可以退场"，旧代码不能再持有线程、JNI 引用或系统对象里的模块回调；
3. 新代码的 `onHotReloaded` 拿到旧 hook 句柄列表（`getOldHookHandles()`），按 `executable.declaringClass` 分派给 `CarrierConfigHook` / `SettingsGlobalHook`，用 `HookHandle.replaceHook(...)` 原地替换成新逻辑；旧版本没 hook 到的入口点会补装，但**不会**把 hook 扩到本进程原来没管的类（避免热重载扩大作用域）。

前提是框架本身支持 API 102 的热重载（本模块要求 API 102；上游 LSPosed 1.9.2 只到 API 100，需要用 Vector 2.2+ 一类实现）。如果框架不支持，退回重启设备，或只重启电话进程（`adb shell su -c 'stop phone; start phone'` 一类，取决于 ROM）。系统 OTA 更新后模块本身不受影响，只要 Xposed 框架仍能加载本 APK。

## 诊断

> **为什么模块自己打的日志在管理器里看不到**：管理器日志不是 logcat，而是框架自己的
> `logcat` 尾读，且**按 tag 白名单过滤**。以 Vector 为例，`daemon/src/main/jni/logcat.cpp`
> 只把 `VectorContext`、`VectorLegacyBridge`、`VectorModuleManager`、`XSharedPreferences`
> 写进模块日志，verbose 文件再加 `Vector*`/`LSPosed*`/`LSPlant` 等前缀，其余 tag 一律丢弃。
> 模块原先用 `CarrierImsX` 打日志，所以管理器与 `cli log cat` 里只剩框架自己的行。
> 现在 `xposed/Trace.kt` 检测到框架是 Vector 时会改用 `VectorContext` 这个白名单 tag，
> 并给正文加 `carrierims:` 前缀；`adb logcat` 里则可用 `adb logcat -s CarrierImsX`（框架不是
> Vector 时的 tag）或直接 grep `carrierims:`。
> 要看原始 logcat：`su -c "logcat -d | grep carrierims"`。

管理器里能看到的日志只有模块生命周期那几行（`loaded into ...`、`package loaded ...`），
真正关键的那条——「一份被覆写的配置交还给了调用方」——写不进管理器日志页，也不一定能在
`adb logcat` 里读到。所以注入进程会把事件以广播（action `dev.axonex.carrierims.DIAG`）发给 App，
由 App 内部记录（带 token 校验）；广播只在 App 进程存活时送达，因此重启早期的少数事件可能缺失。
首页只展示 IMS 注册状态行，不再有诊断卡。

| 事件 | 含义 |
| --- | --- |
| `module-loaded` | 模块已注入该进程（附框架名/版本） |
| `hooks-installed` | hook 安装成功（`com.android.phone: 1 hook(s)`） |
| `hooks-installed-late` | 走了 `onPackageReady` 兜底，说明框架没有派发 `onPackageLoaded` |
| `override-applied` | **关键**：一次配置读取被覆写并返回（附 subId 与设置版本号） |

首页不再展示诊断卡的历史记录；需要排查时看启动日志（`adb logcat -s CarrierImsX` 或管理器日志）。

判读：能看到 `hooks-installed` 但始终没有 `override-applied`，说明 hook 装到了别处或目标进程
没再读过配置；两者都有但通话仍不通，则问题在 carrier config 能力位之外（IMS 栈自身），需要
继续向上接管。

## 版本号

同一个 `versionCode` / `versionName` 允许对应多次提交：日常改代码只提交，不需要提升版本号，也不需要每次构建 APK。

在**发版**（打 `v*` tag）或需要交付/区分特定 APK 时，再提升 `versionCode`（+1）与 `versionName`（末位 +1，格式 `X.Y.Z`），把版本号写进提交说明并同步更新 tag。管理器的"模块版本"、状态卡与诊断信息都以这两个字段为准；`release.yml` 会校验 tag 与 `versionName` 一致，`canary.yml` 会把版本号写进产物文件名。

构建不再做版本号门禁（原 `checkVersionBumped` 任务已移除），版本纪律只由发版流程和 CI 校验承担。

## CI 与发布

仓库自带三个 GitHub Actions 工作流（`.github/workflows/`）。SDK 使用托管 runner 自带的 Android SDK（通过 `cmdline-tools` 里的 `sdkmanager` 补装 `android-37.0`/`android-37.2`/`build-tools;37.0.0`），不使用第三方 SDK action——当前 SDK 仓库已移除它依赖的 `tools` 包。

| 工作流 | 触发 | 产物 |
| --- | --- | --- |
| `canary.yml` | 任意分支 push、PR、手动 | `carrier-ims-canary-<version>-<sha7>.apk`（release 密钥签名，保留 14 天） |
| `release.yml` | `v*` tag | GitHub Release，附 APK 与 `.sha256` |
| `init-keys.yml` | 手动（一次性） | 只输出证书元数据（SHA-256、别名、有效期），不显示任何口令 |

### 首次配置

**推荐：本地生成，直接提交到 Secrets**（密钥不经过 Actions）：

```bash
keytool -genkeypair -keystore release.keystore -storetype PKCS12 -alias axonex \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=AxoNex, OU=Carrier IMS for Pixel, O=AxoNex, L=Unknown, ST=Unknown, C=CN"
base64 -w0 release.keystore > release.keystore.b64

gh secret set ANDROID_KEYSTORE_BASE64 < release.keystore.b64
gh secret set ANDROID_KEYSTORE_PASSWORD   # 交互输入，可加 --body
gh secret set ANDROID_KEY_PASSWORD
gh secret set ANDROID_KEY_ALIAS           # 值：axonex
rm release.keystore release.keystore.b64  # 删除本地副本前先备份到密码管理器
```

Windows 下推荐直接运行仓库自带的脚本，一次完成 keystore、Base64 与四个 secret 的生成（口令由你输入，不回显、不进入命令行参数）：

```bat
scripts\init-signing-keys.cmd
:: 可选参数：--alias NAME、--validity DAYS、--out DIR
```

脚本依次校验口令（6–64 位，允许 `A-Z a-z 0-9` 与 `! @ # $ ^ & * _ - + = ? . / ~`）、生成 4096 位 PKCS12 keystore、打印证书 SHA-256 指纹，并写出 `secrets.txt`（四个 secret 的完整值，UTF-8 无 BOM）。把四个值粘进仓库 Secrets 后立即删除 `secrets.txt`，并把 `release.keystore` 备份到密码管理器。已存在 keystore 时脚本会拒绝覆盖；也可以用环境变量 `CARRIER_STORE_PASS` 预置口令跳过两次交互提示。

**备选：Actions → `Init Signing Keys`**（`mode=generate`）。CI 生成随机口令并直接写入 secrets，口令不会被打印，但也无法再取回；如果之后需要本地签名，只能重新生成密钥（已安装的 APK 将无法升级）。`mode=validate` 用来校验现有四个 secret 能否正确解码并签名，不修改任何内容。

密钥共四个：`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。工作流通过环境变量 `CARRIER_IMS_KEYSTORE` / `CARRIER_IMS_KEYSTORE_PASSWORD` / `CARRIER_IMS_KEY_ALIAS` / `CARRIER_IMS_KEY_PASSWORD` 消费它们；`app/build.gradle.kts` 在没有 `keystore.properties` 时读环境变量，因此 CI 不需要把密钥写进工作区。

### 密钥安全约束

- 运行摘要只展示证书 SHA-256、keystore SHA-256、别名、主体与有效期，**没有任何口令或 keystore 内容**；
- 脚本对每个敏感值先执行 `::add-mask::`，即使某处误打印也会被 GitHub 替换成 `***`；
- 临时 keystore 放在 `$RUNNER_TEMP`，结束时 `shred` 删除，且**不上传任何 artifact**；
- secrets 写入后值不可再读，CI 无法回显，仓库协作者也看不到；
- `workflow_dispatch` 的输入会保留在运行事件里（仓库协作者可见），因此**不要**把 keystore、口令或 PAT 当作输入提交；`generate` 模式只在你接受这一点（私有仓库 + 运行后立即删除记录）时使用。

### 发布流程

```bash
# 1. 提升版本号并提交
#    app/build.gradle.kts: versionCode +1, versionName 末位 +1
# 2. 打 tag 并推送
git tag v1.1.6
git push origin main --tags
```

`release.yml` 会先校验 tag（去掉 `v`）与 `versionName` 完全一致，不一致直接失败；随后用 release 密钥构建、生成变更日志并创建 Release。Release notes 的结构与参考模板一致：

- **模块信息**表：版本（versionName + versionCode）、APK 文件名、SHA-256、提交链接、签名方式、目标环境；
- **Changelog**：上一个 tag 到当前 tag 的全部提交，每条为 ``[`<短哈希>`](提交链接) <提交标题>``，从新到旧；
- **Full Changelog**：有上一个 tag 时是 `compare/<上一 tag>...<当前 tag>` 的对比链接，首个 Release 没有上一个 tag 时退化为 `/commits/<当前 tag>` 并按全部提交生成。

生成结果同时写入 Actions 运行摘要。tag 打错时删掉重打即可（`git tag -d v1.1.4 && git push origin :refs/tags/v1.1.4`）。

Canary 不需要 secret 之外的任何配置，但也**必须**配置好四个 secret，否则构建会在"Decode signing key"一步失败——这是刻意设计：canary 与正式版使用同一签名，canary 覆盖安装后不需要卸载。

注意：本仓库当前没有配置 remote；上述工作流要在推送 GitHub 之后才会运行。

## 目录结构

```
app/src/main/java/dev/axonex/carrierims/
├── CarrierImsApplication.kt        # 注册 XposedServiceHelper 监听、绑定 SettingsStore
├── settings/                       # 配置模型、远程偏好映射、SharedPreferences 镜像、阈值
├── ui/                             # miuix 界面（主题、主页、阈值页）
└── xposed/                         # 注入侧：入口、RemoteConfig、carrier config hook、设置读取 hook、IMS provisioning、IMS 重启与注册监测
app/src/main/resources/META-INF/xposed/
├── java_init.list                  # 入口类
├── module.prop                     # min/target API 102，staticScope，autoHotReload
└── scope.list                      # com.android.phone, com.android.networkstack, com.google.android.networkstack
```

## 参考

- [vvb2060/Ims](https://github.com/vvb2060/Ims)：功能设计与键位取值来源（Shizuku 写入方案）。
- [nku100/carrier-ims](https://github.com/nku100/carrier-ims)：libxposed 读取侧接管方案与 `CarrierConfigLoader` 入口定位。
- [libxposed/api](https://github.com/libxposed/api)：API 102 模块接口。
- [miuix](https://github.com/miuix-kotlin-multiplatform/miuix)：Compose UI 组件与设计规范。
