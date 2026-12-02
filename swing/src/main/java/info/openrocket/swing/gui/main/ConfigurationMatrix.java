package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.DeploymentConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfigurableComponent;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.RecoveryDevice;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.ModID;
import info.openrocket.swing.gui.main.MatrixLook.Cell;
import info.openrocket.swing.gui.main.MatrixLook.Column;
import info.openrocket.swing.gui.main.MatrixLook.Group;
import info.openrocket.swing.gui.main.MatrixLook.Kind;
import info.openrocket.swing.gui.simulation.SimulationWorker;
import info.openrocket.swing.gui.plot.analysis.FlightAnalysisDialog;
import info.openrocket.swing.gui.scalefigure.FlightOverview;
import info.openrocket.swing.gui.scalefigure.FlightResultsStrip.Limit;
import info.openrocket.swing.gui.scalefigure.FlightResultsStrip.Metric;
import info.openrocket.swing.gui.scalefigure.RocketPanel;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Tone;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import info.openrocket.swing.gui.util.SwingPreferences;
import net.miginfocom.swing.MigLayout;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

class ConfigurationMatrix extends JPanel {
	private static final Translator trans = Application.getTranslator();
	private static final String[] HEADERS = { "simpanel.col.Configuration", "simpanel.col.Status",
			"edtmotorconfdlg.lbl.Motortab", "Matrix.ignition", "edtmotorconfdlg.lbl.Recoverytab",
			"edtmotorconfdlg.lbl.Stagetab", "Matrix.site", "FlightStrip.RailExit", "RocketInfo.Apogee",
			"FlightStrip.MaxMach", "FlightStrip.MinStability", "FlightStrip.MaxStability",
			"FlightStrip.LandingSpeed", "FlightStrip.LandingDrift", "simpanel.col.Warnings" };
	private final OpenRocketDocument document;
	private final BasicFrame frame;
	private final boolean workspaceLook;
	private final List<Row> rows = new ArrayList<>();
	private final List<Column> columns = new ArrayList<>();
	private final AbstractTableModel model;
	private final JTable table;
	private final JPanel detail = new JPanel(new BorderLayout());
	private final JSplitPane split;
	private final JButton analysis = new JButton(trans.get("FlightAnalysis.Title"));
	private final JButton dispersion = new JButton(trans.get("simpanel.but.landingDispersion"));
	private final JLabel summary = WorkspaceStyle.text("", 12, Keys.MUTED);
	private final JPanel aside = new JPanel(new MigLayout("wrap 1, fillx, ins 0, gap 0", "[grow,fill]"));
	private JComponent asideEditor;
	private Runnable showTables;
	private boolean refreshPending;
	private FlightConfiguration editing;
	private ModID editRevision;
	private int editColumn;
	// Files can contain named configurations without a saved simulation.
	private final Map<FlightConfigurationId, Simulation> previews = new HashMap<>();
	private ModID previewRevision;
	private SimulationWorker previewWorker;
	private FlightConfigurationId previewId;

	private record Row(FlightConfiguration config, Simulation sim, FlightData data, boolean pending,
			List<String> cells, List<String> warnings) {}

	ConfigurationMatrix(BasicFrame frame, OpenRocketDocument document) {
		this(frame, document, false);
	}

	/**
	 * @param workspaceLook	whether to draw the matrix as in the workspace shell, with one column per motor mount
	 * 						and recovery device, and the checks of the selected flight beside it
	 */
	ConfigurationMatrix(BasicFrame frame, OpenRocketDocument document, boolean workspaceLook) {
		super(new BorderLayout());
		this.frame = frame;
		this.document = document;
		this.workspaceLook = workspaceLook;
		this.model = workspaceLook ? new WorkspaceModel() : new MatrixModel();
		this.table = new JTable(model) {
			@Override public String getToolTipText(java.awt.event.MouseEvent event) {
				int row = rowAtPoint(event.getPoint());
				int column = columnAtPoint(event.getPoint());
				return row < 0 || column < 0 ? null : getValueAt(row, column).toString();
			}

			@Override public boolean getScrollableTracksViewportWidth() {
				// Fill the width when the columns fit, and scroll when they do not
				return ConfigurationMatrix.this.workspaceLook && getParent() != null
						&& getPreferredSize().width < getParent().getWidth();
			}
		};
		this.split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), null);
		table.setCellSelectionEnabled(true);
		table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		table.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) selectCell();
		});
		table.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) selectCell();
		});
		table.addMouseListener(new java.awt.event.MouseAdapter() {
			@Override public void mouseClicked(java.awt.event.MouseEvent event) {
				selectCell();
				if (event.getClickCount() == 2) openAnalysis();
			}
		});
		document.addDocumentChangeListener(event -> SwingUtilities.invokeLater(this::scheduleRefresh));
		if (workspaceLook) {
			buildWorkspaceLook();
		} else {
			buildLegacyLook();
		}
	}

	private void buildLegacyLook() {
		add(split, BorderLayout.CENTER);
		JButton newFlight = new JButton(trans.get("edtmotorconfdlg.but.Newconfiguration"));
		newFlight.addActionListener(event -> addConfiguration(newFlight.getText()));
		JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
		controls.add(newFlight);
		controls.add(dispersion);
		controls.add(analysis);
		analysis.setEnabled(false);
		analysis.addActionListener(e -> openAnalysis());
		dispersion.setEnabled(false);
		dispersion.addActionListener(e -> {
			var sim = selectedSimulation();
			if (sim != null) new info.openrocket.swing.gui.simulation.LandingDispersionDialog(frame, sim).setVisible(true);
		});
		add(controls, BorderLayout.NORTH);
		split.setResizeWeight(0.72);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		for (int i = 0; i < HEADERS.length; i++) {
			var col = table.getColumnModel().getColumn(i);
			col.setPreferredWidth(Math.max(i < 7 ? 100 : 68,
					table.getFontMetrics(table.getFont()).stringWidth(col.getHeaderValue().toString()) + 18));
		}
	}

	private void buildWorkspaceLook() {
		setBackground(WorkspaceStyle.color(Keys.PANEL));
		JPanel bar = new JPanel(new MigLayout("ins 10 12 10 12, gap 8, aligny center, fillx",
				"[][]push[][][][][][]"));
		bar.setBackground(WorkspaceStyle.color(Keys.PANEL));
		bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		bar.add(WorkspaceStyle.text(trans.get("Matrix.title"), 16, Keys.INK), "gapright 8");
		((JLabel) bar.getComponent(0)).setFont(WorkspaceStyle.ui(16, Weight.BOLD));
		summary.setFont(WorkspaceStyle.mono(12));
		bar.add(summary, "wmin 0");
		JCheckBox rerun = new JCheckBox(trans.get("Matrix.rerun"), preferences().computeFlightInBackground());
		rerun.setFont(WorkspaceStyle.ui(12.5f));
		rerun.setOpaque(false);
		rerun.addActionListener(e -> {
			preferences().setComputeFlightInBackground(rerun.isSelected());
			if (frame.getRocketPanel() != null) frame.getRocketPanel().refreshConfigurationFlights();
			refresh();
		});
		bar.add(rerun);
		JButton add = WorkspaceStyle.toolButton(trans.get("Matrix.add"));
		add.addActionListener(e -> addConfiguration(trans.get("edtmotorconfdlg.but.Newconfiguration")));
		JButton duplicate = WorkspaceStyle.toolButton(trans.get("Matrix.duplicate"));
		duplicate.addActionListener(e -> duplicateConfiguration());
		JButton card = WorkspaceStyle.toolButton(trans.get("Matrix.flightCard"));
		card.setToolTipText(trans.get("Matrix.flightCard.ttip"));
		card.addActionListener(e -> frame.printAction());
		JButton export = WorkspaceStyle.toolButton(trans.get("Matrix.export"));
		export.setToolTipText(trans.get("Matrix.export.ttip"));
		export.addActionListener(e -> exportCsv());
		JButton more = WorkspaceStyle.toolButton("\u22EF");
		more.setToolTipText(trans.get("Matrix.more"));
		more.addActionListener(e -> {
			JPopupMenu menu = new JPopupMenu();
			JMenuItem tables = new JMenuItem(trans.get("Matrix.tables"));
			tables.setEnabled(showTables != null);
			tables.addActionListener(a -> showTables.run());
			menu.add(tables);
			JMenuItem dispersionItem = new JMenuItem(trans.get("simpanel.but.landingDispersion"));
			dispersionItem.setEnabled(selectedSimulation() != null);
			dispersionItem.addActionListener(a -> new info.openrocket.swing.gui.simulation.LandingDispersionDialog(
					frame, selectedSimulation()).setVisible(true));
			menu.add(dispersionItem);
			menu.show(more, 0, more.getHeight());
		});
		bar.add(add);
		bar.add(duplicate);
		bar.add(card);
		bar.add(export);
		bar.add(more);
		add(bar, BorderLayout.NORTH);

		table.setTableHeader(new MatrixLook.Header(table.getColumnModel(),
				index -> index >= 0 && index < columns.size() ? columns.get(index) : null));
		table.setDefaultRenderer(Object.class, new MatrixLook.CellRenderer());
		table.setRowHeight(MatrixLook.rowHeight());
		table.setShowGrid(false);
		table.setIntercellSpacing(new java.awt.Dimension(0, 0));
		table.setFillsViewportHeight(true);
		table.setBackground(WorkspaceStyle.color(Keys.PANEL));
		table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
		JScrollPane tableScroll = new JScrollPane(table);
		tableScroll.setBorder(BorderFactory.createEmptyBorder());
		tableScroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		add(tableScroll, BorderLayout.CENTER);

		aside.setBackground(WorkspaceStyle.color(Keys.PANEL));
		JScrollPane asideScroll = new JScrollPane(aside, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		asideScroll.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, WorkspaceStyle.color(Keys.LINE)));
		asideScroll.setPreferredSize(new java.awt.Dimension(px(340), 0));
		asideScroll.getVerticalScrollBar().setUnitIncrement(px(16));
		add(asideScroll, BorderLayout.EAST);
	}

	/** Sets the action that shows the motor, recovery and simulation tables that the matrix replaces. */
	void setShowTables(Runnable showTables) {
		this.showTables = showTables;
	}

	private static SwingPreferences preferences() {
		return (SwingPreferences) Application.getPreferences();
	}

	private void addConfiguration(String undoName) {
		document.startUndo(undoName);
		try {
			var rocket = document.getRocket();
			var config = rocket.createFlightConfiguration(null);
			rocket.setSelectedConfiguration(config.getId());
			var simulation = new Simulation(document, rocket);
			simulation.setFlightConfigurationId(config.getId());
			simulation.setName(document.getNextSimulationName());
			document.addSimulation(simulation);
		} finally {
			document.stopUndo();
		}
		refresh();
		selectRow(document.getSelectedConfiguration().getId());
	}

	/** Copies the selected configuration, with its motors, recovery, separation and launch site. */
	private void duplicateConfiguration() {
		var rocket = document.getRocket();
		int selected = table.getSelectedRow();
		FlightConfiguration source = selected >= 0 && selected < rows.size() ? rows.get(selected).config
				: document.getSelectedConfiguration();
		FlightConfigurationId sourceId = source.getId();
		Simulation sourceSim = simulationOf(sourceId);
		document.startUndo(trans.get("Matrix.duplicate"));
		try {
			FlightConfiguration copy = source.copy(null);
			FlightConfigurationId id = copy.getId();
			for (RocketComponent part : rocket) {
				if (part instanceof FlightConfigurableComponent configurable) {
					configurable.copyFlightConfiguration(sourceId, id);
				}
			}
			rocket.setFlightConfiguration(id, copy);
			rocket.setSelectedConfiguration(id);
			Simulation simulation = new Simulation(document, rocket);
			simulation.setFlightConfigurationId(id);
			simulation.setName(document.getNextSimulationName());
			if (sourceSim != null) {
				simulation.setLaunchSiteName(sourceSim.getLaunchSiteName());
				simulation.getOptions().copyConditionsFrom(sourceSim.getOptions());
			}
			document.addSimulation(simulation);
		} finally {
			document.stopUndo();
		}
		refresh();
		selectRow(document.getSelectedConfiguration().getId());
	}

	private void selectRow(FlightConfigurationId id) {
		int index = document.getRocket().getIds().indexOf(id);
		if (index >= 0) table.changeSelection(index, 0, false, false);
	}

	/** Writes the matrix as shown to a CSV file. */
	private void exportCsv() {
		JFileChooser chooser = new JFileChooser();
		chooser.setSelectedFile(new java.io.File(trans.get("Matrix.title") + ".csv"));
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
		try (Writer out = Files.newBufferedWriter(chooser.getSelectedFile().toPath(), StandardCharsets.UTF_8)) {
			List<String> header = new ArrayList<>();
			for (Column column : columns) {
				header.add(column.unit() == null ? column.title() : column.title() + " (" + column.unit() + ")");
			}
			out.write(csvLine(header));
			for (int row = 0; row < rows.size(); row++) {
				List<String> values = new ArrayList<>();
				for (int column = 0; column < columns.size(); column++) {
					values.add(model.getValueAt(row, column).toString());
				}
				out.write(csvLine(values));
			}
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage(), trans.get("Matrix.export"), JOptionPane.ERROR_MESSAGE);
		}
	}

	static String csvLine(List<String> values) {
		StringBuilder line = new StringBuilder();
		for (String value : values) {
			if (!line.isEmpty()) line.append(',');
			String text = value == null ? "" : value;
			if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
				text = "\"" + text.replace("\"", "\"\"") + "\"";
			}
			line.append(text);
		}
		return line.append(System.lineSeparator()).toString();
	}

	private void openAnalysis() {
		var sim = selectedSimulation();
		if (sim != null) FlightAnalysisDialog.open(frame, document, sim);
	}

	private void scheduleRefresh() {
		if (refreshPending || !isShowing()) return;
		refreshPending = true;
		SwingUtilities.invokeLater(() -> {
			refreshPending = false;
			if (isShowing()) refresh();
		});
	}

	void refresh() {
		ModID revision = document.getRocket().getFunctionalModID();
		if (previewRevision != revision) {
			cancelPreview();
			previews.clear();
			previewRevision = revision;
		}
		List<FlightConfigurationId> ids = document.getRocket().getIds();
		boolean structureChanged = !ids.equals(rows.stream().map(row -> row.config.getId()).toList());
		rows.clear();
		for (var id : ids) {
			var config = document.getRocket().getFlightConfiguration(id);
			Simulation sim = simulationOf(id);
			if (sim == null && config.hasMotors() && preferences().computeFlightInBackground()) {
				sim = previews.get(id);
				if (sim == null && previewWorker == null) startPreview(id);
			}
			rows.add(row(config, sim));
		}
		if (editing != null && (editRevision != document.getRocket().getModID()
				|| document.getRocket().getFlightConfiguration(editing.getId()) != editing)) {
			closeEditor();
		}
		boolean columnsChanged = workspaceLook && updateColumns();
		if (columnsChanged) {
			closeEditor();
			model.fireTableStructureChanged();
			for (int i = 0; i < columns.size(); i++) {
				table.getColumnModel().getColumn(i).setPreferredWidth(columns.get(i).width());
				table.getColumnModel().getColumn(i).setMinWidth(px(56));
			}
		} else if (structureChanged) {
			closeEditor();
			model.fireTableDataChanged();
		} else if (!rows.isEmpty()) {
			model.fireTableRowsUpdated(0, rows.size() - 1);
		}
		if (workspaceLook) {
			int selected = ids.indexOf(document.getSelectedConfiguration().getId());
			if (table.getSelectedRow() < 0 && selected >= 0) {
				table.changeSelection(selected, 0, false, false);
			}
			updateSummary();
			updateAside();
		}
	}

	private Simulation simulationOf(FlightConfigurationId id) {
		return document.getSimulations().stream().filter(s -> s.getId().equals(id)).findFirst().orElse(null);
	}

	private void startPreview(FlightConfigurationId id) {
		Simulation simulation = new Simulation(document.getRocket().copyWithOriginalID());
		simulation.setFlightConfigurationId(id);
		previewId = id;
		previewWorker = new SimulationWorker(simulation) {
			@Override
			protected void simulationDone() {
				if (this != previewWorker) return;
				previews.put(id, simulation);
				previewWorker = null;
				previewId = null;
				scheduleRefresh();
			}

			@Override
			protected void simulationInterrupted(Throwable failure) {
				simulationDone();
			}
		};
		previewWorker.execute();
	}

	private void cancelPreview() {
		if (previewWorker != null) {
			previewWorker.cancel(true);
			previewWorker = null;
			previewId = null;
		}
	}

	@Override
	public void removeNotify() {
		cancelPreview();
		super.removeNotify();
	}

	private Row row(FlightConfiguration config, Simulation sim) {
		List<String> cells = new ArrayList<>();
		cells.add(config.getName());
		boolean pending = config.getId().equals(previewId) || sim != null && frame.getRocketPanel() != null && frame.getRocketPanel().isFlightQueued(sim);
		cells.add(!config.hasMotors() ? trans.get("FlightStrip.NoMotors") : pending ? trans.get("RocketInfo.Calculating")
				: sim == null ? trans.get("FlightStrip.NoSimulation") : sim.getStatus().toString());
		var id = config.getId();
		List<String> motors = new ArrayList<>(), ignition = new ArrayList<>(), recovery = new ArrayList<>(), stages = new ArrayList<>();
		for (var part : config.getActiveComponents()) {
			if (part instanceof MotorMount mount && mount.isMotorMount()) {
				var motor = mount.getMotorConfig(id);
				motors.add(motor.toMotorName());
				ignition.add(motor.getIgnitionEvent().toString());
			}
			if (part instanceof RecoveryDevice device) {
				recovery.add(device.getDeploymentConfigurations().get(id).getDeployEvent().toString());
			}
			if (part instanceof AxialStage stage && stage.getStageNumber() > 0) {
				stages.add(part.getName() + " (" + stage.getSeparationConfigurations().get(id).getSeparationEvent() + ")");
			}
		}
		for (var items : List.of(motors, ignition, recovery, stages)) cells.add(String.join(", ", items));
		cells.add(sim == null ? "" : sim.getLaunchSiteName());
		var data = sim != null && !pending && Simulation.isStatusUpToDate(sim.getStatus()) ? sim.getSimulatedData() : null;
		var overview = FlightOverview.of(data, preferences());
		cells.addAll(overview.values());
		List<String> warnings = new ArrayList<>(overview.warnings());
		if (data != null) data.getWarningSet().forEach(w -> warnings.add(w.toString()));
		cells.add(data == null ? "" : String.valueOf(warnings.size()));
		return new Row(config, sim, data, pending, cells, warnings);
	}

	// ---- Workspace look: columns and cells ----

	/** Rebuilds the column list from the rocket's parts. Returns whether it changed. */
	private boolean updateColumns() {
		List<Column> next = new ArrayList<>();
		next.add(new Column(Kind.NAME, Group.CONFIGURATION, trans.get("Matrix.col.name"), null, null));
		List<Column> recovery = new ArrayList<>(), stages = new ArrayList<>();
		for (RocketComponent part : document.getRocket()) {
			if (part instanceof MotorMount mount && mount.isMotorMount()) {
				next.add(new Column(Kind.MOTOR, Group.CONFIGURATION, part.getName() + " "
						+ UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(mount.getMotorMountDiameter()), null, part));
			} else if (part instanceof RecoveryDevice) {
				String size = part instanceof Parachute chute
						? " " + UnitGroup.UNITS_LENGTH.toStringUnit(chute.getDiameter()) : "";
				recovery.add(new Column(Kind.RECOVERY, Group.RECOVERY, part.getName() + size, null, part));
			} else if (part instanceof AxialStage stage && stage.getStageNumber() > 0) {
				stages.add(new Column(Kind.STAGE, Group.STAGES, part.getName(), null, part));
			}
		}
		next.addAll(recovery);
		next.addAll(stages);
		next.add(new Column(Kind.SITE, Group.SITE, trans.get("Matrix.site"), null, null));
		next.add(result(Kind.RAIL, "Matrix.col.rail", Metric.RAIL_EXIT));
		next.add(result(Kind.APOGEE, "Matrix.col.apogee", Metric.APOGEE));
		next.add(result(Kind.MACH, "Matrix.col.mach", null));
		next.add(result(Kind.STABILITY, "Matrix.col.stability", Metric.MIN_STABILITY));
		next.add(result(Kind.LANDING, "Matrix.col.landing", Metric.LANDING));
		next.add(new Column(Kind.CHECKS, Group.RESULTS, trans.get("Matrix.col.checks"), null, null));
		if (next.equals(columns)) return false;
		columns.clear();
		columns.addAll(next);
		return true;
	}

	private static Column result(Kind kind, String title, Metric metric) {
		String unit = metric == null ? null : metric.units().getDefaultUnit().getUnit();
		return new Column(kind, Group.RESULTS, trans.get(title), unit, null);
	}

	private Cell cell(Row row, Column column) {
		FlightConfigurationId id = row.config.getId();
		boolean active = column.part() == null || row.config.isComponentActive(column.part());
		if (!active) return Cell.text(trans.get("Matrix.notFlown"));
		return switch (column.kind()) {
			case NAME -> nameCell(row);
			case MOTOR -> motorCell((MotorMount) column.part(), id);
			case RECOVERY -> recoveryCell((RecoveryDevice) column.part(), id);
			case STAGE -> stageCell((AxialStage) column.part(), id);
			case SITE -> siteCell(row.sim);
			case RAIL -> number(row, Metric.RAIL_EXIT);
			case APOGEE -> number(row, Metric.APOGEE);
			case MACH -> number(row, Metric.MACH);
			case STABILITY -> stabilityCell(row);
			case LANDING -> landingCell(row);
			case CHECKS -> checksCell(row);
		};
	}

	private Cell nameCell(Row row) {
		String marker, key, status;
		if (!row.config.hasMotors()) {
			marker = "\u25CB";
			key = Keys.FAINT;
			status = trans.get("Matrix.status.noMotor");
		} else if (row.pending) {
			marker = "\u25D0";
			key = Keys.ACCENT;
			status = trans.get("Matrix.status.running");
		} else if (row.sim == null) {
			marker = "\u25CB";
			key = Keys.FAINT;
			status = trans.get("Matrix.status.notRun");
		} else if (row.data != null) {
			marker = "\u25CF";
			key = Keys.GOOD;
			status = trans.get("Matrix.status.current");
		} else if (row.sim.getStatus() == Simulation.Status.OUTDATED
				|| row.sim.getStatus() == Simulation.Status.NOT_SIMULATED) {
			marker = "\u25CB";
			key = Keys.WARN;
			status = trans.get("Matrix.status.outdated");
		} else {
			marker = "!";
			key = Keys.BAD;
			status = trans.get("Matrix.status.failed");
		}
		if (row.config.getId().equals(document.getSelectedConfiguration().getId())) {
			status = status + " / " + trans.get("Matrix.status.active");
		}
		return Cell.name(row.config.getName(), marker, key, status);
	}

	private static Cell motorCell(MotorMount mount, FlightConfigurationId id) {
		var config = mount.getMotorConfig(id);
		if (config.getMotor() == null) return Cell.text(trans.get("Matrix.noMotor"));
		String ignition = trans.get("Matrix.ignition." + config.getIgnitionEvent().name());
		if (config.getIgnitionDelay() > 0) {
			ignition += " +" + UnitGroup.UNITS_SHORT_TIME.toStringUnit(config.getIgnitionDelay());
		}
		String delay = !Double.isFinite(config.getEjectionDelay()) || config.getEjectionDelay() == Motor.PLUGGED_DELAY
				? trans.get("Matrix.pluggedShort")
				: String.format(trans.get("Matrix.delayValue"),
						UnitGroup.UNITS_SHORT_TIME.toStringUnit(config.getEjectionDelay()));
		return Cell.box(config.toMotorName(), ignition + " / " + delay);
	}

	private static Cell recoveryCell(RecoveryDevice device, FlightConfigurationId id) {
		DeploymentConfiguration deploy = device.getDeploymentConfigurations().get(id);
		var event = deploy.getDeployEvent();
		if (event == DeploymentConfiguration.DeployEvent.NEVER) return Cell.text(event.toString());
		String delay = deploy.getDeployDelay() > 0 ? String.format(trans.get("Matrix.afterDelay"),
				UnitGroup.UNITS_SHORT_TIME.toStringUnit(deploy.getDeployDelay())) : null;
		if (event == DeploymentConfiguration.DeployEvent.ALTITUDE) {
			String sub = trans.get("Matrix.deploy.altitude");
			return Cell.box(UnitGroup.UNITS_DISTANCE.toStringUnit(deploy.getDeployAltitude()),
					delay == null ? sub : sub + " / " + delay);
		}
		return Cell.box(event.toString(), delay);
	}

	private static Cell stageCell(AxialStage stage, FlightConfigurationId id) {
		var separation = stage.getSeparationConfigurations().get(id);
		String delay = separation.getSeparationDelay() > 0 ? String.format(trans.get("Matrix.afterDelay"),
				UnitGroup.UNITS_SHORT_TIME.toStringUnit(separation.getSeparationDelay())) : null;
		return Cell.box(separation.getSeparationEvent().toString(), delay);
	}

	private static Cell siteCell(Simulation sim) {
		if (sim == null) return Cell.text(trans.get("Matrix.defaultSite"));
		String name = sim.getLaunchSiteName().isEmpty() ? trans.get("Matrix.defaultSite") : sim.getLaunchSiteName();
		var options = sim.getOptions();
		return Cell.box(name, String.format(trans.get("Matrix.wind"),
				UnitGroup.UNITS_WINDSPEED.toStringUnit(options.getWindSpeedAverage()),
				UnitGroup.UNITS_ANGLE.toStringUnit(options.getWindDirection())));
	}

	private static String shown(Metric metric, double value) {
		return metric.units().getDefaultUnit().toString(value);
	}

	private static boolean broken(Metric metric, double value) {
		for (var entry : RocketPanel.flightLimits(preferences()).entrySet()) {
			if (entry.getKey().metric() == metric && entry.getKey().isBrokenBy(value, entry.getValue())) return true;
		}
		return false;
	}

	private static Cell waiting(Row row) {
		return Cell.number(row.pending ? "\u2026" : "", false);
	}

	private static Cell number(Row row, Metric metric) {
		double value = metric.of(row.data);
		if (!Double.isFinite(value)) return waiting(row);
		return Cell.number(shown(metric, value), broken(metric, value));
	}

	private static Cell stabilityCell(Row row) {
		double min = Metric.MIN_STABILITY.of(row.data), max = Metric.MAX_STABILITY.of(row.data);
		if (!Double.isFinite(min) || !Double.isFinite(max)) return waiting(row);
		return Cell.number(shown(Metric.MIN_STABILITY, min) + " \u2192 " + shown(Metric.MAX_STABILITY, max),
				broken(Metric.MIN_STABILITY, min) || broken(Metric.MAX_STABILITY, max));
	}

	private static Cell landingCell(Row row) {
		double speed = Metric.LANDING.of(row.data), drift = Metric.DRIFT.of(row.data);
		if (!Double.isFinite(speed)) return waiting(row);
		String text = shown(Metric.LANDING, speed);
		if (Double.isFinite(drift)) text += " / " + Metric.DRIFT.units().toStringUnit(drift);
		return Cell.number(text, broken(Metric.LANDING, speed));
	}

	private static Cell checksCell(Row row) {
		if (row.data == null) {
			return row.pending ? Cell.pill(trans.get("Matrix.status.running"), Tone.NEUTRAL) : Cell.EMPTY;
		}
		if (row.warnings.isEmpty()) return Cell.pill("\u2713 " + trans.get("Matrix.checks.clear"), Tone.GOOD);
		if (row.warnings.size() == 1) return Cell.pill("! " + row.warnings.get(0), Tone.WARN);
		return Cell.pill("! " + String.format(trans.get("Matrix.checks.notes"), row.warnings.size()), Tone.WARN);
	}

	// ---- Workspace look: summary and the side panel ----

	private void updateSummary() {
		var rocket = document.getRocket();
		int mounts = 0, devices = 0;
		for (RocketComponent part : rocket) {
			if (part instanceof MotorMount mount && mount.isMotorMount()) mounts++;
			if (part instanceof RecoveryDevice) devices++;
		}
		summary.setText(String.join(" / ", count(rows.size(), "Matrix.count.configurations"),
				count(rocket.getStageCount(), "Matrix.count.stages"), count(mounts, "Matrix.count.mounts"),
				count(devices, "Matrix.count.devices")));
	}

	private static String count(int n, String key) {
		return String.format(trans.get(n == 1 ? key + ".one" : key), n);
	}

	private JPanel section(String title) {
		JPanel section = new JPanel(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		section.setBackground(WorkspaceStyle.color(Keys.PANEL));
		section.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		section.add(WorkspaceStyle.caps(title), "gapbottom 4");
		return section;
	}

	private static JTextArea wrapping(String text) {
		JTextArea area = new JTextArea(text);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setEditable(false);
		area.setFocusable(false);
		area.setOpaque(false);
		area.setBorder(null);
		area.setFont(WorkspaceStyle.ui(12.5f));
		area.setForeground(WorkspaceStyle.color(Keys.INK));
		return area;
	}

	private static JLabel glyph(boolean good) {
		JLabel mark = WorkspaceStyle.text(good ? "\u2713" : "!", 12.5f, good ? Keys.GOOD : Keys.WARN);
		mark.setFont(WorkspaceStyle.ui(12.5f, Weight.BOLD));
		return mark;
	}

	private Row selectedRow() {
		int selected = table.getSelectedRow();
		if (selected >= 0 && selected < rows.size()) return rows.get(selected);
		var id = document.getSelectedConfiguration().getId();
		return rows.stream().filter(row -> row.config.getId().equals(id)).findFirst().orElse(null);
	}

	/** Rebuilds the side panel: the open cell editor, then checks, limits and launch sites. */
	private void updateAside() {
		aside.removeAll();
		if (asideEditor != null) aside.add(asideEditor);
		Row row = selectedRow();
		if (row != null) aside.add(checksSection(row));
		aside.add(limitsSection());
		aside.add(sitesSection());
		aside.revalidate();
		aside.repaint();
	}

	private JPanel checksSection(Row row) {
		JPanel section = section(String.format(trans.get("Matrix.checksFor"), row.config.getName()));
		JPanel lines = new JPanel(new MigLayout("wrap 2, ins 0, gap 6 6, fillx", "[" + px(16) + "!][grow,fill]"));
		lines.setOpaque(false);
		if (row.data == null) {
			lines.add(WorkspaceStyle.text(row.pending ? trans.get("Matrix.status.running")
					: trans.get("Matrix.checks.none"), 12.5f, Keys.MUTED), "span");
		} else {
			var limits = RocketPanel.flightLimits(preferences());
			for (var entry : limits.entrySet()) {
				if (!(entry.getValue() > 0)) continue;
				Limit limit = entry.getKey();
				Metric metric = limit.metric();
				double value = metric.of(row.data);
				if (!Double.isFinite(value)) continue;
				boolean good = !limit.isBrokenBy(value, entry.getValue());
				String need = String.format(trans.get(limit.limitText()), metric.units().toStringUnit(entry.getValue()));
				lines.add(glyph(good), "aligny top");
				lines.add(wrapping(String.format(trans.get("Matrix.check"), trans.get(metricLabel(limit)),
						metric.units().toStringUnit(value), need)), "wmin 0");
			}
			row.data.getWarningSet().forEach(warning -> {
				lines.add(glyph(false), "aligny top");
				lines.add(wrapping(warning.toString()), "wmin 0");
			});
			if (lines.getComponentCount() == 0) {
				lines.add(WorkspaceStyle.text(trans.get("Matrix.checks.noLimits"), 12.5f, Keys.MUTED), "span");
			}
		}
		section.add(lines);
		JButton open = WorkspaceStyle.link(trans.get("FlightStrip.openAnalysis"));
		open.setEnabled(row.sim != null && simulationOf(row.config.getId()) != null);
		open.addActionListener(e -> {
			Simulation sim = simulationOf(row.config.getId());
			if (sim != null) FlightAnalysisDialog.open(frame, document, sim);
		});
		section.add(open, "growx 0, gaptop 4");
		return section;
	}

	private static String metricLabel(Limit limit) {
		return switch (limit) {
			case RAIL_EXIT -> "Matrix.checkLabel.rail";
			case MIN_STABILITY -> "Matrix.checkLabel.minStability";
			case MAX_STABILITY -> "Matrix.checkLabel.maxStability";
			case LANDING -> "Matrix.checkLabel.landing";
			case CEILING -> "Matrix.checkLabel.ceiling";
		};
	}

	private JPanel limitsSection() {
		JPanel section = section(trans.get("Matrix.limits"));
		JPanel grid = new JPanel(new MigLayout("wrap 2, ins 0, gap 10 4, fillx", "[grow,fill][]"));
		grid.setOpaque(false);
		SwingPreferences prefs = preferences();
		limit(grid, "Matrix.limit.rail", UnitGroup.UNITS_VELOCITY, prefs.getFlightLimitMinRailExit());
		double min = prefs.getFlightLimitMinStability(), max = prefs.getFlightLimitMaxStability();
		String band = min > 0 && max > 0
				? String.format(trans.get("Matrix.limit.range"), UnitGroup.UNITS_STABILITY_CALIBERS.getDefaultUnit()
						.toString(min), UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(max))
				: min > 0 ? String.format(trans.get("FlightStrip.Limit.AtLeast"),
						UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(min))
				: max > 0 ? String.format(trans.get("FlightStrip.Limit.AtMost"),
						UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(max))
				: trans.get("Matrix.limit.off");
		limitRow(grid, "Matrix.limit.band", band);
		limit(grid, "Matrix.limit.landing", UnitGroup.UNITS_VELOCITY, prefs.getFlightLimitMaxLandingSpeed());
		limit(grid, "Matrix.limit.ceiling", UnitGroup.UNITS_DISTANCE, prefs.getFlightLimitCeiling());
		section.add(grid);
		return section;
	}

	private static void limit(JPanel grid, String key, UnitGroup units, double value) {
		limitRow(grid, key, value > 0 ? units.toStringUnit(value) : trans.get("Matrix.limit.off"));
	}

	private static void limitRow(JPanel grid, String key, String value) {
		grid.add(WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK), "wmin 0");
		JLabel shown = WorkspaceStyle.text(value, 12.5f, Keys.INK);
		shown.setFont(WorkspaceStyle.mono(12.5f));
		grid.add(shown);
	}

	private JPanel sitesSection() {
		JPanel section = section(trans.get("Matrix.sites"));
		section.setBorder(null);
		JPanel grid = new JPanel(new MigLayout("wrap 2, ins 0, gap 10 4, fillx", "[grow,fill][]"));
		grid.setOpaque(false);
		Map<String, Simulation> sites = new LinkedHashMap<>();
		for (Simulation sim : document.getSimulations()) {
			String name = sim.getLaunchSiteName().isEmpty() ? trans.get("Matrix.defaultSite") : sim.getLaunchSiteName();
			sites.putIfAbsent(name, sim);
		}
		for (var site : sites.entrySet()) {
			var options = site.getValue().getOptions();
			JLabel name = WorkspaceStyle.text(site.getKey(), 12.5f, Keys.INK);
			name.setFont(WorkspaceStyle.ui(12.5f, Weight.BOLD));
			grid.add(name, "wmin 0");
			JLabel values = WorkspaceStyle.text(String.join(" / ",
					UnitGroup.UNITS_DISTANCE.toStringUnit(options.getLaunchAltitude()),
					UnitGroup.UNITS_WINDSPEED.toStringUnit(options.getWindSpeedAverage()),
					UnitGroup.UNITS_ANGLE.toStringUnit(options.getLaunchRodAngle())), 12.5f, Keys.INK);
			values.setFont(WorkspaceStyle.mono(12.5f));
			grid.add(values);
		}
		if (sites.isEmpty()) {
			grid.add(WorkspaceStyle.text(trans.get("Matrix.sites.none"), 12.5f, Keys.MUTED), "span");
		}
		section.add(grid);
		JButton edit = WorkspaceStyle.link(trans.get("Matrix.sites.edit"));
		edit.addActionListener(e -> frame.showWorkspace(Workspace.SITE));
		section.add(edit, "growx 0, gaptop 4");
		return section;
	}

	// ---- Selection and editors ----

	private Simulation selectedSimulation() {
		int selected = table.getSelectedRow();
		if (selected < 0 || selected >= rows.size()) return null;
		return simulationOf(rows.get(selected).config.getId());
	}

	private void closeEditor() {
		editing = null;
		if (workspaceLook) {
			if (asideEditor != null) {
				asideEditor = null;
				updateAside();
			}
			return;
		}
		split.setRightComponent(null);
		detail.removeAll();
	}

	private void selectCell() {
		boolean hasSimulation = selectedSimulation() != null;
		dispersion.setEnabled(hasSimulation);
		analysis.setEnabled(hasSimulation);
		int index = table.getSelectedRow(), column = table.getSelectedColumn();
		if (index < 0 || index >= rows.size() || column < 0) return;
		column = table.convertColumnIndexToModel(column);
		Row row = rows.get(index);
		var id = row.config.getId();
		if (!document.getSelectedConfiguration().getId().equals(id)) document.getRocket().setSelectedConfiguration(id);
		if (workspaceLook) {
			selectWorkspaceCell(row, column);
			return;
		}
		if (column != 2) frame.closeMotorPicker();
		if (column < 2 || (column > 6 && column < 14)) {
			closeEditor();
			return;
		}
		if (column == 2 && preferences().isDockedMotorPickerEnabled()) {
			closeEditor();
			List<MotorMount> mounts = new ArrayList<>();
			for (var component : row.config.getActiveComponents()) {
				if (component instanceof MotorMount mount && mount.isMotorMount()) mounts.add(mount);
			}
			if (!mounts.isEmpty()) frame.showMotorPicker(id, mounts);
			return;
		}
		if (row.config == editing && column == editColumn) return;
		editing = row.config;
		editRevision = document.getRocket().getModID();
		editColumn = column;
		detail.removeAll();
		JPanel header = new JPanel(new BorderLayout());
		header.add(new JLabel(trans.get(HEADERS[column])), BorderLayout.CENTER);
		JButton close = new JButton(trans.get("button.close"));
		close.addActionListener(e -> closeEditor());
		header.add(close, BorderLayout.EAST);
		detail.add(header, BorderLayout.NORTH);
		if (column == 14) {
			detail.add(new JScrollPane(new javax.swing.JList<>(row.warnings.toArray(String[]::new))));
		} else {
			detail.add(new JScrollPane(new MatrixEditor(document, id, column, this::edited)));
		}
		if (split.getRightComponent() == null) {
			split.setRightComponent(detail);
			split.setDividerLocation(0.68);
		}
		detail.revalidate();
		detail.repaint();
	}

	private void edited() {
		closeEditor();
		frame.getRocketPanel().refreshConfigurationFlights();
		refresh();
		selectCell();
	}

	/** Opens the editor of a cell in the side panel, or the docked motor picker for a motor cell. */
	private void selectWorkspaceCell(Row row, int index) {
		// Selections made while the matrix is hidden, such as behind the motor picker, open nothing
		if (index >= columns.size() || !isShowing()) return;
		Column column = columns.get(index);
		var id = row.config.getId();
		if (column.kind() != Kind.MOTOR) frame.closeMotorPicker();
		int legacy = switch (column.kind()) {
			case MOTOR -> 2;
			case RECOVERY -> 4;
			case STAGE -> 5;
			case SITE -> 6;
			default -> -1;
		};
		boolean active = column.part() == null || row.config.isComponentActive(column.part());
		if (legacy < 0 || !active) {
			closeEditor();
			updateAside();
			return;
		}
		if (row.config == editing && index == editColumn && asideEditor != null) return;
		editing = row.config;
		editRevision = document.getRocket().getModID();
		editColumn = index;
		JPanel section = section(column.title());
		JPanel fields = new JPanel(new MigLayout("wrap 1, fillx, ins 0, gap 0", "[grow,fill]"));
		fields.setOpaque(false);
		if (column.kind() == Kind.MOTOR && preferences().isDockedMotorPickerEnabled()) {
			frame.showMotorPicker(id, List.of((MotorMount) column.part()));
			// The picker chooses the motor; ignition stays here
			fields.add(new MatrixEditor(document, id, 3, column.part(), this::edited));
		} else {
			fields.add(new MatrixEditor(document, id, legacy, column.part(), this::edited));
			if (column.kind() == Kind.MOTOR) fields.add(new MatrixEditor(document, id, 3, column.part(), this::edited));
		}
		section.add(fields, "wmin 0");
		JButton close = WorkspaceStyle.link(trans.get("button.close"));
		close.addActionListener(e -> closeEditor());
		section.add(close, "growx 0");
		asideEditor = section;
		updateAside();
	}

	private class MatrixModel extends AbstractTableModel {
		@Override public int getRowCount() { return rows.size(); }
		@Override public int getColumnCount() { return HEADERS.length; }
		@Override public String getColumnName(int column) { return trans.get(HEADERS[column]); }
		@Override public Object getValueAt(int row, int column) { return rows.get(row).cells.get(column); }
	}

	private class WorkspaceModel extends AbstractTableModel {
		@Override public int getRowCount() { return rows.size(); }
		@Override public int getColumnCount() { return columns.size(); }
		@Override public String getColumnName(int column) { return columns.get(column).title(); }
		@Override public Object getValueAt(int row, int column) { return cell(rows.get(row), columns.get(column)); }
	}
}
