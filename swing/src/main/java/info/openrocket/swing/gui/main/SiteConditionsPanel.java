package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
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
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.BooleanModel;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.simulation.MultiLevelWindEditDialog;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import net.miginfocom.swing.MigLayout;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The launch site and conditions of the selected flight configuration: the pad, the wind, the forecast and the
 * atmosphere. Docked beside the Flight workspace's plots, so every change re-flies the rocket in view. A change is
 * applied to every flight at the same site, in one undo step.
 */
class SiteConditionsPanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final BasicFrame frame;
	private final OpenRocketDocument document;

	/** The site being edited */
	private final SimulationOptions draft = new SimulationOptions();
	private boolean syncing;
	private boolean applyPending;
	private Simulation simulation;

	private final JPanel column = column();

	SiteConditionsPanel(BasicFrame frame, OpenRocketDocument document) {
		super(new BorderLayout());
		this.frame = frame;
		this.document = document;
		setBackground(WorkspaceStyle.color(Keys.PANEL));
		JScrollPane scroll = scroll(column, Keys.LINE, 0, 1, 0, 0);
		add(scroll, BorderLayout.CENTER);
		setPreferredSize(new Dimension(px(315), 0));

		draft.addChangeListener(e -> draftChanged());
		document.getRocket().addComponentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		document.addDocumentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		update();
	}

	// ---- Shared look, also used by the Dispersion workspace ----

	static JPanel column() {
		JPanel panel = new JPanel(new MigLayout("wrap 1, fillx, ins 0, gap 0", "[grow,fill]"));
		panel.setBackground(WorkspaceStyle.color(Keys.PANEL));
		return panel;
	}

	static JScrollPane scroll(JComponent content, String lineKey, int top, int left, int bottom, int right) {
		JScrollPane scroll = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createMatteBorder(top, left, bottom, right, WorkspaceStyle.color(lineKey)));
		scroll.getVerticalScrollBar().setUnitIncrement(px(16));
		scroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		return scroll;
	}

	static JPanel section(String title) {
		JPanel section = new JPanel(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		section.setBackground(WorkspaceStyle.color(Keys.PANEL));
		section.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		if (title != null) {
			section.add(WorkspaceStyle.caps(title), "gapbottom 4");
		}
		return section;
	}

	static JLabel mono(String text) {
		JLabel label = WorkspaceStyle.text(text, 12, Keys.INK);
		label.setFont(WorkspaceStyle.mono(12));
		return label;
	}

	static javax.swing.JTextArea wrapping(String text) {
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

	/** The simulation that holds a configuration's site, or null */
	static Simulation simulationFor(OpenRocketDocument document, FlightConfiguration config) {
		for (Simulation sim : document.getSimulations()) {
			if (config.getId().equals(sim.getFlightConfigurationId())) {
				return sim;
			}
		}
		return null;
	}

	/** The name a site is shown under */
	static String siteName(Simulation simulation) {
		return simulation.getLaunchSiteName().isEmpty() ? trans.get("Matrix.defaultSite")
				: simulation.getLaunchSiteName();
	}

	// ---- The editor ----

	private void rebuild() {
		column.removeAll();
		JPanel head = new JPanel(new MigLayout("wrap 1, fillx, ins 10 12 10 12, gap 0 2", "[grow,fill]"));
		head.setBackground(WorkspaceStyle.color(Keys.PANEL));
		head.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		head.add(WorkspaceStyle.caps(trans.get("SiteConditions.title")));
		head.add(WorkspaceStyle.text(String.format(trans.get("SiteConditions.appliesTo"),
				document.getSelectedConfiguration().getName()), 12, Keys.MUTED), "wmin 0");
		int others = sharedWith();
		if (others > 0) {
			head.add(WorkspaceStyle.text(String.format(trans.get(others == 1 ? "SiteConditions.shared.one"
					: "SiteConditions.shared.many"), others), 12, Keys.MUTED), "wmin 0");
		}
		column.add(head);

		if (simulation == null) {
			JPanel none = section(null);
			none.add(wrapping(trans.get("SiteWorkspace.noSimulation")));
			JButton configurations = WorkspaceStyle.link(trans.get("Site.toConfigurations"));
			configurations.addActionListener(e -> frame.showWorkspace(Workspace.CONFIGURATIONS));
			none.add(configurations, "growx 0");
			column.add(none);
			column.revalidate();
			column.repaint();
			return;
		}
		JPanel title = new JPanel(new MigLayout("ins 12 12 4 12, fillx", "[grow][]"));
		title.setOpaque(false);
		JLabel site = WorkspaceStyle.text(siteName(simulation), 16, Keys.INK);
		site.setFont(WorkspaceStyle.ui(16, Weight.BOLD));
		title.add(site, "wmin 0");
		JButton sites = WorkspaceStyle.link(trans.get("Site.sites"));
		sites.setToolTipText(trans.get("Site.sites.ttip"));
		sites.addActionListener(e -> showSites(sites));
		title.add(sites);
		column.add(title);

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
		column.add(pad);

		column.add(windSection());
		column.add(forecastSection());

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
		column.add(air);
		column.revalidate();
		column.repaint();
	}

	/** How many other configurations fly from the same named site, and so change with it */
	private int sharedWith() {
		if (simulation == null || simulation.getLaunchSiteName().isEmpty()) {
			return 0;
		}
		java.util.Set<Object> configs = new java.util.HashSet<>();
		for (Simulation sim : document.getSimulations()) {
			if (simulation.getLaunchSiteName().equals(sim.getLaunchSiteName())
					&& !sim.getFlightConfigurationId().equals(simulation.getFlightConfigurationId())) {
				configs.add(sim.getFlightConfigurationId());
			}
		}
		return configs.size();
	}

	private JPanel windSection() {
		JPanel wind = section(trans.get("Site.wind"));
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
				rebuild();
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
			rebuild();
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
		rebuild();
		refly();
	}

	/** The forecast loaded for the pad, or null */
	private List<NoaaForecast.Hour> forecast;
	private double forecastLatitude = Double.NaN;
	private double forecastLongitude = Double.NaN;

	private JPanel forecastSection() {
		JPanel panel = section(trans.get("Site.forecast"));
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
			rebuild();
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
					rebuild();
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

	private String shownConfiguration;

	private void update() {
		Simulation sim = simulationFor(document, document.getSelectedConfiguration());
		String config = document.getSelectedConfiguration().getName();
		if (sim != simulation || !config.equals(shownConfiguration)) {
			simulation = sim;
			shownConfiguration = config;
			loadDraft();
			rebuild();
		} else if (!applyPending) {
			loadDraft();
		}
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
			refly();
		});
	}

	/** Re-fly the configurations, so the plots show the new conditions */
	private void refly() {
		if (frame.getRocketPanel() != null) {
			frame.getRocketPanel().refreshConfigurationFlights();
		}
	}
}
