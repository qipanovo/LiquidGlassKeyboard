# 液态玻璃键盘（基础项目）

这是一个可导入 Android Studio / GitHub Actions 的 Android 输入法项目起点。

## 当前包含
- Android 输入法服务（IME）
- 玻璃质感渐变背景、边缘高光和半透明按键
- QWERTY 英文按键、空格、删除、回车
- 设置页面：透明度与键盘高度档位

## 重要说明
此版本是可继续开发的基础原型，不是完整中文拼音输入法：尚未集成拼音词库、候选词联想、滑动输入、主题选择等功能。设置中的高度目前保存档位，后续需要接入键盘布局尺寸。

## 云端编译
仓库内 `.github/workflows/build.yml` 会在推送代码后自动构建 Debug APK。构建产物可在 GitHub Actions 对应运行记录的 Artifacts 下载。
