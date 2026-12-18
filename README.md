# MateBridge

![双向聊天示意图，安卓手机发送消息，Mac 上的 Codex 返回回复，内容为演示数据](docs/preview.png)

<sub>双向聊天示意图 · 对话为虚构示例。</sub>

用安卓手机查看和回复自己 Mac 上的 Codex 聊天。每台 Mac 首次启动都会生成独立的配对密钥，安卓 App 扫码后可以读取聊天记录、发送消息和附件、接收新回复，在已有项目中或以「不归入项目」方式新建聊天。

## 安装与配对

从 [GitHub Releases](https://github.com/xinge123496/MateBridge/releases/latest) 下载两个文件。

1. **Mac** 使用 Apple 芯片（M 系列），系统为 macOS 13 或更新版本。先在 Mac 上安装并登录带 Codex 的桌面 App，打开一次本地聊天。解压 `MateBridge-Mac-AppleSilicon-0.7.0.zip`，双击「安装并启动.command」。安装包自带 Python、依赖和外网连接程序，安装到当前用户的资源库，无需管理员密码。
2. **安卓手机** 安装 `MateBridge-Android-0.7.0.apk`（Android 8.0 及以上）。华为手机可在支持安卓应用的卓易通中安装。也可以扫 Mac 配对页面的第一个码下载 APK。
3. 在手机 App 里点「扫码连接」，扫 Mac 页面上的**第二个二维码**。Mac 保持联网、唤醒时，手机可以使用移动网络收发消息。要接收后台通知，按需允许 App 通知和后台运行。

Mac 安装包使用本地签名，未经 Apple 公证。系统如拦截打开，请先核对发布页的 SHA-256，然后按 macOS 的「隐私与安全性」提示决定是否打开。桌面 App 需提供兼容的本地聊天索引和 Codex app-server。模型与速率切换还依赖桌面端的中文菜单，部分聊天首次切换时会请求「Mac 对话模型设置」的辅助功能权限。

## 日常使用

- 「聊天」页展示置顶和全部聊天，全部聊天按最近回复排序。
- 手机发送新聊天的第一条消息时，Mac 会打开同一个聊天并接收消息。选择「不归入项目」的聊天在 Mac 的最近聊天中查看。
- 在「全部聊天」或项目中的聊天行向左滑，可以置顶、取消置顶或永久删除。置顶卡片上的「⋯」提供相同操作。永久删除会显示聊天标题并要求再次确认，确认后会删除 Mac 上的同一条聊天。如果 Codex 正占用该聊天，手机会提示在 Mac 关闭该聊天后重试。
- 「项目」页同步本机项目归属，支持手动归入项目的旧聊天和多个项目引用同一目录的情况。从项目页点「＋」会预选该项目，发出第一条消息时才创建聊天。
- 账号额度按接口实际返回的周期显示剩余百分比和重置倒计时。聊天详情支持查看状态、查看图片及打开常见附件。
- 当前版本使用 Cloudflare 临时隧道。只重新打开手机 App 可沿用连接，Mac 服务重启后网址可能变化。双击「打开配对页.command」，在手机齿轮菜单里扫新的第二个码。
- 已在使用桌面开发版的用户可沿用原来的 Mac 服务和配对流程。项目计数修复在 Mac 端生效。

## 数据与配对

配对码包含访问该 Mac 的密钥。请只用自己的手机扫描，妥善保管配对页面和截图。请求与回复使用设备配对密钥加密，经 HTTPS 隧道传输。GitHub 提供安装包下载。聊天内容、配对密钥和手机上传的附件保存在使用者自己的设备上；Codex 本身的模型调用沿用该用户的账号和服务。

公开版的数据和已安装的程序位于 `~/Library/Application Support/MateBridge`，其中包含私密的 `.pairing` 目录和「手机附件」。登录项为 `~/Library/LaunchAgents/io.github.matebridge.host.plist`，诊断日志为 `~/Library/Logs/MateBridge-Public.log`。桌面开发版目录中的配对信息、附件、数据库、日志和签名私钥也应仅在本机保管。

如需停用公开版自动启动，运行下面两行。配对信息和已上传的文件会保留。

```sh
launchctl bootout "gui/$(id -u)/io.github.matebridge.host"
mv "$HOME/Library/LaunchAgents/io.github.matebridge.host.plist" "$HOME/Library/Application Support/MateBridge/已停用的登录项.plist"
```

## 从源码构建

安卓构建使用 JDK 17、Android SDK Platform 35 和 Build Tools 35。设置 `JAVA_HOME`、`ANDROID_HOME` 后运行 `./build.sh`。首次构建会下载并校验 ZXing，在本机生成签名文件。自行构建的 APK 只能覆盖相同签名的版本。

在装有 Apple 命令行开发工具和 Python 3.11 或更新版本的 Apple 芯片 Mac 上，运行 `python3 macos/package.py` 制作 Mac 安装包。脚本从指定的上游版本获取依赖、校验 SHA-256 并生成可离线安装的 ZIP。两端成品位于 `dist/`。

第三方依赖的版本、上游下载地址和校验值见 `macos/dependencies.json`。许可说明位于 `third-party/` 和各依赖自带的许可证中。本项目由社区独立开发。
