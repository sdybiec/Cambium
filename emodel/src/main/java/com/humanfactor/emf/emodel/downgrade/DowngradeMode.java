package com.humanfactor.emf.emodel.downgrade;

/**
 * What a downgrade is for, which decides what it does when an inverse step cannot carry a value back.
 */
public enum DowngradeMode {

	/**
	 * Rolling a deployment back: the model replaces the newer one, so a value the older version cannot hold would
	 * be lost for good. Any such loss stops the downgrade with a {@link DowngradeLossException}, unless the
	 * downgrader {@linkplain ModelDowngrader#setAcceptLoss accepts loss}.
	 */
	ROLLBACK,

	/**
	 * Exporting a copy to an application that reads only an older version: the newer model stays as it is, so
	 * values the older version cannot hold are dropped from the copy and reported.
	 */
	EXPORT
}
