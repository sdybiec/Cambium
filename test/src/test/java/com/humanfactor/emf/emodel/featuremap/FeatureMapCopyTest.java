package com.humanfactor.emf.emodel.featuremap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.FeatureMap;
import org.eclipse.emf.ecore.util.FeatureMapUtil;
import org.junit.Test;

import com.humanfactor.emf.emodel.upgrade.copier.ValueCarryPolicy;
import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;
import com.humanfactor.emf.upgrade.ModelEvolutionException;

/**
 * A step copies the entries of a feature map: those of attributes as well as those of references, in their order,
 * under the target version's features. See {@link NoteEvolution} for what changes between the two versions.
 */
public class FeatureMapCopyTest {

	private final NoteEvolution notes = NoteEvolution.get();

	@Test
	public void attributeAndReferenceEntriesKeepTheirOrder() {
		EObject note = notes.create(NoteEvolution.OLD, "Note");
		EObject child = notes.create(NoteEvolution.OLD, "Note");
		child.eSet(feature(child, "title"), "child");
		add(note, "log", "comment", "first");
		add(note, "log", "children", child);
		add(note, "log", "comment", "second");
		add(note, "log", "see", child);
		add(note, "log", "comment", "third");

		NoteEvolution.Copier copier = notes.copier();
		EObject copy = copy(copier, note);

		EObject childCopy = copier.get(child);
		assertEquals("child", childCopy.eGet(feature(childCopy, "title")));
		assertSame(copy, childCopy.eContainer());
		assertEquals(List.of("remark", "first", "subnotes", childCopy, "remark", "second", "see", childCopy, "remark",
				"third"), entries(copy, "log"));
		assertEquals(List.of("first", "second", "third"), copy.eGet(feature(copy, "remark")));
		assertEquals(0, copier.checkValuesCarried().size());
	}

	@Test
	public void anEnumerationEntryGetsTheTargetVersionsLiteral() {
		EObject note = notes.create(NoteEvolution.OLD, "Note");
		add(note, "log", "level", level(note, "HIGH"));
		EObject copy = copy(notes.copier(), note);
		assertEquals(List.of("level", level(copy, "HIGH")), entries(copy, "log"));
	}

	@Test
	public void mixedContentKeepsItsText() {
		EObject note = notes.create(NoteEvolution.OLD, "Text");
		FeatureMap mixed = (FeatureMap) note.eGet(feature(note, "mixed"));
		FeatureMapUtil.addText(mixed, "some ");
		mixed.add(feature(note, "bold"), "strong");
		FeatureMapUtil.addText(mixed, " words");
		FeatureMapUtil.addComment(mixed, "why");

		NoteEvolution.Copier copier = notes.copier();
		EObject copy = copy(copier, note);

		assertEquals(List.of("text", "some ", "bold", "strong", "text", " words", "comment", "why"),
				entries(copy, "mixed"));
		assertEquals(0, copier.getErrors().size());
		assertEquals(0, copier.checkValuesCarried().size());
	}

	@Test
	public void anEntryOrMapWithoutATargetIsLeftOutAndReported() {
		EObject note = notes.create(NoteEvolution.OLD, "Note");
		add(note, "log", "comment", "kept");
		add(note, "log", "hint", "dropped");
		add(note, "drafts", "draft", "dropped too");

		NoteEvolution.Copier copier = notes.copier();
		EObject copy = copy(copier, note);

		assertEquals(List.of("remark", "kept"), entries(copy, "log"));
		List<ValueLoss> losses = copier.checkValuesCarried();
		assertEquals(losses.toString(), 2, losses.size());
		assertEquals("log", losses.get(0).getFeature());
		assertEquals(ValueLoss.Kind.PARTLY_CARRIED, losses.get(0).getKind());
		assertEquals("drafts", losses.get(1).getFeature());
		assertEquals(ValueLoss.Kind.NO_TARGET_FEATURE, losses.get(1).getKind());
		try {
			copier.checkValuesCarried(ValueCarryPolicy.STRICT, "the step");
			fail("STRICT fails the step");
		} catch (ModelEvolutionException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("Note.log"));
		}
	}

	@Test
	public void anEntryThatTheStepHandlesIsNoLoss() {
		EObject note = notes.create(NoteEvolution.OLD, "Note");
		add(note, "log", "comment", "kept");
		add(note, "log", "hint", "dropped on purpose");
		NoteEvolution.Copier copier = notes.copier();
		copier.handles("Note", "hint");
		copy(copier, note);
		assertEquals(0, copier.checkValuesCarried().size());
	}

	@Test
	public void anEntryWhoseTypeChangedIsLeftOutWithAWarning() {
		EObject note = notes.create(NoteEvolution.OLD, "Note");
		add(note, "log", "count", 7);
		add(note, "log", "count", 8);

		NoteEvolution.Copier copier = notes.copier();
		EObject copy = copy(copier, note);

		assertEquals(List.of(), entries(copy, "log"));
		assertEquals(1, copier.getWarnings().stream().filter(p -> p.getMessage().contains("'count'")).count());
		assertEquals(ValueLoss.Kind.NOT_CARRIED, copier.checkValuesCarried().get(0).getKind());
	}

	private static EObject copy(NoteEvolution.Copier copier, EObject source) {
		EObject copy = copier.copy(source);
		copier.copyReferences();
		return copy;
	}

	private static void add(EObject object, String map, String entry, Object value) {
		((FeatureMap) object.eGet(feature(object, map))).add(feature(object, entry), value);
	}

	private static EStructuralFeature feature(EObject object, String name) {
		EStructuralFeature feature = object.eClass().getEStructuralFeature(name);
		assertNotNull(object.eClass().getName() + "." + name, feature);
		return feature;
	}

	private static Object level(EObject note, String literal) {
		return EcoreUtil.createFromString((EEnum) feature(note, "level").getEType(), literal);
	}

	/** The entries of a feature map, as feature name, value, feature name, value. */
	private static List<Object> entries(EObject object, String map) {
		List<Object> entries = new ArrayList<Object>();
		for (FeatureMap.Entry entry : (FeatureMap) object.eGet(feature(object, map))) {
			entries.add(entry.getEStructuralFeature().getName());
			entries.add(entry.getValue());
		}
		return entries;
	}
}
