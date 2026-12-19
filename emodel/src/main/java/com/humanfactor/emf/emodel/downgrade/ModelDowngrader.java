package com.humanfactor.emf.emodel.downgrade;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.BasicMonitor;
import org.eclipse.emf.common.util.Monitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.EModelEvolution;
import com.humanfactor.emf.emodel.epackage.util.EModelEvolutionResourceSet;
import com.humanfactor.emf.emodel.registry.IMigrator;
import com.humanfactor.emf.emodel.upgrade.EModelEvolutionModelUpgrader;
import com.humanfactor.emf.emodel.upgrade.EModelEvolutionModelUpgrader.UnresolvedReferences;
import com.humanfactor.emf.emodel.upgrade.copier.CopierMigrator;
import com.humanfactor.emf.emodel.upgrade.copier.MovePlan;
import com.humanfactor.emf.emodel.upgrade.copier.NameMatchingVersionCopier;
import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;
import com.humanfactor.emf.emodel.upgrade.copier.VersionCopier;
import com.humanfactor.emf.upgrade.MigrationCancelledException;
import com.humanfactor.emf.upgrade.ModelEvolutionException;
import com.humanfactor.emf.upgrade.SecureXml;
import com.humanfactor.emf.upgrade.VersionException;
import com.humanfactor.emf.upgrade.VersionIdentifier;
import com.humanfactor.emf.util.EMFUtil;

/**
 * Takes a model back to an older version of its evolution by running {@linkplain InverseSteps inverse steps}, newest
 * first, and measures what that loses: every value of every object that an inverse step did not carry back, found
 * by the same check that catches a forward step dropping a value ({@link VersionCopier#checkValuesCarried()}).
 * <p>
 * It works alongside the application's {@link EModelEvolutionModelUpgrader}, whose evolution, load and save options,
 * validation and policy for references to other documents it uses, so a downgraded document is read and written as
 * an upgraded one is.
 * <p>
 * What happens to a loss depends on the {@link DowngradeMode}: a {@link DowngradeMode#ROLLBACK rollback} that would
 * lose a value throws {@link DowngradeLossException} unless {@linkplain #setAcceptLoss loss is accepted}; an
 * {@link DowngradeMode#EXPORT export} returns the model and its losses. Nothing is ever written here: the caller
 * writes the result.
 */
public class ModelDowngrader {

	private final EModelEvolutionModelUpgrader upgrader;
	private final InverseSteps inverseSteps;
	private boolean acceptLoss;

	/**
	 * @param upgrader     the application's upgrader for the evolution
	 * @param inverseSteps the inverse steps it may run
	 */
	public ModelDowngrader(EModelEvolutionModelUpgrader upgrader, InverseSteps inverseSteps) {
		if (upgrader == null || inverseSteps == null) {
			throw new IllegalArgumentException("A downgrader needs an upgrader and inverse steps");
		}
		this.upgrader = upgrader;
		this.inverseSteps = inverseSteps;
	}

	/** The evolution it downgrades within. */
	public EModelEvolution getEvolution() {
		return upgrader.getEvolution();
	}

	/** The inverse steps it runs. */
	public InverseSteps getInverseSteps() {
		return inverseSteps;
	}

	/** Whether a {@link DowngradeMode#ROLLBACK rollback} goes ahead when it loses values. Off by default. */
	public boolean isAcceptLoss() {
		return acceptLoss;
	}

	/** Lets a {@link DowngradeMode#ROLLBACK rollback} go ahead when it loses values, which it then reports. */
	public void setAcceptLoss(boolean acceptLoss) {
		this.acceptLoss = acceptLoss;
	}

	/**
	 * The version whose content type, or else whose root package's namespace URI, is {@code contentType}; or null.
	 */
	public EModel findEModel(String contentType) throws ModelEvolutionException {
		return findEModel(getEvolution(), contentType);
	}

	static EModel findEModel(EModelEvolution evolution, String contentType) throws ModelEvolutionException {
		if (contentType == null) {
			return null;
		}
		EModel eModel = evolution.findEModel(contentType);
		if (eModel != null) {
			return eModel;
		}
		for (EModel model : evolution.getModels()) {
			if (model.getRootEPackage() != null && contentType.equals(model.getRootEPackage().getNsURI())) {
				return model;
			}
		}
		return null;
	}

	/**
	 * The inverse steps that take a model at {@code from} back to {@code to}, found by following inverse steps from
	 * {@code from}. It reads no model.
	 *
	 * @throws ModelEvolutionException if {@code to} is newer than {@code from}; if a version on the way has no
	 *                                 inverse step, naming it; or if a step goes to a version that is not in the
	 *                                 evolution, is not older, or is older than {@code to}
	 */
	public DowngradePlan plan(EModel from, EModel to) throws ModelEvolutionException {
		return plan(from, to.getVersionId());
	}

	/**
	 * As {@link #plan(EModel, EModel)}, to the version numbered {@code to} that the inverse steps from {@code from}
	 * reach. Following the steps keeps the downgrade within {@code from}'s lineage when an evolution holds several.
	 */
	public DowngradePlan plan(EModel from, VersionIdentifier to) throws ModelEvolutionException {
		if (to.isGreaterThan(from.getVersionId())) {
			throw new ModelEvolutionException("Version " + to + " is newer than " + from.getVersionId()
					+ ": that is an upgrade, not a downgrade");
		}
		List<DowngradePlan.Step> steps = new ArrayList<DowngradePlan.Step>();
		EModel current = from;
		while (current.getVersionId().isGreaterThan(to)) {
			String newerNsURI = nsURIOf(current);
			IMigrator inverse = inverseSteps.get(newerNsURI);
			if (inverse == null) {
				throw new ModelEvolutionException("Version " + current.getVersionId() + " (" + newerNsURI
						+ ") has no inverse step, so a model cannot be taken back past it to " + to);
			}
			EModel older = findEModel(inverse.getTargetEModelPackageURI());
			if (older == null) {
				throw new ModelEvolutionException("The inverse step " + inverse + " goes back to "
						+ inverse.getTargetEModelPackageURI() + ", which is no version of the evolution");
			}
			if (!current.getVersionId().isGreaterThan(older.getVersionId())) {
				throw new ModelEvolutionException("The inverse step " + inverse + " goes from "
						+ current.getVersionId() + " to " + older.getVersionId() + ", which is not older");
			}
			if (to.isGreaterThan(older.getVersionId())) {
				throw new ModelEvolutionException("The inverse step " + inverse + " goes from "
						+ current.getVersionId() + " straight to " + older.getVersionId() + ", past " + to);
			}
			steps.add(new DowngradePlan.Step(current, older, inverse, knownLoss(inverse, current, older)));
			current = older;
		}
		if (!current.getVersionId().equals(to)) {
			throw new ModelEvolutionException("No version " + to + " is reached going back from "
					+ from.getVersionId());
		}
		return new DowngradePlan(from, current, steps);
	}

	/**
	 * Downgrades the loaded model whose root is {@code root} from {@code from} back to {@code to}. The root is left
	 * as it was; the result holds a copy at {@code to}.
	 *
	 * @throws DowngradeLossException in {@link DowngradeMode#ROLLBACK} when values were lost and loss is not
	 *                                accepted
	 * @throws ModelEvolutionException when there is no plan (see {@link #plan}), a step fails (naming it), or the
	 *                                 result fails validation
	 */
	public DowngradeResult downgrade(EObject root, EModel from, EModel to, DowngradeMode mode, Monitor monitor)
			throws ModelEvolutionException {
		DowngradePlan plan = plan(from, to);
		if (root.eResource() == null) {
			// A step carries XMI IDs across through the source's resource; give a detached root one.
			new XMIResourceImpl(URI.createURI("downgrade-input")).getContents().add(root);
		}
		List<ValueLoss> losses = new ArrayList<ValueLoss>();
		EObject result = run(plan, root, mode, monitor != null ? monitor : new BasicMonitor(), losses);
		return new DowngradeResult(plan, result, null, losses);
	}

	/**
	 * Downgrades the document in {@code input}, at {@code uri} ({@code null} if it has none), from {@code from} back
	 * to {@code to}, and returns it serialized at {@code to}. The document is read and written with the upgrader's
	 * load and save options, and its XMI IDs and its references to other documents are kept as an upgrade keeps
	 * them.
	 *
	 * @throws DowngradeLossException in {@link DowngradeMode#ROLLBACK} when values were lost and loss is not
	 *                                accepted
	 */
	public DowngradeResult downgrade(InputStream input, URI uri, EModel from, EModel to, DowngradeMode mode,
			Monitor monitor) throws IOException, ModelEvolutionException {
		DowngradePlan plan = plan(from, to);
		boolean keepReferences = upgrader.getUnresolvedReferences() == UnresolvedReferences.KEEP;
		URI documentURI = uri != null && keepReferences ? uri : URI.createURI("modelInstance.xml");

		String sourceContentType = from.getResourceDescriptor().getContentType();
		ResourceSet sourceSet = new EModelEvolutionResourceSet(getEvolution(), new String[] { sourceContentType });
		Resource source = sourceSet.createResource(documentURI, sourceContentType);
		source.load(input, SecureXml.emfLoadOptions(upgrader.getLoadOptions(from)));
		if (upgrader.getUnresolvedReferences() == UnresolvedReferences.REMOVE) {
			EMFUtil.removeDanglingReferences(source);
		}
		if (source.getContents().isEmpty()) {
			throw new ModelEvolutionException("The document " + documentURI + " holds no model");
		}
		List<ValueLoss> losses = new ArrayList<ValueLoss>();
		EObject result = run(plan, source.getContents().get(0), mode, monitor != null ? monitor : new BasicMonitor(),
				losses);

		EModel target = plan.getTo();
		String targetContentType = target.getResourceDescriptor().getContentType();
		ResourceSet targetSet = new EModelEvolutionResourceSet(getEvolution(), new String[] { targetContentType });
		EPackage targetPackage = target.getRootEPackage().getEPackage();
		targetSet.getPackageRegistry().put(targetPackage.getNsURI(), targetPackage);
		Resource written = targetSet.createResource(documentURI, targetContentType);
		Map<EObject, String> ids = idsOf(result);
		written.getContents().add(result);
		restoreIds(written, ids);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		written.save(bytes, upgrader.getSaveOptions(target));
		return new DowngradeResult(plan, result, bytes.toByteArray(), losses);
	}

	private EObject run(DowngradePlan plan, EObject root, DowngradeMode mode, Monitor monitor, List<ValueLoss> losses)
			throws ModelEvolutionException {
		boolean keepReferences = upgrader.getUnresolvedReferences() == UnresolvedReferences.KEEP;
		monitor.beginTask("Downgrading model...", Math.max(1, plan.getSteps().size()));
		EObject current = root;
		List<String> unmeasured = new ArrayList<String>();
		try {
			for (DowngradePlan.Step step : plan.getSteps()) {
				if (monitor.isCanceled()) {
					throw new MigrationCancelledException("The downgrade was cancelled before the step "
							+ step.getFrom().getVersionId() + " -> " + step.getTo().getVersionId());
				}
				String from = step.getFrom().getVersionId().toString();
				String to = step.getTo().getVersionId().toString();
				IMigrator inverse = step.getInverse();
				inverse.setNextEModel(step.getTo());
				try {
					if (inverse instanceof CopierMigrator copierStep) {
						current = runCopierStep(copierStep, current, keepReferences, losses);
					} else {
						current = inverse.migrate(current, new BasicMonitor());
						unmeasured.add(from + " -> " + to + " (" + inverse.getClass().getName() + ")");
					}
				} catch (ModelEvolutionException e) {
					throw e.inStep(from, to, inverse.getClass().getName());
				} catch (RuntimeException | LinkageError e) {
					throw new ModelEvolutionException("The inverse step failed: " + e, e).inStep(from, to,
							inverse.getClass().getName());
				}
				monitor.worked(1);
			}
		} finally {
			monitor.done();
		}
		if (mode == DowngradeMode.ROLLBACK && !acceptLoss) {
			if (!unmeasured.isEmpty()) {
				throw new ModelEvolutionException("A rollback must measure what it loses, and the step(s) " + unmeasured
						+ " are not copier steps, so their loss cannot be measured: accept loss to run them");
			}
			if (!losses.isEmpty()) {
				throw new DowngradeLossException(plan.getFrom().getVersionId().toString(),
						plan.getTo().getVersionId().toString(), losses);
			}
		}
		upgrader.getMigrationValidator().validate(current, keepReferences);
		return current;
	}

	/** One copier step, as {@link CopierMigrator#migrate} runs it, keeping what its value check finds. */
	private static EObject runCopierStep(CopierMigrator step, EObject source, boolean keepReferences,
			List<ValueLoss> losses) throws ModelEvolutionException {
		Monitor monitor = new BasicMonitor();
		MovePlan moves = step.planMoves(source);
		try {
			VersionCopier copier = step.prepare(source, monitor);
			if (keepReferences) {
				copier.keepReferencesToOtherResources();
			}
			EObject copy = step.upgrade(source, copier, monitor);
			step.finalize(source, copy, copier, monitor);
			losses.addAll(copier.checkValuesCarried());
			if (moves != null) {
				moves.apply(copier::get);
			}
			return copy;
		} finally {
			monitor.done();
		}
	}

	/**
	 * What {@code inverse} loses whenever the value is set: for a copier that copies by name, each class and feature
	 * of the newer version it maps to nothing in the older one and does not {@linkplain VersionCopier#declareHandled
	 * handle}; and what the step {@linkplain DeclaresLoss declares}.
	 */
	private static List<String> knownLoss(IMigrator inverse, EModel newer, EModel older) {
		List<String> lines = new ArrayList<String>();
		if (inverse instanceof CopierMigrator copierStep && newer.getRootEPackage() != null
				&& older.getRootEPackage() != null) {
			try {
				VersionCopier copier = copierStep.createCopier(older);
				if (copier instanceof NameMatchingVersionCopier nameMatching) {
					lines.addAll(unmapped(nameMatching, newer.getRootEPackage().getEPackage(), older));
				}
			} catch (RuntimeException e) {
				// A copier that cannot be made without a model to copy: its loss is measured when it runs.
			}
		}
		if (inverse instanceof DeclaresLoss declares) {
			lines.addAll(declares.declaredLoss());
		}
		return lines;
	}

	private static List<String> unmapped(NameMatchingVersionCopier copier, EPackage newerPackage, EModel older) {
		List<String> lines = new ArrayList<String>();
		EPackage olderPackage = older.getRootEPackage().getEPackage();
		for (EClassifier classifier : newerPackage.getEClassifiers()) {
			if (!(classifier instanceof EClass eClass) || eClass.isAbstract() && eClass.isInterface()) {
				continue;
			}
			if (copier.resolveTargetEClass(olderPackage, eClass) == null) {
				lines.add(eClass.getName() + ": " + older.getVersionId() + " has no class for it");
				continue;
			}
			for (EStructuralFeature feature : eClass.getEStructuralFeatures()) {
				if (feature.isDerived() || feature.isTransient() || feature.isVolatile()
						|| feature instanceof EReference reference && reference.isContainer()) {
					continue;
				}
				if (copier.resolveTargetFeature(olderPackage, feature) == null
						&& !copier.isDeclaredHandled(eClass, feature)) {
					lines.add(eClass.getName() + "." + feature.getName() + ": " + older.getVersionId()
							+ " has no feature for it");
				}
			}
		}
		return lines;
	}

	private static String nsURIOf(EModel eModel) throws ModelEvolutionException {
		if (eModel.getRootEPackage() == null) {
			throw new ModelEvolutionException("Version " + eModel.getVersionId() + " has no root package");
		}
		return eModel.getRootEPackage().getNsURI();
	}

	/** The XML IDs of {@code root} and everything it contains in its own resource. */
	private static Map<EObject, String> idsOf(EObject root) {
		if (!(root.eResource() instanceof XMLResource from)) {
			return Collections.emptyMap();
		}
		Map<EObject, String> ids = new LinkedHashMap<EObject, String>();
		for (Iterator<EObject> it = EcoreUtil.getAllProperContents(Collections.singleton(root), false); it.hasNext();) {
			EObject object = it.next();
			String id = from.getID(object);
			if (id != null) {
				ids.put(object, id);
			}
		}
		return ids;
	}

	private static void restoreIds(Resource resource, Map<EObject, String> ids) {
		if (!(resource instanceof XMLResource to)) {
			return;
		}
		for (Map.Entry<EObject, String> entry : ids.entrySet()) {
			if (entry.getKey().eResource() == resource) {
				to.setID(entry.getKey(), entry.getValue());
			}
		}
	}

	/** {@code version} as a {@link VersionIdentifier}, for a version given as text. */
	public static VersionIdentifier version(String version) throws ModelEvolutionException {
		try {
			return new VersionIdentifier(version);
		} catch (VersionException e) {
			throw new ModelEvolutionException("'" + version + "' is not a version: " + e.getMessage(), e);
		}
	}
}
