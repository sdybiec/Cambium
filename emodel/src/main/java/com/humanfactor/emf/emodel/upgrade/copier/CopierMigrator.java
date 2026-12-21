package com.humanfactor.emf.emodel.upgrade.copier;

import org.eclipse.emf.common.util.Monitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMIResource;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.registry.IMigrator;
import com.humanfactor.emf.upgrade.ModelEvolutionException;

/**
 * The migrator base a hand-written step normally extends: it implements {@link AbstractMigrator}'s
 * four phases in terms of a {@link VersionCopier}, so a subclass supplies only
 * {@link #createCopier(EModel) createCopier} (and, via the copier, the name/feature mapping). {@code
 * prepare} checks the instance's nsURI matches this step's {@code sourceEModelPackageURI} and builds
 * the copier for the {@code nextEModel} target; {@code upgrade} runs {@link VersionCopier#copy copy} +
 * {@link VersionCopier#copyReferences copyReferences}, attaches the result to a fresh resource of the
 * target content type, and carries over XMI IDs; {@code finalize} calls the copier's {@code finalize}
 * hook for post-copy fix-ups.
 * <p>
 * A migrator joins the lineage simply by existing in the scanned migrator package —
 * {@code ClasspathMigratorScanner} discovers {@code CopierMigrator} subclasses and the evolution
 * builder registers each in the {@link IMigrator.Registry}. The generated {@code new-migrator}
 * tooling scaffolds a {@code CopierMigrator} + its {@code NameMatchingVersionCopier} for each step.
 */
public abstract class CopierMigrator extends AbstractMigrator<VersionCopier> implements IMigrator {

	// private static Logger logger = Logger.getLogger(CopierMigrator.class);

	public CopierMigrator() {
		super();
	}

	public CopierMigrator(String sourceEModelPackageURI, String targetEModelPackageURI) {
		super(sourceEModelPackageURI, targetEModelPackageURI);
	}

	@Override
	public VersionCopier prepare(EObject sourceEObject, Monitor monitor) throws ModelEvolutionException {
		if (canMigrate(sourceEObject)) {
			int totalWork = 2;
			monitor.beginTask("Upgrading model...", totalWork);
		} else {
			throw new ModelEvolutionException(
					"Attempt to migrate model with nsURI '" + sourceEObject.eClass().getEPackage().getNsURI()
							+ "', but migrator can only migrate package URI '" + getSourceEModelPackageURI() + "'");
		}
		VersionCopier versionCopier = createCopier(getNextEModel());
		return versionCopier;
	}


	@Override
	public EObject upgrade(EObject sourceEObject, VersionCopier versionCopier, Monitor monitor) throws ModelEvolutionException {
		EObject migratedEObject;
		migratedEObject = versionCopier.copy(sourceEObject);
		versionCopier.copyReferences();
		XMLResource resource = createMigratedResource(migratedEObject);
		resource.getContents().add(migratedEObject);
		versionCopier.copyXMIIDs();
		logXMIID(sourceEObject, migratedEObject);
		monitor.worked(1);
		return migratedEObject;
	}

	protected boolean canMigrate(EObject sourceEObject) {
		boolean canMigrate;
		if (getSourceEModelPackageURI().equals(sourceEObject.eClass().getEPackage().getNsURI())) {
			canMigrate = true;
		} else {
			canMigrate = false;
		}
		return canMigrate;
	}

	protected XMLResource createMigratedResource(EObject migratedEObject) {
		ResourceSet resourceSet = new ResourceSetImpl();
		URI uri = getMigratedResourceURI();
		XMLResource resource = (XMLResource) resourceSet.createResource(uri,
				getMigratedResourceContentType(migratedEObject));
		if (resource == null) {
			// Outside Eclipse no resource factory may be registered for the version's content type (a plain JVM
			// registers only what the application does); the migrated model is XMI either way.
			resource = (XMLResource) new XMIResourceFactoryImpl().createResource(uri);
			resourceSet.getResources().add(resource);
		}
		return resource;
	}

	protected URI getMigratedResourceURI() {
		return URI.createURI("migratedEObject.xmi");
	}

	protected String getMigratedResourceContentType(EObject migratedEObject) {
		return migratedEObject.eClass().getEPackage().getNsURI();
	}

	private void logXMIID(EObject sourceEObject, EObject migratedEObject) {
		if (sourceEObject != null && sourceEObject.eResource() != null) {
			if (sourceEObject.eResource() instanceof XMIResource
					&& migratedEObject.eResource() instanceof XMIResource) {
				// XMIResource sourceResource = (XMIResource) sourceEObject.eResource();
				// XMIResource migratedResource = (XMIResource) migratedEObject.eResource();
				// logger.debug("Upgraded source EObject with root XMI ID = "
				// + sourceResource.getID(sourceEObject) + " to migrated EObject with XMIID = "
				// + migratedResource.getID(migratedEObject));
			}

		}
	}

	@Override
	public void finalize(EObject sourceEObject, EObject targetEObject, VersionCopier versionCopier, Monitor monitor) {
		monitor.subTask("Finalizing model...");
		versionCopier.finalize(sourceEObject, targetEObject);
		monitor.worked(1);
	}

	/**
	 * As {@link #migrate(EObject, Monitor)}, but keeping the references the resource {@code sourceEObject} is in
	 * makes to other resources ({@link VersionCopier#keepReferencesToOtherResources()}): the copier loads no other
	 * resource, and carries each such reference across as a proxy of the next version's class with the same URI, so
	 * that it is written back as it was.
	 *
	 * @since 1.1.0
	 */
	public EObject migrateKeepingReferences(EObject sourceEObject, Monitor monitor) throws ModelEvolutionException {
		return migrate(sourceEObject, monitor, true);
	}

	/**
	 * Migrates {@code sourceEObject} and everything it contains. A step that {@linkplain MovePlanner moves objects}
	 * plans its moves on the source, then they are applied to the copy.
	 */
	@Override
	public EObject migrate(EObject sourceEObject, Monitor monitor) throws ModelEvolutionException {
		return migrate(sourceEObject, monitor, false);
	}

	private EObject migrate(EObject sourceEObject, Monitor monitor, boolean keepReferencesToOtherDocuments)
			throws ModelEvolutionException {
		return migrate(sourceEObject, monitor, keepReferencesToOtherDocuments, ValueCarryPolicy.OFF);
	}

	/**
	 * Migrates {@code sourceEObject} and everything it contains, keeping references to other documents if
	 * {@code keepReferencesToOtherDocuments}, and checking that the copy carried every value across as
	 * {@code valueCarry} says ({@link VersionCopier#checkValuesCarried}).
	 *
	 * @since 2.0.0
	 */
	public EObject migrate(EObject sourceEObject, Monitor monitor, boolean keepReferencesToOtherDocuments,
			ValueCarryPolicy valueCarry) throws ModelEvolutionException {
		MovePlan moves = planMoves(sourceEObject);
		EObject migratedEObject;
		VersionCopier context = null;
		try {
			context = prepare(sourceEObject, monitor);
			if (keepReferencesToOtherDocuments) {
				context.keepReferencesToOtherResources();
			}
			migratedEObject = upgrade(sourceEObject, context, monitor);
			finalize(sourceEObject, migratedEObject, context, monitor);
			context.checkValuesCarried(valueCarry, "The step " + getClass().getName());
			if (moves != null) {
				moves.apply(context::get);
			}
		} finally {
			monitor.done();
			cleanup(context);
		}
		return migratedEObject;
	}

	/**
	 * The moves this step plans for {@code root}, if it is a {@link MovePlanner} and plans any; {@code null}
	 * otherwise.
	 *
	 * @since 1.3.0
	 */
	public MovePlan planMoves(EObject root) throws ModelEvolutionException {
		if (!(this instanceof MovePlanner)) {
			return null;
		}
		MovePlan plan = new MovePlan();
		((MovePlanner) this).planMoves(root, plan);
		return plan.isEmpty() ? null : plan;
	}

	@Override
	protected void cleanup(VersionCopier versionCopier) {

	}

	public abstract VersionCopier createCopier(EModel targetEModel);

}
