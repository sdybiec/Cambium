package com.humanfactor.emf.emodel.downgrade;

import java.util.Collections;
import java.util.List;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;

/** A downgraded model, with the values the downgrade could not carry back. */
public final class DowngradeResult {

	private final DowngradePlan plan;
	private final EObject root;
	private final byte[] bytes;
	private final List<ValueLoss> losses;

	DowngradeResult(DowngradePlan plan, EObject root, byte[] bytes, List<ValueLoss> losses) {
		this.plan = plan;
		this.root = root;
		this.bytes = bytes;
		this.losses = Collections.unmodifiableList(losses);
	}

	/** The plan that was run. */
	public DowngradePlan getPlan() {
		return plan;
	}

	/** The model's root at the older version. */
	public EObject getRoot() {
		return root;
	}

	/** The document at the older version, when a document was downgraded; null for a loaded model. */
	public byte[] getBytes() {
		return bytes == null ? null : bytes.clone();
	}

	/** The values no inverse step carried back, in step order; empty when nothing was lost. */
	public List<ValueLoss> getLosses() {
		return losses;
	}

	/** Whether any value was lost. */
	public boolean hasLoss() {
		return !losses.isEmpty();
	}
}
