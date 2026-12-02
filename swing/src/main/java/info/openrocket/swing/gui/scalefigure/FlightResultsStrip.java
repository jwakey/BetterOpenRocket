package info.openrocket.swing.gui.scalefigure;

import java.util.EnumMap;
import java.util.function.ToDoubleFunction;

import javax.swing.JLabel;
import javax.swing.JPanel;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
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

	FlightResultsStrip() {
		super(new MigLayout("insets 2 6 2 6, gapx unrel, gapy 0"));
		add(configuration, "cell 0 0");
		add(status, "cell 0 1");
		for (Metric metric : Metric.values()) {
			int column = metric.ordinal() + 1;
			JLabel title = new JLabel(trans.get(metric.label));
			JLabel value = new JLabel();
			title.setLabelFor(value);
			values.put(metric, value);
			add(title, "cell " + column + " 0");
			add(value, "cell " + column + " 1");
		}
	}

	void showResult(String name, String state, FlightData data) {
		configuration.setText(name);
		status.setText(state);
		for (Metric metric : Metric.values()) {
			double number = data == null ? Double.NaN : metric.value.applyAsDouble(data);
			values.get(metric).setText(Double.isFinite(number) ? metric.units.toStringUnit(number) :
					trans.get("RocketInfo.apogeeValue"));
		}
	}
}
