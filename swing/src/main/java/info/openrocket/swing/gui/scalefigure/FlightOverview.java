package info.openrocket.swing.gui.scalefigure;

import java.util.ArrayList;
import java.util.List;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.util.SwingPreferences;

/** Display values for one configuration, using the same units and limits as the design strip. */
public record FlightOverview(List<String> values, List<String> warnings) {
	public static double minimumStability(FlightData data) {
		return FlightResultsStrip.stabilityInFlight(data, true);
	}

	public static FlightOverview of(FlightData data, SwingPreferences preferences) {
		var metrics = List.of(FlightResultsStrip.Metric.RAIL_EXIT, FlightResultsStrip.Metric.APOGEE,
				FlightResultsStrip.Metric.MACH, FlightResultsStrip.Metric.MIN_STABILITY,
				FlightResultsStrip.Metric.MAX_STABILITY, FlightResultsStrip.Metric.LANDING, FlightResultsStrip.Metric.DRIFT);
		List<String> values = new ArrayList<>();
		List<String> warnings = new ArrayList<>();
		var limits = RocketPanel.flightLimits(preferences);
		for (var metric : metrics) {
			double value = data == null ? Double.NaN : metric.value.applyAsDouble(data);
			String formatted = Double.isFinite(value) ? metric.units.toStringUnit(value)
					: Application.getTranslator().get("RocketInfo.apogeeValue");
			values.add(formatted);
			for (var entry : limits.entrySet()) {
				var limit = entry.getKey();
				if (limit.metric == metric && limit.isBrokenBy(value, entry.getValue())) {
					warnings.add(String.format(Application.getTranslator().get(limit.warningText),
							formatted, metric.units.toStringUnit(entry.getValue())));
				}
			}
		}
		return new FlightOverview(List.copyOf(values), List.copyOf(warnings));
	}
}
