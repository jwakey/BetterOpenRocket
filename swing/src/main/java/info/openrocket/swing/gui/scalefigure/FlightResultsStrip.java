package info.openrocket.swing.gui.scalefigure;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

import javax.swing.BorderFactory;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.simulation.SimulationOptions;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.ModID;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.util.Icons;
import net.miginfocom.swing.MigLayout;

/** Summary of the selected flight, using the same simulation as the design view. */
class FlightResultsStrip extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private enum Metric {
		APOGEE("RocketInfo.Apogee", UnitGroup.UNITS_DISTANCE, FlightData::getMaxAltitude),
		MIN_STABILITY("FlightStrip.MinStability", UnitGroup.UNITS_STABILITY_CALIBERS,
				data -> stabilityInFlight(data, true)),
		MAX_STABILITY("FlightStrip.MaxStability", UnitGroup.UNITS_STABILITY_CALIBERS,
				data -> stabilityInFlight(data, false)),
		RAIL_EXIT("FlightStrip.RailExit", UnitGroup.UNITS_VELOCITY, FlightData::getLaunchRodVelocity),
		SPEED("RocketInfo.Maxvelocity", UnitGroup.UNITS_VELOCITY, FlightData::getMaxVelocity),
		MACH("FlightStrip.MaxMach", UnitGroup.UNITS_COEFFICIENT, FlightData::getMaxMachNumber),
		ACCELERATION("RocketInfo.Maxacceleration", UnitGroup.UNITS_ACCELERATION, FlightData::getMaxAcceleration),
		OPTIMUM_DELAY("FlightStrip.OptimumDelay", UnitGroup.UNITS_SHORT_TIME, FlightData::getOptimumDelay),
		LANDING("FlightStrip.LandingSpeed", UnitGroup.UNITS_VELOCITY, FlightData::getGroundHitVelocity),
		DRIFT("FlightStrip.LandingDrift", UnitGroup.UNITS_DISTANCE, FlightResultsStrip::landingDrift);

		final String label;
		final UnitGroup units;
		final ToDoubleFunction<FlightData> value;

		Metric(String label, UnitGroup units, ToDoubleFunction<FlightData> value) {
			this.label = label;
			this.units = units;
			this.value = value;
		}
	}

	/** A user limit that a flight can break. */
	enum Limit {
		RAIL_EXIT(Metric.RAIL_EXIT, true, "FlightStrip.Limit.AtLeast", "FlightStrip.Warn.RailExit"),
		MIN_STABILITY(Metric.MIN_STABILITY, true, "FlightStrip.Limit.AtLeast", "FlightStrip.Warn.MinStability"),
		MAX_STABILITY(Metric.MAX_STABILITY, false, "FlightStrip.Limit.AtMost", "FlightStrip.Warn.MaxStability"),
		LANDING(Metric.LANDING, false, "FlightStrip.Limit.AtMost", "FlightStrip.Warn.Landing"),
		CEILING(Metric.APOGEE, false, "FlightStrip.Limit.Ceiling", "FlightStrip.Warn.Ceiling");

		final Metric metric;
		final boolean lower;
		final String limitText;
		final String warningText;

		Limit(Metric metric, boolean lower, String limitText, String warningText) {
			this.metric = metric;
			this.lower = lower;
			this.limitText = limitText;
			this.warningText = warningText;
		}

		/** Whether the value breaks the limit. Zero or unknown limits and unknown values never do. */
		boolean isBrokenBy(double value, double limit) {
			if (!(limit > 0) || !Double.isFinite(value)) {
				return false;
			}
			// Compare as displayed, so a value shown equal to the limit passes
			String shownValue = metric.units.toStringUnit(value);
			String shownLimit = metric.units.toStringUnit(limit);
			if (shownValue.equals(shownLimit)) {
				return false;
			}
			return lower ? value < limit : value > limit;
		}
	}

	private final JLabel configuration = new JLabel();
	private final JLabel status = new JLabel();
	private final EnumMap<Metric, JLabel> values = new EnumMap<>(Metric.class);

	record DisplayConditions(double mach, double aoa, double roll, double theta) {}

	private static class Sample {
		double stability;
		DisplayConditions display;
		final EnumMap<Metric, Double> flight = new EnumMap<>(Metric.class);
		int simulation;
		SimulationOptions options;
		Edit edit;
	}

	private static class Edit {
		final ModID before;
		final String configuration;
		final String description;
		double stability = Double.NaN;
		double apogee = Double.NaN;

		Edit(ModID before, String configuration, String description) {
			this.before = before;
			this.configuration = configuration;
			this.description = description;
		}
	}

	private final Map<ModID, Sample> samples = new HashMap<>();
	private final List<Edit> edits = new ArrayList<>();
	private final HistoryModel historyModel = new HistoryModel();
	private final JTable historyTable = new JTable(historyModel);
	private final JLabel stability = new JLabel();
	private final JLabel stabilityDelta = new JLabel();
	private final EnumMap<Metric, JLabel> deltas = new EnumMap<>(Metric.class);
	private final JButton history = new JButton(trans.get("FlightStrip.History"));
	private final JLabel delay = new JLabel();
	private final JLabel delayAdvice = new JLabel();
	private double ejectionDelay = Double.NaN;
	private final EnumMap<Limit, Double> limits = new EnumMap<>(Limit.class);
	private final EnumMap<Metric, JLabel> limitLabels = new EnumMap<>(Metric.class);
	private final EnumMap<Metric, Double> shown = new EnumMap<>(Metric.class);
	private final JPanel warnings = new JPanel(new MigLayout("ins 0, gapx rel, hidemode 3"));
	private Consumer<Limit> limitAction = limit -> { };
	private double optimumDelay = Double.NaN;
	private FlightConfigurationId config;
	private ModID revision;
	private Sample current;
	private boolean recording;
	private Simulation lastSimulation;
	private int simulationNumber;

	FlightResultsStrip() {
		super(new MigLayout("insets 2 6 2 6, gapx unrel, gapy 0"));
		add(configuration, "cell 0 0");
		add(status, "cell 0 1");
		add(history, "cell 0 2");
		history.setEnabled(false);
		history.addActionListener(event -> showHistory());
		for (Metric metric : Metric.values()) {
			int column = metric == Metric.APOGEE ? 1 : metric.ordinal() + 2;
			JLabel title = new JLabel(trans.get(metric.label));
			JLabel value = new JLabel();
			title.setLabelFor(value);
			values.put(metric, value);
			add(title, "cell " + column + " 0");
			add(value, "cell " + column + " 1");
			JLabel delta = new JLabel();
			deltas.put(metric, delta);
			add(delta, "cell " + column + " 2");
			JLabel limit = new JLabel();
			limit.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
			limitLabels.put(metric, limit);
			add(limit, "cell " + column + " 3");
		}
		add(warnings, "cell 0 4, spanx, growx");
		warnings.setVisible(false);
		add(new JLabel(trans.get("ComponentAnalysisGeneralTab.TabStability")), "cell 2 0");
		add(stability, "cell 2 1");
		add(stabilityDelta, "cell 2 2");

		int column = Metric.values().length + 2;
		JLabel delayTitle = new JLabel(trans.get("FlightStrip.EjectionDelay"));
		delayTitle.setLabelFor(delay);
		add(delayTitle, "cell " + column + " 0");
		add(delay, "cell " + column + " 1");
		add(delayAdvice, "cell " + column + " 2");
		updateDelay();
	}

	/**
	 * Lowest or highest stability in calibers between leaving the launch guide and apogee, while the rocket flies
	 * at least as fast as it left the guide, or NaN if the flight has no stored data points. Near apogee the speed
	 * drops towards zero and the angle of attack grows, so the margin there says nothing about the flight.
	 */
	static double stabilityInFlight(FlightData data, boolean lowest) {
		if (data.getBranchCount() == 0) {
			return Double.NaN;
		}
		FlightDataBranch branch = data.getBranch(0);
		List<Double> times = branch.get(FlightDataType.TYPE_TIME);
		List<Double> margins = branch.get(FlightDataType.TYPE_STABILITY);
		List<Double> speeds = branch.get(FlightDataType.TYPE_VELOCITY_TOTAL);
		double guideSpeed = data.getLaunchRodVelocity();
		if (times == null || margins == null) {
			return Double.NaN;
		}
		FlightEvent start = branch.getFirstEvent(FlightEvent.Type.LAUNCHROD);
		FlightEvent end = branch.getFirstEvent(FlightEvent.Type.APOGEE);
		double from = start == null ? Double.NEGATIVE_INFINITY : start.getTime();
		double to = end == null ? Double.POSITIVE_INFINITY : end.getTime();
		double result = Double.NaN;
		for (int i = 0; i < Math.min(times.size(), margins.size()); i++) {
			double time = times.get(i);
			double margin = margins.get(i);
			if (time < from || time > to || !Double.isFinite(margin)) {
				continue;
			}
			if (speeds != null && i < speeds.size() && Double.isFinite(guideSpeed) && speeds.get(i) < guideSpeed) {
				continue;
			}
			if (Double.isNaN(result) || (lowest ? margin < result : margin > result)) {
				result = margin;
			}
		}
		return result;
	}

	/** Horizontal distance from the launch point at landing, or NaN if the flight has no stored data points. */
	static double landingDrift(FlightData data) {
		if (data.getBranchCount() == 0) {
			return Double.NaN;
		}
		return data.getBranch(0).getLast(FlightDataType.TYPE_POSITION_XY);
	}

	/**
	 * Set the limits to check flights against. Missing, zero or negative limits are off.
	 */
	void setLimits(Map<Limit, Double> values) {
		limits.clear();
		limits.putAll(values);
		updateLimits();
	}

	/** Set what happens when the user clicks the warning for a broken limit. */
	void setLimitAction(Consumer<Limit> action) {
		limitAction = action;
	}

	/** Returns the limits that the shown flight breaks, in display order. */
	List<Limit> brokenLimits() {
		List<Limit> broken = new ArrayList<>();
		for (Limit limit : Limit.values()) {
			if (limit.isBrokenBy(shown.getOrDefault(limit.metric, Double.NaN), limits.getOrDefault(limit, 0.0))) {
				broken.add(limit);
			}
		}
		return broken;
	}

	private void updateLimits() {
		for (JLabel label : limitLabels.values()) {
			label.setText("");
		}
		for (Limit limit : Limit.values()) {
			double value = limits.getOrDefault(limit, 0.0);
			if (value > 0) {
				limitLabels.get(limit.metric).setText(String.format(trans.get(limit.limitText),
						limit.metric.units.toStringUnit(value)));
			}
		}

		warnings.removeAll();
		for (Limit limit : brokenLimits()) {
			JButton chip = new JButton(String.format(trans.get(limit.warningText),
					limit.metric.units.toStringUnit(shown.get(limit.metric)),
					limit.metric.units.toStringUnit(limits.get(limit))));
			chip.setIcon(Icons.WARNING_NORMAL);
			chip.setToolTipText(trans.get("FlightStrip.Warn.ttip"));
			chip.setBorder(BorderFactory.createCompoundBorder(
					BorderFactory.createLineBorder(UITheme.getColor(UITheme.Keys.WARNING), 1, true),
					BorderFactory.createEmptyBorder(1, 6, 1, 8)));
			chip.setContentAreaFilled(false);
			chip.addActionListener(event -> limitAction.accept(limit));
			warnings.add(chip);
		}
		warnings.setVisible(warnings.getComponentCount() > 0);
		revalidate();
		repaint();
	}

	/**
	 * Set the ejection delay configured for the selected flight's last-burning motor, or NaN if it has none.
	 * {@link Motor#PLUGGED_DELAY} means the motor is plugged.
	 */
	void setEjectionDelay(double delay) {
		ejectionDelay = delay;
		updateDelay();
	}

	private void updateDelay() {
		if (Double.isNaN(ejectionDelay)) {
			delay.setText(trans.get("RocketInfo.apogeeValue"));
			delayAdvice.setText("");
			return;
		}
		if (ejectionDelay == Motor.PLUGGED_DELAY) {
			delay.setText(trans.get("TCMotorSelPan.delayBox.Plugged"));
			delayAdvice.setText("");
			return;
		}
		delay.setText(UnitGroup.UNITS_SHORT_TIME.toStringUnit(ejectionDelay));
		if (!Double.isFinite(optimumDelay)) {
			delayAdvice.setText("");
			return;
		}
		String difference = UnitGroup.UNITS_SHORT_TIME.toStringUnit(Math.abs(ejectionDelay - optimumDelay));
		if (difference.equals(UnitGroup.UNITS_SHORT_TIME.toStringUnit(0))) {
			delayAdvice.setText(trans.get("FlightStrip.DelayAtOptimum"));
		} else if (ejectionDelay < optimumDelay) {
			delayAdvice.setText(String.format(trans.get("FlightStrip.DelayEarly"), difference));
		} else {
			delayAdvice.setText(String.format(trans.get("FlightStrip.DelayLate"), difference));
		}
	}

	boolean observeDesign(OpenRocketDocument document, double margin, DisplayConditions display) {
		var selected = document.getSelectedConfiguration();
		if (!selected.getId().equals(config)) {
			config = selected.getId();
			samples.clear();
			revision = null;
			current = null;
		}
		ModID next = document.getRocket().getModID();
		boolean changed = next != revision;
		if (changed) {
			Sample previous = current;
			current = samples.get(next);
			// Undo and redo revisit existing samples. Keep the original history entry.
			boolean newRevision = current == null;
			if (newRevision) {
				current = new Sample();
				samples.put(next, current);
				if (previous != null) {
					current.edit = editForRevision(document, previous);
				}
			}
			recording = newRevision;
			revision = next;
		}
		current.stability = margin;
		current.display = display;
		stability.setText(format(UnitGroup.UNITS_STABILITY_CALIBERS, margin));
		updateDeltas();
		return changed;
	}

	private Edit editForRevision(OpenRocketDocument document, Sample previous) {
		ModID before = document.getUndoRocketModID();
		if (before == null || before == document.getRocket().getModID()) {
			return null;
		}
		if (recording && previous.edit != null && previous.edit.before == before) {
			// Successive changes in the same undo group replace the intermediate sample.
			samples.remove(revision);
			return previous.edit;
		}
		String description = document.getUndoDescription();
		Edit edit = new Edit(before, document.getSelectedConfiguration().getName(),
				description == null ? trans.get("FlightStrip.DesignEdit") : description);
		edits.add(edit);
		historyModel.fireTableRowsInserted(0, 0);
		history.setEnabled(true);
		return edit;
	}

	void showResult(String name, String state, FlightData data) {
		showResult(name, state, null, data);
	}

	void showResult(String name, String state, Simulation simulation, FlightData data) {
		configuration.setText(name);
		status.setText(state);
		if (simulation != null && simulation != lastSimulation) {
			lastSimulation = simulation;
			simulationNumber++;
		}
		for (Metric metric : Metric.values()) {
			double number = data == null ? Double.NaN : metric.value.applyAsDouble(data);
			values.get(metric).setText(format(metric.units, number));
			shown.put(metric, number);
			if (current != null) {
				current.flight.put(metric, number);
			}
		}
		optimumDelay = data == null ? Double.NaN : data.getOptimumDelay();
		updateDelay();
		updateLimits();
		if (current != null) {
			current.simulation = simulationNumber;
			SimulationOptions conditions = simulation == null ? null : simulation.getSimulatedConditions();
			if (!Objects.equals(current.options, conditions)) {
				current.options = conditions == null ? null : conditions.clone();
			}
			updateDeltas();
		}
	}

	private void updateDeltas() {
		Edit edit = current.edit;
		Sample before = edit == null ? null : samples.get(edit.before);
		double change = before != null && current.display.equals(before.display)
				? current.stability - before.stability : Double.NaN;
		String margin = delta(UnitGroup.UNITS_STABILITY_CALIBERS, change);
		stabilityDelta.setText(edit == null ? "" : margin);

		boolean comparable = before != null && current.simulation == before.simulation
				&& Objects.equals(current.options, before.options);
		for (Metric metric : Metric.values()) {
			double difference = comparable ? current.flight.getOrDefault(metric, Double.NaN)
					- before.flight.getOrDefault(metric, Double.NaN) : Double.NaN;
			String result = delta(metric.units, difference);
			deltas.get(metric).setText(edit == null ? "" : result);
			if (recording && metric == Metric.APOGEE && edit != null) {
				if (Double.compare(change, edit.stability) != 0 || Double.compare(difference, edit.apogee) != 0) {
					edit.stability = change;
					edit.apogee = difference;
					historyModel.fireTableRowsUpdated(0, 0);
				}
			}
		}
	}

	private static String format(UnitGroup units, double value) {
		return Double.isFinite(value) ? units.toStringUnit(value) : trans.get("RocketInfo.apogeeValue");
	}

	private static String delta(UnitGroup units, double value) {
		return "\u0394 " + (value > 0 ? "+" : "") + format(units, value);
	}

	private void showHistory() {
		JOptionPane.showMessageDialog(this, new JScrollPane(historyTable()), history.getText(), JOptionPane.PLAIN_MESSAGE);
	}

	JTable historyTable() {
		return historyTable;
	}

	private class HistoryModel extends AbstractTableModel {
		private final String[] columns = { trans.get("FlightStrip.DesignEdit"), trans.get("simpanel.col.Configuration"),
				trans.get("ComponentAnalysisGeneralTab.TabStability"), trans.get("RocketInfo.Apogee") };

		@Override
		public int getRowCount() {
			return edits.size();
		}

		@Override
		public int getColumnCount() {
			return columns.length;
		}

		@Override
		public String getColumnName(int column) {
			return columns[column];
		}

		@Override
		public Object getValueAt(int row, int column) {
			Edit edit = edits.get(edits.size() - 1 - row);
			return switch (column) {
				case 0 -> edit.description;
				case 1 -> edit.configuration;
				case 2 -> delta(UnitGroup.UNITS_STABILITY_CALIBERS, edit.stability);
				case 3 -> delta(UnitGroup.UNITS_DISTANCE, edit.apogee);
				default -> throw new IndexOutOfBoundsException(column);
			};
		}
	}
}
