package info.openrocket.swing.gui.plot.analysis;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.Timer;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.figure3d.RocketFigure3d;
import info.openrocket.swing.gui.figure3d.animation.PlaybackClock;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.util.GUIUtil;
import net.miginfocom.swing.MigLayout;

/**
 * Plays a recorded flight against an isolated copy of its design, in the workspace look: the 3D view with a small
 * readout over it, a dark transport bar under it, and the render style, camera, flight state and range view at the
 * side.
 */
final class FlightPlaybackDialog extends JDialog {
	private static final double[] RATES = { 0.1, 0.25, 1, 4, 20 };
	/** The figures shown as cards with a sparkline of the whole flight */
	private static final List<FlightDataType> CARDS = List.of(FlightDataType.TYPE_ALTITUDE,
			FlightDataType.TYPE_VELOCITY_TOTAL, FlightDataType.TYPE_ACCELERATION_TOTAL, FlightDataType.TYPE_THRUST_FORCE);
	/** The figures listed under the cards */
	private static final List<FlightDataType> STATE = List.of(FlightDataType.TYPE_MACH_NUMBER,
			FlightDataType.TYPE_MASS, FlightDataType.TYPE_AOA, FlightDataType.TYPE_STABILITY,
			FlightDataType.TYPE_ORIENTATION_THETA, FlightDataType.TYPE_ORIENTATION_PHI);

	private final FlightPlaybackScene scene;
	private final RocketFigure3d figure;
	private final PlaybackClock clock;
	private final List<FlightEvent> events;
	private final DoubleConsumer scrubAnalysis;
	private final JButton play = darkButton("");
	private final JButton previous = darkButton("\u25C0 " + label("event"));
	private final JButton next = darkButton(label("event") + " \u25B6");
	private final JButton rewind = darkButton("\u23EE");
	private final JSlider slider = new JSlider(0, 10000, 0);
	private final ButtonGroup rateGroup = new ButtonGroup();
	private final List<JToggleButton> rates = new ArrayList<>();
	private final JCheckBox slowEvents = new JCheckBox(label("SlowEvents"));
	private final Map<FlightPlaybackScene.View, JToggleButton> views = new EnumMap<>(FlightPlaybackScene.View.class);
	private final JLabel timeline = new JLabel();
	private final WorkspaceStyle.Chip phase = WorkspaceStyle.chip("", WorkspaceStyle.Tone.ACCENT);
	private final List<JLabel> stateValues = new ArrayList<>();
	private final List<TelemetryCard> cards = new ArrayList<>();
	private final JLabel roll = stateValue();
	private final JLabel descent = WorkspaceStyle.text("", 11.5f, WorkspaceStyle.Keys.MUTED);
	private final Timer timer;
	private long lastTick;
	private double rate = 1;
	private boolean updating;
	private final FlightRangePanel rangePanel;

	FlightPlaybackDialog(Window owner, FlightRun run, double start, DoubleConsumer scrubAnalysis) {
		super(owner, label("Title") + " / " + run.getName(), ModalityType.MODELESS);
		this.scrubAnalysis = scrubAnalysis;
		var rocket = run.copyRocket();
		var data = run.getData();
		var field = run.isSnapshot() ? List.<RecoveryFieldBoundary.Vertex>of()
				: RecoveryFieldBoundary.forSimulation(run.getSimulation()).vertices();
		var options = run.isSnapshot() ? null : run.getSimulation().getOptions();
		scene = new FlightPlaybackScene(data, rocket.getSelectedConfiguration().getLength(), field,
				options == null ? Double.NaN : options.getLaunchLatitude(),
				options == null ? Double.NaN : options.getLaunchLongitude(), stageTops(rocket));
		var displayDocument = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		figure = new RocketFigure3d(displayDocument, scene);
		figure.setType(RocketFigure3d.TYPE_FINISHED);
		figure.setDrawCarets(false);
		rangePanel = new FlightRangePanel(run, scene);
		double end = 0;
		List<FlightEvent> sorted = new ArrayList<>();
		for (int i = 0; i < data.getBranchCount(); i++) {
			var branch = data.getBranch(i);
			double last = branch.getLast(FlightDataType.TYPE_TIME);
			if (Double.isFinite(last)) end = Math.max(end, last);
			for (FlightEvent event : branch.getEvents()) {
				if (event.getType() != FlightEvent.Type.ALTITUDE && Double.isFinite(event.getTime())) sorted.add(event);
			}
		}
		sorted.sort(Comparator.comparingDouble(FlightEvent::getTime));
		events = List.copyOf(sorted);
		// A moment past the last data, so the canopies can be seen collapsing after landing
		clock = new PlaybackClock(0, end + 2);
		timer = new Timer(40, e -> tick());
		timer.setCoalesce(true);

		JPanel viewport = new JPanel(new BorderLayout());
		viewport.add(figure, BorderLayout.CENTER);
		viewport.add(transport(), BorderLayout.SOUTH);
		figure.setMinimumSize(new Dimension(WorkspaceStyle.px(240), WorkspaceStyle.px(180)));

		JPanel root = new JPanel(new BorderLayout());
		root.add(viewport, BorderLayout.CENTER);
		root.add(side(), BorderLayout.LINE_END);
		setContentPane(root);
		setPreferredSize(new Dimension(WorkspaceStyle.px(1180), WorkspaceStyle.px(720)));
		GUIUtil.setDisposableDialogOptions(this, null);
		setLocationRelativeTo(owner);
		setTime(start, false);
		figure.startRendering();
	}

	/** The panel at the side: render style, camera, flight state and the range view. */
	private JComponent side() {
		JPanel side = new JPanel(new MigLayout("ins 0, gap 0, wrap 1, fillx", "[grow,fill]",
				"[][][][][][][][grow,fill]"));
		side.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		side.setBorder(WorkspaceStyle.lines(0, 1, 0, 0, new Insets(0, 0, 0, 0)));
		int width = WorkspaceStyle.px(280);
		side.setPreferredSize(new Dimension(width, 0));
		side.setMinimumSize(new Dimension(width, 0));

		side.add(WorkspaceStyle.sectionBar(label("Style"), null));
		WorkspaceStyle.Segmented style = new WorkspaceStyle.Segmented(true);
		style.setLayout(new GridLayout(1, 0));
		String[] names = { label("Technical"), label("Shaded"), label("Photo") };
		for (int i = 0; i < names.length; i++) {
			int index = i;
			JToggleButton button = style.add(names[i]);
			// The finished look by default; the force vectors are there in Technical when wanted
			button.setSelected(i == 2);
			button.addActionListener(e -> {
				scene.technical = index == 0;
				figure.setType(switch (index) {
					case 0 -> RocketFigure3d.TYPE_FIGURE;
					case 1 -> RocketFigure3d.TYPE_UNFINISHED;
					default -> RocketFigure3d.TYPE_FINISHED;
				});
				figure.updateFigure();
			});
		}
		side.add(padded(style));

		side.add(WorkspaceStyle.sectionBar(label("Camera"), null));
		JPanel cameras = new JPanel(new GridLayout(0, 3, WorkspaceStyle.px(6), WorkspaceStyle.px(6)));
		cameras.setOpaque(false);
		ButtonGroup group = new ButtonGroup();
		for (FlightPlaybackScene.View view : List.of(FlightPlaybackScene.View.PAD, FlightPlaybackScene.View.CHASE,
				FlightPlaybackScene.View.ONBOARD, FlightPlaybackScene.View.TRACKER, FlightPlaybackScene.View.ORBIT,
				FlightPlaybackScene.View.FREE, FlightPlaybackScene.View.KEYFRAMES)) {
			// Each button is its own one-piece segment, so the grid reads as a set of view switches
			WorkspaceStyle.Segmented one = new WorkspaceStyle.Segmented(false);
			one.setLayout(new GridLayout(1, 1));
			JToggleButton button = one.add(label("view." + view.name()));
			button.setToolTipText(view.toString());
			button.getAccessibleContext().setAccessibleName(view.toString());
			group.add(button);
			button.addActionListener(e -> setView(view));
			views.put(view, button);
			cameras.add(one);
		}
		JButton keyframe = WorkspaceStyle.toolButton(new JButton(label("AddKey")), 11.5f);
		keyframe.addActionListener(e -> addKeyframe(keyframe));
		JPanel cameraBody = padded(cameras);
		cameraBody.add(keyframe, "newline, gaptop " + WorkspaceStyle.px(8) + ", growx");
		side.add(cameraBody);
		views.get(FlightPlaybackScene.View.TRACKER).setSelected(true);

		side.add(WorkspaceStyle.sectionBar(label("State"), phase));
		JPanel state = new JPanel(new MigLayout("ins " + WorkspaceStyle.px(8) + " " + WorkspaceStyle.px(12) + " "
				+ WorkspaceStyle.px(8) + " " + WorkspaceStyle.px(12) + ", gap " + WorkspaceStyle.px(10) + " "
				+ WorkspaceStyle.px(3) + ", wrap 2, fillx", "[][grow,right]"));
		state.setOpaque(false);
		JPanel cardGrid = new JPanel(new GridLayout(0, 2, WorkspaceStyle.px(6), WorkspaceStyle.px(6)));
		cardGrid.setOpaque(false);
		var times = scene.branch().getView(FlightDataType.TYPE_TIME);
		for (FlightDataType type : CARDS) {
			TelemetryCard card = new TelemetryCard(cardName(type), times, scene.branch().getView(type));
			cards.add(card);
			cardGrid.add(card);
		}
		state.add(cardGrid, "span 2, growx, gapbottom " + WorkspaceStyle.px(6));
		for (FlightDataType type : STATE) {
			String name = type.getName();
			if (type == FlightDataType.TYPE_ORIENTATION_THETA) name = label("Pitch");
			if (type == FlightDataType.TYPE_ORIENTATION_PHI) name = label("Heading");
			state.add(WorkspaceStyle.text(name, 12, WorkspaceStyle.Keys.INK2));
			JLabel value = stateValue();
			stateValues.add(value);
			state.add(value);
		}
		state.add(WorkspaceStyle.text(label("Roll"), 12, WorkspaceStyle.Keys.INK2));
		state.add(roll);
		state.add(descent, "span 2");
		side.add(state);

		side.add(WorkspaceStyle.sectionBar(label("Range"), null));
		rangePanel.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
		rangePanel.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.INK2));
		rangePanel.setFont(WorkspaceStyle.mono(11));
		side.add(rangePanel, "hmin " + WorkspaceStyle.px(120));

		JScrollPane scroll = new JScrollPane(side, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
				JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		scroll.getVerticalScrollBar().setUnitIncrement(WorkspaceStyle.px(16));
		return scroll;
	}

	/** The dark bar under the view: rewind, events, play, the time, the timeline and the speed. */
	private JComponent transport() {
		JPanel bar = new JPanel(new MigLayout("ins " + WorkspaceStyle.px(6) + " " + WorkspaceStyle.px(12) + " "
				+ WorkspaceStyle.px(8) + " " + WorkspaceStyle.px(12) + ", gap " + WorkspaceStyle.px(6) + " "
				+ WorkspaceStyle.px(4) + ", aligny center, fillx", "[][][][][]push[][]"));
		bar.setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.HEADER));
		rewind.setToolTipText(label("Start"));
		rewind.getAccessibleContext().setAccessibleName(label("Start"));
		rewind.addActionListener(e -> setTime(0, true));
		previous.setToolTipText(label("Previous"));
		previous.addActionListener(e -> step(false));
		next.setToolTipText(label("Next"));
		next.addActionListener(e -> step(true));
		play.addActionListener(e -> togglePlaying());
		play.putClientProperty(FlatClientProperties.STYLE, "arc: 8; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 0; margin: 4,14,4,14; background: $OR.ws.header.text; foreground: $OR.ws.header;"
				+ " hoverBackground: $OR.ws.header.nav; pressedBackground: $OR.ws.header.dim");
		play.setFont(WorkspaceStyle.ui(12, WorkspaceStyle.Weight.BOLD));
		timeline.setFont(WorkspaceStyle.mono(12.5f, WorkspaceStyle.Weight.BOLD));
		timeline.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.HEADER_TEXT));
		slider.getAccessibleContext().setAccessibleName(label("Time"));
		slider.setOpaque(false);
		slider.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.HEADER_DIM));
		slider.putClientProperty(FlatClientProperties.STYLE, "trackColor: $OR.ws.header.line;"
				+ " trackValueColor: $OR.ws.accent; thumbColor: $OR.ws.header.text; focusWidth: 0");
		slider.addChangeListener(e -> {
			if (!updating) setTime(clock.getEnd() * slider.getValue() / slider.getMaximum(), true);
		});
		JPanel speed = new JPanel(new GridLayout(1, 0));
		speed.setOpaque(false);
		speed.getAccessibleContext().setAccessibleName(label("Rate"));
		for (double r : RATES) {
			JToggleButton button = new JToggleButton(rateText(r));
			button.setFont(WorkspaceStyle.mono(11.5f, WorkspaceStyle.Weight.BOLD));
			button.putClientProperty(FlatClientProperties.STYLE, "arc: 0; focusWidth: 0; innerFocusWidth: 0;"
					+ " borderWidth: 1; margin: 3,8,3,8; background: $OR.ws.header.control;"
					+ " foreground: $OR.ws.header.nav; borderColor: $OR.ws.header.line;"
					+ " selectedBackground: $OR.ws.accent; selectedForeground: #FFFFFF;"
					+ " hoverBackground: $OR.ws.header.line");
			button.setToolTipText(label("Rate"));
			button.setSelected(r == 1);
			rateGroup.add(button);
			rates.add(button);
			speed.add(button);
		}
		slowEvents.setSelected(true);
		slowEvents.setOpaque(false);
		slowEvents.setFont(WorkspaceStyle.ui(12));
		slowEvents.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.HEADER_NAV));
		// The timeline gets the full width; the buttons, time and speed sit on the row under it
		bar.add(slider, "span, growx, wmin " + WorkspaceStyle.px(80) + ", wrap");
		bar.add(rewind);
		bar.add(previous);
		bar.add(play, "wmin " + WorkspaceStyle.px(64));
		bar.add(next);
		bar.add(timeline, "gapleft " + WorkspaceStyle.px(10));
		bar.add(speed);
		bar.add(slowEvents, "gapleft " + WorkspaceStyle.px(10));
		return bar;
	}

	/** Decimal places for each figure, so its width does not change as the value does */
	private static int decimals(FlightDataType type) {
		if (type == FlightDataType.TYPE_MACH_NUMBER) return 3;
		if (type == FlightDataType.TYPE_STABILITY) return 2;
		if (type == FlightDataType.TYPE_ALTITUDE || type == FlightDataType.TYPE_MASS
				|| type == FlightDataType.TYPE_ORIENTATION_PHI) return 0;
		return 1;
	}

	/** The value in the user's unit with a fixed number of decimals, with its unit if asked. */
	private static String fixed(FlightDataType type, double value, boolean withUnit) {
		return fixed(FlightAnalysisChart.units(type).getDefaultUnit(), value, decimals(type), withUnit);
	}

	private static String fixed(info.openrocket.core.unit.Unit unit, double value, int decimals, boolean withUnit) {
		String number = String.format(java.util.Locale.ROOT, "%." + decimals + "f", unit.toUnit(value));
		if (number.matches("-0(\\.0*)?")) number = number.substring(1);
		String symbol = displayable(unit.getUnit());
		if (!withUnit || symbol.isEmpty()) return number;
		return symbol.equals("°") ? number + symbol : number + " " + symbol;
	}

	private static String cardName(FlightDataType type) {
		if (type == FlightDataType.TYPE_ALTITUDE) return label("Altitude");
		if (type == FlightDataType.TYPE_VELOCITY_TOTAL) return label("Speed");
		if (type == FlightDataType.TYPE_ACCELERATION_TOTAL) return label("Accel");
		if (type == FlightDataType.TYPE_THRUST_FORCE) return label("Thrust");
		return type.getName();
	}

	/** Playback time as a mission clock, minutes, seconds and tenths, always the same width. */
	static String clock(double seconds) {
		long tenths = Math.max(0, Math.round(seconds * 10));
		return String.format(java.util.Locale.ROOT, "%02d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10);
	}

	/** The text without the characters the monospaced font cannot draw, such as an empty unit's marker. */
	private static String displayable(String text) {
		java.awt.Font font = WorkspaceStyle.mono(12);
		StringBuilder shown = new StringBuilder();
		text.codePoints().filter(c -> c == ' ' || font.canDisplay(c)).forEach(shown::appendCodePoint);
		return shown.toString().strip();
	}

	private static String rateText(double rate) {
		return (rate == Math.rint(rate) ? String.valueOf((int) rate) : String.valueOf(rate)) + "\u00D7";
	}

	private static JButton darkButton(String text) {
		JButton button = new JButton(text);
		button.setFont(WorkspaceStyle.ui(12, WorkspaceStyle.Weight.MEDIUM));
		button.putClientProperty(FlatClientProperties.STYLE, "arc: 8; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 1; margin: 4,10,4,10; background: $OR.ws.header.control;"
				+ " foreground: $OR.ws.header.nav; borderColor: $OR.ws.header.line;"
				+ " hoverBackground: $OR.ws.header.line; disabledText: $OR.ws.header.dim");
		return button;
	}

	private static JLabel stateValue() {
		JLabel value = WorkspaceStyle.number("", 12, WorkspaceStyle.Keys.INK);
		value.setFont(WorkspaceStyle.mono(12));
		return value;
	}

	private static JPanel padded(JComponent content) {
		JPanel panel = new JPanel(new MigLayout("ins " + WorkspaceStyle.px(10) + " " + WorkspaceStyle.px(12) + ", fillx",
				"[grow,fill]"));
		panel.setOpaque(false);
		panel.add(content);
		return panel;
	}

	/** Switches the camera. */
	void setView(FlightPlaybackScene.View view) {
		JToggleButton button = views.get(view);
		if (button != null && !button.isSelected()) {
			button.setSelected(true);
		}
		scene.view = view;
		figure.updateFigure();
	}

	private void addKeyframe(JButton keyframe) {
		var shot = scene.currentShot();
		if (shot == null) {
			return;
		}
		List<FlightPlaybackScene.CameraShot> frames = new ArrayList<>(scene.keys);
		frames.removeIf(key -> key.time() == shot.time());
		frames.add(shot);
		frames.sort(Comparator.comparingDouble(FlightPlaybackScene.CameraShot::time));
		scene.keys = List.copyOf(frames);
		var marks = new Hashtable<Integer, JLabel>();
		for (var frame : frames) {
			var tick = new JLabel("\u25b2");
			tick.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.ACCENT));
			String time = UnitGroup.UNITS_SHORT_TIME.toStringUnit(frame.time());
			tick.setToolTipText(time);
			tick.getAccessibleContext().setAccessibleName(time);
			marks.put(sliderPosition(frame.time()), tick);
		}
		slider.setLabelTable(marks);
		slider.setPaintLabels(true);
		keyframe.setText(label("AddKey") + " (" + frames.size() + ")");
	}

	private static String label(String name) { return FlightPlaybackScene.label(name); }

	private int sliderPosition(double time) {
		return (int) Math.round(time / Math.max(clock.getEnd(), 1e-9) * slider.getMaximum());
	}

	private void togglePlaying() {
		if (timer.isRunning()) {
			timer.stop();
			scene.hold(clock.getTime());
		} else {
			if (clock.getTime() >= clock.getEnd()) setTime(0, true);
			lastTick = System.nanoTime();
			rate = speed();
			timer.start();
			scene.play(clock.getTime(), lastTick, rate);
		}
		updatePlay();
	}

	/** How far below the nose each stage starts, in metres, by the stage's id. */
	private static java.util.Map<java.util.UUID, Double> stageTops(info.openrocket.core.rocketcomponent.Rocket rocket) {
		java.util.Map<java.util.UUID, Double> tops = new java.util.HashMap<>();
		for (var child : rocket.getChildren()) {
			try {
				tops.put(child.getID(), child.getComponentLocations()[0].getX());
			} catch (RuntimeException e) {
				// Leave it out; the whole stack's length is used
			}
		}
		return tops;
	}

	/** The chosen playback speed, slowed near events when that is on. */
	private double speed() {
		double speed = 1;
		for (int i = 0; i < rates.size(); i++) {
			if (rates.get(i).isSelected()) speed = RATES[i];
		}
		if (slowEvents.isSelected()) {
			speed *= slowMotion(clock.getTime());
		}
		return speed;
	}

	/**
	 * How much to slow down around the moments worth watching: stage separation, a motor lighting in flight and a
	 * recovery device opening. Eases down to a fifth of the speed just before, holds while it happens and eases
	 * back up, so there are no jolts.
	 */
	private double slowMotion(double time) {
		double factor = 1;
		for (FlightEvent event : events) {
			FlightEvent.Type type = event.getType();
			boolean worthWatching = type == FlightEvent.Type.STAGE_SEPARATION
					|| type == FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT
					|| (type == FlightEvent.Type.IGNITION && event.getTime() > 0.5);
			if (!worthWatching) {
				continue;
			}
			double from = event.getTime() - time;
			double share;
			if (from > 0.6 || from < -2.6) {
				share = 0;
			} else if (from > 0.2) {
				share = (0.6 - from) / 0.4;
			} else if (from > -1.6) {
				share = 1;
			} else {
				share = (2.6 + from) / 1.0;
			}
			share = share * share * (3 - 2 * share);
			factor = Math.min(factor, 1 - 0.8 * share);
		}
		return factor;
	}

	private void updatePlay() {
		boolean playing = timer.isRunning();
		play.setText(playing ? "\u275A\u275A" : "\u25B6");
		play.setToolTipText(label(playing ? "Pause" : "Play"));
		play.getAccessibleContext().setAccessibleName(label(playing ? "Pause" : "Play"));
	}

	private void tick() {
		long now = System.nanoTime();
		// The time so far is at the old speed; a new one applies from now on
		clock.setRate(rate);
		clock.update((now - lastTick) * 1e-9);
		lastTick = now;
		rate = speed();
		if (clock.getTime() >= clock.getEnd()) timer.stop();
		setTime(clock.getTime(), true);
	}

	private void step(boolean forward) {
		for (int i = 0; i < events.size(); i++) {
			double at = events.get(forward ? i : events.size() - 1 - i).getTime();
			if (forward ? at > clock.getTime() : at < clock.getTime()) {
				setTime(at, true);
				return;
			}
		}
	}

	void setTime(double seconds, boolean notify) {
		clock.setTime(seconds);
		double t = clock.getTime();
		if (timer.isRunning()) {
			// The 3D view works out each frame's time from this, so it moves smoothly between the timer's ticks
			scene.play(t, lastTick, rate);
		} else {
			scene.hold(t);
		}
		updating = true;
		slider.setValue(sliderPosition(t));
		updating = false;
		updatePlay();
		timeline.setText("T+ " + clock(t) + " / " + clock(clock.getEnd()));
		rewind.setEnabled(t > 0);
		previous.setEnabled(!events.isEmpty() && t > events.get(0).getTime());
		next.setEnabled(!events.isEmpty() && t < events.get(events.size() - 1).getTime());
		String none = Application.getTranslator().get("RocketInfo.apogeeValue");
		// Past the end of the data, after landing, the figures hold their last values
		double at = Math.min(t, scene.branch().getLast(FlightDataType.TYPE_TIME));
		for (int i = 0; i < CARDS.size(); i++) {
			var type = CARDS.get(i);
			double value = FlightAnalysisModel.valueAt(scene.branch(), type, at);
			cards.get(i).show(Double.isFinite(value) ? fixed(type, value, false) : none,
					displayable(FlightAnalysisChart.units(type).getDefaultUnit().getUnit()), at);
		}
		for (int i = 0; i < STATE.size(); i++) {
			var type = STATE.get(i);
			double value = FlightAnalysisModel.valueAt(scene.branch(), type, at);
			stateValues.get(i).setText(Double.isFinite(value) ? fixed(type, value, true) : none);
		}
		double angle = scene.roll();
		roll.setText(Double.isFinite(angle) ? fixed(UnitGroup.UNITS_ANGLE.getDefaultUnit(), angle, 0, true) : none);
		var deployed = scene.branch().getFirstEvent(FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT);
		descent.setText(deployed != null && t >= deployed.getTime() ? label("Descent") : " ");
		String phaseText = phaseAt(at);
		phase.setText(phaseText);
		rangePanel.repaint();
		figure.updateFigure();
		if (notify) scrubAnalysis.accept(t);
	}

	private String phaseAt(double time) {
		if (time > scene.branch().getLast(FlightDataType.TYPE_TIME)) {
			return scene.branch().getName() + " / " + FlightEvent.Type.SIMULATION_END;
		}
		String phase = "Launch";
		for (FlightEvent event : scene.branch().getEvents()) {
			if (event.getTime() > time) continue;
			switch (event.getType()) {
				case IGNITION, LIFTOFF -> phase = "Powered";
				case BURNOUT -> phase = "Coast";
				case APOGEE -> phase = "DescentPhase";
				case RECOVERY_DEVICE_DEPLOYMENT -> phase = "Recovery";
				case GROUND_HIT -> phase = "Landed";
				default -> { }
			}
		}
		return label(phase);
	}

	@Override public void dispose() {
		timer.stop();
		figure.cleanup();
		super.dispose();
	}
}
