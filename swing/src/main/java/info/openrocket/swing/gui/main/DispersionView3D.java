package info.openrocket.swing.gui.main;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.simulation.montecarlo.LandingPoint;
import info.openrocket.core.simulation.montecarlo.MonteCarloBranchResult.GroundPoint;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.Unit;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The landing dispersion in 3D: every Monte Carlo flight path from the pad to the ground, the nominal flight, the
 * landings and the field, over aerial imagery of the site. Drawn in an orthographic view that the user can turn,
 * move and zoom; drawing it with Java 2D keeps it independent of the OpenGL drivers.
 */
class DispersionView3D extends JComponent {
	private static final Translator trans = Application.getTranslator();
	private static final double DEFAULT_YAW = Math.toRadians(-35);
	private static final double DEFAULT_PITCH = Math.toRadians(28);

	private List<List<GroundPoint>> runs = List.of();
	private List<GroundPoint> nominal = List.of();
	private List<LandingPoint> landings = List.of();
	private List<RecoveryFieldBoundary.Vertex> field = List.of();
	private double latitude = Double.NaN;
	private double longitude = Double.NaN;
	private String empty = "";

	// Camera
	private double yaw = DEFAULT_YAW;
	private double pitch = DEFAULT_PITCH;
	private double zoom = 1;
	private double panX;
	private double panY;

	// The projection of the last paint
	private double scale = 1;
	private double centerE, centerN, centerU;
	private int width, height;

	DispersionView3D() {
		setPreferredSize(new Dimension(px(600), px(480)));
		setMinimumSize(new Dimension(px(200), px(200)));
		setToolTipText(trans.get("Site.3d.hint"));
		MouseAdapter mouse = new MouseAdapter() {
			private Point2D last;

			@Override
			public void mousePressed(MouseEvent e) {
				last = e.getPoint();
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (last == null) {
					return;
				}
				double dx = e.getX() - last.getX();
				double dy = e.getY() - last.getY();
				last = e.getPoint();
				if (SwingUtilities.isLeftMouseButton(e) && !e.isShiftDown()) {
					// The side nearest the viewer follows the mouse, like turning a turntable
					yaw += dx * 0.008;
					pitch = Math.max(Math.toRadians(2), Math.min(Math.toRadians(89.5), pitch + dy * 0.008));
				} else {
					panX += dx;
					panY += dy;
				}
				repaint();
			}

			@Override
			public void mouseWheelMoved(MouseWheelEvent e) {
				zoom = Math.max(0.2, Math.min(40, zoom * Math.pow(1.15, -e.getPreciseWheelRotation())));
				repaint();
			}

			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2) {
					yaw = DEFAULT_YAW;
					pitch = DEFAULT_PITCH;
					zoom = 1;
					panX = 0;
					panY = 0;
					repaint();
				}
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
		addMouseWheelListener(mouse);
	}

	/**
	 * Shows the flights: each Monte Carlo run's path, the nominal flight's path, the landings and the field, all in
	 * metres east, north and above the pad. The message shows when there is nothing to draw.
	 */
	void setScene(List<List<GroundPoint>> runs, List<GroundPoint> nominal, List<LandingPoint> landings,
			List<RecoveryFieldBoundary.Vertex> field, String empty) {
		this.runs = List.copyOf(runs);
		this.nominal = List.copyOf(nominal);
		this.landings = List.copyOf(landings);
		this.field = List.copyOf(field);
		this.empty = empty;
		repaint();
	}

	/** Sets the pad's position, in degrees, for the aerial imagery. */
	void setSite(double latitude, double longitude) {
		if (latitude != this.latitude || longitude != this.longitude) {
			this.latitude = latitude;
			this.longitude = longitude;
			repaint();
		}
	}

	// ---- Projection ----

	/** Screen position of a point in metres east, north and up from the pad. */
	private Point2D.Double project(double east, double north, double up) {
		double e = east - centerE, n = north - centerN, u = up - centerU;
		double x = e * Math.cos(yaw) - n * Math.sin(yaw);
		double forward = e * Math.sin(yaw) + n * Math.cos(yaw);
		double y = u * Math.cos(pitch) + forward * Math.sin(pitch);
		return new Point2D.Double(width / 2.0 + panX + scale * x, height / 2.0 + panY - scale * y);
	}

	private static double up(GroundPoint p) {
		return Double.isFinite(p.altitude()) ? Math.max(0, p.altitude()) : 0;
	}

	@Override
	protected void paintComponent(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		width = getWidth();
		height = getHeight();
		g2.setColor(WorkspaceStyle.color(Keys.CANVAS));
		g2.fillRect(0, 0, width, height);

		// Fit the whole scene: a box around the pad, every path and the field, kept steady while turning
		double minE = -50, maxE = 50, minN = -50, maxN = 50, top = 50;
		for (List<GroundPoint> path : allPaths()) {
			for (GroundPoint p : path) {
				minE = Math.min(minE, p.east());
				maxE = Math.max(maxE, p.east());
				minN = Math.min(minN, p.north());
				maxN = Math.max(maxN, p.north());
				top = Math.max(top, up(p));
			}
		}
		for (LandingPoint p : landings) {
			minE = Math.min(minE, p.east());
			maxE = Math.max(maxE, p.east());
			minN = Math.min(minN, p.north());
			maxN = Math.max(maxN, p.north());
		}
		centerE = (minE + maxE) / 2;
		centerN = (minN + maxN) / 2;
		centerU = top / 2;
		double radius = Math.sqrt(Math.pow(maxE - minE, 2) + Math.pow(maxN - minN, 2) + top * top) / 2;
		scale = zoom * 0.92 * Math.min(width, height) / (2 * radius);
		double reach = Math.max(Math.max(Math.abs(minE), Math.abs(maxE)), Math.max(Math.abs(minN), Math.abs(maxN)));

		boolean imagery = paintGround(g2, reach);
		paintGrid(g2, reach);
		paintField(g2);
		paintShadows(g2);
		paintLandings(g2);
		paintPaths(g2);
		paintPad(g2, top);
		paintCompass(g2);

		g2.setFont(WorkspaceStyle.mono(9.5f));
		FontMetrics fm = g2.getFontMetrics();
		g2.setColor(WorkspaceStyle.color(Keys.MUTED));
		if (imagery) {
			g2.drawString(trans.get("Site.imagery.credit"), px(10), px(8) + fm.getAscent());
		}
		String hint = trans.get("Site.3d.hint");
		int hw = fm.stringWidth(hint);
		g2.setColor(withAlpha(WorkspaceStyle.color(Keys.PANEL), 220));
		g2.fillRoundRect(px(6), height - px(10) - fm.getAscent() - px(4), hw + px(8), fm.getHeight() + px(6), px(4), px(4));
		g2.setColor(WorkspaceStyle.color(Keys.MUTED));
		g2.drawString(hint, px(10), height - px(10));
		if (allPaths().isEmpty() && !empty.isEmpty()) {
			g2.setFont(WorkspaceStyle.ui(13));
			fm = g2.getFontMetrics();
			int tw = Math.min(fm.stringWidth(empty), width - px(40));
			int bx = (width - tw) / 2 - px(12), by = px(40);
			g2.setColor(WorkspaceStyle.color(Keys.PANEL));
			g2.fillRoundRect(bx, by, tw + px(24), fm.getHeight() + px(14), px(6), px(6));
			g2.setColor(WorkspaceStyle.color(Keys.INK2));
			g2.drawString(empty, bx + px(12), by + px(7) + fm.getAscent());
		}
		g2.dispose();
	}

	private List<List<GroundPoint>> allPaths() {
		List<List<GroundPoint>> all = new java.util.ArrayList<>(runs);
		if (!nominal.isEmpty()) {
			all.add(nominal);
		}
		return all;
	}

	/** The aerial image on the ground plane, or a plain ground when there is none. Returns whether it drew imagery. */
	private boolean paintGround(Graphics2D g2, double reach) {
		double half = Math.max(256, Math.pow(2, Math.ceil(Math.log(reach * 1.4) / Math.log(2))));
		BufferedImage image = Double.isFinite(latitude) && SiteImagery.covers(latitude, longitude)
				? SiteImagery.get(latitude, longitude, half, this::repaint) : null;
		Path2D ground = quad(-half, -half, half, half);
		if (image == null) {
			g2.setColor(WorkspaceStyle.color(Keys.PANEL));
			g2.fill(ground);
			return false;
		}
		Point2D.Double origin = project(-half, half, 0);
		Point2D.Double right = project(half, half, 0);
		Point2D.Double down = project(-half, -half, 0);
		double size = image.getWidth();
		AffineTransform toScreen = new AffineTransform((right.x - origin.x) / size, (right.y - origin.y) / size,
				(down.x - origin.x) / image.getHeight(), (down.y - origin.y) / image.getHeight(), origin.x, origin.y);
		Graphics2D g = (Graphics2D) g2.create();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(image, toScreen, null);
		Color canvas = WorkspaceStyle.color(Keys.CANVAS);
		g.setColor(new Color(canvas.getRed(), canvas.getGreen(), canvas.getBlue(), 60));
		g.fill(ground);
		g.dispose();
		return true;
	}

	private Path2D quad(double minE, double minN, double maxE, double maxN) {
		Path2D path = new Path2D.Double();
		Point2D.Double a = project(minE, minN, 0), b = project(maxE, minN, 0), c = project(maxE, maxN, 0),
				d = project(minE, maxN, 0);
		path.moveTo(a.x, a.y);
		path.lineTo(b.x, b.y);
		path.lineTo(c.x, c.y);
		path.lineTo(d.x, d.y);
		path.closePath();
		return path;
	}

	private void paintGrid(Graphics2D g2, double reach) {
		double step = DispersionView.niceStep(reach / 3);
		double extent = Math.ceil(reach * 1.2 / step) * step;
		g2.setColor(withAlpha(WorkspaceStyle.color(Keys.PANEL), 120));
		g2.setStroke(new BasicStroke(1f));
		for (double v = -extent; v <= extent + 1e-6; v += step) {
			line(g2, project(v, -extent, 0), project(v, extent, 0));
			line(g2, project(-extent, v, 0), project(extent, v, 0));
		}
	}

	private void paintField(Graphics2D g2) {
		if (field.size() < 3) {
			return;
		}
		Path2D path = new Path2D.Double();
		for (int i = 0; i < field.size(); i++) {
			Point2D.Double p = project(field.get(i).east(), field.get(i).north(), 0);
			if (i == 0) {
				path.moveTo(p.x, p.y);
			} else {
				path.lineTo(p.x, p.y);
			}
		}
		path.closePath();
		g2.setColor(WorkspaceStyle.color(Keys.WARN));
		g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[] { 6, 4 }, 0));
		g2.draw(path);
	}

	/** Each path's shadow straight below it, which shows where over the ground the rocket is. */
	private void paintShadows(Graphics2D g2) {
		g2.setStroke(new BasicStroke(1f));
		g2.setColor(withAlpha(WorkspaceStyle.color(Keys.INK), runs.size() > 50 ? 14 : 30));
		for (List<GroundPoint> path : runs) {
			g2.draw(path(path, true));
		}
	}

	private void paintLandings(Graphics2D g2) {
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		int r = px(2);
		for (LandingPoint p : landings) {
			Point2D.Double s = project(p.east(), p.north(), 0);
			g2.fillOval((int) s.x - r, (int) s.y - r, 2 * r, 2 * r);
		}
	}

	private void paintPaths(Graphics2D g2) {
		Color accent = WorkspaceStyle.color(Keys.ACCENT);
		int alpha = (int) Math.max(28, Math.min(160, 4000.0 / Math.max(1, runs.size())));
		g2.setColor(withAlpha(accent, alpha));
		g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		for (List<GroundPoint> path : runs) {
			g2.draw(path(path, false));
		}
		if (nominal.isEmpty()) {
			return;
		}
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g2.draw(path(nominal, false));
		GroundPoint apogee = nominal.stream().max(java.util.Comparator.comparingDouble(DispersionView3D::up))
				.orElse(null);
		if (apogee != null && up(apogee) > 0) {
			Point2D.Double s = project(apogee.east(), apogee.north(), up(apogee));
			int r = px(4);
			g2.fillOval((int) s.x - r, (int) s.y - r, 2 * r, 2 * r);
			Unit unit = UnitGroup.UNITS_DISTANCE.getDefaultUnit();
			label(g2, String.format(trans.get("Site.3d.apogee"), unit.toStringUnit(up(apogee))), s.x + px(8), s.y);
		}
	}

	private Path2D path(List<GroundPoint> points, boolean onGround) {
		Path2D path = new Path2D.Double();
		boolean first = true;
		for (GroundPoint p : points) {
			Point2D.Double s = project(p.east(), p.north(), onGround ? 0 : up(p));
			if (first) {
				path.moveTo(s.x, s.y);
				first = false;
			} else {
				path.lineTo(s.x, s.y);
			}
		}
		return path;
	}

	/** The pad, with a height scale standing on it up to the highest apogee. */
	private void paintPad(Graphics2D g2, double top) {
		Point2D.Double pad = project(0, 0, 0);
		Unit unit = UnitGroup.UNITS_DISTANCE.getDefaultUnit();
		double step = DispersionView.niceStep(unit.toUnit(top) / 4);
		g2.setColor(WorkspaceStyle.color(Keys.INK2));
		g2.setStroke(new BasicStroke(1f));
		double highest = Math.floor(unit.toUnit(top) / step) * step;
		line(g2, pad, project(0, 0, unit.fromUnit(highest)));
		g2.setFont(WorkspaceStyle.mono(9.5f));
		for (double v = step; v <= highest + 1e-9; v += step) {
			Point2D.Double s = project(0, 0, unit.fromUnit(v));
			line(g2, new Point2D.Double(s.x - px(3), s.y), new Point2D.Double(s.x + px(3), s.y));
			g2.drawString(unit.toStringUnit(unit.fromUnit(v)), (float) s.x + px(6), (float) s.y + px(3));
		}
		int r = px(5);
		g2.setColor(WorkspaceStyle.color(Keys.PANEL));
		g2.fillOval((int) pad.x - r, (int) pad.y - r, 2 * r, 2 * r);
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setStroke(new BasicStroke(2f));
		g2.drawOval((int) pad.x - r, (int) pad.y - r, 2 * r, 2 * r);
	}

	/** An arrow on the ground showing north, in the top right corner. */
	private void paintCompass(Graphics2D g2) {
		double dx = -Math.sin(yaw) * Math.sin(pitch), dy = Math.cos(yaw) * Math.sin(pitch);
		double ex = Math.cos(yaw), ey = Math.sin(yaw) * Math.sin(pitch);
		double cx = width - px(34), cy = px(36), len = px(16);
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setStroke(new BasicStroke(1.6f));
		double nx = cx + dx * len, ny = cy - dy * len;
		line(g2, new Point2D.Double(cx - dx * len, cy + dy * len), new Point2D.Double(nx, ny));
		g2.setColor(WorkspaceStyle.color(Keys.MUTED));
		line(g2, new Point2D.Double(cx - ex * len * 0.6, cy + ey * len * 0.6),
				new Point2D.Double(cx + ex * len * 0.6, cy - ey * len * 0.6));
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setFont(WorkspaceStyle.ui(11, WorkspaceStyle.Weight.BOLD));
		FontMetrics fm = g2.getFontMetrics();
		String n = trans.get("Site.north");
		double lx = cx + dx * (len + px(9)), ly = cy - dy * (len + px(9));
		g2.drawString(n, (float) (lx - fm.stringWidth(n) / 2.0), (float) (ly + fm.getAscent() / 2.0 - 1));
	}

	private void label(Graphics2D g2, String text, double x, double y) {
		g2.setFont(WorkspaceStyle.mono(10.5f));
		FontMetrics fm = g2.getFontMetrics();
		int w = fm.stringWidth(text) + px(10), h = fm.getHeight() + px(4);
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.fillRoundRect((int) x, (int) (y - h / 2.0), w, h, px(4), px(4));
		g2.setColor(WorkspaceStyle.color(Keys.PANEL));
		g2.drawString(text, (float) x + px(5), (float) (y - h / 2.0 + px(2) + fm.getAscent()));
	}

	private static void line(Graphics2D g2, Point2D.Double a, Point2D.Double b) {
		g2.draw(new java.awt.geom.Line2D.Double(a, b));
	}

	private static Color withAlpha(Color c, int alpha) {
		return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, alpha)));
	}
}
