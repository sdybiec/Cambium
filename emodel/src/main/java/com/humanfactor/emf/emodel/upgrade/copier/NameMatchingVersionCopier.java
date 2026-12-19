package com.humanfactor.emf.emodel.upgrade.copier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.eclipse.emf.common.util.Enumerator;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EDataType;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EFactory;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;

import com.humanfactor.emf.emodel.EModel;

/**
 * Copies from one Ecore model to different, but very similar, Ecore model, each
 * with its own package. The default behavior maps the classes and features
 * between the two models by name, assuming they are the same.
 *
 * <p>A feature or class whose <b>name changed</b> between versions is the most common
 * evolution edit, and pure name-matching would drop it. Rather than hand-coding a
 * {@link #mapToDifferentFeature}/{@link #mapToDifferentEClass} override for it, a subclass
 * can <b>declare</b> the rename in its constructor — {@link #declareFeatureRename} /
 * {@link #declareClassRename} — and the base copier consults that map automatically,
 * between the by-name lookup and the imperative hook. A rename becomes a one-line
 * declaration; the hooks stay for the cases a map can't express (a split, a computed
 * target, a cross-package move).
 *
 * <p>Override copyAttribute, copyReference, copyContainment,
 * mapToDifferentFeature, and mapToDifferentEClass to provide the version
 * upgrade logic for attributes, classes or references that have changed from
 * one version to the next.
 */
public abstract class NameMatchingVersionCopier extends VersionCopier {

	private static final long serialVersionUID = 1L;

	private static Logger logger = LoggerFactory.getLogger(NameMatchingVersionCopier.class);

	/** Declared feature renames, keyed by {@code sourceEClassName#oldFeatureName} → new feature name. */
	private final Map<String, String> featureRenames = new HashMap<String, String>();
	/** Declared class renames, keyed by source (old) EClass name → new EClass name. */
	private final Map<String, String> classRenames = new HashMap<String, String>();

	// public NameMatchingVersionCopier(IEPackageFactory targetEPackageFactory)
	// {
	// super(targetEPackageFactory);
	// }

	public NameMatchingVersionCopier(EModel targetEModel) {
		super(targetEModel);
	}

	/**
	 * Declares that the feature {@code oldFeatureName} on source class {@code eClassName} was
	 * renamed to {@code newFeatureName} in the target version. The copier will then copy its value
	 * into the renamed target feature instead of dropping it as unmatched. The class name is the
	 * <em>source</em> (old) name; combine with {@link #declareClassRename} when the class was also
	 * renamed. Call from the subclass constructor.
	 */
	protected final void declareFeatureRename(String eClassName, String oldFeatureName, String newFeatureName) {
		featureRenames.put(featureKey(eClassName, oldFeatureName), newFeatureName);
	}

	/**
	 * Declares that the source class {@code oldClassName} was renamed to {@code newClassName} in the
	 * target version, so instances of it map to the renamed target class. Call from the subclass
	 * constructor.
	 */
	protected final void declareClassRename(String oldClassName, String newClassName) {
		classRenames.put(oldClassName, newClassName);
	}

	private static String featureKey(String eClassName, String featureName) {
		return eClassName + "#" + featureName;
	}

	/**
	 * A copier that copies the other way to {@code forward}: from the version {@code forward} copies into, back to
	 * {@code olderEModel}, by name, with every rename {@code forward} {@linkplain #declareClassRename declared}
	 * turned round, and with {@code forward}'s metadata extractor. It is the inverse of a step that only renames,
	 * adds or removes classes and features; it knows nothing of {@code forward}'s {@code finalize} or its
	 * {@link #mapToDifferentFeature}/{@link #mapToDifferentEClass} hooks, so a value those made is not made back.
	 * A downgrade's value check reports every value it does not carry, so such a gap shows up as a loss.
	 *
	 * @param forward     a copier of the forward step, as that step creates it
	 * @param olderEModel the version to copy back into: the forward step's source version
	 * @since 2.2
	 */
	public static NameMatchingVersionCopier reversed(NameMatchingVersionCopier forward, EModel olderEModel) {
		return new Reversed(forward, olderEModel);
	}

	/** The copier {@link #reversed} returns. */
	private static final class Reversed extends NameMatchingVersionCopier {

		private static final long serialVersionUID = 1L;

		private final transient NameMatchingVersionCopier forward;

		Reversed(NameMatchingVersionCopier forward, EModel olderEModel) {
			super(olderEModel);
			this.forward = forward;
			for (Map.Entry<String, String> rename : forward.classRenames.entrySet()) {
				declareClassRename(rename.getValue(), rename.getKey());
			}
			for (Map.Entry<String, String> rename : forward.featureRenames.entrySet()) {
				String key = rename.getKey();
				int separator = key.indexOf('#');
				String oldClassName = key.substring(0, separator);
				String oldFeatureName = key.substring(separator + 1);
				String newClassName = forward.classRenames.getOrDefault(oldClassName, oldClassName);
				declareFeatureRename(newClassName, rename.getValue(), oldFeatureName);
			}
		}

		@Override
		protected com.humanfactor.emf.emodel.packageevolution.factory.metadataextractor.MetadataExtractor getMetadataExtractor() {
			return forward.getMetadataExtractor();
		}

		@Override
		public void finalize(EObject sourceEObject, EObject copiedEObject) {
			// A reversed copy is by name and declared renames only.
		}
	}

	/**
	 * The class in {@code targetEPackage} that this copier maps {@code sourceEClass} to, found the
	 * way a migration finds it: by name, then through a {@link #declareClassRename declared rename},
	 * then through {@link #mapToDifferentEClass}. Unlike the migration's own lookup, it logs nothing
	 * and records no {@link UpgradeProblem}, so it can be asked about any class at any time.
	 * <p>
	 * It is for tools that keep other files in step with a model's names, such as a file that refers
	 * to a model's classes by name: they can map those names through the same steps as the data.
	 *
	 * @return the target class, or null if this copier maps {@code sourceEClass} to none
	 * @since 2.1
	 */
	public EClass resolveTargetEClass(EPackage targetEPackage, EClass sourceEClass) {
		EClass targetEClass = eClassNamed(targetEPackage, sourceEClass.getName());
		if (targetEClass == null) {
			String renamedTo = classRenames.get(sourceEClass.getName());
			if (renamedTo != null) {
				targetEClass = eClassNamed(targetEPackage, renamedTo);
			}
		}
		return targetEClass != null ? targetEClass : mapToDifferentEClass(sourceEClass);
	}

	/**
	 * The feature that this copier maps {@code sourceEStructuralFeature} to, found the way a migration
	 * finds it: its class through {@link #resolveTargetEClass}, then the feature by name, then through
	 * a {@link #declareFeatureRename declared rename}, then through {@link #mapToDifferentFeature}. Like
	 * {@link #resolveTargetEClass}, it logs nothing and records no {@link UpgradeProblem}.
	 *
	 * @return the target feature, or null if this copier maps the feature, or its class, to none
	 * @since 2.1
	 */
	public EStructuralFeature resolveTargetFeature(EPackage targetEPackage,
			EStructuralFeature sourceEStructuralFeature) {
		if (!(sourceEStructuralFeature.eContainer() instanceof EClass sourceEClass)) {
			return null;
		}
		EClass targetEClass = resolveTargetEClass(targetEPackage, sourceEClass);
		if (targetEClass == null) {
			return null;
		}
		EStructuralFeature targetEStructuralFeature = findTargetFeatureByName(targetEClass, sourceEStructuralFeature);
		if (targetEStructuralFeature == null) {
			String renamedTo = featureRenames
					.get(featureKey(sourceEClass.getName(), sourceEStructuralFeature.getName()));
			if (renamedTo != null) {
				targetEStructuralFeature = targetEClass.getEStructuralFeature(renamedTo);
			}
		}
		return targetEStructuralFeature != null ? targetEStructuralFeature
				: mapToDifferentFeature(sourceEStructuralFeature);
	}

	/** A by-name class lookup that reports nothing: null for no classifier or one that isn't a class. */
	private static EClass eClassNamed(EPackage ePackage, String name) {
		return ePackage.getEClassifier(name) instanceof EClass eClass ? eClass : null;
	}

	@Override
	protected EStructuralFeature getMatchingTargetEStructuralFeature(EPackage targetEPackage,
			EStructuralFeature sourceEStructuralFeature) {

		EStructuralFeature targetEStructuralFeature;
		EClass sourceEClass = getContainingEClass(sourceEStructuralFeature);
		if (sourceEClass != null) {
			EClass targetEClass = getMatchingTargetEClass(targetEPackage, sourceEClass);

			if (targetEClass != null) {
				targetEStructuralFeature = findTargetFeatureByName(targetEClass, sourceEStructuralFeature);

				/*
				 * Failing that, honour a declared rename before asking the imperative hook.
				 */
				if (targetEStructuralFeature == null) {
					targetEStructuralFeature = resolveRenamedFeature(targetEClass, sourceEClass,
							sourceEStructuralFeature);
				}

				/*
				 * Failing that, see if we've defined a mapping to another field
				 */
				if (targetEStructuralFeature == null) {
					targetEStructuralFeature = mapToDifferentFeature(sourceEStructuralFeature);
					if (targetEStructuralFeature != null) {
						logger.debug("Successfully mapped source structural feature '"
								+ sourceEStructuralFeature.getName() + "' to different feature '"
								+ targetEStructuralFeature.getName() + "'");
					}
				}

				if (targetEStructuralFeature == null) {
					if (!loggedFeatureProblems.contains(sourceEStructuralFeature)) {
						logger.warn("An EStructuralFeature named '" + sourceEStructuralFeature.getName()
								+ "' could not be found by name or mapped in target eClass '" + targetEClass.getName()
								+ "'");
						loggedFeatureProblems.add(sourceEStructuralFeature);
						warning(new UpgradeProblem("An EStructuralFeature named '" + sourceEStructuralFeature.getName()
								+ "' could not be found by name or mapped in target eClass '" + targetEClass.getName()
								+ "'", targetEModel));
					}
				}

			} else {
				logger.warn("Couldn't find a corresponding name in the target package (" + targetEPackage.getName()
						+ ") for source class '" + sourceEClass.getName() + "'");
				warning(new UpgradeProblem("Couldn't find a corresponding name in the target package ("
						+ targetEPackage.getName() + ") for source class '" + sourceEClass.getName() + "'",
						targetEModel));
				targetEStructuralFeature = null;
			}
		} else {
			logger.error("Container for eStructuralFeature '" + sourceEStructuralFeature.getName() + "' is null");
			error(new UpgradeProblem("Container for eStructuralFeature '" + sourceEStructuralFeature.getName()
					+ "' is null", targetEModel));
			targetEStructuralFeature = null;
		}

		return targetEStructuralFeature;
	}

	@Override
	protected EClass getMatchingTargetEClass(EPackage targetEPackage, EClass sourceEClass) {
		String sourceName = sourceEClass.getName();

		// 1. by name
		EClass targetEClass = findTargetEClassByNameQuietly(targetEPackage, sourceName);

		// 2. declared rename — before any "not found" warning, so a renamed class is not noise
		if (targetEClass == null) {
			String renamedTo = classRenames.get(sourceName);
			if (renamedTo != null) {
				targetEClass = findTargetEClassByNameQuietly(targetEPackage, renamedTo);
				if (targetEClass != null) {
					logger.debug("Applied declared class rename '" + sourceName + "' -> '" + renamedTo + "'");
				} else {
					String message = "Declared class rename '" + sourceName + "' -> '" + renamedTo
							+ "' but target package '" + targetEPackage.getName() + "' has no EClass named '"
							+ renamedTo + "'";
					logger.warn(message);
					warning(new UpgradeProblem(message, targetEModel));
				}
			}
		}

		// 3. imperative hook
		if (targetEClass == null) {
			targetEClass = mapToDifferentEClass(sourceEClass);
		}

		// 4. genuinely unresolved
		if (targetEClass == null) {
			logger.warn("Couldn't find a corresponding name in the target package (" + targetEPackage.getName()
					+ ") for class '" + sourceName + "'");
			warning(new UpgradeProblem("Couldn't find a corresponding name in the target package ("
					+ targetEPackage.getName() + ") for class '" + sourceName + "'", targetEModel));
		}

		return targetEClass;
	}

	/**
	 * Resolves a source feature whose name has no by-name match on the target class through a
	 * declared {@link #declareFeatureRename rename}. Returns the renamed target feature, or null if
	 * no rename is declared for it. A declared rename that points at a non-existent target feature
	 * is a real mistake, so it is warned about rather than silently ignored.
	 */
	private EStructuralFeature resolveRenamedFeature(EClass targetEClass, EClass sourceEClass,
			EStructuralFeature sourceEStructuralFeature) {
		String renamedTo = featureRenames.get(featureKey(sourceEClass.getName(), sourceEStructuralFeature.getName()));
		if (renamedTo == null) {
			return null;
		}
		EStructuralFeature targetEStructuralFeature = targetEClass.getEStructuralFeature(renamedTo);
		if (targetEStructuralFeature != null) {
			logger.debug("Applied declared feature rename '" + sourceEClass.getName() + "#"
					+ sourceEStructuralFeature.getName() + "' -> '" + renamedTo + "'");
		} else {
			String message = "Declared feature rename '" + sourceEClass.getName() + "#"
					+ sourceEStructuralFeature.getName() + "' -> '" + renamedTo + "' but target eClass '"
					+ targetEClass.getName() + "' has no such feature";
			logger.warn(message);
			warning(new UpgradeProblem(message, targetEModel));
		}
		return targetEStructuralFeature;
	}

	/**
	 * A by-name target class lookup that is quiet on a plain miss (a declared rename or the
	 * imperative hook may still resolve it), but still flags the genuine error of a name that
	 * resolves to a non-{@link EClass} classifier.
	 */
	private EClass findTargetEClassByNameQuietly(EPackage targetEPackage, String eClassName) {
		EClassifier eClassifier = targetEPackage.getEClassifier(eClassName);
		if (eClassifier == null) {
			return null;
		}
		if (eClassifier instanceof EClass) {
			return (EClass) eClassifier;
		}
		logger.error("EClassifier for class '" + eClassName + "' not an instance of eClass");
		error(new UpgradeProblem("EClassifier for class '" + eClassName + "' not an instance of eClass",
				targetEModel));
		return null;
	}

	/*
	 * protected EClass getTarget(EClass eClass) { EClass targetEClass;
	 * targetEClass = findTargetEClassByName(eClass); if (targetEClass == null)
	 * { targetEClass = mapToDifferentEClass(eClass); }
	 *
	 * return targetEClass; }
	 */

	/*
	 * Look for an eAttribute in the target eClass that has the same name as the
	 * source eAttribute
	 */
	public EStructuralFeature findTargetFeatureByName(EClass targetEClass, EStructuralFeature sourceEStructuralFeature) {

		String featureName = sourceEStructuralFeature.getName();
		EStructuralFeature targetEStructuralFeature = targetEClass.getEStructuralFeature(featureName);

		return targetEStructuralFeature;
	}

	public EClass findTargetEClassByName(EPackage targetEPackage, EClass sourceEClass) {
		EClass targetEClass;

		// System.out.println("Looking for match for source class '" +
		// sourceEClass.getName());

		String eClassName = sourceEClass.getName();
		EClassifier eClassifier = targetEPackage.getEClassifier(eClassName);
		if (eClassifier != null) {
			if (eClassifier instanceof EClass) {
				targetEClass = (EClass) eClassifier;
				// System.out.println("Found match for source class '" +
				// sourceEClass.getName()
				// + "': '" + targetEClass.getName() + "'");
			} else {
				logger.error("EClassifier for source class '" + eClassName + "' not an instance of eClass");
				error(new UpgradeProblem("EClassifier for source class '" + eClassName + "' not an instance of eClass",
						targetEModel));
				targetEClass = null;
			}
		} else {
			logger.warn("Couldn't find a corresponding name in the target package (" + targetEPackage.getName()
					+ ") for class '" + eClassName + "'");
			warning(new UpgradeProblem("Couldn't find a corresponding name in the target package ("
					+ targetEPackage.getName() + ") for class '" + eClassName + "'", targetEModel));
			targetEClass = null;
		}

		return targetEClass;
	}

	/**
	 * Determines if we should ignore an attribute.
	 * <p>
	 * Default is to ignore attributes marked either
	 * <ul>
	 * <li>Transient</li>
	 * <li>Derived</li>
	 * </ul>
	 * </p>
	 * <p>
	 * Clients should override this if they wish to ignore other attributes.
	 * </p>
	 *
	 * @param attribute
	 *            Attribute to determine whether it should be ignored.
	 * @return <code>True</code> if attribute has to be ignored,
	 *         <code>False</code> otherwise.
	 */
	protected boolean shouldBeIgnored(EAttribute attribute) {
		boolean ignore = attribute.isTransient();
		ignore |= attribute.isDerived();
		return ignore;
	}

	protected void copyAttribute(EAttribute sourceEAttribute, EObject sourceEObject, EObject targetEObject) {

		if (!shouldBeIgnored(sourceEAttribute) && sourceEObject.eIsSet(sourceEAttribute)) {
			// if (sourceEObject.eIsSet(sourceEAttribute)) {
			EDataType sourceDataType = sourceEAttribute.getEAttributeType();
			EAttribute targetEAttribute = (EAttribute) getTarget(sourceEAttribute);

			EDataType targetDataType;
			if (targetEAttribute != null) {
				targetDataType = targetEAttribute.getEAttributeType();
			} else {
				// System.out.println("Skipped copying attribute '" +
				// eAttribute.getName());
				return;
			}

			/*
			 * If they are both enumerations and of the same name, then do the
			 * enumeration translation from source to target
			 */
			if (sourceDataType instanceof EEnum && targetDataType instanceof EEnum) {
				// logger.debug("Found EMF enumeration: '" +
				// sourceDataType.getName() + "'");
				EEnum sourceEEnum = (EEnum) sourceDataType;
				EEnum targetEEnum = (EEnum) targetDataType;

				EFactory sourceFactory = sourceEEnum.getEPackage().getEFactoryInstance();
				EFactory targetFactory = targetEEnum.getEPackage().getEFactoryInstance();

				if (sourceEAttribute.isMany()) {
					@SuppressWarnings("unchecked")
					List<Enumerator> sourceEnumList = (List<Enumerator>) sourceEObject.eGet(sourceEAttribute);
					@SuppressWarnings("unchecked")
					List<Enumerator> targetEnumList = (List<Enumerator>) targetEObject
							.eGet(getTarget(sourceEAttribute));
					if (sourceEnumList.isEmpty()) {
						targetEnumList.clear();
					} else {
						List<Enumerator> enumList = new ArrayList<Enumerator>();
						for (int i = 0; i < sourceEnumList.size(); i++) {
							String sourceEnumString = sourceFactory.convertToString(sourceEEnum, sourceEnumList.get(i));
							// System.out.println("Creating literal from
							// string:
							// "
							// + sourceEnumString);
							Enumerator targetEnum = (Enumerator) targetFactory.createFromString(targetEEnum,
									sourceEnumString);
							enumList.add(targetEnum);
						}
						targetEnumList.addAll(enumList);
					}
				} else {
					String sourceEnumString = sourceFactory.convertToString(sourceEEnum, sourceEObject
							.eGet(sourceEAttribute));
					// System.out.println("Creating literal from string: "
					// +
					// sourceEnumString);
					Object targetEnumLiteral = targetFactory.createFromString(targetEEnum, sourceEnumString);

					targetEObject.eSet(getTarget(sourceEAttribute), targetEnumLiteral);
					// System.out.println("Successfully copied enum with
					// value
					// "
					// + sourceEnumString);
				}

			} else {

				/*
				 * If the attribute instance classes are incompatible, we have
				 * to do some special processing. Otherwise, use the default
				 * EcoreUtil.Copier behavior.
				 */
				// logger.debug("Source data type for attribute " +
				// sourceEAttribute.getName() + " is "
				// + sourceDataType.getInstanceClass() +
				// ", target data type for attribute "
				// + targetEAttribute.getName() + " is " +
				// targetDataType.getInstanceClass());
				if (sourceDataType.getInstanceClass() == null || targetDataType.getInstanceClass() == null) {
					logger.error("Found null data type instance class");
					error(new UpgradeProblem("Found null data type instance class", targetEModel));
				}
				if (sourceDataType.getInstanceClass() != targetDataType.getInstanceClass()) {
					// System.out.println("Found difference source and target
					// data
					// types
					// for attribute '"
					// + eAttribute.getName() + "'. (" +
					// sourceDataType.getName() +
					// ", "
					// + targetDataType.getName() +
					// ").\n Instance class name is '"
					// + sourceDataType.getInstanceClassName() + "'");
					String sourceShortClassName = getShortClassName(sourceDataType.getInstanceClass());
					String targetShortClassName = getShortClassName(targetDataType.getInstanceClass());

					/*
					 * If the source and target short class names are the same,
					 * then assume they are compatible and try to match
					 */
					if (!sourceShortClassName.equals(targetShortClassName)) {
						logger.warn("Can't copy attribute, source and target data type names differ: '"
								+ sourceShortClassName + "', '" + targetShortClassName + "' for source attribute '"
								+ sourceEAttribute.getName() + "'");
						warning(new UpgradeProblem("Can't copy attribute, source and target data type names differ: '"
								+ sourceShortClassName + "', '" + targetShortClassName + "' for source attribute '"
								+ sourceEAttribute.getName() + "'", targetEModel));
					}
				} else {
					/*
					 * The source and target attribute instance classes are
					 * identical, so use the default Copier behavior
					 */
					super.copyAttribute(sourceEAttribute, sourceEObject, targetEObject);
				}
			}
		}
	}

	/**
	 * Returns the class name without its package qualifier, mirroring
	 * {@code org.apache.commons.lang.ClassUtils.getShortClassName} for the single
	 * use above &mdash; kept inline so the core bundle takes no commons-lang
	 * dependency.
	 */
	private static String getShortClassName(Class<?> cls) {
		return cls == null ? "" : cls.getSimpleName();
	}

	public EStructuralFeature mapToDifferentFeature(EStructuralFeature sourceStructuralFeature) {
		return null;
	}

	public EClass mapToDifferentEClass(EClass sourceEClass) {
		return null;
	}

}
