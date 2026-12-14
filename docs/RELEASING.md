# Releasing

Releases are made by `.github/workflows/release.yml` when a tag like `v1.0.0` is pushed.

1. Set `mod_version` in `gradle.properties` (for example `1.0.0`), commit, and merge to `main`.
2. Check that the *Build* workflow is green for that commit, including both the `build` and
   `client-gametest` jobs.
3. Tag and push the tag:
   ```sh
   git tag -a v1.0.0 -m "MinePrism Ulti 1.0.0"
   git push origin v1.0.0
   ```
4. The workflow:
   - checks that the tag equals `v<mod_version>`;
   - runs `./gradlew build` (which includes the unit tests);
   - picks the remapped mod jar (never `-sources.jar`);
   - writes `<jar>.sha256`;
   - creates a GitHub release with both files attached.

   It needs `contents: write` and uses only the built-in `GITHUB_TOKEN`.
5. Users check the download with `sha256sum -c mineprism-ulti-1.0.0.jar.sha256`.

To get a jar without making a release, download the `mineprism-ulti-jar` artifact from any
successful *Build* workflow run. It holds the jar and its `.sha256`.
