package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.models.wind.WindModelType;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.simulation.SimulationOptions;
import info.openrocket.core.simulation.montecarlo.DispersionStatistics;
import info.openrocket.core.simulation.montecarlo.LandingBody;
import info.openrocket.core.simulation.montecarlo.LandingPoint;
import info.openrocket.core.simulation.montecarlo.MonteCarloBranchResult;
import info.openrocket.core.simulation.montecarlo.MonteCarloMetric;
import info.openrocket.core.simulation.montecarlo.MonteCarloResult;
import info.openrocket.core.simulation.montecarlo.MonteCarloRunResult;
import info.openrocket.core.simulation.montecarlo.MonteCarloSettings;
import info.openrocket.core.simulation.montecarlo.MonteCarloSimulationRunner;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.BooleanModel;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.simulation.LandingDispersionAnalysisCache;
import info.openrocket.swing.gui.simulation.LandingDispersionCsvExporter;
import info.openrocket.swing.gui.simulation.LandingDispersionDialog;
import info.openrocket.swing.gui.simulation.LandingDispersionResultsDialog;
import info.openrocket.swing.gui.simulation.MultiLevelWindEditDialog;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.widgets.WrapRows;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import net.miginfocom.swing.MigLayout;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The Site and dispersion workspace: the launch site of the selected flight, where its flights land when the wind,
 * the rail and the rocket vary from run to run, and how much the results spread.
 */
class SiteWorkspacePanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final BasicFrame frame;
	private final OpenRocketDocument document;

	/** The site being edited; changes are applied to every flight at the same site, in one undo step */
	private final SimulationOptions draft = new SimulationOptions();
	private boolean syncing;
	private boolean applyPending;
	private Simulation simulation;

	private final JPanel left = column();
	private final JLabel runInfo = WorkspaceStyle.text("", 12, Keys.MUTED);
	private final DispersionView view = new DispersionView();
	private final DispersionView3D view3d = new DispersionView3D();
	private final JPanel tiles = new JPanel(new MigLayout("ins 0, gap 0, fill", "[grow,fill,sg t][grow,fill,sg t]"
			+ "[grow,fill,sg t][grow,fill,sg t]"));
	private final JButton fieldButton = WorkspaceStyle.toolButton(trans.get("Site.drawField"));
	private final JButton exportButton = WorkspaceStyle.toolButton(trans.get("Site.export"));

	private final JPanel varies = new JPanel(new MigLayout("wrap 3, ins 0, gap 8 0, fillx", "[grow,fill][][]"));
	private final JButton rerun = new JButton();
	private final JButton newSeed = WorkspaceStyle.toolButton(trans.get("Site.newSeed"));
	private final JLabel spreadInfo = WorkspaceStyle.text("", 11, Keys.MUTED);
	private final DispersionView.Histogram histogram = new DispersionView.Histogram();
	private final JPanel percentiles = new JPanel(new MigLayout("wrap 4, ins 0, gap 10 4, fillx",
			"[grow,fill][right][right][right]"));

	private MonteCarloResult result;
	private SwingWorker<MonteCarloResult, Integer> worker;
	private int progress;

	SiteWorkspacePanel(BasicFrame frame, OpenRocketDocument document) {
		super(new BorderLayout());
		this.frame = frame;
		this.document = document;
		setBackground(WorkspaceStyle.color(Keys.PANEL));

		JScrollPane leftScroll = scroll(left, Keys.LINE, 0, 0, 0, 1);
		leftScroll.setPreferredSize(new Dimension(px(315), 0));
		add(leftScroll, BorderLayout.WEST);
		add(buildCenter(), BorderLayout.CENTER);
		JScrollPane rightScroll = scroll(buildRight(), Keys.LINE, 0, 1, 0, 0);
		rightScroll.setPreferredSize(new Dimension(px(320), 0));
		add(rightScroll, BorderLayout.EAST);

		draft.addChangeListener(e -> draftChanged());
		document.getRocket().addComponentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		document.addDocumentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		update();
	}

	private static JPanel column() {
		JPanel panel = new JPanel(new MigLayout("wrap 1, fillx, ins 0, gap 0", "[grow,fill]"));
		panel.setBackground(WorkspaceStyle.color(Keys.PANEL));
		return panel;
	}

	private static JScrollPane scroll(JComponent content, String lineKey, int top, int left, int bottom, int right) {
		JScrollPane scroll = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createMatteBorder(top, left, bottom, right, WorkspaceStyle.color(lineKey)));
		scroll.getVerticalScrollBar().setUnitIncrement(px(16));
		scroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		return scroll;
	}

	private static JPanel section(String title) {
		JPanel section = new JPanel(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		section.setBackground(WorkspaceStyle.color(Keys.PANEL));
		section.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		if (title != null) {
			section.add(WorkspaceStyle.caps(title), "gapbottom 4");
		}
		return section;
	}

	// ---- Center: the map and its tiles ----

	private JComponent buildCenter() {
		JPanel center = new JPanel(new BorderLayout());
		center.setBackground(WorkspaceStyle.color(Keys.PANEL));
		JPanel title = new JPanel(new MigLayout("ins 0, gap 8, aligny center"));
		title.setOpaque(false);
		title.add(WorkspaceStyle.caps(trans.get("Site.dispersion")));
		runInfo.setFont(WorkspaceStyle.mono(12));
		title.add(runInfo);
		fieldButton.setToolTipText(trans.get("Site.drawField.ttip"));
		fieldButton.addActionListener(e -> openResults());
		exportButton.setToolTipText(trans.get("Site.export.ttip"));
		exportButton.addActionListener(e -> exportCsv());
		// The flat map or the 3D view of every flight path
		java.awt.CardLayout cards = new java.awt.CardLayout();
		JPanel map = new JPanel(cards);
		WorkspaceStyle.Segmented mode = new WorkspaceStyle.Segmented(true);
		javax.swing.JToggleButton flat = mode.add(trans.get("Site.view.map"));
		javax.swing.JToggleButton depth = mode.add(trans.get("Site.view.3d"));
		flat.addActionListener(e -> cards.show(map, "map"));
		depth.addActionListener(e -> cards.show(map, "3d"));
		// Wraps onto a second row when the map is narrow, with the buttons kept to the right
		WrapRows bar = new WrapRows(px(8), 3, title, mode, fieldButton, exportButton);
		bar.setBackground(WorkspaceStyle.color(Keys.PANEL));
		bar.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)), WorkspaceStyle.pad(8, 12, 8, 12)));
		center.add(bar, BorderLayout.NORTH);

		map.setBackground(WorkspaceStyle.color(Keys.PANEL));
		map.setBorder(WorkspaceStyle.pad(10, 12, 10, 12));
		map.add(view3d, "3d");
		map.add(view, "map");
		depth.setSelected(true);
		cards.show(map, "3d");
		center.add(map, BorderLayout.CENTER);

		tiles.setBackground(WorkspaceStyle.color(Keys.PANEL));
		tiles.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, WorkspaceStyle.color(Keys.LINE)));
		center.add(tiles, BorderLayout.SOUTH);
		return center;
	}

	private static JPanel tile(String title, String value, String valueKey, String detail, boolean last) {
		JPanel tile = new JPanel(new MigLayout("wrap 1, ins 12 12 12 12, gap 0 4", "[grow,fill]"));
		tile.setBackground(WorkspaceStyle.color(Keys.PANEL));
		if (!last) {
			tile.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, WorkspaceStyle.color(Keys.LINE)));
		}
		tile.add(WorkspaceStyle.caps(title));
		JLabel shown = WorkspaceStyle.text(value, 20, valueKey);
		shown.setFont(WorkspaceStyle.mono(20, Weight.MEDIUM));
		tile.add(shown, "wmin 0");
		JLabel sub = WorkspaceStyle.text(detail, 11, Keys.MUTED);
		sub.setFont(WorkspaceStyle.mono(11));
		tile.add(sub, "wmin 0");
		return tile;
	}

	// ---- Right: what varies, the spread and the percentiles ----

	private JComponent buildRight() {
		JPanel right = column();
		JPanel variesSection = section(null);
		JPanel head = new JPanel(new MigLayout("ins 0, fillx", "[grow][]"));
		head.setOpaque(false);
		head.add(WorkspaceStyle.caps(trans.get("Site.varies")));
		JButton edit = WorkspaceStyle.toolButton(trans.get("Site.editVaries"));
		edit.setToolTipText(trans.get("Site.editVaries.ttip"));
		edit.addActionListener(e -> {
			if (simulation != null) {
				LandingDispersionDialog.editSettings(SwingUtilities.getWindowAncestor(this), simulation, this::update);
			}
		});
		head.add(edit);
		variesSection.add(head, "gapbottom 4");
		varies.setOpaque(false);
		variesSection.add(varies);
		JPanel buttons = new JPanel(new MigLayout("ins 0, fillx, gap 8", "[grow,fill][]"));
		buttons.setOpaque(false);
		rerun.setFont(WorkspaceStyle.ui(12.5f, Weight.BOLD));
		rerun.putClientProperty(FlatClientProperties.STYLE, "arc: 10; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 0; margin: 6,12,6,12; background: $OR.ws.accent; foreground: $OR.ws.panel;"
				+ " hoverBackground: $OR.ws.accentStrong; disabledBackground: $OR.ws.line");
		rerun.addActionListener(e -> run(false));
		newSeed.setToolTipText(trans.get("Site.newSeed.ttip"));
		newSeed.addActionListener(e -> run(true));
		buttons.add(rerun);
		buttons.add(newSeed);
		variesSection.add(buttons, "gaptop 10");
		right.add(variesSection);

		JPanel spread = section(null);
		JPanel spreadHead = new JPanel(new MigLayout("ins 0, fillx", "[grow][]"));
		spreadHead.setOpaque(false);
		spreadHead.add(WorkspaceStyle.caps(trans.get("Site.apogeeSpread")));
		// The number font has no Greek letters
		spreadInfo.setFont(WorkspaceStyle.ui(11));
		spreadHead.add(spreadInfo);
		spread.add(spreadHead, "gapbottom 4");
		spread.add(histogram, "h " + px(130) + "!");
		right.add(spread);

		JPanel percentileSection = section(trans.get("Site.percentiles"));
		percentileSection.setBorder(null);
		percentiles.setOpaque(false);
		percentileSection.add(percentiles);
		right.add(percentileSection);
		return right;
	}

	// ---- Left: the site ----

	private void rebuildLeft() {
		left.removeAll();
		if (simulation == null) {
			JPanel none = section(null);
			JLabel title = WorkspaceStyle.text(document.getSelectedConfiguration().getName(), 16, Keys.INK);
			title.setFont(WorkspaceStyle.ui(16, Weight.BOLD));
			none.add(title);
			none.add(wrapping(trans.get("SiteWorkspace.noSimulation")));
			JButton configurations = WorkspaceStyle.link(trans.get("Site.toConfigurations"));
			configurations.addActionListener(e -> frame.showWorkspace(Workspace.CONFIGURATIONS));
			none.add(configurations, "growx 0");
			left.add(none);
			left.revalidate();
			left.repaint();
			return;
		}
		JPanel title = new JPanel(new MigLayout("ins 12 12 4 12, fillx", "[grow][]"));
		title.setOpaque(false);
		String name = simulation.getLaunchSiteName().isEmpty() ? trans.get("Matrix.defaultSite")
				: simulation.getLaunchSiteName();
		JLabel site = WorkspaceStyle.text(name, 16, Keys.INK);
		site.setFont(WorkspaceStyle.ui(16, Weight.BOLD));
		title.add(site, "wmin 0");
		JButton sites = WorkspaceStyle.link(trans.get("Site.sites"));
		sites.setToolTipText(trans.get("Site.sites.ttip"));
		sites.addActionListener(e -> showSites(sites));
		title.add(sites);
		left.add(title);

		JPanel pad = fields(trans.get("Site.pad.title"));
		field(pad, "Site.elevation", new DoubleModel(draft, "LaunchAltitude", UnitGroup.UNITS_DISTANCE));
		field(pad, "Site.latitude", new DoubleModel(draft, "LaunchLatitude", UnitGroup.UNITS_LATITUDE, -90, 90));
		field(pad, "Site.longitude", new DoubleModel(draft, "LaunchLongitude", UnitGroup.UNITS_LONGITUDE, -180, 180));
		field(pad, "Site.railLength", new DoubleModel(draft, "LaunchRodLength", UnitGroup.UNITS_LENGTH, 0));
		field(pad, "Site.railAngle", new DoubleModel(draft, "LaunchRodAngle", UnitGroup.UNITS_ANGLE, 0,
				Math.PI / 3));
		JCheckBox intoWind = check(new BooleanModel(draft, "LaunchIntoWind"), "Site.intoWind");
		pad.add(intoWind, "span, gaptop 2");
		JComponent[] direction = field(pad, "Site.railDirection",
				new DoubleModel(draft, "LaunchRodDirection", UnitGroup.UNITS_ANGLE, 0, 2 * Math.PI));
		for (JComponent c : direction) {
			c.setEnabled(!draft.getLaunchIntoWind());
		}
		intoWind.addActionListener(e -> {
			for (JComponent c : direction) {
				c.setEnabled(!intoWind.isSelected());
			}
		});
		left.add(pad);

		left.add(windSection());
		left.add(forecastSection());

		JPanel air = fields(trans.get("Site.atmosphere"));
		JCheckBox isa = check(new BooleanModel(draft, "ISAAtmosphere"), "Site.isa");
		air.add(isa, "span");
		JComponent[] temperature = field(air, "Site.temperature",
				new DoubleModel(draft, "LaunchTemperature", UnitGroup.UNITS_TEMPERATURE, 0));
		JComponent[] pressure = field(air, "Site.pressure",
				new DoubleModel(draft, "LaunchPressure", UnitGroup.UNITS_PRESSURE, 0));
		JComponent[] humidity = field(air, "Site.humidity",
				new DoubleModel(draft, "LaunchRelativeHumidity", UnitGroup.UNITS_RELATIVE, 0, 1));
		Runnable atmosphere = () -> {
			for (JComponent[] row : List.of(temperature, pressure, humidity)) {
				for (JComponent c : row) {
					c.setEnabled(!draft.isISAAtmosphere());
				}
			}
		};
		atmosphere.run();
		isa.addActionListener(e -> SwingUtilities.invokeLater(atmosphere));
		left.add(air);
		left.revalidate();
		left.repaint();
	}

	private JPanel windSection() {
		JPanel wind = section(trans.get("Site.wind"));
		wind.setLayout(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		boolean levels = draft.getWindModelType() == WindModelType.MULTI_LEVEL;
		if (levels) {
			JPanel table = new JPanel(new MigLayout("wrap 4, ins 0, gap 8 4, fillx",
					"[grow,fill][right][right][right]"));
			table.setOpaque(false);
			for (String key : List.of("Site.wind.alt", "Site.wind.speed", "Site.wind.from", "Site.wind.turb")) {
				table.add(WorkspaceStyle.caps(trans.get(key)));
			}
			for (var level : draft.getMultiLevelWindModel().getLevels()) {
				table.add(mono(UnitGroup.UNITS_DISTANCE.getDefaultUnit().toString(level.getAltitude())));
				table.add(mono(UnitGroup.UNITS_WINDSPEED.getDefaultUnit().toString(level.getSpeed())));
				table.add(mono(UnitGroup.UNITS_ANGLE.toStringUnit(level.getDirection())));
				table.add(mono(UnitGroup.UNITS_RELATIVE.toStringUnit(level.getTurbulenceIntensity())));
			}
			wind.add(table);
			JButton edit = WorkspaceStyle.link(trans.get("Site.wind.editLevels"));
			edit.addActionListener(e -> {
				new MultiLevelWindEditDialog(SwingUtilities.getWindowAncestor(this),
						draft.getMultiLevelWindModel()).setVisible(true);
				rebuildLeft();
			});
			wind.add(edit, "growx 0");
		} else {
			JPanel fields = new JPanel(new MigLayout("wrap 3, ins 0, gap 8 6, fillx", "[grow,fill][" + px(96)
					+ "!][]"));
			fields.setOpaque(false);
			field(fields, "Site.wind.average", new DoubleModel(draft, "WindSpeedAverage", UnitGroup.UNITS_WINDSPEED, 0));
			field(fields, "Site.wind.direction", new DoubleModel(draft, "WindDirection", UnitGroup.UNITS_ANGLE, 0,
					2 * Math.PI));
			field(fields, "Site.wind.turbulence", new DoubleModel(draft, "WindTurbulenceIntensity",
					UnitGroup.UNITS_RELATIVE, 0));
			wind.add(fields);
		}
		JButton mode = WorkspaceStyle.link(trans.get(levels ? "Site.wind.useAverage" : "Site.wind.useLevels"));
		mode.addActionListener(e -> {
			draft.setWindModelType(levels ? WindModelType.AVERAGE : WindModelType.MULTI_LEVEL);
			rebuildLeft();
		});
		wind.add(mode, "growx 0");
		return wind;
	}

	// ---- Launch sites and the forecast ----

	/** Offers the well-known launch sites; picking one fills in the pad's position and elevation. */
	private void showSites(JComponent anchor) {
		javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
		for (LaunchSites.Site known : LaunchSites.US) {
			javax.swing.JMenuItem item = new javax.swing.JMenuItem(known.name() + ", " + known.place());
			item.addActionListener(e -> useSite(known));
			menu.add(item);
		}
		menu.show(anchor, 0, anchor.getHeight());
	}

	private void useSite(LaunchSites.Site known) {
		syncing = true;
		try {
			draft.setLaunchLatitude(known.latitude());
			draft.setLaunchLongitude(known.longitude());
			draft.setLaunchAltitude(known.elevation());
		} finally {
			syncing = false;
		}
		document.startUndo(trans.get("Matrix.editSite"));
		try {
			MatrixEditor.applySite(document, simulation.getFlightConfigurationId(), known.name(), draft);
		} finally {
			document.stopUndo();
		}
		forecast = null;
		rebuildLeft();
		refreshResults();
	}

	/** The forecast loaded for the pad, or null */
	private List<NoaaForecast.Hour> forecast;
	private double forecastLatitude = Double.NaN;
	private double forecastLongitude = Double.NaN;

	private JPanel forecastSection() {
		JPanel panel = section(trans.get("Site.forecast"));
		panel.setLayout(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		double lat = draft.getLaunchLatitude();
		double lon = draft.getLaunchLongitude();
		if (!SiteImagery.covers(lat, lon)) {
			panel.add(wrapping(trans.get("Site.forecast.usOnly")));
			return panel;
		}
		if (forecast == null || lat != forecastLatitude || lon != forecastLongitude) {
			JButton load = WorkspaceStyle.toolButton(trans.get("Site.forecast.get"));
			JLabel status = WorkspaceStyle.text("", 12, Keys.MUTED);
			load.addActionListener(e -> loadForecast(load, status, lat, lon));
			panel.add(load, "growx 0");
			panel.add(status, "wmin 0");
			return panel;
		}
		if (forecast.isEmpty()) {
			panel.add(wrapping(trans.get("Site.forecast.none")));
			return panel;
		}
		java.time.format.DateTimeFormatter format = java.time.format.DateTimeFormatter
				.ofPattern("EEE d MMM, HH:mm").withZone(java.time.ZoneId.systemDefault());
		javax.swing.JComboBox<String> when = new javax.swing.JComboBox<>();
		for (NoaaForecast.Hour hour : forecast) {
			when.addItem(format.format(hour.time()));
		}
		when.setFont(WorkspaceStyle.ui(12.5f));
		panel.add(when);
		javax.swing.JTextArea summary = wrapping("");
		panel.add(summary, "wmin 0");
		JButton use = WorkspaceStyle.toolButton(trans.get("Site.forecast.use"));
		panel.add(use, "growx 0");
		Runnable show = () -> summary.setText(describe(forecast.get(Math.max(0, when.getSelectedIndex()))));
		when.addActionListener(e -> show.run());
		show.run();
		use.addActionListener(e -> {
			NoaaForecast.Hour hour = forecast.get(Math.max(0, when.getSelectedIndex()));
			draft.setWindModelType(WindModelType.AVERAGE);
			draft.setWindSpeedAverage(hour.windSpeed());
			if (Double.isFinite(hour.windFrom())) {
				draft.setWindDirection(hour.windFrom());
			}
			draft.setWindTurbulenceIntensity(hour.turbulence());
			rebuildLeft();
		});
		return panel;
	}

	private void loadForecast(JButton load, JLabel status, double lat, double lon) {
		load.setEnabled(false);
		status.setText(trans.get("Site.forecast.loading"));
		new SwingWorker<List<NoaaForecast.Hour>, Void>() {
			@Override
			protected List<NoaaForecast.Hour> doInBackground() throws Exception {
				return NoaaForecast.fetch(lat, lon);
			}

			@Override
			protected void done() {
				try {
					forecast = get();
					forecastLatitude = lat;
					forecastLongitude = lon;
					rebuildLeft();
				} catch (Exception e) {
					Throwable cause = e.getCause() != null ? e.getCause() : e;
					status.setText(String.format(trans.get("Site.forecast.failed"), cause.getMessage()));
					load.setEnabled(true);
				}
			}
		}.execute();
	}

	/** The wind, gusts, sky and ceiling of a forecast hour, and whether the ceiling is below the apogee. */
	private String describe(NoaaForecast.Hour hour) {
		var speed = UnitGroup.UNITS_WINDSPEED.getDefaultUnit();
		var distance = UnitGroup.UNITS_DISTANCE.getDefaultUnit();
		String from = Double.isFinite(hour.windFrom())
				? UnitGroup.UNITS_ANGLE.getDefaultUnit().toStringUnit(hour.windFrom()) : "-";
		StringBuilder text = new StringBuilder(String.format(trans.get("Site.forecast.wind"),
				speed.toStringUnit(hour.windSpeed()), from,
				Double.isFinite(hour.gust()) ? speed.toStringUnit(hour.gust()) : "-"));
		String sky = Double.isFinite(hour.skyCover())
				? UnitGroup.UNITS_RELATIVE.getDefaultUnit().toStringUnit(hour.skyCover()) : "-";
		text.append('\n').append(Double.isFinite(hour.ceiling())
				? String.format(trans.get("Site.forecast.sky"), sky, distance.toStringUnit(hour.ceiling()))
				: String.format(trans.get("Site.forecast.skyNoCeiling"), sky));
		double apogee = simulation == null || simulation.getSimulatedData() == null ? Double.NaN
				: simulation.getSimulatedData().getMaxAltitude();
		if (Double.isFinite(hour.ceiling()) && apogee > hour.ceiling()) {
			text.append('\n').append(String.format(trans.get("Site.forecast.belowApogee"),
					distance.toStringUnit(apogee)));
		}
		return text.toString();
	}

	private static JLabel mono(String text) {
		JLabel label = WorkspaceStyle.text(text, 12, Keys.INK);
		label.setFont(WorkspaceStyle.mono(12));
		return label;
	}

	private static javax.swing.JTextArea wrapping(String text) {
		javax.swing.JTextArea area = new javax.swing.JTextArea(text);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setEditable(false);
		area.setFocusable(false);
		area.setOpaque(false);
		area.setBorder(null);
		area.setFont(WorkspaceStyle.ui(12.5f));
		area.setForeground(WorkspaceStyle.color(Keys.INK2));
		return area;
	}

	private static JPanel fields(String title) {
		JPanel panel = new JPanel(new MigLayout("wrap 3, fillx, ins 12 12 12 12, gap 8 6",
				"[grow,fill][" + px(96) + "!][]"));
		panel.setBackground(WorkspaceStyle.color(Keys.PANEL));
		panel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		panel.add(WorkspaceStyle.caps(title), "span, gapbottom 4");
		return panel;
	}

	/** Adds a labelled number field with its unit; returns the label, field and unit. */
	private static JComponent[] field(JPanel panel, String key, DoubleModel model) {
		JLabel label = WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK);
		JSpinner spinner = new JSpinner(model.getSpinnerModel());
		spinner.setEditor(new SpinnerEditor(spinner));
		spinner.putClientProperty(FlatClientProperties.STYLE, "buttonStyle: none; arc: 8;"
				+ " borderColor: $OR.ws.inputLine; focusedBorderColor: $OR.ws.accent; focusWidth: 0;"
				+ " innerFocusWidth: 1; padding: 2,6,2,6; buttonArrowColor: $OR.ws.panel;"
				+ " buttonHoverArrowColor: $OR.ws.faint; buttonPressedArrowColor: $OR.ws.muted;"
				+ " buttonDisabledArrowColor: $Spinner.disabledBackground");
		spinner.updateUI();
		if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
			editor.getTextField().setFont(WorkspaceStyle.mono(12.5f, Weight.MEDIUM));
			editor.getTextField().setHorizontalAlignment(SwingConstants.TRAILING);
		}
		UnitSelector unit = new UnitSelector(model);
		unit.setFont(WorkspaceStyle.mono(11));
		unit.setForeground(WorkspaceStyle.color(Keys.MUTED));
		unit.setQuiet(WorkspaceStyle.color(Keys.INPUT_LINE));
		panel.add(label, "wmin 0");
		panel.add(spinner, "growx");
		panel.add(unit);
		return new JComponent[] { label, spinner, unit };
	}

	private static JCheckBox check(BooleanModel model, String key) {
		JCheckBox box = new JCheckBox(model);
		box.setText(trans.get(key));
		box.setFont(WorkspaceStyle.ui(12.5f));
		box.setOpaque(false);
		return box;
	}

	// ---- State ----

	private Simulation simulationFor(FlightConfiguration config) {
		for (Simulation sim : document.getSimulations()) {
			if (config.getId().equals(sim.getFlightConfigurationId())) {
				return sim;
			}
		}
		return null;
	}

	private void update() {
		Simulation sim = simulationFor(document.getSelectedConfiguration());
		if (sim != simulation) {
			cancelRun();
			simulation = sim;
			result = sim == null ? null : LandingDispersionAnalysisCache.get(sim);
			loadDraft();
			rebuildLeft();
		} else if (!applyPending) {
			loadDraft();
		}
		refreshResults();
	}

	private void loadDraft() {
		if (simulation == null) {
			return;
		}
		syncing = true;
		try {
			draft.copyConditionsFrom(simulation.getOptions());
		} finally {
			syncing = false;
		}
	}

	private void draftChanged() {
		if (syncing || simulation == null || applyPending) {
			return;
		}
		applyPending = true;
		SwingUtilities.invokeLater(() -> {
			applyPending = false;
			if (simulation == null) {
				return;
			}
			syncing = true;
			document.startUndo(trans.get("Matrix.editSite"));
			try {
				MatrixEditor.applySite(document, simulation.getFlightConfigurationId(), simulation.getLaunchSiteName(),
						draft);
			} finally {
				document.stopUndo();
				syncing = false;
			}
			if (frame.getRocketPanel() != null) {
				frame.getRocketPanel().refreshConfigurationFlights();
			}
		});
	}

	private MonteCarloSettings settings(boolean freshSeed) {
		MonteCarloSettings saved = simulation.getLandingDispersionSettings();
		if (saved == null && result != null) {
			saved = result.getSettings();
		}
		int seed = ThreadLocalRandom.current().nextInt();
		if (saved == null) {
			return LandingDispersionDialog.defaultSettings(seed);
		}
		if (!freshSeed) {
			return saved;
		}
		MonteCarloSettings.Builder builder = MonteCarloSettings.builder().runCount(saved.getRunCount()).seed(seed)
				.threadCount(saved.getThreadCount());
		saved.getUncertainties().forEach(builder::uncertainty);
		return builder.build();
	}

	private void run(boolean freshSeed) {
		if (simulation == null || worker != null) {
			return;
		}
		MonteCarloSettings settings = settings(freshSeed);
		LandingDispersionDialog.persistSettings(simulation, settings);
		Simulation target = simulation;
		progress = 0;
		worker = new SwingWorker<>() {
			@Override
			protected MonteCarloResult doInBackground() {
				return new MonteCarloSimulationRunner().run(target, settings,
						(completed, total) -> publish((int) Math.round(100.0 * completed / total)));
			}

			@Override
			protected void process(List<Integer> chunks) {
				progress = chunks.get(chunks.size() - 1);
				refreshResults();
			}

			@Override
			protected void done() {
				if (worker != this) {
					return;
				}
				worker = null;
				if (isCancelled()) {
					refreshResults();
					return;
				}
				try {
					MonteCarloResult done = get();
					LandingDispersionAnalysisCache.put(target, done);
					if (target == simulation) {
						result = done;
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException e) {
					Throwable cause = e.getCause() == null ? e : e.getCause();
					JOptionPane.showMessageDialog(SiteWorkspacePanel.this, cause.getLocalizedMessage(),
							trans.get("LandingDispersionDlg.msg.failed.title"), JOptionPane.ERROR_MESSAGE);
				}
				refreshResults();
			}
		};
		worker.execute();
		refreshResults();
	}

	private void cancelRun() {
		if (worker != null) {
			SwingWorker<MonteCarloResult, Integer> running = worker;
			worker = null;
			running.cancel(true);
		}
	}

	@Override
	public void removeNotify() {
		cancelRun();
		super.removeNotify();
	}

	private void openResults() {
		if (simulation == null || result == null) {
			return;
		}
		new LandingDispersionResultsDialog(SwingUtilities.getWindowAncestor(this), simulation.getName(), result,
				RecoveryFieldBoundary.forSimulation(simulation)).setVisible(true);
		refreshResults();
	}

	private void exportCsv() {
		if (result == null) {
			return;
		}
		JFileChooser chooser = new JFileChooser();
		chooser.setSelectedFile(new java.io.File(trans.get("Site.export.file")));
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		try (Writer out = Files.newBufferedWriter(chooser.getSelectedFile().toPath(), StandardCharsets.UTF_8)) {
			LandingDispersionCsvExporter.write(out, result);
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage(), trans.get("Site.export"), JOptionPane.ERROR_MESSAGE);
		}
	}

	// ---- Results ----

	/** Returns the body whose landings to show: the one that lands most often, usually the sustainer. */
	static LandingBody mainBody(MonteCarloResult result) {
		LandingBody best = null;
		int most = -1;
		for (LandingBody body : result.getLandingBodies()) {
			int landed = result.getLandingPoints(body.bodyId()).size();
			if (landed > most) {
				most = landed;
				best = body;
			}
		}
		return best;
	}

	/** Returns a metric of every run that has it, for one body. */
	static double[] metric(MonteCarloResult result, LandingBody body, MonteCarloMetric metric) {
		List<Double> values = new ArrayList<>();
		for (MonteCarloRunResult run : result.getRunResults()) {
			double value = Double.NaN;
			MonteCarloBranchResult branch = body == null ? null : run.getBranchResult(body.bodyId());
			if (branch != null) {
				value = branch.getMetric(metric);
			} else if (metric == MonteCarloMetric.APOGEE_ALTITUDE) {
				value = run.maximumAltitude();
			}
			if (Double.isFinite(value)) {
				values.add(value);
			}
		}
		return values.stream().mapToDouble(Double::doubleValue).toArray();
	}

	private void refreshResults() {
		boolean running = worker != null;
		int runs = result == null ? settingsRunCount() : result.getSettings().getRunCount();
		rerun.setText(String.format(trans.get(result == null ? "Site.run" : "Site.rerun"), runs));
		rerun.setEnabled(simulation != null && !running);
		newSeed.setEnabled(simulation != null && !running);
		fieldButton.setEnabled(result != null);
		exportButton.setEnabled(result != null);

		if (simulation != null) {
			var options = simulation.getOptions();
			view.setWind(options.getWindSpeedAverage(), options.getWindDirection());
			view.setSite(options.getLaunchLatitude(), options.getLaunchLongitude());
			view3d.setSite(options.getLaunchLatitude(), options.getLaunchLongitude());
		}
		refreshVaries();

		LandingBody body = result == null ? null : mainBody(result);
		List<LandingPoint> points = body == null ? List.of() : result.getLandingPoints(body.bodyId());
		RecoveryFieldBoundary field = simulation == null ? null : RecoveryFieldBoundary.forSimulation(simulation);
		String emptyText = simulation == null ? ""
				: running ? String.format(trans.get("Site.running"), progress)
				: String.format(trans.get("Site.empty"), runs);
		view.setLandings(points, field == null ? List.of() : field.vertices(), emptyText);
		List<List<MonteCarloBranchResult.GroundPoint>> paths = new ArrayList<>();
		if (body != null) {
			for (MonteCarloRunResult run : result.getRunResults()) {
				MonteCarloBranchResult branch = run.getBranchResult(body.bodyId());
				if (branch != null && run.getFailureMessage(body.bodyId()) == null && !branch.groundTrack().isEmpty()) {
					paths.add(branch.groundTrack());
				}
			}
		}
		view3d.setScene(paths, nominalPath(), points, field == null ? List.of() : field.vertices(), emptyText);

		if (running) {
			runInfo.setText(String.format(trans.get("Site.running"), progress));
			runInfo.setForeground(WorkspaceStyle.color(Keys.ACCENT));
		} else if (result != null) {
			runInfo.setText(String.format(trans.get("Site.runInfo"), result.getRunResults().size(),
					result.getSettings().getSeed(), result.getElapsedMillis() / 1000.0));
			runInfo.setForeground(WorkspaceStyle.color(Keys.MUTED));
		} else {
			runInfo.setText(simulation == null ? "" : trans.get("Site.notRun"));
			runInfo.setForeground(WorkspaceStyle.color(Keys.MUTED));
		}

		refreshTiles(body, points, field);
		refreshSpread(body);
		revalidate();
		repaint();
	}

	/** The nominal flight's path from the simulation's own results, in metres east, north and up from the pad. */
	private List<MonteCarloBranchResult.GroundPoint> nominalPath() {
		if (simulation == null || simulation.getSimulatedData() == null
				|| simulation.getSimulatedData().getBranchCount() == 0) {
			return List.of();
		}
		var branch = simulation.getSimulatedData().getBranch(0);
		List<Double> east = branch.get(info.openrocket.core.simulation.FlightDataType.TYPE_POSITION_X);
		List<Double> north = branch.get(info.openrocket.core.simulation.FlightDataType.TYPE_POSITION_Y);
		List<Double> up = branch.get(info.openrocket.core.simulation.FlightDataType.TYPE_ALTITUDE);
		if (east == null || north == null || up == null) {
			return List.of();
		}
		int count = Math.min(east.size(), Math.min(north.size(), up.size()));
		int stride = Math.max(1, count / 1500);
		List<MonteCarloBranchResult.GroundPoint> path = new ArrayList<>();
		for (int i = 0; i < count; i += stride) {
			if (Double.isFinite(east.get(i)) && Double.isFinite(north.get(i))) {
				path.add(new MonteCarloBranchResult.GroundPoint(east.get(i), north.get(i), up.get(i)));
			}
		}
		return path;
	}

	private int settingsRunCount() {
		if (simulation != null && simulation.getLandingDispersionSettings() != null) {
			return simulation.getLandingDispersionSettings().getRunCount();
		}
		return MonteCarloSettings.DEFAULT_RUN_COUNT;
	}

	private void refreshVaries() {
		varies.removeAll();
		for (String key : List.of("Site.input", "Site.distribution", "Site.sigma")) {
			varies.add(WorkspaceStyle.caps(trans.get(key)), "gapbottom 4");
		}
		MonteCarloSettings settings = simulation == null ? null : simulation.getLandingDispersionSettings();
		if (settings == null && result != null) {
			settings = result.getSettings();
		}
		if (settings == null) {
			settings = LandingDispersionDialog.defaultSettings(0);
		}
		boolean any = false;
		for (var entry : settings.getUncertainties().entrySet()) {
			if (!(entry.getValue().spread() > 0)) {
				continue;
			}
			any = true;
			varies.add(WorkspaceStyle.text(LandingDispersionDialog.parameterName(entry.getKey()), 12.5f, Keys.INK),
					"wmin 0, gaptop 3");
			varies.add(WorkspaceStyle.text(LandingDispersionDialog.distributionName(entry.getValue().distribution())
					.toLowerCase(java.util.Locale.getDefault()), 12.5f, Keys.INK2), "gaptop 3");
			varies.add(mono(LandingDispersionDialog.spreadText(entry.getKey(), entry.getValue().spread())),
					"gaptop 3");
		}
		if (!any) {
			varies.add(WorkspaceStyle.text(trans.get("Site.nothingVaries"), 12.5f, Keys.MUTED), "span");
		}
	}

	private void refreshTiles(LandingBody body, List<LandingPoint> points, RecoveryFieldBoundary field) {
		tiles.removeAll();
		String dash = "\u2013";
		if (points.isEmpty()) {
			tiles.add(tile(trans.get("Site.tile.inside"), dash, Keys.INK, trans.get("Site.tile.noRuns"), false));
			tiles.add(tile(trans.get("Site.tile.ellipse"), dash, Keys.INK, "", false));
			tiles.add(tile(trans.get("Site.tile.farthest"), dash, Keys.INK, "", false));
			tiles.add(tile(trans.get("Site.tile.landingSpeed"), dash, Keys.INK, "", true));
			return;
		}
		int total = points.size();
		boolean hasField = field != null && field.vertices().size() >= 3;
		if (hasField) {
			int inside = field.countInside(points);
			double share = 100.0 * inside / total;
			tiles.add(tile(trans.get("Site.tile.inside"), new java.text.DecimalFormat("0.0").format(share) + " %",
					share >= 95 ? Keys.GOOD : Keys.WARN, String.format(trans.get("Site.tile.insideOf"), inside, total),
					false));
		} else {
			tiles.add(tile(trans.get("Site.tile.inside"), dash, Keys.INK, trans.get("Site.tile.noField"), false));
		}
		DispersionStatistics statistics = DispersionStatistics.from(points);
		var e1 = statistics.getEllipse(1);
		tiles.add(tile(trans.get("Site.tile.ellipse"), UnitGroup.UNITS_DISTANCE.getDefaultUnit().toString(2 * e1.semiMajor())
				+ " \u00D7 " + UnitGroup.UNITS_DISTANCE.toStringUnit(2 * e1.semiMinor()), Keys.INK,
				String.format(trans.get("Site.tile.axis"), UnitGroup.UNITS_ANGLE.toStringUnit(
						statistics.getMajorAxisBearing())), false));
		LandingPoint farthest = points.get(0);
		for (LandingPoint p : points) {
			if (p.rangeFromPad() > farthest.rangeFromPad()) {
				farthest = p;
			}
		}
		tiles.add(tile(trans.get("Site.tile.farthest"), UnitGroup.UNITS_DISTANCE.toStringUnit(farthest.rangeFromPad()),
				Keys.INK, String.format(trans.get("Site.tile.bearing"), UnitGroup.UNITS_ANGLE.toStringUnit(
						normalize(Math.atan2(farthest.east(), farthest.north())))), false));
		double[] landing = metric(result, body, MonteCarloMetric.LANDING_VELOCITY);
		java.util.Arrays.sort(landing);
		double p95 = DispersionView.Histogram.quantile(landing, 0.95);
		double limit = ((info.openrocket.swing.gui.util.SwingPreferences) Application.getPreferences())
				.getFlightLimitMaxLandingSpeed();
		boolean over = limit > 0 && p95 > limit;
		String detail = limit > 0 ? String.format(trans.get(over ? "Site.tile.over" : "Site.tile.under"),
				UnitGroup.UNITS_VELOCITY.toStringUnit(limit)) : String.format(trans.get("Site.tile.median"),
				UnitGroup.UNITS_VELOCITY.toStringUnit(DispersionView.Histogram.quantile(landing, 0.5)));
		tiles.add(tile(trans.get("Site.tile.landingSpeed"), Double.isFinite(p95)
				? UnitGroup.UNITS_VELOCITY.toStringUnit(p95) : dash, over ? Keys.WARN : Keys.INK, detail, true));
	}

	private static double normalize(double bearing) {
		double b = bearing % (2 * Math.PI);
		return b < 0 ? b + 2 * Math.PI : b;
	}

	private void refreshSpread(LandingBody body) {
		percentiles.removeAll();
		if (result == null) {
			histogram.setValues(new double[0], UnitGroup.UNITS_DISTANCE);
			spreadInfo.setText("");
			percentiles.add(WorkspaceStyle.text(trans.get("Site.tile.noRuns"), 12.5f, Keys.MUTED), "span");
			return;
		}
		double[] apogee = metric(result, body, MonteCarloMetric.APOGEE_ALTITUDE);
		histogram.setValues(apogee, UnitGroup.UNITS_DISTANCE);
		double mean = java.util.Arrays.stream(apogee).average().orElse(Double.NaN);
		double sd = Math.sqrt(java.util.Arrays.stream(apogee).map(v -> (v - mean) * (v - mean)).sum()
				/ Math.max(1, apogee.length - 1));
		spreadInfo.setText(String.format(trans.get("Site.meanSigma"), UnitGroup.UNITS_DISTANCE.getDefaultUnit()
				.toString(mean), UnitGroup.UNITS_DISTANCE.toStringUnit(sd)));

		percentiles.add(new JLabel());
		for (String key : List.of("Site.p5", "Site.p50", "Site.p95")) {
			percentiles.add(WorkspaceStyle.caps(trans.get(key)));
		}
		percentileRow("Site.row.apogee", apogee, UnitGroup.UNITS_DISTANCE);
		percentileRow("Site.row.mach", metric(result, body, MonteCarloMetric.MAXIMUM_MACH), UnitGroup.UNITS_COEFFICIENT);
		percentileRow("Site.row.speed", metric(result, body, MonteCarloMetric.MAXIMUM_VELOCITY), UnitGroup.UNITS_VELOCITY);
		percentileRow("Site.row.landingSpeed", metric(result, body, MonteCarloMetric.LANDING_VELOCITY),
				UnitGroup.UNITS_VELOCITY);
		List<LandingPoint> points = body == null ? List.of() : result.getLandingPoints(body.bodyId());
		percentileRow("Site.row.distance", points.stream().mapToDouble(LandingPoint::rangeFromPad).toArray(),
				UnitGroup.UNITS_DISTANCE);
	}

	private void percentileRow(String key, double[] values, UnitGroup units) {
		double[] sorted = values.clone();
		java.util.Arrays.sort(sorted);
		String unit = units.getDefaultUnit().getUnit();
		JLabel name = WorkspaceStyle.text(trans.get(key) + (unit.isEmpty() ? "" : " " + unit), 12.5f, Keys.INK);
		percentiles.add(name, "wmin 0");
		for (double p : new double[] { 0.05, 0.5, 0.95 }) {
			double v = DispersionView.Histogram.quantile(sorted, p);
			percentiles.add(mono(Double.isFinite(v) ? units.getDefaultUnit().toString(v) : "\u2013"));
		}
	}
}
