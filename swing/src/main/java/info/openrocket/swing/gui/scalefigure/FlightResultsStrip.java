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
import javax.swing.SwingUtilities;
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
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.util.Icons;
import net.miginfocom.swing.MigLayout;

/** Summary of the selected flight, using the same simulation as the design view. */
public class FlightResultsStrip extends JPanel {
	private static final Translator trans = Application.getTranslator();

	public enum Metric {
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

		/** Returns the units the value is shown in. */
		public UnitGroup units() {
			return units;
		}

		/** Returns the value of a flight, or NaN if unknown. */
		public double of(FlightData data) {
			return data == null ? Double.NaN : value.applyAsDouble(data);
		}
	}

	/** A user limit that a flight can break. */
	public enum Limit {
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

		/** Returns the value this limit checks. */
		public Metric metric() {
			return metric;
		}

		/** Returns the translation key of the limit, such as "need at least %s". */
		public String limitText() {
			return limitText;
		}

		/** Whether the value breaks the limit. Zero or unknown limits and unknown values never do. */
		public boolean isBrokenBy(double value, double limit) {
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

	/** Whether the strip uses the tiles of the main window's workspace shell */
	private final boolean workspaceLook;
	private final EnumMap<Metric, Double> deltaValues = new EnumMap<>(Metric.class);
	private double stabilityChange = Double.NaN;
	private FlightData lastData;
	private String runDetail = "";
	private Runnable openAnalysis;
	// The workspace look's parts, or null in the classic look
	private JLabel runInfo;
	private JButton openAnalysisLink;
	private Tile[] tiles;
	private Sparkline sparkline;
	private WorkspaceStyle.Chip recovery;

	FlightResultsStrip() {
		this(false);
	}

	/**
	 * @param workspaceLook whether to show the flight as the tiles of the main window's workspace shell, rather than
	 *                      as the classic table of labels
	 */
	FlightResultsStrip(boolean workspaceLook) {
		super(new MigLayout("insets 2 6 2 6, gapx unrel, gapy 0"));
		this.workspaceLook = workspaceLook;
		if (workspaceLook) {
			buildWorkspaceLook();
			return;
		}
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

	/** A value tile: a caps title, a big value and a line of detail */
	private static final class Tile extends JPanel {
		final JLabel value = WorkspaceStyle.number("", 19, WorkspaceStyle.Keys.INK);
		/** Wraps onto a second line in a narrow tile, as in the mockups, instead of ending in an ellipsis */
		final javax.swing.JTextArea detail = new javax.swing.JTextArea();

		Tile(String title, boolean last) {
			super(new MigLayout("ins 0, gap 0, wrap 1, fillx", "[grow, fill]"));
			setOpaque(false);
			setBorder(WorkspaceStyle.pad(8, 12, 8, 12));
			value.setFont(WorkspaceStyle.mono(19, WorkspaceStyle.Weight.BOLD));
			detail.setFont(WorkspaceStyle.mono(11, WorkspaceStyle.Weight.MEDIUM));
			detail.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
			detail.setLineWrap(true);
			detail.setWrapStyleWord(true);
			detail.setEditable(false);
			detail.setFocusable(false);
			detail.setOpaque(false);
			detail.setBorder(null);
			detail.setMargin(new java.awt.Insets(0, 0, 0, 0));
			add(WorkspaceStyle.caps(title), "wmin 0, gapbottom " + WorkspaceStyle.px(2));
			add(value, "wmin 0, gapbottom " + WorkspaceStyle.px(2));
			add(detail, "wmin 0");
		}

		/** The height this tile needs at the given width, with its detail wrapped to that width */
		int heightAt(int width) {
			java.awt.Insets insets = getInsets();
			detail.setSize(Math.max(1, width - insets.left - insets.right), Short.MAX_VALUE);
			return getPreferredSize().height;
		}

		void show(String text, String detailText, String detailColor) {
			value.setText(text);
			detail.setText(detailText == null || detailText.isEmpty() ? " " : detailText);
			detail.setToolTipText(detailText == null || detailText.isEmpty() ? null : detailText);
			detail.setForeground(WorkspaceStyle.color(detailColor));
		}
	}

	/**
	 * Lays the tiles out in one row, sharing the width, with the sparkline last at twice a tile's share. When the
	 * row is too narrow for that, the tiles wrap into rows of as many as fit, as the mockup's tiles wrap, and the
	 * sparkline fills the rest of the last row, or a row of its own if too little is left.
	 */
	private static final class TileRow extends JPanel {
		/** The narrowest a tile gets before the tiles wrap, wide enough for a value such as "20.3 m/s" */
		private static final int TILE = 150;
		/** The sparkline's share of a row, in tiles */
		private static final int SPARKLINE_TILES = 2;

		/** The laid-out bounds of every child, with the sparkline last, and the height they need */
		private record Arrangement(java.awt.Rectangle[] bounds, int height) {
		}

		private int arrangedHeight = -1;

		TileRow() {
			setOpaque(false);
			setLayout(new java.awt.LayoutManager() {
				@Override
				public void addLayoutComponent(String name, java.awt.Component comp) {
				}

				@Override
				public void removeLayoutComponent(java.awt.Component comp) {
				}

				@Override
				public java.awt.Dimension preferredLayoutSize(java.awt.Container parent) {
					int tiles = parent.getComponentCount() - 1;
					int oneRow = WorkspaceStyle.px(TILE) * (tiles + SPARKLINE_TILES);
					int width = parent.getWidth() > 0 ? parent.getWidth() : oneRow;
					return new java.awt.Dimension(Math.min(width, oneRow), arrange(width).height());
				}

				@Override
				public java.awt.Dimension minimumLayoutSize(java.awt.Container parent) {
					return new java.awt.Dimension(0, preferredLayoutSize(parent).height);
				}

				@Override
				public void layoutContainer(java.awt.Container parent) {
					if (parent.getComponentCount() == 0) {
						return;
					}
					Arrangement arrangement = arrange(parent.getWidth());
					for (int i = 0; i < parent.getComponentCount(); i++) {
						parent.getComponent(i).setBounds(arrangement.bounds()[i]);
					}
					if (arrangement.height() != arrangedHeight) {
						// The height depends on the width, which is only known now
						arrangedHeight = arrangement.height();
						SwingUtilities.invokeLater(TileRow.this::revalidate);
					}
				}
			});
		}

		private Arrangement arrange(int width) {
			int count = getComponentCount();
			int tiles = count - 1;
			java.awt.Rectangle[] bounds = new java.awt.Rectangle[count];
			if (count == 0) {
				return new Arrangement(bounds, 0);
			}
			int unit = WorkspaceStyle.px(TILE);
			// Columns per row, counting the sparkline as two when it shares the row
			int columns = width >= unit * (tiles + SPARKLINE_TILES) ? tiles + SPARKLINE_TILES
					: Math.max(2, Math.min(tiles, width / unit));
			if (columns == tiles + SPARKLINE_TILES) {
				int height = 0;
				for (int i = 0; i < tiles; i++) {
					bounds[i] = new java.awt.Rectangle(width * i / columns, 0,
							width * (i + 1) / columns - width * i / columns, 0);
					height = Math.max(height, ((Tile) getComponent(i)).heightAt(bounds[i].width));
				}
				int x = width * tiles / columns;
				bounds[tiles] = new java.awt.Rectangle(x, 0, width - x, height);
				for (int i = 0; i < tiles; i++) {
					bounds[i].height = height;
				}
				return new Arrangement(bounds, height);
			}
			int y = 0;
			int left = 0;
			for (int first = 0; first < tiles; first += columns) {
				int inRow = Math.min(columns, tiles - first);
				int rowHeight = 0;
				for (int c = 0; c < inRow; c++) {
					int x0 = width * c / columns;
					int x1 = width * (c + 1) / columns;
					bounds[first + c] = new java.awt.Rectangle(x0, y, x1 - x0, 0);
					rowHeight = Math.max(rowHeight, ((Tile) getComponent(first + c)).heightAt(x1 - x0));
				}
				for (int c = 0; c < inRow; c++) {
					bounds[first + c].height = rowHeight;
				}
				boolean last = first + columns >= tiles;
				if (last && columns - inRow >= SPARKLINE_TILES) {
					left = width * inRow / columns;
					bounds[tiles] = new java.awt.Rectangle(left, y, width - left, rowHeight);
				}
				y += rowHeight;
			}
			if (bounds[tiles] == null) {
				int height = getComponent(tiles).getPreferredSize().height;
				bounds[tiles] = new java.awt.Rectangle(0, y, width, height);
				y += height;
			}
			return new Arrangement(bounds, y);
		}

		@Override
		protected void paintComponent(java.awt.Graphics g) {
			super.paintComponent(g);
			g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.LINE));
			// A line right of every tile that does not end its row, and a line above every row but the first
			for (int i = 0; i < getComponentCount(); i++) {
				java.awt.Rectangle b = getComponent(i).getBounds();
				if (i < getComponentCount() - 1 && b.x + b.width < getWidth() - 1) {
					g.drawLine(b.x + b.width - 1, b.y, b.x + b.width - 1, b.y + b.height);
				}
				if (b.y > 0 && b.x == 0) {
					g.drawLine(0, b.y, getWidth(), b.y);
				}
			}
		}
	}

	private enum TileKind { APOGEE, STABILITY, RAIL_EXIT, SPEED, DELAY, LANDING }

	private void buildWorkspaceLook() {
		setLayout(new MigLayout("ins 0, gap 0, wrap 1, fillx, hidemode 3", "[grow, fill]"));
		setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, WorkspaceStyle.color(WorkspaceStyle.Keys.INPUT_LINE)));
		for (Metric metric : Metric.values()) {
			values.put(metric, new JLabel());
			deltas.put(metric, new JLabel());
			limitLabels.put(metric, new JLabel());
		}
		history.addActionListener(event -> showHistory());
		history.setEnabled(false);

		JPanel header = new JPanel(new MigLayout("ins 0, gap " + WorkspaceStyle.px(10) + " 0, fillx",
				"[0:pref, shrinkprio 50][0:pref, shrinkprio 200]push[0:pref, shrinkprio 150][][]"));
		header.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.SECTION));
		header.setBorder(WorkspaceStyle.lines(0, 0, 1, 0, new java.awt.Insets(6, 12, 6, 12)));
		// In a narrow drawing column the run details give way first, then the deltas note, so the links stay whole
		header.add(WorkspaceStyle.caps(trans.get("FlightStrip.title")), "wmin 0, shrinkprio 50");
		runInfo = WorkspaceStyle.number("", 11, WorkspaceStyle.Keys.MUTED);
		header.add(runInfo, "wmin 0, shrinkprio 200");
		header.add(WorkspaceStyle.text(trans.get("FlightStrip.deltas"), 11.5f, WorkspaceStyle.Keys.INK2),
				"wmin 0, shrinkprio 150");
		JButton historyLink = WorkspaceStyle.link(history.getText());
		historyLink.setFont(WorkspaceStyle.ui(12));
		historyLink.setModel(history.getModel());
		header.add(historyLink);
		openAnalysisLink = WorkspaceStyle.link(trans.get("FlightStrip.openAnalysis"));
		openAnalysisLink.addActionListener(e -> {
			if (openAnalysis != null) {
				openAnalysis.run();
			}
		});
		header.add(openAnalysisLink);
		add(header);

		TileRow row = new TileRow();
		String[] titles = { trans.get("RocketInfo.Apogee"), trans.get("ComponentAnalysisGeneralTab.TabStability"),
				trans.get("FlightStrip.RailExit"), trans.get("FlightStrip.MaxSpeed"),
				trans.get("FlightStrip.EjectionDelay"), trans.get("FlightStrip.LandingSpeed") };
		tiles = new Tile[titles.length];
		for (int i = 0; i < titles.length; i++) {
			tiles[i] = new Tile(titles[i].replace(":", ""), false);
			row.add(tiles[i]);
		}
		sparkline = new Sparkline();
		row.add(sparkline);
		add(row);

		warnings.setLayout(new MigLayout("ins 0, gap " + WorkspaceStyle.px(6) + ", hidemode 3"));
		warnings.setOpaque(false);
		warnings.setBorder(WorkspaceStyle.lines(1, 0, 0, 0, new java.awt.Insets(6, 12, 8, 12)));
		recovery = WorkspaceStyle.chip("", WorkspaceStyle.Tone.GOOD);
		add(warnings);
		warnings.setVisible(false);
		refreshTiles();
	}

	/** Set what happens when the user asks to open the flight analysis. */
	void setOpenAnalysisAction(Runnable action) {
		openAnalysis = action;
	}

	/** Set the description of the last run shown in the header, such as the stepper and how long it took. */
	void setRunDetail(String detail) {
		runDetail = detail == null ? "" : detail;
		refreshTiles();
	}

	private void refreshTiles() {
		if (tiles == null) {
			return;
		}
		String na = trans.get("RocketInfo.apogeeValue");
		String state = status.getText();
		StringBuilder info = new StringBuilder(configuration.getText() == null ? "" : configuration.getText());
		String detail = lastData != null && !runDetail.isEmpty() ? runDetail : state;
		if (detail != null && !detail.isEmpty()) {
			info.append(" / ").append(detail);
		}
		runInfo.setText(info.toString());
		runInfo.setToolTipText(info.toString());

		List<Limit> broken = brokenLimits();
		// Apogee
		tiles[TileKind.APOGEE.ordinal()].show(values.get(Metric.APOGEE).getText(),
				join(signed(Metric.APOGEE.units, deltaValues.getOrDefault(Metric.APOGEE, Double.NaN)),
						limitLabels.get(Metric.APOGEE).getText()),
				broken.contains(Limit.CEILING) ? WorkspaceStyle.Keys.BAD : WorkspaceStyle.Keys.MUTED);
		// Stability: the margin of the drawing, its change and the range in flight
		String range = "";
		double min = shown.getOrDefault(Metric.MIN_STABILITY, Double.NaN);
		double max = shown.getOrDefault(Metric.MAX_STABILITY, Double.NaN);
		if (Double.isFinite(min) && Double.isFinite(max)) {
			var unit = UnitGroup.UNITS_STABILITY_CALIBERS.getDefaultUnit();
			range = String.format(trans.get("FlightStrip.range"), unit.toString(min), unit.toString(max));
		}
		boolean stabilityBroken = broken.contains(Limit.MIN_STABILITY) || broken.contains(Limit.MAX_STABILITY);
		tiles[TileKind.STABILITY.ordinal()].show(stability.getText(),
				join(signed(UnitGroup.UNITS_STABILITY_CALIBERS, stabilityChange), range),
				stabilityBroken ? WorkspaceStyle.Keys.BAD : WorkspaceStyle.Keys.MUTED);
		// Rail exit, its limit and the rail length
		String rail = "";
		if (lastSimulation != null) {
			rail = String.format(trans.get("FlightStrip.rail"),
					UnitGroup.UNITS_LENGTH.toStringUnit(lastSimulation.getOptions().getLaunchRodLength()));
		}
		tiles[TileKind.RAIL_EXIT.ordinal()].show(values.get(Metric.RAIL_EXIT).getText(),
				join(limitLabels.get(Metric.RAIL_EXIT).getText(), rail),
				broken.contains(Limit.RAIL_EXIT) ? WorkspaceStyle.Keys.BAD : WorkspaceStyle.Keys.MUTED);
		// Max speed, with the Mach number and acceleration
		double mach = shown.getOrDefault(Metric.MACH, Double.NaN);
		double acceleration = shown.getOrDefault(Metric.ACCELERATION, Double.NaN);
		String speedDetail = Double.isFinite(mach) && Double.isFinite(acceleration)
				? String.format(trans.get("FlightStrip.machAcceleration"),
				UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(mach),
				UnitGroup.UNITS_ACCELERATION.toStringUnit(acceleration)) : "";
		tiles[TileKind.SPEED.ordinal()].show(values.get(Metric.SPEED).getText(), speedDetail,
				WorkspaceStyle.Keys.MUTED);
		// Ejection delay and how it compares with the optimum
		String advice = delayAdvice.getText();
		boolean atOptimum = trans.get("FlightStrip.DelayAtOptimum").equals(advice);
		tiles[TileKind.DELAY.ordinal()].show(delay.getText(), advice,
				advice.isEmpty() || atOptimum ? WorkspaceStyle.Keys.GOOD : WorkspaceStyle.Keys.WARN);
		// Landing speed and drift
		double drift = shown.getOrDefault(Metric.DRIFT, Double.NaN);
		String driftText = Double.isFinite(drift) ? String.format(trans.get("FlightStrip.drift"),
				UnitGroup.UNITS_DISTANCE.toStringUnit(drift)) : "";
		tiles[TileKind.LANDING.ordinal()].show(values.get(Metric.LANDING).getText(),
				join(limitLabels.get(Metric.LANDING).getText(), driftText),
				broken.contains(Limit.LANDING) ? WorkspaceStyle.Keys.BAD : WorkspaceStyle.Keys.MUTED);
		if (na.equals(values.get(Metric.APOGEE).getText())) {
			openAnalysisLink.setEnabled(lastSimulation != null);
		} else {
			openAnalysisLink.setEnabled(true);
		}

		sparkline.setData(lastData);
		String recoveryText = recoveryText(lastData);
		recovery.setText(recoveryText);
		if (recoveryText.isEmpty()) {
			warnings.remove(recovery);
		} else if (recovery.getParent() != warnings) {
			warnings.add(recovery);
		}
		warnings.setVisible(warnings.getComponentCount() > 0);
		revalidate();
		repaint();
	}

	private static String join(String first, String second) {
		if (first == null || first.isEmpty()) {
			return second == null ? "" : second;
		}
		if (second == null || second.isEmpty()) {
			return first;
		}
		return first + " / " + second;
	}

	/** Returns a change with its sign, such as "+24 m", or an empty text if unknown. */
	private static String signed(UnitGroup units, double value) {
		if (!Double.isFinite(value)) {
			return "";
		}
		return (value > 0 ? "+" : "") + units.toStringUnit(value);
	}

	/** Returns where the recovery devices open, such as "Recovery: Drogue at 896 m, Main at 213 m". */
	static String recoveryText(FlightData data) {
		if (data == null || data.getBranchCount() == 0) {
			return "";
		}
		FlightDataBranch branch = data.getBranch(0);
		List<Double> times = branch.get(FlightDataType.TYPE_TIME);
		List<Double> altitudes = branch.get(FlightDataType.TYPE_ALTITUDE);
		if (times == null || altitudes == null) {
			return "";
		}
		StringBuilder items = new StringBuilder();
		for (FlightEvent event : branch.getEvents()) {
			if (event.getType() != FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT || event.getSource() == null) {
				continue;
			}
			int i = 0;
			while (i < times.size() - 1 && times.get(i) < event.getTime()) {
				i++;
			}
			if (i >= altitudes.size()) {
				continue;
			}
			if (items.length() > 0) {
				items.append(", ");
			}
			items.append(String.format(trans.get("FlightStrip.recoveryItem"), event.getSource().getName(),
					UnitGroup.UNITS_DISTANCE.toStringUnit(altitudes.get(i))));
		}
		return items.length() == 0 ? "" : String.format(trans.get("FlightStrip.recovery"), items);
	}

	/** Altitude and speed over the ascent, with burnout and apogee marked */
	private static final class Sparkline extends JPanel {
		private final JLabel title = WorkspaceStyle.caps("");
		private double[] times = new double[0];
		private double[] altitudes = new double[0];
		private double[] speeds = new double[0];
		private double burnout = Double.NaN;
		private double apogee = Double.NaN;

		Sparkline() {
			super(new MigLayout("ins 0, gap 0, wrap 1, fill", "[grow, fill]", "[][grow, fill]"));
			setOpaque(false);
			setBorder(WorkspaceStyle.pad(8, 12, 8, 12));
			add(title);
			JPanel plot = new JPanel() {
				@Override
				protected void paintComponent(java.awt.Graphics g) {
					super.paintComponent(g);
					paintPlot((java.awt.Graphics2D) g, getWidth(), getHeight());
				}
			};
			plot.setOpaque(false);
			plot.setPreferredSize(new java.awt.Dimension(WorkspaceStyle.px(200), WorkspaceStyle.px(40)));
			add(plot);
			setData(null);
		}

		void setData(FlightData data) {
			times = new double[0];
			burnout = Double.NaN;
			apogee = Double.NaN;
			if (data != null && data.getBranchCount() > 0) {
				FlightDataBranch branch = data.getBranch(0);
				List<Double> t = branch.get(FlightDataType.TYPE_TIME);
				List<Double> h = branch.get(FlightDataType.TYPE_ALTITUDE);
				List<Double> v = branch.get(FlightDataType.TYPE_VELOCITY_TOTAL);
				FlightEvent apogeeEvent = branch.getFirstEvent(FlightEvent.Type.APOGEE);
				FlightEvent burnoutEvent = branch.getFirstEvent(FlightEvent.Type.BURNOUT);
				apogee = apogeeEvent == null ? Double.NaN : apogeeEvent.getTime();
				burnout = burnoutEvent == null ? Double.NaN : burnoutEvent.getTime();
				if (t != null && h != null && v != null) {
					int n = Math.min(t.size(), Math.min(h.size(), v.size()));
					double end = Double.isFinite(apogee) ? apogee : Double.POSITIVE_INFINITY;
					int count = 0;
					while (count < n && t.get(count) <= end) {
						count++;
					}
					times = new double[count];
					altitudes = new double[count];
					speeds = new double[count];
					for (int i = 0; i < count; i++) {
						times[i] = t.get(i);
						altitudes[i] = h.get(i);
						speeds[i] = v.get(i);
					}
				}
			}
			String to = times.length > 0 ? UnitGroup.UNITS_SHORT_TIME.toStringUnit(times[times.length - 1])
					: trans.get("RocketInfo.apogeeValue");
			title.setText(String.format(trans.get("FlightStrip.sparkline"), to).toUpperCase(java.util.Locale.ROOT));
			repaint();
		}

		private void paintPlot(java.awt.Graphics2D g, int width, int height) {
			if (times.length < 2 || width <= 0) {
				return;
			}
			java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
			g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			double t0 = times[0];
			double span = Math.max(times[times.length - 1] - t0, 1e-9);
			int pad = WorkspaceStyle.px(3);
			java.awt.Font labelFont = WorkspaceStyle.mono(8);
			g2.setFont(labelFont);
			var time = UnitGroup.UNITS_SHORT_TIME.getDefaultUnit();
			if (Double.isFinite(burnout) && burnout > t0 && burnout < t0 + span) {
				int x = (int) Math.round((burnout - t0) / span * (width - 1));
				g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.INPUT_LINE));
				g2.drawLine(x, 0, x, height);
				g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
				g2.drawString(String.format(trans.get("FlightStrip.burnout"), time.toString(burnout)), x + pad,
						g2.getFontMetrics().getAscent());
			}
			if (Double.isFinite(apogee)) {
				g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.INPUT_LINE));
				g2.drawLine(width - 1, 0, width - 1, height);
				g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
				String text = String.format(trans.get("FlightStrip.apogee"), time.toString(apogee));
				g2.drawString(text, width - 1 - pad - g2.getFontMetrics().stringWidth(text), height - pad);
			}
			g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.INK));
			g2.setStroke(new java.awt.BasicStroke(1.6f));
			g2.draw(path(altitudes, t0, span, width, height, pad));
			g2.setColor(UITheme.getColor(UITheme.Keys.CP));
			g2.setStroke(new java.awt.BasicStroke(1.4f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND,
					10, new float[] { 4, 2 }, 0));
			g2.draw(path(speeds, t0, span, width, height, pad));
			g2.dispose();
		}

		private java.awt.geom.Path2D path(double[] values, double t0, double span, int width, int height, int pad) {
			double max = 0;
			for (double value : values) {
				if (Double.isFinite(value)) {
					max = Math.max(max, value);
				}
			}
			max = Math.max(max, 1e-9);
			java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
			boolean started = false;
			for (int i = 0; i < times.length; i++) {
				if (!Double.isFinite(values[i])) {
					continue;
				}
				double x = (times[i] - t0) / span * (width - 1);
				double y = height - pad - Math.max(0, values[i]) / max * (height - 2 * pad);
				if (started) {
					path.lineTo(x, y);
				} else {
					path.moveTo(x, y);
					started = true;
				}
			}
			return path;
		}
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
			String text = String.format(trans.get(limit.warningText),
					limit.metric.units.toStringUnit(shown.get(limit.metric)),
					limit.metric.units.toStringUnit(limits.get(limit)));
			JButton chip;
			if (workspaceLook) {
				chip = WorkspaceStyle.chipButton(text, WorkspaceStyle.Tone.WARN);
			} else {
				chip = new JButton(text);
				chip.setIcon(Icons.WARNING_NORMAL);
				chip.setBorder(BorderFactory.createCompoundBorder(
						BorderFactory.createLineBorder(UITheme.getColor(UITheme.Keys.WARNING), 1, true),
						BorderFactory.createEmptyBorder(1, 6, 1, 8)));
				chip.setContentAreaFilled(false);
			}
			chip.setToolTipText(trans.get("FlightStrip.Warn.ttip"));
			chip.addActionListener(event -> limitAction.accept(limit));
			warnings.add(chip);
		}
		if (workspaceLook) {
			refreshTiles();
		} else {
			warnings.setVisible(warnings.getComponentCount() > 0);
			revalidate();
			repaint();
		}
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
		updateDelayLabels();
		refreshTiles();
	}

	private void updateDelayLabels() {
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
		refreshTiles();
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
		lastData = data;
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
		stabilityChange = edit == null ? Double.NaN : change;

		boolean comparable = before != null && current.simulation == before.simulation
				&& Objects.equals(current.options, before.options);
		for (Metric metric : Metric.values()) {
			double difference = comparable ? current.flight.getOrDefault(metric, Double.NaN)
					- before.flight.getOrDefault(metric, Double.NaN) : Double.NaN;
			String result = delta(metric.units, difference);
			deltas.get(metric).setText(edit == null ? "" : result);
			deltaValues.put(metric, edit == null ? Double.NaN : difference);
			if (recording && metric == Metric.APOGEE && edit != null) {
				if (Double.compare(change, edit.stability) != 0 || Double.compare(difference, edit.apogee) != 0) {
					edit.stability = change;
					edit.apogee = difference;
					historyModel.fireTableRowsUpdated(0, 0);
				}
			}
		}
		refreshTiles();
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
