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
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.models.wind.WindModelType;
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
import info.openrocket.swing.gui.simulation.LandingDispersionAnalysisCache;
import info.openrocket.swing.gui.simulation.LandingDispersionCsvExporter;
import info.openrocket.swing.gui.simulation.LandingDispersionDialog;
import info.openrocket.swing.gui.simulation.LandingDispersionResultsDialog;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.widgets.WrapRows;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import net.miginfocom.swing.MigLayout;

import static info.openrocket.swing.gui.main.SiteConditionsPanel.column;
import static info.openrocket.swing.gui.main.SiteConditionsPanel.mono;
import static info.openrocket.swing.gui.main.SiteConditionsPanel.scroll;
import static info.openrocket.swing.gui.main.SiteConditionsPanel.section;
import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The Dispersion workspace: where the selected configuration's flights land when the wind, the rail and the rocket
 * vary from run to run, and how much the results spread. The site and conditions themselves are edited beside the
 * Flight workspace's plots; this workspace only sums them up.
 */
class DispersionWorkspacePanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final BasicFrame frame;
	private final OpenRocketDocument document;

	private Simulation simulation;

	/** A read-only summary of the site and conditions the runs start from */
	private final JPanel siteSummary = new JPanel(new MigLayout("wrap 2, fillx, ins 0, gap 8 3", "[][grow,right]"));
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

	DispersionWorkspacePanel(BasicFrame frame, OpenRocketDocument document) {
		super(new BorderLayout());
		this.frame = frame;
		this.document = document;
		setBackground(WorkspaceStyle.color(Keys.PANEL));

		add(buildCenter(), BorderLayout.CENTER);
		JScrollPane rightScroll = scroll(buildRight(), Keys.LINE, 0, 1, 0, 0);
		rightScroll.setPreferredSize(new Dimension(px(320), 0));
		add(rightScroll, BorderLayout.EAST);

		document.getRocket().addComponentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		document.addDocumentChangeListener(e -> SwingUtilities.invokeLater(this::update));
		update();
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

	// ---- Right: the site, what varies, the spread and the percentiles ----

	private JComponent buildRight() {
		JPanel right = column();
		JPanel siteSection = section(null);
		JPanel siteHead = new JPanel(new MigLayout("ins 0, fillx", "[grow][]"));
		siteHead.setOpaque(false);
		siteHead.add(WorkspaceStyle.caps(trans.get("Dispersion.site")));
		JButton editSite = WorkspaceStyle.link(trans.get("Dispersion.editSite"));
		editSite.setToolTipText(trans.get("Dispersion.editSite.ttip"));
		editSite.addActionListener(e -> frame.showSiteConditions());
		siteHead.add(editSite);
		siteSection.add(siteHead, "gapbottom 4");
		siteSummary.setOpaque(false);
		siteSection.add(siteSummary);
		right.add(siteSection);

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
	/** Sums up the pad, wind and atmosphere the runs start from */
	private void refreshSite() {
		siteSummary.removeAll();
		if (simulation == null) {
			siteSummary.add(SiteConditionsPanel.wrapping(trans.get("SiteWorkspace.noSimulation")), "span, growx, wmin 0");
			return;
		}
		SimulationOptions o = simulation.getOptions();
		JLabel name = WorkspaceStyle.text(SiteConditionsPanel.siteName(simulation), 14, Keys.INK);
		name.setFont(WorkspaceStyle.ui(14, Weight.BOLD));
		siteSummary.add(name, "span, wmin 0, gapbottom 2");
		var angle = UnitGroup.UNITS_ANGLE.getDefaultUnit();
		summaryRow("Site.elevation", UnitGroup.UNITS_DISTANCE.toStringUnit(o.getLaunchAltitude()));
		summaryRow("Dispersion.position", UnitGroup.UNITS_LATITUDE.toStringUnit(o.getLaunchLatitude()) + "  "
				+ UnitGroup.UNITS_LONGITUDE.toStringUnit(o.getLaunchLongitude()));
		summaryRow("Dispersion.rail", UnitGroup.UNITS_LENGTH.toStringUnit(o.getLaunchRodLength()) + "  "
				+ angle.toStringUnit(o.getLaunchRodAngle()));
		summaryRow("Dispersion.wind", o.getWindModelType() == WindModelType.MULTI_LEVEL
				? String.format(trans.get("Dispersion.windLevels"), o.getMultiLevelWindModel().getLevels().size())
				: String.format(trans.get("Dispersion.windFrom"),
						UnitGroup.UNITS_WINDSPEED.toStringUnit(o.getWindSpeedAverage()),
						angle.toStringUnit(o.getWindDirection())));
		summaryRow("Site.atmosphere", o.isISAAtmosphere() ? trans.get("Dispersion.isa")
				: UnitGroup.UNITS_TEMPERATURE.toStringUnit(o.getLaunchTemperature()));
	}

	private void summaryRow(String key, String value) {
		siteSummary.add(WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK2));
		siteSummary.add(SiteConditionsPanel.mono(value), "wmin 0");
	}

	private void update() {
		Simulation sim = SiteConditionsPanel.simulationFor(document, document.getSelectedConfiguration());
		if (sim != simulation) {
			cancelRun();
			simulation = sim;
			result = sim == null ? null : LandingDispersionAnalysisCache.get(sim);
		}
		refreshResults();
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
					JOptionPane.showMessageDialog(DispersionWorkspacePanel.this, cause.getLocalizedMessage(),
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
		refreshSite();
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
