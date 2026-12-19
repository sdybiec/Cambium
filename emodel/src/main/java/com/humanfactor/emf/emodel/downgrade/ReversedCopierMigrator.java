package com.humanfactor.emf.emodel.downgrade;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.EModelEvolution;
import com.humanfactor.emf.emodel.upgrade.copier.CopierMigrator;
import com.humanfactor.emf.emodel.upgrade.copier.NameMatchingVersionCopier;
import com.humanfactor.emf.emodel.upgrade.copier.VersionCopier;
import com.humanfactor.emf.upgrade.ModelEvolutionException;

/** The generated inverse of a forward step that only renames: see {@link InverseSteps#addReversed}. */
final class ReversedCopierMigrator extends CopierMigrator {

	private final CopierMigrator forward;

	ReversedCopierMigrator(CopierMigrator forward) {
		super(forward.getTargetEModelPackageURI(), forward.getSourceEModelPackageURI());
		this.forward = forward;
	}

	/** The forward step this reverses. */
	CopierMigrator getForward() {
		return forward;
	}

	@Override
	public VersionCopier createCopier(EModel olderEModel) {
		EModel newerEModel = null;
		if (olderEModel.eContainer() instanceof EModelEvolution evolution) {
			try {
				newerEModel = ModelDowngrader.findEModel(evolution, getSourceEModelPackageURI());
			} catch (ModelEvolutionException e) {
				throw new IllegalStateException(e.getMessage(), e);
			}
		}
		if (newerEModel == null) {
			throw new IllegalStateException("The evolution has no version with the package " + getSourceEModelPackageURI());
		}
		VersionCopier forwardCopier = forward.createCopier(newerEModel);
		if (!(forwardCopier instanceof NameMatchingVersionCopier nameMatching)) {
			throw new IllegalStateException(forward.getClass().getName() + "'s copier, "
					+ forwardCopier.getClass().getName() + ", does not copy by name, so it has no generated inverse:"
					+ " write the inverse step by hand");
		}
		return NameMatchingVersionCopier.reversed(nameMatching, olderEModel);
	}

	@Override
	public String toString() {
		return "the reverse of " + forward.getClass().getName();
	}
}
