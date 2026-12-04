package info.openrocket.swing.gui.plot.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.Streamer;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.util.ORColor;
import info.openrocket.swing.gui.figure3d.constants.RenderingConstants;
import info.openrocket.swing.gui.figure3d.geometry.IntList;
import info.openrocket.swing.gui.figure3d.geometry.Mesh;
import info.openrocket.swing.gui.figure3d.geometry.Vertex;
import info.openrocket.swing.gui.figure3d.materials.Appearance3D;
import info.openrocket.swing.gui.figure3d.scene.graph.Scene;
import info.openrocket.swing.gui.figure3d.scene.graph.SceneObject;

/**
 * The parachutes and streamers of a played-back flight. Each opens when the simulation deploys it, sized from the
 * component: a canopy of coloured and white gores on shroud lines and a shock cord, or a streamer ribbon. It blooms
 * open over a second, trails into the airflow with a gentle sway, and collapses after landing. The shapes are a
 * visual model; the descent itself is the simulated one.
 */
final class PlaybackRecovery {
	private static final float S = RenderingConstants.WORLD_SCALE;
	/** Seconds a canopy takes to open, and to fall over and collapse after landing */
	private static final double OPEN = 0.9;
	private static final double COLLAPSE = 1.6;
	private static final Vector3f WHITE = new Vector3f(0.95f, 0.95f, 0.93f);
	private static final Vector3f DEFAULT_COLOUR = new Vector3f(0.93f, 0.36f, 0.12f);
	private static final Vector3f LINE_COLOUR = new Vector3f(0.82f, 0.82f, 0.80f);
	private static final Vector3f CORD_COLOUR = new Vector3f(0.20f, 0.20f, 0.22f);

	/** One recovery device: what it is, the flight it rides on and when it opens and lands */
	private static final class Device {
		final FlightPlaybackScene.ModelPose pose;
		final double opens;
		final double lands;
		final boolean streamer;
		/** Canopy diameter or streamer length, and line length or streamer width, in world units */
		final float size;
		final float second;
		final int lines;
		/** How far behind the nose it is tied on, in world units */
		final float behindNose;
		final Vector3f colour;
		final List<SceneObject> objects = new ArrayList<>();
		final Vector3f trail = new Vector3f(0, 1, 0);
		double trailTime = Double.NaN;
		boolean shown;

		Device(FlightPlaybackScene.ModelPose pose, double opens, double lands, RocketComponent component) {
			this.pose = pose;
			this.opens = opens;
			this.lands = lands;
			if (component instanceof Streamer s) {
				streamer = true;
				size = (float) s.getStripLength() * S;
				second = (float) s.getStripWidth() * S;
				lines = 0;
			} else {
				streamer = false;
				Parachute chute = component instanceof Parachute p ? p : null;
				size = (float) (chute != null ? chute.getDiameter() : 0.6) * S;
				second = (float) (chute != null && chute.getLineLength() > 0 ? chute.getLineLength()
						: (chute != null ? chute.getDiameter() : 0.6)) * S;
				int count = chute != null ? chute.getLineCount() : 8;
				lines = Math.max(6, Math.min(16, count + count % 2));
			}
			float x = 0;
			try {
				x = (float) component.getComponentLocations()[0].getX();
			} catch (RuntimeException e) {
				// Keep it at the nose
			}
			behindNose = Math.max(0, x) * S;
			ORColor c = component.getColor();
			colour = c == null ? new Vector3f(DEFAULT_COLOUR)
					: new Vector3f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
		}
	}

	private final List<Device> devices = new ArrayList<>();
	private final DoubleFunction<Vector3f> wind;

	/**
	 * @param branches the flight's branches with the pose each is drawn with
	 * @param wind     the wind at a time, in world units a second
	 */
	PlaybackRecovery(List<FlightDataBranch> branches, List<FlightPlaybackScene.ModelPose> poses,
			DoubleFunction<Vector3f> wind) {
		this.wind = wind;
		List<String> seen = new ArrayList<>();
		for (int i = 0; i < branches.size(); i++) {
			FlightDataBranch branch = branches.get(i);
			FlightEvent landing = branch.getFirstEvent(FlightEvent.Type.GROUND_HIT);
			double lands = landing != null ? landing.getTime() : Double.POSITIVE_INFINITY;
			for (FlightEvent event : branch.getEvents()) {
				if (event.getType() != FlightEvent.Type.RECOVERY_DEVICE_DEPLOYMENT || event.getSource() == null) {
					continue;
				}
				// A booster's branch starts as a copy of the flight before it, events and all
				String key = event.getSource().getID() + "@" + event.getTime();
				if (seen.contains(key)) {
					continue;
				}
				seen.add(key);
				devices.add(new Device(poses.get(i), event.getTime(), lands, event.getSource()));
			}
		}
	}

	boolean isEmpty() {
		return devices.isEmpty();
	}

	/**
	 * Shows the devices open at the time and places them; on the OpenGL thread. Returns the centre of the most
	 * recently opened canopy on the given pose, for the cameras to frame, or null when none is open.
	 */
	Vector3f update(Scene scene, double t, FlightPlaybackScene.ModelPose framed) {
		Vector3f focus = null;
		double newest = Double.NEGATIVE_INFINITY;
		for (Device device : devices) {
			// Once landed, the canopy stays where it fell
			boolean open = t >= device.opens;
			if (open && device.objects.isEmpty()) {
				build(device);
			}
			if (open != device.shown) {
				for (SceneObject object : device.objects) {
					if (open) scene.addObject(object);
					else scene.removeObject(object);
				}
				device.shown = open;
			} else if (open) {
				for (SceneObject object : device.objects) {
					if (!scene.getObjects().contains(object)) scene.addObject(object);
				}
			}
			if (!open) {
				device.trailTime = Double.NaN;
				continue;
			}
			Vector3f top = place(device, t);
			if (device.pose == framed && device.opens > newest) {
				newest = device.opens;
				focus = top;
			}
		}
		return focus;
	}

	/** Sets the device's transform for the time and returns the middle of its canopy or ribbon. */
	private Vector3f place(Device device, double t) {
		Vector3f nose = device.pose.getPosition(t);
		Vector3f axis = device.pose.axis(t);
		Vector3f tie = new Vector3f(nose).fma(-device.behindNose, axis);

		// It trails behind the airframe's motion through the air
		Vector3f air = velocity(device.pose, t).sub(wind.apply(t));
		Vector3f wanted = air.lengthSquared() > 1e-6f ? new Vector3f(air).negate().normalize() : new Vector3f(0, 1, 0);
		double collapsed = t > device.lands ? Math.min(1, (t - device.lands) / COLLAPSE) : 0;
		if (collapsed > 0) {
			// After landing it falls over and lies on the ground beside the airframe
			Vector3f flat = new Vector3f(device.pose.level()).add(0, -0.05f, 0).normalize();
			wanted = new Vector3f(device.trail).lerp(flat, (float) ease(collapsed)).normalize();
			device.trail.set(wanted);
		}
		if (Double.isNaN(device.trailTime) || Math.abs(t - device.trailTime) > 1) {
			device.trail.set(wanted);
		} else {
			float ease = (float) (1 - Math.exp(-Math.abs(t - device.trailTime) / 0.5));
			device.trail.lerp(wanted, ease).normalize();
		}
		device.trailTime = t;

		double since = t - device.opens;
		double opened = ease(Math.min(1, since / OPEN));
		// Lines pay out first, then the canopy fills with a little overshoot
		float along = (float) ((0.35 + 0.65 * ease(Math.min(1, since / (OPEN * 0.6)))) * (1 - 0.45 * collapsed));
		float across = (float) ((0.08 + 0.92 * overshoot(Math.min(1, since / OPEN))) * (1 - 0.65 * collapsed));
		across = Math.max(0.02f, across);

		// A slow sway about the trailing line, never more than a few degrees
		float sway = (float) (Math.toRadians(device.streamer ? 9 : 4) * (1 - collapsed));
		Quaternionf turn = new Quaternionf().rotateTo(new Vector3f(0, 1, 0), device.trail)
				.rotateX((float) (sway * Math.sin(t * 1.9 + device.opens)))
				.rotateZ((float) (sway * 0.7 * Math.sin(t * 1.3 + 2 * device.opens)));
		if (device.streamer) {
			turn.rotateY((float) (t * 2.5));
		}
		Matrix4f matrix = new Matrix4f().translate(tie).rotate(turn).scale(across, along, across);
		for (SceneObject object : device.objects) {
			object.getModelMatrix().set(matrix);
		}
		float middle = device.streamer ? cord(device) + device.size / 2 : rim(device) + 0.3f * device.size / 2;
		return matrix.transformPosition(new Vector3f(0, middle, 0));
	}

	private static Vector3f velocity(FlightPlaybackScene.ModelPose pose, double t) {
		double from = Math.max(pose.getStartTime(), t - 0.25);
		double to = Math.min(pose.getEndTime(), t + 0.25);
		return pose.getPosition(to).sub(pose.getPosition(from)).div((float) Math.max(1e-6, to - from));
	}

	private static double ease(double x) {
		return 1 - (1 - x) * (1 - x) * (1 - x);
	}

	/** Eases out past the end and settles back, like a canopy snapping full. */
	private static double overshoot(double x) {
		double c = 1.4;
		double u = x - 1;
		return 1 + (c + 1) * u * u * u + c * u * u;
	}

	/** Length of the shock cord, from the airframe to where the lines meet. */
	private static float cord(Device device) {
		return device.streamer ? Math.max(0.4f * S, 0.25f * device.size) : 1.2f * device.size;
	}

	/** Height of the canopy's skirt above the tie point. */
	private static float rim(Device device) {
		float radius = device.size / 2;
		float lines = Math.max(device.second, 1.15f * radius);
		return cord(device) + (float) Math.sqrt(lines * lines - radius * radius);
	}

	private void build(Device device) {
		if (device.streamer) {
			device.objects.add(object(ribbon(device), device.colour));
		} else {
			device.objects.add(object(canopy(device, 0), device.colour));
			device.objects.add(object(canopy(device, 1), WHITE));
			device.objects.add(object(lines(device), LINE_COLOUR));
		}
		device.objects.add(object(rod(new Vector3f(), new Vector3f(0, cord(device), 0), 0.006f * S), CORD_COLOUR));
	}

	private static SceneObject object(Mesh mesh, Vector3f colour) {
		SceneObject object = new SceneObject(null, mesh, new Vector3f(), new Appearance3D(colour));
		object.setSelectable(false);
		return object;
	}

	/**
	 * Every other gore of the canopy, starting from the given one: a dome over the skirt, bulging between the
	 * lines, with a spill hole at the top, seen from inside and out.
	 */
	private static Mesh canopy(Device device, int first) {
		float radius = device.size / 2;
		float rim = rim(device);
		float rise = 0.62f * radius;
		int rings = 7;
		int steps = 4;
		List<Vertex> vertices = new ArrayList<>();
		IntList indices = new IntList();
		for (int gore = first; gore < device.lines; gore += 2) {
			for (int side = 0; side < 2; side++) {
				int base = vertices.size();
				for (int j = 0; j <= rings; j++) {
					double phi = Math.toRadians(82) * j / rings;
					for (int k = 0; k <= steps; k++) {
						double frac = (double) k / steps;
						double theta = 2 * Math.PI * (gore + frac) / device.lines;
						// Each gore bulges out between its two lines, most near the skirt
						double bulge = 1 + 0.08 * Math.sin(Math.PI * frac) * (1 - phi / Math.toRadians(90));
						float rho = (float) (radius * Math.cos(phi) * bulge);
						float y = rim + (float) (rise * Math.sin(phi));
						Vector3f p = new Vector3f(rho * (float) Math.cos(theta), y, rho * (float) Math.sin(theta));
						Vector3f n = new Vector3f(p.x, (p.y - rim) * (radius / rise) * (radius / rise), p.z).normalize();
						if (side == 1) n.negate();
						vertices.add(new Vertex(p, n, new Vector2f((float) frac, (float) j / rings), 0));
					}
				}
				int row = steps + 1;
				for (int j = 0; j < rings; j++) {
					for (int k = 0; k < steps; k++) {
						int a = base + j * row + k;
						int b = a + 1;
						int c = a + row;
						int d = c + 1;
						if (side == 0) {
							indices.addTriangle(a, c, b);
							indices.addTriangle(b, c, d);
						} else {
							indices.addTriangle(a, b, c);
							indices.addTriangle(b, d, c);
						}
					}
				}
			}
		}
		return new Mesh(vertices, indices);
	}

	/** The shroud lines, from where they meet on the shock cord to the skirt. */
	private static Mesh lines(Device device) {
		float radius = device.size / 2;
		Vector3f meet = new Vector3f(0, cord(device), 0);
		List<Vertex> vertices = new ArrayList<>();
		IntList indices = new IntList();
		for (int i = 0; i < device.lines; i++) {
			double theta = 2 * Math.PI * i / device.lines;
			Vector3f skirt = new Vector3f(radius * (float) Math.cos(theta), rim(device), radius * (float) Math.sin(theta));
			addRod(vertices, indices, meet, skirt, 0.0035f * S);
		}
		return new Mesh(vertices, indices);
	}

	/** A streamer: a ribbon rippling in a long wave, two-sided. */
	private static Mesh ribbon(Device device) {
		float start = cord(device);
		float width = Math.max(device.second, 0.02f * S) / 2;
		int segments = 24;
		List<Vertex> vertices = new ArrayList<>();
		IntList indices = new IntList();
		for (int side = 0; side < 2; side++) {
			int base = vertices.size();
			for (int i = 0; i <= segments; i++) {
				float s = (float) i / segments;
				float y = start + s * device.size;
				float wave = (float) (0.06 * device.size * s * Math.sin(s * 3 * Math.PI));
				Vector3f normal = new Vector3f(0, 0, side == 0 ? 1 : -1);
				vertices.add(new Vertex(new Vector3f(-width + wave, y, 0), normal, new Vector2f(0, s), 0));
				vertices.add(new Vertex(new Vector3f(width + wave, y, 0), normal, new Vector2f(1, s), 0));
			}
			for (int i = 0; i < segments; i++) {
				int a = base + 2 * i;
				if (side == 0) {
					indices.addTriangle(a, a + 1, a + 2);
					indices.addTriangle(a + 1, a + 3, a + 2);
				} else {
					indices.addTriangle(a, a + 2, a + 1);
					indices.addTriangle(a + 1, a + 2, a + 3);
				}
			}
		}
		return new Mesh(vertices, indices);
	}

	private static Mesh rod(Vector3f from, Vector3f to, float width) {
		List<Vertex> vertices = new ArrayList<>();
		IntList indices = new IntList();
		addRod(vertices, indices, from, to, width);
		return new Mesh(vertices, indices);
	}

	/** A thin four-sided rod between two points. */
	private static void addRod(List<Vertex> vertices, IntList indices, Vector3f from, Vector3f to, float width) {
		Vector3f along = new Vector3f(to).sub(from);
		if (along.lengthSquared() < 1e-12f) return;
		along.normalize();
		Vector3f u = Math.abs(along.y) < 0.9f ? new Vector3f(along).cross(0, 1, 0) : new Vector3f(along).cross(1, 0, 0);
		u.normalize(width / 2);
		Vector3f v = new Vector3f(along).cross(u).normalize(width / 2);
		Vector3f[] offsets = { new Vector3f(u), new Vector3f(v), new Vector3f(u).negate(), new Vector3f(v).negate() };
		for (int i = 0; i < 4; i++) {
			Vector3f a = offsets[i];
			Vector3f b = offsets[(i + 1) % 4];
			Vector3f normal = new Vector3f(a).add(b).normalize();
			int base = vertices.size();
			vertices.add(new Vertex(new Vector3f(from).add(a), normal, new Vector2f(0, 0), 0));
			vertices.add(new Vertex(new Vector3f(from).add(b), normal, new Vector2f(1, 0), 0));
			vertices.add(new Vertex(new Vector3f(to).add(b), normal, new Vector2f(1, 1), 0));
			vertices.add(new Vertex(new Vector3f(to).add(a), normal, new Vector2f(0, 1), 0));
			indices.addTriangle(base, base + 1, base + 2);
			indices.addTriangle(base, base + 2, base + 3);
			// And the other way round, so the winding never hides a side
			indices.addTriangle(base, base + 2, base + 1);
			indices.addTriangle(base, base + 3, base + 2);
		}
	}
}
