# Hanjm Handoff

## Current state

- Public repository: `Aheiw/han-jm-hub`
- Working branch: `optimization/pure-next`
- The branch contains the mixed Hanime video + JM comic feed, shared content-tag filtering, `Hanjm` display name, and package `app.dualdeck.hanjm`.
- The latest local work also hardens Hanime media URL parsing to trusted HTTPS Hanime hosts and adds parser tests.

## Verified

- JVM tests cover mixed-feed ordering, shared tags, trimming, and the `未分类` fallback.
- Compose UI acceptance tests cover a single feed showing both media types and filtering both by a shared tag.
- GitHub Actions already produced successful APKs for the earlier main/feature baselines. The current required workflow runs JVM tests and builds the APK without claiming an emulator result. Compose UI tests remain in `app/src/androidTest`; the public x86_64 runner previously lacked usable `/dev/kvm`, so instrumentation still needs a KVM-capable runner or a separate device slot.

## Next

1. Confirm the current branch commit and workflow on GitHub.
2. Run the JVM tests and APK build from a clean checkout.
3. Re-run UI instrumentation only on a runner with a usable Android emulator/KVM, without using another session's local AVD.

## Local cleanup

Only project-generated build output and the temporary `hanjm-ui-acceptance-*` cache may be removed after the current commit and APK are confirmed recoverable from GitHub. Do not remove source, user data, shared SDK/Gradle caches, or the unique accepted APK.
