# ADR-0009: Retain Comic Data Across Tabs

- Status: Accepted
- Date: 2026-12-18

## Context

`MainContent` composes only the selected tab. `SaveableStateHolder` can restore
saveable route state, but search pages, album details, and JM image metadata
are not suitable for a `Bundle`. Leaving the comic tab therefore discarded
these values, and returning to the same route repeated network requests.

## Options

| Option | Trade-offs | Decision |
|---|---|---|
| Keep every tab composed and hide inactive tabs | Preserves all local state, but keeps inactive UI trees and effects alive, increasing memory and lifecycle complexity | Rejected |
| Move comic UI and requests into a `ViewModel` | Provides lifecycle-aware state and survives configuration changes, but requires a broader request/state refactor | Deferred |
| Retain the current comic data in `MainContent` and gate requests by data owner | Keeps only the current result page, album, and chapter metadata in memory; changes stay local and request failures can still retry | **Adopted** |

## Consequences

- Switching to video and back keeps the current search page, album, and chapter
  image metadata without placing them in saved instance state.
- Detail and chapter requests run only when the retained data does not match the
  requested album or chapter. A failed request remains eligible for retry.
- A successful empty chapter result is retained, with an explicit reload action.
- State remains scoped to the current activity composition; process recreation
  may reload data. At most one search page, one album, and one chapter's image
  metadata are retained.
- Hanime WebView composition and pause/resume behavior are unchanged.

## Verification

JVM tests cover matching and mismatching album/chapter cache owners. The
verification build also runs the full unit test suite, lint, and debug APK
assembly; an emulator already running on the shared machine was left untouched.

## Rollback

Remove `ComicRetainedState` from `MainContent`, restore the comic data to local
`remember` state, and remove the owner-aware request guards and their tests.
