# Upgrade actions

This directory is the registry of the manual steps an operator must take when upgrading `conluz`. Each step is one
file, added in the pull request that introduces the change. The decision behind it is
[ADR-0012](../architecture/adr/0012-keep-upgrade-actions-in-public-per-repository-registries.md); this README is
the rule a contributor follows, and `.github/scripts/upgrade-actions/validate.sh` checks it.

## What an upgrade action is

An upgrade action is one of:

- a data step that Liquibase does not do;
- an environment variable that is new, renamed, removed or newly mandatory;
- a deployment-order constraint, for example a backend release that the current `conluz-web` releases cannot work
  with.

A Liquibase migration that runs on startup is not an upgrade action.

## File name

```
<repo>-<issue>-<slug>.md
```

- `<repo>` is the repository that owns the issue: `conluz` or `conluzweb`. A file in this registry may be keyed on
  a `conluz-web` issue when one issue spans both repositories.
- `<issue>` is the issue number, not a pull request number.
- `<slug>` says what the action is about, in lower case, with hyphens.
- The pattern is `^(conluz|conluzweb)-[0-9]+-[a-z0-9-]+\.md$`. For example, `conluz-699-mail-reply-to.md`.
- Several actions of one issue differ by slug.
- `README.md` and the files starting with `_` (the templates) are not entries.

## Two kinds of entry

Every entry starts with front matter between two `---` lines, the first one on line 1, with one `key: value` per
line. The `kind` key says which kind of entry it is. Copy the matching template:
[`_template-action.md`](_template-action.md) or [`_template-constraint.md`](_template-constraint.md).

### `kind: action` — a manual step

| Key        | Value                                                  |
|------------|--------------------------------------------------------|
| `kind`     | `action`                                               |
| `phase`    | `pre` (before the new version starts) or `post` (after) |
| `required` | `true` or `false`                                      |
| `title`    | what the operator does, in one line                    |
| `issue`    | `owner/repo#N`, see below                              |

The body has these sections, in this order and no others:

- `## Why`
- `## Steps`
- `## How to check`
- `## If it is already done` (optional)

### `kind: constraint` — a compatibility pairing with `conluz-web`

| Key        | Value                                                  |
|------------|--------------------------------------------------------|
| `kind`     | `constraint`                                           |
| `requires` | `conluz-web>=X.Y.Z`: only `>=`, and `X.Y.Z` must be a released `conluz-web` tag |
| `mode`     | `after` or `together`; absent means `after`            |
| `title`    | the pairing, in one line                               |
| `issue`    | `owner/repo#N`, see below                              |

The body has only `## Why`.

A constraint always names the other component: here, `conluz-web`. In the `conluz-web` registry it is
`conluz>=X.Y.Z`.

### The `issue` key

`issue` is `owner/repo#N` and must match the file name:

- `conluz-N-…` needs `issue: lucoenergia/conluz#N`;
- `conluzweb-N-…` needs `issue: lucoenergia/conluz-web#N`.

## The version comes from Git

An entry never says which release it belongs to. Its version is the first release tag (`X.Y.Z`) that contains the
commit that added its file, and an upgrade from release A to release B selects the entries added between A and B.

For example, a file added in the commit first tagged `1.0.320` is selected when upgrading from `1.0.318` to
`1.0.322`, and not when upgrading from `1.0.320`.

That is why the file must be added in the pull request that introduces the change, never afterwards.

## Constraints

A constraint is declared by the pull request that merges second, because the other component's version does not
exist before then. That is normally the `conluz-web` one, but a `conluz` change that needs a `conluz-web` release
already out declares it here.

Take a constraint in this registry, first released at version V, saying `requires: conluz-web>=Z`:

- **`mode: after`** (the default): `conluz` ≥ V needs `conluz-web` ≥ Z. A newer `conluz-web` with an older
  `conluz` is still allowed. Use it when the other change was backward compatible, for example a new endpoint used
  by a new page.
- **`mode: together`**: both directions apply. `conluz` ≥ V needs `conluz-web` ≥ Z, and `conluz-web` ≥ Z needs
  `conluz` ≥ V. Use it when the other change breaks this component's older releases, for example a renamed
  response field.

A constraint is not a step: the deployment either satisfies it or is blocked until it does.

## The guard rule

A pull request that breaks the current releases of `conluz-web` (for example, by renaming or removing a response
field) adds a `kind: action` entry with `phase: pre` and `required: true`, titled:

```
Deploy together with the conluz-web release that adapts to #N
```

where `#N` is the issue of the change. Until the `conluz-web` pull request that adapts to it declares the
constraint, this action is the only thing that warns the operator.

## Registry rules

- **Append-only.** Never delete or rename an entry. A correction edits the file in place.
- **No operator-specific content.** No records of anyone's runs, no names of private tools, paths or repositories,
  and no real values. Wherever a value depends on the deployment, write a placeholder such as `<your env file>` or
  `<web host>`.
- **The registry starts at the cutover**: the first release that contains this README. No action from an earlier
  release is published here.

## The pull request section and the entries

Every pull request description has an `## Upgrade actions` section, and CI
(`.github/scripts/check-upgrade-actions.sh`) checks it against the entries the pull request adds:

- The section is `None` if and only if the pull request adds no entry. `None` may be followed by a short reason
  on the same line (`None — docs only`), and nothing else.
- Otherwise the section names the file name of every entry the pull request adds.
- A pull request that removes or renames an entry fails.
- Every entry the pull request adds or modifies must pass the validator.
- A pull request that adds an entry gets the `breaking` label automatically, so it appears under
  "⚠️ Breaking / manual action on upgrade" in the release notes.

Editing the description re-runs the check; no new commit is needed.
