package com.humanfactor.emf.emodel.downgrade;

import com.humanfactor.emf.upgrade.BatchUpgradeConfigurer;

/**
 * What an application gives {@link DowngradeCli}: everything a {@link BatchUpgradeConfigurer} gives the batch
 * upgrade, so one class can serve both commands, and the application's inverse steps.
 */
public interface DowngradeConfigurer extends BatchUpgradeConfigurer {

	/** Adds the application's inverse steps to {@code steps}. */
	void registerInverseSteps(InverseSteps steps) throws Exception;
}
