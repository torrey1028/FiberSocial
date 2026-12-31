---
name: fibersocial-git-workflow
description: The mandatory git, worktree, and PR conventions for every change in the FiberSocial repo. Use for any code, doc, or config change — starting new work, updating an open PR, reviewing a PR, deciding when a PR is done, writing commit/PR text, or picking the next backlog issue.
---

# FiberSocial git & PR workflow

This is the single source of truth for how changes ship here. Other skills defer to it. Read the rules; they are not optional even for a one-line fix.

## The four hard rules (never break)

1. **Never push to `main`.** Every change — even a one-line doc or config fix — goes through a feature branch + PR.
2. **Never edit the primary checkout in place.** Always cut a fresh worktree first (below). This is the maintainer's and agents' rule. Contributors may use a plain clone and branch instead; CONTRIBUTING.md does not require worktrees.
3. **Never merge a PR into `main` yourself.** `gh pr merge` (and any equivalent) is forbidden for it. Hand the PR URL to the user and wait. Exception: a PR into a long-lived feature branch (a base other than `main` or `release/*`) may be merged without the owner, under these conditions:
   - **Long-lived feature branch** = a branch the owner set up as an integration branch for an epic, branched from `main` (e.g. `feat/group-chat`). An ordinary per-change PR branch (even one named `feat/<slug>`) is not one.
   - **Who merges:** the agent that assigned the work and ran its independent review, never the agent that wrote the PR.
   - **How:** squash (one commit per PR), at the reviewed head SHA. Exception: a main-sync PR is merged with a merge commit (`gh pr merge --merge --match-head-commit <sha>`). A main-sync PR is one whose commits include a merge of `origin/main` into the branch (a merge commit with a `main` commit as a parent) and which carries no change beyond that merge, its conflict resolution (including a fix for a conflict that compiles but fails a test) and merges of the base branch; its title says so too (for example "merge main into <branch>"), but the commits are what count. The reviewers confirm that the PR changes nothing beyond these (the diff of the merge against a plain merge of its parents shows only conflict resolution). A squash drops `main` as a parent, so the merge base does not move and the branch conflicts with `main` again on the same files.
   - **When:** no blocking review finding is open, and every check has finished green: every check finished and none failed. A skipped check (for example by a path filter on a docs PR) counts as finished. A PR with no checks, or without the expected named checks, is not green; CLAUDE.md's "CI coverage gate and shared steps" section, bullet "PRs into a long-lived feature branch (CI)", says which checks.
   - A **long-lived** feature branch goes into `main` by the owner, with a merge commit (not a squash), so its history is kept.
   - **Release branches `release/X.Y`:** the exception above never covers them. The owner merges every PR into a `release/*` branch; an agent never runs `gh pr merge` on one. Each such PR gets both reviewers whatever its size, and its body says "Refs #N".
   - **Forward-port:** every merged release fix gets a forward-port PR into `main`, opened by an implementer and tracked by the orchestrator. A clean forward-port gets the primary reviewer only. The owner merges it like any PR into `main`.

4. **Never commit `ravelry.client_secret`, and never `Read`/`cat`/`echo` `local.properties`** — it holds a real secret that would leak into the transcript. See the build-and-run skill for the redacted-inspection pattern.

## Start every change in a fresh worktree

From the repo root (`git rev-parse --show-toplevel` — your checkout or worktree):

```bash
git worktree add ../FiberSocial-<slug> -b <type>/<slug>
```

- Branch prefix = commit type: `feat/`, `fix/`, `chore/`, `docs/`.
- **TRAP: the primary checkout routinely holds other sessions' uncommitted WIP.** Editing in place entangles their changes into your diff — you cannot cut a clean single-purpose PR, and you may revert their work by accident. Always work in the new worktree.
- **TRAP: a fresh worktree does NOT get `local.properties` or the release keystore** (both gitignored). Copy them in before building or OAuth fails `invalid_client`. See the build-and-run skill for exactly what to copy and from where.

## When the user says to move on to a new task

Don't leave the current worktree stranded while spinning up yet another one next to
it — worktrees accumulate fast and are easy to lose track of. Before starting the
next task, either:

- **Remove it**, once its PR is opened and there's no reason to keep it around:
  confirm it's clean (`git status --short`), `cd` back to the primary checkout, then
  `git worktree remove ../FiberSocial-<slug>`. Confirm with `git worktree list`.
- **Repurpose it**, if the new task is a direct continuation of the same branch/PR
  (addressing review comments, a same-PR follow-up) — reuse the existing worktree
  instead of adding another.

Run `git worktree list` periodically to catch orphans. It will also show worktrees
from other sessions — leave those alone, but flag anything that looks like a
duplicate of work you're about to do (e.g. a branch name close to yours) before it
turns into a merge conflict with your own PR.

## Update an open PR after its base moved

```bash
# from inside the PR's worktree
git fetch origin
git merge origin/<base>   # <base> = the PR's base branch (main, a `release/*` branch, or a long-lived feature branch); resolve any conflicts. A PR into `release/*` merges `origin/release/X.Y`, never `origin/main`: a release branch never takes `main`, only the release machinery comes over, in its own PR
git push                # plain push, NO --force
```

- **TRAP: do NOT rebase + force-push.** The user squash-merges every PR into `main` and into `release/*` (PRs into a long-lived feature branch: see rule 3), so linear history is irrelevant, and a merge never rewrites history. A force-push once clobbered a just-merged sibling PR. Only rebase if the user explicitly asks.

## Reviewing a PR

**TRAP: `git merge origin/<base>` (the PR's base branch) into the PR's worktree FIRST, before you diff or run any finders, and diff against `origin/<base>`.** Otherwise commits that already landed on the base show up in the diff as phantom "reverts" and you will chase ghosts.

Then check the PR against `.claude/agents/kmp-code-reviewer.md`, the project checklist. Fixes land as new commits on the PR branch (no force-push). The maintainer merges PRs into `main`; for a PR into a long-lived feature branch, see rule 3; the owner merges PRs into `release/*` too. Maintainers may also run their own review loop on top.

## When is a PR "done enough to move on"?

Done = the **fast** checks are green **and** the PR is mergeable. The fast checks (all on Ubuntu):

- **Common module JVM tests + coverage** (`common-jvm-tests`, `tests.yml`)
- **Common module Android unit tests** (`common-android-unit-tests`, `tests.yml`)
- **build** — the `Android Build` workflow's `build` job (`android-build.yml`): `assembleDebug` + app unit tests

Do **not** sit and wait on the slow macOS job **Common module iOS (Kotlin/Native) tests** (`common-ios-tests`, ~6 min).

- **CORRECTION to older memory:** that Kotlin/Native job DOES run on PRs and CAN fail the PR — it is not skipped. You just don't *block* on it before moving to the next task; if it later goes red the user pings you.
- **iOS app build + hosted XCTests** (`ios-app-build`) runs on every push to `main`, and on a PR only when it changes an iOS path (`iosMain`, `src/platform/ios/`, the iOS CI actions and `setup-android-build`, `tests.yml`, Gradle files and the gradlew wrapper, the commonMain `storage/` directory; the exact list is the comment in `tests.yml`; the `ios` output of `Detect code changes`). It takes about 37 min.
- **EXCEPTION:** if the PR touches `iosMain` or any Swift, the iOS jobs ARE the gate — wait for `common-ios-tests` and `ios-app-build`.

For diagnosing a red check, see the `fix-ci` skill.

## Push early, verify in parallel

After a clean merge/rebase (no conflicts), push immediately and let CI run **alongside** your local verification — don't serialize them.

## Commit and PR text

End every **commit message** with these two trailer lines:

```
Co-Authored-By: Claude Opus 4.8 (1M context) <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_<id>
```

End every **PR body** with:

```
🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_<id>
```

(The concrete session id/URL is supplied in your environment's git-instructions — use those exact strings.)

## `gh` in scripts

Always pass the repo explicitly — a multi-remote clone otherwise infers the wrong repo:

```bash
gh <cmd> --repo torrey1028/FiberSocial ...
```

## "keep going" / autonomous mode

"keep going" means: pick the next backlog issue and take it end-to-end (worktree → build → deploy → tests → PR) **without asking which one**. Prefer user-facing bugs, then polish. Re-scan the tracker newest-first between features:

```bash
gh issue list --repo torrey1028/FiberSocial
```

For batch issue-fixing see the `fix-issues` skill; for shipping a single change end-to-end see the `write-pr` skill.
