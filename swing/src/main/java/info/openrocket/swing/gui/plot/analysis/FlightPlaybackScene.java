package info.openrocket.swing.gui.plot.analysis;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.figure3d.rendering.backgrounds.GradientBackground;
import info.openrocket.swing.gui.figure3d.utils.ColorUtils;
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
	/**
	 * A recorded flight placed in the scene. The recorded position is the nose, at zero altitude on the pad, so
	 * the model is raised by its length at launch to stand on the ground; the lift eases out by apogee, where a
	 * metre or two cannot be seen.
	 */
	record ModelPose(FlightPoseProvider flight, Lift lift, double hang, Vector3f level) implements PoseProvider {
		/** Seconds the airframe takes to swing level once its recovery device opens */
		private static final double SWING = 1.4;

		/**
		 * @param flight the recorded flight
		 * @param lift   how far the model is raised
		 * @param hang   when the first recovery device opens, in seconds, or NaN if none does
		 */
		static ModelPose of(FlightPoseProvider flight, Lift lift, double hang) {
			Vector3f level = new Vector3f(1, 0, 0);
			if (Double.isFinite(hang)) {
				// The airframe hangs level under its recovery device, lying the way it was heading when it opened
				Vector3f axis = flight.getOrientation(hang).transform(new Vector3f(0, 1, 0));
				if (axis.x * axis.x + axis.z * axis.z > 1e-6f) {
					level.set(axis.x, 0, axis.z).normalize();
				}
			}
			return new ModelPose(flight, lift, hang, level);
		}

		@Override public double getStartTime() { return flight.getStartTime(); }
		@Override public double getEndTime() { return flight.getEndTime(); }
		@Override public Vector3f getPosition(double t) { return flight.getPosition(t).add(0, lift.at(t), 0); }
		@Override public Quaternionf getOrientation(double t) {
			return attitude(t).rotateZ((float) (-Math.PI / 2));
		}

		/** The recorded attitude, swung level under a recovery device once one opens: the nose along local Y. */
		Quaternionf attitude(double t) {
			Quaternionf recorded = flight.getOrientation(t);
			if (!(t > hang)) {
				return recorded;
			}
			double share = Math.min(1, (t - hang) / SWING);
			share = share * share * (3 - 2 * share);
			Quaternionf hanging = new Quaternionf().rotateTo(new Vector3f(0, 1, 0), level);
			return recorded.slerp(hanging, (float) share);
		}

		/** The direction from the tail to the nose. */
		Vector3f axis(double t) {
			return attitude(t).transform(new Vector3f(0, 1, 0));
		}
	}

	/** How far the model is raised over time, in world units: all of it at the start, none from the end time on */
	record Lift(float height, double start, double end) {
		float at(double t) {
			if (!(end > start)) return t <= start ? height : 0;
			double share = (t - start) / (end - start);
			share = Math.max(0, Math.min(1, share));
			// Smooth at both ends, so the climb does not visibly speed up or slow down
			return (float) (height * (1 - share * share * (3 - 2 * share)));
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
	/**
	 * While playing, the playback time at a moment of the system clock and the playback rate, so each frame works
	 * out its own time and the motion is smooth whatever the dialog's timer does
	 */
	private record Anchor(double time, long nanos, double rate) {
	}
	private volatile Anchor playing;
	volatile View view = View.TRACKER;
	volatile boolean technical = false;
	private final PlaybackGround ground;
	private final PlaybackRecovery recovery;
	/** Each lower stage that drops off, with when it does, so the cameras can watch it fall away */
	private record Separation(ModelPose pose, double time, UUID stage) {
	}
	/** How far below the nose each stage starts, in world units, so the flame sits at the tail still attached */
	private final Map<UUID, Float> stageTops = new HashMap<>();
	private final List<Separation> separations = new ArrayList<>();
	/** Where a spectator stands to watch, in world units: off to the side of the flight */
	private final Vector3f spectator;
	/** The haze at the horizon and the clear sky overhead, in linear colour */
	private static final Vector3f HAZE = ColorUtils.srgbToLinear(new Vector3f(0.80f, 0.85f, 0.91f));
	private static final Vector3f ZENITH = ColorUtils.srgbToLinear(new Vector3f(0.24f, 0.45f, 0.76f));
	/** The elevation at which the sky is fully blue */
	private static final double CLEAR_ELEVATION = Math.toRadians(50);
	/** The sky, its colours set every frame from where the camera looks */
	private final GradientBackground sky = new GradientBackground(new Vector3f(0.24f, 0.45f, 0.76f),
			new Vector3f(0.80f, 0.85f, 0.91f));
	private float defaultFov = Float.NaN;
	/** The chase camera's eased direction of travel, and the playback time it was last set at */
	private Vector3f chaseAhead;
	private double chaseTime;
	volatile List<CameraShot> keys = List.of();

	FlightPlaybackScene(FlightData data, double lengthMeters, List<RecoveryFieldBoundary.Vertex> field) {
		this(data, lengthMeters, field, Double.NaN, Double.NaN, Map.of());
	}

	/** With the pad's latitude and longitude in degrees, to show the launch site's aerial imagery as the ground. */
	FlightPlaybackScene(FlightData data, double lengthMeters, List<RecoveryFieldBoundary.Vertex> field,
			double latitude, double longitude, Map<UUID, Double> stageTopsMetres) {
		stageTopsMetres.forEach((id, top) -> stageTops.put(id, (float) (top * RenderingConstants.WORLD_SCALE)));
		this.field = List.copyOf(field);
		branch = data.getBranch(0);
		length = (float) (lengthMeters * RenderingConstants.WORLD_SCALE);
		FlightPoseProvider flown = FlightPoseProvider.fromFlightDataBranch(branch);
		double start = flown.getStartTime();
		Vector3f upright = flown.getOrientation(start).transform(new Vector3f(0, 1, 0));
		float stand = Math.max(0, length * upright.y - flown.getPosition(start).y);
		var apogee = branch.getFirstEvent(info.openrocket.core.simulation.FlightEvent.Type.APOGEE);
		double apogeeTime = apogee != null ? apogee.getTime() : flown.getEndTime();
		Lift lift = new Lift(stand, start, Math.max(start + 1, apogeeTime));
		main = ModelPose.of(flown, lift, firstDeployment(branch));
		for (int i = 1; i < data.getBranchCount(); i++) {
			FlightDataBranch other = data.getBranch(i);
			if (other.getSourceComponentId() != null && other.getLength() > 0) {
				stages.put(other.getSourceComponentId(), ModelPose.of(FlightPoseProvider.fromFlightDataBranch(other), lift,
						firstDeployment(other)));
			}
		}
		List<FlightDataBranch> branches = new ArrayList<>();
		List<ModelPose> poses = new ArrayList<>();
		for (int i = 0; i < data.getBranchCount(); i++) {
			FlightDataBranch each = data.getBranch(i);
			ModelPose pose = i == 0 ? main : stages.get(each.getSourceComponentId());
			if (pose != null) {
				branches.add(each);
				poses.add(pose);
			}
		}
		recovery = new PlaybackRecovery(branches, poses, this::wind);
		for (int i = 1; i < branches.size(); i++) {
			var event = branches.get(i).getFirstEvent(info.openrocket.core.simulation.FlightEvent.Type.STAGE_SEPARATION);
			if (event != null) {
				separations.add(new Separation(poses.get(i), event.getTime(), branches.get(i).getSourceComponentId()));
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
		ground = new PlaybackGround(latitude, longitude, range / RenderingConstants.WORLD_SCALE);
		// Stand to one side of where the flight drifts, far enough back to watch the whole climb
		Vector3f end = trajectory.isEmpty() ? new Vector3f() : new Vector3f(trajectory.get(trajectory.size() - 1));
		end.y = 0;
		Vector3f side = end.lengthSquared() > 1 ? new Vector3f(-end.z, 0, end.x).normalize() : new Vector3f(1, 0, 0);
		float back = Math.max(60, Math.min(250, range / RenderingConstants.WORLD_SCALE / 5))
				* RenderingConstants.WORLD_SCALE;
		spectator = side.mul(back).add(0, 1.7f * RenderingConstants.WORLD_SCALE, 0);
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
		double t = frameTime();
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
		if (Float.isNaN(defaultFov)) {
			defaultFov = camera.getFieldOfView();
		}
		// The launch site, a blue sky and haze that fades the ground into it far away
		ground.update(scene.getScene());
		Vector3f canopy = recovery.update(scene.getScene(), t, main);
		if (scene.getScene().getBackground() != sky) {
			scene.getScene().setBackground(sky);
		}
		scene.getScene().setFogEnabled(true);
		scene.getScene().setFogColor(HAZE);
		scene.getScene().setFogDensity(1f / (7000 * RenderingConstants.WORLD_SCALE));
		camera.setMinimumFarPlane(PlaybackGround.HORIZON * 1.2f * RenderingConstants.WORLD_SCALE);
		camera.setMinimumNearPlane(0.0125f * RenderingConstants.WORLD_SCALE);
		float fov = defaultFov;
		Vector3f p = main.getPosition(t);
		Vector3f direction = axis(t);
		float body = attachedLength(t);
		updateVisualPlume(scene, t, p, direction, body);
		Vector3f center = new Vector3f(p).fma(-body / 2, direction);
		// Under a canopy the cameras frame the rocket and its canopy together
		float subject = body;
		if (canopy != null) {
			subject = Math.max(body, 1.25f * center.distance(canopy));
			center = new Vector3f(center).lerp(canopy, 0.45f);
		}
		// For a few seconds after a stage drops off, the cameras widen to keep it in frame as it falls away
		for (Separation separation : separations) {
			double since = t - separation.time();
			if (since < 0 || since > SEPARATION_WATCH) {
				continue;
			}
			double hold = SEPARATION_WATCH * 0.4;
			float weight = since < hold ? 1f : (float) smooth(1 - (since - hold) / (SEPARATION_WATCH - hold));
			float top = stageTops.getOrDefault(separation.stage(), body);
			Vector3f dropped = separation.pose().getPosition(t)
					.fma(-(top + (length - top) / 2), separation.pose().axis(t));
			float apart = center.distance(dropped);
			// Once it is well behind, the cameras ease back to the stage still flying
			weight = Math.min(weight, (float) smooth(1 - (apart - 3 * body) / (6 * body)));
			if (weight <= 0) {
				continue;
			}
			subject = subject + (Math.max(subject, 1.15f * apart + body) - subject) * weight;
			center = new Vector3f(center).lerp(dropped, 0.5f * weight);
		}
		camera.setZoomLimits(Math.min(0.01f, length / 50), Math.max(100, 8 * range));
		float metre = RenderingConstants.WORLD_SCALE;
		switch (view) {
			case PAD -> {
				// Standing at the pad, close enough to feel it leave, then following it up
				Vector3f eye = new Vector3f(4 * length + 8 * metre, 1.6f * metre, 6 * length + 10 * metre);
				look(camera, eye, center);
				fov = telephoto(eye, center, subject, 0.45f);
			}
			case TRACKER -> {
				// A spectator off to the side with a long lens that keeps the rocket a good size in frame
				look(camera, spectator, center);
				fov = telephoto(spectator, center, subject, 0.22f);
			}
			case CHASE -> {
				// Flying alongside: off to the side, a little behind and above, so the ground and horizon stay
				// in frame and the rocket's motion reads against them
				Vector3f travel = velocity(t);
				Vector3f ahead = travel.lengthSquared() > 1e-6f ? travel.normalize() : new Vector3f(direction);
				Vector3f side = new Vector3f(spectator.x, 0, spectator.z);
				if (side.lengthSquared() < 1e-6f) {
					side.set(1, 0, 0);
				}
				side.normalize();
				// The direction of travel eases in, so the camera swings round smoothly, but the eye is always set
				// from the rocket's current position, so the rocket itself never shakes in the frame
				if (chaseAhead == null || previousView != View.CHASE || Math.abs(t - chaseTime) > 1) {
					chaseAhead = new Vector3f(ahead);
				} else {
					float ease = (float) (1 - Math.exp(-Math.abs(t - chaseTime) / 0.6));
					chaseAhead.lerp(ahead, ease).normalize();
				}
				chaseTime = t;
				Vector3f chaseEye = new Vector3f(center).fma(3.6f * subject, side).fma(-0.8f * subject, chaseAhead)
						.add(0, 0.6f * subject, 0);
				chaseEye.y = Math.max(chaseEye.y, 1.5f * metre);
				// Aimed a little below the rocket, so it sits high in the frame over the ground and horizon
				look(camera, chaseEye, new Vector3f(center).add(0, -0.45f * subject, 0));
				fov = (float) Math.toRadians(42);
			}
			case ONBOARD -> {
				// A camera on the side of the body looking back past the fins at the ground
				Vector3f radial = new Vector3f(direction).cross(0, 0, 1);
				if (radial.lengthSquared() < 1e-6f) {
					radial.set(1, 0, 0);
				}
				radial.normalize();
				// Mounted just off the skin near the nose and angled out, so the body runs down one side of the
				// frame with the ground beyond it
				Vector3f eye = new Vector3f(p).fma(-0.18f * body, direction).fma(0.07f * length, radial);
				look(camera, eye, new Vector3f(eye).fma(-10 * body, direction).fma(2.4f * body, radial));
				fov = (float) Math.toRadians(75);
			}
			case ORBIT -> {
				if (previousView != View.ORBIT) {
					camera.setDistance((float) (body * 0.85 / Math.tan(camera.getFieldOfView() / 2)));
				}
				camera.setCenterOfInterest(center);
			}
			case KEYFRAMES -> applyKeys(camera, t);
			case FREE -> { /* Camera input controls its own target. */ }
		}
		if (Math.abs(camera.getFieldOfView() - fov) > 1e-5f) {
			camera.setFieldOfView(fov);
		}
		previousView = view;
		camera.update();
		paintSky(camera);
		frame = new Frame(t, new Matrix4f(camera.getProjectionMatrix()).mul(camera.getViewMatrix()),
				new CameraShot(t, new Vector3f(camera.getPosition()), new Vector3f(camera.getEffectiveLookAt())));
	}

	/**
	 * Sets the screen gradient so its colour at the horizon is the haze, whatever the camera's pitch: the sky goes
	 * from haze at the horizon to clear blue higher up, and the gradient's ends take the colours at the elevations
	 * of the frame's top and bottom edges.
	 */
	private void paintSky(Camera camera) {
		Vector3f look = new Vector3f(camera.getEffectiveLookAt()).sub(camera.getPosition());
		double pitch = look.lengthSquared() > 1e-12 ? Math.asin(Math.max(-1, Math.min(1, look.y / look.length()))) : 0;
		double half = camera.getFieldOfView() / 2;
		skyAt(pitch + half, sky.getTopColor());
		skyAt(pitch - half, sky.getBottomColor());
	}

	private static void skyAt(double elevation, Vector3f out) {
		float share = (float) Math.max(-1, Math.min(1, elevation / CLEAR_ELEVATION));
		out.set(ZENITH).sub(HAZE).mul(share).add(HAZE);
		out.set(Math.max(0, out.x), Math.max(0, out.y), Math.max(0, out.z));
	}

	/** The field of view that makes the rocket fill about the given share of the frame's height from the eye. */
	private float telephoto(Vector3f eye, Vector3f target, float size, float share) {
		float distance = new Vector3f(target).sub(eye).length();
		double wanted = 2 * Math.atan(size / share / 2 / Math.max(distance, 1e-3f));
		return (float) Math.max(Math.toRadians(0.6), Math.min(defaultFov, wanted));
	}

	/** Plays from the time, at the moment of the system clock in nanoseconds, at the rate. */
	void play(double from, long nanos, double rate) {
		time = from;
		playing = new Anchor(from, nanos, rate);
	}

	/** Stops at the time. */
	void hold(double at) {
		playing = null;
		time = at;
	}

	@Override
	public boolean isAnimating() {
		return playing != null;
	}

	private double frameTime() {
		Anchor anchor = playing;
		if (anchor == null) {
			return time;
		}
		double t = anchor.time() + (System.nanoTime() - anchor.nanos()) * 1e-9 * anchor.rate();
		return Math.max(main.getStartTime(), Math.min(t, main.getEndTime()));
	}

	/** The rocket's velocity in world units a second, over a short window so it does not jump between samples. */
	private Vector3f velocity(double t) {
		double from = Math.max(main.flight().getStartTime(), t - 0.2);
		double to = Math.min(main.flight().getEndTime(), t + 0.2);
		return main.getPosition(to).sub(main.getPosition(from)).div((float) Math.max(1e-6, to - from));
	}

	private void updateVisualPlume(Scene3DOrchestrator orchestrator, double t, Vector3f nose, Vector3f axis,
			float body) {
		var scene = orchestrator.getScene();
		double thrust = value(FlightDataType.TYPE_THRUST_FORCE, t);
		if (technical || !(thrust > 0)) {
			scene.clearParticleEmitters();
			plumeTime = Double.NaN;
			return;
		}
		Vector3f tail = new Vector3f(nose).fma(-body, axis);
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
		return main.axis(t);
	}

	/** Seconds of flight the cameras keep a dropped stage in frame */
	private static final double SEPARATION_WATCH = 1.6;

	/** The length of what is still flying together: the whole stack until its lower stages drop off. */
	private float attachedLength(double t) {
		float attached = length;
		for (Separation separation : separations) {
			Float top = stageTops.get(separation.stage());
			if (t >= separation.time() && top != null && top > 0) {
				attached = Math.min(attached, top);
			}
		}
		return attached;
	}

	private static double smooth(double x) {
		x = Math.max(0, Math.min(1, x));
		return x * x * (3 - 2 * x);
	}

	/** The wind at a time, in world units a second. */
	private Vector3f wind(double t) {
		double speed = value(FlightDataType.TYPE_WIND_VELOCITY, t);
		double direction = value(FlightDataType.TYPE_WIND_DIRECTION, t);
		if (!Double.isFinite(speed) || !Double.isFinite(direction)) {
			return new Vector3f();
		}
		return new Vector3f((float) Math.sin(direction), 0, (float) -Math.cos(direction))
				.mul((float) speed * RenderingConstants.WORLD_SCALE);
	}

	/** When the branch's first recovery device opens, in seconds, or NaN if none does. */
	private static double firstDeployment(FlightDataBranch branch) {
		var event = branch.getFirstEvent(info.openrocket.core.simulation.FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT);
		return event == null ? Double.NaN : event.getTime();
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
			Vector3f body = new Vector3f(nose).fma(-attachedLength(t) / 2, axis);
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
		Quaternionf orientation = main.attitude(t);
		Vector3f[] axes = { new Vector3f(0,1,0), new Vector3f(1,0,0), new Vector3f(0,0,-1) };
		String[] names = {"Z", "X", "Y"};
		g.setColor(ink);
		for (int i=0; i<axes.length; i++) {
			Point end = project(new Vector3f(body).fma(length / 3, orientation.transform(axes[i])), shown, w,h);
			line(g, center, end);
			if (end != null) g.drawString(names[i], end.x, end.y);
		}
		if (thrust > 0) {
			Vector3f tail = new Vector3f(nose).fma(-attachedLength(t), axis);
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
