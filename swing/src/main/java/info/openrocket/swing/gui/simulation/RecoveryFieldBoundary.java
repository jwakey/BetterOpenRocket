package info.openrocket.swing.gui.simulation;

import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import info.openrocket.core.document.Simulation;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.simulation.montecarlo.LandingPoint;

/** A recovery field drawn relative to a launch pad. Flights at the same pad share it for this design session. */
public final class RecoveryFieldBoundary {
	public record Vertex(double east, double north) {}

	private record Pad(double latitude, double longitude) {}
	private record DesignFields(WeakReference<Rocket> rocket, Map<Pad, RecoveryFieldBoundary> pads) {}
	private static final List<DesignFields> designs = new ArrayList<>();
	private volatile List<Vertex> vertices = List.of();

	public static synchronized RecoveryFieldBoundary forSimulation(Simulation simulation) {
		var options = simulation.getOptions();
		Pad pad = new Pad(options.getLaunchLatitude(), options.getLaunchLongitude());
		// Separate windows can contain rockets with equal component IDs.
		designs.removeIf(design -> design.rocket().get() == null);
		for (DesignFields design : designs) {
			if (design.rocket().get() == simulation.getRocket()) {
				return design.pads().computeIfAbsent(pad, key -> new RecoveryFieldBoundary());
			}
		}
		RecoveryFieldBoundary field = new RecoveryFieldBoundary();
		Map<Pad, RecoveryFieldBoundary> pads = new HashMap<>();
		pads.put(pad, field);
		designs.add(new DesignFields(new WeakReference<>(simulation.getRocket()), pads));
		return field;
	}

	/** East and north offsets from the pad, in metres, in drawing order. */
	public List<Vertex> vertices() {
		return vertices;
	}

	void replace(List<Vertex> outline) {
		if (!outline.isEmpty() && !canClose(outline)) {
			throw new IllegalArgumentException("Field boundary must be a simple polygon");
		}
		vertices = List.copyOf(outline);
	}

	static boolean canClose(List<Vertex> points) {
		int n = points.size();
		if (n < 3) {
			return false;
		}
		double twiceArea = 0;
		for (int i = 0; i < n; i++) {
			Vertex a = points.get(i);
			Vertex b = points.get((i + 1) % n);
			if (a.equals(b)) {
				return false;
			}
			twiceArea += a.east * b.north - b.east * a.north;
			for (int j = i + 2; j < n; j++) {
				if (i == 0 && j == n - 1) {
					continue;
				}
				Vertex c = points.get(j);
				Vertex d = points.get((j + 1) % n);
				if (Line2D.linesIntersect(a.east, a.north, b.east, b.north, c.east, c.north, d.east, d.north)) {
					return false;
				}
			}
		}
		return Double.isFinite(twiceArea) && twiceArea != 0;
	}

	/** Returns how many landings are inside the field or on its edge; none if no field is drawn. */
	public int countInside(List<LandingPoint> landings) {
		List<Vertex> outline = vertices;
		if (outline.isEmpty()) {
			return 0;
		}
		Path2D.Double polygon = new Path2D.Double();
		polygon.moveTo(outline.get(0).east, outline.get(0).north);
		for (int i = 1; i < outline.size(); i++) {
			polygon.lineTo(outline.get(i).east, outline.get(i).north);
		}
		polygon.closePath();
		int inside = 0;
		for (LandingPoint landing : landings) {
			if (polygon.contains(landing.east(), landing.north()) || onEdge(outline, landing)) {
				inside++;
			}
		}
		return inside;
	}

	private static boolean onEdge(List<Vertex> outline, LandingPoint landing) {
		for (int i = 0; i < outline.size(); i++) {
			Vertex a = outline.get(i);
			Vertex b = outline.get((i + 1) % outline.size());
			if (Line2D.ptSegDist(a.east, a.north, b.east, b.north, landing.east(), landing.north()) <= 1e-8) {
				return true;
			}
		}
		return false;
	}
}
