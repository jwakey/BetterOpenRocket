package info.openrocket.swing.gui.scalefigure;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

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
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.SimulationOptions;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.ModID;
import net.miginfocom.swing.MigLayout;

/** Summary of the selected flight, using the same simulation as the design view. */
class FlightResultsStrip extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private enum Metric {
		APOGEE("RocketInfo.Apogee", UnitGroup.UNITS_DISTANCE, FlightData::getMaxAltitude),
		RAIL_EXIT("FlightStrip.RailExit", UnitGroup.UNITS_VELOCITY, FlightData::getLaunchRodVelocity),
		SPEED("RocketInfo.Maxvelocity", UnitGroup.UNITS_VELOCITY, FlightData::getMaxVelocity),
		MACH("FlightStrip.MaxMach", UnitGroup.UNITS_COEFFICIENT, FlightData::getMaxMachNumber),
		ACCELERATION("RocketInfo.Maxacceleration", UnitGroup.UNITS_ACCELERATION, FlightData::getMaxAcceleration),
		OPTIMUM_DELAY("FlightStrip.OptimumDelay", UnitGroup.UNITS_SHORT_TIME, FlightData::getOptimumDelay),
		LANDING("FlightStrip.LandingSpeed", UnitGroup.UNITS_VELOCITY, FlightData::getGroundHitVelocity);

		final String label;
		final UnitGroup units;
		final ToDoubleFunction<FlightData> value;

		Metric(String label, UnitGroup units, ToDoubleFunction<FlightData> value) {
			this.label = label;
			this.units = units;
			this.value = value;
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
		}
		add(new JLabel(trans.get("ComponentAnalysisGeneralTab.TabStability")), "cell 2 0");
		add(stability, "cell 2 1");
		add(stabilityDelta, "cell 2 2");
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
			if (current != null) {
				current.flight.put(metric, number);
			}
		}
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
