# Hanjm

Android 客户端，把 Hanime 视频站与 JM 漫画阅读放在同一个应用里。JM 搜索、作品/章节数据与图像处理由 JUKOMU 的 `JMComic-Api-Java` 提供；Hanime 使用普通 HTTPS WebView。

## 功能

- 默认发现页把 Hanime 视频与 JM 漫画混排在同一条信息流，可分别打开播放或阅读
- 视频 artist、漫画分类/作者等元数据归一为共享内容标签；标签筛选同时作用于两类卡片，无标签内容归入“未分类”
- 跨站“继续”入口：一处续读 JM 最近章节/页码，或按标题恢复 Hanime 最近浏览的站内页面
- JM 关键词搜索、分页、作品详情、章节选择、连续章节导航和纵向阅读
- 搜索、作品详情、章节及单页图片加载失败后可在当前页面重试
- 按设备显示宽度解码漫画页图，限制超大原图带来的内存占用
- JM 本地书架：收藏作品、记录最近阅读章节与页码、从上次位置续读
- Hanime 独立 WebView，保留跨标签页面状态及进程重启后的站内页面；支持网页导航、HTTPS 外链手动转交浏览器、渲染进程崩溃后恢复，以及原生全屏视频播放
- 首次使用的 18+ 自我声明；声明前不会加载任一站点内容
- 应用内 WebView Cookie、缓存、历史和网页存储清理
- 遇到 TLS 错误或不支持的网页协议时拒绝加载，不提供反爬、验证码、付费或 DRM 绕过

## 构建

需要 Android SDK API 36、JDK 17。仓库附带 Gradle Wrapper，会自动使用 Gradle 9.5。构建命令：

```powershell
$env:JAVA_HOME = "D:\path\to\jdk-17"
$env:ANDROID_HOME = "D:\path\to\android-sdk"
.\gradlew.bat assembleDebug
```

APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`。

本地单元测试与 Compose UI 验收测试可用：

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
```

公开仓库的 GitHub Actions 会在 Ubuntu 24.04 上运行 JVM 测试并构建 Debug APK。Compose UI 验收源码保留在 `app/src/androidTest`，可在连接好的设备上运行 `connectedDebugAndroidTest`；公共 runner 的 x86_64 模拟器若没有 `/dev/kvm`，该仪器测试需要另行安排。Actions 产物名为 `han-jm-hub-debug-<commit-sha>`，保留 1 天。

## 设计取舍

三种实现方案、风险评估和回滚策略见 [ADR-0001](docs/decisions/ADR-0001-architecture.md)。JM 第三方组件版本固定为 `v1.1.15`，未复制其实现代码。网站可能调整域名或接口；JM 请求失败时可转到站点 Web 版，Hanime 可用系统浏览器打开。

HanimeViewer 仅作为架构研究参考；本仓库不复制其代码，也不做引流或宣传。

## 隐私与内容

JM 搜索与阅读请求由应用直接发送至 JM 服务。Hanime 页面由 Android WebView 加载；其 Cookie 和站点存储留在 WebView 中，可在“设置”清除。应用不收集分析数据、不导出凭据、不提供批量下载或离线媒体库。

应用面向已达到当地法定年龄的成年人。18+ 提示仅为本地自我声明，不是身份或年龄验证。使用者须遵守所在地法律及各站点规则，并尊重内容权利人的权益。

## 分支约定

- `main`：已验证的稳定基线。
- `optimization/pure`：只接受不改变产品能力的重构、性能、可访问性和稳定性改进；不得合入新功能。
- `feature/combined-viewer`：双站组合应用的功能与实验分支。新功能先在此实现并验证；通用优化需单独审查，确认不依赖新功能后再挑选到 `optimization/pure`。

分支迁移采用可回滚的挑选提交，不重写共享历史。仓库从空工作区建立，没有可供比较的旧版性能、PR 或代码量基线；不宣称达成既定的代码削减或性能提升百分比。
