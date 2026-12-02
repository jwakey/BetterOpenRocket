package info.openrocket.swing.gui.plot.analysis;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JPanel;

import info.openrocket.core.simulation.montecarlo.DispersionStatistics;
import info.openrocket.core.simulation.montecarlo.LandingPoint;
import info.openrocket.core.simulation.montecarlo.MonteCarloBranchResult.GroundPoint;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.figure3d.constants.RenderingConstants;
import info.openrocket.swing.gui.simulation.LandingDispersionAnalysisCache;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;

/** A pad-relative overhead view of the recorded flight and its cached dispersion results. */
final class FlightRangePanel extends JPanel {
	private final FlightPlaybackScene scene;
	private final List<GroundPoint> main;
	private final List<List<GroundPoint>> dispersed = new ArrayList<>();
	private final List<GroundPoint> boundary;
	private List<LandingPoint> landings = List.of();
	private List<GroundPoint> ellipse = List.of();
	private double extent = 1;

	FlightRangePanel(FlightRun run, FlightPlaybackScene scene) {
		this.scene = scene;
		final float scale = RenderingConstants.WORLD_SCALE;
		main = scene.trajectory().stream().map(p -> new GroundPoint(p.x / scale, -p.z / scale)).toList();
		var sim = run.getSimulation();
		boundary = sim == null ? List.of() : RecoveryFieldBoundary.forSimulation(sim).vertices().stream()
				.map(v -> new GroundPoint(v.east(), v.north())).toList();
		var result = sim == null ? null : LandingDispersionAnalysisCache.get(sim);
		if (result != null) {
			result.getLandingBodies().stream().filter(b -> b.branchIndex() == 0).findFirst().ifPresent(body -> {
				landings = result.getLandingPoints(body.bodyId());
				for (var sample : result.getRunResults()) {
					var branch = sample.getBranchResult(body.bodyId());
					if (branch != null && sample.getFailureMessage(body.bodyId()) == null) dispersed.add(branch.groundTrack());
				}
			});
			if (landings.size() > 1) {
				var outline = DispersionStatistics.from(landings).getEllipse(1);
				List<GroundPoint> points = new ArrayList<>();
				for (int i=0; i<=64; i++) {
					double a = i * Math.PI / 32;
					double u = Math.cos(a) * outline.semiMajor(), v = Math.sin(a) * outline.semiMinor();
					points.add(new GroundPoint(outline.centerEast() + u * Math.cos(outline.angle()) - v * Math.sin(outline.angle()),
							outline.centerNorth() + u * Math.sin(outline.angle()) + v * Math.cos(outline.angle())));
				}
				ellipse = List.copyOf(points);
			}
		}
		dispersed.forEach(this::include);
		include(main);
		include(boundary);
		include(ellipse);
		for (var p : landings) extent = Math.max(extent, Math.max(Math.abs(p.east()), Math.abs(p.north())));
	}

	private void include(List<GroundPoint> points) {
		for (var p : points) extent = Math.max(extent, Math.max(Math.abs(p.east()), Math.abs(p.north())));
	}

	@Override
	protected void paintComponent(Graphics graphics) {
		super.paintComponent(graphics);
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(getForeground());
			g.drawString(FlightPlaybackScene.label("Range"), 8, 16);
			int diameter = Math.min(getWidth() - 24, getHeight() - 70);
			if (diameter < 10) return;
			int cx = getWidth() / 2, cy = 26 + diameter / 2;
			double scale = diameter / (2 * extent);
			g.drawLine(cx - 4, cy, cx + 4, cy);
			g.drawLine(cx, cy-4, cx, cy+4);
			g.setColor(new Color(90, 120, 160, 48));
			for (var track : dispersed) path(g, track, scale, cx, cy, false);
			for (var p : landings) g.fillOval(cx + (int)(p.east()*scale)-2, cy - (int)(p.north()*scale)-2, 4, 4);
			g.setColor(getForeground());
			g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[] {4,3}, 0));
			path(g, boundary, scale, cx, cy, true);
			g.setStroke(new BasicStroke(1.4f));
			path(g, ellipse, scale, cx, cy, true);
			g.setColor(new Color(0,114,178));
			path(g, main, scale, cx, cy, false);
			var current = scene.position();
			double east = current.x / RenderingConstants.WORLD_SCALE, north = -current.z / RenderingConstants.WORLD_SCALE;
			g.fillOval(cx + (int)(east*scale)-3, cy - (int)(north*scale)-3, 7, 7);
			g.setColor(getForeground());
			g.drawString(UnitGroup.UNITS_DISTANCE.toStringUnit(2 * extent), 8, diameter + 44);
			if (!ellipse.isEmpty()) g.drawString(FlightPlaybackScene.label("Ellipse"), 8, diameter + 62);
		} finally { g.dispose(); }
	}

	private static void path(Graphics2D g, List<GroundPoint> points, double scale, int x, int y, boolean close) {
		if (points.isEmpty()) return;
		Path2D.Double path = new Path2D.Double();
		for (int i=0; i<points.size(); i++) {
			double px = x + scale * points.get(i).east(), py = y - scale * points.get(i).north();
			if (i == 0) path.moveTo(px, py);
			else path.lineTo(px, py);
		}
		if (close) path.closePath();
		g.draw(path);
	}
}
