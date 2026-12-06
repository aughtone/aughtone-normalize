# Getting Started

DOC-0003 · 2026-09-07
Keywords: clone and build, what JDK, run the tests, gradle check, project layout, first day, where is the code

What you need to build this project and where things are.

## Prerequisites

A JDK is the only hard requirement — the Gradle wrapper brings its own Gradle (9.9.3) and the build declares a toolchain, so no manual Gradle or Kotlin install is needed. The daemon toolchain is pinned to **JDK 21** in `gradle/gradle-daemon-jvm.properties`, and the compilation toolchain is **17** (`jvmToolchain(17)` in each module). CI runs on JDK 21.

Building the Apple targets — the two iOS ones and `macosArm64` — needs Xcode and a macOS host. Everything else — jvm, android, js, wasmJs, linuxX64, linuxArm64 and mingwX64 — builds anywhere.

## Build and test

```bash
./gradlew check
```

That runs the full multiplatform test suite. On a non-macOS host the iOS targets are skipped, which is not a failure.

To iterate quickly on one target:

```bash
./gradlew :quodlibet:jvmTest
```

Memory settings are deliberately **not** committed: `gradle.properties` leaves `org.gradle.jvmargs` commented out so each developer can set their own in `~/.gradle/gradle.properties`. The file carries a worked example for a large machine. CI passes its own settings on the command line.

**A deprecation fails the build.** `gradle.properties` turns a Gradle deprecation, and any warning while compiling a build script, into a failure, so a deprecated API is caught in the commit that introduces it rather than at the next major Gradle or Kotlin upgrade. If a build fails that way, fix the call the message names — it gives the replacement. If the deprecation comes from a dependency and this build cannot fix it, override that one switch in `gradle.properties` with a comment naming the cause and the issue tracking it, rather than removing it. The release workflow switches both off on purpose, so a deprecation can never fail an upload after the release has already been tagged.

## Layout

```
common/   the shared contract every normalizer reports (io.github.aughtone.normalize:common)
quodlibet/ normalizers needing no table or dependency      (io.github.aughtone.normalize:quodlibet)
unicode/   configurable text normalization, Unicode rules too (io.github.aughtone.normalize:unicode)
ubilibet/  hostnames, domains and URLs, UTS-46 and Punycode (io.github.aughtone.normalize:ubilibet)
confusables/ UTS-39 skeletons, and the bidirectional algorithm (io.github.aughtone.normalize:confusables)
phone/     phone numbers to E.164                           (io.github.aughtone.normalize:phone)
ucd/       the pinned Unicode data, checksummed, and the table baselines
tools/     build tooling, never published on its own - the table generator, and the lint checks bundled into :unicode
docs/     documentation - see docs/README.md
```

Each module is a Kotlin Multiplatform library targeting jvm, android, iosArm64, iosSimulatorArm64, macosArm64, linuxX64, linuxArm64, mingwX64, js and wasmJs. All the source lives in `commonMain` — there is no platform-specific code in this suite today, and keeping it that way is a design goal rather than an accident. That is what makes a new target cheap: `mingwX64` was added without a line of Windows code, because nothing here touches a process, a path, a pipe or a terminal, which is where POSIX assumptions usually fail to port.

## Before you change anything

The whole project exists to make one property true: **the same input produces the same canonical bytes, on any platform, at any time.** A consumer hashes the canonical output and throws the original away, so an innocuous-looking improvement to a published policy silently breaks every token already derived from it.

Read [Normalization Suite Structure](Specifications-DOC-0001-Normalization-Suite) before touching anything that can reach a canonical string. [Kotlin Multiplatform Conventions](Specifications-DOC-0002-Kmp-Conventions) covers the multiplatform traps that are not obvious from a single-target build.

Work is tracked as issues, not files — [WORKFLOW.md](https://github.com/aughtone/aughtone-normalize/blob/HEAD/WORKFLOW.md) explains how it moves.
