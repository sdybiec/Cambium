package com.humanfactor.emf.emodel.downgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.humanfactor.emf.emodel.registry.IMigrator;
import com.humanfactor.emf.emodel.upgrade.copier.CopierMigrator;
import com.humanfactor.emf.emodel.upgrade.copier.MovePlanner;

/**
 * The inverse steps a downgrade may run, each from a version's package back to an older version's, keyed by the
 * newer package's namespace URI. They are kept apart from the forward steps, which are keyed by the same URI: a
 * version has one step forward and, here, at most one step back.
 */
public final class InverseSteps {

	private final Map<String, IMigrator> byNewerNsURI = new LinkedHashMap<String, IMigrator>();

	/**
	 * Adds a hand-written inverse step: an {@link IMigrator} whose source is the newer version's package and whose
	 * target is the older version's.
	 *
	 * @throws IllegalArgumentException if it names no source or target, or if a step from its source is already
	 *                                  here
	 */
	public InverseSteps add(IMigrator inverse) {
		String newer = inverse.getSourceEModelPackageURI();
		if (newer == null || inverse.getTargetEModelPackageURI() == null) {
			throw new IllegalArgumentException(
					inverse.getClass().getName() + " must name the package it goes back from and the one it goes back to");
		}
		IMigrator existing = byNewerNsURI.get(newer);
		if (existing != null) {
			throw new IllegalArgumentException("Two inverse steps go back from " + newer + ": "
					+ existing.getClass().getName() + " and " + inverse.getClass().getName());
		}
		byNewerNsURI.put(newer, inverse);
		return this;
	}

	/**
	 * Adds the generated inverse of {@code forward}, a step that only renames, adds or removes classes and features:
	 * it copies by name the other way, with every rename {@code forward}'s copier declared turned round. Use it only
	 * for such steps; a value {@code forward} made in {@code finalize} or a hook is not made back, and the downgrade
	 * reports it as lost.
	 *
	 * @throws IllegalArgumentException if {@code forward} moves objects ({@link MovePlanner}): moves are not
	 *                                  reversed by name
	 */
	public InverseSteps addReversed(CopierMigrator forward) {
		if (forward instanceof MovePlanner) {
			throw new IllegalArgumentException(forward.getClass().getName()
					+ " moves objects, which a generated inverse cannot undo: write its inverse step by hand");
		}
		return add(new ReversedCopierMigrator(forward));
	}

	/** The inverse step that goes back from the version whose root package is {@code newerNsURI}, or null. */
	public IMigrator get(String newerNsURI) {
		return byNewerNsURI.get(newerNsURI);
	}

	/** Every inverse step here, in the order they were added. */
	public List<IMigrator> all() {
		return Collections.unmodifiableList(new ArrayList<IMigrator>(byNewerNsURI.values()));
	}

	/** Whether there are none. */
	public boolean isEmpty() {
		return byNewerNsURI.isEmpty();
	}
}
