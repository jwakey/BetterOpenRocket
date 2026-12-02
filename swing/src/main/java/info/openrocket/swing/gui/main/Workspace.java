package info.openrocket.swing.gui.main;

/**
 * The workspaces of the main window. The header's workspace switch shows one at a time; each only rearranges
 * panels of the same document.
 */
public enum Workspace {
	/** Outline, drawing with the live strips, and the inspector */
	DESIGN("Workspace.Design"),
	/** Linked plots of the flight runs */
	FLIGHT("Workspace.Flight"),
	/** Flight configurations matrix, with the motor and recovery tables and the simulation list */
	CONFIGURATIONS("Workspace.Configurations"),
	/** Launch site and landing dispersion */
	SITE("Workspace.Site");

	private final String key;

	Workspace(String key) {
		this.key = key;
	}

	/** Returns the l10n key of the workspace's name. */
	public String getKey() {
		return key;
	}
}
