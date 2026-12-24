# Upgrading the Forge analytics fork

Upgrade to a specific Card-Forge revision on an integration branch. Keep the fork's published history intact and record the upstream revision in the upgrade PR. Use the [AI patch ledger](ai-patches.md) to decide which patches to carry forward, revise, or retire.

## 1. Pin both sides of the upgrade

Record the accepted upstream SHA, the fork commit being upgraded, the candidate upstream SHA, and any AI branches you intend to test. The original analytics fork started at Forge commit `1e5864529ef3025f75979b49cd7f04449c575bca`. For later upgrades, take the accepted SHA from the last merged upgrade PR.

`origin` is the analytics fork. If the official remote is missing, add it once with `git remote add upstream https://github.com/Card-Forge/forge.git`. Inspect both remotes before fetching.

```sh
git remote -v
git fetch origin
git fetch upstream --prune
git remote show upstream
git status --short
```

Use the branch reported by `git remote show upstream`, or a release tag if the upgrade targets a release. Choose a candidate and resolve it to a commit SHA. Put the three recorded SHAs in the placeholders below. Run these commands from the repository root.

```sh
old_upstream='<accepted upstream SHA>'
candidate='<candidate upstream SHA>'
fork_base='<fork commit to upgrade>'
candidate_short=$(git rev-parse --short "$candidate")
upgrade_branch="upgrade/forge-$candidate_short"
upgrade_dir="../forge-upgrade-$candidate_short"

git merge-base --is-ancestor "$old_upstream" "$candidate"
git merge-base --is-ancestor "$old_upstream" "$fork_base"
git log --oneline "$old_upstream..$candidate"
git diff --name-status "$old_upstream" "$candidate"
git diff --name-status "$old_upstream" "$fork_base"
```

Check that both ancestry commands succeed before using this workflow. If upstream changed history, or a release target predates the accepted SHA, identify the correct base before integrating. Save any work in progress on its own branch if those changes belong in the trial. A worktree created from a commit contains only committed changes.

## 2. Save a baseline

Run the focused suite in a checkout of `fork_base`. Record the Java and Maven versions and keep the output with the upgrade notes.

```sh
java -version
mvn -version
mvn -pl forge-analytics -am \
  -Dtest=GameArgumentsTest,ForgeCommanderTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Save the exact deck files, seat order, AI profiles, search mode, seeds, and current game-result JSON for the replay cases below. Keep a copy of any custom `.ai` profiles outside the checkout. The result JSON contains deck and profile hashes you can check when comparing runs. Use the [CLI build and run instructions](../../forge-analytics/README.md#build-and-run) with the resources from the checkout being tested.

## 3. Integrate on a worktree

Create a sibling worktree so the current checkout stays available for baseline comparisons.

```sh
git worktree add -b "$upgrade_branch" "$upgrade_dir" "$fork_base"
cd "$upgrade_dir"
git merge --no-ff "$candidate"
```

If the merge stops, use `git status --short` and `git diff --name-only --diff-filter=U` to list conflicts. Read the upstream and local behavior before resolving each one, then stage the resolutions and run `git merge --continue`. The two diffs from step 1 also surface overlapping changes that Git merged automatically. Inspect those files for changes to candidate ordering, phase timing, payment, and event delivery.

For local AI changes still on a feature branch, bring those commits into the trial after integrating the fork base. Apply dependent commits in order. For a small patch that upstream appears to replace, run its behavior check with that local patch absent before deciding to retire it. Record the upstream commit and the check that passed. Keep the existing regression where it still expresses the behavior you depend on.

## 4. Validate behavior and the desktop flow

Run the focused suite again on the integration branch. Build the packaged CLI with `mvn -pl forge-analytics -am -DskipTests package`. Launch the desktop build and verify **Commander Analytics** can run a game, display its result, and load both an earlier result JSON and a newly generated one. Check per-seat stats, the game log, and turn snapshots.

| Patch | Forge area to inspect | Acceptance check |
| --- | --- | --- |
| Graveyard cast context | Cost calculation, cast history, alternate spell faces | With Green Goblin in play, Faithless Looting flashback is payable for one red, and the preview restores the card's cast context. |
| Discard and recast | Discard selection, cost payment, mayhem, copied stack | Psychic Frog pays with the recoverable Signet and the AI can cast it for zero. Big Score can choose a recoverable Talisman and keep the expensive card. |
| Group attacks | Attack constraints, candidate ordering, combat search | Arthur and Chivalric Alliance can gain a trigger by adding a legal attacker. The combat picker can evaluate that attack. |
| Temporary creature blink | Zone changes, delayed triggers, object identity | A blink saves the creature remembered by Arthur or Sneak Attack. |
| Selfless Spirit | Threat prediction, combat damage, sacrifice policy | The AI can sacrifice Selfless Spirit to save a more valuable creature from lethal damage. |
| Life-loss payoffs | End-step targeting, counters, payment order, survival checks | Betor uses a painful tap when it helps reach a better return. Willowdusk accounts for life already gained. |
| Commander face preference | Command-zone candidates and search paths | A configured face is preferred when payable, and the pilot can wait for it. An unconfigured profile uses normal selection. |

Use the following saved scenarios as a compact replay set. Start with one seed each. Run the longer sweeps separately when an upgrade touches the relevant behavior or changes a representative replay.

| Scenario | Seed | What to inspect |
| --- | --- | --- |
| Arthur, Eshki, Green Goblin, and Teval | `-7888888888` | Group attack opportunities and Selfless Spirit timing. |
| Four Green Goblin decks with the back-face preference | `-1747480548560096298` | First commander face, discard outlet use, and same-turn mayhem casts. |
| Four Betor decks | `7107166967536349964` | Painful mana payment, standalone painful taps, and reanimation targets those taps unlock. |

Compare the decisions and available options alongside runtime. An upstream change can alter the game before the original decision comes up. When that happens, use the fixed-board regression to verify the behavior and describe the divergence in the replay notes. Record timed-out seeds and keep completed, retried, and omitted runs visible. Use the checked-in runtime for the main comparison, and record any changed deadline when retrying a game.

## 5. Open the upgrade PR

Include the following in the PR:

- Accepted upstream SHA, candidate upstream SHA, and fork baseline SHA.
- Patches kept, revised, or retired, with the behavior check and the upstream commit when applicable.
- Merge conflicts and clean merges that still required behavior changes.
- Focused test results, desktop smoke results, and replay artifacts with their seeds, profiles, and deck hashes.
- Time spent resolving conflicts, diagnosing behavior changes, and waiting for verification.

Merge after the required checks pass and update the accepted upstream SHA in the PR record. Keep the previous known-good fork revision available for comparison. For a regression discovered after merge, open a revert PR against the integration merge or the responsible follow-up commit and rerun the focused tests.

Use the first trial to measure the real cost of an upgrade. If behavior diagnosis dominates, improve the fixed-board tests and decision logs. If the same Forge files repeatedly conflict, prioritize a smaller hook or an upstreamable fix in those files. If replay runtime dominates, keep the merge gate focused and run the broader seed set as a separate job.
