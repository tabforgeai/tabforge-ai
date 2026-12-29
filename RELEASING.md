# Releasing TabForge AI

Five things ship together, in this order. The order is not a preference: each step below
depends on the one above it being *visible to the outside world*, not merely finished.

| # | Repository | Where it goes | Carries |
|---|---|---|---|
| 1 | `tabforge-ai` | Maven Central + GitHub release | the jar, sources, javadoc |
| 2 | `tabforge-ai` `docs/` | GitHub Pages | the published API docs |
| 3 | `tabforge-ai-demo` | GitHub release | no asset — people clone it |
| 4 | `tabforge-ai-starter-` | GitHub release | no asset — people clone it |
| 5 | `pf-modern-template` | GitHub release | **`pf-modern-template-<version>-layout.zip`** |

```
library to Central ──wait for it to appear──> downstream poms off SNAPSHOT
        │                                              │
        ├── javadoc to Pages                           ├── demo CI green
        │                                              └── starter CI green
        └── GitHub releases, all five, last ────────────────┘
```

The releases come **last**, after everything they point at actually resolves. A release note that
links a version Central does not have yet is the one mistake nobody forgives.

---

## 1. Before anything is pushed

Run in `tabforge-ai`:

```bash
mvn clean install                      # the whole suite must be green
bash .github/consumer-check/check.sh   # every third-party package shipped or allowlisted
```

The consumer check is not a formality. It answers a question the test suite cannot: *does the jar
reference a package that no consumer will have on the classpath?* A green suite with a red gate
means the library works here and breaks on first use elsewhere.

Then decide the version number by what actually changed:

- a new method, class or enum constant on a public type → **minor** (4.0.1 → 4.1.0)
- a fix with no API change → **patch**
- a removal, rename or signature change → **major**

## 2. Set the library's version — the library's only

Only one pom changes here, and it must change before step 4: **Maven Central does not accept a
`-SNAPSHOT` version at all**, so `mvn deploy` on `4.1.0-SNAPSHOT` has nowhere to go.

```bash
# in tabforge-ai
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false
```

> ### Do not touch the demo and starter yet
>
> It is tempting to set all four poms in one sitting. Do not: it breaks downstream CI in a way that
> **cannot be fixed until Central serves the jar.**
>
> | Dependency in the demo/starter pom | What their CI does |
> |---|---|
> | `4.1.0-SNAPSHOT` | builds the library from source → green |
> | `4.1.0`, before Central has it | `Could not find artifact` → red, with no remedy |
>
> The from-source fallback keys on the suffix `-SNAPSHOT`. Name a release version the world cannot
> resolve yet and the fallback switches itself off, exactly when it is needed. The downstream poms
> move in **step 5**, after the jar is provably fetchable — never before.
>
> So a SNAPSHOT dependency making downstream CI red is not a defect and does not block a release;
> a release version that resolves nowhere is both.

`pf-modern-template` carries its own version and is released only if the template itself changed:

```bash
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false
```
## 3. Regenerate the API docs — but only if the API changed

```bash
mvn javadoc:javadoc        # writes straight into docs/
git status --porcelain docs/apidocs | wc -l
```

`docs/apidocs` goes dirty on **every** build, because the generator stamps a timestamp into each
page. That is why it is normally discarded:

```bash
git checkout -- docs/apidocs
```

Commit it only in a release, and only when a public type genuinely changed — otherwise the history
fills with hundreds of files whose only difference is the hour they were written.

## 4. Publish to Maven Central

```bash
mvn -P release clean deploy
```

The `release` profile signs with GPG and uploads through `central-publishing-maven-plugin`. There is
**no `autoPublish`**, so the upload lands in a staging state and waits: open
<https://central.sonatype.com/publishing/deployments>, confirm the validation passed, and press
**Publish**. Nothing is public until that click.

Then wait for it to be real, and verify rather than assume:

```bash
curl -sI https://repo1.maven.org/maven2/io/github/tabforgeai/tabforge-ai/4.1.0/tabforge-ai-4.1.0.jar | head -1
# HTTP/1.1 200 OK   ⟵ only now is the next step possible
```

## 5. Move the downstream projects onto the release

**Only now**, with the `200 OK` from step 4 in hand. In `tabforge-ai-demo` and
`tabforge-ai-starter`, two versions change: the project's own, and the dependency.

```bash
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false
mvn versions:use-dep-version -Dincludes=io.github.tabforgeai:tabforge-ai \
    -DdepVersion=4.1.0 -DforceVersion=true -DgenerateBackupPoms=false
```

Check what the pom now asks for — this is the exact line their CI runs, so it answers the same
question the build will:

```bash
awk '/<artifactId>tabforge-ai<\/artifactId>/{f=1; next} f && /<version>/{gsub(/.*<version>|<\/version>.*/, ""); print; exit}' pom.xml
# 4.1.0   ⟵ the dependency, not the project's own version
```

Then build it the way a stranger would. This is not what `-U` does: **for a release version Maven
uses the local copy and never asks the remote at all** — `-U` only re-checks snapshots and failed
lookups. Since `mvn install` in step 1 put `4.1.0` into `~/.m2`, a plain build proves nothing about
what Central actually serves. Take the local copy out of the way first:

```bash
mv ~/.m2/repository/io/github/tabforgeai/tabforge-ai/4.1.0 /tmp/   # or anywhere
mvn clean package
```

The log must then show the download, which is the only real evidence:

```
Downloaded from central: .../tabforge-ai/4.1.0/tabforge-ai-4.1.0.jar (212 kB)
```

Put the directory back afterwards, or simply let the build refill it.

Push, and then **look at the result**:

```bash
gh run list --repo tabforgeai/tabforge-ai-demo     --limit 1
gh run list --repo tabforgeai/tabforge-ai-starter- --limit 1
```

The log line those runs print should now read *"Library 4.1.0 is a release: it will come from Maven
Central"* — which is the whole point of the check, and confirms the from-source fallback has gone
quiet on its own.

A badge that has been red for a day teaches everyone to stop reading badges. If a run is red here,
the release stops here.
## 6. Tag and release, all five

```bash
git tag -a v4.1.0 -m "TabForge AI 4.1.0"
git push origin v4.1.0
gh release create v4.1.0 --title "TabForge AI 4.1.0" --notes-file notes.md
```

For `pf-modern-template`, and only there, attach the layout archive:

```bash
# assembly:single is NOT bound to a phase, so plain `mvn clean package` builds no archive
mvn clean package assembly:single                    # builds target/pf-modern-template-4.1.0-layout.zip
gh release create v4.1.0 target/pf-modern-template-4.1.0-layout.zip \
    --repo tabforgeai/pf-modern-template --title "..." --notes-file notes.md
```

**Tags must not skip a release the repository actually shipped.** The demo and starter stopped at
`v4.0.0` while the library went to `v4.0.1`, so there is no commit anywhere that says which demo
matched that library. Each repository tags every version it ships, even when its own code did not
change.

## 7. What the release notes must say

Beyond the features, one thing is not optional: **name every change that will not compile for an
existing user.** These are easy to miss because they break nobody's build here.

- **A new constant on a public enum.** `Phase.GUARD` in 4.1.0 breaks any consumer with an exhaustive
  `switch` over `Phase` and no `default` arm — it broke both our own downstream projects on the
  commit that added it. `Source.VOICE` did the same in an earlier release.
- A new method on an interface users implement, unless it has a `default` body.
- Any rename of a class named in a consumer's `beans.xml` or `web.xml`, where a rename fails
  **silently** at deployment rather than at compile time.

State the fix in the same sentence as the problem: *"add `case GUARD ->` (or a `default` arm)"*.

---

## The checklist, with nothing to read

```
[ ] git status --porcelain -- src/ is EMPTY (a test left untracked ships code nobody verifies)
[ ] mvn clean install — green
[ ] consumer check — green
[ ] LIBRARY version set to 4.1.0 (demo & starter stay on SNAPSHOT until step 5)
[ ] docs/apidocs regenerated — only if a public type changed
[ ] mvn -P release clean deploy, then PRESS PUBLISH at central.sonatype.com
[ ] curl repo1.maven.org — 200 before going on
[ ] demo & starter: NOW set own version + dependency; move ~/.m2/.../4.1.0 aside, build, SEE the download; push
[ ] demo & starter CI green (checked, not assumed)
[ ] tags on all five repos — none skipped
[ ] layout ZIP attached to the pf-modern-template release
[ ] release notes name every source-incompatible change and its one-line fix
```
