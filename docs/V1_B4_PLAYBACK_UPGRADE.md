# CopyACGN V1-B.4 番剧播放升级说明

## 本次修改与原因

本版本只处理番剧详情页、选集直达播放、原生播放器交互和多线路自动回退，不修改已经验证的樱花 HTML 解析逻辑，也不调整 AGE、OmoFun 适配器。

### 1. 选集后自动进入原生播放器

原实现先解析单条线路，再在中间页显示“开始播放”。现在选集后会自动按线路顺序解析，首个可用媒体源直接交给原生 `Activity + PlayerView`，成功交接后移除中间路由。用户从播放器返回时回到作品详情页。

V1-B.4.6 已删除选集后的中间路由；点击剧集后直接在作品详情页解析，成功后交给原生播放器，失败通过轻提示显示。离开详情页会取消解析并关闭会话。

### 2. 番剧详情页动作修正

- 未收藏番剧显示“加入收藏”，已收藏显示“已收藏”。
- 番剧主动作显示“播放视频”，默认选择原始第一条线路中的第一集，不受目录倒序显示影响。
- 没有可播放剧集时显示“暂无可播放剧集”并禁用按钮。
- 漫画和轻小说仍显示“加入书架／已加入书架”，原阅读入口不变。
- 收藏继续复用 `toggleCurrentLibraryEntry()` 和现有 `LibraryRepository`，没有新增第二套持久化。

### 3. 多线路自动回退

新增共享 `AnimePlaybackCoordinator`，按同一集数和原始线路顺序构造候选请求，保留每个分集自己的 `contentId`、`episodeId`、`lineId` 和 `providerPath`。

协调器区分“解析得到地址”和“Media3 已 READY”：只有后者才进入播放成功终态。解析失败或 READY 前的媒体错误会继续下一条线路；任意线路 READY 后停止自动回退。每条线路最多尝试一次，全部失败后给出明确提示。

Android 会话注册表只承担 Compose 到原生 Activity 的短期交接。Activity 销毁时移除并关闭会话，避免退出后继续解析或持有 Provider。换线会重建当前 ExoPlayer，并用尝试 ID 拒绝旧播放器回调；失败线路的瞬时播放位置不会写入下一条线路。

### 4. 控制器、顶部栏与系统栏同步

`PlayerView.ControllerVisibilityListener` 现在统一驱动自定义顶部栏、返回按钮、倍速按钮和系统栏：

- 默认显示控制器、顶部栏、状态栏和导航栏。
- 控制器隐藏时，自定义顶部栏同步隐藏并进入沉浸模式。
- 控制器重新显示时，顶部栏和系统栏同步恢复。
- 保留返回、10 秒快进快退、倍速、HLS 和播放进度记忆。
- 仍在 `setContentView()` 创建 DecorView 后通过 `decorView.post` 调整系统栏；没有使用启动阶段不安全的 `window.insetsController`。

## 新增文件

- `shared/src/commonMain/kotlin/com/copyacgn/domain/playback/AnimePlaybackCoordinator.kt`
- `shared/src/commonMain/kotlin/com/copyacgn/ui/screens/DetailActions.kt`
- `shared/src/commonTest/kotlin/com/copyacgn/domain/playback/AnimePlaybackCoordinatorTest.kt`
- `shared/src/commonTest/kotlin/com/copyacgn/ui/screens/DetailActionsTest.kt`
- `androidApp/src/main/kotlin/com/copyacgn/media/online/AnimePlaybackSessionRegistry.kt`
- `androidApp/src/androidTest/kotlin/com/copyacgn/AnimePlayerControllerVisibilityTest.kt`
- `.github/workflows/apply-v1b4.yml`
- `docs/V1_B4_PLAYBACK_UPGRADE.md`

## 修改文件

- `shared/src/commonMain/kotlin/com/copyacgn/App.kt`
- `shared/src/commonMain/kotlin/com/copyacgn/ui/screens/AnimePlaybackScreen.kt`
- `shared/src/commonMain/kotlin/com/copyacgn/ui/screens/DetailScreen.kt`
- `androidApp/src/main/kotlin/com/copyacgn/MainActivity.kt`
- `androidApp/src/main/kotlin/com/copyacgn/media/online/AnimeOnlinePlaybackActivity.kt`

## 自动验证范围

共享测试使用 Fake Resolver，不访问真实第三方站点，覆盖：

- 第一线路成功时不请求后续线路。
- 第一、第二线路解析失败后继续后续线路。
- 解析成功但原生 READY 前失败后自动换线。
- READY 后停止回退。
- 全部失败进入终态且不重复请求。
- 旧尝试的 READY／错误回调不能覆盖新尝试。
- 关闭会话后延迟解析结果被丢弃。
- 番剧与漫画／轻小说按钮文案分支。
- 默认第一线路第一集和空剧集状态。

Android 仪器测试保留现有搜索、网络工具箱、本地视频和在线播放器启动 smoke tests，并新增真实 `PlayerView.showController()/hideController()` 驱动的顶部栏显隐断言。启动 smoke test 只证明 Activity 和 PlayerView 能启动，不宣称真实第三方媒体已经播放成功。

## 手机浏览器上传方法

### 上传 ZIP

1. 在 GitHub 打开 `scandium0000/CopyACGN`，确认分支为 `main`。
2. 选择“Add file”→“Upload files”。
3. 将 `copyacgn-v1b4-complete.zip` 上传到仓库根目录并提交。
4. 不要手工只上传 ZIP 内的零散源码；应用脚本会校验并复制完整文件。

### 上传 YAML

1. 再进入 `.github/workflows/`。
2. 选择“Add file”→“Upload files”，上传 `apply-v1b4.yml`。
3. 最终路径必须是 `.github/workflows/apply-v1b4.yml`。
4. 如果直接通过本阶段 GitHub 集成完成了源码提交，则不需要再次运行“应用补丁”流程，避免重复应用。

## 运行 Actions

1. 打开仓库“Actions”。
2. 选择“Apply CopyACGN V1-B.4 anime playback upgrade”。
3. 选择“Run workflow”，分支使用 `main`。
4. `archive_path` 保持 `copyacgn-v1b4-complete.zip`。
5. 工作流会检出最新 main、安全解压、验证 manifest 与逐文件 SHA-256、应用文件，然后执行：

```text
./gradlew --no-daemon :shared:allTests :androidApp:assembleDebug :desktopApp:assemble
```

随后运行 API 37 模拟器仪器测试。只有全部成功才提交并推送 main；任一步失败都会停止提交。推送后普通 CI 还会再次验证提交结果。

## APK 验收方法

1. 打开成功运行的 Artifacts，下载 `CopyACGN-Android-debug-V1-B4`；普通 CI 产物名称为 `CopyACGN-Android-debug`。
2. 解压 Artifact，安装其中的 Debug APK。Debug 包仅用于验收。
3. 打开一部有可播放剧集的番剧，确认显示“加入收藏／已收藏”和“播放视频”。
4. 点击“播放视频”，确认默认第一集自动解析并进入播放器，没有再次点击“开始播放”的中间页。
5. 返回详情后点击具体剧集，确认同样直达播放器。
6. 点击画面隐藏／唤出控制器，确认顶部标题栏、倍速按钮和系统栏同步显隐，且返回、快进、快退和倍速仍可用。
7. 在可构造故障线路的验收环境中确认：解析失败和媒体加载失败都会顺序换线，全部失败有明确提示。
8. 播放一段时间后退出并重新进入，确认同集进度恢复；换线不得恢复失败线路的新瞬时位置。
9. 返回详情后确认没有继续解析或延迟打开播放器。

模拟器启动测试不等于真实樱花视频播放验证，也不构成对第三方内容可用性或授权状态的保证。

## ZIP 内容与完整性

ZIP 包含完整新增／修改源码、应用脚本、`manifest.json`、`SHA256SUMS` 和本说明。应用脚本会拒绝绝对路径、目录穿越、符号链接、重复路径、校验不匹配及未声明文件。固定 Kotlin、Compose、AGP、Gradle、Media3 和测试依赖版本未升级。

## V1-B.4.5 instrumentation test isolation

The controller visibility instrumentation test now launches the real PlayerView without starting a media request. It disables `controllerAutoShow` for this test and drives the real `showController()` / `hideController()` methods, waiting for the UI queue to become idle before asserting the custom top bar. The previous loopback HLS fixture intentionally failed to connect; with `controllerAutoShow` enabled, that asynchronous playback failure could show the controls again during the assertion. This was a test-fixture race, not an inverted production visibility mapping.

## V1-B.4.6 direct episode playback regression and navigation-bar fix

The failed-playback regression was caused by a navigation/lifecycle dependency: the old AnimePlaybackRoute built its candidate list from AppUiState.detail, while the outgoing DetailRoute disposal can call AppController.navigateBack() and clear that detail state. Episode resolution now starts directly in the still-active DetailRoute using the exact selected structure/line/episode snapshot. The tested helper creates the coordinator and preserves the provider-declared episode path; failures are reported in a snackbar without navigating away. In landscape, the Android navigation bar remains hidden while Media3 controls are visible, keeping the player's settings control accessible.
