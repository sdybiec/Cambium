# Library — partitioned / out-of-core example

The **out-of-core** Cambium example: an Extended Library model too large to load at once, in the real version,
split into partitions and migrated one partition at a time. It uses
[`emodel-partitioning`](../../emodel-partitioning) and [Tessera](https://sdybiec.github.io/Tessera/),
on **generated** model code.

> Walkthroughs: [migrating it with the driver](../../docs/EModel-Partitioned-Example-Walkthrough.md), and
> [upgrading it as an application loads it](../../docs/EModel-On-Load-Example-Walkthrough.md).
> Guide: [Migrating partitioned models](../../docs/EModel-Partitioned-Migration.md).

## What's here

- **`src/main/resources/model/www.humanfactor.com/ExtLibrary/<version>/`**: four versions, 1.0.0, 1.1.0, 2.0.0
  and 2.1.0. Each has an `extlibrary.ecore`, in which `Library.branches` is marked as fragmenting
  (`http://humanfactor.com/emf/partitioning`, `fragments=true`), and an `extlibrary.genmodel` with
  `containmentProxies="true"`.
- **Generated code, not committed.** ModelForge (`modelforge-maven-plugin`, `generate-all`) generates each
  version's model code at `generate-sources` into `target/generated-sources/model`. With `containmentProxies`, the
  generated `Library.branches` is a resolving containment list that can hold a branch stored in another partition.
- **`upgrade/` and `migrator/`**: the three steps, as type-safe copiers over the generated classes.

  | Step | Change | Locality |
  |---|---|---|
  | 1.0.0 → 1.1.0 | new `Loan.bookTitle`, the lent book's title; the book is in another partition one time in five | L1 |
  | 1.1.0 → 2.0.0 | `Book.pages` renamed `pageCount` (a declared rename); new `Loan.durationDays`, from the loan's dates | L0 |
  | 2.0.0 → 2.1.0 | a loan belongs to the branch that holds its book: each loan of a book in another branch moves there, to another partition (`MovePlanner`) | L2 |

- **`runtime/`**:
  - `PartitionedLibraryEvolutionBuilder`, the lineage over the generated packages;
  - `PartitionedLibrary`, the bootstrap, with the driver, a verifier that checks every loan's title against its
    book, and the partitioner;
  - `LibraryBatchUpgradeConfigurer`, for the command line.
- **`data/LibraryGenerator`** writes a model of any size through the generated 1.0.0 API, as one XMI file without
  IDs.
- **`PartitionedLibraryExample`** runs it all with the driver: generate, partition, migrate to 2.1.0, moves and all,
  verify, publish.
- **`OnLoadLibraryExample`** upgrades the model as an application loads it: the application sees 2.0.0 while the
  files are at 1.0.0, a drain stopped part way finishes after a restart, and an install for 2.1.0 runs the driver
  for its L2 step. With `--store`, the model is in an object store (Tessera's in-memory S3) instead of on disk.

## Run it

```
mvn -pl examples/library-partitioned-example -am install -DskipTests
mvn -q -pl examples/library-partitioned-example dependency:build-classpath -Dmdep.outputFile=target/example.cp
CP="examples/library-partitioned-example/target/classes:$(cat target/example.cp)"

# Migrate with the driver, to 2.1.0:
java -cp "$CP" com.humanfactor.emf.emodel.example.library.partitioned.PartitionedLibraryExample target/partitioned 200

# Upgrade on load, on disk, then in an object store:
java -cp "$CP" com.humanfactor.emf.emodel.example.library.partitioned.OnLoadLibraryExample target/on-load 200
java -cp "$CP" com.humanfactor.emf.emodel.example.library.partitioned.OnLoadLibraryExample target/on-load-s3 200 --store
```

You can also run it from the command line, partitioning first:

```
java … com.humanfactor.emf.emodel.partitioning.PartitionedUpgradeCli \
    --configurer com.humanfactor.emf.emodel.example.library.partitioned.runtime.LibraryBatchUpgradeConfigurer \
    --model target/library --partition target/library-1.0.0.xmi
```

`PartitionedLibraryExampleTest` covers three things:
- it compares the out-of-core result with the full-DOM migration of the same file, object by object, container
  included, to 2.0.0 and through the moves to 2.1.0;
- it checks that the migrated model is the generated classes, with branches held as proxies in a resolving list, and
  every loan in its book's branch;
- it runs the command line.

`OnLoadLibraryExampleTest` runs `OnLoadLibraryExample` on disk and in the store: what the application loads is
upgraded and nothing else, the drain finishes after the restart, the drained model verifies, the originals are gone,
and in the store nothing is kept on the local disk.
