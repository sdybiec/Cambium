package com.humanfactor.emf.emodel.featuremap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.ExtendedMetaData;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.EModelEvolution;
import com.humanfactor.emf.emodel.EPackageDescriptorType;
import com.humanfactor.emf.emodel.VersionedEPackageDescriptor;
import com.humanfactor.emf.emodel.epackage.util.VersionedEPackageException;
import com.humanfactor.emf.emodel.evolutionbuilder.BaseEvolutionBuilder;
import com.humanfactor.emf.emodel.evolutionbuilder.EModelEvolutionBuilderFactory;
import com.humanfactor.emf.emodel.packageevolution.factory.EPackageEvolutionFactoryException;
import com.humanfactor.emf.emodel.packageevolution.factory.directory.DynamicEPackageEvolutionBuilder;
import com.humanfactor.emf.emodel.packageevolution.factory.directory.EPackageEvolutionBuilderFactory;
import com.humanfactor.emf.emodel.packageevolution.factory.metadataextractor.BaseMetadataExtractor;
import com.humanfactor.emf.emodel.packageevolution.factory.metadataextractor.MetadataExtractor;
import com.humanfactor.emf.emodel.packageevolution.factory.metadataextractor.URISegmentMetadataExtractor;
import com.humanfactor.emf.emodel.upgrade.copier.NameMatchingVersionCopier;
import com.humanfactor.emf.upgrade.ModelEvolutionException;
import com.humanfactor.emf.upgrade.VersionException;
import com.humanfactor.emf.upgrade.VersionIdentifier;

/**
 * Two versions of a small model with feature maps. {@code Note.log} is a group of comments, levels, child notes,
 * references, hints and counts; {@code Text.mixed} is mixed content. Version 2.0.0 renames {@code comment} to
 * {@code remark} and {@code children} to {@code subnotes}, drops {@code hint} and the whole group {@code drafts},
 * and makes {@code count} a string.
 */
final class NoteEvolution {

	private static final String HOST = "http://notes.test/";
	static final String OLD = HOST + "Notes/1.0.0";
	static final String NEW = HOST + "Notes/2.0.0";

	private static NoteEvolution instance;

	private final EModelEvolution evolution;

	private NoteEvolution() {
		try {
			Path directory = Files.createTempDirectory("notes");
			Path model = directory.resolve("model");
			List<Path> files = List.of(write(model, "1.0.0", true), write(model, "2.0.0", false));
			evolution = new EModelEvolutionBuilderFactory(new Builder(URI.createFileURI(model.toString())))
					.createEModelEvolution();
			create(OLD, "Note");
			create(NEW, "Note"); // both versions are loaded now, so the files can go
			for (Path file : files) {
				for (Path path = file; !path.equals(directory.getParent()) && deleteIfEmpty(path);) {
					path = path.getParent();
				}
			}
		} catch (Exception e) {
			throw new IllegalStateException("Failed to build the Notes evolution", e);
		}
	}

	private static boolean deleteIfEmpty(Path path) {
		return path.toFile().delete(); // false for a directory that still holds something
	}

	static synchronized NoteEvolution get() {
		if (instance == null) {
			instance = new NoteEvolution();
		}
		return instance;
	}

	EObject create(String nsURI, String className) {
		return EcoreUtil.create((EClass) getEModel(nsURI).getRootEPackage().getEPackage().getEClassifier(className));
	}

	/** A copier for the step from 1.0.0 to 2.0.0. */
	Copier copier() {
		return new Copier(getEModel(NEW));
	}

	private EModel getEModel(String nsURI) {
		try {
			return evolution.findEModel(nsURI);
		} catch (ModelEvolutionException e) {
			throw new IllegalArgumentException("No EModel for " + nsURI, e);
		}
	}

	static final class Copier extends NameMatchingVersionCopier {

		private static final long serialVersionUID = 1L;

		Copier(EModel targetEModel) {
			super(targetEModel);
			declareFeatureRename("Note", "comment", "remark");
			declareFeatureRename("Note", "children", "subnotes");
		}

		void handles(String className, String featureName) {
			declareHandled(className, featureName);
		}

		@Override
		protected MetadataExtractor getMetadataExtractor() {
			// nsURI shape http://<host>/<packageId>/<version>.
			return new URISegmentMetadataExtractor(0, 0, 1, "http");
		}

		@Override
		public void finalize(EObject sourceEObject, EObject copiedEObject) {
			// Nothing beyond the structural copy.
		}
	}

	private static Path write(Path model, String version, boolean old) throws IOException {
		EcoreFactory f = EcoreFactory.eINSTANCE;
		EPackage notes = f.createEPackage();
		notes.setName("notes");
		notes.setNsPrefix("notes");
		notes.setNsURI(HOST + "Notes/" + version);
		EEnum level = f.createEEnum();
		level.setName("Level");
		for (String name : old ? List.of("LOW", "HIGH") : List.of("LOW", "MEDIUM", "HIGH")) {
			EEnumLiteral literal = f.createEEnumLiteral();
			literal.setName(name);
			literal.setValue(level.getELiterals().size());
			level.getELiterals().add(literal);
		}

		EClass note = f.createEClass();
		note.setName("Note");
		EClass text = f.createEClass();
		text.setName("Text");
		// Before the features: EMF looks up their metadata through the package.
		notes.getEClassifiers().addAll(List.of(level, note, text));

		note.getEStructuralFeatures().add(attribute("title", EcorePackage.Literals.ESTRING));
		EAttribute log = group(note, "log");
		entry(note, log, attribute(old ? "comment" : "remark", EcorePackage.Literals.ESTRING));
		entry(note, log, attribute("level", level));
		entry(note, log, reference(old ? "children" : "subnotes", note, true));
		entry(note, log, reference("see", note, false));
		entry(note, log, attribute("count", old ? EcorePackage.Literals.EINT : EcorePackage.Literals.ESTRING));
		if (old) {
			entry(note, log, attribute("hint", EcorePackage.Literals.ESTRING));
			entry(note, group(note, "drafts"), attribute("draft", EcorePackage.Literals.ESTRING));
		}

		EAttribute mixed = attribute("mixed", EcorePackage.Literals.EFEATURE_MAP_ENTRY);
		mixed.setUpperBound(-1);
		text.getEStructuralFeatures().add(mixed);
		ExtendedMetaData.INSTANCE.setContentKind(text, ExtendedMetaData.MIXED_CONTENT);
		ExtendedMetaData.INSTANCE.setFeatureKind(mixed, ExtendedMetaData.ELEMENT_WILDCARD_FEATURE);
		ExtendedMetaData.INSTANCE.setName(mixed, ":mixed");
		EAttribute bold = attribute("bold", EcorePackage.Literals.ESTRING);
		derive(bold);
		text.getEStructuralFeatures().add(bold);

		Path file = model.resolve("notes.test").resolve("Notes").resolve(version).resolve("Notes.ecore");
		Files.createDirectories(file.getParent());
		Resource resource = new XMIResourceImpl(URI.createFileURI(file.toString()));
		resource.getContents().add(notes);
		resource.save(null);
		return file;
	}

	private static EAttribute attribute(String name, EClassifier type) {
		EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
		attribute.setName(name);
		attribute.setEType(type);
		return attribute;
	}

	private static EReference reference(String name, EClass type, boolean containment) {
		EReference reference = EcoreFactory.eINSTANCE.createEReference();
		reference.setName(name);
		reference.setEType(type);
		reference.setContainment(containment);
		return reference;
	}

	private static EAttribute group(EClass owner, String name) {
		EAttribute group = attribute(name, EcorePackage.Literals.EFEATURE_MAP_ENTRY);
		group.setUpperBound(-1);
		owner.getEStructuralFeatures().add(group);
		ExtendedMetaData.INSTANCE.setFeatureKind(group, ExtendedMetaData.GROUP_FEATURE);
		ExtendedMetaData.INSTANCE.setName(group, name + ":group");
		return group;
	}

	private static void entry(EClass owner, EAttribute group, EStructuralFeature entry) {
		derive(entry);
		owner.getEStructuralFeatures().add(entry);
		ExtendedMetaData.INSTANCE.setGroup(entry, group);
	}

	private static void derive(EStructuralFeature entry) {
		entry.setUpperBound(-1);
		entry.setVolatile(true);
		entry.setTransient(true);
		entry.setDerived(true);
		ExtendedMetaData.INSTANCE.setFeatureKind(entry, ExtendedMetaData.ELEMENT_FEATURE);
		ExtendedMetaData.INSTANCE.setName(entry, entry.getName());
	}

	private static final class Builder extends BaseEvolutionBuilder {

		private final URI modelDirectory;

		Builder(URI modelDirectory) {
			this.modelDirectory = modelDirectory;
		}

		@Override
		public EPackageEvolutionBuilderFactory getPackageEvolutionBuilderFactory() {
			return packageId -> List.of(new DynamicEPackageEvolutionBuilder(modelDirectory,
					new String[] { "Notes.ecore" }, new NsUriMetadataExtractor()));
		}

		@Override
		protected String[] getPackageIds() {
			return new String[] { "Notes" };
		}

		@Override
		public String getNSURIRegExPattern() {
			return "http://notes\\.test/Notes/\\d+\\.\\d+\\.\\d+$";
		}

		@Override
		protected String getFileExtension(VersionedEPackageDescriptor descriptor) {
			return "xmi";
		}

		@Override
		public void buildEModels() throws VersionedEPackageException {
			try {
				EModel next = createEModel("Notes", new VersionIdentifier(2, 0, 0), EPackageDescriptorType.DYNAMIC);
				eModelEvolution.getModels().add(next);
				eModelEvolution.getModels().add(
						createEModel("Notes", new VersionIdentifier(1, 0, 0), EPackageDescriptorType.DYNAMIC, next));
			} catch (VersionException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	/** Version and package ID from the ecore's own nsURI, {@code http://notes.test/<id>/<version>}. */
	private static final class NsUriMetadataExtractor extends BaseMetadataExtractor {

		@Override
		public VersionIdentifier extractVersion(URI ecoreFileURI) throws EPackageEvolutionFactoryException {
			URI ns = URI.createURI(getNsURI(ecoreFileURI));
			try {
				return new VersionIdentifier(ns.segment(ns.segmentCount() - 1));
			} catch (VersionException e) {
				throw new EPackageEvolutionFactoryException(e);
			}
		}

		@Override
		public String extractPackageId(URI ecoreFileURI) throws EPackageEvolutionFactoryException {
			URI ns = URI.createURI(getNsURI(ecoreFileURI));
			return ns.segment(ns.segmentCount() - 2);
		}

		@Override
		public String extractNsURISchemeAndHostName(URI ecoreFileURI) throws EPackageEvolutionFactoryException {
			URI ns = URI.createURI(getNsURI(ecoreFileURI));
			return ns.scheme() + "://" + ns.host();
		}
	}
}
