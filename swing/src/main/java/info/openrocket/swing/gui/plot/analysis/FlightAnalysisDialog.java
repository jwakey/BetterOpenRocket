package info.openrocket.swing.gui.plot.analysis;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.List;

import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.table.AbstractTableModel;

import org.jfree.chart.ChartPanel;
import org.jfree.chart.plot.PlotRenderingInfo;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.document.events.DocumentChangeListener;
import info.openrocket.core.document.events.SimulationChangeEvent;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.util.GUIUtil;
import net.miginfocom.swing.MigLayout;

/** Modeless comparison of flight traces for one document. */
public class FlightAnalysisDialog extends JDialog {
	private static final Translator trans = Application.getTranslator();
	private final OpenRocketDocument document;
	private final FlightAnalysisModel model = new FlightAnalysisModel();
	private final FlightAnalysisChart plots = new FlightAnalysisChart(model);
	private final ChartPanel chart = new ChartPanel(plots.getChart());
	private final Readings readings = new Readings();
	private final JTable table = new JTable(readings);
	private final JComboBox<FlightAnalysisModel.Preset> presets = new JComboBox<>(FlightAnalysisModel.Preset.values());
	private final JList<FlightRun> pinned = new JList<>();
	private final JButton pinRun = new JButton(trans.get("FlightAnalysis.Pin"));
	private final JButton freeze = new JButton(trans.get("FlightAnalysis.Freeze"));
	private final JButton remove = new JButton(trans.get("FlightAnalysis.Remove"));
	private final JButton previous = new JButton(trans.get("FlightAnalysis.Previous"));
	private final JButton next = new JButton(trans.get("FlightAnalysis.Next"));
	private final JPanel ribbon = new JPanel(new FlowLayout(FlowLayout.LEADING, 3, 0));
	private final JSlider slider = new JSlider(0, 10000, 0);
	private final JLabel timeLabel = new JLabel();
	private final JButton playback = new JButton(FlightPlaybackScene.label("Open"));
	private FlightPlaybackDialog playbackDialog;
	private boolean syncingPlayback;
	private final DocumentChangeListener documentListener = event -> {
		if (event instanceof SimulationChangeEvent) {
			SwingUtilities.invokeLater(this::refreshAfterSimulation);
		}
	};
	private List<FlightAnalysisModel.Event> events = List.of();
	private double end = 1;
	private double time;
	private boolean refreshing;
	private int snapshotCount;

	public FlightAnalysisDialog(Window owner, OpenRocketDocument document) {
		super(owner, trans.get("FlightAnalysis.Title"), ModalityType.MODELESS);
		this.document = document;
		JPanel content = new JPanel(new MigLayout("fill, insets dialog", "[grow,fill]", "[][grow,fill][][]"));
		JPanel top = new JPanel(new MigLayout("insets 0, fillx", "[][grow,fill][][]"));
		top.add(new JLabel(trans.get("FlightAnalysis.Preset")));
		top.add(presets);
		top.add(previous);
		top.add(next);
		top.add(playback);
		playback.addActionListener(e -> {
			FlightRun run = pinned.getSelectedValue();
			if (run == null || run.getBranch() == null) return;
			try {
				if (playbackDialog != null && playbackDialog.isDisplayable()) playbackDialog.dispose();
				playbackDialog = new FlightPlaybackDialog(this, run, time, this::scrubFromPlayback);
				playbackDialog.addWindowListener(new java.awt.event.WindowAdapter() {
					@Override public void windowClosed(java.awt.event.WindowEvent event) {
						if (event.getWindow() == playbackDialog) playbackDialog = null;
					}
				});
				playbackDialog.setVisible(true);
			} catch (IllegalArgumentException incompleteTrace) {
				javax.swing.JOptionPane.showMessageDialog(this, FlightPlaybackScene.label("MissingPosition"));
			}
		});
		content.add(top, "wrap");
		previous.addActionListener(e -> stepEvent(false));
		next.addActionListener(e -> stepEvent(true));
		presets.addActionListener(e -> {
			var preset = (FlightAnalysisModel.Preset) presets.getSelectedItem();
			if (!refreshing && preset != null) {
				model.applyPreset(preset);
				refresh();
			}
		});

		pinned.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		pinned.setCellRenderer(new RunRenderer());
		pinned.addListSelectionListener(e -> updateRunActions());
		freeze.addActionListener(e -> {
			FlightRun selected = pinned.getSelectedValue();
			String name = String.format(trans.get("FlightAnalysis.Snapshot"), ++snapshotCount, selected.getName());
			FlightRun snapshot = model.freeze(selected, name);
			refresh();
			pinned.setSelectedValue(snapshot, true);
		});
		remove.addActionListener(e -> {
			model.remove(pinned.getSelectedValue());
			refresh();
		});
		JPanel side = new JPanel(new MigLayout("fill, insets 0", "[grow,fill]", "[][70:100:130,fill][][][grow,fill][]"));
		side.add(new JLabel(trans.get("FlightAnalysis.Runs")), "split 2");
		side.add(pinRun, "alignx right, wrap");
		pinRun.addActionListener(e -> {
			JPopupMenu menu = new JPopupMenu();
			for (Simulation sim : document.getSimulations()) {
				JMenuItem item = menu.add(sim.getName());
				item.addActionListener(a -> pin(sim));
			}
			menu.show(pinRun, 0, pinRun.getHeight());
		});
		side.add(new JScrollPane(pinned), "wrap");
		side.add(freeze, "split 2");
		side.add(remove, "wrap");
		side.add(new JLabel(trans.get("FlightAnalysis.Readings")), "wrap");
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.setDragEnabled(true);
		table.setTransferHandler(new VariableSource());
		side.add(new JScrollPane(table), "wrap");
		JButton addPlot = new JButton(trans.get("FlightAnalysis.AddPlot"));
		addPlot.setEnabled(false);
		table.getSelectionModel().addListSelectionListener(e -> addPlot.setEnabled(table.getSelectedRow() >= 0));
		addPlot.addActionListener(e -> addVariable(-1, readings.types.get(table.getSelectedRow())));
		side.add(addPlot);
		chart.setMouseZoomable(false);
		chart.setPopupMenu(null);
		chart.setMinimumSize(new Dimension(250, 200));
		chart.setTransferHandler(new PlotTarget());
		MouseAdapter scrub = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				if (SwingUtilities.isLeftMouseButton(e)) {
					scrubAt(e.getPoint());
				}
			}
			@Override
			public void mouseDragged(MouseEvent e) {
				if (SwingUtilities.isLeftMouseButton(e)) {
					scrubAt(e.getPoint());
				}
			}
		};
		chart.addMouseListener(scrub);
		chart.addMouseMotionListener(scrub);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chart, side);
		split.setResizeWeight(.7);
		split.setDividerLocation(650);
		content.add(split, "grow, wrap");

		JScrollPane eventScroll = new JScrollPane(ribbon, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
				JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		eventScroll.setBorder(null);
		eventScroll.setMinimumSize(new Dimension(0, 52));
		content.add(eventScroll, "wmin 0, h 52lp!, wrap");
		JPanel timeline = new JPanel(new BorderLayout(8, 0));
		timeline.add(slider, BorderLayout.CENTER);
		timeline.add(timeLabel, BorderLayout.LINE_END);
		slider.getAccessibleContext().setAccessibleName(trans.get("FlightAnalysis.Scrub"));
		slider.addChangeListener(e -> {
			if (!refreshing) {
				setTime(end * slider.getValue() / slider.getMaximum());
			}
		});
		content.add(timeline, "growx");
		setContentPane(content);
		setPreferredSize(new Dimension(1080, 680));
		GUIUtil.setDisposableDialogOptions(this, null);
		setLocationRelativeTo(owner);
		document.addDocumentChangeListener(documentListener);
	}

	public static void open(Window owner, OpenRocketDocument document, Simulation... simulations) {
		for (Window owned : owner.getOwnedWindows()) {
			if (owned instanceof FlightAnalysisDialog view && view.isDisplayable() && view.document == document) {
				view.pin(simulations);
				view.setVisible(true);
				view.toFront();
				return;
			}
		}
		var view = new FlightAnalysisDialog(owner, document);
		view.pin(simulations);
		view.setVisible(true);
	}

	public void pin(Simulation... simulations) {
		FlightRun selected = null;
		for (Simulation simulation : simulations) {
			selected = model.pin(simulation);
		}
		refresh();
		pinned.setSelectedValue(selected, true);
	}

	private void refreshAfterSimulation() {
		if (isDisplayable()) {
			model.retainSimulations(document.getSimulations());
			refresh();
		}
	}

	@Override
	public void dispose() {
		if (playbackDialog != null && playbackDialog.isDisplayable()) playbackDialog.dispose();
		document.removeDocumentChangeListener(documentListener);
		super.dispose();
	}

	private void refresh() {
		refreshing = true;
		pinRun.setEnabled(document.getSimulationCount() > 0);
		presets.setSelectedItem(model.getPreset());
		FlightRun selected = pinned.getSelectedValue();
		pinned.setListData(model.getRuns().toArray(FlightRun[]::new));
		pinned.setSelectedValue(selected, true);
		if (pinned.isSelectionEmpty() && !model.getRuns().isEmpty()) {
			pinned.setSelectedIndex(0);
		}
		updateRunActions();
		plots.rebuild();
		end = plots.getFullRange()[1];
		events = model.events(end);
		ribbon.removeAll();
		for (var entry : events) {
			double t = entry.event().getTime();
			JButton button = new JButton(entry.event().getType() + " " + UnitGroup.UNITS_SHORT_TIME.toStringUnit(t));
			button.setIcon(new RunIcon(entry.run()));
			button.setToolTipText(entry.run().getName());
			button.addActionListener(e -> setTime(t));
			ribbon.add(button);
		}
		ribbon.revalidate();
		ribbon.repaint();
		readings.types = model.variables();
		readings.runs = model.getVisibleRuns();
		readings.fireTableStructureChanged();
		for (int i = 0; i < table.getColumnCount(); i++) {
			int width = i == 0 ? 180 : 115;
			table.getColumnModel().getColumn(i).setPreferredWidth(width);
			table.getColumnModel().getColumn(i).setWidth(width);
		}
		refreshing = false;
		setTime(Math.min(time, end));
	}

	private void updateRunActions() {
		FlightRun run = pinned.getSelectedValue();
		freeze.setEnabled(run != null && !run.isSnapshot() && run.getBranch() != null);
		remove.setEnabled(run != null);
		playback.setEnabled(run != null && run.getBranch() != null && info.openrocket.swing.gui.figure3d.RocketFigure3d.is3dEnabled());
	}

	private void stepEvent(boolean forward) {
		for (int i = 0; i < events.size(); i++) {
			int index = forward ? i : events.size() - 1 - i;
			double t = events.get(index).event().getTime();
			if (forward ? t > time : t < time) {
				setTime(t);
				break;
			}
		}
	}

	private void scrubAt(Point point) {
		Rectangle2D area = chart.getScreenDataArea(point.x, point.y);
		if (area != null && area.contains(point)) {
			double axisValue = plots.getTimeAxis().java2DToValue(point.x, area, plots.getCombinedPlot().getDomainAxisEdge());
			setTime(plots.getTimeUnit().fromUnit(axisValue));
		}
	}

	private void scrubFromPlayback(double value) {
		syncingPlayback = true;
		try {
			if (value > end && model.getPreset() != FlightAnalysisModel.Preset.WHOLE_FLIGHT) {
				model.applyPreset(FlightAnalysisModel.Preset.WHOLE_FLIGHT);
				refresh();
			}
			setTime(value);
		} finally {
			syncingPlayback = false;
		}
	}

	private void setTime(double seconds) {
		time = Math.max(0, Math.min(end, seconds));
		refreshing = true;
		slider.setValue((int) Math.round(time / end * slider.getMaximum()));
		refreshing = false;
		timeLabel.setText(UnitGroup.UNITS_SHORT_TIME.toStringUnit(time));
		plots.moveCursor(time);
		if (!syncingPlayback && playbackDialog != null && playbackDialog.isDisplayable()) {
			playbackDialog.setTime(time, false);
		}
		if (!readings.types.isEmpty()) {
			readings.fireTableRowsUpdated(0, readings.types.size() - 1);
		}
		previous.setEnabled(!events.isEmpty() && events.get(0).event().getTime() < time);
		next.setEnabled(!events.isEmpty() && events.get(events.size() - 1).event().getTime() > time);
	}

	private void addVariable(int row, FlightDataType type) {
		model.addVariable(row, type);
		refresh();
	}

	private class Readings extends AbstractTableModel {
		private List<FlightDataType> types = List.of();
		private List<FlightRun> runs = List.of();
		@Override public int getRowCount() { return types.size(); }
		@Override public int getColumnCount() { return 1 + runs.size(); }
		@Override public String getColumnName(int column) {
			return column == 0 ? trans.get("FlightAnalysis.Variable") : runs.get(column - 1).getName();
		}
		@Override public Object getValueAt(int row, int column) {
			FlightDataType type = types.get(row);
			if (column == 0) {
				return type.getName();
			}
			var branch = runs.get(column - 1).getBranch();
			double value = branch == null ? Double.NaN : FlightAnalysisModel.valueAt(branch, type, time);
			return Double.isFinite(value) ? FlightAnalysisChart.units(type).toStringUnit(value)
					: trans.get("RocketInfo.apogeeValue");
		}
	}

	private class VariableSource extends TransferHandler {
		@Override public int getSourceActions(JComponent c) { return COPY; }
		@Override protected Transferable createTransferable(JComponent c) {
			int row = table.getSelectedRow();
			return row < 0 ? null : new StringSelection(readings.types.get(row).getName());
		}
	}

	private class PlotTarget extends TransferHandler {
		@Override public boolean canImport(TransferSupport support) {
			return support.isDrop() && support.isDataFlavorSupported(DataFlavor.stringFlavor);
		}
		@Override public boolean importData(TransferSupport support) {
			if (!canImport(support)) {
				return false;
			}
			try {
				String name = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
				Point point = support.getDropLocation().getDropPoint();
				PlotRenderingInfo info = chart.getChartRenderingInfo().getPlotInfo();
				int row = info.getSubplotIndex(chart.translateScreenToJava2D(point));
				for (FlightDataType type : readings.types) {
					if (type.getName().equals(name)) {
						addVariable(row, type);
						return true;
					}
				}
			} catch (IOException | UnsupportedFlavorException ignored) {
				return false;
			}
			return false;
		}
	}

	private static class RunRenderer extends DefaultListCellRenderer {
		@Override
		public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
			super.getListCellRendererComponent(list, value, index, selected, focus);
			if (value instanceof FlightRun run) {
				setText(run.getBranch() == null ? String.format(trans.get("FlightAnalysis.NoTrace"), run.getName()) : run.getName());
				setToolTipText(run.getDetail());
				setIcon(new RunIcon(run));
			}
			return this;
		}
	}

	private record RunIcon(FlightRun run) implements Icon {
		@Override public int getIconWidth() { return 24; }
		@Override public int getIconHeight() { return 12; }
		@Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
			Graphics2D g = (Graphics2D) graphics.create();
			g.setColor(FlightAnalysisChart.runColor(run.getStyleIndex()));
			g.setStroke(FlightAnalysisChart.runStroke(run.getStyleIndex(), 2));
			g.drawLine(x, y + 6, x + 24, y + 6);
			g.dispose();
		}
	}
}
