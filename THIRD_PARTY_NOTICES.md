# Third-party notices

## JMComic-Api-Java

Version `v1.1.15`, by JUKOMU, MIT License. Used as an external Maven dependency (`jmcomic-android-support`, which brings the API and core modules); no upstream source files are copied into this repository.

The full MIT license text is included in [`licenses/JMComic-Api-Java-MIT.txt`](licenses/JMComic-Api-Java-MIT.txt).

## Coil

Coil 3 (`coil-compose` and `coil-network-okhttp`) is used for remote cover images and is distributed under the Apache License 2.0.

## Han1meViewer

Parts of the Hanime search/detail parser and video-card presentation are adapted from
Han1meViewer by Yenaly Liew, Apache License 2.0. Upstream source revision:
`b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e`.

Adapted files: `app/src/main/java/app/dualdeck/hanjm/data/HanimeSiteParser.kt` and
`app/src/main/java/app/dualdeck/hanjm/ui/HanimeVideoCard.kt`. The Hanime endpoints in
`HanimeRepository.kt` also follow upstream's `HanimeBaseService` search and watch routes.
These files were modified for DualDeck's data models, host policy, Compose layout, and
Media3 playback. No upstream player framework or project-specific dependencies were copied.

The full upstream license text is included in
[`licenses/Han1meViewer-Apache-2.0.txt`](licenses/Han1meViewer-Apache-2.0.txt).
