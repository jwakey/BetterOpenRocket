package info.openrocket.swing.gui.dialogs.motor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.motor.ThrustCurveMotor;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.theme.UITheme;

class MotorCatalogueCharts extends JPanel {
	private static final Translator trans = Application.getTranslator();

	MotorCatalogueCharts(OpenRocketDocument document, Motor selected, Motor installed) {
		super(new GridLayout(2, 1, 0, 6));
		var curves = new XYSeriesCollection();
		addCurve(curves, "MotorPicker.Installed", installed);
		if (installed != selected) addCurve(curves, "MotorPicker.Selected", selected);
		var thrust = ChartFactory.createXYLineChart(trans.get("MotorPicker.Curves"),
				axis("FlightDataType.TYPE_TIME", UnitGroup.UNITS_SHORT_TIME),
				axis("FlightDataType.TYPE_THRUST_FORCE", UnitGroup.UNITS_FORCE), curves);
		var lines = new XYLineAndShapeRenderer(true, false);
		lines.setSeriesPaint(0, UITheme.getColor(UITheme.Keys.MONTE_CARLO_HISTOGRAM, new Color(0x0072B2)));
		lines.setSeriesPaint(1, UITheme.getColor(UITheme.Keys.MONTE_CARLO_NOMINAL, new Color(0xCC7900)));
		lines.setSeriesStroke(0, new BasicStroke(3));
		lines.setSeriesStroke(1, new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{6, 4}, 0));
		thrust.getXYPlot().setRenderer(lines);
		addChart(thrust);

		var flights = new XYSeries(trans.get("MotorPicker.Saved"), false, true);
		List<String> names = new ArrayList<>();
		for (var sim : document.getSimulations()) {
			var data = sim.getSimulatedData();
			if (data == null || !Simulation.isStatusUpToDate(sim.getStatus())
					|| !Double.isFinite(data.getMaxAltitude()) || !Double.isFinite(data.getLaunchRodVelocity())) continue;
			flights.add(UnitGroup.UNITS_DISTANCE.getDefaultUnit().toUnit(data.getMaxAltitude()),
					UnitGroup.UNITS_VELOCITY.getDefaultUnit().toUnit(data.getLaunchRodVelocity()));
			names.add(sim.getName() + " — " + document.getRocket().getFlightConfiguration(sim.getId()).getName());
		}
		var scatter = ChartFactory.createScatterPlot(trans.get("MotorPicker.Saved"),
				axis("RocketInfo.Apogee", UnitGroup.UNITS_DISTANCE), axis("FlightStrip.RailExit", UnitGroup.UNITS_VELOCITY),
				new XYSeriesCollection(flights));
		scatter.removeLegend();
		scatter.getXYPlot().setNoDataMessage(trans.get("MotorPicker.NoSaved"));
		var points = new XYLineAndShapeRenderer(false, true);
		points.setSeriesPaint(0, UITheme.getColor(UITheme.Keys.MONTE_CARLO_HISTOGRAM, new Color(0x0072B2)));
		points.setDefaultToolTipGenerator((dataset, series, item) -> names.get(item));
		scatter.getXYPlot().setRenderer(points);
		addChart(scatter);
	}

	private static void addCurve(XYSeriesCollection curves, String role, Motor motor) {
		if (!(motor instanceof ThrustCurveMotor measured)) return;
		var series = new XYSeries(trans.get(role) + " " + motor.getMotorName(), false, true);
		double[] time = measured.getTimePoints();
		double[] thrust = measured.getThrustPoints();
		for (int i = 0; i < time.length; i++) {
			series.add(UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().toUnit(time[i]),
					UnitGroup.UNITS_FORCE.getDefaultUnit().toUnit(thrust[i]));
		}
		curves.addSeries(series);
	}

	private static String axis(String key, UnitGroup units) {
		return trans.get(key).replaceFirst(":\\s*$", "") + " (" + units.getDefaultUnit().getUnit() + ")";
	}

	private void addChart(JFreeChart chart) {
		var text = UITheme.getColor(UITheme.Keys.TEXT, getForeground());
		chart.setBackgroundPaint(getBackground());
		chart.getTitle().setPaint(text);
		if (chart.getLegend() != null) {
			chart.getLegend().setBackgroundPaint(getBackground());
			chart.getLegend().setItemPaint(text);
		}
		var plot = chart.getXYPlot();
		plot.setBackgroundPaint(UITheme.getColor(UITheme.Keys.MONTE_CARLO_PLOT_BACKGROUND, getBackground()));
		plot.setDomainGridlinePaint(UITheme.getColor(UITheme.Keys.MONTE_CARLO_GRID, Color.LIGHT_GRAY));
		plot.setRangeGridlinePaint(UITheme.getColor(UITheme.Keys.MONTE_CARLO_GRID, Color.LIGHT_GRAY));
		plot.setNoDataMessagePaint(text);
		for (var axis : List.of(plot.getDomainAxis(), plot.getRangeAxis())) {
			axis.setLabelPaint(text);
			axis.setTickLabelPaint(text);
		}
		var panel = new ChartPanel(chart);
		panel.setPreferredSize(new Dimension(480, 220));
		panel.setMinimumSize(new Dimension(0, 0));
		add(panel);
	}
}
