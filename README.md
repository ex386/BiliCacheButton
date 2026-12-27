# BiliCacheButton

LSPosed 模块：让哔哩哔哩 **tv.danmaku.bili 7.52.0** 播放页强制显示「缓存」按钮。

- 作用域只勾选 `tv.danmaku.bili`
- 无设置界面
- Hook 失败只打日志，不影响目标应用

## 构建

推到 GitHub 后由 Actions 自动产出 APK（Artifacts → `BiliCacheButton-apk`）。
本地构建：`gradle assembleRelease`

## 日志过滤

```
adb logcat -s BiliCacheBTN
```
或 LSPosed 管理器 → 日志 → 搜 `BiliCacheBTN`
