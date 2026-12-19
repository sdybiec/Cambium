package com.humanfactor.emf.emodel.downgrade;

import java.util.Collections;
import java.util.List;

import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;
import com.humanfactor.emf.upgrade.ModelEvolutionException;

/**
 * A {@link DowngradeMode#ROLLBACK rollback} would lose values the older version cannot hold, and loss was not
 * accepted. Nothing was written. {@link #getLosses()} names each value.
 */
public class DowngradeLossException extends ModelEvolutionException {

	private static final long serialVersionUID = 1L;

	private final transient List<ValueLoss> losses;

	public DowngradeLossException(String from, String to, List<ValueLoss> losses) {
		super("Rolling back from " + from + " to " + to + " would lose " + losses.size() + " value(s), among them "
				+ losses.subList(0, Math.min(5, losses.size()))
				+ ". Carry them in the inverse step, export instead, or accept the loss");
		this.losses = Collections.unmodifiableList(losses);
	}

	/** The values the rollback would have lost. */
	public List<ValueLoss> getLosses() {
		return losses;
	}
}
