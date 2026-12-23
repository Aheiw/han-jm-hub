# Third-party notices

## JMComic-Api-Java

Version `v1.1.15`, by JUKOMU, MIT License. Used as an external Maven dependency (`jmcomic-android-support`, which brings the API and core modules); no upstream source files are copied into this repository.

The full MIT license text is included in [`licenses/JMComic-Api-Java-MIT.txt`](licenses/JMComic-Api-Java-MIT.txt).

## JQ-Viewer

JQ-Viewer by JUKOMU, revision `8ecd24e4fd253dbab0bcbf9ea7d99b5f07bea9fa`, MIT.
The account, favorites, categories and comment calls in `JmAccount.kt` and
`JmRepository.kt` adapt `ApiService.java` for Kotlin coroutines and Compose.
`ComicBatch.kt` adapts the ID extraction rules in `src/utils/batchParse.ts`,
preserving the first occurrence and limiting identifier length.
The [MIT license](licenses/JQ-Viewer-MIT.txt) accompanies this distribution.
`ArchiveExportPlanner.java`, `ComicInfo.java` and `ComicInfoCodec.java` from
the same revision provide CBZ page layout and metadata. `JmLogin.kt` and
`ComicBatch.kt` adapt the upstream credential and ML Kit OCR integration.

The reader-cache review additionally uses revision
`6caecd109aa9c0bfdc47ff4c08a2351015ee376d` (MIT). Its
`android/app/src/main/java/io/github/jukomu/feature/cache/ImageCache.java`,
`DiskImageCache.java`, `feature/preload/NetworkImageTaskScheduler.java`, and
`src/views/ReaderPage.vue` inform Hanjm's cache layering and preload behavior.
`BoundedPageByteCache.kt`, `ReaderChapterManifest.kt`, the reader-cache path in
`JmRepository.kt`, `ComicScreen.kt`, and `ReaderPrefetch.kt` use a native Kotlin
write-through page cache, a cached chapter image manifest, and a configurable
directional page window with cancellation of stale prefetch jobs rather than
copying JQ's SQLite/web-response implementation. `PriorityRequestScheduler.kt`
adapts `NetworkImageTaskScheduler.java`'s coalescing and demand-priority
behavior for suspend-based Kotlin requests: visible pages can promote queued
prefetches and take a logical slot from lower-priority work, with three logical
slots and a bounded twelve-request physical ceiling. Canceled queued demands
are removed; already-started fetches finish so they can be reused or cached.
Downloads share the scheduler below visible-page requests and above speculative
prefetches. Page bytes and manifests have separate limits of 256 MiB and 4 MiB.
These changes keep automatic reading cache files separate from explicit downloads.
`ChapterExport.kt` additionally adapts `ExportService.normalizeExportChapters`
from this revision to validate and order same-album multi-chapter exports. The
existing upstream archive planner and ComicInfo codec provide CBZ chapter
directories and metadata for native PDF/CBZ merge and page-count volumes.
`ExportedChapterFiles.kt` adapts the same revision's
`feature/localfile/management/LocalFileManagementService.java` distinction
between record removal and physical deletion, strict document-provider queries,
and availability checks. Its PDF check follows `PdfFileValidator.java`'s page
count and per-page access validation using Android's `PdfRenderer` (Hanjm's
minimum Android version is 8.0, so no additional pre-8.0 PDFBox fallback is
included). Existing upstream `CbzDocumentService.java`, `LocalFileRef.java`,
and `LocalFileRefResolver.java` supply archive validation and file references.
The native file list remembers each exported volume URI separately from export
task history and opens its reading copy through Hanjm's existing offline reader.

## Coil

Coil 3 (`coil-compose` and `coil-network-okhttp`) is used for remote cover images and is distributed under the Apache License 2.0.

## Han1meViewer

Parts of the Hanime search/detail parser and video-card presentation are adapted from
Han1meViewer by Yenaly Liew, Apache License 2.0. Upstream source revision:
`b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e`.

Adapted files: `app/src/main/java/app/dualdeck/hanjm/data/HanimeSiteParser.kt` and
`app/src/main/java/app/dualdeck/hanjm/ui/HanimeVideoCard.kt`. The Hanime endpoints in
`HanimeRepository.kt` also follow upstream's `HanimeBaseService` and `HanimeMyListService`
routes and form fields. Account list parsing, pagination, like and watch-later state
use the corresponding patterns from `Parser.kt` with local account checks.
`Discussion.kt` adapts comment and reply parsing. `HanimeSiteParser.kt` and
`HanimeRepository.kt` also adapt playlist browsing and membership changes.
The six option files `brands.json`, `duration.json`, `genre.json`,
`release_date.json`, `sort_option.json` and `tags.json` under
`app/src/main/assets/search_options/` are copied from Han1meViewer.
`VideoFilters.kt` reads those resources for a Compose filter sheet.
Series selection adapts both playlist layouts in `Parser.hanimeVideoVer2`.
Preview filtering follows upstream's `getHanimePreviewFromSearch` genre query.
These files were modified for DualDeck's data models, host policy, Compose layout, and
Media3 playback. Video comment and subscription actions adapt `HanimeCommentService`
and `HanimeSubscriptionService`. `MpvPlayer.kt` adapts `MpvKernel.kt`.

The native Compose player interaction update additionally adapts revision
`4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122` (Apache-2.0), specifically:

- `ui/player/video/PlayerGestureLayer.kt` to Hanjm's `VideoPlayerGestures.kt`.
- `ui/player/video/HanimeVideoPlayer.kt`, `PlayerControls.kt`, and
  `ui/player/HanimePlayerController.kt` behavior to Hanjm's
  `HanimeNativeScreen.kt:PlayerFrame`, `HanimePlayerSurface`, and `MpvPlayer.kt`.
- `ui/player/video/PlayerSideSheets.kt`, `logic/entity/HKeyframeEntity.kt`, and
  the local add/edit/delete flow in `ui/video/screen/VideoRouteHostScreen.kt`
  to Hanjm's `ui/HanimeKeyframes.kt` and `data/HanimeKeyframes.kt`.
- `ui/component/content/LoadingContent.kt` and
  `ui/component/animation/SittingCatLoadingAnimation.kt` to
  `ui/HanimeLoading.kt`; the `h_chan_loading.webp` and
  `h_chan_loading_small.webp` resources and Chinese loading hints are copied
  for native Compose loading states and image placeholders.
- `ui/player/video/KeyframeCountdown.kt` to
  `ui/HanimeKeyframeCountdown.kt`, connected to both native fullscreen players.
- `ui/settings/screen/PlayerSettingsScreen.kt` and `MpvPlayerSettingsScreen.kt`
  to `ui/HanimePlayerOptions.kt`, with native preference storage and controls.
- `ui/settings/screen/DownloadSettingsScreen.kt`,
  `ui/settings/viewmodel/DownloadSettingsViewModel.kt`, and
  `logic/network/interceptor/SpeedLimitResponseBody.kt` to the native controls
  in `ui/HanimeDownloadSettings.kt`, persistent settings in
  `data/DownloadManagement.kt`, and `data/RateLimitedDataSource.kt`. Video
  downloads retain the upstream speed choices and configurable parallel count;
  the native downloader also supports automatic series grouping and new-group
  collapse preferences.
- `util/file/SafFileManager.kt` and `HFileManager.kt` directory and naming
  behavior to `data/VideoDownloadFiles.kt`, `OfflineLibrary.kt`, and
  `ui/VideoDownloadLocation.kt`. Hanjm copies completed single-file downloads
  from its internal Media3 cache to a user-selected document tree.

The source paths above are relative to upstream's
`app/src/main/java/com/yenaly/han1meviewer/`. The modified Hanjm implementation
uses local gesture arithmetic, Media3/MPV controls, and playback preferences for
double-tap play/pause, hold-to-boost, seeking, volume/brightness, loop, start-over,
and auto-next behavior. Local keyframes are stored in app-private preferences and
can be added at the paused playhead, edited, deleted, or used to seek in either
player kernel, with an optional fullscreen countdown prompt. Community
keyframe sharing is not included. The fixed upstream root `LICENSE` is Apache-2.0; the inspected
player, keyframe entity, and route-host source files do not declare a different
GPL license.

The full upstream license text is included in
[`licenses/Han1meViewer-Apache-2.0.txt`](licenses/Han1meViewer-Apache-2.0.txt).

## Compose Avatar Cropper

`cn.mucute:compose-avatar-cropper:1.0.0` by mucute (Copyright 2024) is used
for the native Han1me avatar crop interaction. It is distributed under Apache-2.0.
The full Apache-2.0 license text is included in
[`licenses/Han1meViewer-Apache-2.0.txt`](licenses/Han1meViewer-Apache-2.0.txt);
the dependency-specific copyright and license notice is in
[`licenses/Compose-Avatar-Cropper-Apache-2.0.txt`](licenses/Compose-Avatar-Cropper-Apache-2.0.txt).

## Anime4K

The nine `.glsl` files in `app/src/main/assets/shaders/` are copied unchanged
from Han1meViewer revision `b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e`.
The CNN and highlight shaders retain the MIT notices and copyright
(c) 2019-2021 bloc97. The two `AutoDownscalePre` shaders retain their
upstream public-domain/Unlicense dedication. The full MIT license is included in
[`licenses/Anime4K-MIT.txt`](licenses/Anime4K-MIT.txt), bundled in the APK.

`ui/HanimeAnimeShaders.kt` adapts that revision's
`util/ui/AnimeShaders.kt` and `MpvKernel.setSuperResolution` under Apache-2.0.
The original performance/quality shader order and MPV `change-list` commands
are retained. Hanjm copies the selected files lazily into private storage,
defaults to off, persists the choice, and offers the same three modes from
MPV controls and the native player settings.

## MPV And FFmpeg Native Dependency

`app/mpv-android-lite-0.1.7.aar` is reused unchanged from Han1meViewer's
`app/libs/mpv-android-lite-0.1.7.aar` at revisions
`b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e` and
`4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122`. Its size is 26,515,403 bytes,
SHA-256 is `8147B35968F88C3E31F4E8D099A13224C2F399F894CD5AE7939B7E452369E374`,
and Git blob object ID is `ad4f73d4faeb671c023e4e063a930abd63cc7aed`.
Readable metadata in its ARM64 libraries identifies MPV v0.42.0, FFmpeg
n7.1.1, FFmpeg's `GPL version 3 or later` license string, and
`--enable-gpl --enable-version3` configure arguments. These native components
have separate licenses from Han1meViewer's Apache-2.0 Kotlin code and
JQ-Viewer's MIT code.

[`third-party/mpv/PROVENANCE.md`](third-party/mpv/PROVENANCE.md) records the
artifact checks, fixed official source references, supplied build notes, and
unresolved source and dependency inventory.
[`third-party/mpv/BUILD_INPUTS.md`](third-party/mpv/BUILD_INPUTS.md) records
the verified ARM64 library hashes, build IDs, dynamic dependencies and build
metadata alongside wrapper-baseline values that are not proven custom inputs.
The wrapper's official v0.1.7 baseline alone does not reproduce this custom
binary.

Partial license materials copied verbatim from fixed official source commits
are included as [`mpv-android-v0.1.7-MIT.txt`](licenses/mpv-android-v0.1.7-MIT.txt),
[`MPV-v0.42.0-Copyright.txt`](licenses/MPV-v0.42.0-Copyright.txt),
[`MPV-v0.42.0-GPL-2.0.txt`](licenses/MPV-v0.42.0-GPL-2.0.txt), and
[`FFmpeg-n7.1.1-GPL-3.0.txt`](licenses/FFmpeg-n7.1.1-GPL-3.0.txt).
The provenance record maps each text to its exact upstream file. The MIT
notice covers the upstream wrapper source, not every native dependency.

These texts and the verified binary origin are not a complete corresponding
native source distribution or a complete license inventory. Exact custom
build scripts, patches, locked dependency revisions, other applicable notices,
and corresponding-source completeness remain unresolved. Redistribution
compliance has not been declared complete, and this notice does not relicense
the native dependencies as Apache-2.0 or MIT.

## Release status

The local ARM64 APK is signed with the Android debug certificate and is a test
artifact, not a production release. Public distribution needs an owner-managed
release key and a final package, ABI, signature, and SHA-256 check.

The AAR is not stored in this source tree. If it is missing, Gradle retrieves
the byte-identical artifact from the pinned Han1meViewer commit
`4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122` and verifies SHA-256
`8147b35968f88c3e31f4e8d099a13224c2f399f894cd5ae7939b7e452369e374`.
Thus an online clean checkout can obtain this build input; an offline build
needs the verified AAR already present. Retrieval does not provide the exact
custom native source, complete dependency inventory, or corresponding-source
materials described above, and does not establish redistribution compliance.

No license has been assigned to Hanjm-owned source files. The licenses above
cover third-party material only. The project owner must choose and add a
project license before presenting Hanjm source as reusable.

Android runtime testing used an Android 15 x86_64 emulator; no ARM64 device was
available. Han1me live search and playback also remain unverified when the
site responds with a Cloudflare challenge. Fixture tests do not replace those
checks. Do not describe either item as passed.
