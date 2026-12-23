# MPV Native Dependency Provenance

Reviewed on 2026-12-21. This records verified artifact identity, readable binary
metadata, and a partial set of upstream license materials. It is not a complete
corresponding-source distribution or a statement that redistribution compliance
has been completed. No native libraries were rebuilt for this review.

## Artifact Identity

| Field | Verified value |
|---|---|
| Hanjm path | `app/mpv-android-lite-0.1.7.aar` |
| Size | `26,515,403` bytes |
| SHA-256 | `8147B35968F88C3E31F4E8D099A13224C2F399F894CD5AE7939B7E452369E374` |
| Git blob object ID | `ad4f73d4faeb671c023e4e063a930abd63cc7aed` |
| Upstream repository | `misaka10032w/Han1meViewer` |
| Upstream path | `app/libs/mpv-android-lite-0.1.7.aar` |

The local Hanjm artifact has the same SHA-256 as the local Han1meViewer checkout
at revision `b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e`. Its Git blob object ID
matches that upstream path at both fixed revisions below:

- [b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e](https://github.com/misaka10032w/Han1meViewer/blob/b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e/app/libs/mpv-android-lite-0.1.7.aar)
- [4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122](https://github.com/misaka10032w/Han1meViewer/blob/4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122/app/libs/mpv-android-lite-0.1.7.aar)

This confirms which Han1meViewer binary was reused. It does not independently
prove which complete source trees, patches, or build inputs produced that binary.

The AAR contains `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64` directories.
Each contains these eleven libraries: `libavcodec.so`, `libavdevice.so`,
`libavfilter.so`, `libavformat.so`, `libavutil.so`, `libc++_shared.so`,
`libmpv.so`, `libplayer.so`, `libpostproc.so`, `libswresample.so`, and
`libswscale.so`. These are the contents of the dependency, not a claim that the
release APK includes all four architectures; Hanjm filters its release ABI
separately in `app/build.gradle.kts`.

The outer AAR and the entries in its nested `classes.jar` did not contain a
`LICENSE`, `COPYING`, corresponding-source offer, or native source manifest
during this review. The AAR also includes `assets/cacert.pem` and
`assets/subfont.ttf`; their provenance is not established by the library version
strings below.

## Metadata Read From The Artifact

These are exact printable strings read from the AAR's `jni/arm64-v8a` entries
without executing or modifying them:

| Entry | Observed string |
|---|---|
| `libmpv.so` | `mpv v0.42.0` |
| `libavformat.so` | `FFmpeg version n7.1.1` |
| `libavcodec.so` | `libavcodec license: GPL version 3 or later` |
| `libavutil.so` | `libavutil license: GPL version 3 or later` |
| `libavcodec.so`, `libavformat.so` | `--enable-gpl --enable-version3` in the embedded configure arguments |

The embedded FFmpeg configure arguments also include `--enable-mbedtls`,
`--disable-static`, and `--enable-shared`, plus the component selections found
in the supplied [`ffmpeg-trimmed.sh`](ffmpeg-trimmed.sh). The binary records
build paths under `/home/nekotofu/mpv-lite/buildscripts/`.

Version strings and matching configuration flags support the version and
GPL-enabled-build attribution. They are not a complete native license
inventory, proof that the sources are unmodified official tags, or proof of a
reproducible build.

See [`BUILD_INPUTS.md`](BUILD_INPUTS.md) for the ARM64 per-library hashes,
build IDs, dynamic dependencies, build metadata, and comparison with the
wrapper's default dependency values. It distinguishes artifact metadata from
values that are merely declared by the wrapper baseline.

## Supplied Build Notes

Han1meViewer revision `4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122` supplies:

- [`docs/mpv-trim/PLAN.md`](https://github.com/misaka10032w/Han1meViewer/blob/4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122/docs/mpv-trim/PLAN.md)
- [`docs/mpv-trim/ffmpeg-trimmed.sh`](https://github.com/misaka10032w/Han1meViewer/blob/4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122/docs/mpv-trim/ffmpeg-trimmed.sh)

Their local copies are [`PLAN.md`](PLAN.md) and
[`ffmpeg-trimmed.sh`](ffmpeg-trimmed.sh). The notes describe a custom
`abdallahmehiz/mpv-android` v0.1.7-based build upgraded to MPV v0.42.0,
FFmpeg n7.1.1, and NDK r28b, followed by a 2026-12-14 build-ID rebuild.
The inspected fixed Han1meViewer tree contains the binary and these notes,
not the complete custom native build tree.

The notes refer to author-local `~/mpv-lite` and `D:\fftrim` build locations.
These are descriptions supplied by upstream, not paths verified on the Hanjm
build computer. The complete reachable Git history of Han1meViewer was fetched
and audited on 2026-12-21; it contains the AAR and the two documentation files,
but none of the five author-local top-level scripts listed below. `D:\fftrim`
is also absent on this build computer. This makes the source-material gap
concrete rather than a shallow-clone uncertainty.

## Official Source References

The following fixed official references were accessible during the review:

| Project | Tag | Commit |
|---|---|---|
| [mpv-android wrapper](https://github.com/abdallahmehiz/mpv-android/tree/f816b5fc681f3df8c0787c998665e67311c7d094) | `v0.1.7` | `f816b5fc681f3df8c0787c998665e67311c7d094` |
| [MPV](https://github.com/mpv-player/mpv/tree/b0841e8c4d156b8403dc1876c4cbd9011eb583f3) | `v0.42.0` | `b0841e8c4d156b8403dc1876c4cbd9011eb583f3` |
| [FFmpeg](https://github.com/FFmpeg/FFmpeg/tree/db69d06eeeab4f46da15030a80d539efb4503ca8) | `n7.1.1` | `db69d06eeeab4f46da15030a80d539efb4503ca8` |
| [libplacebo](https://github.com/haasn/libplacebo/tree/4385609bba1e939f194a288826f0c4b35a504f33) | Embedded `v7.393.0`, based on `v7.387.0-91-g4385609b` | `4385609bba1e939f194a288826f0c4b35a504f33` |

These source references are not represented as the complete corresponding
source for the custom AAR. In particular, the wrapper's fixed
[`buildscripts/include/depinfo.sh`](https://github.com/abdallahmehiz/mpv-android/blob/f816b5fc681f3df8c0787c998665e67311c7d094/buildscripts/include/depinfo.sh)
sets its CI FFmpeg version to `n7.0.2`, not the artifact's `n7.1.1`. Its
[`download-deps.sh`](https://github.com/abdallahmehiz/mpv-android/blob/f816b5fc681f3df8c0787c998665e67311c7d094/buildscripts/include/download-deps.sh)
clones MPV, libass, and libplacebo without fixed commits. Merely fetching this
wrapper tag today would therefore not recover all inputs of the custom AAR.
The artifact itself embeds the FFmpeg commit prefix `db69d06eee` and MPV's
libplacebo prefix `4385609b`; the FFmpeg prefix matches the official n7.1.1
commit, and the libplacebo prefix resolves to the official commit above.
Neither prefix proves that the original build used an unmodified checkout.

The fixed wrapper baseline declares NDK r28b / `28.1.13356709`, SDK platform
35, SDK build-tools 35.0.0, Lua 5.2.4, libunibreak 6.1, HarfBuzz 11.2.0,
FriBidi 1.0.16, FreeType 2.13.3 and mbedTLS 3.6.3. Of these, NDK r28b,
Lua, HarfBuzz, FriBidi and mbedTLS versions also appear in the AAR's readable
metadata. The wrapper baseline's FFmpeg ref differs from the binary; other
baseline values must not be mistaken for proof of the custom build's exact
inputs. See `BUILD_INPUTS.md`.

## Included Partial License Materials

The following files are verbatim copies of the named files at the official
fixed commits above. Their contents are not replaced with Hanjm attribution
headers; the source mapping is recorded here instead:

| Local file | Official source |
|---|---|
| [`licenses/mpv-android-v0.1.7-MIT.txt`](../../licenses/mpv-android-v0.1.7-MIT.txt) | [wrapper `LICENSE`](https://github.com/abdallahmehiz/mpv-android/blob/f816b5fc681f3df8c0787c998665e67311c7d094/LICENSE) |
| [`licenses/MPV-v0.42.0-Copyright.txt`](../../licenses/MPV-v0.42.0-Copyright.txt) | [MPV `Copyright`](https://github.com/mpv-player/mpv/blob/b0841e8c4d156b8403dc1876c4cbd9011eb583f3/Copyright) |
| [`licenses/MPV-v0.42.0-GPL-2.0.txt`](../../licenses/MPV-v0.42.0-GPL-2.0.txt) | [MPV `LICENSE.GPL`](https://github.com/mpv-player/mpv/blob/b0841e8c4d156b8403dc1876c4cbd9011eb583f3/LICENSE.GPL) |
| [`licenses/FFmpeg-n7.1.1-GPL-3.0.txt`](../../licenses/FFmpeg-n7.1.1-GPL-3.0.txt) | [FFmpeg `COPYING.GPLv3`](https://github.com/FFmpeg/FFmpeg/blob/db69d06eeeab4f46da15030a80d539efb4503ca8/COPYING.GPLv3) |

The MIT wrapper notice applies to that upstream wrapper source, not to all
native libraries in its AAR. The included MPV GPLv2 text describes MPV's
upstream licensing; it does not offer a GPLv2-only alternative for the
GPLv3-or-later FFmpeg binary. MPV's `Copyright` also describes LGPL build
conditions and per-file licenses. Those conditions and all linked dependency
licenses have not been independently inventoried for this artifact.
FFmpeg's fixed [`LICENSE.md`](https://github.com/FFmpeg/FFmpeg/blob/db69d06eeeab4f46da15030a80d539efb4503ca8/LICENSE.md)
explains its `--enable-gpl` and `--enable-version3` choices.

The added texts are partial license materials only. They are not native source
code, do not establish that the wrapper source matches every compiled wrapper
class, and do not resolve the remaining source-distribution requirements.

## Outstanding Materials

An additional public-upstream check found the pinned commit at `main`; all seven visible feature/fix branches were behind `main`. The reachable history had no `.gitmodules` or the author-local build scripts listed below. The checked v1.5.5 and v1.7.0 release assets and CI upload only APKs. The recursive source trees exposed the AAR and trim notes, but no matching native source bundle, exact dependency lock, or corresponding build recipe. These checks do not supply the missing materials.

- The exact custom source trees, all local modifications, and dependency
  revisions actually used for the AAR, rather than only version strings and
  general upstream tags.
- The complete build and packaging scripts referenced by `PLAN.md` but absent
  from the full reachable Han1meViewer history: `build_all.sh`,
  `start_buildid.sh`, `patch_buildid.py`, `fix_libcpp.sh`, and
  `check_symbols_archive.sh`, together with their configuration inputs and
  dependency manifests. The upstream notes describe these as author-local
  `D:\fftrim`/`~/mpv-lite` files, but do not distribute them in the repository.
- A fixed inventory for linked components, including libass, libplacebo,
  FreeType, FriBidi, HarfBuzz, libunibreak, Lua, mbedTLS, the Android C++ runtime,
  and any other bundled or statically linked components. Values from the
  wrapper's baseline `depinfo.sh` are not independently verified build inputs.
- Applicable copyright notices and license texts for that exact inventory,
  including bundled assets, and the complete corresponding native source
  distribution with the scripts needed to build and install it.
- Verification of those distribution materials against the shipped binary.

Do not treat this provenance record or the added license texts as completion
of these outstanding items, and do not relicense the AAR as Apache-2.0 or MIT.
