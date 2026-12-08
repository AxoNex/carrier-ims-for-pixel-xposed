<div align="center">
  <img src="assets/icon.svg" width="112" alt="carrier-ims-for-pixel-xposed">
  <h1>Carrier IMS for Pixel (Xposed)</h1>
  <p>For Pixel (Tensor) devices running Android 16+, this module takes over Pixel carrier configuration reading via Xposed, enables VoLTE/VoNR/VoWiFi/5G and supplementary services with one tap, and automatically maintains IMS registration</p>

  [![GitHub Actions Workflow Status](https://img.shields.io/github/actions/workflow/status/AxoNex/carrier-ims-for-pixel-xposed/canary.yml)](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/actions/workflows/canary.yml)
  [![Release](https://img.shields.io/github/v/release/AxoNex/carrier-ims-for-pixel-xposed)](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/releases)
  [![License](https://img.shields.io/github/license/AxoNex/carrier-ims-for-pixel-xposed)](LICENSE)
  ![Platform](https://img.shields.io/badge/Platform-Android_16+-yellow)
  ![Device](https://img.shields.io/badge/Device-Pixel_(Tensor)-blue)
  [![Requires](https://img.shields.io/badge/Requires-Vector_2.2+-orange)](https://github.com/JingMatrix/Vector)

  [中文](README.md) · English
</div>

This project uses [libxposed API](https://github.com/libxposed/api) hooks to customize IMS configuration and monitor the corresponding status, and uses [MiuiX](https://github.com/compose-miuix-ui/miuix) Jetpack Compose components to build an easy-to-use app interface.

## Key Features
- **Quick IMS configuration**: Supports one-tap enabling of VoLTE/VoNR/ViLTE/VoWiFi, and unlocks cross-SIM calling and UT supplementary services
- **Remove 5G restrictions**: Supports enabling 5G NR (NSA/SA) and 5G signal threshold rearrangement
- **Custom icon display**: Changes the LTE label to 4G and displays 5GA/5G+ icons
- **Network connectivity fixes**: Replaces network validation probe URLs to avoid false "network limited" reports
- **Automatic maintenance**: Supports periodic background IMS checks and automatic re-registration

## Key Advantages
- **Configuration persistence**: Uses libxposed hooks to intercept system service configuration reads. Even on newer Android versions, configurations remain effective after reboot, OTA, and updates.
- **Takes effect earlier and covers more**: Hook injection occurs before IMS service initialization, so custom configurations behave close to native.
- **Automation**: Settings take effect live, registration failures are automatically repaired, and background monitoring does not depend on the app being open.

## Quick Start
1. Install the latest [Vector](https://github.com/JingMatrix/Vector) / LSPosed
2. Download the latest APK from [Releases](https://github.com/AxoNex/carrier-ims-for-pixel-xposed/releases) and install it
3. Activate the module in the Vector / LSPosed manager
4. Reboot the device
5. Open the app and adjust configuration items as needed

## Scope
- Devices: Pixel Tensor platform (Pixel 6/7/8/9/10, Fold, Tablet)
- System: Android 16 and above (Android 17 recommended)
- Languages: Simplified Chinese / English

## How It Works and Building
See [PROJECT.md](PROJECT.md)

## License
This project is licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). The full legal text is available in the [`LICENSE`](LICENSE) file in the repository root.

## References
- [vvb2060/Ims](https://github.com/vvb2060/Ims): Source of feature design and key-value values (Shizuku write approach).
- [nku100/carrier-ims](https://github.com/nku100/carrier-ims): libxposed read-side interception approach and CarrierConfigLoader entry point location.
- [libxposed/api](https://github.com/libxposed/api): API 102 module interface.
- [miuix](https://github.com/miuix-kotlin-multiplatform/miuix): Compose UI components and design specifications.