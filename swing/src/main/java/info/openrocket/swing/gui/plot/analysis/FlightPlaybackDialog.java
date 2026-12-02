package info.openrocket.swing.gui.plot.analysis;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.List;
import java.util.function.DoubleConsumer;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.Timer;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.StringUtils;
import info.openrocket.swing.gui.figure3d.RocketFigure3d;
import info.openrocket.swing.gui.figure3d.animation.PlaybackClock;
import info.openrocket.swing.gui.util.GUIUtil;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import net.miginfocom.swing.MigLayout;

/** Plays a recorded flight against an isolated copy of its design. */
final class FlightPlaybackDialog extends JDialog {
	private final FlightPlaybackScene scene;
	private final RocketFigure3d figure;
	private final PlaybackClock clock;
	private final List<FlightEvent> events;
	private final DoubleConsumer scrubAnalysis;
	private final JButton play = new JButton();
	private final JButton previous = new JButton(label("Previous"));
	private final JButton next = new JButton(label("Next"));
	private final JSlider slider = new JSlider(0, 10000, 0);
	private final JComboBox<Double> rate = new JComboBox<>(new Double[] {0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, 20.0});
	private final JCheckBox slowEvents = new JCheckBox(label("SlowEvents"));
	private final JComboBox<FlightPlaybackScene.View> camera = new JComboBox<>(FlightPlaybackScene.View.values());
	private final JComboBox<String> style = new JComboBox<>(new String[] {label("Technical"), label("Shaded"), label("Photo")});
	private final JLabel readout = new JLabel();
	private final JLabel timeline = new JLabel();
	private final Timer timer;
	private long lastTick;
	private boolean updating;
	private final FlightRangePanel rangePanel;

	FlightPlaybackDialog(Window owner, FlightRun run, double start, DoubleConsumer scrubAnalysis) {
		super(owner, label("Title") + " / " + run.getName(), ModalityType.MODELESS);
		this.scrubAnalysis = scrubAnalysis;
		var rocket = run.copyRocket();
		var data = run.getData();
		var field = run.isSnapshot() ? List.<RecoveryFieldBoundary.Vertex>of()
				: RecoveryFieldBoundary.forSimulation(run.getSimulation()).vertices();
		scene = new FlightPlaybackScene(data, rocket.getSelectedConfiguration().getLength(), field);
		var displayDocument = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		figure = new RocketFigure3d(displayDocument, scene);
		figure.setType(RocketFigure3d.TYPE_FIGURE);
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
		clock = new PlaybackClock(0, end);
		timer = new Timer(40, e -> tick());
		timer.setCoalesce(true);

		JPanel root = new JPanel(new MigLayout("fill, insets dialog", "[grow,fill][205:240:280,fill]", "[][grow,fill][]"));
		JPanel toolbar = new JPanel(new MigLayout("insets 0, fillx"));
		toolbar.add(new JLabel(label("Camera")));
		camera.setSelectedItem(FlightPlaybackScene.View.ORBIT);
		camera.addActionListener(e -> {
			scene.view = (FlightPlaybackScene.View) camera.getSelectedItem();
			figure.updateFigure();
		});
		toolbar.add(camera);
		JButton keyframe = new JButton(label("AddKey"));
		keyframe.addActionListener(e -> {
			var shot = scene.currentShot();
			if (shot != null) {
				List<FlightPlaybackScene.CameraShot> frames = new ArrayList<>(scene.keys);
				frames.removeIf(key -> key.time() == shot.time());
				frames.add(shot);
				frames.sort(Comparator.comparingDouble(FlightPlaybackScene.CameraShot::time));
				scene.keys = List.copyOf(frames);
				var marks = new Hashtable<Integer, JLabel>();
				for (var frame : frames) {
					var tick = new JLabel("\u25b2");
					String time = UnitGroup.UNITS_SHORT_TIME.toStringUnit(frame.time());
					tick.setToolTipText(time);
					tick.getAccessibleContext().setAccessibleName(time);
					marks.put(sliderPosition(frame.time()), tick);
				}
				slider.setLabelTable(marks);
				slider.setPaintLabels(true);
				keyframe.setText(label("AddKey") + " (" + frames.size() + ")");
			}
		});
		toolbar.add(keyframe);
		toolbar.add(style);
		style.addActionListener(e -> {
			scene.technical = style.getSelectedIndex() == 0;
			figure.setType(switch(style.getSelectedIndex()) {
				case 0 -> RocketFigure3d.TYPE_FIGURE;
				case 1 -> RocketFigure3d.TYPE_UNFINISHED;
				default -> RocketFigure3d.TYPE_FINISHED;
			});
			figure.updateFigure();
		});
		root.add(toolbar, "span, wrap");
		root.add(figure, "grow, wmin 240, hmin 180");
		JPanel side = new JPanel(new BorderLayout(0, 8));
		side.add(readout, BorderLayout.NORTH);
		side.add(rangePanel, BorderLayout.CENTER);
		root.add(side, "grow, wrap");
		JPanel transport = new JPanel(new MigLayout("insets 0, fillx", "[][][][grow,fill][][][]"));
		play.addActionListener(e -> togglePlaying());
		previous.addActionListener(e -> step(false));
		next.addActionListener(e -> step(true));
		rate.setSelectedItem(1.0);
		rate.getAccessibleContext().setAccessibleName(label("Rate"));
		slider.getAccessibleContext().setAccessibleName(label("Time"));
		slider.addChangeListener(e -> {
			if (!updating) setTime(clock.getEnd() * slider.getValue() / slider.getMaximum(), true);
		});
		transport.add(play);
		transport.add(previous);
		transport.add(next);
		transport.add(slider);
		transport.add(timeline);
		transport.add(rate);
		transport.add(slowEvents);
		root.add(transport, "span, growx");
		setContentPane(root);
		setPreferredSize(new Dimension(1040, 635));
		GUIUtil.setDisposableDialogOptions(this, null);
		setLocationRelativeTo(owner);
		setTime(start, false);
		figure.startRendering();
	}

	private static String label(String name) { return FlightPlaybackScene.label(name); }

	private int sliderPosition(double time) {
		return (int) Math.round(time / Math.max(clock.getEnd(), 1e-9) * slider.getMaximum());
	}

	private void togglePlaying() {
		if (timer.isRunning()) timer.stop();
		else {
			if (clock.getTime() >= clock.getEnd()) setTime(0, true);
			lastTick = System.nanoTime();
			timer.start();
		}
		play.setText(label(timer.isRunning() ? "Pause" : "Play"));
	}

	private void tick() {
		long now = System.nanoTime();
		double speed = (Double) rate.getSelectedItem();
		if (slowEvents.isSelected() && events.stream().anyMatch(e -> Math.abs(e.getTime() - clock.getTime()) < .5)) {
			speed = Math.min(speed, .25);
		}
		clock.setRate(speed);
		clock.update((now - lastTick) * 1e-9);
		lastTick = now;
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
		scene.time = t;
		updating = true;
		slider.setValue(sliderPosition(t));
		updating = false;
		play.setText(label(timer.isRunning() ? "Pause" : "Play"));
		timeline.setText(UnitGroup.UNITS_SHORT_TIME.toStringUnit(t));
		previous.setEnabled(!events.isEmpty() && t > events.get(0).getTime());
		next.setEnabled(!events.isEmpty() && t < events.get(events.size() - 1).getTime());
		StringBuilder values = new StringBuilder("<html>");
		values.append(phaseAt(t)).append("<br>");
		for (var type : List.of(FlightDataType.TYPE_ALTITUDE, FlightDataType.TYPE_VELOCITY_TOTAL, FlightDataType.TYPE_MACH_NUMBER,
				FlightDataType.TYPE_ACCELERATION_TOTAL, FlightDataType.TYPE_THRUST_FORCE, FlightDataType.TYPE_MASS,
				FlightDataType.TYPE_AOA, FlightDataType.TYPE_STABILITY, FlightDataType.TYPE_ORIENTATION_THETA, FlightDataType.TYPE_ORIENTATION_PHI)) {
			double value = FlightAnalysisModel.valueAt(scene.branch(), type, t);
			String name = type.getName();
			if (type == FlightDataType.TYPE_ORIENTATION_THETA) name = label("Pitch");
			if (type == FlightDataType.TYPE_ORIENTATION_PHI) name = label("Heading");
			values.append(name).append(" ").append(Double.isFinite(value)
					? FlightAnalysisChart.units(type).toStringUnit(value) : Application.getTranslator().get("RocketInfo.apogeeValue")).append("<br>");
		}
		double angle = scene.roll();
		values.append(label("Roll")).append(" ").append(Double.isFinite(angle) ? UnitGroup.UNITS_ANGLE.toStringUnit(angle)
				: Application.getTranslator().get("RocketInfo.apogeeValue"));
		var deployed = scene.branch().getFirstEvent(FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT);
		if (deployed != null && t >= deployed.getTime()) values.append("<br>").append(label("Descent"));
		readout.setText(values.append("</html>").toString());
		rangePanel.repaint();
		figure.updateFigure();
		if (notify) scrubAnalysis.accept(t);
	}

	private String phaseAt(double time) {
		if (time > scene.branch().getLast(FlightDataType.TYPE_TIME)) {
			return StringUtils.escapeHtml(scene.branch().getName()) + " / " + FlightEvent.Type.SIMULATION_END;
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
