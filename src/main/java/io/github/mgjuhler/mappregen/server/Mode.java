package io.github.mgjuhler.mappregen.server;

/** What a run does: generate ahead and fly, generate only, or fly only. */
public enum Mode {
	BOTH("both"),
	GENERATE("generate"),
	SWEEP("sweep");

	private final String id;

	Mode(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	public boolean generates() {
		return this != SWEEP;
	}

	public boolean sweeps() {
		return this != GENERATE;
	}

	/** @return the mode for a stored id, or null when no run is stored */
	public static Mode fromId(String id) {
		for (Mode m : values()) {
			if (m.id.equals(id)) {
				return m;
			}
		}
		return null;
	}
}
