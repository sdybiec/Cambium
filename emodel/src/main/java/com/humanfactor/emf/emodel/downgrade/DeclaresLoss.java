package com.humanfactor.emf.emodel.downgrade;

import java.util.List;

/**
 * Implemented by an inverse step that knows, before reading any model, what it cannot carry back: say, that the
 * older version has no feature for {@code Book.isbn13}. {@link ModelDowngrader#plan} shows these lines, so an
 * operator learns what a downgrade can lose without running it. They are information only: what a downgrade
 * refuses or reports is the loss it measures on the model's data.
 */
public interface DeclaresLoss {

	/** One line per value this step can drop, such as {@code "Book.isbn13: 2.2.0 has no feature for it"}. */
	List<String> declaredLoss();
}
