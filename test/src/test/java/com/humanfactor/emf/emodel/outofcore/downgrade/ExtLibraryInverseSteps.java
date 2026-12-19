package com.humanfactor.emf.emodel.outofcore.downgrade;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.downgrade.InverseSteps;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryEvolution;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryVersionCopier;
import com.humanfactor.emf.emodel.outofcore.migrator.ExtLibraryMigratorV1_1_0;
import com.humanfactor.emf.emodel.upgrade.copier.CopierMigrator;
import com.humanfactor.emf.emodel.upgrade.copier.VersionCopier;

/**
 * Inverse steps for the ExtLibrary chain. Each forward step adds a value derived from others (a loan's book title, a
 * loan's duration, a book's author name) and one renames a feature, so each inverse drops a derived value on
 * purpose, which it declares handled: the forward step makes it again. {@link #lossless()} has all three;
 * {@link #withGenerated2_0_0()} takes 2.0.0 back with the generated inverse of the forward step instead, which turns
 * the {@code pages} rename round but, knowing nothing of the duration, reports it as lost.
 */
public final class ExtLibraryInverseSteps {

	private ExtLibraryInverseSteps() {
	}

	/** 2.1.0 back to 2.0.0: {@code Book.authorName} goes, as 2.0.0 has no feature for it. */
	public static class InverseV2_1_0 extends CopierMigrator {
		public InverseV2_1_0() {
			super(ExtLibraryEvolution.V2_1_0, ExtLibraryEvolution.V2_0_0);
		}

		@Override
		public VersionCopier createCopier(EModel targetEModel) {
			return new ExtLibraryVersionCopier(targetEModel) {
				private static final long serialVersionUID = 1L;
				{
					declareHandled("Book", "authorName"); // the forward step reads it from the author again
				}
			};
		}
	}

	/** 2.0.0 back to 1.1.0: {@code Book.pageCount} is {@code pages} again, and {@code Loan.durationDays} goes. */
	public static class InverseV2_0_0 extends CopierMigrator {
		public InverseV2_0_0() {
			super(ExtLibraryEvolution.V2_0_0, ExtLibraryEvolution.V1_1_0);
		}

		@Override
		public VersionCopier createCopier(EModel targetEModel) {
			return new ExtLibraryVersionCopier(targetEModel) {
				private static final long serialVersionUID = 1L;
				{
					declareFeatureRename("Book", "pageCount", "pages");
					declareHandled("Loan", "durationDays"); // computed from the loan's dates going forward
				}
			};
		}
	}

	/** 1.1.0 back to 1.0.0: {@code Loan.bookTitle} goes. */
	public static class InverseV1_1_0 extends CopierMigrator {
		public InverseV1_1_0() {
			super(ExtLibraryEvolution.V1_1_0, ExtLibraryEvolution.V1_0_0);
		}

		@Override
		public VersionCopier createCopier(EModel targetEModel) {
			return new ExtLibraryVersionCopier(targetEModel) {
				private static final long serialVersionUID = 1L;
				{
					declareHandled("Loan", "bookTitle"); // read from the book again going forward
				}
			};
		}
	}

	/** Every step back from 2.1.0 to 1.0.0, losing nothing the forward steps do not make again. */
	public static InverseSteps lossless() {
		return new InverseSteps().add(new InverseV2_1_0()).add(new InverseV2_0_0()).add(new InverseV1_1_0());
	}

	/** As {@link #lossless()}, but 2.0.0 goes back through the generated inverse of the forward step. */
	public static InverseSteps withGenerated2_0_0() {
		return new InverseSteps().add(new InverseV2_1_0()).addReversed(new ExtLibraryMigratorV1_1_0())
				.add(new InverseV1_1_0());
	}
}
