package com.humanfactor.emf.emodel.outofcore.downgrade;

import com.humanfactor.emf.emodel.downgrade.DowngradeConfigurer;
import com.humanfactor.emf.emodel.downgrade.InverseSteps;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryUpgradeConfigurer;

/** The ExtLibrary evolution and its lossless inverse steps, as an application would hand them to the command line. */
public class ExtLibraryDowngradeConfigurer extends ExtLibraryUpgradeConfigurer implements DowngradeConfigurer {

	@Override
	public void registerInverseSteps(InverseSteps steps) {
		for (var step : ExtLibraryInverseSteps.lossless().all()) {
			steps.add(step);
		}
	}

	/** As its outer class, but 2.0.0 goes back through the generated inverse, which loses each loan's duration. */
	public static class Lossy extends ExtLibraryUpgradeConfigurer implements DowngradeConfigurer {
		@Override
		public void registerInverseSteps(InverseSteps steps) {
			for (var step : ExtLibraryInverseSteps.withGenerated2_0_0().all()) {
				steps.add(step);
			}
		}
	}
}
