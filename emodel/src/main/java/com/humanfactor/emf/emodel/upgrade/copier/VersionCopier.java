package com.humanfactor.emf.emodel.upgrade.copier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EDataType;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EFactory;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.util.FeatureMap;
import org.eclipse.emf.ecore.util.FeatureMapUtil;
import org.eclipse.emf.ecore.xmi.XMIResource;
import org.eclipse.emf.ecore.xml.type.XMLTypePackage;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.EModelEvolution;
import com.humanfactor.emf.emodel.EModelPlugin;
import com.humanfactor.emf.emodel.EPackageDescriptorType;
import com.humanfactor.emf.emodel.EPackageEvolution;
import com.humanfactor.emf.emodel.VersionedEPackageDescriptor;
import com.humanfactor.emf.emodel.epackage.util.ReflectiveException;
import com.humanfactor.emf.emodel.packageevolution.factory.EPackageEvolutionFactoryException;
import com.humanfactor.emf.emodel.packageevolution.factory.Problem;
import com.humanfactor.emf.emodel.packageevolution.factory.metadataextractor.MetadataExtractor;
import com.humanfactor.emf.emodel.util.EMFModelUtil;

/**
 * The structural engine of one migration step: an {@link EcoreUtil.Copier} that copies a source
 * instance into the <b>target version's</b> EPackages. Where the stock EMF copier maps each source
 * {@code EClass}/{@code EStructuralFeature} to itself, this resolves the <em>corresponding</em> type
 * and feature in the target model — {@link #getMatchingTargetEClass} and
 * {@link #getMatchingTargetEStructuralFeature} are the abstract hooks a subclass implements to define
 * that correspondence (e.g. {@code NameMatchingVersionCopier} matches by name, with rename
 * overrides). It locates the target EPackage for a source class through the {@code targetEModel}'s
 * package descriptors, skips container back-references, preserves XMI IDs
 * ({@link #copyXMIIDs}), and collects {@link #getErrors errors}/{@link #getWarnings warnings} as
 * {@code Problem}s. A subclass also implements {@link #finalize} for post-copy fix-ups that a
 * structural copy can't express. Instances are single-use and step-specific — one per
 * {@link CopierMigrator} invocation, constructed with the target {@link EModel}.
 * <p>
 * A copier can also copy <b>one partition</b> of a partitioned model without loading the others
 * ({@link #enterPartitionScope}), which is how the out-of-core path in the {@code emodel-partitioning} module
 * runs a step whose migrator declares its {@link MigrationLocality}. Subclasses need no change for it: the
 * partition-scoped handling of containment, cross-references and proxies is here.
 */
public abstract class VersionCopier extends EcoreUtil.Copier {

	private static final long serialVersionUID = 1L;

	private static Logger logger = LoggerFactory.getLogger(VersionCopier.class);

	protected EModel targetEModel;
	protected List<EStructuralFeature> loggedFeatureProblems = new ArrayList<EStructuralFeature>();

	protected List<Problem> errors;
	protected List<Problem> warnings;

	/** Whether this copier copies one partition of a partitioned model; see {@link #enterPartitionScope}. */
	private boolean partitionScoped;
	/** In partition scope: whether a reference to an uncopied object in the same resource is an error. */
	private boolean strict;
	private transient NeighbourReader neighbours;
	/** The first object {@link #copy} was called with: the root of what this copier copies. */
	private transient EObject copyRoot;
	/** Proxies translated into the target version, one per URI. */
	private final transient Map<URI, EObject> translatedProxies = new HashMap<URI, EObject>();
	/**
	 * Source features whose values the step deals with itself, carrying them elsewhere or dropping them on purpose, as
	 * {@code Class.feature} (or {@code Class.*}).
	 */
	private final java.util.Set<String> handled = new java.util.HashSet<String>();

	public VersionCopier(EModel targetEModel) {
		this.targetEModel = targetEModel;
	}

	/**
	 * Switches this copier to copying one partition of a partitioned model, the out-of-core path's mode. Call it
	 * before {@link #copy}. In this mode the copier never loads another partition:
	 * <ul>
	 * <li>it never resolves a proxy: containment is read through each list's basic view, and cross-references with
	 * {@code resolveProxies} off;</li>
	 * <li>it <em>translates</em> each proxy it meets into a proxy of the matching class in the target version
	 * ({@link #getTarget(EClass)}), with the same URI, so a reference into another partition keeps its URI and
	 * names no class of the old version; a reference to a real object in another resource, which the caller's
	 * resource set had already resolved, is carried across the same way, with the object's URI;</li>
	 * <li>the root's container, a proxy into the parent partition, is carried across the same way, so the migrated
	 * partition keeps its link to its parent.</li>
	 * </ul>
	 * Out of this mode, the default, the copier is unchanged: that is the full-DOM path.
	 *
	 * @param neighbours read access to other partitions, for an {@link MigrationLocality.Locality#L1 L1} step's
	 *                   {@link #neighbour}; {@code null} for a step that reads nothing beyond its partition
	 * @since 1.1.0
	 */
	public void enterPartitionScope(NeighbourReader neighbours) {
		this.partitionScoped = true;
		this.strict = true;
		this.resolveProxies = false;
		this.neighbours = neighbours;
	}

	/**
	 * Keeps the references the copied resource makes to other resources, without loading any: the lenient form of
	 * {@link #enterPartitionScope}, for upgrading one document of several. As there, the copier never resolves a
	 * proxy, and carries each reference to another resource across as a proxy of the target version's class with the
	 * same URI, so that it is written back as it was. Everything else is as out of scope: in particular a reference to
	 * an object in the same resource that was not copied is handled as the stock copier handles it, not refused.
	 * {@code EModelEvolutionModelUpgrader} copies this way unless told to remove unresolved references.
	 *
	 * @since 1.1.0
	 */
	public void keepReferencesToOtherResources() {
		this.partitionScoped = true;
		this.strict = false;
		this.resolveProxies = false;
		this.neighbours = null;
	}

	/**
	 * Whether this copier is copying one partition ({@link #enterPartitionScope}).
	 *
	 * @since 1.1.0
	 */
	public boolean isPartitionScoped() {
		return partitionScoped;
	}

	/**
	 * How many distinct proxies, references into other partitions, this copier translated into the target version.
	 *
	 * @since 1.1.0
	 */
	public int getTranslatedProxyCount() {
		return translatedProxies.size();
	}

	/**
	 * The object {@code object} stands for, at the step's source version, for a step that reads values beyond the
	 * object it is copying. For a real object, the object itself. For a proxy, a reference into another partition
	 * met while copying one partition, the object read from that partition through the
	 * {@linkplain NeighbourReader neighbour reader}; only a step declared
	 * {@link MigrationLocality.Locality#L1 L1} has one. Out of partition scope, or when
	 * {@linkplain #keepReferencesToOtherResources() keeping references to other resources}, a proxy is resolved as
	 * EMF would.
	 * <p>
	 * Read the returned object's values only: do not keep it, change it, or copy it.
	 *
	 * @throws IllegalStateException if {@code object} is a proxy and this step has no neighbour reader
	 * @since 1.1.0
	 */
	public EObject neighbour(EObject object) {
		if (object == null || !object.eIsProxy()) {
			return object;
		}
		if (!partitionScoped || (!strict && neighbours == null)) {
			// Full-DOM, or one document of several with no bounded reader: resolve as EMF would.
			return EcoreUtil.resolve(object, copyRoot);
		}
		if (neighbours == null) {
			throw new IllegalStateException("The step reads " + EcoreUtil.getURI(object)
					+ " in another partition, but has no neighbour reader: declare it @MigrationLocality(L1)");
		}
		return neighbours.resolve(object);
	}

	/**
	 * What a reference to {@code object} should point at in the copy: its copy, if this copier has copied it; in
	 * partition scope, for a proxy into another partition, a proxy of the matching target class with the same URI;
	 * otherwise {@code null}. For a hook that sets a reference itself, as {@code finalize} may: read the source
	 * reference without resolving ({@code eGet(feature, false)}) and set the target to this.
	 *
	 * @since 1.1.0
	 */
	protected EObject counterpart(EObject object) {
		if (object == null) {
			return null;
		}
		EObject copy = get(object);
		if (copy != null) {
			return copy;
		}
		if (!partitionScoped) {
			return null;
		}
		if (object.eIsProxy()) {
			return translateProxy(object);
		}
		return inAnotherResource(object) ? translate(object.eClass(), EcoreUtil.getURI(object)) : null;
	}

	@Override
	public EObject copy(EObject eObject) {
		boolean root = copyRoot == null;
		if (root) {
			copyRoot = eObject;
		}
		EObject copy = super.copy(eObject);
		if (root && partitionScoped && copy != null) {
			carryForeignContainer(eObject, copy);
		}
		return copy;
	}

	@Override
	protected void copyContainment(EReference eReference, EObject eObject, EObject copyEObject) {
		if (!partitionScoped) {
			super.copyContainment(eReference, eObject, copyEObject);
			return;
		}
		if (!eObject.eIsSet(eReference)) {
			return;
		}
		EStructuralFeature.Setting setting = getTarget(eReference, eObject, copyEObject);
		if (setting == null) {
			return;
		}
		Object value = eObject.eGet(eReference, false);
		if (eReference.isMany()) {
			// The basic list holds a child in another partition as the proxy it is; copy() makes it a proxy of the
			// target version's class with the same URI (Copier.copyProxyURI).
			@SuppressWarnings("unchecked")
			List<EObject> children = ((InternalEList<EObject>) value).basicList();
			setting.set(copyAll(children));
		} else {
			setting.set(value == null ? null : copy((EObject) value));
		}
	}

	@Override
	protected EClass getTarget(EClass sourceEClass) {
		EPackage targetEPackage = getTargetEPackage(sourceEClass);
		return getMatchingTargetEClass(targetEPackage, sourceEClass);
	}

	@Override
	protected EStructuralFeature getTarget(EStructuralFeature sourceEStructuralFeature) {
		EClass sourceEClass = getContainingEClass(sourceEStructuralFeature);
		EPackage targetEPackage = getTargetEPackage(sourceEClass);
		return getMatchingTargetEStructuralFeature(targetEPackage, sourceEStructuralFeature);
	}

	protected EClass getContainingEClass(EStructuralFeature feature) {
		EClass sourceEClass;
		EObject featureContainer = feature.eContainer();
		if (featureContainer != null) {
			if (featureContainer instanceof EClass) {
				sourceEClass = (EClass) featureContainer;
			} else {
				logger.error(
						"Container for eStructuralFeature '" + feature.getName() + "' not an instance of an eClass");
				error(new UpgradeProblem(
						"Container for eStructuralFeature '" + feature.getName() + "' not an instance of an eClass",
						targetEModel));
				sourceEClass = null;
			}
		} else {
			logger.error("Container for eStructuralFeature '" + feature.getName() + "' is null");
			error(new UpgradeProblem("Container for eStructuralFeature '" + feature.getName() + "' is null",
					targetEModel));
			sourceEClass = null;
		}
		return sourceEClass;
	}

	protected VersionedEPackageDescriptor getPackageDescriptor(String nsURI, EPackageDescriptorType descriptorType) {
		VersionedEPackageDescriptor packageDescriptor = null;
		EModelEvolution eModelEvolution = (EModelEvolution) targetEModel.eContainer();
		List<EPackageEvolution> ePackageEvolutions = eModelEvolution.getPackageEvolutions();
		for (EPackageEvolution packageEvolution : ePackageEvolutions) {
			for (VersionedEPackageDescriptor versionedEPackageDescriptor : (descriptorType == EPackageDescriptorType.DYNAMIC
					? packageEvolution.getDynamicEPackageDescriptors()
					: packageEvolution.getGeneratedEPackageDescriptors())) {
				EPackage ePackage = versionedEPackageDescriptor.getEPackage();
				EPackage matchingEPackage = EMFModelUtil.findEPackage(Collections.singletonList(ePackage), nsURI);
				if (matchingEPackage != null) {
					packageDescriptor = versionedEPackageDescriptor;
					break;
				}

				// String descriptorNsURI =
				// versionedEPackageDescriptor.getNsURI();
				// if (nsURI.equals(descriptorNsURI)) {
				// packageDescriptor = versionedEPackageDescriptor;
				// break;
				// }
			}
		}
		return packageDescriptor;
	}

	/*
	 * Find the package in the target EModel that matches the EClass's package ID
	 */
	protected EPackage getTargetEPackage(EClass sourceEClass) {
		EPackage targetEPackage;
		EPackage targetRootEPackage = null;
		EPackage sourceEPackage = sourceEClass.getEPackage();
		String nsURI = sourceEPackage.getNsURI();

		EModel sourceEModel = null;
		String sourceEPackageEvolutionPackageId = null;
		for (EPackageDescriptorType descriptorType : EPackageDescriptorType.VALUES) {
			VersionedEPackageDescriptor sourceEPackageDescriptor = getPackageDescriptor(nsURI, descriptorType);
			if (sourceEPackageDescriptor != null) {

				/*
				 * A package descriptor may be used in one or more EModels. Make sure it's used
				 * in at least on EModel TODO No longer need sourceModel, so remove this
				 */
				List<EModel> sourceEModels = sourceEPackageDescriptor.getEModel();
				for (EModel oneSourceEModel : sourceEModels) {
					if (oneSourceEModel != null) {
						sourceEModel = oneSourceEModel;
						break;
					}
				}

				// sourceEModel = sourceEPackageDescriptor.getEModel();
				if (sourceEModel != null) {
					EPackageEvolution sourceEPackageEvolution = (EPackageEvolution) sourceEPackageDescriptor.eContainer();
					sourceEPackageEvolutionPackageId = (sourceEPackageEvolution != null
							? sourceEPackageEvolution.getPackageId()
							: null);
					break;
				}
			}
		}

		if (sourceEModel == null) {
			logger.error("Couldn't find source EModel that contains package descriptor with nsURI '" + nsURI + "'");
			error(new UpgradeProblem(
					"Couldn't find source EModel that contains package descriptor with nsURI '" + nsURI + "'"));
		} else if (sourceEPackageEvolutionPackageId == null) {
			logger.error("Couldn't determine source package ID for package descriptor with nsURI '" + nsURI + "'");
			error(new UpgradeProblem(
					"Couldn't determine source package ID for package descriptor with nsURI '" + nsURI + "'"));
		} else {

			// Find the targetEPackage in the targetEModel
			// EModel targetEModel = sourceEModel.getMigrator().getNextEModel();

			List<VersionedEPackageDescriptor> dependentEPackagesDescriptors = targetEModel.getDependentEPackages();
			for (VersionedEPackageDescriptor dependentEPackageDescriptor : dependentEPackagesDescriptors) {
				String targetEPackageEvolutionPackageId = ((EPackageEvolution) dependentEPackageDescriptor.eContainer()).getPackageId();
				if (sourceEPackageEvolutionPackageId.equals(targetEPackageEvolutionPackageId)) {
					targetRootEPackage = dependentEPackageDescriptor.getEPackage();
					break;
				}
			}
		}

		if (targetRootEPackage == null) {
			error(new UpgradeProblem("Can't find target EPackage for source EClass '" + sourceEClass.getName() + "'",
					targetEModel));
			logger.error("Can't find target EPackage for source EClass '" + sourceEClass.getName() + "'");
		}

		/*
		 * We've found the corresponding package evolution. In many cases this root
		 * package is what we are looking for, but it's possible that the target
		 * EPackage with the same package ID is in a sub-package so search there, too.
		 */
		String sourceEPackageId;

		try {
			sourceEPackageId = getMetadataExtractor().extractPackageId(URI.createURI(nsURI));
			targetEPackage = EMFModelUtil.findEPackage(Collections.singletonList(targetRootEPackage), sourceEPackageId,
					getMetadataExtractor());
			if (targetEPackage == null) {
				logger.error("Unable to find an EPackage with package ID = " + sourceEPackageId
						+ " in root EPackage with NS URI = " + targetRootEPackage.getNsURI());
			}
		} catch (EPackageEvolutionFactoryException e) {
			logger.error("Error extracting package ID from nsURI " + nsURI, e);
			targetEPackage = null;
		}

		return targetEPackage;
	}

	protected abstract MetadataExtractor getMetadataExtractor();

	protected abstract EStructuralFeature getMatchingTargetEStructuralFeature(EPackage targetEPackage,
			EStructuralFeature sourceEStructuralFeature);

	protected abstract EClass getMatchingTargetEClass(EPackage targetEPackage, EClass sourceEClass);

	@Override
	protected void copyReference(EReference eReference, EObject eObject, EObject copyEObject) {
		/*
		 * Don't copy uplinks to our parent
		 */
		if (eReference == null || eReference.isContainer()) {
			return;
		}
		if (!partitionScoped) {
			super.copyReference(eReference, eObject, copyEObject);
			return;
		}
		if (!eObject.eIsSet(eReference)) {
			return;
		}
		EStructuralFeature.Setting setting = getTarget(eReference, eObject, copyEObject);
		if (setting == null) {
			return;
		}
		Object value = eObject.eGet(eReference, false);
		if (eReference.isMany()) {
			@SuppressWarnings("unchecked")
			InternalEList<EObject> source = (InternalEList<EObject>) value;
			@SuppressWarnings("unchecked")
			InternalEList<EObject> target = (InternalEList<EObject>) setting;
			boolean bidirectional = eReference.getEOpposite() != null;
			int index = 0;
			for (Iterator<EObject> it = source.basicIterator(); it.hasNext();) {
				EObject counterpart = counterpart(it.next(), eObject, eReference);
				if (counterpart == null) {
					continue; // lenient scope, as the stock copier: an uncopied object it does not keep
				}
				// Only basic* operations on the target: its resolving indexOf, contains and move(int, Object) would
				// try to resolve the translated proxies already in it. With an opposite, the inverse add may already
				// have put the object in the list.
				int position = bidirectional ? target.basicIndexOf(counterpart) : -1;
				if (position == -1) {
					target.addUnique(index, counterpart);
				} else if (position != index) {
					target.move(index, position);
				}
				++index;
			}
		} else {
			EObject counterpart = value == null ? null : counterpart((EObject) value, eObject, eReference);
			if (value == null || counterpart != null) {
				setting.set(counterpart);
			}
		}
	}

	/** The counterpart, in the copy, of {@code referenced}: its copy, or a translated proxy. */
	private EObject counterpart(EObject referenced, EObject owner, EReference reference) {
		EObject copy = get(referenced);
		if (copy != null) {
			return copy;
		}
		if (referenced.eIsProxy()) {
			return translateProxy(referenced);
		}
		if (inAnotherResource(referenced)) {
			// A reference the caller's resource set had already resolved into another document: keep it as one.
			return translate(referenced.eClass(), EcoreUtil.getURI(referenced));
		}
		if (!strict) {
			// As the stock copier: keep the original object for a one-way reference, drop it for a two-way one.
			return useOriginalReferences && reference.getEOpposite() == null ? referenced : null;
		}
		// Loaded on its own, a partition reaches everything outside it through proxies. A real object here that was
		// not copied means a reference left the partition some other way.
		String message = "The reference " + owner.eClass().getName() + "." + reference.getName()
				+ " leaves the partition to an object that is neither in it nor a proxy: " + referenced;
		error(new UpgradeProblem(message, targetEModel));
		throw new IllegalStateException(message);
	}

	/** Whether {@code object} is a real object in a resource other than the one being copied. */
	private boolean inAnotherResource(EObject object) {
		Resource resource = object.eResource();
		return resource != null && copyRoot != null && resource != copyRoot.eResource();
	}

	/** A proxy of the target version's matching class, with {@code proxy}'s URI; one per URI. */
	private EObject translateProxy(EObject proxy) {
		return translate(proxy.eClass(), ((InternalEObject) proxy).eProxyURI());
	}

	/** A proxy of the target version's class matching {@code sourceClass}, with {@code uri}; one per URI. */
	private EObject translate(EClass sourceClass, URI uri) {
		EObject result = translatedProxies.get(uri);
		if (result == null) {
			EClass targetClass = getTarget(sourceClass);
			if (targetClass == null) {
				String message = "No class in " + targetEModel.getVersionId() + " for the proxy " + uri
						+ " of class " + sourceClass.getName();
				error(new UpgradeProblem(message, targetEModel));
				throw new IllegalStateException(message);
			}
			result = EcoreUtil.create(targetClass);
			((InternalEObject) result).eSetProxyURI(uri);
			translatedProxies.put(uri, result);
		}
		return result;
	}

	/**
	 * A partition's root is contained, across the resource boundary, by an object in its parent partition; loaded
	 * alone, that container is a proxy. Give the copy a translated proxy as its container, without the inverse add,
	 * so the migrated partition keeps its link to its parent.
	 */
	private void carryForeignContainer(EObject source, EObject copy) {
		InternalEObject container = ((InternalEObject) source).eInternalContainer();
		if (container == null || !(container.eIsProxy() || inAnotherResource(container))) {
			return;
		}
		EReference containment = source.eContainmentFeature(); // reads the container's class: never resolves
		// A proxy, or a container the caller's resource set had already resolved: either way, by its URI.
		EObject targetContainer = container.eIsProxy() ? translateProxy(container)
				: translate(container.eClass(), EcoreUtil.getURI(container));
		EReference targetContainment = (EReference) getTarget(containment);
		if (targetContainment == null) {
			String message = "No containment in " + targetEModel.getVersionId() + " for "
					+ containment.getEContainingClass().getName() + "." + containment.getName()
					+ ", which holds the partition's root";
			error(new UpgradeProblem(message, targetEModel));
			throw new IllegalStateException(message);
		}
		EReference opposite = targetContainment.getEOpposite();
		int featureId = opposite != null ? copy.eClass().getFeatureID(opposite)
				: InternalEObject.EOPPOSITE_FEATURE_BASE - targetContainer.eClass().getFeatureID(targetContainment);
		((InternalEObject) copy).eBasicSetContainer((InternalEObject) targetContainer, featureId, null);
	}

	/**
	 * Ensures the original and copied objects all share the same XMI ID.
	 */
	public void copyXMIIDs() {
		for (Map.Entry<EObject, EObject> entry : entrySet()) {
			final EObject original = entry.getKey();
			final EObject copy = entry.getValue();
			if (original.eResource() instanceof XMIResource && copy.eResource() instanceof XMIResource) {
				final XMIResource originResource = (XMIResource) original.eResource();
				final XMIResource copyResource = (XMIResource) copy.eResource();
				if (originResource.getID(original) != null)
					copyResource.setID(copy, originResource.getID(original));
			} else {
				/*
				 * Say which side and why, without assuming either side is in a resource at all. A
				 * migration driven purely in memory is the SPI's own shape -- migrate(EObject, Monitor)
				 * takes a graph, not a resource -- so a null eResource() here is the ordinary case for
				 * an in-memory upgrade, not a fault. Dereferencing it to build the message turned "the
				 * XMI IDs were not carried over" into a NullPointerException thrown from the reporting
				 * path, after a copy that had already succeeded.
				 */
				final boolean sourceIsXMI = original.eResource() instanceof XMIResource;
				final String version = sourceIsXMI ? "target" : "source";
				final Resource resource = sourceIsXMI ? copy.eResource() : original.eResource();
				logger.warn("Unable to copy XMI IDs to the migrated copy, because the " + version
						+ (resource == null ? " object is not in a resource."
								: " resource " + resource.getURI() + " is not an instance of XMIResource."));
				break;
			}
		}
	}

	public abstract void finalize(EObject sourceEObject, EObject copiedEObject);

	/**
	 * Declares that the step deals with the values of the source feature {@code featureName} of the source class
	 * {@code eClassName} itself, so {@link #checkValuesCarried()} does not report them: it carries them into other
	 * features (a name split into first and last name, say), or drops them on purpose (a feature the target version
	 * removed). {@code "*"} for every feature of the class, as when the class itself is removed. Call from the
	 * subclass constructor.
	 *
	 * @since 2.0.0
	 */
	protected final void declareHandled(String eClassName, String featureName) {
		handled.add(eClassName + "." + featureName);
	}

	/**
	 * Whether the step deals with the value of {@code sourceFeature} of {@code source} itself, so that it is no loss
	 * if the copy's counterpart does not hold it: {@linkplain #declareHandled declared}, by default. Override to
	 * decide per object.
	 *
	 * @since 2.0.0
	 */
	protected boolean isHandled(EObject source, EStructuralFeature sourceFeature) {
		return isDeclaredHandled(source.eClass(), sourceFeature);
	}

	/**
	 * Whether the step {@linkplain #declareHandled declared} that it deals with the value of {@code sourceFeature}
	 * on objects of {@code sourceEClass} itself. Unlike {@link #isHandled}, it needs no object, so a tool can ask
	 * before a model is read: a downgrade's plan leaves such a feature out of what the step can lose.
	 *
	 * @since 2.2
	 */
	public boolean isDeclaredHandled(EClass sourceEClass, EStructuralFeature sourceFeature) {
		String eClassName = sourceEClass.getName();
		EClass declaring = sourceFeature.getEContainingClass();
		return handled.contains(eClassName + "." + sourceFeature.getName()) || handled.contains(eClassName + ".*")
				|| declaring != null && (handled.contains(declaring.getName() + "." + sourceFeature.getName())
						|| handled.contains(declaring.getName() + ".*"));
	}

	/**
	 * The values this copy did not carry across: for every object it copied, every feature that held a value in
	 * the source (not derived, transient or a container reference) must have a counterpart in the copy that holds
	 * one, as many values for a many-valued feature, unless the step {@linkplain #declareHandled handles} it itself.
	 * A value is carried if the target holds the same value or any other: a step may transform it. Containments
	 * and references count their elements, so a child or a link the copy left out is a loss too. So does a feature
	 * map, without the entries of features that the step handles. Call after the copy, its references and
	 * {@code finalize}.
	 *
	 * @since 2.0.0
	 */
	public List<ValueLoss> checkValuesCarried() {
		List<ValueLoss> losses = new ArrayList<ValueLoss>();
		for (Map.Entry<EObject, EObject> entry : entrySet()) {
			EObject source = entry.getKey();
			EObject copy = entry.getValue();
			if (copy == null || source.eIsProxy() || copy.eIsProxy()) {
				continue;
			}
			for (EStructuralFeature feature : source.eClass().getEAllStructuralFeatures()) {
				if (feature.isDerived() || feature.isTransient() || feature.isVolatile()
						|| feature instanceof EReference && ((EReference) feature).isContainer()
						|| !source.eIsSet(feature)) {
					continue;
				}
				ValueLoss loss = lossOf(source, copy, feature);
				if (loss != null && !isHandled(source, feature)) {
					losses.add(loss);
				}
			}
		}
		return losses;
	}

	/**
	 * Applies {@code policy} to {@link #checkValuesCarried()}: nothing for {@link ValueCarryPolicy#OFF}, a warning
	 * per loss for {@code WARN}, and for {@code STRICT} a {@link ModelEvolutionException} naming them.
	 *
	 * @param what what was copied, for the messages: "the step 1.0.0 -> 2.0.0", say
	 * @return the losses found, empty for {@code OFF}
	 * @since 2.0.0
	 */
	public List<ValueLoss> checkValuesCarried(ValueCarryPolicy policy, String what)
			throws com.humanfactor.emf.upgrade.ModelEvolutionException {
		if (policy == null || policy == ValueCarryPolicy.OFF) {
			return Collections.emptyList();
		}
		List<ValueLoss> losses = checkValuesCarried();
		if (losses.isEmpty()) {
			return losses;
		}
		if (policy == ValueCarryPolicy.STRICT) {
			throw new com.humanfactor.emf.upgrade.ModelEvolutionException(what + " did not carry " + losses.size()
					+ " value(s) across, among them " + losses.subList(0, Math.min(5, losses.size()))
					+ ". Carry them, or, if the step carries them elsewhere or drops them on purpose, say so with"
					+ " declareHandled");
		}
		for (ValueLoss loss : losses) {
			logger.warn("{} did not carry a value across: {}", what, loss);
		}
		return losses;
	}

	private ValueLoss lossOf(EObject source, EObject copy, EStructuralFeature feature) {
		String className = source.eClass().getName();
		String id = source.eResource() instanceof XMIResource ? ((XMIResource) source.eResource()).getID(source)
				: null;
		EStructuralFeature target = getTarget(feature);
		if (target == null || !copy.eClass().getEAllStructuralFeatures().contains(target)) {
			return new ValueLoss(ValueLoss.Kind.NO_TARGET_FEATURE, className, id, feature.getName(),
					"held " + shown(source.eGet(feature, false)) + "; " + copy.eClass().getName() + " has no feature for it");
		}
		if (feature.isMany()) {
			int held = FeatureMapUtil.isFeatureMap(feature) ? entriesToCarry(source, feature)
					: ((List<?>) source.eGet(feature, false)).size();
			if (held == 0) {
				return null;
			}
			int carried = target.isMany() ? ((List<?>) copy.eGet(target, false)).size()
					: copy.eIsSet(target) ? 1 : 0;
			if (carried == 0) {
				return new ValueLoss(ValueLoss.Kind.NOT_CARRIED, className, id, feature.getName(),
						"held " + held + " values, " + target.getName() + " holds none");
			}
			if (carried < held && target.isMany()) {
				return new ValueLoss(ValueLoss.Kind.PARTLY_CARRIED, className, id, feature.getName(),
						"held " + held + " values, " + target.getName() + " holds " + carried);
			}
			return null;
		}
		if (copy.eIsSet(target) || sameValue(source.eGet(feature, false), copy.eGet(target, false))) {
			return null;
		}
		return new ValueLoss(ValueLoss.Kind.NOT_CARRIED, className, id, feature.getName(),
				"held " + shown(source.eGet(feature, false)) + ", " + target.getName() + " is unset");
	}

	/** How many entries of a feature map the step has to carry: all but those of features it handles itself. */
	private int entriesToCarry(EObject source, EStructuralFeature featureMapFeature) {
		FeatureMap featureMap = (FeatureMap) source.eGet(featureMapFeature, false);
		int count = 0;
		for (int k = 0, size = featureMap.size(); k < size; ++k) {
			if (!isHandled(source, featureMap.getEStructuralFeature(k))) {
				++count;
			}
		}
		return count;
	}

	/** Whether two values are the same across versions: equal, or naming the same literal or object. */
	private static boolean sameValue(Object a, Object b) {
		if (a == null || b == null) {
			return a == b;
		}
		if (a instanceof org.eclipse.emf.common.util.Enumerator && b instanceof org.eclipse.emf.common.util.Enumerator) {
			return ((org.eclipse.emf.common.util.Enumerator) a).getLiteral()
					.equals(((org.eclipse.emf.common.util.Enumerator) b).getLiteral());
		}
		return String.valueOf(a).equals(String.valueOf(b));
	}

	private static String shown(Object value) {
		if (value instanceof List) {
			return ((List<?>) value).size() + " values";
		}
		if (value instanceof EObject) {
			return "a " + ((EObject) value).eClass().getName();
		}
		String text = String.valueOf(value);
		return "'" + (text.length() > 40 ? text.substring(0, 40) + "…" : text) + "'";
	}

	/**
	 * Hooks up cross references; it delegates to {@link #copyReference
	 * copyReference}.
	 */
	@Override
	public void copyReferences() {
		for (Map.Entry<EObject, EObject> entry : entrySet()) {
			EObject eObject = entry.getKey();
			EObject copyEObject = entry.getValue();
			EClass eClass = eObject.eClass();
			for (int j = 0, size = eClass.getFeatureCount(); j < size; ++j) {
				EStructuralFeature eStructuralFeature = eClass.getEStructuralFeature(j);
				if (eStructuralFeature.isChangeable() && !eStructuralFeature.isDerived()) {
					if (eStructuralFeature instanceof EReference) {
						EReference eReference = (EReference) eStructuralFeature;
						if (!eReference.isContainment() && !eReference.isContainer()) {
							copyReference(eReference, eObject, copyEObject);
						}
					} else if (FeatureMapUtil.isFeatureMap(eStructuralFeature)) {
						copyFeatureMap(eObject, eStructuralFeature);
					}
				}
			}
		}
	}

	/**
	 * Copies the feature as a FeatureMap: the entries of references and, in between, those of attributes, in the
	 * source's order. An entry whose feature the target version doesn't have is left out, as is the whole map if
	 * the target version has no feature map for it.
	 *
	 * @param eObject            The EObject from which the feature is copied
	 * @param eStructuralFeature The feature which needs to be copied.
	 */
	private void copyFeatureMap(EObject eObject, EStructuralFeature eStructuralFeature) {
		FeatureMap featureMap = (FeatureMap) eObject.eGet(eStructuralFeature);
		if (featureMap.isEmpty()) {
			return;
		}
		EStructuralFeature copyFeatureMapFeature = getTarget(eStructuralFeature);
		if (copyFeatureMapFeature == null || !FeatureMapUtil.isFeatureMap(copyFeatureMapFeature)) {
			if (copyFeatureMapFeature != null) {
				warnOnce(eStructuralFeature, "Can't copy the feature map '" + eStructuralFeature.getName()
						+ "', its target '" + copyFeatureMapFeature.getName() + "' is not a feature map");
			}
			return;
		}
		FeatureMap copyFeatureMap = (FeatureMap) get(eObject).eGet(copyFeatureMapFeature);
		int copyFeatureMapSize = copyFeatureMap.size();
		for (int k = 0, featureMapSize = featureMap.size(); k < featureMapSize; ++k) {
			EStructuralFeature feature = featureMap.getEStructuralFeature(k);
			EStructuralFeature copyFeature = getEntryTarget(feature);
			if (copyFeature == null) {
				continue;
			}
			if (feature instanceof EReference) {
				Object referencedEObject = featureMap.getValue(k);
				Object copyReferencedEObject = get(referencedEObject);
				if (copyReferencedEObject == null && referencedEObject != null) {
					EReference reference = (EReference) feature;
					if (!useOriginalReferences || reference.isContainment() || reference.getEOpposite() != null) {
						continue;
					}
					copyReferencedEObject = referencedEObject;
				}
				// If we can't add it, it must already be in the list so find it
				// and move it to the end.
				//
				if (!copyFeatureMap.add(copyFeature, copyReferencedEObject)) {
					for (int l = 0; l < copyFeatureMapSize; ++l) {
						if (copyFeatureMap.getEStructuralFeature(l) == copyFeature
								&& copyFeatureMap.getValue(l) == copyReferencedEObject) {
							copyFeatureMap.move(copyFeatureMap.size() - 1, l);
							--copyFeatureMapSize;
							break;
						}
					}
				}
			} else {
				copyFeatureMapValue((EAttribute) feature, copyFeature, featureMap.getValue(k), copyFeatureMap);
			}
		}

	}

	/**
	 * The target feature of a feature map's entry. The text, CDATA and comments of mixed content are features of
	 * EMF's own XML type package, which has no versions, so they stand for themselves.
	 */
	private EStructuralFeature getEntryTarget(EStructuralFeature feature) {
		return feature.getEContainingClass().getEPackage() == XMLTypePackage.eINSTANCE ? feature : getTarget(feature);
	}

	/**
	 * Adds the value of an attribute's entry to the target feature map. The value of an enumeration becomes the
	 * target version's literal of the same name. A value whose type changed otherwise can't be copied, as for an
	 * attribute outside a feature map: it is left out with a warning, and the step has to carry it.
	 */
	private void copyFeatureMapValue(EAttribute attribute, EStructuralFeature copyFeature, Object value,
			FeatureMap copyFeatureMap) {
		if (copyFeature instanceof EAttribute) {
			EDataType type = attribute.getEAttributeType();
			EDataType copyType = ((EAttribute) copyFeature).getEAttributeType();
			if (type instanceof EEnum && copyType instanceof EEnum) {
				String literal = EcoreUtil.convertToString(type, value);
				copyFeatureMap.add(copyFeature, EcoreUtil.createFromString(copyType, literal));
				return;
			}
			if (!(type instanceof EEnum) && !(copyType instanceof EEnum)
					&& type.getInstanceClass() == copyType.getInstanceClass()) {
				copyFeatureMap.add(copyFeature, value);
				return;
			}
		}
		warnOnce(attribute, "Can't copy the values of '" + attribute.getName()
				+ "' in a feature map, the type of its target '" + copyFeature.getName() + "' differs");
	}

	private void warnOnce(EStructuralFeature feature, String message) {
		if (!loggedFeatureProblems.contains(feature)) {
			loggedFeatureProblems.add(feature);
			logger.warn(message);
			warning(new UpgradeProblem(message, targetEModel));
		}
	}

	/**
	 * Returns a package ID for a classifier. There is a factory by package.
	 * <p>
	 * Sample : "java.resources" is the ID of the package
	 * java.resources.ResourcesPackage
	 *
	 * @param eClassifier is the classifier
	 * @return the package ID
	 */
	protected String getEClassifierPackageId(EClassifier eClassifier) {
		if (eClassifier != null) {
			String path = eClassifier.getInstanceClassName();
			if (path != null) {
				int i = path.lastIndexOf(".");
				if (i > -1) {
					return path.substring(0, i);
				}
			} else {
				if (eClassifier.getEPackage() != null) {
					String name = eClassifier.getEPackage().getName();
					EPackage container = (EPackage) eClassifier.getEPackage().eContainer();
					while (container != null) {
						name = container.getName() + "." + name;
						container = (EPackage) container.eContainer();
					}
					return name;
				}
			}
		}
		return "";
	}

	public List<Problem> getErrors() {
		if (errors == null) {
			errors = new ArrayList<Problem>();
		}
		return errors;
	}

	public List<Problem> getWarnings() {
		if (warnings == null) {
			warnings = new ArrayList<Problem>();
		}
		return warnings;
	}

	public void error(Problem e) {
		getErrors().add(e);
	}

	public void warning(Problem e) {
		getWarnings().add(e);
	}

	public void fatalError(Problem e) {
		getErrors().add(e);
	}

	public EObject createEObject(String eClassName, EPackage ePackage) throws ReflectiveException {
		EObject eObject;
		EFactory targetFactory = ePackage.getEFactoryInstance();
		EClassifier eClassifier = ePackage.getEClassifier(eClassName);
		if (eClassifier != null) {
			if (eClassifier instanceof EClass) {
				EClass eClass = (EClass) eClassifier;
				eObject = targetFactory.create(eClass);
			} else {
				throw new ReflectiveException(
						EModelPlugin.INSTANCE.getString("EFactory.EClassifierNotEClass", new Object[] { eClassName }));
			}
		} else {
			throw new ReflectiveException(
					EModelPlugin.INSTANCE.getString("EFactory.EClassNotFound", new Object[] { eClassName }));
		}
		return eObject;
	}

}
