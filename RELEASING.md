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

## 2. Set the version everywhere

Four poms name a version, and one of them names it twice.

```bash
# tabforge-ai
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false

# tabforge-ai-demo and tabforge-ai-starter: their OWN version, and the dependency
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false
mvn versions:use-dep-version -Dincludes=io.github.tabforgeai:tabforge-ai -DdepVersion=4.1.0 -DforceVersion=true -DgenerateBackupPoms=false

# pf-modern-template — only if the template itself changed
mvn versions:set -DnewVersion=4.1.0 -DgenerateBackupPoms=false
```

Check every one before committing:

```bash
awk '/<artifactId>tabforge-ai<\/artifactId>/{f=1; next} f && /<version>/{gsub(/.*<version>|<\/version>.*/, ""); print; exit}' pom.xml
```

> **A SNAPSHOT dependency turns downstream CI red, and it is not a defect.** Between releases the
> demo and starter point at `4.1.0-SNAPSHOT`, which exists only on the author's machine — Central
> never serves snapshots. Their workflows handle this: when the pom names a SNAPSHOT they build the
> library from source first, and the log says which library the build tested. After this step names
> a real version those steps become no-ops on their own. Nothing to remember, nothing to revert.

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

## 5. Build the downstream projects against the real thing

With the release on Central, the demo and starter must build from it — not from the author's `~/.m2`,
which still holds the snapshot and will happily hide a packaging mistake:

```bash
mvn -U clean package      # -U forces a fresh look at the remote repository
```

Push, and then **look at the result**:

```bash
gh run list --repo tabforgeai/tabforge-ai-demo     --limit 1
gh run list --repo tabforgeai/tabforge-ai-starter- --limit 1
```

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
mvn clean package                                    # builds target/pf-modern-template-4.1.0-layout.zip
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
[ ] mvn clean install — green
[ ] consumer check — green
[ ] versions set in all 4 poms (demo & starter: own version AND the dependency)
[ ] docs/apidocs regenerated — only if a public type changed
[ ] mvn -P release clean deploy, then PRESS PUBLISH at central.sonatype.com
[ ] curl repo1.maven.org — 200 before going on
[ ] demo & starter: mvn -U clean package, push, CI green (checked, not assumed)
[ ] tags on all five repos — none skipped
[ ] layout ZIP attached to the pf-modern-template release
[ ] release notes name every source-incompatible change and its one-line fix
```
