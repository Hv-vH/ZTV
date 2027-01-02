# 开发指南

Velune 保留原应用 ID 与发布签名。Android 部分用 Java 17 编写。节目、时间与大部分状态转换放在纯 JVM 模块，单元测试无需联网或启动 WebView。电视只负责输入、绘制、生命周期和网页宿主。

## 环境与运行

| 工具 | 版本与用途 |
| --- | --- |
| JDK | 17 |
| Android | 最低 API 23，编译与目标 API 36，Build Tools 35.0.0 |
| Gradle | Wrapper 8.13，发行包 SHA‑256 已固定 |
| Android Gradle Plugin | 8.13.2 |
| Node.js | 建议 22 或更新版，使用内置测试运行器 |
| Python | 3.9 及以上，发布和验收工具只用标准库 |

在 Android Studio 打开仓库根目录，也可以用命令行。新环境先安装 Android SDK，设置 `ANDROID_HOME` 或在本机写入 `local.properties` 的 `sdk.dir`。首次构建需要下载依赖。

```sh
./gradlew :core:test :app:assembleDebug :app:lintDebug
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
```

Windows 使用 `gradlew.bat`。已有私有工具链的工作区还可以使用 `./build-local.sh --offline`，该脚本依赖未提交的 `.toolchain/` 目录。日常开发以标准 Wrapper 为准。Android 的 JSON 实现由系统提供，JVM 的 `org.json` 依赖只用于编译与测试。

## 数据流

```mermaid
flowchart LR
  Keys[遥控器] --> Host[MainActivity]
  Host --> Cursor[GuideCursor · TransportCursor · ChannelNumber]
  Host --> Guide[ProgramGuideManager]
  Guide -->|后台请求| Repo[ProgramGuideRepository]
  Repo -->|浙江或央视| EPG[节目单]
  Guide -->|主线程更新| Views[GuideView · TransportView · TuneCover · ExitView]
  Cursor -->|选台或选节目| Tune[Tune]
  Tune --> Deck[PlaybackDeck]
  Deck --> Player[WebPlayer]
  Player --> Position[ReplayCursor]
  Player <--> Adapter[player.js]
  Adapter <--> Page[官方网页播放器]
  Player --> Guard[PlaybackWatchdog]
  Guard --> Deck
  Deck --> Host
  Host --> Views
```

### 频道与节目单

[Channel](../core/src/main/java/tv/ztv/core/Channel.java) 是唯一的频道目录。序号从 1 开始，业务标识采用网站 ID。新增频道时检查网页路径、节目单 ID、数字键范围、分组数量和[台号表](REMOTE.md)。特殊 ID 如 `cctv5plus`、`cctvjilu` 与 `cctvchild` 不能按屏幕数字推算。

[ProgramGuideRepository](../core/src/main/java/tv/ztv/core/ProgramGuideRepository.java) 读取两组公开节目数据。浙江摘要用 `station_code` 关联频道，日程的 `play_time` 和 `duration` 单位为毫秒。央视同一日期的多个频道合并为一个请求，[CctvSchedule](../core/src/main/java/tv/ztv/core/CctvSchedule.java) 把秒换算为毫秒并隔离缺失或损坏的频道。核对内容时可对照[浙江直播页](https://www.cztv.com/liveTV/106)与[央视节目单](https://tv.cctv.com/epg/)。

[ProgramGuide](../core/src/main/java/tv/ztv/core/ProgramGuide.java) 在工作线程按北京时间过滤、排序、去重，预计算结束时间。区间含开始、不含结束。结束时间缺失时用下一档开始或午夜补全。已知空档不会冒充前一档仍在播放。找当前行和下次切换时间用二分查找。每天 1,440 个分钟标签共享缓存。

[ProgramGuideManager](../core/src/main/java/tv/ztv/core/ProgramGuideManager.java) 只在 UI 调度器修改状态。请求的网络与解析工作交给后台执行器。播出时刻取系统时间，节流和重试取单调时钟。

| 数据 | 更新策略 |
| --- | --- |
| 浙江当前节目摘要 | 约每分钟检查，过期两分钟后不再使用 |
| 当天节目单 | 当前播放和正在浏览的频道约每五分钟检查，央视一次覆盖整组 |
| 央视历史日期 | 浏览时按需获取，成功后保存在当日进程缓存，支持手动更新 |
| 网络失败 | 保留同日有效数据，30 秒后可重试。手动刷新最小间隔 2 秒 |
| 画面时效 | 下个节目边界、北京时间午夜或最多 15 秒后更新。切到后台停止 UI 定时任务 |

切换日期会令旧请求失效。即使电视时钟先向前跳一天再校正，旧回调也无法写回新缓存。网络没有返回时可继续浏览已缓存的频道。

### 播放与恢复

1. [MainActivity](../app/src/main/java/com/example/cztvtv/MainActivity.java) 先呈现原生封面。连续换台合并 150 毫秒内的输入。长按进度条时每隔至少 120 毫秒处理一次重复键，立即刷新目标时刻，最后一次按键后 165 毫秒再发播放请求。
2. [Tune](../core/src/main/java/tv/ztv/core/Tune.java) 记录直播或回看的频道、节目区间和位置。节目单只能对最近七个北京时间自然日内已结束的节目发起回看。央视直播按左可在当前节目内回退，无法移动时返回同一对象。浙江始终保留直播。
3. [PlaybackDeck](../app/src/main/java/com/example/cztvtv/PlaybackDeck.java) 管理前台和预热页面。在支持独立静音及多配置文件的系统上，浙江和央视可并行初始化。只有静音能力时，等浙江出画再准备央视。两者都不支持时只用一个页面。能力检测和静音使用 [AndroidX WebKit](https://developer.android.com/reference/androidx/webkit/WebViewCompat)。
4. 央视同时最多保留一个页面，优先准备上次成功观看的频道。预热出画后静音暂停。选中同一直播且暂停不足 6 秒时等待一帧新画面。其他情况优先复用已初始化的官方控件。在双配置文件设备上，浙江播放时浏览央视列表，焦点稳定 420 毫秒后可以更换预热目标。浏览不改变观看历史。切到后台会撤销待执行命令并销毁播放页面。
5. [WebPlayer](../app/src/main/java/com/example/cztvtv/WebPlayer.java) 限制主页面的 HTTPS 主机、路径与回看参数。央视首帧通知仅接受指定来源、当前 WebView 和主框架的有界消息，校验会话、频道、模式、尺寸和节目时钟。网页不获得原生控制接口。媒体请求和播放授权由官网处理。
6. [player.js](../app/src/main/assets/player.js) 使用 [视频帧回调](https://developer.mozilla.org/en-US/docs/Web/API/HTMLVideoElement/requestVideoFrameCallback) 报告画面。回调迟到时检查媒体时钟和未丢弃帧的增量，缺少该接口时等待就绪和两次动画帧。宿主保留轮询，切台时先静音，确认画面并撤下封面后再恢复声音。
7. 回看跳转优先检查 [HTMLMediaElement.buffered](https://developer.mozilla.org/en-US/docs/Web/API/HTMLMediaElement/buffered)。起止点在同一连续缓冲区且末端有余量才可直接定位，否则使用官网控制。过渡帧只留在页面内。[ReplayCursor](../core/src/main/java/tv/ztv/core/ReplayCursor.java) 用媒体时间增量跟进播出时钟。换台后不接受旧媒体帧，页面控件缺失或超时才重新导航。复用和重载共享启动期限。
8. [PlaybackWatchdog](../core/src/main/java/tv/ztv/core/PlaybackWatchdog.java) 的独立计时器限制启动等待约 24 秒。播放停滞约 5 秒显示缓冲，约 14 秒触发一次恢复，连续正常播放 60 秒后允许再次恢复。主动暂停时挂起停滞检查。暂停和预热停放都会抑制网页迟到的播放事件。
9. [ProgramAvailability](../core/src/main/java/tv/ztv/core/ProgramAvailability.java) 分开记录直播与回看限制。直播受限只关联当前时段，下一档可重试。即使网页没有视频元素，也要识别播放器区域的拒播提示。切换后上一档的提示若持续 1.5 秒，重新打开目标节目的官方页面核实。

### 遥控器与界面

[GuideCursor](../core/src/main/java/tv/ztv/core/GuideCursor.java) 管理分组、频道、节目、刷新、日期与日期列表之间的移动。手动浏览后以开始时间和标题保存选择。刷新后原节目消失时返回合理的当天位置，避免误开别的回看节目。

[ViewingStage](../app/src/main/java/com/example/cztvtv/ViewingStage.java) 将同一个播放区域缩放到预览窗口。节目菜单用 [GuideView](../app/src/main/java/com/example/cztvtv/GuideView.java) 绘制两列各五行，控制栏与画质列表共用 [TransportView](../app/src/main/java/com/example/cztvtv/TransportView.java)。[TransportCursor](../core/src/main/java/tv/ztv/core/TransportCursor.java) 区分播放点、操作区和画质列表。[ExitView](../app/src/main/java/com/example/cztvtv/ExitView.java) 拦截退出前的确认操作。单个画布不会为每个节目标记独立的 Android View。布局与动效见[界面规范](UI_DESIGN.md)。

### 动效与视频合成

- [TvCanvas](../app/src/main/java/com/example/cztvtv/TvCanvas.java) 的 `open()` 表示是否接收按键。面板关闭后立即交还输入，尾帧结束再设为 `GONE`。退到后台和视图分离时，`dismissNow()` 直接结束所有运动。
- [Motion](../app/src/main/java/com/example/cztvtv/Motion.java) 只在属性变化期间向 Choreographer 请求下一帧。同一面板共用时间戳。[Spring](../core/src/main/java/tv/ztv/core/Spring.java) 用真实帧间隔求解临界阻尼或欠阻尼运动，改变目标保留速度，边界冲量设上限。动画倍率为零时直接就位。为保留按压反馈，非零倍率最低按 0.82 倍处理，不写系统设置。
- [FocusLens](../app/src/main/java/com/example/cztvtv/FocusLens.java) 用当前位置、速度和按压量计算焦点矩形，再在相同的圆角裁剪范围内绘制深色文字。[Glass](../app/src/main/java/com/example/cztvtv/Glass.java) 复用着色器和变换矩阵。控件文字保持清晰。
- [PlaybackSurface](../app/src/main/java/com/example/cztvtv/PlaybackSurface.java) 在硬件加速且 API ≥ 29 时复用窗口内的 [RenderNode](https://developer.android.com/reference/android/graphics/RenderNode) 绘制指令，分级缩小并在面板内放大，周边和中心采用不同倍率。API ≥ 31 再应用 [RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect) 的模糊。较早的系统或软件画布使用半透明材质。应用无需读取视频像素或请求录屏权限。
- 全屏净画面、加载页和节目单预览绕过视频虚化。控件收起后丢弃中间显示列表，视频尺寸变化时重新记录采样变换。加载页始终等宿主确认首帧后才撤下。

## 验证与维护

- 纯 JVM 测试覆盖节目时间、频道、日期切换、焦点边界、数字键、回看、画质与看门狗。节点和事件替身测试覆盖页面变动、旧帧、切换和错误。Python 测试验证测试工具与交付检查。
- [Android TV 工作流](../.github/workflows/android.yml) 以只读仓库权限构建全部变体和实机测试 APK，保留测试与 Lint 报告七天。设备验收由维护者在[空闲电视上单独运行](PERFORMANCE.md#复现实机交互检查)。签名只在维护者本机完成。
- 页面结构发生变化时，先核对官网实际行为，再调整适配器和测试。请勿把完整网页、播放地址、会话凭据或带个人信息的日志加入仓库。
- 目录与协作入口参考了 [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) 和 [Now in Android](https://github.com/android/nowinandroid) 的组织方式。本项目只有应用和领域逻辑两个构建模块。

[首页](../README.md) · [性能与复现](PERFORMANCE.md) · [发布](RELEASE.md) · [贡献](../CONTRIBUTING.md)
