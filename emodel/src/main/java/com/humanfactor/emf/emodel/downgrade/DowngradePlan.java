package com.humanfactor.emf.emodel.downgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.registry.IMigrator;

/**
 * The inverse steps that take a model from one version back to an older one, newest first, with what each is known
 * to lose. {@link ModelDowngrader#plan} makes it without reading any model.
 */
public final class DowngradePlan {

	/** One inverse step of a plan. */
	public static final class Step {

		private final EModel from;
		private final EModel to;
		private final IMigrator inverse;
		private final List<String> knownLoss;

		Step(EModel from, EModel to, IMigrator inverse, List<String> knownLoss) {
			this.from = from;
			this.to = to;
			this.inverse = inverse;
			this.knownLoss = Collections.unmodifiableList(new ArrayList<String>(knownLoss));
		}

		/** The version the step goes back from. */
		public EModel getFrom() {
			return from;
		}

		/** The version it goes back to. */
		public EModel getTo() {
			return to;
		}

		/** The inverse step. */
		public IMigrator getInverse() {
			return inverse;
		}

		/**
		 * What the step is known to lose whenever the value is set: features of the newer version the step maps to
		 * nothing in the older one, and the lines the step {@linkplain DeclaresLoss declares}.
		 */
		public List<String> getKnownLoss() {
			return knownLoss;
		}

		@Override
		public String toString() {
			return from.getVersionId() + " -> " + to.getVersionId() + " (" + inverse + ")";
		}
	}

	private final EModel from;
	private final EModel to;
	private final List<Step> steps;

	DowngradePlan(EModel from, EModel to, List<Step> steps) {
		this.from = from;
		this.to = to;
		this.steps = Collections.unmodifiableList(new ArrayList<Step>(steps));
	}

	/** The version a model starts at. */
	public EModel getFrom() {
		return from;
	}

	/** The version it ends at. */
	public EModel getTo() {
		return to;
	}

	/** The steps, newest first; empty when the model is already at {@link #getTo()}. */
	public List<Step> getSteps() {
		return steps;
	}

	/** Every step's known loss, each line prefixed with its step's versions. */
	public List<String> getKnownLoss() {
		List<String> lines = new ArrayList<String>();
		for (Step step : steps) {
			for (String line : step.getKnownLoss()) {
				lines.add(step.getFrom().getVersionId() + " -> " + step.getTo().getVersionId() + ": " + line);
			}
		}
		return lines;
	}

	/** The plan as text: one line per step, then what it can lose. */
	public String render() {
		StringBuilder text = new StringBuilder();
		text.append("Downgrade ").append(from.getVersionId()).append(" -> ").append(to.getVersionId()).append(": ")
				.append(steps.size()).append(" step(s)\n");
		for (Step step : steps) {
			text.append("  ").append(step).append('\n');
			for (String line : step.getKnownLoss()) {
				text.append("    can lose ").append(line).append('\n');
			}
		}
		return text.toString();
	}

	@Override
	public String toString() {
		return render().trim();
	}
}
