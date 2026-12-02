package info.openrocket.swing.gui.plot.analysis;

import info.openrocket.core.document.Simulation;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;

/**
 * One flight shown in the flight analysis window. A live run follows its simulation, so it shows new results as
 * soon as the simulation runs again. A snapshot keeps the results it was frozen with.
 */
final class FlightRun {
	private final Simulation simulation;
	private final Rocket frozenRocket;
	private final FlightData frozenData;
	private final String snapshotName;
	private final String snapshotDetail;
	private final int styleIndex;


	private FlightRun(Simulation simulation, FlightData frozenData, String snapshotName, String snapshotDetail,
			int styleIndex, Rocket frozenRocket) {
		this.frozenRocket = frozenRocket;
		this.simulation = simulation;
		this.frozenData = frozenData;
		this.snapshotName = snapshotName;
		this.snapshotDetail = snapshotDetail;
		this.styleIndex = styleIndex;
	}

	static FlightRun live(Simulation simulation, int styleIndex) {
		return new FlightRun(simulation, null, null, null, styleIndex, null);
	}

	static FlightRun snapshot(String name, String detail, FlightData data, int styleIndex, Rocket rocket) {
		return new FlightRun(null, data, name, detail, styleIndex, rocket);
	}

	Rocket copyRocket() {
		Rocket rocket = (isSnapshot() ? frozenRocket : simulation.getRocket()).copyWithOriginalID();
		if (!isSnapshot()) {
			rocket.setSelectedConfiguration(simulation.getFlightConfigurationId());
		}
		return rocket;
	}

	/** The simulation a live run follows, or null for a snapshot. */
	public Simulation getSimulation() {
		return simulation;
	}

	public boolean isSnapshot() {
		return simulation == null;
	}

	public String getName() {
		return isSnapshot() ? snapshotName : simulation.getName();
	}

	/** The flight configuration name for a live run, or when a snapshot was frozen. */
	public String getDetail() {
		if (isSnapshot()) {
			return snapshotDetail;
		}
		FlightConfiguration config = simulation.getActiveConfiguration();
		return config == null ? "" : config.getName();
	}

	/** The current results, or null if the simulation has not run. */
	public FlightData getData() {
		return isSnapshot() ? frozenData : simulation.getSimulatedData();
	}

	/** The main (sustainer) branch of the results, or null if there are none. */
	public FlightDataBranch getBranch() {
		FlightData data = getData();
		if (data == null || data.getBranchCount() == 0) {
			return null;
		}
		FlightDataBranch branch = data.getBranch(0);
		return branch.getLength() == 0 || branch.getView(FlightDataType.TYPE_TIME) == null
				? null : branch;
	}

	/** Index into the line style and colour sequences. It stays the same while the run is pinned. */
	public int getStyleIndex() {
		return styleIndex;
	}

}
