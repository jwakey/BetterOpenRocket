package info.openrocket.swing.gui.plot.analysis;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Stroke;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;
import java.util.List;
import java.util.Collections;
import java.util.Map;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.annotations.XYTitleAnnotation;
import org.jfree.chart.axis.AxisLocation;
import org.jfree.chart.title.TextTitle;
import org.jfree.chart.ui.RectangleAnchor;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.ui.RectangleInsets;
import org.jfree.chart.plot.IntervalMarker;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.ui.Layer;
import org.jfree.data.xy.AbstractXYDataset;

import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.Unit;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.LineStyle;
import info.openrocket.swing.gui.plot.Util;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.util.GUIUtil;
import info.openrocket.swing.gui.util.SwingPreferences;

/**
 * Builds the stacked plots of the flight analysis window: one subplot per row of the model, all on one time axis.
 * Each pinned run has its own colour and line style. The scrub line and its value labels can be moved without
 * rebuilding the data.
 */
final class FlightAnalysisChart {

	/** Okabe-Ito colours after the theme's text colour; they stay apart for common colour vision deficiencies. */
	private static final Color[] RUN_COLORS = {
			null, // the theme text colour
			new Color(0, 114, 178),
			new Color(213, 94, 0),
			new Color(0, 158, 115),
			new Color(204, 121, 167),
			new Color(230, 159, 0),
			new Color(86, 180, 233),
	};

	private static final float MAIN_STROKE = 1.8f;
	private static final float SECOND_STROKE = 1.1f;

	private final FlightAnalysisModel model;
	private final NumberAxis timeAxis;
	private final CombinedDomainXYPlot combined;
	private final JFreeChart chart;
	private final Unit timeUnit = FlightDataType.TYPE_TIME.getUnitGroup().getDefaultUnit();
	private final ValueMarker cursor = new ValueMarker(0);
	private double[] fullRange = { 0, 1 };
	/** Whether the plots use the look of the main window's workspace shell */
	private boolean workspaceLook = false;
	/** An event drawn as a dashed line across the plots, labelled on the top plot */
	record Mark(double seconds, String label) {}
	private final List<ValueMarker> eventMarkers = new ArrayList<>();

	public FlightAnalysisChart(FlightAnalysisModel model) {
		this.model = model;
		this.timeAxis = new NumberAxis();
		this.combined = new CombinedDomainXYPlot(timeAxis);
		combined.setGap(10);
		this.chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, combined, false);
		rebuild();
	}

	public JFreeChart getChart() {
		return chart;
	}

	public CombinedDomainXYPlot getCombinedPlot() {
		return combined;
	}

	public NumberAxis getTimeAxis() {
		return timeAxis;
	}

	/** The unit of the time axis; plotted times are in this unit, model times in seconds. */
	public Unit getTimeUnit() {
		return timeUnit;
	}

	/** The colour of a run in the current theme. */
	public static Color runColor(int styleIndex) {
		Color color = RUN_COLORS[styleIndex % RUN_COLORS.length];
		return color != null ? color : UITheme.getColor(UITheme.Keys.TEXT);
	}

	public static Stroke runStroke(int styleIndex, float width) {
		LineStyle style = FlightAnalysisModel.lineStyle(styleIndex);
		float[] dashes = style == LineStyle.SOLID ? null : scaled(style.getDashes(), width);
		return new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, dashes, 0f);
	}

	private static float[] scaled(float[] dashes, float width) {
		float[] result = new float[dashes.length];
		for (int i = 0; i < dashes.length; i++) {
			result[i] = dashes[i] * Math.max(1f, width / 1.5f);
		}
		return result;
	}

	/** Use the look of the main window's workspace shell: white plots, a faint grid and numbers in the number font. */
	public void setWorkspaceLook(boolean workspaceLook) {
		this.workspaceLook = workspaceLook;
		rebuild();
	}

	/** Show events as dashed lines across the plots, with their labels on the top plot. */
	void setEvents(List<Mark> marks) {
		for (XYPlot sub : combined.getSubplots()) {
			for (ValueMarker marker : eventMarkers) {
				sub.removeDomainMarker(marker, Layer.BACKGROUND);
			}
		}
		eventMarkers.clear();
		List<XYPlot> subs = combined.getSubplots();
		if (subs.isEmpty()) {
			return;
		}
		Color line = workspaceLook ? WorkspaceStyle.color(WorkspaceStyle.Keys.FAINT)
				: UITheme.getColor(UITheme.Keys.BORDER);
		Color text = workspaceLook ? WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED) : UITheme.getColor(UITheme.Keys.TEXT);
		Stroke dashed = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] { 3, 3 }, 0);
		Font font = workspaceLook ? WorkspaceStyle.mono(9) : GUIUtil.createUIFont(GUIUtil.UI_FONT_STYLE_REGULAR, 10f, 0f);
		for (int i = 0; i < subs.size(); i++) {
			for (Mark mark : marks) {
				ValueMarker marker = new ValueMarker(timeUnit.toUnit(mark.seconds()), line, dashed);
				if (i == 0) {
					marker.setLabel(mark.label());
					marker.setLabelFont(font);
					marker.setLabelPaint(text);
					marker.setLabelAnchor(RectangleAnchor.TOP_LEFT);
					marker.setLabelTextAnchor(org.jfree.chart.ui.TextAnchor.TOP_RIGHT);
					marker.setLabelOffset(new RectangleInsets(2, 2, 2, 2));
					marker.setLabelBackgroundColor(new Color(0, 0, 0, 0));
				}
				subs.get(i).addDomainMarker(marker, Layer.BACKGROUND);
				eventMarkers.add(marker);
			}
		}
	}

	/** Rebuild every subplot from the model. */
	public void rebuild() {
		for (XYPlot sub : new ArrayList<>(combined.getSubplots())) {
			sub.removeDomainMarker(cursor);
			combined.remove(sub);
		}

		fullRange = model.getViewRange();
		List<FlightRun> runs = model.getVisibleRuns();


		eventMarkers.clear();
		Color text = UITheme.getColor(UITheme.Keys.TEXT);
		Color background = UITheme.getColor(UITheme.Keys.BACKGROUND);
		Color plotBackground = UITheme.getColor(UITheme.Keys.MONTE_CARLO_PLOT_BACKGROUND, background);
		Color border = UITheme.getColor(UITheme.Keys.BORDER);
		Color grid = UITheme.getColor(UITheme.Keys.MONTE_CARLO_GRID, border);
		Font axisFont = GUIUtil.createUIFont(GUIUtil.UI_FONT_STYLE_REGULAR, 11f, 0f);
		Font labelFont = GUIUtil.createUIFont(GUIUtil.UI_FONT_STYLE_BOLD, 12f, 0f);
		if (workspaceLook) {
			text = WorkspaceStyle.color(WorkspaceStyle.Keys.INK);
			background = WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL);
			plotBackground = background;
			border = WorkspaceStyle.color(WorkspaceStyle.Keys.LINE);
			grid = WorkspaceStyle.color(WorkspaceStyle.Keys.GRID);
			axisFont = WorkspaceStyle.mono(9.5f);
			labelFont = WorkspaceStyle.ui(12.5f, WorkspaceStyle.Weight.BOLD);
		}
		cursor.setPaint(text);
		cursor.setStroke(new BasicStroke(workspaceLook ? 1f : 1.2f));

		chart.setBackgroundPaint(background);
		timeAxis.setLabel(FlightDataType.TYPE_TIME.getName() + " (" + timeUnit.getUnit() + ")");
		styleAxis(timeAxis, text, border, axisFont, labelFont);

		for (List<FlightDataType> row : model.getPlots()) {
			XYPlot sub = new XYPlot();
			sub.setBackgroundPaint(plotBackground);
			sub.setDomainGridlinePaint(grid);
			sub.setRangeGridlinePaint(grid);
			sub.setOutlinePaint(border);
			if (workspaceLook) {
				sub.setOutlineVisible(false);
				sub.setDomainGridlineStroke(new BasicStroke(1f));
				sub.setRangeGridlineStroke(new BasicStroke(1f));
				sub.setDomainGridlinesVisible(false);
			}
			sub.setAxisOffset(RectangleInsets.ZERO_INSETS);

			String title = row.stream().map(type -> Util.formatHTMLString(type.getName())).collect(Collectors.joining(", "));
			TextTitle rowTitle = new TextTitle(title, labelFont);
			rowTitle.setPaint(text);
			rowTitle.setBackgroundPaint(plotBackground);
			sub.addAnnotation(new XYTitleAnnotation(0.01, 0.99, rowTitle, RectangleAnchor.TOP_LEFT));

			// One range axis per unit group, alternating sides
			Map<UnitGroup, Integer> axes = new LinkedHashMap<>();
			Map<UnitGroup, List<FlightDataType>> axisTypes = new LinkedHashMap<>();
			for (FlightDataType type : row) {
				axes.computeIfAbsent(units(type), g -> axes.size());
				axisTypes.computeIfAbsent(units(type), g -> new ArrayList<>()).add(type);
			}
			for (Map.Entry<UnitGroup, Integer> entry : axes.entrySet()) {
				NumberAxis axis = new NumberAxis(workspaceLook ? null : axisLabel(axisTypes.get(entry.getKey()),
						entry.getKey().getDefaultUnit()));
				axis.setAutoRangeIncludesZero(false);
				styleAxis(axis, text, border, axisFont, labelFont);
				sub.setRangeAxis(entry.getValue(), axis);
				sub.setRangeAxisLocation(entry.getValue(), entry.getValue() % 2 == 0
						? AxisLocation.BOTTOM_OR_LEFT : AxisLocation.TOP_OR_RIGHT);
			}

			for (int d = 0; d < row.size(); d++) {
				FlightDataType type = row.get(d);
				Unit unit = units(type).getDefaultUnit();
				TraceDataset dataset = new TraceDataset(runs, type, unit, timeUnit, fullRange[1]);
				XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
				renderer.setDrawSeriesLineAsPath(true);
				for (int series = 0; series < dataset.getSeriesCount(); series++) {
					FlightRun run = dataset.traces.get(series).run();
					renderer.setSeriesPaint(series, runColor(run.getStyleIndex()));
					renderer.setSeriesToolTipGenerator(series, (data, index, item) -> run.getName() + ", " + type.getName()
							+ " = " + unit.toStringUnit(unit.fromUnit(data.getYValue(index, item))));
					renderer.setSeriesStroke(series, runStroke(run.getStyleIndex(), d == 0 ? MAIN_STROKE : SECOND_STROKE));
				}
				sub.setDataset(d, dataset);
				sub.setRenderer(d, renderer);
				sub.mapDatasetToRangeAxis(d, axes.get(units(type)));

				if (type.equals(FlightDataType.TYPE_STABILITY)) {
					addStabilityLimits(sub, d, unit);
				}
			}

			sub.addDomainMarker(cursor);
			combined.add(sub, 1);
		}

		if (workspaceLook) {
			chart.setPadding(new RectangleInsets(4, 4, 4, 8));
			timeAxis.setLabel(null);
			timeAxis.setAxisLineVisible(false);
		}
		timeAxis.setAutoRange(false);
		timeAxis.setRange(timeUnit.toUnit(fullRange[0]), timeUnit.toUnit(fullRange[1]));
	}

	/** The plotted time range, in seconds, that the time axis shows when not zoomed. */
	public double[] getFullRange() {
		return fullRange.clone();
	}

	void moveCursor(double seconds) {
		cursor.setValue(timeUnit.toUnit(seconds));
	}

	private static void addStabilityLimits(XYPlot plot, int dataset, Unit unit) {
		SwingPreferences prefs = (SwingPreferences) Application.getPreferences();
		double min = prefs.getFlightLimitMinStability();
		double max = prefs.getFlightLimitMaxStability();
		Color color = UITheme.getColor(UITheme.Keys.WARNING);
		if (min > 0) {
			addBand(plot, dataset, -Double.MAX_VALUE, unit.toUnit(min), color);
			addLimit(plot, dataset, unit.toUnit(min), color, "FlightAnalysis.Minimum");
		}
		if (max > 0) {
			addBand(plot, dataset, unit.toUnit(max), Double.MAX_VALUE, color);
			addLimit(plot, dataset, unit.toUnit(max), color, "FlightAnalysis.Maximum");
		}
	}

	private static void addBand(XYPlot plot, int dataset, double from, double to, Color color) {
		IntervalMarker band = new IntervalMarker(from, to, color);
		band.setAlpha(0.14f);
		plot.addRangeMarker(dataset, band, Layer.BACKGROUND);
	}

	private static void addLimit(XYPlot plot, int dataset, double value, Color color, String key) {
		ValueMarker marker = new ValueMarker(value, color, new BasicStroke(1));
		marker.setLabel(Application.getTranslator().get(key));
		marker.setLabelPaint(UITheme.getColor(UITheme.Keys.TEXT));
		plot.addRangeMarker(dataset, marker, Layer.FOREGROUND);
	}

	/** Read directly from each recorded branch without copying every sample on the event thread. */
	private static class TraceDataset extends AbstractXYDataset {
		private record Trace(FlightRun run, List<Double> times, List<Double> values, int count) {}
		private final List<Trace> traces = new ArrayList<>();
		private final Unit unit;
		private final Unit timeUnit;

		TraceDataset(List<FlightRun> runs, FlightDataType type, Unit unit, Unit timeUnit, double end) {
			this.unit = unit;
			this.timeUnit = timeUnit;
			for (FlightRun run : runs) {
				FlightDataBranch branch = run.getBranch();
				List<Double> times = branch.getView(FlightDataType.TYPE_TIME);
				List<Double> values = branch.getView(type);
				if (values != null) {
					int index = Collections.binarySearch(times, end);
					int count = index >= 0 ? index + 1 : Math.min(-index, times.size());
					traces.add(new Trace(run, times, values, count));
				}
			}
		}

		@Override public int getSeriesCount() { return traces.size(); }
		@Override public Comparable<?> getSeriesKey(int series) { return traces.get(series).run().getStyleIndex(); }
		@Override public int getItemCount(int series) { return traces.get(series).count(); }
		@Override public Number getX(int series, int item) { return timeUnit.toUnit(traces.get(series).times().get(item)); }
		@Override public Number getY(int series, int item) { return unit.toUnit(traces.get(series).values().get(item)); }
	}

	private static void styleAxis(ValueAxis axis, Color text, Color border, Font tickFont, Font labelFont) {
		axis.setLabelPaint(text);
		axis.setTickLabelPaint(text);
		axis.setAxisLinePaint(border);
		axis.setTickMarkPaint(border);
		axis.setTickLabelFont(tickFont);
		axis.setLabelFont(labelFont);
	}

	static UnitGroup units(FlightDataType type) {
		return type.equals(FlightDataType.TYPE_STABILITY) ? UnitGroup.UNITS_STABILITY_CALIBERS : type.getUnitGroup();
	}

	private static String axisLabel(List<FlightDataType> types, Unit unit) {
		StringBuilder sb = new StringBuilder();
		for (FlightDataType type : types) {
			if (!sb.isEmpty()) {
				sb.append("; ");
			}
			sb.append(Util.formatHTMLString(type.getSymbol()));
		}
		if (unit != null && !unit.getUnit().isEmpty()) {
			sb.append(" (").append(unit.getUnit()).append(")");
		}
		return sb.toString();
	}

}
