# Rolling back and exporting

> **Take models back to an older version.** When a release has to be withdrawn, roll its models back so the
> previous release can read them again, keeping the edits users made since. When another application reads only an
> older version, export copies at that version. Both run *inverse steps* that you write next to your forward steps,
> and both tell you exactly which values the older version cannot hold.

Downgrade is new in 2.3.0 and opt-in: until you write an inverse step for a version, a model cannot be taken back
past it. Models kept as ordinary files are supported; partitioned models are not yet. The design, with the options
that were weighed, is [Downgrade](EModel-Downgrade-Design.md).

## When to use what

| You need | Use |
|---|---|
| To undo an upgrade that nobody has edited since | `RestoreCli` with the backup the upgrade took: it gives back the exact bytes |
| To go back to the previous release, keeping edits made since | A **rollback**: `DowngradeCli` without `--output` |
| A copy for an application that reads only an older version | An **export**: `DowngradeCli --output <dir>` |

## 1. Write the inverse steps

An inverse step goes back one version: from N+1's package to N's. It is a `CopierMigrator`, written exactly as a
forward step is, with the two package URIs the other way round:

```java
/** 2.0.0 back to 1.1.0: pageCount is pages again, and durationDays goes. */
public class LibraryInverseV2_0_0 extends CopierMigrator {
    public LibraryInverseV2_0_0() {
        super("http://www.example.com/Library/2.0.0", "http://www.example.com/Library/1.1.0");
    }

    @Override
    public VersionCopier createCopier(EModel targetEModel) {
        return new LibraryVersionCopier(targetEModel) {
            {
                declareFeatureRename("Book", "pageCount", "pages");
                declareHandled("Loan", "durationDays"); // computed from the loan's dates going forward
            }
        };
    }
}
```

The copier copies by name into the older version. For each value it cannot copy by name, decide:

- **It has a home in the older version under another name:** declare the rename, as for `pages` above, or set it in
  the copier's hooks.
- **It is derived from other values, so the forward step makes it again:** declare it handled, as for
  `durationDays`. Dropping it loses nothing.
- **The older version has nowhere for it:** leave it. The downgrade reports it as lost whenever it is set (§3).

### Generated inverses for steps that only rename

If the forward step's copier only copies by name and declares renames, you do not have to write its inverse:
`addReversed` builds one that copies the other way with every declared rename turned round.

```java
steps.addReversed(new LibraryMigratorV1_1_0());
```

Whatever the forward step makes in `finalize` or its hooks is not made back, so a value it computed is reported as
lost unless it really is lost (for that, write the inverse by hand and declare it handled). A step that moves objects
(`MovePlanner`) has no generated inverse.

## 2. Register them

Give the command line a `DowngradeConfigurer`: the `BatchUpgradeConfigurer` your batch upgrade already uses, plus the
inverse steps. One class can serve both commands.

```java
public class LibraryDowngradeConfigurer extends LibraryBatchUpgradeConfigurer implements DowngradeConfigurer {
    @Override
    public void registerInverseSteps(InverseSteps steps) {
        steps.add(new LibraryInverseV2_1_0())
             .addReversed(new LibraryMigratorV1_1_0())
             .add(new LibraryInverseV1_0_0());
    }
}
```

In code, pass the same `InverseSteps` to a `ModelDowngrader` (§5).

## 3. What a downgrade loses, and how it tells you

A downgrade **measures** what it loses on each model's data. After every inverse step it runs the same check that
catches a forward step dropping a value ([value-carry check](EModel-Developer-On-Ramp.md#check-at-run-time-that-every-value-was-carried-across-valuecarrypolicy)):
every set value of every object that has no counterpart in the older version, and is not declared handled, is a loss,
reported with the object's class, its ID, the feature and the value.

What counts is what is **set**. A feature that only the newer version has loses nothing while nobody has set it. Once
a user sets it after the upgrade, a rollback stops and names it:

```text
Rollback to 1.1.0: 2 file(s) in models
  LOSES      a.xmi: 2.0.0 -> 1.1.0, 1 value(s) lost:
               Book.recommendedBy of _hEG5SfvdEfGIzO2nNYFCZQ: held a Borrower; Book has no feature for it (NO_TARGET_FEATURE)
  ok         b.xmi: 2.0.0 -> 1.1.0, nothing lost
Nothing was written: the rollback would lose the values above. Carry them in the inverse steps, export instead
(--output), or accept the loss (--accept-loss).
```

Before running anything, `ModelDowngrader.plan` lists what each step **can** lose: every feature of the newer version
its copier maps to nothing in the older one and does not declare handled, plus any lines the step declares by
implementing `DeclaresLoss`.

## 4. Run it

`DowngradeCli` (in `emodel`) and the `emodel:downgrade` Maven goal work on a directory of models. Each file's version
is found from its content, so a directory may hold models at several versions; a file already at or older than
`--to` is left as it is.

**Export** copies into another directory, dropping and reporting what the older version cannot hold:

```bash
java com.humanfactor.emf.emodel.downgrade.DowngradeCli \
    --configurer com.example.LibraryDowngradeConfigurer \
    --input models --to 1.1.0 --output models-1.1.0
```

**Rollback** rewrites the files in place, so it needs a backup directory:

```bash
java com.humanfactor.emf.emodel.downgrade.DowngradeCli \
    --configurer com.example.LibraryDowngradeConfigurer \
    --input models --to 1.1.0 --backup backup-before-rollback
```

A rollback is **all or nothing**. Every file is taken back in memory first; if any one fails, or would lose a value,
nothing is written, not even the backup. Otherwise each original is copied to the backup directory and checked
before it is overwritten, with the manifest `RestoreCli` reads, so a rollback can itself be undone:

```bash
java com.humanfactor.emf.upgrade.RestoreCli --backup backup-before-rollback --output models
```

| Option | Meaning |
|---|---|
| `--to <version>` | The version to go back to (required) |
| `--output <dir>` | Export copies there; without it, roll back in place |
| `--backup <dir>` | Rollback: where the checked originals go (required to write) |
| `--accept-loss` | Let a rollback go ahead when it loses values; they are still reported |
| `--dry-run` | Take every file back in memory and report, writing nothing |
| `--ext <ext>` | File extension to match (default: the configurer's) |
| `--strict` | Fail a file whose result does not validate |

The Maven goal takes the same options as properties:

```bash
mvn com.humanfactor.emf:emodel-maven-plugin:downgrade \
    -Demf.configurer=com.example.LibraryDowngradeConfigurer \
    -Demf.input=models -Demf.to=1.1.0 -Demf.backup=backup-before-rollback
```

The exit code is 0 when everything was taken back, 1 when a file failed or a rollback was refused, and 2 for a usage
error.

## 5. In code

```java
ModelDowngrader downgrader = new ModelDowngrader(upgrader, steps); // your EModelEvolutionModelUpgrader
DowngradePlan plan = downgrader.plan(from, to);                     // reads no model
System.out.println(plan.render());                                  // the steps, and what each can lose

DowngradeResult result = downgrader.downgrade(input, uri, from, to, DowngradeMode.ROLLBACK, monitor);
byte[] older = result.getBytes();                                   // write it where you like
```

In `ROLLBACK` mode a loss throws `DowngradeLossException`, which lists the values, unless you call
`setAcceptLoss(true)`; in `EXPORT` mode the result carries them in `getLosses()`. There is also a
`downgrade(root, from, to, mode, monitor)` for a model already loaded, which leaves the loaded model as it was.
Nothing is written by the downgrader itself.

## 6. Test your inverse steps

Every inverse step should pass two round trips, on generated or real data:

1. **Older data comes back unchanged.** Take a model at N, upgrade it to N+1, downgrade it in `ROLLBACK` mode: nothing
   is reported lost, and the result equals the original.
2. **Newer data loses only what is reported.** Take a model at N+1, downgrade it in `EXPORT` mode, then upgrade it
   again: the result equals the original except in the values the downgrade reported.

Cambium's own tests do both for the ExtLibrary chain (`ModelDowngraderTest` in the `test` module), and check that
removing one declared rename from an inverse step makes the rollback refuse, naming every value it would lose.

## Not yet supported

- **Partitioned models.** The out-of-core driver still refuses a downgrade. Phase 2 adds it, with inverse move plans
  for steps that move objects between partitions.
- **Downgrade on load.** Going back is an operator's decision, run as a command, never as a side effect of opening
  a model.
- **The IDE.** Writing inverse steps, seeing which steps have one, and generating their tests from the Eclipse
  tooling are phase 2.
- **Declaring inverse steps in `plugin.xml`.** For now they are registered in code, through the configurer.
