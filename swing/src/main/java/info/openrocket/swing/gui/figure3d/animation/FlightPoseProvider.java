package info.openrocket.swing.gui.figure3d.animation;

import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Samples a {@link FlightDataBranch} as an engine-space position and orientation.
 * Position uses east, north, and altitude data; orientation uses theta and phi
 * when available and otherwise follows the sampled velocity.
 */
public final class FlightPoseProvider implements PoseProvider {
	private final double[] t;
	private final double[] east, north, alt;
	private final double[] pitch;     // optional
	private final double[] heading;
	private final double[] roll;

	private FlightPoseProvider(double[] t, double[] east, double[] north, double[] alt,
							   double[] pitch, double[] heading, double[] roll) {
		this.t = t; this.east = east; this.north = north; this.alt = alt;
		this.pitch = pitch; this.heading = heading;
		this.roll = roll;
	}

	// ---------- Factory ----------
	public static FlightPoseProvider fromFlightDataBranch(FlightDataBranch branch) {
		// Required channels
		List<Double> tL     = branch.get(FlightDataType.TYPE_TIME);
		if (tL == null || tL.isEmpty()) throw new IllegalArgumentException("FlightDataBranch has no TIME channel");

		// Position: prefer explicit east/north; fallback to XY + direction
		List<Double> eastL  = branch.get(FlightDataType.TYPE_POSITION_X);
		List<Double> northL = branch.get(FlightDataType.TYPE_POSITION_Y);

		if (eastL == null || northL == null) {
			List<Double> rXY  = branch.get(FlightDataType.TYPE_POSITION_XY);
			List<Double> dirL = branch.get(FlightDataType.TYPE_POSITION_DIRECTION); // clockwise from north, radians
			if (rXY != null && dirL != null) {
				eastL  = new ArrayList<>(rXY.size());
				northL = new ArrayList<>(rXY.size());
				for (int i = 0; i < Math.min(rXY.size(), dirL.size()); i++) {
					double r = nz(rXY.get(i));
					double th = nz(dirL.get(i));
					eastL.add(r * Math.sin(th));
					northL.add(r * Math.cos(th));
				}
			}
		}

		if (eastL == null || northL == null)
			throw new IllegalArgumentException("FlightDataBranch lacks lateral position (Px/Py or XY+dir)");

		List<Double> altL = nvl(branch.get(FlightDataType.TYPE_ALTITUDE),
				branch.get(FlightDataType.TYPE_ALTITUDE_ABOVE_SEA));
		if (altL == null) throw new IllegalArgumentException("FlightDataBranch lacks altitude channel");
		if (branch.getView(FlightDataType.TYPE_ALTITUDE) == null) {
			double padAltitude = altL.get(0);
			altL = altL.stream().map(altitude -> altitude - padAltitude).toList();
		}

		// Optional orientation
		List<Double> thetaL = branch.get(FlightDataType.TYPE_ORIENTATION_THETA); // elevation above the horizon
		List<Double> phiL   = branch.get(FlightDataType.TYPE_ORIENTATION_PHI);   // heading clockwise from north

		// Length align (defensive)
		int n = minLen(tL, eastL, northL, altL);
		if (thetaL != null) n = Math.min(n, thetaL.size());
		if (phiL   != null) n = Math.min(n, phiL.size());

		for (int i = 0; i < n; i++) {
			if (!Double.isFinite(tL.get(i)) || (i > 0 && tL.get(i) < tL.get(i - 1))
					|| !Double.isFinite(eastL.get(i)) || !Double.isFinite(northL.get(i)) || !Double.isFinite(altL.get(i))) {
				throw new IllegalArgumentException("Missing or unordered position samples");
			}
		}

		return new FlightPoseProvider(
				toPrimitive(tL, n),
				toPrimitive(eastL, n),
				toPrimitive(northL, n),
				toPrimitive(altL, n),
				(thetaL != null ? toPrimitive(thetaL, n) : null),
				(phiL == null ? null : unwrap(toPrimitive(phiL, n))),
				integrateRoll(tL, branch.getView(FlightDataType.TYPE_ROLL_RATE), n)
		);
	}

	// ---------- PoseProvider ----------
	@Override
	public Vector3f getPosition(double time) {
		float ex = sample(t, east,  time);
		float no = sample(t, north, time);
		float al = sample(t, alt,   time);
		return SimToWorld.toEngine(ex, no, al);
	}

	@Override
	public Quaternionf getOrientation(double time) {
		if (pitch != null && heading != null) {
			float elevation = sample(t, pitch, time);
			float bearing = sample(t, heading, time);
			if (Float.isFinite(elevation) && Float.isFinite(bearing)) {
				float horizontal = (float) Math.cos(elevation);
				Vector3f dir = new Vector3f(horizontal * (float) Math.sin(bearing),
						(float) Math.sin(elevation), -horizontal * (float) Math.cos(bearing));
				return new Quaternionf().rotateTo(new Vector3f(0, 1, 0), dir).rotateY(visualRoll(time));
			}
		}

		// Fallback: face the velocity (central difference of position)
		final double eps = 0.02; // 20 ms
		Vector3f p0 = getPosition(Math.max(getStartTime(), time - eps));
		Vector3f p1 = getPosition(Math.min(getEndTime(),   time + eps));
		Vector3f v = p1.sub(p0, new Vector3f());
		if (v.lengthSquared() < 1e-12f) return new Quaternionf(); // no rotation
		v.normalize();
		return new Quaternionf().rotateTo(new Vector3f(0,1,0), v).rotateY(visualRoll(time));
	}

	/** Integrated from the recorded roll rate with zero initial roll. */
	public double getRoll(double time) {
		return roll == null ? Double.NaN : sample(t, roll, time);
	}

	private float visualRoll(double time) {
		double value = getRoll(time);
		return Double.isFinite(value) ? (float) value : 0;
	}

	private static double[] integrateRoll(List<Double> times, List<Double> rates, int n) {
		if (rates == null || rates.size() < n || n == 0) {
			return null;
		}
		double[] angles = new double[n];
		angles[0] = Double.isFinite(rates.get(0)) ? 0 : Double.NaN;
		for (int i = 1; i < n; i++) {
			double dt = times.get(i) - times.get(i - 1);
			if (dt == 0) {
				angles[i] = angles[i - 1];
			} else {
				angles[i] = angles[i - 1] + 0.5 * (rates.get(i - 1) + rates.get(i)) * dt;
			}
		}
		return angles;
	}

	private static double[] unwrap(double[] angles) {
		for (int i = 1; i < angles.length; i++) {
			if (Double.isFinite(angles[i]) && Double.isFinite(angles[i - 1])) {
				angles[i] = angles[i - 1] + Math.IEEEremainder(angles[i] - angles[i - 1], 2 * Math.PI);
			}
		}
		return angles;
	}

	@Override public double getStartTime() { return t[0]; }
	@Override public double getEndTime()   { return t[t.length - 1]; }

	// ---------- helpers ----------
	private static int minLen(List<?>... lists) {
		int n = Integer.MAX_VALUE;
		for (List<?> l : lists) n = Math.min(n, l.size());
		return n;
	}

	private static List<Double> nvl(List<Double> a, List<Double> b) { return (a != null ? a : b); }
	private static double nz(Double d) { return (d != null ? d : Double.NaN); }

	private static double[] toPrimitive(List<Double> src, int n) {
		double[] out = new double[n];
		for (int i = 0; i < n; i++) out[i] = nz(src.get(i));
		return out;
	}

	private static float sample(double[] ts, double[] vs, double t) {
		if (t <= ts[0]) return (float)vs[0];
		int hi = upperBound(ts, t);
		if (hi <= 0) return (float)vs[0];
		if (hi >= ts.length) return (float)vs[ts.length - 1];
		int lo = hi - 1;
		if (t == ts[lo]) return (float)vs[lo];
		double a = ts[lo], b = ts[hi];
		double u = (t - a) / Math.max(1e-9, (b - a));
		return (float)((1.0 - u) * vs[lo] + u * vs[hi]);
	}

	private static int upperBound(double[] ts, double t) {
		int lo = 0, hi = ts.length;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (t >= ts[mid]) lo = mid + 1; else hi = mid;
		}
		return lo;
	}
}
