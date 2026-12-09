<!-- Modified by CopyACGN V1-A (2026-12-09): document Android local video playback status. -->
<p align="center">
  <img
    src="docs/copyacgn-icon.png"
    alt="CopyACGN Logo"
    width="160"
  />
</p>

<h1 align="center">CopyACGN</h1>

<p align="center">
  A unified cross-platform home for Manga, Light Novels, and Anime.
</p>

<p align="center">
  <strong>Read · Discover · Explore</strong>
</p>

---

CopyACGN is a Kotlin Multiplatform application for manga reading, light-novel reading, and anime discovery/playback across Android, iOS, desktop, and (as a separately gated target) Web.

Development uses a GitHub-first workflow: source changes are managed through GitHub, while GitHub Actions performs cloud builds and tests. GitHub Codespaces is not required.

> **法律与版权提示：** 第三方站点、名称、商标、封面及作品内容的权利归各自权利人所有。CopyACGN 不托管第三方内容，也不声称与任何第三方站点存在隶属、合作或授权关系。当前开发适配器只读取公开元数据，不绕过访问控制；使用者仍须遵守适用法律、站点条款及 robots 规则。详见[法律责任与合规声明](#法律责任与合规声明)。

## Platforms

| Platform | Priority | Delivery boundary |
|---|---:|---|
| Android | P0 | First reference build and device validation |
| iOS | P0 | macOS + Xcode runner; device/signing validation is separate |
| Windows | P1 | Desktop build and packaging validation |
| macOS | P1 | Desktop build and packaging validation |
| Linux | P1 | Linux desktop build; distributions limited to tested packages |
| Web | P2 / gated | Compose Multiplatform Web remains a beta target |

## Architecture principles

- Kotlin Multiplatform for shared domain, application, and data contracts.
- Compose Multiplatform for shared UI where platform behavior permits.
- Native adapters for media playback, file access, background work, secure storage, and other system capabilities.
- Catalog and playback capabilities are separate provider contracts.
- Local library and progress work without requiring a third-party account.
- Content rights and provider terms must be reviewed before production integrations are enabled.

## Repository documents

- `docs/PROJECT_CHARTER.md` — product scope and principles.
- `docs/TECHNICAL_BASELINE.md` — toolchain and architecture baseline.
- `docs/PLATFORM_MATRIX.md` — platform support boundaries.
- `docs/ROADMAP.md` — staged engineering plan.
- `docs/decisions/` — architecture decision records.
- `docs/COPYCOPY_DEFECT_AUDIT.md` — known defects and migration guidance from the Copycopy reference project.
- `THIRD_PARTY_NOTICES.md` — source provenance and attribution rules.

## Build commands

```bash
./gradlew :shared:allTests
./gradlew :androidApp:assembleDebug
./gradlew :desktopApp:assemble
```

## Current status

- A0 architecture and licensing baseline: documented.
- A1 KMP/CMP scaffold: generated from a pinned official Kotlin template.
- A2 shared domain, provider contracts, deterministic offline fixtures, in-memory repositories, and regression tests: implemented.
- A3 shared Compose GUI: implemented for home, category, deterministic local sorting, search, work detail, library, and appearance settings. The GUI uses the A2 repositories rather than hard-coded screen output. Home includes swipeable featured work banners and horizontal recommendations; covers load through Coil with readable offline/error fallbacks. Content-type filters are shared by catalog, search, and library, and chapter/episode ordering is available in details.
- Anime remains an independent `ANIME` branch with season/episode models and an offline fixture. Providers explicitly declare supported content types: the CopyManga adapter declares only manga and light novels, so selecting Anime never sends a misleading anime search to that service. The confirmed Yinghua site now supplies a public-HTML anime catalog, search, details, covers and episode/line structure. AEG 天使 is not integrated because no exact site entry has been confirmed. No playback adapter or media-address extraction is enabled.
- C1 cloud catalog foundation includes shared Ktor failover, business-verified endpoint health, manga/light-novel catalog and search, details, manga chapters and novel volumes. The development app starts with `内置镜像站`, which combines CopyManga manga/light novels with Yinghua public anime metadata; deterministic offline Fixtures remain available in `我的 / 数据源`. This development default does not mean that production rights, provider terms, or release review has passed.
- C1 automated coverage uses fixtures and MockEngine. Live endpoints are untrusted, changeable dependencies; smoke-test observations are not availability guarantees. Web runtime access additionally depends on CORS/browser restrictions.
- The regular CI workflow runs Shared tests, Android Debug APK packaging, and the Desktop build, and uploads `CopyACGN-Android-debug` when all required steps succeed.
- Library and progress repositories are still in-memory; SQLDelight persistence and migrations are not implemented.
- Android V1-A adds a local video library and Media3-based file playback with persisted resume position. Remote/site playback, CME integration, subtitles, and non-Android players remain future work. Local-novel import and other deferred reader work remain incomplete. Catalog access does not imply content or playback capability.
- iOS and Web remain separate platform validation gates.

## 法律责任与合规声明

- **独立性与权利归属：** CopyACGN 是独立技术项目，与 CopyManga、樱花动漫或其他第三方站点不存在已被声明或默示的隶属、赞助、合作或内容授权关系。第三方名称、商标、封面、作品介绍及其他内容归各自权利人所有。
- **不托管、不转发内容：** 本项目不在服务器上托管第三方作品，不转发视频流。当前樱花适配器只解析无需登录即可访问的公开 HTML 元数据，用于目录、搜索、详情、封面链接和剧集结构；不执行网页脚本，不提取或提供播放地址。
- **不绕过访问控制：** 适配器不携带账号、Cookie、Authorization 或设备标识，不绕过登录、验证码、付费、DRM、地域限制或其他技术／访问控制，也不降低 TLS 证书校验。
- **抓取边界：** 使用者和贡献者必须遵守适用法律、第三方站点条款、robots 规则及内容许可。实现保留请求超时、响应大小限制、串行低频率请求和失败冷却。禁止批量抓取、绕过限制、商业滥用、侵权传播或将解析结果用于训练模型。
- **可用性与合法性分离：** 页面可访问不代表内容已获授权，不代表播放合法或可用，也不构成对站点持续可用、数据准确或适配长期有效的保证。第三方页面结构变化可能导致功能失效。
- **开发状态：** 开发版默认启用内置组合源只是为了联调，不表示内容权利、隐私、站点条款或生产发布审查已经通过。正式发布前必须完成并记录相应审查；必要时应移除或禁用适配器。
- **责任保留：** 本声明是风险提示，不构成任何内容授权、法律意见或免责依据，也不能免除使用者、分发者和贡献者各自依法应承担的责任。如权利人提出有效异议，应停止相关访问或分发并处理移除事宜。

## Licensing

Original CopyACGN code and documentation are intended to be released under Apache License 2.0. Third-party code retains its own license and attribution. Copycopy-derived files, if migrated, must retain their applicable MIT notices; see `licenses/Copycopy-MIT.txt`. Ksoup is used under the MIT License; see `licenses/Ksoup-MIT.txt`.
