<img src="branding/cambium-wordmark.svg" alt="Cambium" width="300">

# A tour of the Eclipse tooling

What the [Eclipse tooling](EModel-Eclipse-Tooling.md) looks like in use, in four workflows: starting a new
model, evolving it, adopting an existing one, and running upgrades. Each has a short looping clip and stills of
the screens along the way.

The captures are of the real tooling in Eclipse 2025-09, driven by a script rather than by hand
(`releng/com.humanfactor.emf.emodel.ui.docshots`), and the *Doc captures* workflow regenerates them from the
current code. So what you see is what this version of Cambium does. Dialogs are shown without their title bars.

The clips play muted on a loop; use the controls to pause one.

## 1. Start a new evolvable model

**File ▸ New ▸ Project… ▸ Cambium ▸ Start Here** asks what you want to do and opens the right wizard, with the
recommended choices already made. For a new model, that is **New EModel Project**: name the project and the
model, and the wizard writes a Maven project with the first version of the model, its base copier and its
evolution builder.

<figure class="cambium-capture" markdown>
<video src="../ide/golden-path-new-project.webm" autoplay muted loop playsinline controls preload="metadata"
  aria-label="Start Here, then New EModel Project, then the new project in the Package Explorer"></video>
<figcaption>From Start Here to a new EModel project.</figcaption>
</figure>

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![The New Project wizard with the Cambium category open and Start Here selected](ide/new-project-cambium-category.png)
<figcaption>Cambium's category in <strong>New Project</strong>.</figcaption>
</figure>
<figure class="cambium-capture" markdown>
![Start Here: what do you want to do?, with Start a new evolvable model selected](ide/start-here.png)
<figcaption><strong>Start Here</strong>: one page, every journey.</figcaption>
</figure>
</div>

![The New EModel Project page filled in for an Orders model](ide/new-emodel-project.png){ .cambium-capture }

The new project wears Cambium's badge in the Package Explorer, with the model's version: `[Cambium · v1.0.0]`.
Its builder checks the lineage on every build and reports what needs doing as problem markers; a new project
has none.

![The Package Explorer showing orders-model [Cambium · v1.0.0], and an empty Problems view](ide/project-badge-and-markers.png){ .cambium-capture }

The **Cambium Lineage** view is the workflow's home: the model's versions, each step's status and its tests, and
a toolbar with the actions. Here it shows the one version so far.

![The Cambium Lineage view showing Orders with 1 version and integrity OK](ide/lineage-view.png){ .cambium-capture }

## 2. Evolve the model

To change a released model, freeze the current version and bump the living one. **Freeze-and-Bump** in the
Lineage view's toolbar keeps a snapshot of 1.0.0, moves the living model to 1.1.0, and scaffolds the migrator for
the step.

<figure class="cambium-capture" markdown>
<video src="../ide/evolve-freeze-and-bump.webm" autoplay muted loop playsinline controls preload="metadata"
  aria-label="Freeze and Bump from the Lineage view, then the offer to generate the runtime adapter"></video>
<figcaption>Freeze and Bump, from the Lineage view.</figcaption>
</figure>

![The Freeze and Bump wizard with New version 1.1.0](ide/freeze-and-bump.png){ .cambium-capture }

Freeze and Bump also writes the model's evolution snapshot, which needs the runtime adapter. A new project does
not have one yet, so the tooling offers to generate it.

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![The runtime facade has not been generated; generate the runtime adapter now?](ide/freeze-offers-runtime-adapter.png)
<figcaption>The offer to generate the runtime adapter.</figcaption>
</figure>
<figure class="cambium-capture" markdown>
![Generated the runtime adapter; build the project, then run Write Evolution again](ide/runtime-adapter-generated.png)
<figcaption>Done: build, then write the snapshot again.</figcaption>
</figure>
</div>

Now change the living model. Here `Orders` gains a `placedOn` date and a list of `OrderLine`s.

![The 1.1.0 model in the Ecore editor, with placedOn, lines and OrderLine added](ide/living-model-changed.png){ .cambium-capture }

**New Migrator** previews the schema delta between two versions and suggests how to migrate it. For a step that
has no migrator yet it scaffolds the copier and migrator; here Freeze and Bump already did, so the preview is what
it adds.

<figure class="cambium-capture" markdown>
<video src="../ide/evolve-new-migrator.webm" autoplay muted loop playsinline controls preload="metadata"
  aria-label="New Migrator, showing the schema delta from 1.0.0 to 1.1.0"></video>
<figcaption>New Migrator and its schema delta.</figcaption>
</figure>

![New Migrator: the schema delta from 1.0.0 to 1.1.0 lists placedOn, lines and OrderLine](ide/new-migrator-delta.png){ .cambium-capture }

**Generate Migration Tests** writes a round-trip test, with a sample 1.0.0 instance, for every step without one.
The Lineage view then shows the two versions, the step's test, and a **GAP** status: the step's copier does not
yet handle the three changes. The builder's marker for it offers to open the copier.

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![Generated 2 file(s) for the untested step(s)](ide/migration-tests-generated.png)
<figcaption>Migration tests generated.</figcaption>
</figure>
</div>

![The Lineage view showing Orders with 2 versions, the 1.0.0 → 1.1.0 step tested, and status GAP](ide/lineage-two-versions.png){ .cambium-capture }

## 3. Run and upgrade

**Batch-upgrade instances**, in the Lineage view's toolbar, upgrades every instance file in a folder to the
newest version through the generated runtime adapter, in a launched JVM whose output goes to the Console. Here
two 1.0.0 files in `instances/` are upgraded to 1.1.0 into `upgraded/`.

<figure class="cambium-capture" markdown>
<video src="../ide/run-batch-upgrade.webm" autoplay muted loop playsinline controls preload="metadata"
  aria-label="Batch-upgrade instances: the dialog, then the Console reporting 2 of 2 files upgraded"></video>
<figcaption>Batch Upgrade, from the Lineage view.</figcaption>
</figure>

![The Batch-upgrade instances dialog with input folder instances and output folder upgraded](ide/batch-upgrade-dialog.png){ .cambium-capture }

![The Console: Batch upgrade 2/2 succeeded, 0 failed](ide/batch-upgrade-console.png){ .cambium-capture }

The upgraded files appear in the workspace, at the new version.

![An upgraded file open in a text editor, with the 1.1.0 namespace](ide/upgraded-instance.png){ .cambium-capture }

**Window ▸ Preferences ▸ Cambium** sets the defaults the wizards start from and the severity of each builder
check; **Project ▸ Properties ▸ Cambium** overrides the severities for one project.

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![The Cambium preference page](ide/preferences-cambium.png)
<figcaption>Workspace preferences.</figcaption>
</figure>
<figure class="cambium-capture" markdown>
![The Cambium page of the project's properties](ide/project-properties-cambium.png)
<figcaption>One project's severities.</figcaption>
</figure>
</div>

## 4. Adopt an existing model

To bring an existing EMF model under Cambium, select its project and choose **Adopt an existing EMF model** in
Start Here (or right-click its `.ecore` ▸ **Cambium ▸ Add EModel Evolution…**). The wizard's one decision is the
baseline identity: **B** gives the nsURI a version, which Start Here recommends and pre-selects, and **A** keeps
it as it is, so existing data loads unchanged and the change is deferred.

<figure class="cambium-capture" markdown>
<video src="../ide/adopt-existing-model.webm" autoplay muted loop playsinline controls preload="metadata"
  aria-label="Start Here's Adopt route, the strategy choice, and the adopted project"></video>
<figcaption>Adopting an existing model.</figcaption>
</figure>

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![Add EModel Evolution with Strategy B, assign a version, selected](ide/adopt-strategy-b.png)
<figcaption>Strategy B: assign a version.</figcaption>
</figure>
<figure class="cambium-capture" markdown>
![Add EModel Evolution with Strategy A, keep the nsURI, selected](ide/adopt-strategy-a.png)
<figcaption>Strategy A: keep the nsURI.</figcaption>
</figure>
</div>

With Strategy B, the wizard says what to do next: regenerate the model, then generate the runtime adapter. The
project is then an EModel project and wears the badge, at its baseline version. Its lineage starts with its first
Freeze and Bump, which keeps the baseline as version 1.0.0; until then the Lineage view lists no versions.

<div class="cambium-pair" markdown>
<figure class="cambium-capture" markdown>
![Re-versioned: regenerate the model, then Generate Runtime Adapter](ide/adopt-next-steps.png)
<figcaption>The next steps after a re-version.</figcaption>
</figure>
</div>

![The adopted shapes project with its Cambium badge, and the Lineage view before the first freeze](ide/adopted-project.png){ .cambium-capture }

## Regenerating the captures

Run the **Doc captures** workflow (Actions ▸ Doc captures ▸ Run workflow) after a change to the tooling's UI. It
builds Cambium with its Eclipse tooling, drives the four workflows in Eclipse under a virtual display, and opens a
pull request with the new captures. To run it locally, you need a JDK 25, Xvfb and ffmpeg; see the module's
[README](https://github.com/sdybiec/Cambium/tree/main/releng/com.humanfactor.emf.emodel.ui.docshots).
