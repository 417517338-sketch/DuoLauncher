# Changelog

## Unreleased — 二次开发基线（iDuo，基于上游 0.15.0-beta01）

- 包名与 `applicationId` 由 `com.jake.duolauncher` 改为 `com.mycompany.iduo`，源码目录与所有
  `package` / `import` 声明同步迁移。
- 默认界面语言改为简体中文：界面文案抽取为字符串资源，`res/values/strings.xml` 为中文默认资源、
  `res/values-en/strings.xml` 为英文；新增 `res/xml/locales_config.xml` 并在清单声明 `android:localeConfig`，
  `build.gradle.kts` 以 `resourceConfigurations` 限定 `zh` / `en`。
- Google / Discover 功能保留代码但默认关闭：新增 `LauncherState.discoverEnabled`（默认 `false`），
  设置面板提供开关。
- 按 MIT License 要求保留原作者版权与许可声明，新增 [NOTICE](NOTICE) 说明本次修改内容，并声明与
  Apple Inc. 无关联。

## 0.15.0-beta01

First public-beta preparation release. Tested scope and APK checksums accompany the release package.

- Add a skippable introduction for fresh installations and help through customization; existing layouts open directly.
- Improve recovery choices when Google Discover is unavailable.
- Show distinct Wi-Fi levels across the dot and three arcs.
- Preserve the current wallpaper when photo selection is canceled or fails, and improve interrupted preview recovery and temporary permission cleanup.
- Prepare optimized release builds, external signing, public-source export, and automated build checks.
- Add installation, update, permission, contribution, and compatibility documentation.

## 0.14.7

- Restore long-press pickup in scrollable Android widgets while preserving native vertical scrolling.

## 0.14.6

- Preserve the selected Home page or unfolded pair when returning from an app.

## 0.14.5

- Allow vertical scrolling inside native Android widgets.

## Earlier development

Home/All apps paging; right-side dock; overlapping unfolded pages and an unfolded-only workspace; native widgets and visual selection; cross-page dragging and temporary pages; work/personal profiles; Home folders; local wallpapers and daylight appearance; layout backup; Google search/Discover; long-press customization; and motion/recovery refinements.
