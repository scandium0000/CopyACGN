<!-- CopyACGN multilingual project overview; status reviewed on 2026-12-10. -->

<p align="center">
  <img src="docs/copyacgn-icon.png" alt="CopyACGN logo" width="156" />
</p>

<h1 align="center">CopyACGN</h1>

<p align="center">
  <strong>Read · Discover · Explore</strong><br />
  A multiplatform home for manga, light novels, and anime.
</p>

<p align="center">
  <a href="https://github.com/scandium0000/CopyACGN/actions/workflows/ci.yml"><img src="https://github.com/scandium0000/CopyACGN/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/scandium0000/CopyACGN/blob/main/LICENSE"><img src="https://img.shields.io/github/license/scandium0000/CopyACGN?label=license" alt="Apache-2.0 license" /></a>
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Multiplatform" />
  <img src="https://img.shields.io/badge/Android-primary%20target-3DDC84?logo=android&logoColor=white" alt="Android primary target" />
  <img src="https://img.shields.io/badge/Online%20Anime-Sakura%20HLS-7B68EE" alt="Online anime playback: Sakura HLS" />
  <a href="https://github.com/scandium0000/CopyACGN/commits/main"><img src="https://img.shields.io/github/last-commit/scandium0000/CopyACGN?label=last%20commit" alt="Last commit" /></a>
</p>

<p align="center">
  <a href="#zh-cn">简体中文</a> ·
  <a href="#ja">日本語</a> ·
  <a href="#en">English</a>
</p>

---

<a id="zh-cn"></a>

# 简体中文

## 项目简介

**CopyACGN** 是一个独立开发的 Kotlin Multiplatform 应用，目标是将漫画阅读、轻小说阅读、动漫发现与播放整合到一个产品中。项目采用共享业务逻辑与 UI、平台专属能力由原生适配层提供的设计。

Android 是当前首要交付平台。iOS、桌面端和 Web 属于长期多平台目标；架构中存在相应模块，并不代表这些平台已经达到正式发布标准。

> **开发方式：** 支持通过 GitHub 网页端与 GitHub Actions 完成代码更新和构建验证，不要求使用 GitHub Codespaces。

## 项目状态

**状态核对日期：2026-12-10**

| 功能领域 | 当前状态 | 说明 |
|---|---|---|
| Kotlin Multiplatform 基础架构 | 已实现 | 包含 shared 模块、Android 应用、桌面应用，以及单独设为门控的 Web 目标。 |
| 共享目录与 UI | 已实现 | 首页、分类、搜索、详情、收藏/书架和外观设置已连接共享仓库。 |
| 漫画与轻小说云端数据 | 已实现 | 通过 Provider 契约提供目录、搜索、详情、漫画章节和轻小说卷结构。 |
| 漫画与轻小说阅读器 | 已集成，持续验收中 | 已实现共享阅读路由、阅读模式、进度锚点和阅读偏好；仍需持续进行真机回归。 |
| 漫画缩放与全局繁转简 | 已实现主要逻辑，设备验证持续进行 | 已加入手势交接和缩放边界修正；基于 OpenCC 的本地转换无需网络，但全局界面覆盖和设备表现仍需回归。 |
| 动漫元数据与分集导航 | 已为已注册来源实现 | 当前目录中包含樱花动漫、AGE、OmoFun 和 Bangumi 适配器。元数据支持不等于在线播放支持。 |
| 樱花动漫在线播放 | 已接入，当前唯一支持的在线动漫源 | 已连接公开分集/播放器页面解析、`customHls` 识别和 Android Media3 HLS 播放。可播放范围仍取决于来源页面实际提供的媒体信息。 |
| AGE / OmoFun 在线播放 | 尚未验收 | 存在来源解析相关代码，但尚未确认可稳定播放，因此不列为已支持的在线播放源。 |
| Android 本地视频 | 已实现 | 支持系统文件选择器、Media3 播放和播放进度恢复；与动漫网站在线播放是两条独立链路。 |
| 跨设备同步与完整持久化 | 规划中 | 当前书架和进度存储尚不构成完整的跨设备同步系统。 |
| iOS、桌面端与 Web 正式发布 | 尚待验证 | 仍需完成各平台打包、生命周期、存储和运行时验证。 |

常规 CI 会检查 shared 测试、Android Debug APK 构建、桌面端构建，以及 Android API 37 模拟器 UI 冒烟测试。樱花 HLS 的专项工作流还会执行针对性验证。**CI 通过是必要条件，但不等同于所有真实网站页面和实体设备均已完成验收。**

## 功能特性

### 漫画与轻小说

- 共享目录、搜索、作品详情和章节/卷结构。
- 漫画阅读模式：纵向连续阅读、从左到右翻页、从右到左翻页。
- 轻小说阅读模式：连续滚动、从左到右翻页、从右到左翻页。
- 漫画双指缩放、双击缩放/复位，以及拖动与平移。
- 轻小说分页基于 Compose 实际文本测量，而不是简单估算每行字符数。
- 阅读进度使用稳定的漫画页面 ID，以及轻小说内容锚点/字符偏移，降低布局变化对进度恢复的影响。
- 支持字体、间距和阅读配色偏好。
- 内置基于 OpenCC 词典的繁体中文转简体中文功能，转换在本地执行，不需要网络请求。

阅读器主要实现位于多平台共享 UI 层。手势、进程恢复、屏幕方向和部分真机表现仍属于持续验收范围。

### 动漫发现与元数据

- 动漫作为独立内容类型建模，不与漫画或轻小说数据混用。
- 目录、搜索、详情、季度/线路分组和分集元数据使用来源专属契约。
- 当前注册的适配器包括樱花动漫、AGE、OmoFun，以及用于元数据的 Bangumi。
- Provider 能力会显式声明；仅支持目录或分集元数据的来源不会自动被视为可播放的视频源。
- 目录信息和分集名称本身并不意味着一定存在可用播放地址。

### 动漫在线播放

**当前支持来源：樱花动漫（Android）。**

- 使用樱花详情页提供的准确分集页面地址解析当前分集。
- 读取页面公开声明的 HTML5 媒体源和受支持的播放器页面配置。
- 识别樱花明确声明的 `customHls` 播放类型，包括没有 `.m3u8` 后缀的 HLS manifest 地址。
- 当分集页存在一个可明确识别的公开播放器 iframe 时，最多继续读取这一层，不递归遍历嵌套 iframe。
- 将公开页面 Referer 和经过校验的请求头传递给 Android 播放器。
- 使用 AndroidX Media3 / ExoPlayer 的 HLS 模块播放 HLS manifest 及其引用的媒体分段。

**当前能力边界：**

- 目前只有樱花动漫被列为已接入的在线动漫播放源，平台为 Android。
- AGE 和 OmoFun 尚未通过在线播放验收，即使仓库中已有部分解析/适配代码。
- 当前 Android 在线播放器支持 HLS 和渐进式媒体；DASH 尚未接入该播放 Activity。
- 字幕选择、高级音轨选择、下载、后台播放服务，以及 iOS/桌面/Web 在线播放均不属于当前已验收范围。
- CI 固定样例和 Mock HTTP 测试验证的是解析与集成契约，不代表每个真实分集或每个来源都能长期播放。

樱花 HLS 实现仅对公开页面进行有边界的解析：不执行 JavaScript、不反混淆播放器脚本、不重建不透明签名、不使用账户凭据，也不绕过 DRM 或其他访问控制。详见 [V1-B.2.2 樱花 HLS 实现说明](docs/V1_B2_2_SAKURA_HLS.md)。

### Android 本地视频

- 在“我的”入口中提供独立的本地视频库。
- 通过 Android 系统文档选择器选择视频。
- 仅保留播放所需的文档读取权限，不申请广泛存储权限。
- 使用 AndroidX Media3 / ExoPlayer 播放本地文件。
- 保存并恢复播放进度。
- 移除条目时只删除应用内记录和持久化 URI 授权，不会删除原始文件。

本地文件播放与樱花动漫在线播放是独立的播放路径，尽管它们在 Android 上都使用 Media3。实际支持的编码格式取决于媒体封装、轨道格式和设备解码器，项目不会仅凭文件扩展名承诺某种编码一定可播放。

独立的视频引擎项目：[CopyACGN-Media-Engine](https://github.com/scandium0000/CopyACGN-Media-Engine)。该项目目前独立维护，尚未集成到 CopyACGN 应用中。

## 技术架构

- **Kotlin Multiplatform：** 共享领域模型、Provider 契约、仓库和应用逻辑。
- **Compose Multiplatform：** 在平台行为允许的范围内共享 UI。
- **Ktor：** 负责受约束的 HTTPS 网络访问和来源通信。
- **Ksoup：** 解析已经获取的公开 HTML。
- **Coil：** 加载图片，并提供离线和错误回退。
- **AndroidX Media3：** 提供 Android 本地视频和樱花 HLS 在线播放能力。
- **平台适配层：** 处理原生文件访问、媒体播放、生命周期及其他系统能力。

项目将主要职责拆分为三个部分：

1. **目录（Catalog）：** 作品元数据、搜索、详情和内容结构。
2. **阅读（Reading）：** 漫画页面、轻小说文本块、阅读偏好和阅读进度。
3. **播放（Playback）：** 分集播放契约、来源媒体信息解析和平台播放实现。

这种拆分用于避免把“能够显示一个作品条目”误认为“该作品已经具备完整阅读或播放能力”。

## 平台支持

| 平台 | 优先级 | 当前范围 |
|---|---:|---|
| Android | P0 | 首要实现和真机验证平台；本地视频与樱花 HLS 在线播放目前仅限 Android。 |
| iOS | P0 | 已有宿主/脚手架方向；仍需 Xcode、签名、生命周期、媒体播放和设备验证。 |
| Windows | P1 | 桌面目标；仍需打包与运行时验证。 |
| macOS | P1 | 桌面目标；仍需打包与运行时验证。 |
| Linux | P1 | 已有桌面构建目标；仍需确定发行包和分发方式。 |
| Web | P2 / 门控 | 实验性目标；需处理浏览器/CORS 和运行时限制。 |

## 构建

### 环境要求

- JDK 21
- Android 构建和模拟器测试所需的 Android SDK
- 仓库内提供的 Gradle Wrapper

### 常用命令

在仓库根目录执行：

```bash
# Shared 多平台测试
./gradlew :shared:allTests

# Android Debug APK
./gradlew :androidApp:assembleDebug

# Desktop 应用
./gradlew :desktopApp:assemble
```

### 持续集成

[CI 工作流](.github/workflows/ci.yml)会在推送到 `main`、Pull Request 和手动触发时运行，主要执行：

1. Shared 多平台测试。
2. Android Debug APK 构建。
3. Desktop 应用构建。
4. Android API 37 模拟器 UI 冒烟测试。
5. 上传 Android instrumentation 诊断结果和 Debug APK 工作流产物。

[樱花 HLS 专项工作流](.github/workflows/apply-v1b2_2-sakura-hls.yml)负责验证和应用针对在线播放的专项更新。构建成功仅代表工作流覆盖的任务通过，不代表所有 Provider、媒体编码、真实分集或目标平台均已获得认证。

## 仓库结构

| 路径 | 用途 |
|---|---|
| `shared/` | 共享领域、数据、Provider、状态和 Compose UI。 |
| `androidApp/` | Android 应用及 Android 专属能力，包括 Media3 播放宿主。 |
| `desktopApp/` | 桌面应用目标。 |
| `webApp/` | 受门控的 Web 目标。 |
| `docs/PROJECT_CHARTER.md` | 产品范围和项目原则。 |
| `docs/TECHNICAL_BASELINE.md` | 工具链和架构基线。 |
| `docs/PLATFORM_MATRIX.md` | 平台能力和验证边界。 |
| `docs/ROADMAP.md` | 工程里程碑和暂缓事项。 |
| `docs/C2_READING_DATA_PIPELINE.md` | 漫画与轻小说阅读数据链路。 |
| `docs/C2B_READER_DESIGN.md` | 共享阅读器设计与进度模型。 |
| `docs/ANDROID_LOCAL_VIDEO_V1A.md` | Android 本地视频实现范围。 |
| `docs/V1_B1_PLAYBACK_CONTRACT.md` | 在线动漫播放契约与分集路由。 |
| `docs/V1_B2_PUBLIC_PLAYBACK_RESOLUTION.md` | Provider 播放地址解析规则与限制。 |
| `docs/V1_B2_2_SAKURA_HLS.md` | 樱花 `customHls` 解析和 Android HLS 播放。 |
| `THIRD_PARTY_NOTICES.md` | 第三方来源、许可和署名记录。 |
| `licenses/` | 适用的第三方许可证文本。 |

## 法律与内容使用声明

CopyACGN 是独立软件项目。除非另有明确书面协议，项目与任何第三方内容提供方均不存在隶属、赞助或认可关系。

- 第三方名称、商标、图片、封面、简介和作品内容仍归各自权利人所有。
- 页面能够公开访问，并不代表相关内容可以被复制、分发、在线播放或用于商业用途。
- Provider 适配应遵守适用法律、来源服务条款、robots 规则和内容权利要求；不得绕过认证、付费墙、DRM、地域限制、验证码或其他访问控制。
- 项目不保证第三方接口长期可用，也不保证所有元数据始终准确。
- 在正式发布前，仍须审核来源条款、隐私影响、内容权利以及完整依赖/许可证清单。开发配置不代表已经获得生产发布许可。

本声明用于界定项目边界，不构成法律意见，也不能替代权利许可审查。

## 许可证

CopyACGN 原创代码和文档采用 **Apache License 2.0**，详见 [LICENSE](LICENSE)。

第三方组件保留各自许可证和声明：

- **Copycopy 派生/适配代码：** MIT。保留适用的版权与许可证声明，详见 `licenses/Copycopy-MIT.txt` 和 `THIRD_PARTY_NOTICES.md`。
- **Ksoup：** MIT，详见 `licenses/Ksoup-MIT.txt`。
- **AndroidX Media3：** Apache License 2.0，并保留上游署名。
- **Kotlin Multiplatform 应用模板：** Apache License 2.0，来源记录见 `THIRD_PARTY_NOTICES.md`。

仓库根目录的 Apache-2.0 许可证不会重新授权第三方依赖，也不会授予任何第三方内容的使用权。分发 Release 二进制前，仍须完成完整的传递依赖和 SBOM 审核。

## 参与贡献

欢迎提交贡献。请遵循以下原则：

1. 除非确实需要原生适配，否则保持共享逻辑与平台无关。
2. 修改 Provider 契约、解析、阅读进度或播放逻辑时，补充或更新测试。
3. 保留第三方代码来源和许可证声明。
4. 不引入访问控制绕过逻辑或未经审核的内容来源。
5. 准确说明实际测试范围，区分 CI 通过和真机验收。

除非双方另有书面约定，新的原创贡献按仓库许可证采用 Apache-2.0。

---

<a id="ja"></a>

# 日本語

## プロジェクト概要

**CopyACGN** は、マンガ・ライトノベルの読書、アニメの検索・視聴を一つにまとめることを目指す、独立開発の Kotlin Multiplatform アプリです。共通のビジネスロジックと UI を共有し、ファイルアクセスやメディア再生などの機能は各プラットフォーム向けアダプターで実装する設計です。

現在の最優先ターゲットは Android です。iOS、デスクトップ、Web は長期的なマルチプラットフォーム目標です。アーキテクチャに各プラットフォーム向けのモジュールが存在することは、正式リリース可能であることを意味しません。

> **開発方法：** GitHub のブラウザー画面と GitHub Actions を使った更新・ビルド検証に対応しており、GitHub Codespaces は必須ではありません。

## プロジェクトの状態

**確認日：2026-12-10**

| 分野 | 現在の状態 | 備考 |
|---|---|---|
| Kotlin Multiplatform 基盤 | 実装済み | shared モジュール、Android アプリ、デスクトップアプリ、個別に制御された Web ターゲットを含みます。 |
| 共通カタログと UI | 実装済み | ホーム、カテゴリ、検索、詳細、お気に入り/ライブラリ、外観設定が共通リポジトリに接続されています。 |
| マンガ・ライトノベルのクラウドデータ | 実装済み | Provider 契約を通じてカタログ、検索、詳細、マンガの章構造、ライトノベルの巻構造を提供します。 |
| マンガ・ライトノベルリーダー | 統合済み、受け入れテスト継続中 | 共通リーダールート、読書モード、進捗アンカー、リーダー設定を実装済みです。実機での回帰テストは継続が必要です。 |
| マンガのズームと繁体字から簡体字への変換 | 主な実装済み、端末検証継続中 | ジェスチャーの引き継ぎとズーム境界を修正済みです。OpenCC によるローカル変換はネットワーク不要ですが、UI 全体への適用範囲と端末での挙動は引き続き検証が必要です。 |
| アニメのメタデータとエピソード一覧 | 登録済み Provider に実装 | Sakura Anime、AGE、OmoFun、Bangumi のアダプターを登録しています。メタデータ対応はオンライン再生対応を意味しません。 |
| Sakura Anime のオンライン再生 | 実装済み。現在唯一サポートするオンラインアニメソース | 公開エピソード/プレイヤーページの解析、`customHls` の認識、Android Media3 による HLS 再生を接続しています。実際に再生できる範囲は、配信元ページが提供するメディア情報に依存します。 |
| AGE / OmoFun のオンライン再生 | 未検収 | Provider の解析関連コードはありますが、安定した再生はまだ確認されていないため、対応済みの再生ソースには含めていません。 |
| Android ローカル動画 | 実装済み | システムのファイルピッカー、Media3 再生、再生位置の復元に対応しています。アニメサイトのオンライン再生とは別の経路です。 |
| 端末間同期と完全な永続化 | 計画中 | 現在のライブラリ/進捗保存は、完全な端末間同期システムではありません。 |
| iOS、デスクトップ、Web の正式リリース | 検証待ち | 各プラットフォームのパッケージング、ライフサイクル、ストレージ、ランタイム検証が残っています。 |

通常の CI では shared テスト、Android Debug APK のビルド、デスクトップビルド、Android API 37 エミュレーターでの UI スモークテストを実行します。Sakura HLS 専用ワークフローでは、オンライン再生に関する追加検証も行います。**CI の成功は必要条件ですが、実際のすべての Web ページや実機での検証完了を意味するものではありません。**

## 主な機能

### マンガとライトノベル

- 共通カタログ、検索、作品詳細、章/巻構造。
- マンガの読書モード：縦スクロール、左から右へのページ送り、右から左へのページ送り。
- ライトノベルの読書モード：連続スクロール、左から右へのページ送り、右から左へのページ送り。
- マンガのピンチズーム、ダブルタップによる拡大/リセット、ドラッグとパン操作。
- ライトノベルのページ分割は、行あたりの文字数を推定するのではなく Compose の実際のテキスト測定に基づきます。
- マンガの安定したページ ID と、ライトノベルのコンテンツアンカー/文字オフセットを使い、レイアウト変更による進捗復元への影響を軽減します。
- フォント、行間、余白、読書配色の設定。
- OpenCC 辞書に基づく繁体字中国語から簡体字中国語への変換を内蔵。変換は端末内で行い、ネットワーク通信は不要です。

リーダーの主要部分はマルチプラットフォーム共通 UI 層に実装されています。ジェスチャー、プロセス復元、画面方向、一部の実機動作は引き続き受け入れテストの対象です。

### アニメの検索とメタデータ

- アニメはマンガやライトノベルとは別のコンテンツ種別として扱います。
- カタログ、検索、詳細、シーズン/配信ラインのグループ化、エピソードメタデータに Provider 固有の契約を使用します。
- 現在登録されているアダプターは Sakura Anime、AGE、OmoFun、およびメタデータ用の Bangumi です。
- Provider の機能は明示的に宣言されます。カタログやエピソード情報のみを提供するソースを、再生可能な動画ソースとして扱うことはありません。
- カタログ情報やエピソード名が存在しても、再生可能なメディア URL が存在するとは限りません。

### アニメのオンライン再生

**現在の対応ソース：Sakura Anime（Android）。**

- Sakura の作品詳細ページが提供する正確なエピソードページ URL を使って、選択したエピソードを解決します。
- 公開 HTML5 メディアソースと、対応する公開プレイヤーページ設定を読み取ります。
- `.m3u8` 拡張子のない manifest URL も含め、Sakura が明示する `customHls` のプレイヤー種別を認識します。
- エピソードページに明確に識別できる公開プレイヤー iframe が一つある場合に限り、そのページを一段だけ取得します。iframe を再帰的にたどることはありません。
- 公開ページの Referer と検証済みリクエストヘッダーを Android プレイヤーに渡します。
- AndroidX Media3 / ExoPlayer の HLS モジュールを使用し、HLS manifest と参照先のメディアセグメントを再生します。

**現在の対応範囲：**

- オンラインアニメ再生の対応ソースは、現時点で Sakura Anime のみです。対応プラットフォームは Android です。
- AGE と OmoFun には一部の解析/アダプターコードがありますが、オンライン再生の受け入れテストは完了していません。
- Android のオンラインプレイヤーは HLS とプログレッシブ配信に対応しています。DASH はこの再生 Activity にまだ接続されていません。
- 字幕選択、高度な音声トラック選択、ダウンロード、バックグラウンド再生サービス、iOS/デスクトップ/Web でのオンライン再生は、現在の検証済み範囲に含まれません。
- CI の固定フィクスチャと Mock HTTP テストが検証するのは解析・統合契約です。すべての実際のエピソードや Provider が継続して再生できることを保証するものではありません。

Sakura HLS の実装は、公開ページを対象とした範囲限定の解析のみを行います。JavaScript の実行、プレイヤースクリプトの難読化解除、不透明な署名の再構築、アカウント認証情報の使用、DRM その他のアクセス制御の回避は行いません。詳細は [V1-B.2.2 Sakura HLS 実装ノート](docs/V1_B2_2_SAKURA_HLS.md) を参照してください。

### Android ローカル動画

- プロフィール画面から独立したローカル動画ライブラリを利用できます。
- Android のシステムドキュメントピッカーから動画を選択します。
- 広範なストレージ権限は要求せず、再生に必要なドキュメント読み取り権限のみを保持します。
- AndroidX Media3 / ExoPlayer でローカルファイルを再生します。
- 再生位置を保存し、次回再生時に復元します。
- 項目を削除すると、アプリ内の記録と永続 URI 権限だけを削除します。元ファイルは削除しません。

ローカルファイル再生と Sakura Anime のオンライン再生は別々の経路ですが、Android ではどちらも Media3 を使用しています。実際に再生できる形式は、コンテナ、トラック形式、端末に搭載されたデコーダーに依存します。ファイル拡張子だけを根拠に特定コーデックの再生を保証することはありません。

独立したメディアエンジンプロジェクト：[CopyACGN-Media-Engine](https://github.com/scandium0000/CopyACGN-Media-Engine)。このプロジェクトは別に管理されており、現時点では CopyACGN アプリに統合されていません。

## アーキテクチャ

- **Kotlin Multiplatform：** 共通ドメインモデル、Provider 契約、リポジトリ、アプリケーションロジック。
- **Compose Multiplatform：** プラットフォームの挙動が許す範囲で UI を共有。
- **Ktor：** 範囲を制限した HTTPS 通信と Provider 接続。
- **Ksoup：** 取得済みの公開 HTML の解析。
- **Coil：** 画像読み込みとオフライン/エラー時のフォールバック。
- **AndroidX Media3：** Android のローカル動画と Sakura HLS オンライン再生。
- **プラットフォームアダプター：** ネイティブのファイルアクセス、メディア再生、ライフサイクル、その他のシステム機能。

プロジェクトは主な責務を次の三つに分けています。

1. **Catalog：** 作品メタデータ、検索、詳細、コンテンツ構造。
2. **Reading：** マンガページ、ライトノベルのテキストブロック、読書設定、読書進捗。
3. **Playback：** エピソード再生契約、Provider ごとの公開メディア情報解決、プラットフォーム別の再生実装。

この分離により、カタログに作品が表示されることと、完全なリーダー/プレイヤーが実装されていることを混同しないようにしています。

## 対応プラットフォーム

| プラットフォーム | 優先度 | 現在の範囲 |
|---|---:|---|
| Android | P0 | 最優先の実装・実機検証対象。ローカル動画と Sakura HLS オンライン再生は現在 Android のみです。 |
| iOS | P0 | ホスト/スキャフォールドの方向性あり。Xcode、署名、ライフサイクル、メディア再生、実機検証が残っています。 |
| Windows | P1 | デスクトップターゲット。パッケージングと実行時検証が残っています。 |
| macOS | P1 | デスクトップターゲット。パッケージングと実行時検証が残っています。 |
| Linux | P1 | デスクトップビルドターゲットあり。配布パッケージの整備が残っています。 |
| Web | P2 / 制御対象 | 実験的ターゲット。ブラウザー/CORS とランタイムの制約があります。 |

## ビルド

### 必要環境

- JDK 21
- Android ビルドおよびエミュレーターテスト用の Android SDK
- リポジトリに含まれる Gradle Wrapper

### よく使うコマンド

リポジトリのルートで実行します。

```bash
# Shared マルチプラットフォームテスト
./gradlew :shared:allTests

# Android Debug APK
./gradlew :androidApp:assembleDebug

# Desktop アプリ
./gradlew :desktopApp:assemble
```

### 継続的インテグレーション

[CI ワークフロー](.github/workflows/ci.yml) は `main` への push、Pull Request、手動実行で起動し、主に次を実行します。

1. Shared マルチプラットフォームテスト。
2. Android Debug APK のビルド。
3. Desktop アプリのビルド。
4. Android API 37 エミュレーターでの UI スモークテスト。
5. Android instrumentation の診断結果と Debug APK をワークフロー成果物としてアップロード。

[Sakura HLS 専用ワークフロー](.github/workflows/apply-v1b2_2-sakura-hls.yml) はオンライン再生に関する更新を検証・適用します。ビルド成功が証明するのは、ワークフローで実行されたタスクのみです。すべての Provider、メディアコーデック、実際のエピソード、対象プラットフォームを保証するものではありません。

## リポジトリ構成

| パス | 用途 |
|---|---|
| `shared/` | 共通ドメイン、データ、Provider、状態、Compose UI。 |
| `androidApp/` | Android アプリと Media3 再生ホストなどの Android 専用機能。 |
| `desktopApp/` | デスクトップアプリのターゲット。 |
| `webApp/` | 制御された Web ターゲット。 |
| `docs/PROJECT_CHARTER.md` | 製品範囲とプロジェクト原則。 |
| `docs/TECHNICAL_BASELINE.md` | ツールチェーンとアーキテクチャの基準。 |
| `docs/PLATFORM_MATRIX.md` | プラットフォーム機能と検証範囲。 |
| `docs/ROADMAP.md` | 開発マイルストーンと保留中の作業。 |
| `docs/C2_READING_DATA_PIPELINE.md` | マンガ/ライトノベルの読書データ経路。 |
| `docs/C2B_READER_DESIGN.md` | 共通リーダー設計と進捗モデル。 |
| `docs/ANDROID_LOCAL_VIDEO_V1A.md` | Android ローカル動画の実装範囲。 |
| `docs/V1_B1_PLAYBACK_CONTRACT.md` | オンラインアニメ再生契約とエピソードルート。 |
| `docs/V1_B2_PUBLIC_PLAYBACK_RESOLUTION.md` | Provider の再生 URL 解決ルールと制限。 |
| `docs/V1_B2_2_SAKURA_HLS.md` | Sakura `customHls` の解析と Android HLS 再生。 |
| `THIRD_PARTY_NOTICES.md` | 第三者コードの出典、ライセンス、表記。 |
| `licenses/` | 適用される第三者ライセンス文書。 |

## 法務・コンテンツ利用に関する注意

CopyACGN は独立したソフトウェアプロジェクトです。別途明示的な書面合意がない限り、第三者のコンテンツ提供者との間に提携、後援、承認関係はありません。

- 第三者の名称、商標、画像、カバー、説明文、作品コンテンツは、それぞれの権利者に帰属します。
- ページに公開アクセスできることは、コンテンツの複製、配布、ストリーミング、商用利用の許可を意味しません。
- Provider アダプターは、適用法令、サービス利用規約、robots ルール、コンテンツ権利を遵守する必要があります。認証、ペイウォール、DRM、地域制限、CAPTCHA、その他のアクセス制御を回避してはなりません。
- 第三者 API の継続利用やメタデータの正確性を保証しません。
- 正式リリース前に、Provider の規約、プライバシーへの影響、コンテンツ権利、依存関係/ライセンス一覧全体を確認する必要があります。開発用設定は本番利用の承認を意味しません。

この注意書きはプロジェクトの境界を示すものであり、法律上の助言や権利確認の代わりにはなりません。

## ライセンス

CopyACGN のオリジナルコードとドキュメントは **Apache License 2.0** でライセンスされています。詳細は [LICENSE](LICENSE) を参照してください。

第三者コンポーネントは、それぞれのライセンスと表記を維持します。

- **Copycopy 由来/適応コード：** MIT。該当する著作権表示とライセンス文を保持します。`licenses/Copycopy-MIT.txt` と `THIRD_PARTY_NOTICES.md` を参照してください。
- **Ksoup：** MIT。`licenses/Ksoup-MIT.txt` を参照してください。
- **AndroidX Media3：** Apache License 2.0。上流の表記を保持します。
- **Kotlin Multiplatform アプリテンプレート：** Apache License 2.0。出典は `THIRD_PARTY_NOTICES.md` に記録しています。

リポジトリルートの Apache-2.0 ライセンスは、第三者依存関係を再ライセンスするものではなく、第三者コンテンツの利用権を付与するものでもありません。Release バイナリを配布する前に、推移的依存関係と SBOM の完全な確認が必要です。

## コントリビューション

コントリビューションを歓迎します。次の点を守ってください。

1. ネイティブアダプターが必要な場合を除き、共通ロジックはプラットフォーム非依存に保ちます。
2. Provider 契約、解析、読書進捗、再生ロジックを変更した場合はテストを追加または更新します。
3. 第三者コードの出典とライセンス表記を保持します。
4. アクセス制御の回避処理や、未審査のコンテンツソースを追加しません。
5. 実際に実施したテストを正確に説明し、CI 成功と実機検証を区別します。

書面による別段の合意がない限り、新規のオリジナル貢献はリポジトリのライセンスに従い Apache-2.0 で提供されます。

---

<a id="en"></a>

# English

## Overview

**CopyACGN** is an independently developed Kotlin Multiplatform application intended to bring manga reading, light-novel reading, anime discovery, and playback into one product. It shares business logic and UI where practical, while platform-specific adapters provide capabilities such as native file access and media playback.

Android is the current primary delivery target. iOS, desktop, and Web are longer-term multiplatform goals. The presence of platform modules in the architecture does not mean that those platforms are production-ready.

> **Development model:** Repository updates and build validation can be performed through the GitHub web interface and GitHub Actions; GitHub Codespaces is not required.

## Project status

**Status reviewed: 2026-12-10**

| Area | Current status | Notes |
|---|---|---|
| Kotlin Multiplatform foundation | Implemented | Includes the shared module, Android app, desktop app, and a separately gated Web target. |
| Shared catalog and UI | Implemented | Home, categories, search, details, favorites/library, and appearance settings are connected to shared repositories. |
| Manga and light-novel cloud data | Implemented | Catalog, search, details, manga chapter structure, and light-novel volume structure are exposed through provider contracts. |
| Manga and light-novel reader | Integrated; acceptance ongoing | Shared reader routes, reading modes, progress anchors, and reader preferences are implemented. Physical-device regression testing remains ongoing. |
| Manga zoom and global Traditional-to-Simplified conversion | Core implementation present; device validation ongoing | Gesture handoff and zoom-boundary corrections are included. OpenCC-based conversion runs locally without network access; global UI coverage and device behavior still need regression testing. |
| Anime metadata and episode navigation | Implemented for registered providers | The source catalog includes Sakura Anime, AGE, OmoFun, and Bangumi adapters. Metadata support does not imply online playback support. |
| Sakura Anime online playback | Integrated; currently the only supported online anime source | Public episode/player-page resolution, `customHls` recognition, and Android Media3 HLS playback are connected. Actual availability depends on the media information exposed by each source page. |
| AGE / OmoFun online playback | Not yet accepted | Provider parsing/resolution code exists, but stable playback has not been confirmed. These are not listed as supported online playback sources. |
| Android local video | Implemented | Supports the system document picker, Media3 playback, and playback-position restoration. This is separate from online anime playback. |
| Cross-device sync and complete persistence | Planned | Current library/progress storage is not yet a complete cross-device synchronization system. |
| iOS, desktop, and Web release readiness | Validation pending | Platform-specific packaging, lifecycle, storage, and runtime validation remain. |

The regular CI workflow checks shared tests, Android Debug APK packaging, desktop packaging, and Android API 37 emulator UI smoke tests. A dedicated Sakura HLS workflow also performs focused validation. **Passing CI is necessary, but it does not mean that every live provider page or physical device has been fully accepted.**

## Features

### Manga and light novels

- Shared catalog, search, work details, and chapter/volume structure.
- Manga reading modes: vertical continuous reading, left-to-right paging, and right-to-left paging.
- Light-novel reading modes: continuous scrolling, left-to-right paging, and right-to-left paging.
- Manga pinch zoom, double-tap zoom/reset, and drag/pan interactions.
- Light-novel pagination based on actual Compose text measurement rather than estimated characters per line.
- Reading progress based on stable manga page IDs and novel content anchors/character offsets, reducing the impact of layout changes on progress restoration.
- Reader preferences for typography, spacing, and reading palettes.
- Local OpenCC dictionary-based Traditional-to-Simplified Chinese conversion; conversion runs on-device and does not require a network request.

The reader is primarily implemented in the multiplatform shared UI layer. Gesture handling, process restoration, orientation, and some physical-device cases remain part of ongoing acceptance testing.

### Anime discovery and metadata

- Anime is modeled as an independent content type, separate from manga and novel data.
- Catalog, search, details, season/line grouping, and episode metadata use provider-specific contracts.
- Registered adapters currently include Sakura Anime, AGE, OmoFun, and Bangumi for metadata.
- Provider capabilities are declared explicitly. A source that supplies catalog or episode metadata only is not automatically considered a working video source.
- Catalog metadata and episode labels do not imply that a playable media URL is available.

### Online anime playback

**Currently supported online source: Sakura Anime (Android).**

- Resolves the selected episode using the exact episode-page URL supplied by the Sakura detail page.
- Reads publicly declared HTML5 media sources and supported public player-page configuration.
- Recognizes Sakura's explicit `customHls` player declaration, including HLS manifest URLs without a `.m3u8` suffix.
- Follows at most one clearly identifiable public player iframe; it does not recursively traverse nested iframes.
- Passes the public page Referer and validated request headers to the Android player.
- Uses the AndroidX Media3 / ExoPlayer HLS module to play the HLS manifest and its referenced media segments.

**Current boundaries:**

- Sakura Anime is currently the only online anime playback source listed as supported, and support is Android-only.
- AGE and OmoFun have some provider parsing/adapter code, but online playback acceptance is not complete.
- The current Android online player supports HLS and progressive media. DASH is not yet wired into this playback Activity.
- Subtitle selection, advanced audio-track selection, downloads, a background playback service, and online playback on iOS/desktop/Web are outside the currently accepted scope.
- CI fixtures and Mock HTTP tests validate parsing and integration contracts; they do not prove that every live episode or provider will remain playable.

The Sakura HLS implementation performs bounded parsing of public pages. It does not execute JavaScript, de-obfuscate player scripts, reconstruct opaque signatures, use account credentials, or bypass DRM or other access controls. See the [V1-B.2.2 Sakura HLS implementation notes](docs/V1_B2_2_SAKURA_HLS.md).

### Android local video

- A dedicated local-video library is available from the profile area.
- Videos are selected through Android's system document picker.
- The app retains the required document read permission instead of requesting broad storage access.
- Local files are played with AndroidX Media3 / ExoPlayer.
- Playback position is saved and restored.
- Removing an item deletes only the app's library record and persisted URI grant; it does not delete the original file.

Local-file playback and Sakura online playback are separate paths, even though both use Media3 on Android. Actual format support depends on the media container, track formats, and decoders available on the device; the project does not promise codec support based only on a file extension.

The standalone media-engine project is maintained separately: [CopyACGN-Media-Engine](https://github.com/scandium0000/CopyACGN-Media-Engine). It is not yet integrated into this app.

## Architecture

- **Kotlin Multiplatform** for shared domain models, provider contracts, repositories, and application logic.
- **Compose Multiplatform** for shared UI where platform behavior permits.
- **Ktor** for bounded HTTPS networking and provider communication.
- **Ksoup** for parsing already-fetched public HTML.
- **Coil** for image loading with offline and error fallbacks.
- **AndroidX Media3** for Android local-file playback and Sakura HLS online playback.
- Platform adapters for native file access, media playback, lifecycle, and other system capabilities.

The project separates three main concerns:

1. **Catalog:** work metadata, search, details, and content structure.
2. **Reading:** manga pages, novel text blocks, reader preferences, and reading progress.
3. **Playback:** episode playback contracts, provider-specific public media resolution, and platform playback implementations.

This separation prevents the presence of a catalog entry from being mistaken for a complete reader or player implementation.

## Platforms

| Platform | Priority | Current scope |
|---|---:|---|
| Android | P0 | Primary implementation and physical-device validation target; local video and Sakura HLS online playback are currently Android-only. |
| iOS | P0 | Host/scaffold direction exists; Xcode, signing, lifecycle, media playback, and device validation remain. |
| Windows | P1 | Desktop target; packaging and runtime validation remain. |
| macOS | P1 | Desktop target; packaging and runtime validation remain. |
| Linux | P1 | Desktop build target; distribution packaging remains. |
| Web | P2 / gated | Experimental target; browser/CORS and runtime limitations apply. |

## Build

### Requirements

- JDK 21
- Android SDK for Android builds and emulator tests
- Gradle Wrapper included in the repository

### Common commands

Run from the repository root:

```bash
# Shared multiplatform tests
./gradlew :shared:allTests

# Android debug APK
./gradlew :androidApp:assembleDebug

# Desktop application
./gradlew :desktopApp:assemble
```

### Continuous integration

The [CI workflow](.github/workflows/ci.yml) runs on pushes to `main`, pull requests, and manual dispatch. It performs:

1. Shared multiplatform tests.
2. Android Debug APK assembly.
3. Desktop application assembly.
4. Android API 37 emulator UI smoke tests.
5. Upload of Android instrumentation diagnostics and the debug APK as workflow artifacts.

The [Sakura HLS workflow](.github/workflows/apply-v1b2_2-sakura-hls.yml) validates and applies focused online-playback updates. A successful build verifies only the tasks covered by the workflow. It does not certify every provider, media codec, live episode, or target platform.

## Repository map

| Path | Purpose |
|---|---|
| `shared/` | Shared domain, data, provider, state, and Compose UI. |
| `androidApp/` | Android application and Android-specific capabilities, including Media3 playback hosts. |
| `desktopApp/` | Desktop application target. |
| `webApp/` | Gated Web target. |
| `docs/PROJECT_CHARTER.md` | Product scope and project principles. |
| `docs/TECHNICAL_BASELINE.md` | Toolchain and architecture baseline. |
| `docs/PLATFORM_MATRIX.md` | Platform capabilities and validation boundaries. |
| `docs/ROADMAP.md` | Engineering milestones and deferred work. |
| `docs/C2_READING_DATA_PIPELINE.md` | Manga and light-novel reading data path. |
| `docs/C2B_READER_DESIGN.md` | Shared reader design and progress model. |
| `docs/ANDROID_LOCAL_VIDEO_V1A.md` | Android local-video implementation boundary. |
| `docs/V1_B1_PLAYBACK_CONTRACT.md` | Online anime playback contract and episode route. |
| `docs/V1_B2_PUBLIC_PLAYBACK_RESOLUTION.md` | Provider playback URL resolution rules and limitations. |
| `docs/V1_B2_2_SAKURA_HLS.md` | Sakura `customHls` parsing and Android HLS playback. |
| `THIRD_PARTY_NOTICES.md` | Third-party provenance, licenses, and attribution. |
| `licenses/` | Applicable third-party license texts. |

## Legal and content-use notice

CopyACGN is an independent software project. It is not affiliated with, sponsored by, or endorsed by any third-party content provider unless a separate written agreement explicitly states otherwise.

- Third-party names, trademarks, artwork, covers, descriptions, and works remain the property of their respective rights holders.
- Public page availability does not establish permission to copy, distribute, stream, or commercially use the referenced content.
- Provider adapters must comply with applicable law, provider terms, robots rules, and content rights. They must not bypass authentication, paywalls, DRM, geographic restrictions, CAPTCHAs, or other access controls.
- The project does not guarantee that third-party endpoints will remain available or that metadata will always be accurate.
- Before a production release, provider terms, privacy implications, content rights, and the complete dependency/license inventory must be reviewed. Development configuration is not production approval.

This notice defines project boundaries. It is not legal advice and does not replace rights clearance.

## Licensing

Original CopyACGN code and documentation are licensed under the **Apache License 2.0**. See [LICENSE](LICENSE).

Third-party components retain their own licenses and notices:

- **Copycopy-derived/adapted sources:** MIT. Applicable copyright and license notices are preserved; see `licenses/Copycopy-MIT.txt` and `THIRD_PARTY_NOTICES.md`.
- **Ksoup:** MIT. See `licenses/Ksoup-MIT.txt`.
- **AndroidX Media3:** Apache License 2.0, with upstream attribution retained.
- **Kotlin Multiplatform application template:** Apache License 2.0; provenance is documented in `THIRD_PARTY_NOTICES.md`.

The repository's Apache-2.0 license does not relicense third-party dependencies or grant rights to third-party content. A complete transitive dependency and SBOM review is still required before distributing release binaries.

## Contributing

Contributions are welcome. Please:

1. Keep shared logic platform-neutral unless a native adapter is required.
2. Add or update tests when changing provider contracts, parsing, reading progress, or playback behavior.
3. Preserve third-party source provenance and license notices.
4. Do not introduce access-control bypasses or unreviewed content providers.
5. Describe what was actually tested; distinguish CI success from physical-device acceptance.

Unless explicitly agreed otherwise in writing, new original contributions are submitted under Apache-2.0, consistent with the repository license.

---

<p align="center">
  <sub>独立开发 · Built independently · 独立開発｜Clear boundaries, reproducible builds, and maintainable multiplatform engineering.</sub>
</p>
