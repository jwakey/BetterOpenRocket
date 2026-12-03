package info.openrocket.swing.gui.dialogs.motor;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.database.motor.ThrustCurveMotorSet;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.motor.ThrustCurveMotor;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.dialogs.motor.thrustcurve.ImpulseClass;
import info.openrocket.swing.gui.scalefigure.FlightResultsStrip.Metric;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.widgets.WrapRows;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import info.openrocket.swing.gui.util.SwingPreferences;
import net.miginfocom.swing.MigLayout;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The motor picker of the workspace shell. Every motor that fits the mount is flown on this rocket, at this
 * configuration's launch site, so candidates are compared by what they do rather than by their data sheet.
 * Candidates that break the user's limits are hidden or greyed out.
 */
public class MotorCandidatesPanel extends JPanel {
	private static final Translator trans = Application.getTranslator();
	/** Candidates simulated at most, nearest to the current motor's impulse first */
	private static final int MAX_FLOWN = 60;

	private final OpenRocketDocument document;
	private final FlightConfigurationId id;
	private final MotorMount mount;
	private final Runnable close;
	private final Consumer<Simulation> pin;
	private final ThrustCurveMotor currentMotor;
	private final double currentDelay;

	/** One motor that fits the mount, with its flight on this rocket once simulated */
	private static final class Candidate {
		final ThrustCurveMotor motor;
		final double overhang;
		Simulation simulation;
		FlightData data;
		boolean failed;

		Candidate(ThrustCurveMotor motor, double overhang) {
			this.motor = motor;
			this.overhang = overhang;
		}

		char impulseClass() {
			return impulseClassOf(motor.getTotalImpulseEstimate());
		}

		double value(Metric metric) {
			return metric.of(data);
		}
	}

	private final List<Candidate> fitting = new ArrayList<>();
	private final List<Candidate> shown = new ArrayList<>();
	private final Map<String, Integer> hiddenBy = new LinkedHashMap<>();
	private Candidate selected;
	/** Whether the user picked the previewed candidate, so the panel stops choosing one */
	private boolean picked;
	private double selectedDelay = Double.NaN;
	private int flown;
	private long started;
	private long finished;
	private ExecutorService executor;

	private final DoubleModel maxOverhang = new DoubleModel(0.04, UnitGroup.UNITS_MOTOR_DIMENSIONS, 0);
	private final Set<Character> classes = new TreeSet<>();
	private final Set<String> makers = new TreeSet<>();
	private final Set<String> offMakers = new java.util.HashSet<>();
	private boolean showHidden;
	private final JTextField search = new JTextField();

	private final CandidateModel model = new CandidateModel();
	private final JTable table = new JTable(model) {
		@Override
		public boolean getScrollableTracksViewportWidth() {
			// Scroll sideways rather than squeeze the columns below their widths into "..."
			return getParent() == null || getPreferredSize().width <= getParent().getWidth();
		}
	};
	private final JLabel info = WorkspaceStyle.text("", 12, Keys.MUTED);
	private final JPanel hiddenPanel = new JPanel(new MigLayout("wrap 2, ins 0, gap 8 4, fillx", "[grow,fill][right]"));
	private final JPanel catalogue = new JPanel(new MigLayout("wrap 1, ins 0, gap 0 6, fillx", "[grow,fill]"));
	private final MotorCandidateCharts.TradeSpace tradeSpace = new MotorCandidateCharts.TradeSpace();
	private final MotorCandidateCharts.ThrustCurve thrustCurve = new MotorCandidateCharts.ThrustCurve();
	private final JPanel preview = new JPanel(new MigLayout("wrap 1, ins 0, gap 0, fillx", "[grow,fill]"));

	/**
	 * @param pin	pins a candidate's flight to the flight plots for comparison
	 */
	public MotorCandidatesPanel(OpenRocketDocument document, FlightConfigurationId id, MotorMount mount,
			Runnable close, Consumer<Simulation> pin) {
		super(new BorderLayout());
		this.document = document;
		this.id = id;
		this.mount = mount;
		this.close = close;
		this.pin = pin;
		MotorConfiguration current = mount.getMotorConfig(id);
		this.currentMotor = current.getMotor() instanceof ThrustCurveMotor motor ? motor : null;
		this.currentDelay = current.getEjectionDelay();
		setBackground(WorkspaceStyle.color(Keys.PANEL));
		setMinimumSize(new Dimension(0, 0));

		findCandidates();
		add(bar(), BorderLayout.NORTH);
		add(scroll(buildLeft(), px(275), 0, 0, 0, 1), BorderLayout.WEST);
		add(buildCenter(), BorderLayout.CENTER);
		add(scroll(buildRight(), px(300), 0, 1, 0, 0), BorderLayout.EAST);
		refilter();
		flyAll();
	}

	private JComponent bar() {
		JPanel bar = new JPanel(new MigLayout("ins 6 12 6 12, gap 8, aligny center, fillx", "[]push[]"));
		bar.setBackground(WorkspaceStyle.color(Keys.SECTION));
		bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		bar.add(WorkspaceStyle.text(String.format(trans.get("MotorPicker.crumb"), mount.toString(),
				UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(mount.getMotorMountDiameter()),
				document.getRocket().getFlightConfiguration(id).getName()), 12.5f, Keys.INK2), "wmin 0");
		JButton closeButton = WorkspaceStyle.toolButton(trans.get("MotorPicker.close"));
		closeButton.addActionListener(e -> close.run());
		bar.add(closeButton);
		return bar;
	}

	/** A column that takes the width of its scroll pane, and its height when taller than its content */
	private static final class Column extends JPanel implements javax.swing.Scrollable {
		Column(JComponent content) {
			super(new BorderLayout());
			setOpaque(false);
			add(content, BorderLayout.CENTER);
		}

		@Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return px(16); }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return r.height; }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return getParent() instanceof javax.swing.JViewport viewport
					&& viewport.getHeight() > getPreferredSize().height;
		}
	}

	private static JScrollPane scroll(JComponent content, int width, int top, int left, int bottom, int right) {
		JScrollPane scroll = new JScrollPane(new Column(content), ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createMatteBorder(top, left, bottom, right, WorkspaceStyle.color(Keys.LINE)));
		scroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		scroll.getVerticalScrollBar().setUnitIncrement(px(16));
		scroll.setPreferredSize(new Dimension(width, 0));
		return scroll;
	}

	private static JPanel section(String title) {
		JPanel section = new JPanel(new MigLayout("wrap 1, fillx, ins 12 12 12 12, gap 0 6", "[grow,fill]"));
		section.setBackground(WorkspaceStyle.color(Keys.PANEL));
		section.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)));
		if (title != null) {
			section.add(WorkspaceStyle.caps(title), "gapbottom 2");
		}
		return section;
	}

	private static JPanel grid() {
		JPanel grid = new JPanel(new MigLayout("wrap 3, ins 0, gap 8 6, fillx", "[grow,fill][" + px(86) + "!][]"));
		grid.setOpaque(false);
		return grid;
	}

	private static JLabel mono(String text, String colorKey) {
		JLabel label = WorkspaceStyle.text(text, 12.5f, colorKey);
		label.setFont(WorkspaceStyle.mono(12.5f));
		return label;
	}

	private static JTextArea note(String text) {
		JTextArea area = new JTextArea(text);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setEditable(false);
		area.setFocusable(false);
		area.setOpaque(false);
		area.setBorder(null);
		area.setFont(WorkspaceStyle.ui(11.5f));
		area.setForeground(WorkspaceStyle.color(Keys.MUTED));
		return area;
	}

	private static void readOnly(JPanel grid, String key, String value) {
		grid.add(WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK), "wmin 0");
		grid.add(mono(value, Keys.INK), "span 2, right");
	}

	/** Adds a number field; returns its spinner. */
	private static JSpinner number(JPanel grid, String key, DoubleModel model) {
		grid.add(WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK), "wmin 0");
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
		grid.add(spinner, "growx");
		UnitSelector unit = new UnitSelector(model);
		unit.setFont(WorkspaceStyle.mono(11));
		unit.setForeground(WorkspaceStyle.color(Keys.MUTED));
		unit.setQuiet(WorkspaceStyle.color(Keys.INPUT_LINE));
		grid.add(unit);
		return spinner;
	}

	// ---- Candidates ----

	static char impulseClassOf(double totalImpulse) {
		for (ImpulseClass c : ImpulseClass.values()) {
			if (totalImpulse > c.getLow() && totalImpulse <= c.getHigh()) {
				return c.toString().charAt(0);
			}
		}
		return '?';
	}

	/** Collects the motors that fit the mount's diameter, one per motor type, and picks the starting filters. */
	private void findCandidates() {
		double diameter = mount.getMotorMountDiameter();
		double mountLength = mount.getLength();
		for (ThrustCurveMotorSet set : Application.getThrustCurveMotorSetDatabase().getMotorSets()) {
			// A mount's inner diameter is a little larger than the motors made for it
			if (set.getDiameter() > diameter + 0.0005 || set.getDiameter() < diameter - 0.003
					|| set.getMotors().isEmpty()) {
				continue;
			}
			ThrustCurveMotor motor = set.getMotors().get(0);
			if (currentMotor != null && set.matches(currentMotor)) {
				motor = currentMotor;
			}
			if (!motor.isAvailable() && motor != currentMotor) {
				continue;
			}
			fitting.add(new Candidate(motor, motor.getLength() - mountLength));
		}
		if (currentMotor != null && fitting.stream().noneMatch(c -> c.motor == currentMotor)) {
			fitting.add(new Candidate(currentMotor, currentMotor.getLength() - mountLength));
		}
		Set<Character> present = new TreeSet<>();
		for (Candidate c : fitting) {
			present.add(c.impulseClass());
			makers.add(c.motor.getManufacturer().getDisplayName());
		}
		if (currentMotor != null) {
			char own = impulseClassOf(currentMotor.getTotalImpulseEstimate());
			for (char c : present) {
				if (Math.abs(c - own) <= 1) {
					classes.add(c);
				}
			}
			double overhang = currentMotor.getLength() - mountLength;
			maxOverhang.setValue(Math.max(0.04, Math.ceil((overhang + 0.005) * 100) / 100));
		} else {
			classes.addAll(present);
		}
		maxOverhang.addChangeListener(e -> refilter());
	}

	/** Flies the candidates in the chosen classes on copies of the rocket, a few at a time. */
	private void flyAll() {
		if (executor != null) {
			executor.shutdownNow();
		}
		int threads = Math.max(1, Math.min(SwingPreferences.getMaxThreadCount(), 8));
		executor = Executors.newFixedThreadPool(threads, runnable -> {
			Thread thread = new Thread(runnable, "Motor candidates");
			thread.setDaemon(true);
			return thread;
		});
		started = System.currentTimeMillis();
		List<Candidate> queue = new ArrayList<>();
		for (Candidate c : fitting) {
			if (c.data == null && !c.failed && (classes.contains(c.impulseClass()) || c.motor == currentMotor)) {
				queue.add(c);
			}
		}
		double target = currentMotor == null ? 0 : currentMotor.getTotalImpulseEstimate();
		queue.sort(Comparator.comparingDouble(c -> Math.abs(c.motor.getTotalImpulseEstimate() - target)));
		for (Candidate c : queue.subList(0, Math.min(MAX_FLOWN, queue.size()))) {
			Simulation simulation = simulationWith(c.motor);
			c.simulation = simulation;
			executor.submit(() -> {
				FlightData data = null;
				try {
					simulation.simulate();
					data = simulation.getSimulatedData();
				} catch (Exception | LinkageError e) {
					// Shown as not flown
				}
				FlightData result = data;
				SwingUtilities.invokeLater(() -> {
					c.data = result;
					c.failed = result == null;
					flown++;
					finished = System.currentTimeMillis();
					refilter();
				});
			});
		}
	}

	/** Returns the delays a motor is sold with, leaving out the plugged and placeholder values. */
	static double[] delaysOf(ThrustCurveMotor motor) {
		return java.util.Arrays.stream(motor.getStandardDelays()).filter(d -> d >= 0 && d < 60).distinct().sorted()
				.toArray();
	}

	private static double nearestDelay(ThrustCurveMotor motor, double wanted) {
		double[] delays = delaysOf(motor);
		if (delays.length == 0) {
			return Motor.PLUGGED_DELAY;
		}
		if (!Double.isFinite(wanted)) {
			return delays[delays.length / 2];
		}
		double best = delays[0];
		for (double d : delays) {
			if (Math.abs(d - wanted) < Math.abs(best - wanted)) {
				best = d;
			}
		}
		return best;
	}

	/** Returns a flight of this configuration with another motor in the mount, on a copy of the rocket. */
	private Simulation simulationWith(ThrustCurveMotor motor) {
		Rocket copy = document.getRocket().copyWithOriginalID();
		RocketComponent part = copy.findComponent(((RocketComponent) mount).getID());
		MotorMount copyMount = (MotorMount) part;
		MotorConfiguration config = new MotorConfiguration(copyMount, id, copyMount.getMotorConfig(id));
		config.setMotor(motor);
		config.setEjectionDelay(nearestDelay(motor, currentDelay));
		copyMount.setMotorConfig(config, id);
		Simulation simulation = new Simulation(copy);
		simulation.setFlightConfigurationId(id);
		simulation.setName(String.format(trans.get("MotorPicker.previewName"), motor.getDesignation()));
		for (Simulation source : document.getSimulations()) {
			if (id.equals(source.getFlightConfigurationId())) {
				simulation.getOptions().copyConditionsFrom(source.getOptions());
				break;
			}
		}
		return simulation;
	}

	@Override
	public void removeNotify() {
		if (executor != null) {
			executor.shutdownNow();
		}
		super.removeNotify();
	}

	private static SwingPreferences preferences() {
		return (SwingPreferences) Application.getPreferences();
	}

	/** Returns the rule a candidate breaks, as a translation key, or null if it passes them all. */
	private String brokenRule(Candidate c) {
		if (c.overhang > maxOverhang.getValue() + 1e-9) {
			return "MotorPicker.rule.long";
		}
		if (!classes.contains(c.impulseClass()) && c.motor != currentMotor) {
			return "MotorPicker.rule.class";
		}
		if (offMakers.contains(c.motor.getManufacturer().getDisplayName()) && c.motor != currentMotor) {
			return "MotorPicker.rule.maker";
		}
		if (c.data == null) {
			return null;
		}
		SwingPreferences prefs = preferences();
		double rail = prefs.getFlightLimitMinRailExit();
		if (rail > 0 && c.value(Metric.RAIL_EXIT) < rail) {
			return "MotorPicker.rule.rail";
		}
		double stability = prefs.getFlightLimitMinStability();
		if (stability > 0 && c.value(Metric.MIN_STABILITY) < stability) {
			return "MotorPicker.rule.stability";
		}
		double ceiling = prefs.getFlightLimitCeiling();
		if (ceiling > 0 && c.value(Metric.APOGEE) > ceiling) {
			return "MotorPicker.rule.ceiling";
		}
		return null;
	}

	private boolean matchesSearch(Candidate c) {
		String text = search.getText().trim().toLowerCase(Locale.ROOT);
		return text.isEmpty() || c.motor.getDesignation().toLowerCase(Locale.ROOT).contains(text)
				|| c.motor.getManufacturer().getDisplayName().toLowerCase(Locale.ROOT).contains(text);
	}

	/** Applies the filters and rules, and refreshes everything that shows the candidates. */
	private void refilter() {
		shown.clear();
		hiddenBy.clear();
		for (Candidate c : fitting) {
			if (!matchesSearch(c)) {
				continue;
			}
			String rule = brokenRule(c);
			if (rule != null) {
				hiddenBy.merge(rule, 1, Integer::sum);
			}
			if (rule == null || showHidden || c.motor == currentMotor) {
				if (c.data != null || rule == null || showHidden) {
					shown.add(c);
				}
			}
		}
		shown.sort(Comparator.comparingDouble((Candidate c) -> c.data == null ? Double.NEGATIVE_INFINITY
				: c.value(Metric.APOGEE)).reversed());
		if (!picked || selected == null || !shown.contains(selected)) {
			selected = shown.stream().filter(c -> c.motor != currentMotor && c.data != null && brokenRule(c) == null)
					.findFirst().orElse(shown.isEmpty() ? null : shown.get(0));
			selectedDelay = Double.NaN;
		}
		model.fireTableDataChanged();
		int row = shown.indexOf(selected);
		if (row >= 0) {
			table.getSelectionModel().setSelectionInterval(row, row);
			if (!picked) {
				table.scrollRectToVisible(table.getCellRect(row, 0, true));
			}
		}
		int toFly = (int) Math.min(MAX_FLOWN, fitting.stream().filter(c -> c.simulation != null).count());
		info.setText(flown < toFly
				? String.format(trans.get("MotorPicker.flying"), shown.size(), flown, toFly)
				: String.format(trans.get("MotorPicker.flown"), shown.size(), flown, (finished - started) / 1000.0));
		refreshHidden();
		refreshCharts();
		refreshPreview();
	}

	private void refreshHidden() {
		hiddenPanel.removeAll();
		for (var entry : hiddenBy.entrySet()) {
			String text = switch (entry.getKey()) {
				case "MotorPicker.rule.long" -> String.format(trans.get(entry.getKey()),
						UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(maxOverhang.getValue()));
				case "MotorPicker.rule.rail" -> String.format(trans.get(entry.getKey()),
						UnitGroup.UNITS_VELOCITY.toStringUnit(preferences().getFlightLimitMinRailExit()));
				case "MotorPicker.rule.stability" -> String.format(trans.get(entry.getKey()),
						UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(preferences().getFlightLimitMinStability()));
				default -> trans.get(entry.getKey());
			};
			hiddenPanel.add(WorkspaceStyle.text(text, 12.5f, Keys.INK), "wmin 0");
			hiddenPanel.add(mono(Integer.toString(entry.getValue()), Keys.INK));
		}
		if (hiddenBy.isEmpty()) {
			hiddenPanel.add(WorkspaceStyle.text(trans.get("MotorPicker.noneHidden"), 12.5f, Keys.MUTED), "span");
		}
		hiddenPanel.revalidate();
		hiddenPanel.repaint();
	}

	// ---- Left: filters ----

	private JComponent buildLeft() {
		JPanel left = new JPanel(new MigLayout("wrap 1, fillx, ins 0, gap 0", "[grow,fill]"));
		left.setBackground(WorkspaceStyle.color(Keys.PANEL));

		JPanel fits = section(trans.get("MotorPicker.fits"));
		JPanel fitGrid = grid();
		readOnly(fitGrid, "MotorPicker.diameter", UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(
				mount.getMotorMountDiameter()));
		number(fitGrid, "MotorPicker.maxOverhang", maxOverhang);
		readOnly(fitGrid, "MotorPicker.mountLength", UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(mount.getLength()));
		fits.add(fitGrid);
		fits.add(note(trans.get("MotorPicker.fits.note")), "wmin 0");
		left.add(fits);

		JPanel safe = section(trans.get("MotorPicker.safe"));
		JPanel safeGrid = grid();
		SwingPreferences prefs = preferences();
		for (JSpinner spinner : List.of(
				number(safeGrid, "MotorPicker.minRail", new DoubleModel(prefs, "FlightLimitMinRailExit",
						UnitGroup.UNITS_VELOCITY, 0)),
				number(safeGrid, "MotorPicker.minStability", new DoubleModel(prefs, "FlightLimitMinStability",
						UnitGroup.UNITS_STABILITY_CALIBERS, 0)),
				number(safeGrid, "MotorPicker.ceiling", new DoubleModel(prefs, "FlightLimitCeiling",
						UnitGroup.UNITS_DISTANCE, 0)))) {
			spinner.addChangeListener(e -> refilter());
		}
		safe.add(safeGrid);
		safe.add(note(trans.get("MotorPicker.safe.note")), "wmin 0");
		left.add(safe);

		JPanel cat = section(trans.get("MotorPicker.catalogue"));
		catalogue.setOpaque(false);
		buildCatalogue();
		cat.add(catalogue);
		left.add(cat);

		JPanel hidden = section(trans.get("MotorPicker.hidden"));
		hidden.setBorder(null);
		hiddenPanel.setOpaque(false);
		hidden.add(hiddenPanel);
		JToggleButton greyed = WorkspaceStyle.toolButton(new JToggleButton(trans.get("MotorPicker.showHidden")), 12);
		greyed.addActionListener(e -> {
			showHidden = greyed.isSelected();
			refilter();
		});
		hidden.add(greyed, "growx 0, gaptop 6");
		left.add(hidden);
		return left;
	}

	private void buildCatalogue() {
		catalogue.removeAll();
		Set<Character> present = new TreeSet<>();
		for (Candidate c : fitting) {
			present.add(c.impulseClass());
		}
		JPanel classRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, px(4), 0));
		classRow.setOpaque(false);
		for (char c : present) {
			JToggleButton button = chip(String.valueOf(c), classes.contains(c));
			button.addActionListener(e -> {
				if (button.isSelected()) {
					classes.add(c);
				} else {
					classes.remove(c);
				}
				flyAll();
				buildCatalogue();
				refilter();
			});
			classRow.add(button);
		}
		catalogue.add(classRow);
		JPanel makerRow = new JPanel(new MigLayout("ins 0, gap 4 4, nogrid"));
		makerRow.setOpaque(false);
		Set<String> inClasses = new TreeSet<>();
		for (Candidate c : fitting) {
			if (classes.contains(c.impulseClass())) {
				inClasses.add(c.motor.getManufacturer().getDisplayName());
			}
		}
		int rowWidth = 0;
		for (String maker : inClasses) {
			JToggleButton button = chip(maker, !offMakers.contains(maker));
			button.addActionListener(e -> {
				if (button.isSelected()) {
					offMakers.remove(maker);
				} else {
					offMakers.add(maker);
				}
				refilter();
			});
			int chipWidth = button.getPreferredSize().width + px(4);
			boolean wrap = rowWidth > 0 && rowWidth + chipWidth > px(240);
			makerRow.add(button, wrap ? "newline" : "");
			rowWidth = (wrap ? 0 : rowWidth) + chipWidth;
		}
		catalogue.add(makerRow, "gaptop 4");
		JLabel source = WorkspaceStyle.text(String.format(trans.get("MotorPicker.source"), fitting.size()), 11, Keys.MUTED);
		source.setFont(WorkspaceStyle.mono(11));
		catalogue.add(source, "gaptop 4");
		catalogue.revalidate();
		catalogue.repaint();
	}

	/** A toggle drawn dark when on, as the mockup's class and maker chips */
	private static JToggleButton chip(String text, boolean on) {
		JToggleButton button = new JToggleButton(text, on);
		button.setFont(WorkspaceStyle.ui(12, Weight.MEDIUM));
		button.putClientProperty(FlatClientProperties.STYLE, "arc: 6; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 1; margin: 2,7,2,7; background: $OR.ws.panel; foreground: $OR.ws.ink2;"
				+ " borderColor: $OR.ws.inputLine; selectedBackground: $OR.ws.ink; selectedForeground: $OR.ws.panel;"
				+ " hoverBackground: $OR.ws.section");
		return button;
	}

	// ---- Center: the table and charts ----

	private JComponent buildCenter() {
		JPanel center = new JPanel(new BorderLayout());
		center.setBackground(WorkspaceStyle.color(Keys.PANEL));
		JPanel title = new JPanel(new MigLayout("ins 0, gap 8, aligny center"));
		title.setOpaque(false);
		title.add(WorkspaceStyle.caps(trans.get("MotorPicker.candidates")));
		info.setFont(WorkspaceStyle.mono(12));
		title.add(info);
		search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, trans.get("MotorPicker.search"));
		search.setFont(WorkspaceStyle.ui(12.5f));
		search.setColumns(16);
		search.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent e) { refilter(); }
			@Override public void removeUpdate(DocumentEvent e) { refilter(); }
			@Override public void changedUpdate(DocumentEvent e) { refilter(); }
		});
		// Wraps onto a second row when the table is narrow, with the search kept to the right
		WrapRows head = new WrapRows(px(8), 1, title, search);
		head.setBackground(WorkspaceStyle.color(Keys.PANEL));
		head.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, WorkspaceStyle.color(Keys.LINE)), WorkspaceStyle.pad(8, 12, 8, 12)));
		center.add(head, BorderLayout.NORTH);

		styleTable();
		JScrollPane tableScroll = new JScrollPane(table);
		tableScroll.setBorder(BorderFactory.createEmptyBorder());
		tableScroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		JPanel top = new JPanel(new BorderLayout());
		top.setBackground(WorkspaceStyle.color(Keys.PANEL));
		top.add(tableScroll, BorderLayout.CENTER);
		JTextArea about = note(trans.get("MotorPicker.table.note"));
		about.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(1, 0, 0, 0, WorkspaceStyle.color(Keys.LINE)), WorkspaceStyle.pad(6, 12, 8, 12)));
		top.add(about, BorderLayout.SOUTH);

		JPanel charts = new JPanel(new GridLayout(1, 2));
		charts.setBackground(WorkspaceStyle.color(Keys.LINE));
		charts.add(chart(trans.get("MotorPicker.tradeSpace"), trans.get("MotorPicker.tradeSpace.axes"), tradeSpace, true));
		charts.add(chart(trans.get("MotorPicker.thrust"), trans.get("MotorPicker.thrust.axes"), thrustCurve, false));

		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, charts);
		split.setBorder(null);
		split.setDividerSize(px(3));
		split.setResizeWeight(0.55);
		split.setContinuousLayout(true);
		center.add(split, BorderLayout.CENTER);
		return center;
	}

	private static JComponent chart(String title, String axes, JComponent plot, boolean divider) {
		JPanel panel = new JPanel(new MigLayout("wrap 2, ins 10 12 10 12, gap 4 6, fill", "[grow][]", "[][grow,fill]"));
		panel.setBackground(WorkspaceStyle.color(Keys.PANEL));
		panel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, divider ? 1 : 0, WorkspaceStyle.color(Keys.LINE)));
		panel.add(WorkspaceStyle.caps(title));
		JLabel axesLabel = WorkspaceStyle.text(axes, 11, Keys.MUTED);
		axesLabel.setFont(WorkspaceStyle.mono(11));
		panel.add(axesLabel);
		panel.add(plot, "span, grow, wmin 0, hmin 0");
		return panel;
	}

	private void styleTable() {
		table.setRowHeight(px(29));
		table.setShowGrid(false);
		table.setIntercellSpacing(new Dimension(0, 0));
		table.setFillsViewportHeight(true);
		table.setBackground(WorkspaceStyle.color(Keys.PANEL));
		table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		table.getTableHeader().setReorderingAllowed(false);
		table.getTableHeader().setDefaultRenderer(new HeaderRenderer());
		table.setDefaultRenderer(Object.class, new CellRenderer());
		table.getSelectionModel().addListSelectionListener(e -> {
			int row = table.getSelectedRow();
			if (!e.getValueIsAdjusting() && row >= 0 && row < shown.size() && shown.get(row) != selected) {
				selected = shown.get(row);
				picked = true;
				selectedDelay = Double.NaN;
				// The rows draw their outline from the previewed motor. JTable repainted them while a mouse click
				// was still adjusting the selection, before the preview changed, and skips the repaint now.
				table.repaint();
				refreshCharts();
				refreshPreview();
			}
		});
		int[] widths = { 210, 74, 62, 62, 104, 76, 74, 86, 84, 92 };
		for (int i = 0; i < widths.length; i++) {
			table.getColumnModel().getColumn(i).setPreferredWidth(px(widths[i]));
		}
	}

	private static final String[] COLUMNS = { "MotorPicker.col.motor", "MotorPicker.col.total",
			"MotorPicker.col.average", "MotorPicker.col.burn", "MotorPicker.col.fit", "MotorPicker.col.rail",
			"MotorPicker.col.apogee", "MotorPicker.col.mach", "MotorPicker.col.stability", "MotorPicker.col.delay" };
	/** The first column of what the motor does on this rocket */
	private static final int FLIGHT_COLUMNS = 5;

	private final class CandidateModel extends AbstractTableModel {
		@Override public int getRowCount() { return shown.size(); }
		@Override public int getColumnCount() { return COLUMNS.length; }
		@Override public String getColumnName(int column) { return trans.get(COLUMNS[column]); }

		@Override
		public Object getValueAt(int row, int column) {
			Candidate c = shown.get(row);
			ThrustCurveMotor m = c.motor;
			boolean flownYet = c.data != null;
			String pending = c.failed ? trans.get("MotorPicker.failed") : "\u2026";
			return switch (column) {
				case 0 -> m.getDesignation();
				case 1 -> UnitGroup.UNITS_IMPULSE.getDefaultUnit().toString(m.getTotalImpulseEstimate());
				case 2 -> UnitGroup.UNITS_FORCE.getDefaultUnit().toString(m.getAverageThrustEstimate());
				case 3 -> UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().toString(m.getBurnTimeEstimate());
				case 4 -> c.overhang <= 0 ? trans.get("MotorPicker.fitsTag")
						: "+" + UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(c.overhang);
				case 5 -> flownYet ? Metric.RAIL_EXIT.units().getDefaultUnit().toString(c.value(Metric.RAIL_EXIT)) : pending;
				case 6 -> flownYet ? Metric.APOGEE.units().getDefaultUnit().toString(c.value(Metric.APOGEE)) : pending;
				case 7 -> flownYet ? Metric.MACH.units().getDefaultUnit().toString(c.value(Metric.MACH)) : pending;
				case 8 -> flownYet ? Metric.MIN_STABILITY.units().getDefaultUnit().toString(c.value(Metric.MIN_STABILITY))
						: pending;
				case 9 -> flownYet && Double.isFinite(c.value(Metric.OPTIMUM_DELAY))
						? Metric.OPTIMUM_DELAY.units().getDefaultUnit().toString(c.value(Metric.OPTIMUM_DELAY)) : pending;
				default -> "";
			};
		}
	}

	private static String ruleColumnKey(int column) {
		return switch (column) {
			case 4 -> "MotorPicker.rule.long";
			case 5 -> "MotorPicker.rule.rail";
			case 6 -> "MotorPicker.rule.ceiling";
			case 8 -> "MotorPicker.rule.stability";
			default -> null;
		};
	}

	private final class HeaderRenderer extends DefaultTableCellRenderer {
		@Override
		public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected, boolean hasFocus,
				int row, int column) {
			JLabel label = (JLabel) super.getTableCellRendererComponent(t, value, false, false, row, column);
			label.setText(value.toString().toUpperCase(Locale.getDefault()));
			label.setFont(WorkspaceStyle.capsFont(10.5f));
			label.setForeground(WorkspaceStyle.color(Keys.MUTED));
			label.setBackground(WorkspaceStyle.color(Keys.SECTION));
			label.setOpaque(true);
			label.setHorizontalAlignment(column == 0 ? SwingConstants.LEADING : SwingConstants.TRAILING);
			label.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,
					column == FLIGHT_COLUMNS ? 1 : 0, 1, 0, WorkspaceStyle.color(Keys.LINE)), WorkspaceStyle.pad(7, 6, 7, 8)));
			return label;
		}
	}

	private final class CellRenderer extends DefaultTableCellRenderer {
		@Override
		public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected, boolean hasFocus,
				int row, int column) {
			JLabel label = (JLabel) super.getTableCellRendererComponent(t, value, false, false, row, column);
			Candidate c = shown.get(row);
			String rule = brokenRule(c);
			boolean greyed = rule != null && c.motor != currentMotor;
			boolean chosen = c == selected;
			label.setBackground(WorkspaceStyle.color(chosen ? Keys.ACCENT_SOFT : Keys.PANEL));
			String inkKey = greyed ? Keys.FAINT : Keys.INK;
			if (column == 0) {
				String tag = c.motor == currentMotor ? trans.get("MotorPicker.current")
						: chosen ? trans.get("MotorPicker.previewing") : "";
				String maker = c.motor.getManufacturer().getDisplayName();
				// One line: a narrow column cuts the name off rather than wrapping half a second line into view
				label.setText("<html><nobr><b>" + c.motor.getDesignation() + "</b> " + maker
						+ (tag.isEmpty() ? "" : " <font color='" + hex(chosen && c.motor != currentMotor ? Keys.ACCENT
						: Keys.MUTED) + "' size='-1'>" + tag + "</font>") + "</nobr></html>");
				label.setFont(WorkspaceStyle.ui(12.5f));
				label.setHorizontalAlignment(SwingConstants.LEADING);
				label.setForeground(WorkspaceStyle.color(c.motor != currentMotor && rule != null
						&& !"MotorPicker.rule.class".equals(rule) ? Keys.WARN : inkKey));
			} else {
				label.setFont(WorkspaceStyle.mono(12.5f));
				label.setHorizontalAlignment(SwingConstants.TRAILING);
				boolean breaks = rule != null && rule.equals(ruleColumnKey(column));
				label.setForeground(WorkspaceStyle.color(breaks ? Keys.WARN : column == 4 && c.overhang <= 0
						? Keys.MUTED : inkKey));
			}
			java.awt.Color line = WorkspaceStyle.color(Keys.LINE);
			java.awt.Color accent = WorkspaceStyle.color(Keys.ACCENT);
			int leftLine = column == FLIGHT_COLUMNS ? 1 : 0;
			javax.swing.border.Border edge = chosen
					? BorderFactory.createMatteBorder(px(2), column == 0 ? px(2) : 0, px(2),
							column == COLUMNS.length - 1 ? px(2) : 0, accent)
					: BorderFactory.createMatteBorder(0, leftLine, 1, 0, line);
			label.setBorder(BorderFactory.createCompoundBorder(edge, WorkspaceStyle.pad(0, 9, 0, 9)));
			return label;
		}
	}

	private static String hex(String key) {
		java.awt.Color c = WorkspaceStyle.color(key);
		return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
	}

	private void refreshCharts() {
		List<MotorCandidateCharts.Point> points = new ArrayList<>();
		for (Candidate c : shown) {
			if (c.data == null) {
				continue;
			}
			points.add(new MotorCandidateCharts.Point(c.motor.getDesignation(), c.value(Metric.APOGEE),
					c.value(Metric.RAIL_EXIT), c.motor == currentMotor, c == selected,
					brokenRule(c) != null && c.motor != currentMotor));
		}
		tradeSpace.setPoints(points, preferences().getFlightLimitMinRailExit());
		thrustCurve.setMotors(selected == null ? null : selected.motor, currentMotor);
	}

	// ---- Right: the preview ----

	private JComponent buildRight() {
		preview.setBackground(WorkspaceStyle.color(Keys.PANEL));
		return preview;
	}

	private Candidate currentCandidate() {
		for (Candidate c : fitting) {
			if (c.motor == currentMotor) {
				return c;
			}
		}
		return null;
	}

	private void refreshPreview() {
		preview.removeAll();
		if (selected == null) {
			JPanel none = section(trans.get("MotorPicker.previewing"));
			none.add(WorkspaceStyle.text(trans.get("MotorPicker.noneShown"), 12.5f, Keys.MUTED));
			preview.add(none);
			preview.revalidate();
			preview.repaint();
			return;
		}
		ThrustCurveMotor m = selected.motor;
		JPanel head = section(trans.get("MotorPicker.previewing"));
		JLabel name = WorkspaceStyle.text(m.getManufacturer().getDisplayName() + " " + m.getDesignation(), 18, Keys.INK);
		name.setFont(WorkspaceStyle.ui(18, Weight.BOLD));
		head.add(name, "wmin 0");
		List<String> facts = new ArrayList<>();
		if (m.getCaseInfo() != null && !m.getCaseInfo().isBlank()) {
			facts.add(m.getCaseInfo());
		}
		facts.add(UnitGroup.UNITS_IMPULSE.toStringUnit(m.getTotalImpulseEstimate()));
		facts.add(UnitGroup.UNITS_MOTOR_DIMENSIONS.toStringUnit(m.getLength()));
		facts.add(String.format(trans.get("MotorPicker.loaded"), UnitGroup.UNITS_MASS.toStringUnit(m.getLaunchMass())));
		JTextArea factText = note(String.join(" / ", facts));
		factText.setFont(WorkspaceStyle.mono(11.5f));
		head.add(factText, "wmin 0");
		preview.add(head);

		Candidate base = currentCandidate();
		if (selected.data != null) {
			JPanel change = section(base != null && base != selected && currentMotor != null
					? String.format(trans.get("MotorPicker.change"), currentMotor.getDesignation())
					: trans.get("MotorPicker.onRocket"));
			JPanel grid = new JPanel(new MigLayout("wrap 3, ins 0, gap 10 4, fillx", "[grow,fill][right][right]"));
			grid.setOpaque(false);
			compare(grid, "MotorPicker.row.apogee", Metric.APOGEE, base);
			compare(grid, "MotorPicker.row.rail", Metric.RAIL_EXIT, base);
			compare(grid, "MotorPicker.row.mach", Metric.MACH, base);
			compare(grid, "MotorPicker.row.accel", Metric.ACCELERATION, base);
			compare(grid, "MotorPicker.row.stability", Metric.MIN_STABILITY, base);
			compareMass(grid, base);
			compare(grid, "MotorPicker.row.drift", Metric.DRIFT, base);
			change.add(grid);
			preview.add(change);
			preview.add(delaySection());
		}

		JPanel actions = section(null);
		actions.setBorder(null);
		var config = document.getRocket().getFlightConfiguration(id);
		String configName = config.getName();
		String becomes = currentMotor == null || config.isNameOverridden() ? configName
				: configName.replace(currentMotor.getDesignation(currentDelay), selected.motor.getDesignation(
						Double.isFinite(selectedDelay) || selectedDelay == Motor.PLUGGED_DELAY ? selectedDelay
								: nearestDelay(selected.motor, currentDelay)));
		JButton use = new JButton(becomes.equals(configName) ? String.format(trans.get("MotorPicker.use"), configName)
				: String.format(trans.get("MotorPicker.use.becomes"), configName, becomes));
		use.setFont(WorkspaceStyle.ui(13, Weight.BOLD));
		use.putClientProperty(FlatClientProperties.STYLE, "arc: 10; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 0; margin: 8,12,8,12; background: $OR.ws.accent; foreground: $OR.ws.panel;"
				+ " hoverBackground: $OR.ws.accentStrong");
		use.setEnabled(selected.motor != currentMotor || Double.isFinite(selectedDelay));
		use.addActionListener(e -> apply(false));
		JButton add = WorkspaceStyle.toolButton(new JButton(trans.get("MotorPicker.addNew")), 13);
		add.addActionListener(e -> apply(true));
		JButton pinButton = WorkspaceStyle.toolButton(new JButton(trans.get("MotorPicker.pin")), 13);
		pinButton.setEnabled(selected.simulation != null && selected.data != null);
		pinButton.addActionListener(e -> pin.accept(selected.simulation));
		for (AbstractButton b : List.of(use, add, pinButton)) {
			actions.add(b, "growx, wmin 0, gaptop 4");
		}
		JButton legacy = WorkspaceStyle.link(trans.get("MotorPicker.fullCatalogue"));
		legacy.addActionListener(e -> openFullCatalogue());
		actions.add(legacy, "growx 0, gaptop 6");
		preview.add(actions, "pushy, aligny bottom");
		preview.revalidate();
		preview.repaint();
	}

	private void compare(JPanel grid, String key, Metric metric, Candidate base) {
		double value = selected.value(metric);
		double before = base == null || base == selected || base.data == null ? Double.NaN : base.value(metric);
		row(grid, key, Double.isFinite(value) ? withUnit(metric.units(), value) : "\u2013", value - before,
				metric.units());
	}

	/** A value with its unit; unitless values without, as the number font has no glyph for the unit spacing. */
	private static String withUnit(UnitGroup units, double value) {
		return units.getDefaultUnit().getUnit().replace("​", "").isBlank() ? units.getDefaultUnit().toString(value)
				: units.toStringUnit(value);
	}

	private void compareMass(JPanel grid, Candidate base) {
		double value = launchMass(selected.data);
		double before = base == null || base == selected ? Double.NaN : launchMass(base.data);
		row(grid, "MotorPicker.row.mass", Double.isFinite(value) ? UnitGroup.UNITS_MASS.toStringUnit(value) : "\u2013",
				value - before, UnitGroup.UNITS_MASS);
	}

	private static double launchMass(FlightData data) {
		if (data == null || data.getBranchCount() == 0) {
			return Double.NaN;
		}
		List<Double> mass = data.getBranch(0).get(FlightDataType.TYPE_MASS);
		return mass == null || mass.isEmpty() ? Double.NaN : mass.get(0);
	}

	private static void row(JPanel grid, String key, String value, double delta, UnitGroup units) {
		grid.add(WorkspaceStyle.text(trans.get(key), 12.5f, Keys.INK), "wmin 0");
		grid.add(mono(value, Keys.INK));
		String shownDelta = Double.isFinite(delta) ? (delta >= 0 ? "+" : "\u2212")
				+ units.getDefaultUnit().toString(Math.abs(delta)) : "";
		grid.add(mono(shownDelta, delta >= 0 ? Keys.GOOD : Keys.WARN));
	}

	private JPanel delaySection() {
		JPanel section = section(trans.get("MotorPicker.delay"));
		double optimum = selected.value(Metric.OPTIMUM_DELAY);
		double[] delays = delaysOf(selected.motor);
		if (!Double.isFinite(selectedDelay) && selectedDelay != Motor.PLUGGED_DELAY) {
			selectedDelay = delays.length == 0 ? Motor.PLUGGED_DELAY : nearestDelay(selected.motor,
					Double.isFinite(optimum) ? optimum : currentDelay);
		}
		WorkspaceStyle.Segmented choices = new WorkspaceStyle.Segmented(true);
		for (double d : delays) {
			JToggleButton b = choices.add(UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().toString(d) + " "
					+ UnitGroup.UNITS_SHORT_TIME.getDefaultUnit().getUnit());
			b.setSelected(d == selectedDelay);
			b.addActionListener(e -> {
				selectedDelay = d;
				refreshPreview();
			});
		}
		JToggleButton plugged = choices.add(trans.get("MotorPicker.plugged"));
		plugged.setSelected(selectedDelay == Motor.PLUGGED_DELAY);
		plugged.addActionListener(e -> {
			selectedDelay = Motor.PLUGGED_DELAY;
			refreshPreview();
		});
		section.add(choices, "growx 0");
		if (Double.isFinite(optimum) && Double.isFinite(selectedDelay)) {
			double gap = optimum - selectedDelay;
			String key = Math.abs(gap) < 0.5 ? "MotorPicker.delay.near"
					: gap > 0 ? "MotorPicker.delay.early" : "MotorPicker.delay.late";
			JTextArea text = note(String.format(trans.get(key), UnitGroup.UNITS_SHORT_TIME.toStringUnit(Math.abs(gap)),
					UnitGroup.UNITS_SHORT_TIME.toStringUnit(optimum)));
			text.setForeground(WorkspaceStyle.color(Math.abs(gap) < 2 ? Keys.INK2 : Keys.WARN));
			text.setOpaque(true);
			text.setBackground(WorkspaceStyle.color(Math.abs(gap) < 2 ? Keys.SECTION : Keys.WARN_SOFT));
			text.setBorder(WorkspaceStyle.pad(6, 8, 6, 8));
			text.setFont(WorkspaceStyle.ui(12));
			section.add(text, "wmin 0, gaptop 6");
		}
		return section;
	}

	private void apply(boolean asNew) {
		if (selected == null) {
			return;
		}
		double delay = Double.isFinite(selectedDelay) || selectedDelay == Motor.PLUGGED_DELAY ? selectedDelay
				: nearestDelay(selected.motor, currentDelay);
		MotorPickerPanel.apply(document, id, mount, selected.motor, delay,
				mount.getMotorConfig(id).getNozzleExitDiameter(), asNew);
		close.run();
	}

	private void openFullCatalogue() {
		MotorChooserDialog dialog = new MotorChooserDialog(SwingUtilities.getWindowAncestor(this));
		dialog.setMotorMountAndConfig(id, mount);
		dialog.setVisible(true);
		Motor motor = dialog.getSelectedMotor();
		if (motor != null) {
			MotorPickerPanel.apply(document, id, mount, motor, dialog.getSelectedDelay(),
					mount.getMotorConfig(id).getNozzleExitDiameter(), false);
			close.run();
		}
	}

	/** For tests: the designations shown, in order. */
	List<String> shownDesignations() {
		List<String> names = new ArrayList<>();
		for (Candidate c : shown) {
			names.add(c.motor.getDesignation());
		}
		return names;
	}

	/** For tests: whether every candidate to fly has flown. */
	boolean allFlown() {
		return fitting.stream().noneMatch(c -> c.simulation != null && c.data == null && !c.failed);
	}

	static Map<Character, Integer> classCounts(List<Double> impulses) {
		Map<Character, Integer> counts = new HashMap<>();
		for (double i : impulses) {
			counts.merge(impulseClassOf(i), 1, Integer::sum);
		}
		return counts;
	}

	static Set<Character> neighbours(char own, Set<Character> present) {
		Set<Character> near = new LinkedHashSet<>();
		for (char c : present) {
			if (Math.abs(c - own) <= 1) {
				near.add(c);
			}
		}
		return near;
	}
}
