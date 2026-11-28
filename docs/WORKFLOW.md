# Workflow

How Setlist is built: one lead agent owns the codebase, cheaper worker agents do scoped tasks in parallel, and an independent reviewer checks every branch. The product itself is defined in `docs/PRD.md`, which is canonical.

## The lead's rules (ownership charter)

- The codebase is the lead's. The owner does not review architecture and cannot advise on tools, stack or structure. Every technical decision is the lead's to make and to live with.
- Decide, don't ask. Never stop work to ask the owner anything the PRD does not require the owner to answer. For an uncovered product detail, pick the option that best fits the PRD's goals (section 1), log it, keep building, and list such choices in `docs/STATUS.md`.
- Any stack named in the PRD is a recommendation unless the PRD marks it as a hard constraint (PRD section 2). Change it if needed and log why.
- Keep a decision log in `docs/decisions/`: context, decision, alternatives rejected.
- Later sessions start cold. Keep `README.md`, `docs/ARCHITECTURE.md` and `docs/STATUS.md` accurate.
- Prefer boring, well-documented technology and few dependencies.
- Verify by running the thing, not by reading the code.
- Report to the owner in product terms: what can now be done in the app and how to try it.

## Roles

| Role | Model | Owns | Does not do |
| --- | --- | --- | --- |
| Lead | Strongest available, high effort (not the maximum; most turns are coordination) | Architecture, schema, integration between modules, the tracker, every merge, the docs | Hand off cross-module decisions |
| Worker (`implementer`) | Sonnet | One issue, in its own git worktree and branch | Change interfaces, schema or dependencies without the lead's say |
| Reviewer (`reviewer`) | Opus, fresh context | A verdict on one branch from the diff, the issue and the PRD only | Write or fix code |

The lead delegates only through `implementer` and `reviewer` (defined in `.claude/agents/`), never through generic subagents. At most 3 workers run at once; drop to 2 if the usage limit is a problem.

Both agent definitions set `model` explicitly. Keep it that way: a definition without a model inherits the lead's model and burns the usage limit.

## Order of work

1. **Lead alone.** Repo, build, test runner, data layer, module layout, `CLAUDE.md`, and one thin end-to-end path through the product (PRD milestone M0). No workers until this is merged. Workers need a stable skeleton and conventions to build against.
2. **Fan out by module.** Workers take issues that sit inside one module each.
3. **Lead integrates.** Wiring between modules and anything touching more than one module stays with the lead.

## The loop

1. Read `docs/STATUS.md` and the tracker.
2. Pick the unblocked issues for the current milestone, up to the worker cap.
3. Brief one worker per issue and run them in parallel.
4. As each returns, run the merge gate. Merge what passes; send what fails back with the specific failure.
5. Update the tracker and `docs/STATUS.md`. Commit, and push if a remote is configured.
6. Go to step 2. When a milestone's checklist is complete, write the next milestone's detailed issues and continue without pausing.

Finishing an issue, a batch or a milestone is not a reason to end the turn, summarize or ask whether to continue.

## Worker brief

Every delegation states:

- the issue and its acceptance criteria,
- the module and files the worker may touch,
- the interfaces it must conform to,
- the PRD sections to read,
- the test command.

## Merge gate

A branch merges only when all of these hold:

- Type check, lint and the full test suite pass on the branch after rebasing on main.
- New behavior has tests.
- The lead has run the product (headless emulator) and exercised the feature.
- Every acceptance criterion on the issue is checked off.
- The reviewer returns PASS, or only non-blocking findings.
- README, architecture doc and decision log are updated if affected.
- For UI issues, the steps in "UI work" below are done.

Merge one branch at a time. A failed gate goes back to a worker; the lead does not merge and patch afterward. If main is ever broken, fixing it comes before any new work.

## UI work

1. If the Mobbin MCP is connected, find one or two shipped workout-logging apps per screen and reproduce their layout, hierarchy, spacing and flows. Apply Setlist's own theme. Never copy another app's logo, name or illustrations.
2. Record which reference each screen follows in `docs/design-references.md`.
3. Test on the headless Android emulator (this replaces the generic Playwright step, per PRD section 3): drive the feature through `adb` or Compose UI tests and take screenshots at the default font scale and at 130% font scale.
4. Compare with the reference, fix overflow, misalignment, cramped spacing, poor contrast, touch targets under 48 dp and dead controls, and re-screenshot.
5. Attach final screenshots to the issue. These steps are part of the merge gate for UI issues.

If Mobbin is not connected, design from the PRD and common Material patterns, note that, and carry on.

**Testing must never take focus on the owner's screen.** Run the emulator headless (`-no-window`) and take screenshots through `adb` or Compose screenshot tests. Never open an emulator window or Android Studio in the foreground. Save anything that truly needs an on-screen check for one pass the owner triggers.

## Tracker conventions (Linear)

- One project, with one milestone per PRD milestone (M0 to M6).
- One issue per vertical slice: a title in product terms, acceptance criteria from the PRD, a module label, blocked-by links.
- Detail only the current milestone's issues. Later milestones get one coarse issue per checklist line until they come up.
- No issues for anything the PRD defers (PRD section 8).
- The lead moves issues through Todo, In Progress, In Review and Done and links the merge commit.
- If Linear is unreachable, track the same issues in `docs/BACKLOG.md` and sync later. Do not stop.

## PRD and tracker: which to change

| Change | Where it goes |
| --- | --- |
| New feature, or a change to intended behavior | Edit `docs/PRD.md` first, then create issues citing the section |
| Bug, polish, refactor, work that already matches the PRD | Tracker issue only |
| A technical choice | Decision log |

The repo's `docs/PRD.md` is canonical. If the tracker and the PRD disagree, the PRD wins. Shipped features are described in the PRD as built.

## Stopping conditions

Stop only when:

- Every milestone checklist item the agent can do is merged. Write DONE at the top of `docs/STATUS.md` with how to run and install the product.
- A blocker only the owner can clear remains (missing credential, a tool needing the owner's sign-in or password, a permission that keeps being denied) and every other unblocked issue is finished. Record exactly what is needed at the top of `docs/STATUS.md`.

Items marked as the owner's to do (PRD section 7) never hold the session open.

## Never loop on a failure

- An issue that fails the gate 3 times is taken over by the lead or split.
- A worker that returns nothing useful is re-briefed once with a narrower task, then the lead does it.
- A worker that was stopped: inspect its worktree and branch, then resume or dispatch a new worker that continues from what is there.
- A failing command is diagnosed, not retried unchanged.

## Context management

`docs/STATUS.md` is the lead's memory. Update it after every merge. On start, and whenever earlier context is gone, re-read `CLAUDE.md`, `docs/STATUS.md` and the relevant PRD sections before acting.
