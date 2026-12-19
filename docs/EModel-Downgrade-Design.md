# EModel Design: Downgrade (rolling back and exporting)

> **Take a model back to an older version, on purpose and with its losses named.** Cambium has always upgraded
> forward only. This page designs the way back: opt-in *inverse steps*, run newest first, with every value a step
> cannot carry back reported before anything is written. It serves two uses: rolling a deployment back to the
> previous release of an application, and exporting a copy for an application that reads only an older version.

**Status: phase 1 built, for 2.3.0.** Phase 1 (§8) covers models kept as ordinary files: the `downgrade` package in
`emodel`, the `DowngradeCli` command and the `emodel:downgrade` Maven goal. The user guide is
[Rolling back and exporting](EModel-Downgrade.md). Partitioned models and the IDE are phase 2.

## 1. The two uses

| | Rolling back a deployment | Exporting to an older application |
|---|---|---|
| What happens | Release N+1 is withdrawn; release N must read the models again. The models are rewritten in place at version N. | A copy is written at version N for another application. The stored model stays at N+1. |
| Edits since the upgrade | Must survive, wherever version N can hold them. This is why a restore from backup is not enough: it throws them away. | Not an issue: the copy is made from the current model. |
| Losing a value | Not acceptable by default. A value version N cannot hold stops the rollback, unless the operator accepts the loss. | Acceptable, and reported. |

Restoring the verified backup ([PR-2](EModel-Production-Readiness-Roadmap.md)) stays the right tool when nothing has
been edited since the upgrade: it gives back the exact bytes. A downgrade is for when the models have moved on.

## 2. Why inverse steps, not something else

The other options were: restore only (loses edits), lossless upgrades that stash every dropped value in the upgraded
file so a downgrade can put it back (a change to every upgraded file, and the stash must survive edits made in the
new version), and exporting only (no rollback). Inverse steps serve both uses, need no change to upgraded files, and
cost nothing for a project that never writes one: a downgrade across a step with no inverse is refused, naming the
step. Lossless upgrades stay possible later, on top of this design, for projects that need an exact rollback across
a lossy step.

## 3. Inverse steps

An inverse step takes a model from version N+1 back to version N. It is an ordinary `IMigrator`, usually a
`CopierMigrator`, whose source is N+1's package and whose target is N's. Nothing in `IMigrator` or the copier
assumes a direction: a `VersionCopier` copies into whichever version it is given, by name, through declared renames
and through its hooks. So an inverse step is written exactly as a forward step is:

```java
public class LibraryDowngradeV2_3_0 extends CopierMigrator {
    public LibraryDowngradeV2_3_0() {
        super("http://www.humanfactor.com/Library/2.3.0", "http://www.humanfactor.com/Library/2.2.0");
    }
    @Override
    public VersionCopier createCopier(EModel targetEModel) {
        return new LibraryDowngradeCopierV2_3_0(targetEModel);
    }
}
```

Inverse steps are kept apart from forward steps. The migrator registry, `plugin.xml` and the evolution all key a
step by its source version, and a version has one forward step; an inverse step from the same version would collide
with it. Phase 1 therefore registers inverse steps in their own registry, `InverseSteps`, which an application fills
in code, and which the command line fills through its configurer (§6). Declaring them in `plugin.xml` is phase 2.

### 3.1 Generated inverses for structural steps

Many steps only rename classes or features, add optional features, or change nothing but the namespace. Their
inverse is mechanical: copy by name, with every declared rename turned round. `InverseSteps.addReversed(forward)`
builds it from the forward step: it asks the forward step for its copier and makes a `NameMatchingVersionCopier`
that copies the other way, with the forward copier's `declareClassRename` and `declareFeatureRename` reversed and
its metadata extractor reused.

Only declared renames are reversed. A forward step that transforms values in `finalize` or its hooks needs a
hand-written inverse; reversing it by name drops what the hooks made. That is never silent: the downgrade's value
check (§4) reports every value the generated inverse did not carry back, so a wrongly generated inverse shows up as
a loss, not as a quietly wrong model.

### 3.2 Declared loss

Some losses are known in advance: version N has no feature for `Book.isbn13`, so a downgrade drops it whenever it
is set. An inverse step can say so by implementing `DeclaresLoss`, whose `declaredLoss()` returns one line per
known loss. The plan (§5) shows these before anything is read, so an operator learns what a rollback can lose
without running it. A declared loss is information only: what a downgrade actually refuses or reports is the
measured loss of §4.

## 4. Measured loss

Every step's copier can already check that it carried each value across: `VersionCopier.checkValuesCarried()`
lists every set feature of every copied object that has no counterpart in the copy, or whose counterpart holds
fewer values (the [value-carry check](EModel-Developer-On-Ramp.md#check-at-run-time-that-every-value-was-carried-across-valuecarrypolicy) of 2.0). Forward steps run it to catch bugs. A
downgrade runs it on every inverse step and keeps what it finds: that list *is* the loss of this downgrade, for this
model, measured on its data rather than predicted.

This is what makes a rollback safe to automate. A feature that exists only in N+1 but was never set loses nothing,
so the rollback goes ahead; one that was set is reported with the object, its ID and the value, and the rollback
stops. An inverse step that carries a value somewhere else, or drops it on purpose, says so with
`declareHandled`, exactly as a forward step does, and that value is then not counted.

## 5. The downgrader

`ModelDowngrader` takes the upgrader the application already has (for its evolution, its load and save options and
its policy for references to other documents) and the inverse steps, and offers:

- `plan(from, to)`: the inverse steps that take `from` back to `to`, newest first, each with its declared loss; or
  the first version that has no inverse step, which makes the downgrade impossible. It reads no model.
- `downgrade(input, uri, from, to, mode, monitor)` for a document, and `downgrade(root, from, to, mode, monitor)`
  for a loaded model: runs the steps, collects the measured loss, and returns the model at `to` with that loss.

The chain is found by following inverse steps from `from`: each must target an older version of the same
evolution, and the chain must land exactly on `to`. Overshooting `to`, a step whose target is not in the evolution,
and a cycle are refused.

`mode` is `EXPORT` or `ROLLBACK`. In `EXPORT` the model is returned whatever was lost, with the loss. In `ROLLBACK`
any measured loss throws `DowngradeLossException`, which carries the loss, unless the downgrader was told to accept
loss; nothing is written either way, because the downgrader only returns the model and its caller writes it. XMI
IDs are carried back as an upgrade carries them forward, and post-migration validation runs on the result.

## 6. Command line and Maven

`DowngradeCli` works on a directory of models, like `BatchUpgradeCli`, with the same kind of configurer. A
`DowngradeConfigurer` is a `BatchUpgradeConfigurer` that also registers the project's inverse steps, so one class
serves both commands. For each file the command finds its version the way an upgrade does (from its content), plans
the chain to the version asked for, runs it and writes the result.

- `--to <version>` is required: the version to go back to.
- `--output <dir>` writes copies (export). Without it the files are rewritten in place (rollback), and then
  `--backup <dir>` is required: each original is copied there and checked before it is overwritten, and a backup
  manifest is written, the one `RestoreCli` reads, so a rollback can itself be undone.
- `--accept-loss` lets a rollback go ahead when values would be lost. An export always goes ahead.
- `--dry-run` reads every file, runs the steps and reports what each would lose, and writes nothing.
- A file already at or below `--to` is left as it is and reported.

A rollback is all or nothing across the directory: every file is downgraded in memory first, and if any one would
lose a value (without `--accept-loss`) or fails, nothing is written. An export writes each file it could downgrade
and reports the rest.

The `emodel:downgrade` Maven goal runs the same command with the same options, as `emodel:batch-upgrade` runs
`BatchUpgradeCli`.

## 7. Testing

Every inverse step needs two round-trip properties, and phase 1 tests them on the Library corpus:

1. **Older data comes back unchanged:** a model at N, upgraded to N+1 and downgraded again, equals the original.
2. **Newer data loses only what is measured:** a model at N+1 downgraded to N and upgraded again equals the
   original except in the values the downgrade reported as lost.

Further tests cover refusal (a missing inverse, a rollback that would lose a value), the generated inverse of a
renaming step, and the command line end to end, including the all-or-nothing rollback and its backup.

## 8. Phases

**Phase 1 (2.3.0), built.** Inverse steps and their registry, generated inverses for structural steps, declared and
measured loss, the downgrader, `DowngradeCli` and `emodel:downgrade` for models kept as ordinary files, the
round-trip tests and the user guide. The additions are new API in new and existing packages, with no change to
existing behaviour, so the release is a minor one.

**Phase 2.** Partitioned models: the out-of-core driver accepts a downgrade (it refuses one today), an inverse
`MovePlanner` for steps that moved objects between partitions, and the rule that a model left at mixed versions by
upgrade on load is drained to one version first. A downgrade is never run on load: going back is an operator's
decision. Also the IDE (the Lineage view marks steps that have an inverse, Freeze and Bump warns when a new step has
none, the New Migrator wizard scaffolds the inverse, and Generate Migration Tests writes the round-trip tests) and
declaring inverse steps in `plugin.xml`.

**Later, only if needed.** Lossless upgrades that keep what a lossy step dropped, so that a rollback across it is
exact.

## 9. What this changes in the specification

The framework specification listed "No downgrade path" among its non-goals. It now reads: downgrade is opt-in, per
step, through inverse steps; a version with no inverse step cannot be downgraded past.
