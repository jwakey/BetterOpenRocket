package info.openrocket.swing.gui.plot.analysis;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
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
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.widgets.WrapRows;
import net.miginfocom.swing.MigLayout;

/**
 * Comparison of flight traces for one document: pinned runs on linked plots with a shared time axis. Shown as the
 * main window's Flight workspace, or in a {@link FlightAnalysisDialog}.
 */
public class FlightAnalysisPanel extends JPanel {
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
	/** Flies the selected run's simulation when it has no results yet */
	private final JButton runNow = new JButton(trans.get("FlightAnalysis.Run"));
	private final JButton remove = new JButton(trans.get("FlightAnalysis.Remove"));
	private final JButton previous = new JButton(trans.get("FlightAnalysis.Previous"));
	private final JButton next = new JButton(trans.get("FlightAnalysis.Next"));
	private final JPanel ribbon = new JPanel(new FlowLayout(FlowLayout.LEADING, 3, 0));
	/** Controls the window adds to the plots' header */
	private final JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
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

	/** Whether the panel is laid out as the main window's Flight workspace, in three columns as in the mockups */
	private final boolean workspaceLook;
	// The workspace layout's parts, or null in the dialog layout
	private JLabel range;
	private JLabel timeChip;
	private JLabel stateTitle;
	private JButton watchAt;
	private final javax.swing.ButtonGroup presetGroup = new javax.swing.ButtonGroup();
	private final java.util.Map<FlightAnalysisModel.Preset, javax.swing.JToggleButton> presetButtons =
			new java.util.EnumMap<>(FlightAnalysisModel.Preset.class);
	private final javax.swing.DefaultListModel<FlightDataType> variableList = new javax.swing.DefaultListModel<>();
	private javax.swing.JTextField variableFilter;
	private final EventsModel eventRows = new EventsModel();

	/** The events labelled on the plots; the table lists them all */
	private static final java.util.Set<info.openrocket.core.simulation.FlightEvent.Type> LABELLED_EVENTS = java.util.EnumSet.of(
			info.openrocket.core.simulation.FlightEvent.Type.LAUNCHROD,
			info.openrocket.core.simulation.FlightEvent.Type.BURNOUT,
			info.openrocket.core.simulation.FlightEvent.Type.EJECTION_CHARGE,
			info.openrocket.core.simulation.FlightEvent.Type.APOGEE,
			info.openrocket.core.simulation.FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT,
			info.openrocket.core.simulation.FlightEvent.Type.GROUND_HIT);

	/** Variables the state table shows after the plotted ones, when the runs have them */
	private static final List<FlightDataType> STATE_EXTRAS = List.of(FlightDataType.TYPE_MASS,
			FlightDataType.TYPE_THRUST_FORCE, FlightDataType.TYPE_DRAG_FORCE, FlightDataType.TYPE_CG_LOCATION,
			FlightDataType.TYPE_CP_LOCATION, FlightDataType.TYPE_STABILITY, FlightDataType.TYPE_AOA,
			FlightDataType.TYPE_DRAG_COEFF);

	public FlightAnalysisPanel(OpenRocketDocument document) {
		this(document, false);
	}

	/**
	 * @param workspaceLook	whether to lay the panel out as the main window's Flight workspace: runs, plot presets
	 *                      and variables on the left, the linked plots and an events table in the middle, and the
	 *                      state at the scrub time on the right
	 */
	public FlightAnalysisPanel(OpenRocketDocument document, boolean workspaceLook) {
		super(new BorderLayout());
		this.document = document;
		this.workspaceLook = workspaceLook;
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
				playbackDialog = new FlightPlaybackDialog(SwingUtilities.getWindowAncestor(this), run, time,
						this::scrubFromPlayback);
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
		runNow.setToolTipText(trans.get("FlightAnalysis.Run.ttip"));
		runNow.addActionListener(e -> {
			FlightRun selected = pinned.getSelectedValue();
			if (selected == null || selected.isSnapshot()) {
				return;
			}
			new info.openrocket.swing.gui.simulation.SimulationRunDialog(SwingUtilities.getWindowAncestor(this),
					document, selected.getSimulation()).setVisible(true);
			refresh();
			pinned.setSelectedValue(selected, true);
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
		side.add(runNow, "split 3");
		side.add(freeze);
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
		if (workspaceLook) {
			buildWorkspaceLayout();
		} else {
			add(content, BorderLayout.CENTER);
		}
		document.addDocumentChangeListener(documentListener);
	}

	/** Lay the same controls out as the main window's Flight workspace. */
	private void buildWorkspaceLayout() {
		plots.setWorkspaceLook(true);
		chart.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));

		// Left: runs, plot stack and variables
		JPanel left = new JPanel(new MigLayout("ins 0, gap 0, wrap 1, fill", "[grow, fill]",
				"[][]6[][][][]push[][grow, fill]"));
		left.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		pinRun.setText("+ " + trans.get("FlightAnalysis.Pin"));
		WorkspaceStyle.toolButton(pinRun, 11.5f);
		left.add(bar(trans.get("FlightAnalysis.RunsOnPlot"), pinRun, false));
		pinned.setCellRenderer(new WorkspaceRunRenderer());
		pinned.setFixedCellHeight(-1);
		JScrollPane runScroll = new JScrollPane(pinned);
		runScroll.setBorder(null);
		runScroll.setPreferredSize(new Dimension(WorkspaceStyle.px(260), WorkspaceStyle.px(180)));
		left.add(runScroll, "hmin " + WorkspaceStyle.px(60));
		// Wrapped, so a narrow column keeps every button whole
		WrapRows runActions = new WrapRows(WorkspaceStyle.px(6), 0, WorkspaceStyle.toolButton(runNow, 11f),
				WorkspaceStyle.toolButton(freeze, 11f), WorkspaceStyle.toolButton(remove, 11f));
		runActions.setOpaque(false);
		runActions.setBorder(WorkspaceStyle.pad(0, 12, 8, 12));
		left.add(runActions, "wmin 0");

		JPanel stack = new JPanel(new MigLayout("ins 0, gap " + WorkspaceStyle.px(4) + ", wrap 3"));
		stack.setOpaque(false);
		for (FlightAnalysisModel.Preset preset : FlightAnalysisModel.Preset.values()) {
			javax.swing.JToggleButton button = new javax.swing.JToggleButton(preset.toString());
			WorkspaceStyle.toolButton(button, 11.5f);
			button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 8; focusWidth: 0;"
					+ " innerFocusWidth: 0; borderWidth: 1; margin: 2,8,2,8; minimumWidth: 0;"
					+ " background: $OR.ws.panel; borderColor: $OR.ws.inputLine; foreground: $OR.ws.ink;"
					+ " selectedBackground: $OR.ws.ink; selectedForeground: $OR.ws.panel");
			button.addActionListener(e -> presets.setSelectedItem(preset));
			presetGroup.add(button);
			presetButtons.put(preset, button);
			stack.add(button);
		}
		JPanel stackPanel = new JPanel(new MigLayout("ins 0, gap 0, wrap 1, fillx", "[grow, fill]"));
		stackPanel.setOpaque(false);
		stackPanel.add(bar(trans.get("FlightAnalysis.PlotStack"), null, true));
		JPanel stackBody = new JPanel(new MigLayout("ins 8 12 8 12, gap 0, wrap 1, fillx", "[grow, fill]"));
		stackBody.setOpaque(false);
		stackBody.add(stack);
		stackBody.add(hint(trans.get("FlightAnalysis.PlotStack.hint")), "gaptop " + WorkspaceStyle.px(8)
				+ ", wmin 0");
		stackPanel.add(stackBody);
		left.add(stackPanel);

		left.add(bar(trans.get("FlightAnalysis.Variables"), null, true));
		variableFilter = new javax.swing.JTextField();
		variableFilter.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT,
				trans.get("FlightAnalysis.FilterVariables"));
		variableFilter.setFont(WorkspaceStyle.ui(12.5f));
		variableFilter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { filterVariables(); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { filterVariables(); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { filterVariables(); }
		});
		JPanel filterPanel = new JPanel(new MigLayout("ins 8 12 4 12, fillx", "[grow, fill]"));
		filterPanel.setOpaque(false);
		filterPanel.add(variableFilter);
		left.add(filterPanel);
		JList<FlightDataType> variables = new JList<>(variableList);
		variables.setCellRenderer(new VariableRenderer());
		variables.setDragEnabled(true);
		variables.setTransferHandler(new TransferHandler() {
			@Override public int getSourceActions(JComponent c) { return COPY; }
			@Override protected Transferable createTransferable(JComponent c) {
				FlightDataType type = variables.getSelectedValue();
				return type == null ? null : new StringSelection(type.getName());
			}
		});
		variables.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2 && variables.getSelectedValue() != null) {
					addVariable(-1, variables.getSelectedValue());
				}
			}
		});
		variables.setToolTipText(trans.get("FlightAnalysis.Variables.ttip"));
		JScrollPane variableScroll = new JScrollPane(variables, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
				JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		variableScroll.setBorder(WorkspaceStyle.pad(0, 6, 0, 0));
		left.add(variableScroll, "hmin " + WorkspaceStyle.px(80));

		// Middle: the linked plots and the events of all pinned runs
		JPanel middle = new JPanel(new MigLayout("ins 0, gap 0, wrap 1, fill", "[grow, fill]",
				"[][grow 300, fill][][grow 100, fill]"));
		middle.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		JPanel title = headerGroup();
		title.add(WorkspaceStyle.caps(trans.get("FlightAnalysis.LinkedPlots")));
		range = WorkspaceStyle.number("", 11.5f, WorkspaceStyle.Keys.INK2);
		title.add(range);
		JPanel scrub = headerGroup();
		scrub.add(WorkspaceStyle.text(trans.get("FlightAnalysis.Scrub.short"), 12, WorkspaceStyle.Keys.INK2));
		timeChip = WorkspaceStyle.number("", 11.5f, WorkspaceStyle.Keys.PANEL);
		timeChip.setFont(WorkspaceStyle.mono(11.5f, WorkspaceStyle.Weight.BOLD));
		timeChip.setOpaque(true);
		timeChip.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.INK));
		timeChip.setBorder(WorkspaceStyle.pad(2, 8, 2, 8));
		scrub.add(timeChip);
		WorkspaceStyle.Segmented stepper = new WorkspaceStyle.Segmented(false);
		previous.setText("\u25C0 " + trans.get("FlightAnalysis.event"));
		next.setText(trans.get("FlightAnalysis.event") + " \u25B6");
		stepper.add(segment(previous));
		stepper.add(segment(next));
		watchAt = WorkspaceStyle.toolButton(new JButton(), 12);
		watchAt.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 10; focusWidth: 0;"
				+ " innerFocusWidth: 0; borderWidth: 1; margin: 3,10,3,10; background: $OR.ws.panel;"
				+ " borderColor: $OR.ws.accent; foreground: $OR.ws.accent");
		watchAt.addActionListener(e -> playback.doClick());
		headerActions.setOpaque(false);
		headerActions.setVisible(false);
		// Wraps onto a second row when the plots are narrow, with the scrub controls kept to the right
		WrapRows header = new WrapRows(WorkspaceStyle.px(8), 4, title, scrub, stepper, watchAt, headerActions);
		header.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		header.setBorder(WorkspaceStyle.lines(0, 0, 1, 0, new java.awt.Insets(8, 12, 8, 12)));
		middle.add(header, "wmin 0");
		chart.setBorder(WorkspaceStyle.pad(4, 4, 0, 4));
		chart.addOverlay(plots.getEventLabels());
		// Draw at the real size, not stretched or squeezed from the default 300 to 1024 pixel range
		chart.setMinimumDrawWidth(0);
		chart.setMaximumDrawWidth(Integer.MAX_VALUE);
		chart.setMinimumDrawHeight(0);
		chart.setMaximumDrawHeight(Integer.MAX_VALUE);
		middle.add(chart, "hmin " + WorkspaceStyle.px(200));
		middle.add(bar(trans.get("FlightAnalysis.Events"), null, true));
		JTable eventTable = new JTable(eventRows);
		styleTable(eventTable);
		JScrollPane eventScroll = new JScrollPane(eventTable);
		eventScroll.setBorder(null);
		eventScroll.getViewport().setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		middle.add(eventScroll, "hmin " + WorkspaceStyle.px(90));

		// Right: the value of each variable at the scrub time, for every run
		JPanel right = new JPanel(new MigLayout("ins 0, gap 0, wrap 1, fill", "[grow, fill]",
				"[][grow, fill][][]"));
		right.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		stateTitle = WorkspaceStyle.caps("");
		JPanel stateBar = new JPanel(new BorderLayout());
		stateBar.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		stateBar.setBorder(WorkspaceStyle.pad(10, 12, 8, 12));
		stateBar.add(stateTitle, BorderLayout.LINE_START);
		right.add(stateBar);
		styleTable(table);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
		JScrollPane tableScroll = new JScrollPane(table);
		tableScroll.setBorder(WorkspaceStyle.lines(1, 0, 0, 0, new java.awt.Insets(0, 0, 0, 0)));
		tableScroll.getViewport().setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		right.add(tableScroll);
		right.add(bar(trans.get("FlightAnalysis.Why"), null, true));
		JPanel why = new JPanel(new MigLayout("ins 6 12 12 12, fillx", "[grow, fill]"));
		why.setOpaque(false);
		why.add(hint(trans.get("FlightAnalysis.Why.text")), "wmin 0");
		right.add(why);

		JSplitPane inner = workspaceSplit(middle, right, 1);
		JSplitPane outer = workspaceSplit(left, inner, 0);
		left.setMinimumSize(new Dimension(WorkspaceStyle.px(230), 0));
		right.setMinimumSize(new Dimension(WorkspaceStyle.px(240), 0));
		outer.setDividerLocation(WorkspaceStyle.px(270));
		inner.addComponentListener(new java.awt.event.ComponentAdapter() {
			private boolean placed;
			@Override
			public void componentResized(java.awt.event.ComponentEvent e) {
				if (!placed && inner.getWidth() > 0) {
					placed = true;
					int state = Math.max(WorkspaceStyle.px(240), Math.min(WorkspaceStyle.px(300), inner.getWidth() * 3 / 10));
					inner.setDividerLocation(inner.getWidth() - state);
				}
			}
		});
		add(outer, BorderLayout.CENTER);
	}

	private static JPanel headerGroup() {
		JPanel group = new JPanel(new MigLayout("ins 0, gap " + WorkspaceStyle.px(8) + " 0, aligny center"));
		group.setOpaque(false);
		return group;
	}

	private static JSplitPane workspaceSplit(Component a, Component b, double weight) {
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, b);
		split.setResizeWeight(weight);
		split.setBorder(null);
		split.setDividerSize(WorkspaceStyle.px(3));
		split.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
				"style: plain; background: $OR.ws.gutter");
		return split;
	}

	/** A caps title bar with an optional control on the right, and a line above if asked */
	private static JPanel bar(String title, JComponent right, boolean line) {
		JPanel bar = new JPanel(new BorderLayout());
		bar.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		bar.setBorder(line ? WorkspaceStyle.lines(1, 0, 0, 0, new java.awt.Insets(9, 12, 6, 12))
				: WorkspaceStyle.pad(9, 12, 6, 12));
		bar.add(WorkspaceStyle.caps(title), BorderLayout.LINE_START);
		if (right != null) {
			bar.add(right, BorderLayout.LINE_END);
		}
		return bar;
	}

	private static javax.swing.JTextArea hint(String text) {
		javax.swing.JTextArea area = new javax.swing.JTextArea(text);
		area.setEditable(false);
		area.setFocusable(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setOpaque(false);
		area.setFont(WorkspaceStyle.ui(12));
		area.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
		return area;
	}

	/** Restyle an existing button as a segment of a segmented control. */
	private static JButton segment(JButton button) {
		button.setFont(WorkspaceStyle.ui(11.5f, WorkspaceStyle.Weight.MEDIUM));
		button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 0; focusWidth: 0;"
				+ " innerFocusWidth: 0; borderWidth: 1; margin: 2,8,2,8; minimumWidth: 0; background: $OR.ws.panel;"
				+ " borderColor: $OR.ws.inputLine; foreground: $OR.ws.ink2");
		return button;
	}

	private static void styleTable(JTable table) {
		table.setShowGrid(false);
		table.setIntercellSpacing(new Dimension(0, 0));
		table.setRowHeight(WorkspaceStyle.px(22));
		table.setFont(WorkspaceStyle.ui(12.5f));
		table.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		table.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.INK));
		table.setFillsViewportHeight(true);
		table.getTableHeader().setFont(WorkspaceStyle.capsFont(10f));
		table.getTableHeader().setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
		table.getTableHeader().setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		table.getTableHeader().putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
				"separatorColor: $OR.ws.panel; bottomSeparatorColor: $OR.ws.line; height: "
						+ WorkspaceStyle.px(24));
		javax.swing.table.DefaultTableCellRenderer renderer = new javax.swing.table.DefaultTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
					int row, int column) {
				super.getTableCellRendererComponent(t, value, selected, false, row, column);
				boolean first = column == 0;
				java.awt.Font mono = WorkspaceStyle.mono(12);
				// Units can hold characters the number font lacks
				setFont(first || mono.canDisplayUpTo(getText()) >= 0 ? WorkspaceStyle.ui(12.5f) : mono);
				setHorizontalAlignment(first ? LEADING : TRAILING);
				setForeground(WorkspaceStyle.color(first ? WorkspaceStyle.Keys.INK2 : WorkspaceStyle.Keys.INK));
				setBorder(WorkspaceStyle.pad(0, 12, 0, 12));
				return this;
			}
		};
		table.setDefaultRenderer(Object.class, renderer);
		javax.swing.table.TableCellRenderer headers = table.getTableHeader().getDefaultRenderer();
		table.getTableHeader().setDefaultRenderer((t, value, selected, focus, row, column) -> {
			Component c = headers.getTableCellRendererComponent(t,
					value == null ? "" : value.toString().toUpperCase(java.util.Locale.ROOT), false, false, row, column);
			if (c instanceof JLabel label) {
				label.setFont(WorkspaceStyle.capsFont(10f));
				label.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
				label.setHorizontalAlignment(column == 0 ? JLabel.LEADING : JLabel.TRAILING);
				label.setBorder(WorkspaceStyle.pad(0, 12, 0, 12));
			}
			return c;
		});
	}

	private void filterVariables() {
		if (variableFilter == null) {
			return;
		}
		String filter = variableFilter.getText().trim().toLowerCase(java.util.Locale.ROOT);
		variableList.clear();
		for (FlightDataType type : model.variables()) {
			if (filter.isEmpty() || type.getName().toLowerCase(java.util.Locale.ROOT).contains(filter)) {
				variableList.addElement(type);
			}
		}
	}

	/** The variables the state table shows: those plotted, then a few more that help compare runs. */
	private List<FlightDataType> stateVariables() {
		java.util.LinkedHashSet<FlightDataType> types = new java.util.LinkedHashSet<>();
		for (List<FlightDataType> row : model.getPlots()) {
			types.addAll(row);
		}
		types.addAll(STATE_EXTRAS);
		List<FlightDataType> available = model.variables();
		types.retainAll(available);
		return List.copyOf(types);
	}

	/** One row per event, in order, with when it happens in each run: time, altitude and speed. */
	private class EventsModel extends AbstractTableModel {
		private record Row(String name, java.util.Map<FlightRun, Double> times) {}
		private List<Row> rows = List.of();
		private List<FlightRun> runs = List.of();

		void update(List<FlightRun> visible) {
			runs = visible;
			java.util.Map<String, Row> byKey = new java.util.LinkedHashMap<>();
			for (FlightRun run : visible) {
				java.util.Map<String, Integer> seen = new java.util.HashMap<>();
				for (info.openrocket.core.simulation.FlightEvent event : run.getBranch().getEvents()) {
					if (event.getType() == info.openrocket.core.simulation.FlightEvent.Type.ALTITUDE) {
						continue;
					}
					String name = event.getType().toString();
					if (event.getSource() != null
							&& event.getType() == info.openrocket.core.simulation.FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT) {
						name = name + ", " + event.getSource().getName();
					}
					int n = seen.merge(name, 1, Integer::sum);
					String key = name + "#" + n;
					String rowName = name;
					byKey.computeIfAbsent(key, k -> new Row(rowName, new java.util.HashMap<>())).times()
							.put(run, event.getTime());
				}
			}
			List<Row> sorted = new java.util.ArrayList<>(byKey.values());
			sorted.sort(java.util.Comparator.comparingDouble(row -> row.times().values().stream()
					.mapToDouble(Double::doubleValue).min().orElse(0)));
			rows = sorted;
			fireTableStructureChanged();
		}

		@Override public int getRowCount() { return rows.size(); }
		@Override public int getColumnCount() { return 1 + runs.size(); }
		@Override public String getColumnName(int column) {
			return column == 0 ? trans.get("FlightAnalysis.Event")
					: String.format(trans.get("FlightAnalysis.EventColumn"), runs.get(column - 1).getName());
		}
		@Override public Object getValueAt(int row, int column) {
			Row r = rows.get(row);
			if (column == 0) {
				return r.name();
			}
			FlightRun run = runs.get(column - 1);
			Double t = r.times().get(run);
			if (t == null) {
				return "";
			}
			var branch = run.getBranch();
			double altitude = FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_ALTITUDE, t);
			double speed = FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_VELOCITY_TOTAL, t);
			return UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().toString(t) + " / "
					+ (Double.isFinite(altitude) ? UnitGroup.UNITS_DISTANCE.getDefaultUnit().toString(altitude) : "")
					+ " / " + (Double.isFinite(speed) ? UnitGroup.UNITS_VELOCITY.getDefaultUnit().toString(speed) : "");
		}
	}

	/** A pinned run: its line, name and detail */
	private static class WorkspaceRunRenderer extends JPanel implements javax.swing.ListCellRenderer<FlightRun> {
		private final JLabel name = new JLabel();
		private final JLabel detail = WorkspaceStyle.number("", 11, WorkspaceStyle.Keys.MUTED);

		WorkspaceRunRenderer() {
			super(new MigLayout("ins 8 12 8 12, gap " + WorkspaceStyle.px(8) + " 2, fillx", "[][grow, fill]"));
			name.setFont(WorkspaceStyle.ui(12.5f, WorkspaceStyle.Weight.BOLD));
			add(name, "cell 1 0, wmin 0");
			add(detail, "cell 1 1, wmin 0");
			setBorder(javax.swing.BorderFactory.createMatteBorder(0, 0, 1, 0,
					WorkspaceStyle.color(WorkspaceStyle.Keys.LINE)));
		}

		@Override
		public Component getListCellRendererComponent(JList<? extends FlightRun> list, FlightRun run, int index,
				boolean selected, boolean focus) {
			if (getComponentCount() > 2) {
				remove(2);
			}
			add(new JLabel(new RunIcon(run)), "cell 0 0");
			name.setText(run.getBranch() == null ? String.format(trans.get("FlightAnalysis.NoTrace"), run.getName())
					: run.getName());
			name.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.INK));
			detail.setText(run.getDetail());
			setToolTipText(run.getDetail());
			setBackground(WorkspaceStyle.color(selected ? WorkspaceStyle.Keys.ACCENT_SOFT : WorkspaceStyle.Keys.PANEL));
			return this;
		}
	}

	/** A variable in the list, with its unit */
	private static class VariableRenderer extends DefaultListCellRenderer {
		@Override
		public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
				boolean focus) {
			super.getListCellRendererComponent(list, value, index, selected, false);
			if (value instanceof FlightDataType type) {
				String unit = FlightAnalysisChart.units(type).getDefaultUnit().getUnit();
				setText("<html>" + type.getName() + (unit.isEmpty() ? "" : " <font color='#59606C'>" + unit
						+ "</font>") + "</html>");
			}
			setFont(WorkspaceStyle.ui(12.5f));
			setBorder(WorkspaceStyle.pad(3, 6, 3, 6));
			return this;
		}
	}

	/** Adds a control to the right end of the plots' header, such as a toggle for a panel docked beside them. */
	public void addHeaderAction(JComponent action) {
		headerActions.add(action);
		headerActions.setVisible(true);
		headerActions.revalidate();
	}

	/** Returns whether any run is pinned. */
	public boolean hasRuns() {
		return !model.getRuns().isEmpty();
	}

	/** Returns the document whose flights are shown. */
	public OpenRocketDocument getDocument() {
		return document;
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

	/** Stop following the document and close the playback window. */
	public void dispose() {
		if (playbackDialog != null && playbackDialog.isDisplayable()) playbackDialog.dispose();
		document.removeDocumentChangeListener(documentListener);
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
		readings.types = workspaceLook ? stateVariables() : model.variables();
		readings.runs = model.getVisibleRuns();
		readings.fireTableStructureChanged();
		for (int i = 0; i < table.getColumnCount() && !workspaceLook; i++) {
			int width = i == 0 ? 180 : 115;
			table.getColumnModel().getColumn(i).setPreferredWidth(width);
			table.getColumnModel().getColumn(i).setWidth(width);
		}
		if (workspaceLook) {
			List<FlightAnalysisChart.Mark> marks = new java.util.ArrayList<>();
			java.util.Set<String> labelled = new java.util.HashSet<>();
			for (var entry : events) {
				if (!LABELLED_EVENTS.contains(entry.event().getType())) {
					continue;
				}
				String label = entry.event().getType() + " "
						+ UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().toString(entry.event().getTime());
				// The first run's events only, so the labels do not pile up
				if (!readings.runs.isEmpty() && entry.run() == readings.runs.get(0) && labelled.add(label)) {
					marks.add(new FlightAnalysisChart.Mark(entry.event().getTime(), label));
				}
			}
			plots.setEvents(marks);
			FlightAnalysisModel.Preset preset = model.getPreset();
			if (preset == null) {
				presetGroup.clearSelection();
			} else {
				presetButtons.get(preset).setSelected(true);
			}
			var unit = UnitGroup.UNITS_SHORT_TIME.getDefaultUnit();
			double[] shown = plots.getFullRange();
			range.setText(String.format(trans.get("FlightAnalysis.Range"), unit.toString(shown[0]),
					unit.toStringUnit(shown[1])));
			eventRows.update(readings.runs);
			filterVariables();
		}
		refreshing = false;
		setTime(Math.min(time, end));
	}

	private void updateRunActions() {
		FlightRun run = pinned.getSelectedValue();
		freeze.setEnabled(run != null && !run.isSnapshot() && run.getBranch() != null);
		remove.setEnabled(run != null);
		// Only a run that has never flown needs this; hide it otherwise so the row stays short
		runNow.setVisible(run != null && !run.isSnapshot() && run.getBranch() == null);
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
		if (workspaceLook) {
			String t = UnitGroup.UNITS_SHORT_TIME.toStringUnit(time);
			timeChip.setText("t = " + t);
			stateTitle.setText(String.format(trans.get("FlightAnalysis.StateAt"), t).toUpperCase(java.util.Locale.ROOT));
			watchAt.setText(String.format(trans.get("FlightAnalysis.WatchAt"), t));
			watchAt.setEnabled(playback.isEnabled());
		}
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
