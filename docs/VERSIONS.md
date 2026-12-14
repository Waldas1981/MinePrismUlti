# Pinned versions

Every pin is in `gradle.properties` or `gradle/wrapper/gradle-wrapper.properties`. Together they were
**proven to work** in CI: `./gradlew build` and `./gradlew runClientGameTest` both pass on
`ubuntu-24.04` with Temurin 25 (see [test-report.md](test-report.md)).

| Component | Version | Why this version |
|---|---|---|
| Minecraft Java Edition | **26.3** | Target of the project. Released 2026-09-15. Uses unobfuscated Mojang names, so no Yarn mappings are involved. |
| Fabric Loader | **0.19.5** (the mod requires `>=0.19.3`) | 0.19.5 is the loader named in the Fabric 26.3 announcement, and the CI client game test loaded it. 0.19.3 is what Fabric API 0.169.4+26.3 itself declares, so it is the oldest loader known to work with that API build. |
| Fabric API | **0.169.4+26.3** | Newest build on the 26.3 branch when this was written. Supplies key mappings (`KeyMappingHelper`), client tick, connection and lifecycle events, the HUD element registry and the client game-test API. |
| Fabric Loom | **1.19.4** | The exact Loom version Fabric API 0.169.4+26.3 builds with. The 26.3 announcement says Loom ≥ 1.17. |
| Gradle (wrapper) | **9.9.2** | The wrapper version Fabric API 0.169.4+26.3 uses. The announcement says Gradle ≥ 9.6.0. The wrapper jar is checked by `gradle/actions/wrapper-validation`. |
| Java | **25** (compile `--release 25`, runtime ≥ 25) | Minecraft 26.x requires Java 25. |
| JUnit | **4.13.2** | Only used for the pure-Java core tests. JUnit 4 was chosen so the same tests also run outside Gradle with plain `java` (`scripts/local-core-test.sh`); the development sandbox could not reach Maven Central. |
| Mappings | Mojang official names (built into 26.3) | Since 26.1, Minecraft ships unobfuscated, so the code uses names such as `ContainerInput`, `Identifier` and `GuiGraphicsExtractor` directly. |

## How the pins were verified

- **Fabric API tag `0.169.4+26.3`:** cloned from GitHub. Its `gradle.properties` and
  `gradle/libs.versions.toml` gave the Loader, Loom and Gradle versions above.
- **<https://fabricmc.net/2026/09/15/263.html>** (accessed 2026-12-14): gave the minimum Loom 1.17,
  Gradle 9.6.0, Loader 0.19.5 and the Mojang-name changes.
- **CI:** the Loom classpath resolved `minecraft-merged-…-26.3.jar`, and `./gradlew build` compiled
  every Minecraft-facing class against it. The client game test then logged
  `Loading Minecraft 26.3 with Fabric Loader 0.19.5`.

## Updating

Change the versions in `gradle.properties`, then run `./gradlew build runClientGameTest`.
`fabric.mod.json` declares `"minecraft": "~26.3"`, so a 26.3.x hotfix should load, but each new
version must be checked with the game test before release.
