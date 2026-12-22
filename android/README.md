# 旅分享 Android

在 Android Studio 打开本目录。应用使用独立包名 `com.jiawa.lyw.mobile`，支持 Android 8.0 及以上，需使用较新的 Android System WebView。APK 内含页面、图片、字体样式和脚本。手机无需微信或电脑上的开发服务。

## 构建

在仓库根目录准备 web 的锁定依赖（`npm ci --prefix web`）。需要 Node.js、JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0。Windows 下可使用 PowerShell 7.3 及以上直接构建调试包。

```powershell
pwsh -File ./android/build-debug.ps1
node --test ./android/tests/mobile.cjs
```

脚本使用 ANDROID_HOME、ANDROID_SDK_ROOT 或本机默认 SDK 目录。生成的 APK 位于 `app/build/outputs/apk/debug/lyw-debug.apk`，仅用于调试。构建目录内的调试签名随清理构建目录失效。不要用调试签名发布应用。也可用 Android Studio 的 Gradle 构建。

## 页面与数据

注册或找回密码后，请复制邮件中的一次性码，在验证邮箱或设置新密码页面粘贴。如果收到的是链接，请长按复制完整链接。应用仅提取对应操作的令牌，不打开邮件网址。请勿转发邮件或分享一次性码。

- [编译器](src/build.cjs) 在构建期间读取 [移动端页面](../miniprogram/app.json) 和同目录的模板、样式、接口与交互逻辑。修改后重新构建。9 个基础页面按路由参数复用。运行时使用 APK 中的 Vue 和本地 WebView，系统选图、分享、网络和地图跳转由 [MainActivity](app/src/main/java/com/jiawa/lyw/mobile/MainActivity.java) 处理。
- [接口地址](../miniprogram/config.js) 提供服务器和路径。安卓构建时派生同一服务器的 HTTPS 地址。只允许指定的匿名公开读取和公开图片使用 HTTP。带会话的请求、账号与写入操作使用 HTTPS，失败时不会切到 HTTP。会话仅在内存保存。
- [调试包网络策略](app/src/debug/res/xml/network_security_config.xml) 仅对登记的 IP 信任 [服务器公钥证书](app/src/debug/res/raw/lyw_server.crt)。证书到期前或服务器换证时需要同步更新并重建调试包。私钥只留在服务器。正式包禁用明文流量，发布前须切换为系统信任的 HTTPS 地址。
- 地图页按坐标展示地点分布，箭头打开系统地图。当前没有内嵌街道底图。分享使用系统文本分享，选图支持 JPEG、PNG、WebP，单张不超过 8 MB。
- [共享页面测试](../miniprogram/tests/pages.test.js) 使用隔离的请求替身。安卓的 DOM 测试检查打包后的导航和数据渲染，不能覆盖原生系统权限、文件选择器、网络栈和手势返回。真机验收时应核对顶部安全区、首页到详情、图片预览、系统返回，以及账号页的 HTTP 限制。
