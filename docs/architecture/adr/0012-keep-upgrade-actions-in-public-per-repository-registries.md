# ADR-0012 — Keep upgrade actions in public per-repository registries, with versions derived from Git and machine-checked compatibility constraints

- **Status:** Proposed
- **Date:** 2026-12-12
- **Deciders:** Víctor Cañizares
- **Applies to:**
  - `lucoenergia/conluz` and `lucoenergia/conluz-web`: `docs/upgrade-actions/`, the PR template, `AGENTS.md`, `.github/workflows/`, `.github/scripts/`.
  - The operator's deployment tooling, which consumes the registries.

## Context

An upgrade action is a manual step that an operator must take when upgrading to a release. It is one of:
- a data step that Liquibase does not do;
- an environment variable that is new, renamed, removed or newly mandatory;
- a deployment-order constraint.

A Liquibase migration that runs on startup is not an upgrade action.

Until this decision:

- **Declaration.**
  - `conluz` PRs declare upgrade actions in a `## Upgrade actions` section. CI (`.github/scripts/check-upgrade-actions.sh`) checks only that the section exists and is not empty.
  - `conluz-web` PRs have no such section and no check.
- **Registration.**
  - The maintainer copies each declared action, after merge, into a private deployment repository as one file per action: `<component>-<version>-<slug>.md`.
  - The front matter keys are `component`, `version`, `phase` (`pre`|`post`), `required`, `title` and `issue`. The body sections are Why, Steps, How to check, and optionally If it is already done.
  - The version is the first release that contains the change. It is written by hand, after the fact.
- **Consumption.** The deployment tool:
  - validates every file;
  - selects the actions with `running < version ≤ target`;
  - blocks on required `pre` actions until the operator types `yes`;
  - prints `post` actions as a checklist.

  One malformed file blocks every upgrade.
- **Inventory** (81 files, December 2026):
  - No host, credential, community or CUPS data.
  - 50 files are "requires backend/web ≥ X" constraints written as prose around the private tool's flags.
  - 5 files contain records of the operator's own runs.
  - 1 file is deployment-specific.
  - The hand-written version equals the first tag containing the introducing PR in 80 of 81 files.
- **Releases.** Every merge to `main` in either repository creates a patch release (`version-update.yml`) with GitHub-generated notes. `.github/release.yml` already has the category "⚠️ Breaking / manual action on upgrade" for the `breaking` label.

These rules made the following problems hard to see:
- The PR check passes as soon as the section has any text, so nothing reveals an action that was declared but never registered.
- `conluz-web` actions exist only because the maintainer remembered them.
- The public repositories send contributors to a repository they cannot read.

## Decision

1. **Each public repository owns its registry** in `docs/upgrade-actions/`. A file is added in the same PR that introduces the change.
   - **File name:** `<repo>-<issue>-<slug>.md`. `<repo>` is the commit-prefix token of the repository that owns the issue (`conluz` or `conluzweb`), and `<issue>` is the issue number. For example, `conluz-699-mail-reply-to.md` or `conluzweb-412-plants-page-needs-peak-power.md`. The pattern is `^(conluz|conluzweb)-[0-9]+-[a-z0-9-]+\.md$`.
   - The issue may belong to the other repository. A `conluz-web` file may be keyed on a `conluz` issue when one issue spans both.
   - Several actions of one issue differ by slug.
   - The component of an entry is the repository that contains it, not the file-name prefix.

2. **The version is derived from Git.** It is never written in the file.
   - An action's version is the first release tag (`X.Y.Z`) that contains the commit that added its file.
   - An upgrade from release A to release B selects the files added in `A..B`.
   - Registry files are append-only: never deleted or renamed. A correction edits the file in place.

3. **There are two kinds of file**, chosen with the `kind` key:
   - **`kind: action`** — a manual step. Keys: `phase` (`pre`|`post`), `required` (`true`|`false`), `title`, `issue` (`owner/repo#N`, an issue, not a PR). Body: `## Why`, `## Steps`, `## How to check`, and optionally `## If it is already done`.
   - **`kind: constraint`** — a compatibility pairing with the other component. Keys: `requires` (`<other component>>=X.Y.Z`, only `>=`), `mode` (`after` | `together`, default `after`), `title`, `issue`. Body: `## Why`.

4. **Constraints are declared by the later of the two PRs, in one of two modes.** Take a constraint in component R, released at version V, saying `requires: C>=Z`:
   - **`mode: after`** (default) — R ≥ V needs C ≥ Z. The targets must not have R ≥ V with C < Z. C ≥ Z with an older R is allowed. Use it when the earlier change was backward compatible, for example a backend endpoint added for a new frontend page.
   - **`mode: together`** — R ≥ V and C ≥ Z are deployed together. The targets must not have R ≥ V with C < Z, nor C ≥ Z with R < V. Use it when the earlier change breaks R's older releases, for example a backend field renamed and the frontend adapted to it.
   - The later PR is normally the frontend one, because the backend version it needs is already released at that point. Its author knows the mode, because they know whether the older frontend still works with the new backend.
   - **The earlier PR guards the window.** A PR whose change breaks the current releases of the other component adds a `kind: action` file with `phase: pre` and `required: true`, titled "Deploy together with the <other component> release that adapts to <issue>". It is the only protection until the later PR declares the constraint. After that, the constraint enforces the pairing.

5. **Files contain no operator-specific content:**
   - no records of an operator's runs;
   - no private tool names, private paths or private repository names;
   - placeholders (`<your env file>`, `<web host>`) wherever a value depends on the deployment.

   Operator-specific additions live in the operator's own repository and reference the public file by its file name.

6. **A single validator.** It lives in `conluz` and is used by both repositories' CI and by the deployment tooling, each at a pinned commit. It checks:
   - the file-name pattern;
   - that the `issue` key matches the file name (`conluz-699-…` needs `issue: lucoenergia/conluz#699`, and `conluzweb-412-…` needs `issue: lucoenergia/conluz-web#412`);
   - keys, allowed values and required body sections;
   - the `requires` syntax, and that the version it references exists as a tag of the other component.

   The `issue` key stays in the front matter on purpose, so the issue can be read from the file's content, as in ADRs.

7. **PR coherence is checked by CI** in both repositories:
   - the `## Upgrade actions` section is `None` if and only if the PR adds no registry file;
   - otherwise the section names every file the PR adds;
   - a PR that deletes or renames a registry file fails;
   - a PR that adds a registry file gets the existing `breaking` label automatically.

8. **The registry starts at the cutover.** The cutover is the first release of each component that contains `docs/upgrade-actions/README.md`. No action from an earlier release is published. How an operator handles upgrades that start before the cutover is that operator's concern.

**Parts that only work together**

- **2 and 8.** Deriving versions from Git would give every copied-in historical file the cutover version, which is why the registry starts empty at the cutover.
- **2 and 7.** Git-derived versions are only correct if the file is added in the PR that introduces the change, and only CI can enforce that.
- **3 and 4.** A constraint can only be declared in the later PR, because the other version does not exist yet when the earlier one merges. That is why the later PR has to say, with `mode`, whether the earlier change also breaks its own older releases.

## The meaning of an upgrade action after this decision

- **An action exists for an operator** when its file is present in the target release and was added after the running release.
- **There is no per-environment state.**
- **"Declared but not registered" can no longer happen.**
- **A constraint is not a step.** The tool either finds that the target pair satisfies it, or blocks the upgrade until the target pair does. The operator never acknowledges a constraint.
- **The window before the constraint exists.**
  - A backend release that breaks the current frontend has no constraint until the frontend PR that pairs with it is merged.
  - During that window, the only guard is the required `pre` action added by the breaking PR: the operator must type `yes` and is told to deploy the backend together with the adapted frontend. The PR also carries the `breaking` label and appears in its release notes.
  - The guard relies on the PR author recognising that the change breaks the other component, and on the operator not answering `yes` blindly. If the author misses it, nothing blocks the deployment.
  - Once the frontend constraint exists, the required action is still shown once when crossing that backend release. That is a redundant confirmation, accepted.

## Alternatives considered

**Keep the private registry and only reword the public texts.** This is the smallest change and fixes the leaked name. It was rejected because it keeps:
- the manual post-merge registration and its silent failure mode;
- the undeclared `conluz-web` actions;
- the prose constraints the tool cannot check.

**A public prose file listing actions per release, with environment-specific steps kept private.** It was rejected because it creates two registries that drift apart. It also needs an edit after every release to add the version, and a machine cannot read it.

**Write the version in the file.** It was rejected because the release number is not known when the PR is written: every merge creates a release, and other PRs may merge first. It would need either a post-release edit or a CI commit to `main`.

**Migrate the 81 files with an optional `version` override.** It was rejected because:
- it introduces two ways to set a version;
- it requires rewriting 80 files whose actions every environment has already applied;
- no other operator exists who would need that history.

**Constraints resolved from a referenced issue** (`requires: conluz-web#N`, resolved through GitHub's closing-PR links). This would close the window described above. It was rejected because it depends on "closes" links being correct and on GitHub's API at deploy time. One of the 81 files already keys on an epic that no PR closes.

**Accept the window with no guard.** No extra rule. It was rejected because the operator would get no signal at all. The breaking backend PR would declare `None`, carry no label and not appear in the release notes' manual-action category.

**Detect breaking contract changes in CI** (compare `api-docs.json` with `main`, for example with oasdiff, and require the guard action when the change breaks the contract). It removes the reliance on the author's judgement. It was deferred, not rejected: it adds a tool and some false positives, it covers only API changes, and the guard rule is needed anyway as the thing CI would require. See "Revisit if".

**Constraints always enforced in both directions.** It needs one key less. It was rejected because most pairings are one-directional (an additive backend change needed by a new frontend). Of the 50 existing pairings, 35 are "frontend requires backend". Under a two-direction rule, a backend security fix could not be deployed without also deploying a frontend release the operator may not want yet.

**One validator copied into each repository.** Simpler wiring, but rejected because three copies of the rules would drift.

## Consequences

**Positive**

- Contributors declare and write actions without access to anything private.
- Every action reaches the deployment tool by construction.
- Backend/frontend pairing is enforced by the tool instead of read from prose.
- Any operator can see what an upgrade requires, in the repository and in the release notes.

**Negative**

- A wrong `mode` either blocks a valid deployment (`together` where `after` was enough) or allows a broken one (`after` where the older release breaks). It is a judgement of the PR author and is reviewed like code.
- Between a breaking backend release and the frontend PR that pairs with it, the pairing is protected only by a human confirmation, and only if the author added the guard action.
- The registry says nothing about releases before the cutover.
- Obligations:
  - Never delete or rename a registry file.
  - Never write an operator's run record, private name or real value in a registry file.
  - Declare a constraint in the PR that merges second, and set `mode: together` whenever the earlier change breaks the older releases of the declaring component.
  - A PR that breaks the current releases of the other component adds the required `pre` guard action.
  - Change the validator only in `conluz`, and bump its pinned commit deliberately in the other consumers.

**Operational**

- A deployment tool that switches to the public registries needs every environment it manages to run a release at or after the cutover in both components.
- A fresh installation has no actions to apply.

## Revisit if

- A second operator needs to upgrade from a release older than the cutover.
- A breaking change reaches a deployment without its guard action. Then add CI detection of breaking contract changes (for example oasdiff on `api-docs.json`) that requires the guard action.
- Constraint expressions beyond `>=` are needed.
- Releases stop being one per merge to `main`.

## References

- `docs/upgrade-actions/` and its `README.md` in `conluz` and `conluz-web`
- `.github/scripts/check-upgrade-actions.sh`, `.github/workflows/pr-upgrade-actions.yml`, `.github/release.yml`
- `.github/workflows/version-update.yml`
- Issue #689
- Epic #688