<div align="center">
  <img src="assets/icon.svg" width="112" alt="carrier-ims-for-pixel-xposed">
  <h1>Carrier IMS for Pixel (Xposed)</h1>
  <p>面向运行 Android 16+ 的 Pixel (Tensor) 设备，通过 Xposed 接管 Pixel 运营商配置读取，一键开启 VoLTE/VoNR/VoWiFi/5G 与补充服务，并自动维持 IMS 注册</p>

  [![GitHub Actions Workflow Status](https://img.shields.io/github/actions/workflow/status/AxoNex/carrier-ims-for-pixel-xposed/canary.yml)](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/actions/workflows/canary.yml)
  [![Release](https://img.shields.io/github/v/release/AxoNex/carrier-ims-for-pixel-xposed)](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/releases)
  [![License](https://img.shields.io/github/license/AxoNex/carrier-ims-for-pixel-xposed)](LICENSE)
  ![Platform](https://img.shields.io/badge/Platform-Android_16+-yellow)
  ![Device](https://img.shields.io/badge/Device-Pixel_(Tensor)-blue)
  [![Requires](https://img.shields.io/badge/Requires-Vector_2.2+-orange)](https://github.com/JingMatrix/Vector)

  中文 · [English](README.en.md)
</div>

本项目基于 [libxposed API](https://github.com/libxposed/api) hook 来实现 IMS 配置自定义和相应状态监测，并使用 [MiuiX](https://github.com/compose-miuix-ui/miuix) Jetpack Compose 组件构建易于使用的应用界面

## 主要功能
- **IMS 快速配置**：支持一键开启 VoLTE/VoNR/ViLTE/VoWiFi 功能，开放跨 SIM 通话与 UT 补充服务
- **解除 5G 限制**: 支持 5G NR（NSA/SA）开启、5G 信号阈值重排
- **自定义图标显示**: LTE 标签改为 4G、5GA/5G+ 图标显示
- **网络连接修复**: 替换网络验证探测 URL，避免误报"网络受限"
- **自动维护**: 支持开启后台 IMS 定期检查与自动重注册

## 主要优势
- **配置持久化**: 使用 libxposed hook 接管系统服务的配置读取。即使是在高版本 Android，重启、OTA、更新后配置依然生效。
- **生效更早、覆盖更全**: hook 注入早于 IMS 服务初始化，自定义配置效果接近原生
- **自动化**: 设置热生效、注册失败自动修复、后台监测不依赖 App 打开
- **灵活启停**: 相比挂载方式，配置加载更灵活且对系统本身的修改几乎为0。停用/卸载模块即可恢复原状

## 快速开始
1. 安装最新的 [Vector](https://github.com/JingMatrix/Vector) / LSPosed
2. 从 [Releases](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/releases) 下载最新版本 APK 并安装
3. 在 Vector / LSPosed 管理器激活模块
4. 重启设备
5. 打开 App 按需调整配置项目

## 适用范围
- 设备: Pixel Tensor 平台（Pixel 6/7/8/9/10、Fold、Tablet）
- 系统: Android 16 及以上（建议使用 Android 17）
- 语言：简体中文 / English

## 原理与构建
详见 [PROJECT.md](PROJECT.md)

## 许可证
本项目采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) 许可证，完整法律文本见仓库根目录的 [`LICENSE`](LICENSE)。

## 参考
- [vvb2060/Ims](https://github.com/vvb2060/Ims)：功能设计与键位取值来源（Shizuku 写入方案）。
- [nku100/carrier-ims](https://github.com/nku100/carrier-ims)：libxposed 读取侧接管方案与 `CarrierConfigLoader` 入口定位。
- [libxposed/api](https://github.com/libxposed/api)：API 102 模块接口。
- [miuix](https://github.com/miuix-kotlin-multiplatform/miuix)：Compose UI 组件与设计规范。