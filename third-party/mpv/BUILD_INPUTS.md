# MPV AAR Build Input Evidence

Reviewed on 2026-12-21. This is an evidence inventory for the reused
`app/mpv-android-lite-0.1.7.aar`, not a reconstruction of its complete build.
See [`PROVENANCE.md`](PROVENANCE.md) for artifact identity, source references,
license material, and outstanding requirements.

## Inputs Supported By The Binary

The following metadata was read from the AAR's ARM64 ELF entries without
executing or changing the libraries:

| Input or output | Evidence |
|---|---|
| Android target API | `.note.android.ident` reports API 21 in the ten native files built with the NDK recorded below. |
| NDK | Ten native files report NDK `r28b`, build `13356709`. |
| Compiler/linker | Those ten files' `.comment` report Android Clang `19.0.0` and LLD `19.0.0`. |
| MPV | `libmpv.so` contains `mpv v0.42.0`. Its enabled-feature string includes `gpl`, `libass`, `libplacebo`, and `lua`. |
| FFmpeg | `libavformat.so` contains `FFmpeg version n7.1.1`; the embedded configure arguments identify target `aarch64-linux-android21` and include `--enable-gpl --enable-version3 --enable-mbedtls`. |
| Additional embedded component metadata | MPV strings include Lua `5.2.4`, FriBidi `1.0.16`, HarfBuzz `11.2.0`, and libplacebo `v7.393.0 (v7.387.0-91-g4385609b)`. `libavformat.so` contains `Mbed TLS 3.6.3`. No exact libass version was established. These strings identify reported versions, not complete source revisions or all build inputs. |
| FFmpeg commit prefix | The wrapper's embedded `Utils` value is `db69d06eee`; this is the prefix of the official FFmpeg n7.1.1 commit `db69d06eeeab4f46da15030a80d539efb4503ca8`. The binary string alone does not establish an unmodified checkout. |
| libplacebo commit prefix | The MPV build string ends in `g4385609b`, matching the prefix of official libplacebo commit `4385609bba1e939f194a288826f0c4b35a504f33`. This supports the source revision identity, not absence of local changes. |
| FFmpeg component selection | Embedded configure arguments match the component options in the supplied `ffmpeg-trimmed.sh`: HTTP/TLS/HLS and listed demuxers, decoders, parsers, bitstream filters and filters. The binary itself remains the authority for only the arguments retained in those strings. |

## ARM64 Native File Digests And Build IDs

SHA-256 values cover each AAR entry's exact uncompressed `.so` bytes. Build IDs
were read from `.note.gnu.build-id`.

| AAR entry | Bytes | SHA-256 | GNU build ID |
|---|---:|---|---|
| `libavcodec.so` | 3,337,512 | `825F00E86F0BFF32FB9665F8A3C0E9B3293C7E0D0EAD143002962EEAD344CAD7` | `bd9ddb90c1174b91` |
| `libavdevice.so` | 10,496 | `852B801C3B9930EE4A63E763D45C02663822CEEBD323C0EFFDC8B93EDFC040D0` | `df9972349b6e4527` |
| `libavfilter.so` | 171,584 | `4CD610A93D49825C30FAF590DF4DF7108742B5427E93C64918CD3AD7F55D13BF` | `4b803fbe82362054` |
| `libavformat.so` | 1,359,096 | `7CB5216D0FBE1E36555FBB9712070AAA7376E4AD38A41E2F5CD9007B40D191A1` | `797e53398ffe4f29` |
| `libavutil.so` | 726,632 | `26514DC14F44ABC5E4DD1CA46199F6DA7054715B087AD12681D101AF2AB840AD` | `df34f57790319f88` |
| `libc++_shared.so` | 1,253,544 | `AD74BF43EB1FD576518168F664AD16A74E00EEDA9595875C33DD87F6DD197869` | `725db191d65be59dc18ddb3238f9e749442844a4` |
| `libmpv.so` | 6,024,736 | `C922932F2968BE3830B095877CF3C6922045873CD832788ED355C53B5ACA9A15` | `978ea51b7eee282c` |
| `libplayer.so` | 33,168 | `0B4B044EBFD922E7A3BD44EB276A98D93C62ADCFF5D28516D9A84336A654B831` | `612e7a43b48d541050111194d919a5dc7a53f6a2` |
| `libpostproc.so` | 39,048 | `9CF0B055FC2A03E94380399113AEF5C613F71BCBA3DFD0E6C0D737777B2E75AB` | `9af4cd4f7b317295` |
| `libswresample.so` | 98,848 | `1B1416BD985983856D2F39EFB7FA09CAA0237631ADC5125E0A6349DB8A6559BD` | `32bfbcbec5304273` |
| `libswscale.so` | 759,080 | `1532904319447EBFD047BC0532FA6969DDD09328CC11960B415906DA2672187F` | `89c0471885e5d692` |

## Dynamic Library Dependencies

`DT_NEEDED` entries observed on ARM64:

| AAR library | Needed libraries |
|---|---|
| `libavcodec.so` | `libswresample.so`, `libavutil.so`, `libm.so`, `libandroid.so`, `libmediandk.so`, `libdl.so`, `libc.so` |
| `libavdevice.so` | `libavformat.so`, `libavutil.so`, `libc.so` |
| `libavfilter.so` | `libavutil.so`, `libc.so`, `libswresample.so`, `libswscale.so` |
| `libavformat.so` | `libavcodec.so`, `libavutil.so`, `libm.so`, `libz.so`, `libc.so` |
| `libavutil.so` | `libandroid.so`, `libc.so`, `libdl.so`, `libm.so` |
| `libc++_shared.so` | `libc.so`, `libdl.so`, `libm.so` |
| `libmpv.so` | `libm.so`, `libz.so`, `libavcodec.so`, `libavfilter.so`, `libavformat.so`, `libavutil.so`, `libdl.so`, `libc++_shared.so`, `libswresample.so`, `libswscale.so`, `libandroid.so`, `libavdevice.so`, `libOpenSLES.so`, `libEGL.so`, `libc.so` |
| `libplayer.so` | `libswscale.so`, `libavcodec.so`, `libmpv.so`, `liblog.so`, `libGLESv3.so`, `libEGL.so`, `libc.so`, `libm.so`, `libc++_shared.so`, `libdl.so` |
| `libpostproc.so` | `libavutil.so`, `libc.so` |
| `libswresample.so` | `libavutil.so`, `libc.so`, `libm.so` |
| `libswscale.so` | `libavutil.so`, `libc.so`, `libm.so` |

This is the dynamic dependency list only. It does not enumerate static
dependencies linked into a `.so`.

## Differences From The Wrapper Baseline

At official wrapper commit `f816b5fc681f3df8c0787c998665e67311c7d094`,
`buildscripts/include/depinfo.sh` records:

| Baseline input | Wrapper value | Binary evidence |
|---|---|---|
| NDK | r28b / `28.1.13356709` | Ten libraries report r28b / build `13356709`, matching the wrapper baseline. |
| Android platform | 35 | Native ELF note reports minimum target API 21; wrapper SDK platform setting is not the NDK target API. |
| FFmpeg CI ref | n7.0.2 | Binary reports n7.1.1 and embedded commit prefix `db69d06eee`. |
| Lua | 5.2.4 | Same version appears in MPV and Lua metadata strings. |
| libunibreak | 6.1 | No exact libunibreak version string was established in the inspected artifact. |
| HarfBuzz | 11.2.0 | Same version string appears in MPV metadata. |
| FriBidi | 1.0.16 | Same version string appears in MPV metadata. |
| FreeType | 2.13.3 | The binary exposes FreeType version-format strings, but no exact version was established in this review. |
| mbedTLS | 3.6.3 | Same version string appears in FFmpeg metadata. |

The wrapper's fixed `download-deps.sh` clones MPV, libass, and libplacebo
without checking out fixed revisions. It also clones FFmpeg; its checkout of
`n7.0.2` occurs only when `IN_CI=1`, while the script defaults `IN_CI` to `0`.
The custom FFmpeg trim script in this repository is supplied by Han1meViewer
documentation; it is not part of the wrapper's baseline tag. These facts
explain why the wrapper tag and its `depinfo.sh` are useful references but not
a lockfile for the shipped AAR.

## Runtime Library Note

Unlike the other ten ARM64 `.so` files, `libc++_shared.so` reports NDK
`r27-beta1`, build `11883388`, in `.note.android.ident`. Its `.comment` contains
both Clang `19.0.0` and Clang `18.0.1` entries. This is a confirmed metadata
difference in the AAR. The exact source or package from which this runtime was
obtained was not established; do not infer a packaging error from this alone.

## Inputs Still Not Established

- The exact source commits and patches used for MPV, FFmpeg, libass, libplacebo,
  and all other bundled or statically linked native dependencies. Version
  strings and commit prefixes do not prove clean source checkouts.
- Exact commits for FreeType, FriBidi, HarfBuzz, libunibreak, Lua and mbedTLS
  in this custom AAR; some version strings are visible, but their full commit
  IDs and local modifications are not.
- The matching r27-beta1 `libc++_shared.so` provenance and the precise source
  used for the runtime in every other ABI.
- The custom top-level build/packaging scripts mentioned by the upstream notes
  (`build_all.sh`, `start_buildid.sh`, `patch_buildid.py`, `fix_libcpp.sh`,
  `check_symbols_archive.sh`), and all of their patches, manifests and
  configuration inputs. The complete reachable Han1meViewer Git history was
  fetched and audited on 2026-12-21; these files are not present there. The
  notes describe them as author-local `D:\fftrim`/`~/mpv-lite` material, which
  is not available on this build computer.
- Source/build inputs and notices for `assets/cacert.pem`, `assets/subfont.ttf`,
  the four non-ARM64 ABI sets, and the native code in `libplayer.so`.
- A complete corresponding-source bundle, a verified reproducible build, and
  proof that the bundle corresponds to these exact hashes/build IDs.

These are open provenance and distribution-material gaps, not completed items.
