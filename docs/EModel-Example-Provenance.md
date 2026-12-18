# Example content provenance & licensing

The framework ships model/instance content for its examples and tests. This records where each piece
comes from and under what license, so an adopter (or a legal review) can vendor the framework without
surprises.

## Summary

| Content | Origin | License |
| --- | --- | --- |
| **Library** model + Gutenberg instance corpus (`http://www.humanfactor.com/Library`, `/Person`) | Authored in-house for this project | This project's license (no third-party terms) |
| **Extended Library** brown-field on-ramp (`ExtLibraryExampleScaffold` / the ExtLibrary example wizard) | Derived from Eclipse EMF's `org.eclipse.emf.examples.library` sample | Eclipse Public License 2.0 (see below) |
| **ExtLibrary** out-of-core model (`http://www.humanfactor.com/ExtLibrary`): `examples/library-partitioned-example` and the `test` module's out-of-core tests | [Tessera](https://github.com/sdybiec/Tessera)'s workload metamodel, itself after EMF's Extended Library sample | Eclipse Public License 2.0 (see below) |

## Primary corpus — the Library model (in-house, clean)

The framework's **worked examples** (`examples/library-dynamic-example`,
`examples/library-generated-example`) and its **multi-version test corpus** use a single original model:

- namespaces `http://www.humanfactor.com/Library/<version>` and `http://www.humanfactor.com/Person/<version>`,
  versioned `0.5.0 → 2.4.0`;
- the Ecores, generated Java, migrators/copiers, and the example instances (a small Gutenberg-flavoured
  library) were all **authored for this project**.

This content carries no third-party license — it is covered by this repository's own license. It is *not*
the Eclipse Extended Library sample and shares no code or schema with it; the resemblance is only that
both model a library of books and writers.

## Brown-field on-ramp — the Extended Library example (EPL-2.0 origin)

The brown-field adoption on-ramp — `ExtLibraryExampleScaffold` in `emodel-tools-core` and the "Extended
Library example" Eclipse wizard — uses a compact Ecore **derived from the Eclipse Modeling Framework's
`org.eclipse.emf.examples.library` (Extended Library) sample**. Specifically it reuses that sample's:

- EPackage name `EXTLibrary` and nsPrefix `extlibrary`;
- nsURI base `http://www.eclipse.org/emf/examples/library/extlibrary` (the framework adopts it at
  `.../extlibrary/1.0.0`);
- `Library` / `Book` / `Writer` structure (a compact subset).

The Eclipse EMF project and its bundled examples are distributed under the **Eclipse Public License 2.0**
(<https://www.eclipse.org/legal/epl-2.0/>). This derived on-ramp content therefore carries EPL-2.0
provenance. It exists purely to let a developer evaluate Cambium's *adopt* / freeze-and-bump flow against a
model they already recognize; it is a demonstration on-ramp, not part of the framework's runtime or its
primary example set.

The single copy of this content lives in the `EXTLIBRARY_ECORE` constant of `ExtLibraryExampleScaffold`
(attributed in its Javadoc). Anyone repackaging the framework who wishes to avoid EPL-licensed content can
drop the Extended Library on-ramp (the scaffold, its wizard, and their tests) without affecting the runtime
or the in-house Library examples.

## No other bundled third-party model content

The framework depends on Eclipse EMF/Ecore, EMF Compare, and standard Java/Maven libraries at build/runtime
under their own licenses (declared in the POMs), but ships **no other third-party model or instance content**
as example data beyond the Extended Library on-ramp described above.

## Out-of-core model — ExtLibrary (EPL-2.0 origin)

The out-of-core migration example (`examples/library-partitioned-example`) and the `test` module's out-of-core
tests (`com.humanfactor.emf.emodel.outofcore`) use **ExtLibrary**, the workload metamodel of
[Tessera](https://github.com/sdybiec/Tessera) (`extlibrary.ecore` in
`com.humanfactor.emf:partitioning`), which follows the Eclipse EMF Extended Library sample. Both projects are
distributed under the **Eclipse Public License 2.0**, as is this content. Cambium's copies carry their own
namespaces, `http://www.humanfactor.com/ExtLibrary/<version>`, and their own versions (1.0.0 to 2.1.0), and the
example's mark `Library.branches` as fragmenting. The instances are generated at test time; the example's code is
generated at build time from its genmodels.
