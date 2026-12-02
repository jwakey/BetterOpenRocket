package info.openrocket.swing.gui.plot.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

import info.openrocket.core.document.Simulation;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.LineStyle;
import info.openrocket.core.util.MathUtil;

/**
 * Pinned runs, plot presets and time-series queries for a flight analysis window.
 */
final class FlightAnalysisModel {

	/** How far past the latest apogee an ascent view reaches, as a fraction of the time to apogee. */
	private static final double ASCENT_MARGIN = 0.08;

	/** Starting stacks of plots. Each row is one plot; the rows share the time axis. */
	public enum Preset {
		ASCENT("FlightAnalysis.Preset.Ascent", true,
				List.of(FlightDataType.TYPE_ALTITUDE),
				List.of(FlightDataType.TYPE_VELOCITY_TOTAL, FlightDataType.TYPE_MACH_NUMBER),
				List.of(FlightDataType.TYPE_ACCELERATION_TOTAL),
				List.of(FlightDataType.TYPE_STABILITY)),
		WHOLE_FLIGHT("FlightAnalysis.Preset.WholeFlight", false,
				List.of(FlightDataType.TYPE_ALTITUDE),
				List.of(FlightDataType.TYPE_VELOCITY_TOTAL),
				List.of(FlightDataType.TYPE_ACCELERATION_TOTAL),
				List.of(FlightDataType.TYPE_POSITION_XY)),
		STABILITY("FlightAnalysis.Preset.Stability", true,
				List.of(FlightDataType.TYPE_STABILITY),
				List.of(FlightDataType.TYPE_CG_LOCATION, FlightDataType.TYPE_CP_LOCATION),
				List.of(FlightDataType.TYPE_AOA)),
		DRAG("FlightAnalysis.Preset.Drag", true,
				List.of(FlightDataType.TYPE_DRAG_COEFF),
				List.of(FlightDataType.TYPE_MACH_NUMBER),
				List.of(FlightDataType.TYPE_DRAG_FORCE)),
		ROLL("FlightAnalysis.Preset.Roll", true,
				List.of(FlightDataType.TYPE_ROLL_RATE),
				List.of(FlightDataType.TYPE_ROLL_MOMENT_COEFF, FlightDataType.TYPE_ROLL_FORCING_COEFF,
						FlightDataType.TYPE_ROLL_DAMPING_COEFF));

		private final String key;
		private final boolean ascent;
		private final List<List<FlightDataType>> rows;

		@SafeVarargs
		Preset(String key, boolean ascent, List<FlightDataType>... rows) {
			this.key = key;
			this.ascent = ascent;
			this.rows = List.of(rows);
		}

		@Override
		public String toString() {
			return Application.getTranslator().get(key);
		}

		public boolean isAscent() {
			return ascent;
		}

		public List<List<FlightDataType>> getRows() {
			return rows;
		}
	}

	private final List<FlightRun> runs = new ArrayList<>();
	private final List<List<FlightDataType>> plots = new ArrayList<>();
	private Preset preset;
	private boolean ascentView;
	private int nextStyleIndex;

	public FlightAnalysisModel() {
		applyPreset(Preset.ASCENT);
	}

	public List<FlightRun> getRuns() {
		return Collections.unmodifiableList(runs);
	}

	/** The runs that have results, in pin order. */
	public List<FlightRun> getVisibleRuns() {
		List<FlightRun> visible = new ArrayList<>();
		for (FlightRun run : runs) {
			if (run.getBranch() != null) {
				visible.add(run);
			}
		}
		return visible;
	}

	/** Pin a simulation as a live run. Pinning it again selects the existing run. */
	public FlightRun pin(Simulation simulation) {
		for (FlightRun run : runs) {
			if (run.getSimulation() == simulation) {
				return run;
			}
		}
		FlightRun run = FlightRun.live(simulation, nextStyleIndex++);
		runs.add(run);
		return run;
	}

	FlightRun freeze(FlightRun run, String name) {
		FlightData data = run.getData();
		if (run.getBranch() == null) {
			throw new IllegalArgumentException("A flight trace is required");
		}
		FlightRun snapshot = FlightRun.snapshot(name, run.getDetail(), data.clone(), nextStyleIndex++, run.copyRocket());
		runs.add(snapshot);
		return snapshot;
	}

	void remove(FlightRun run) {
		runs.remove(run);
	}

	void retainSimulations(List<Simulation> simulations) {
		runs.removeIf(run -> !run.isSnapshot() && simulations.stream().noneMatch(sim -> sim == run.getSimulation()));
	}

	List<FlightDataType> variables() {
		TreeSet<FlightDataType> types = new TreeSet<>();
		for (FlightRun run : getVisibleRuns()) {
			types.addAll(Arrays.asList(run.getBranch().getTypes()));
		}
		return List.copyOf(types);
	}

	/** Interpolate between recorded samples only. Missing data and times outside a branch stay unavailable. */
	static double valueAt(FlightDataBranch branch, FlightDataType type, double time) {
		List<Double> times = branch.getView(FlightDataType.TYPE_TIME);
		List<Double> values = branch.getView(type);
		if (times == null || values == null || !Double.isFinite(time)) {
			return Double.NaN;
		}
		int index = Collections.binarySearch(times, time);
		if (index >= 0) {
			return values.get(index);
		}
		int after = -index - 1;
		if (after == 0 || after >= times.size()) {
			return Double.NaN;
		}
		double fraction = (time - times.get(after - 1)) / (times.get(after) - times.get(after - 1));
		return MathUtil.interpolate(values.get(after - 1), values.get(after), fraction);
	}

	record Event(FlightRun run, FlightEvent event) {}

	List<Event> events(double end) {
		List<Event> events = new ArrayList<>();
		for (FlightRun run : getVisibleRuns()) {
			for (FlightEvent event : run.getBranch().getEvents()) {
				if (event.getType() != FlightEvent.Type.ALTITUDE && event.getTime() >= 0 && event.getTime() <= end) {
					events.add(new Event(run, event));
				}
			}
		}
		events.sort(Comparator.comparingDouble(item -> item.event().getTime()));
		return events;
	}

	void addVariable(int row, FlightDataType type) {
		if (row == -1) {
			plots.add(new ArrayList<>(List.of(type)));
		} else if (!plots.get(row).contains(type)) {
			plots.get(row).add(type);
		} else {
			return;
		}
		preset = null;
	}

	/** The line style of a run. Runs differ by line style as well as colour so colour is never the only cue. */
	public static LineStyle lineStyle(int styleIndex) {
		LineStyle[] styles = LineStyle.values();
		return styles[styleIndex % styles.length];
	}

	//// Plot stack

	/** The plots from top to bottom, each a list of the variables it shows. */
	public List<List<FlightDataType>> getPlots() {
		List<List<FlightDataType>> copy = new ArrayList<>();
		for (List<FlightDataType> row : plots) {
			copy.add(List.copyOf(row));
		}
		return copy;
	}

	/** The preset the stack still matches, or null after the stack was edited. */
	public Preset getPreset() {
		return preset;
	}

	public void applyPreset(Preset preset) {
		plots.clear();
		for (List<FlightDataType> row : preset.getRows()) {
			plots.add(new ArrayList<>(row));
		}
		this.preset = preset;
		this.ascentView = preset.isAscent();
	}

	//// Time axis

	/**
	 * The time range the plots show, in seconds: from zero to the end of the longest visible run, or a little past
	 * the latest apogee for an ascent view.
	 */
	public double[] getViewRange() {
		double end = 0;
		double fullEnd = 0;
		for (FlightRun run : getVisibleRuns()) {
			FlightDataBranch branch = run.getBranch();
			double last = branch.getLast(FlightDataType.TYPE_TIME);
			if (!Double.isFinite(last)) {
				continue;
			}
			fullEnd = Math.max(fullEnd, last);
			FlightEvent apogee = branch.getFirstEvent(FlightEvent.Type.APOGEE);
			if (ascentView && apogee != null) {
				end = Math.max(end, Math.min(last, apogee.getTime() * (1 + ASCENT_MARGIN)));
			} else {
				end = Math.max(end, last);
			}
		}
		if (!(end > 0)) {
			end = fullEnd > 0 ? fullEnd : 1;
		}
		return new double[] { 0, end };
	}
}
