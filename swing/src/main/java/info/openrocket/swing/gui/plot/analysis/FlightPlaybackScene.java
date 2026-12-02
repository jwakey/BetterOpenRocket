package info.openrocket.swing.gui.plot.analysis;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.figure3d.RocketFigure3d;
import info.openrocket.swing.gui.figure3d.animation.FlightPoseProvider;
import info.openrocket.swing.gui.figure3d.animation.PoseProvider;
import info.openrocket.swing.gui.figure3d.constants.RenderingConstants;
import info.openrocket.swing.gui.figure3d.particles.flame.FlameEmitter;
import info.openrocket.swing.gui.figure3d.particles.flame.FlameSettings;
import info.openrocket.swing.gui.figure3d.scene.graph.Camera;
import info.openrocket.swing.gui.figure3d.scene.orchestration.Scene3DOrchestrator;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Camera and HUD for recorded telemetry. Model coordinates point aft along X; the pose provider points up along Y. */
final class FlightPlaybackScene implements RocketFigure3d.FlightView {
	enum View {
		PAD, CHASE, ONBOARD, TRACKER, ORBIT, FREE, KEYFRAMES;
		@Override public String toString() { return label(name()); }
	}
	record CameraShot(double time, Vector3f eye, Vector3f target) {}
	private record Frame(double time, Matrix4f projection, CameraShot shot) {}
	record ModelPose(FlightPoseProvider flight) implements PoseProvider {
		@Override public double getStartTime() { return flight.getStartTime(); }
		@Override public double getEndTime() { return flight.getEndTime(); }
		@Override public Vector3f getPosition(double t) { return flight.getPosition(t); }
		@Override public Quaternionf getOrientation(double t) {
			return flight.getOrientation(t).rotateZ((float) (-Math.PI / 2));
		}
	}

	private final FlightDataBranch branch;
	private final Map<UUID, ModelPose> stages = new HashMap<>();
	private final ModelPose main;
	private final List<Vector3f> trajectory = new ArrayList<>();
	private final List<Double> mach = new ArrayList<>();
	private final float length;
	private final float range;
	private final List<RecoveryFieldBoundary.Vertex> field;
	private View previousView;
	private FlameEmitter plume;
	private double plumeTime = Double.NaN;
	private volatile Frame frame;
	volatile double time;
	volatile View view = View.ORBIT;
	volatile boolean technical = true;
	volatile List<CameraShot> keys = List.of();

	FlightPlaybackScene(FlightData data, double lengthMeters, List<RecoveryFieldBoundary.Vertex> field) {
		this.field = List.copyOf(field);
		branch = data.getBranch(0);
		main = new ModelPose(FlightPoseProvider.fromFlightDataBranch(branch));
		length = (float) (lengthMeters * RenderingConstants.WORLD_SCALE);
		for (int i = 1; i < data.getBranchCount(); i++) {
			FlightDataBranch other = data.getBranch(i);
			if (other.getSourceComponentId() != null && other.getLength() > 0) {
				stages.put(other.getSourceComponentId(), new ModelPose(FlightPoseProvider.fromFlightDataBranch(other)));
			}
		}
		List<Double> times = branch.getView(FlightDataType.TYPE_TIME);
		int stride = Math.max(1, (times.size() + 599) / 600);
		float extent = length;
		for (int i = 0; i < times.size(); i = Math.min(times.size() - 1, i + stride)) {
			double t = times.get(i);
			Vector3f p = main.getPosition(t);
			trajectory.add(p);
			mach.add(value(FlightDataType.TYPE_MACH_NUMBER, t));
			extent = Math.max(extent, p.length());
			if (i == times.size() - 1) break;
		}
		range = extent;
	}

	static String label(String key) {
		return Application.getTranslator().get("Playback." + key);
	}

	private double value(FlightDataType type, double t) {
		return FlightAnalysisModel.valueAt(branch, type, t);
	}

	FlightDataBranch branch() { return branch; }
	List<Vector3f> trajectory() { return List.copyOf(trajectory); }
	Vector3f position() { return main.getPosition(time); }
	double roll() { return main.flight().getRoll(time); }
	CameraShot currentShot() { return frame == null ? null : frame.shot(); }

	@Override
	public void prepareFrame(Scene3DOrchestrator scene) {
		double t = time;
		var effects = scene.getRenderingConfiguration().getVisualEffects();
		effects.setRotateRocketOnDrag(false);
		effects.setOriginAxesVisible(false);
		for (var object : scene.getScene().getObjects()) {
			var component = object.getRocketComponent();
			if (component != null) {
				ModelPose pose = stages.getOrDefault(component.getStage().getID(), main);
				object.setPoseProvider(pose);
				object.applyPoseAtTime(t);
			}
		}
		// Playback cameras frame the moving rocket; the design window frames a stationary side view.
		scene.getCameraController().setZoomFitting(false);
		Camera camera = scene.getCameraController().getCamera();
		Vector3f p = main.getPosition(t);
		Vector3f direction = axis(t);
		updateVisualPlume(scene, t, p, direction);
		Vector3f center = new Vector3f(p).fma(-length / 2, direction);
		camera.setZoomLimits(Math.min(0.01f, length / 50), Math.max(100, 8 * range));
		switch (view) {
			case PAD -> look(camera, new Vector3f(2 * length, length, 5 * length), new Vector3f(0, length, 0));
			case TRACKER -> look(camera, new Vector3f(range / 3, length, range / 3), center);
			case CHASE -> look(camera, new Vector3f(center).fma(-3 * length, direction)
					.add(length, length / 2, 2 * length), center);
			case ONBOARD -> {
				Vector3f eye = new Vector3f(p).fma(0.05f * length, direction);
				look(camera, eye, new Vector3f(eye).fma(5 * length, direction));
			}
			case ORBIT -> {
				if (previousView != View.ORBIT) {
					camera.setDistance((float) (length * 0.85 / Math.tan(camera.getFieldOfView() / 2)));
				}
				camera.setCenterOfInterest(center);
			}
			case KEYFRAMES -> applyKeys(camera, t);
			case FREE -> { /* Camera input controls its own target. */ }
		}
		previousView = view;
		camera.update();
		frame = new Frame(t, new Matrix4f(camera.getProjectionMatrix()).mul(camera.getViewMatrix()),
				new CameraShot(t, new Vector3f(camera.getPosition()), new Vector3f(camera.getEffectiveLookAt())));
	}

	private void updateVisualPlume(Scene3DOrchestrator orchestrator, double t, Vector3f nose, Vector3f axis) {
		var scene = orchestrator.getScene();
		double thrust = value(FlightDataType.TYPE_THRUST_FORCE, t);
		if (technical || !(thrust > 0)) {
			scene.clearParticleEmitters();
			plumeTime = Double.NaN;
			return;
		}
		Vector3f tail = new Vector3f(nose).fma(-length, axis);
		Vector3f direction = new Vector3f(axis).negate();
		if (plume == null) {
			var settings = FlameSettings.normal(orchestrator.getRenderingConfiguration(), null, length / 8, 1);
			plume = new FlameEmitter(tail, direction, settings);
		}
		if (!scene.getParticleEmitters().contains(plume)) scene.addParticleEmitter(plume);
		if (t != plumeTime) {
			plume.setEmitterPosition(tail);
			plume.setDirection(direction);
			// Bound the static sample so scrubbing a long flight costs the same as its first frame.
			plume.captureStaticParticles((float) (0.08 + 0.14 * thrust / (thrust + 1)));
			plumeTime = t;
		}
	}

	private void applyKeys(Camera camera, double t) {
		List<CameraShot> shots = keys;
		if (shots.isEmpty()) return;
		CameraShot before = shots.get(0);
		for (CameraShot after : shots) {
			if (after.time() >= t) {
				float f = after.time() == before.time() ? 0 : (float) ((t - before.time()) / (after.time() - before.time()));
				look(camera, new Vector3f(before.eye()).lerp(after.eye(), f), new Vector3f(before.target()).lerp(after.target(), f));
				return;
			}
			before = after;
		}
		look(camera, before.eye(), before.target());
	}

	private static void look(Camera camera, Vector3f eye, Vector3f target) {
		Vector3f offset = new Vector3f(eye).sub(target);
		float distance = Math.max(0.001f, offset.length());
		camera.resetViewOffset();
		camera.setAngleX((float) Math.atan2(offset.x, offset.z));
		camera.setAngleY((float) Math.asin(Math.max(-1, Math.min(1, offset.y / distance))));
		camera.setCenterOfInterest(target);
		camera.setDistance(distance);
	}

	private Vector3f axis(double t) {
		return main.flight().getOrientation(t).transform(new Vector3f(0, 1, 0));
	}

	private static Point project(Vector3f p, Frame frame, int w, int h) {
		Vector4f clip = frame.projection().transform(new Vector4f(p, 1));
		if (!clip.isFinite() || clip.w < 0.001 || clip.z < -clip.w || clip.z > clip.w) return null;
		return new Point(Math.round((clip.x / clip.w + 1) * w / 2), Math.round((1 - clip.y / clip.w) * h / 2));
	}

	private static void line(Graphics2D g, Point a, Point b) {
		if (a != null && b != null) g.drawLine(a.x, a.y, b.x, b.y);
	}

	@Override
	public void paintOverlay(Graphics2D graphics, int w, int h) {
		Frame shown = frame;
		if (shown == null) return;
		if (!technical) {
			if (value(FlightDataType.TYPE_THRUST_FORCE, shown.time()) > 0) {
				graphics.setColor(UITheme.getColor(UITheme.Keys.TEXT));
				graphics.drawString(label("Plume"), 8, h - 10);
			}
			return;
		}
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Color ink = UITheme.getColor(UITheme.Keys.TEXT);
			g.setStroke(new BasicStroke(1));
			g.setColor(new Color(120, 125, 130, 90));
			float grid = (float) Math.pow(10, Math.floor(Math.log10(Math.max(range, length)))) / 4;
			for (int i = -5; i <= 5; i++) {
				line(g, project(new Vector3f(i * grid, 0, -5 * grid), shown, w, h),
						project(new Vector3f(i * grid, 0, 5 * grid), shown, w, h));
				line(g, project(new Vector3f(-5 * grid, 0, i * grid), shown, w, h),
						project(new Vector3f(5 * grid, 0, i * grid), shown, w, h));
			}
			g.setColor(ink);
			g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[] {4,3}, 0));
			for (int i = 0; i < field.size(); i++) {
				var a = field.get(i);
				var b = field.get((i + 1) % field.size());
				float scale = RenderingConstants.WORLD_SCALE;
				line(g, project(new Vector3f((float) a.east()*scale, 0, (float) -a.north()*scale), shown, w, h),
						project(new Vector3f((float) b.east()*scale, 0, (float) -b.north()*scale), shown, w, h));
			}
			g.setStroke(new BasicStroke(1));
			Point last = null;
			for (int i = 0; i < trajectory.size(); i++) {
				double m = mach.get(i);
				g.setColor(m >= 1 ? new Color(213, 94, 0) : new Color(0, 114, 178));
				Point point = project(trajectory.get(i), shown, w, h);
				line(g, last, point);
				last = point;
			}
			double t = shown.time();
			Vector3f nose = main.getPosition(t);
			Vector3f axis = axis(t);
			Vector3f body = new Vector3f(nose).fma(-length / 2, axis);
			Point center = project(body, shown, w, h);
			if (center != null) paintVectors(g, shown, w, h, t, nose, body, axis, center, ink);
			g.setColor(ink);
			double aoa = value(FlightDataType.TYPE_AOA, t);
			if (Double.isFinite(aoa)) {
				int x = 52, y = h - 38;
				g.drawLine(x, y, x + 35, y);
				g.drawLine(x, y, x + (int) (35 * Math.cos(aoa * 3)), y - (int) (35 * Math.sin(aoa * 3)));
				g.drawString(label("AOA") + " " + UnitGroup.UNITS_ANGLE.toStringUnit(aoa), 8, h - 10);
			}
		} finally { g.dispose(); }
	}

	private void paintVectors(Graphics2D g, Frame shown, int w, int h, double t, Vector3f nose, Vector3f body,
			Vector3f axis, Point center, Color ink) {
		final float scale = RenderingConstants.WORLD_SCALE;
		for (FlightDataType type : List.of(FlightDataType.TYPE_CG_LOCATION, FlightDataType.TYPE_CP_LOCATION)) {
			double x = value(type, t);
			if (!Double.isFinite(x)) continue;
			Point mark = project(new Vector3f(nose).fma((float) -x * scale, axis), shown, w, h);
			if (mark == null) continue;
			g.setColor(ink);
			if (type == FlightDataType.TYPE_CG_LOCATION) g.fillOval(mark.x - 3, mark.y - 3, 6, 6);
			else g.drawRect(mark.x - 3, mark.y - 3, 6, 6);
			g.drawString(type.getSymbol(), mark.x + 6, mark.y);
		}
		double epsilon = 0.025;
		double from = Math.max(main.flight().getStartTime(), t - epsilon);
		double to = Math.min(main.flight().getEndTime(), t + epsilon);
		Vector3f velocity = main.getPosition(to).sub(main.getPosition(from)).div((float) (Math.max(1e-9, to - from) * scale));
		double windSpeed = value(FlightDataType.TYPE_WIND_VELOCITY, t);
		double windDir = value(FlightDataType.TYPE_WIND_DIRECTION, t);
		Vector3f wind = new Vector3f((float) Math.sin(windDir), 0, (float) -Math.cos(windDir)).mul((float) windSpeed);
		Vector3f air = new Vector3f(velocity).sub(wind);
		double thrust = value(FlightDataType.TYPE_THRUST_FORCE, t);
		double drag = value(FlightDataType.TYPE_DRAG_FORCE, t);
		double weight = value(FlightDataType.TYPE_MASS, t) * value(FlightDataType.TYPE_GRAVITY, t);
		double normal = 0.5 * value(FlightDataType.TYPE_AIR_DENSITY, t) * air.lengthSquared()
				* value(FlightDataType.TYPE_REFERENCE_AREA, t) * value(FlightDataType.TYPE_NORMAL_FORCE_COEFF, t);
		double largestForce = 0.001;
		for (double force : new double[] { thrust, drag, normal, weight }) {
			if (Double.isFinite(force)) largestForce = Math.max(largestForce, Math.abs(force));
		}
		float forceScale = (float) (0.65 * length / Math.sqrt(largestForce));
		Vector3f lateral = new Vector3f(axis).mul(axis.dot(air)).sub(air);
		vector(g, shown, w, h, body, axis, thrust, forceScale, 0, label("Thrust"), UnitGroup.UNITS_FORCE, new Color(0, 120, 75));
		vector(g, shown, w, h, body, new Vector3f(air).negate(), drag, forceScale, 1, label("Drag"), UnitGroup.UNITS_FORCE, new Color(200, 90, 0));
		vector(g, shown, w, h, body, lateral, normal, forceScale, 2, label("Normal"), UnitGroup.UNITS_FORCE, new Color(145, 76, 120));
		vector(g, shown, w, h, body, new Vector3f(0,-1,0), weight, forceScale, 3, label("Weight"), UnitGroup.UNITS_FORCE, ink);
		vector(g, shown, w, h, body, velocity, velocity.length(), length / 20, 4, label("Velocity"), UnitGroup.UNITS_VELOCITY, new Color(0, 106, 180));
		vector(g, shown, w, h, body, wind, windSpeed, length / 4, 5, label("Wind"), UnitGroup.UNITS_VELOCITY, new Color(0, 130, 150));
		Quaternionf orientation = main.flight().getOrientation(t);
		Vector3f[] axes = { new Vector3f(0,1,0), new Vector3f(1,0,0), new Vector3f(0,0,-1) };
		String[] names = {"Z", "X", "Y"};
		g.setColor(ink);
		for (int i=0; i<axes.length; i++) {
			Point end = project(new Vector3f(body).fma(length / 3, orientation.transform(axes[i])), shown, w,h);
			line(g, center, end);
			if (end != null) g.drawString(names[i], end.x, end.y);
		}
		if (thrust > 0) {
			Vector3f tail = new Vector3f(nose).fma(-length, axis);
			Point tip = project(new Vector3f(tail).fma(-forceScale * (float) Math.sqrt(thrust) * 0.3f, axis), shown,w,h);
			Point root = project(tail, shown,w,h);
			if (tip != null && root != null) {
				g.setColor(new Color(220, 110, 0, 170));
				g.setStroke(new BasicStroke(4));
				line(g, root, tip);
				g.drawString(label("Plume"), tip.x + 4, tip.y);
			}
		}
	}

	private static void vector(Graphics2D g, Frame shown, int w, int h, Vector3f body, Vector3f direction,
			double magnitude, float scale, int row, String name, UnitGroup unit, Color color) {
		if (!Double.isFinite(magnitude) || magnitude == 0 || !(direction.lengthSquared() > 1e-8) || !Float.isFinite(scale)) return;
		Vector3f tip = new Vector3f(body).fma((float) Math.copySign(Math.sqrt(Math.abs(magnitude)) * scale, magnitude),
				new Vector3f(direction).normalize());
		Point a = project(body, shown,w,h), b = project(tip,shown,w,h);
		if (a == null || b == null) return;
		g.setColor(color);
		line(g, a, b);
		double angle = Math.atan2(b.y - a.y, b.x - a.x);
		for (double s : new double[] { -0.5, 0.5 }) {
			g.drawLine(b.x, b.y, b.x - (int) (7 * Math.cos(angle + s)), b.y - (int) (7 * Math.sin(angle + s)));
		}
		int baseline = (row + 1) * g.getFontMetrics().getHeight() + 4;
		g.drawLine(8, baseline - 4, 24, baseline - 4);
		g.drawString(name + " " + unit.toStringUnit(magnitude), 29, baseline);
	}
}
