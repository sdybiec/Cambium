package com.humanfactor.emf.tools.maven.manifest;

/** A facade shaped like the examples' hand-written ones: an instance's {@code getEvolution()}. */
public final class HandWrittenUpgrade {
	public FakeEvolution getEvolution() {
		return new FakeEvolution("HandWritten");
	}
}
