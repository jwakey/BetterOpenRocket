package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.rocketcomponent.RecoveryDevice;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.ModID;
import info.openrocket.swing.gui.simulation.SimulationWorker;
import info.openrocket.swing.gui.plot.analysis.FlightAnalysisDialog;
import info.openrocket.swing.gui.scalefigure.FlightOverview;
import info.openrocket.swing.gui.util.SwingPreferences;

class ConfigurationMatrix extends JPanel {
	private static final Translator trans = Application.getTranslator();
	private static final String[] HEADERS = { "simpanel.col.Configuration", "simpanel.col.Status",
			"edtmotorconfdlg.lbl.Motortab", "Matrix.ignition", "edtmotorconfdlg.lbl.Recoverytab",
			"edtmotorconfdlg.lbl.Stagetab", "Matrix.site", "FlightStrip.RailExit", "RocketInfo.Apogee",
			"FlightStrip.MaxMach", "FlightStrip.MinStability", "FlightStrip.MaxStability",
			"FlightStrip.LandingSpeed", "FlightStrip.LandingDrift", "simpanel.col.Warnings" };
	private final OpenRocketDocument document;
	private final BasicFrame frame;
	private final List<Row> rows = new ArrayList<>();
	private final MatrixModel model = new MatrixModel();
	private final JTable table = new JTable(model) {
		@Override public String getToolTipText(java.awt.event.MouseEvent event) {
			int row = rowAtPoint(event.getPoint());
			int column = columnAtPoint(event.getPoint());
			return row < 0 || column < 0 ? null : getValueAt(row, column).toString();
		}
	};
	private final JPanel detail = new JPanel(new BorderLayout());
	private final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), null);
	private final JButton analysis = new JButton(trans.get("FlightAnalysis.Title"));
	private final JButton dispersion = new JButton(trans.get("simpanel.but.landingDispersion"));
	private boolean refreshPending;
	private FlightConfiguration editing;
	private ModID editRevision;
	private int editColumn;
	// Files can contain named configurations without a saved simulation.
	private final Map<FlightConfigurationId, Simulation> previews = new HashMap<>();
	private ModID previewRevision;
	private SimulationWorker previewWorker;
	private FlightConfigurationId previewId;

	private record Row(FlightConfiguration config, List<String> cells, List<String> warnings) {}

	ConfigurationMatrix(BasicFrame frame, OpenRocketDocument document) {
		super(new BorderLayout());
		this.frame = frame;
		this.document = document;
		add(split, BorderLayout.CENTER);
		JButton newFlight = new JButton(trans.get("edtmotorconfdlg.but.Newconfiguration"));
		newFlight.addActionListener(event -> {
			document.startUndo(newFlight.getText());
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
			int index = document.getRocket().getIds().indexOf(document.getSelectedConfiguration().getId());
			if (index >= 0) table.changeSelection(index, 0, false, false);
		});
		JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
		controls.add(newFlight);
		controls.add(dispersion);
		controls.add(analysis);
		analysis.setEnabled(false);
		analysis.addActionListener(e -> {
			var sim = selectedSimulation();
			if (sim != null) FlightAnalysisDialog.open(frame, document, sim);
		});
		dispersion.setEnabled(false);
		dispersion.addActionListener(e -> {
			var sim = selectedSimulation();
			if (sim != null) new info.openrocket.swing.gui.simulation.LandingDispersionDialog(frame, sim).setVisible(true);
		});
		add(controls, BorderLayout.NORTH);
		split.setResizeWeight(0.72);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.setCellSelectionEnabled(true);
		table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		table.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) selectCell();
		});
		table.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) selectCell();
		});
		for (int i = 0; i < HEADERS.length; i++) {
			var col = table.getColumnModel().getColumn(i);
			col.setPreferredWidth(Math.max(i < 7 ? 100 : 68,
					table.getFontMetrics(table.getFont()).stringWidth(col.getHeaderValue().toString()) + 18));
		}
		document.addDocumentChangeListener(event -> SwingUtilities.invokeLater(this::scheduleRefresh));
		table.addMouseListener(new java.awt.event.MouseAdapter() {
			@Override public void mouseClicked(java.awt.event.MouseEvent event) { selectCell(); }
		});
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
			Simulation sim = document.getSimulations().stream().filter(s -> s.getId().equals(id)).findFirst().orElse(null);
			if (sim == null && config.hasMotors() && ((SwingPreferences) Application.getPreferences()).computeFlightInBackground()) {
				sim = previews.get(id);
				if (sim == null && previewWorker == null) startPreview(id);
			}
			rows.add(row(config, sim));
		}
		if (editing != null && (editRevision != document.getRocket().getModID()
				|| document.getRocket().getFlightConfiguration(editing.getId()) != editing)) {
			closeEditor();
		}
		if (structureChanged) {
			closeEditor();
			model.fireTableDataChanged();
		} else if (!rows.isEmpty()) {
			model.fireTableRowsUpdated(0, rows.size() - 1);
		}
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
		var overview = FlightOverview.of(data, (SwingPreferences) Application.getPreferences());
		cells.addAll(overview.values());
		List<String> warnings = new ArrayList<>(overview.warnings());
		if (data != null) data.getWarningSet().forEach(w -> warnings.add(w.toString()));
		cells.add(data == null ? "" : String.valueOf(warnings.size()));
		return new Row(config, cells, warnings);
	}

	private Simulation selectedSimulation() {
		int selected = table.getSelectedRow();
		if (selected < 0 || selected >= rows.size()) return null;
		var id = rows.get(selected).config.getId();
		return document.getSimulations().stream().filter(sim -> sim.getId().equals(id)).findFirst().orElse(null);
	}

	private void closeEditor() {
		editing = null;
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
		if (column != 2) frame.closeMotorPicker();
		if (column < 2 || (column > 6 && column < 14)) {
			closeEditor();
			return;
		}
		if (column == 2 && ((SwingPreferences) Application.getPreferences()).isDockedMotorPickerEnabled()) {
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
			detail.add(new JScrollPane(new MatrixEditor(document, id, column, () -> {
				closeEditor();
				frame.getRocketPanel().refreshConfigurationFlights();
				refresh();
				selectCell();
			})));
		}
		if (split.getRightComponent() == null) {
			split.setRightComponent(detail);
			split.setDividerLocation(0.68);
		}
		detail.revalidate();
		detail.repaint();
	}

	private class MatrixModel extends AbstractTableModel {
		@Override public int getRowCount() { return rows.size(); }
		@Override public int getColumnCount() { return HEADERS.length; }
		@Override public String getColumnName(int column) { return trans.get(HEADERS[column]); }
		@Override public Object getValueAt(int row, int column) { return rows.get(row).cells.get(column); }
	}
}
