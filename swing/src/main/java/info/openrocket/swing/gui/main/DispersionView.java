package info.openrocket.swing.gui.main;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;

import javax.swing.JComponent;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.simulation.montecarlo.DispersionStatistics;
import info.openrocket.core.simulation.montecarlo.LandingPoint;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * A map of where the flights of a landing dispersion analysis come down: the pad, range rings, the drawn field,
 * every landing, the 1, 2 and 3 sigma ellipses with the mean, north, and the wind.
 */
class DispersionView extends JComponent {
	private static final Translator trans = Application.getTranslator();

	private List<LandingPoint> points = List.of();
	private DispersionStatistics statistics;
	private List<RecoveryFieldBoundary.Vertex> field = List.of();
	private double windSpeed = Double.NaN;
	private double windFrom = Double.NaN;
	private String empty = "";
	/** The pad's position in degrees, for the aerial imagery; NaN for none */
	private double latitude = Double.NaN;
	private double longitude = Double.NaN;

	DispersionView() {
		setPreferredSize(new Dimension(px(600), px(480)));
		setMinimumSize(new Dimension(px(200), px(200)));
	}

	/** Splits text into lines no wider than the given width, breaking between words. */
	private static List<String> wrap(String text, FontMetrics fm, int width) {
		List<String> lines = new java.util.ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			if (line.length() > 0 && fm.stringWidth(line + " " + word) > width) {
				lines.add(line.toString());
				line.setLength(0);
			}
			if (line.length() > 0) {
				line.append(' ');
			}
			line.append(word);
		}
		if (line.length() > 0) {
			lines.add(line.toString());
		}
		return lines;
	}

	/** Shows landings, or an empty map with a message when there are none. */
	void setLandings(List<LandingPoint> points, List<RecoveryFieldBoundary.Vertex> field, String empty) {
		this.points = List.copyOf(points);
		this.statistics = points.isEmpty() ? null : DispersionStatistics.from(points);
		this.field = List.copyOf(field);
		this.empty = empty;
		repaint();
	}

	/** Sets the pad's position, in degrees, to show the aerial imagery around it. */
	void setSite(double latitude, double longitude) {
		if (latitude != this.latitude || longitude != this.longitude) {
			this.latitude = latitude;
			this.longitude = longitude;
			repaint();
		}
	}

	/** Sets the wind shown in the corner: its speed and the bearing it comes from, in radians. */
	void setWind(double speed, double from) {
		this.windSpeed = speed;
		this.windFrom = from;
		repaint();
	}

	/**
	 * Draws the imagery around the pad, if it is loaded, and starts loading it otherwise. The image is a square of a
	 * power of two metres across that covers the whole map, so zooming a little does not fetch a new one.
	 */
	private boolean paintImagery(Graphics2D g2, int w, int h, double scale, double cx, double cy) {
		if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || !SiteImagery.covers(latitude, longitude)) {
			return false;
		}
		double reach = Math.max(Math.max(Math.abs(cx), Math.abs(w - cx)), Math.max(Math.abs(cy), Math.abs(h - cy)))
				/ scale;
		double half = Math.max(128, Math.pow(2, Math.ceil(Math.log(reach) / Math.log(2))));
		java.awt.image.BufferedImage image = SiteImagery.get(latitude, longitude, half, this::repaint);
		if (image == null) {
			return false;
		}
		Graphics2D g = (Graphics2D) g2.create();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		int x = (int) Math.round(cx - half * scale);
		int y = (int) Math.round(cy - half * scale);
		int size = (int) Math.round(2 * half * scale);
		g.drawImage(image, x, y, size, size, null);
		java.awt.Color canvas = WorkspaceStyle.color(Keys.CANVAS);
		g.setColor(new java.awt.Color(canvas.getRed(), canvas.getGreen(), canvas.getBlue(), 80));
		g.fillRect(0, 0, w, h);
		g.dispose();
		return true;
	}

	/** Returns a round number of about the given size: 1, 2 or 5 times a power of ten. */
	static double niceStep(double rough) {
		if (!(rough > 0) || !Double.isFinite(rough)) {
			return 1;
		}
		double power = Math.pow(10, Math.floor(Math.log10(rough)));
		double fraction = rough / power;
		double nice = fraction < 1.5 ? 1 : fraction < 3.5 ? 2 : fraction < 7.5 ? 5 : 10;
		return nice * power;
	}

	@Override
	protected void paintComponent(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		int w = getWidth(), h = getHeight();
		RoundRectangle2D frame = new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, px(6), px(6));
		g2.setColor(WorkspaceStyle.color(Keys.CANVAS));
		g2.fill(frame);
		g2.setClip(frame);

		// Extent: the pad, every landing, the 3 sigma ellipse and the field
		double minE = 0, maxE = 0, minN = 0, maxN = 0;
		for (LandingPoint p : points) {
			minE = Math.min(minE, p.east());
			maxE = Math.max(maxE, p.east());
			minN = Math.min(minN, p.north());
			maxN = Math.max(maxN, p.north());
		}
		if (statistics != null) {
			var e3 = statistics.getEllipse(3);
			minE = Math.min(minE, e3.centerEast() - e3.semiMajor());
			maxE = Math.max(maxE, e3.centerEast() + e3.semiMajor());
			minN = Math.min(minN, e3.centerNorth() - e3.semiMajor());
			maxN = Math.max(maxN, e3.centerNorth() + e3.semiMajor());
		}
		for (var v : field) {
			minE = Math.min(minE, v.east());
			maxE = Math.max(maxE, v.east());
			minN = Math.min(minN, v.north());
			maxN = Math.max(maxN, v.north());
		}
		// With aerial imagery, show at least the field around the pad rather than a blurry close-up
		boolean aerial = Double.isFinite(latitude) && Double.isFinite(longitude)
				&& SiteImagery.covers(latitude, longitude);
		double span = Math.max(Math.max(maxE - minE, maxN - minN), aerial ? 400 : 100);
		double scale = Math.min(w, h) / (span * 1.15);
		double cx = w / 2.0 - (minE + maxE) / 2 * scale;
		double cy = h / 2.0 + (minN + maxN) / 2 * scale;
		AffineTransform world = new AffineTransform(scale, 0, 0, -scale, cx, cy);

		// Aerial imagery under everything, faded so the grid and landings stay readable
		boolean imagery = paintImagery(g2, w, h, scale, cx, cy);

		// Grid
		double grid = niceStep(span / 6);
		g2.setColor(WorkspaceStyle.color(Keys.GRID));
		g2.setStroke(new BasicStroke(1f));
		double left = -cx / scale, right = (w - cx) / scale, top = cy / scale, bottom = (cy - h) / scale;
		for (double e = Math.floor(left / grid) * grid; e <= right; e += grid) {
			int x = (int) Math.round(cx + e * scale);
			g2.drawLine(x, 0, x, h);
		}
		for (double n = Math.floor(bottom / grid) * grid; n <= top; n += grid) {
			int y = (int) Math.round(cy - n * scale);
			g2.drawLine(0, y, w, y);
		}

		Font mono = WorkspaceStyle.mono(10.5f);
		Font label = WorkspaceStyle.ui(11.5f);
		Color faint = WorkspaceStyle.color(Keys.FAINT);

		// Range rings around the pad
		double ring = niceStep(span / 2.5);
		g2.setFont(mono);
		g2.setStroke(dashed(1f, 3, 4));
		for (int i = 1; i <= 2; i++) {
			double r = ring * i * scale;
			g2.setColor(faint);
			g2.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
			String text = UnitGroup.UNITS_DISTANCE.toStringUnit(ring * i);
			int tw = g2.getFontMetrics().stringWidth(text);
			g2.setColor(WorkspaceStyle.color(Keys.MUTED));
			g2.drawString(text, (int) (cx - tw / 2.0), (int) (cy - r - px(3)));
		}

		// Field
		if (field.size() >= 3) {
			Path2D outline = new Path2D.Double();
			outline.moveTo(field.get(0).east(), field.get(0).north());
			for (int i = 1; i < field.size(); i++) {
				outline.lineTo(field.get(i).east(), field.get(i).north());
			}
			outline.closePath();
			g2.setColor(WorkspaceStyle.color(Keys.GOOD));
			g2.setStroke(dashed(px(2), 8, 5));
			g2.draw(world.createTransformedShape(outline));
			var first = field.get(0);
			g2.setFont(label);
			g2.drawString(trans.get("Site.field"), (int) (cx + first.east() * scale) + px(6),
					(int) (cy - first.north() * scale) + px(14));
		}

		// Landings
		g2.setColor(withAlpha(WorkspaceStyle.color(Keys.MUTED), 170));
		double dot = px(4);
		for (LandingPoint p : points) {
			double x = cx + p.east() * scale, y = cy - p.north() * scale;
			g2.fill(new Ellipse2D.Double(x - dot / 2, y - dot / 2, dot, dot));
		}

		// Ellipses and mean
		if (statistics != null && statistics.getSampleCount() > 2) {
			Color accent = WorkspaceStyle.color(Keys.ACCENT);
			Stroke[] strokes = { new BasicStroke(px(2)), dashed(px(1.5f), 6, 4), dashed(px(1.2f), 2, 3) };
			// The number font has no Greek letters
			g2.setFont(WorkspaceStyle.ui(11, Weight.BOLD));
			for (int sigma = 1; sigma <= 3; sigma++) {
				var e = statistics.getEllipse(sigma);
				Ellipse2D shape = new Ellipse2D.Double(-e.semiMajor(), -e.semiMinor(), 2 * e.semiMajor(),
						2 * e.semiMinor());
				AffineTransform at = new AffineTransform(world);
				at.translate(e.centerEast(), e.centerNorth());
				at.rotate(e.angle());
				g2.setColor(accent);
				g2.setStroke(strokes[sigma - 1]);
				g2.draw(at.createTransformedShape(shape));
				// Label at the end of the major axis
				double lx = cx + (e.centerEast() + Math.cos(e.angle()) * e.semiMajor()) * scale;
				double ly = cy - (e.centerNorth() + Math.sin(e.angle()) * e.semiMajor()) * scale;
				g2.drawString(sigma + "\u03C3", (int) lx + px(4), (int) ly - px(4));
			}
			double mx = cx + statistics.getMeanEast() * scale, my = cy - statistics.getMeanNorth() * scale;
			g2.setColor(WorkspaceStyle.color(Keys.INK));
			g2.setStroke(new BasicStroke(px(1.5f)));
			int arm = px(8);
			g2.draw(new Line2D.Double(mx - arm, my, mx + arm, my));
			g2.draw(new Line2D.Double(mx, my - arm, mx, my + arm));
			String mean = String.format(trans.get("Site.mean"), offset(statistics.getMeanEast(), "Site.east", "Site.west"),
					offset(statistics.getMeanNorth(), "Site.north", "Site.south"));
			g2.setFont(mono);
			paintTag(g2, mean, (int) mx + px(10), (int) my + px(16));
		}

		// Pad
		double pad = px(12);
		g2.setColor(WorkspaceStyle.color(Keys.PANEL));
		g2.fill(new Ellipse2D.Double(cx - pad / 2, cy - pad / 2, pad, pad));
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setStroke(new BasicStroke(px(3)));
		g2.draw(new Ellipse2D.Double(cx - pad / 2, cy - pad / 2, pad, pad));
		g2.setFont(WorkspaceStyle.ui(12.5f, Weight.BOLD));
		String padText = trans.get("Site.pad");
		g2.drawString(padText, (int) (cx - g2.getFontMetrics().stringWidth(padText) / 2.0), (int) (cy + pad + px(14)));

		g2.setClip(null);
		paintNorth(g2, w);
		paintWind(g2, h);
		g2.setFont(mono);
		g2.setColor(WorkspaceStyle.color(Keys.MUTED));
		String gridText = String.format(trans.get("Site.grid"), UnitGroup.UNITS_DISTANCE.toStringUnit(grid));
		FontMetrics fm = g2.getFontMetrics();
		g2.drawString(gridText, w - fm.stringWidth(gridText) - px(12), h - px(10));

		if (imagery) {
			g2.setFont(WorkspaceStyle.mono(9));
			g2.setColor(WorkspaceStyle.color(Keys.MUTED));
			g2.drawString(trans.get("Site.imagery.credit"), px(10), px(8) + g2.getFontMetrics().getAscent());
		}

		if (points.isEmpty() && !empty.isEmpty()) {
			g2.setFont(WorkspaceStyle.ui(13));
			fm = g2.getFontMetrics();
			// Wrapped onto as many lines as the map's width needs
			List<String> lines = wrap(empty, fm, Math.max(px(80), w - px(72)));
			int tw = 0;
			for (String line : lines) {
				tw = Math.max(tw, fm.stringWidth(line));
			}
			int th = lines.size() * fm.getHeight();
			int bx = (w - tw) / 2 - px(12), by = h / 2 - px(32) - th;
			g2.setColor(WorkspaceStyle.color(Keys.PANEL));
			g2.fill(new RoundRectangle2D.Double(bx, by, tw + px(24), th + px(16), px(6), px(6)));
			g2.setColor(WorkspaceStyle.color(Keys.INK2));
			for (int i = 0; i < lines.size(); i++) {
				String line = lines.get(i);
				g2.drawString(line, (w - fm.stringWidth(line)) / 2, by + px(8) + fm.getAscent() + i * fm.getHeight());
			}
		}
		g2.setColor(WorkspaceStyle.color(Keys.LINE));
		g2.setStroke(new BasicStroke(1f));
		g2.draw(frame);
		g2.dispose();
	}

	private static String offset(double meters, String positive, String negative) {
		return UnitGroup.UNITS_DISTANCE.toStringUnit(Math.abs(meters)) + " " + trans.get(meters >= 0 ? positive : negative);
	}

	private void paintTag(Graphics2D g2, String text, int x, int y) {
		FontMetrics fm = g2.getFontMetrics();
		int tw = fm.stringWidth(text);
		g2.setColor(withAlpha(WorkspaceStyle.color(Keys.PANEL), 220));
		g2.fill(new RoundRectangle2D.Double(x - px(3), y - fm.getAscent() - px(2), tw + px(6), fm.getHeight() + px(2),
				px(4), px(4)));
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.drawString(text, x, y);
	}

	private void paintNorth(Graphics2D g2, int w) {
		int x = w - px(46), y = px(26);
		Path2D arrow = new Path2D.Double();
		arrow.moveTo(x, y);
		arrow.lineTo(x - px(6), y + px(14));
		arrow.lineTo(x + px(6), y + px(14));
		arrow.closePath();
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.fill(arrow);
		g2.setFont(WorkspaceStyle.ui(12, Weight.BOLD));
		String n = trans.get("Site.northLetter");
		g2.drawString(n, x - g2.getFontMetrics().stringWidth(n) / 2, y + px(30));
	}

	private void paintWind(Graphics2D g2, int h) {
		if (!Double.isFinite(windSpeed) || !Double.isFinite(windFrom)) {
			return;
		}
		g2.setFont(WorkspaceStyle.mono(10.5f));
		FontMetrics fm = g2.getFontMetrics();
		String line1 = trans.get("Site.windFrom");
		String line2 = UnitGroup.UNITS_ANGLE.toStringUnit(windFrom) + ", " + UnitGroup.UNITS_WINDSPEED.toStringUnit(windSpeed);
		int textWidth = Math.max(fm.stringWidth(line1), fm.stringWidth(line2));
		int arrowBox = px(56);
		int bw = arrowBox + textWidth + px(20), bh = px(54);
		int bx = px(24), by = h - bh - px(48);
		g2.setColor(WorkspaceStyle.color(Keys.PANEL));
		RoundRectangle2D box = new RoundRectangle2D.Double(bx, by, bw, bh, px(6), px(6));
		g2.fill(box);
		g2.setColor(WorkspaceStyle.color(Keys.LINE));
		g2.setStroke(new BasicStroke(1f));
		g2.draw(box);
		// The arrow points downwind
		double acx = bx + arrowBox / 2.0 + px(4), acy = by + bh / 2.0, len = px(24);
		double dx = -Math.sin(windFrom), dy = Math.cos(windFrom);
		double x1 = acx - dx * len, y1 = acy - dy * len, x2 = acx + dx * len, y2 = acy + dy * len;
		g2.setColor(WorkspaceStyle.color(Keys.INK));
		g2.setStroke(new BasicStroke(px(2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g2.draw(new Line2D.Double(x1, y1, x2, y2));
		double head = px(7), angle = Math.atan2(y2 - y1, x2 - x1);
		g2.draw(new Line2D.Double(x2, y2, x2 - head * Math.cos(angle - 0.45), y2 - head * Math.sin(angle - 0.45)));
		g2.draw(new Line2D.Double(x2, y2, x2 - head * Math.cos(angle + 0.45), y2 - head * Math.sin(angle + 0.45)));
		g2.setColor(WorkspaceStyle.color(Keys.INK2));
		int tx = bx + arrowBox + px(8);
		g2.drawString(line1, tx, by + px(22));
		g2.drawString(line2, tx, by + px(38));
	}

	private static Stroke dashed(float width, float on, float off) {
		return new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f,
				new float[] { px(on), px(off) }, 0f);
	}

	private static Color withAlpha(Color c, int alpha) {
		return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
	}

	/** A histogram of one value over the runs, with the 5 to 95 percent band and the mean. */
	static class Histogram extends JComponent {
		private double[] values = new double[0];
		private UnitGroup units = UnitGroup.UNITS_DISTANCE;

		Histogram() {
			setPreferredSize(new Dimension(px(280), px(130)));
		}

		void setValues(double[] values, UnitGroup units) {
			this.values = values.clone();
			java.util.Arrays.sort(this.values);
			this.units = units;
			repaint();
		}

		static double quantile(double[] sorted, double p) {
			if (sorted.length == 0) {
				return Double.NaN;
			}
			double index = p * (sorted.length - 1);
			int lo = (int) Math.floor(index), hi = (int) Math.ceil(index);
			return sorted[lo] + (sorted[hi] - sorted[lo]) * (index - lo);
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			int w = getWidth(), h = getHeight();
			int bottom = h - px(18), top = px(14);
			g2.setFont(WorkspaceStyle.mono(8.5f));
			FontMetrics fm = g2.getFontMetrics();
			if (values.length < 2) {
				g2.setColor(WorkspaceStyle.color(Keys.FAINT));
				g2.drawLine(0, bottom, w, bottom);
				g2.dispose();
				return;
			}
			double min = values[0];
			double max = values[values.length - 1] > min ? values[values.length - 1] : min + 1;
			int bins = Math.max(8, Math.min(24, (int) Math.sqrt(values.length) + 4));
			int[] counts = new int[bins];
			for (double v : values) {
				counts[Math.min(bins - 1, (int) ((v - min) / (max - min) * bins))]++;
			}
			int peak = java.util.Arrays.stream(counts).max().orElse(1);
			double p5 = quantile(values, 0.05), p95 = quantile(values, 0.95);
			double mean = java.util.Arrays.stream(values).average().orElse(Double.NaN);
			int pad = px(4);
			double plotW = w - 2.0 * pad;
			java.util.function.DoubleUnaryOperator xOf = v -> pad + (v - min) / (max - min) * plotW;
			double maxValue = values[values.length - 1];
			// Band from P5 to P95
			g2.setColor(WorkspaceStyle.color(Keys.ACCENT_SOFT));
			g2.fill(new java.awt.geom.Rectangle2D.Double(xOf.applyAsDouble(p5), top, xOf.applyAsDouble(p95)
					- xOf.applyAsDouble(p5), bottom - top));
			g2.setColor(WorkspaceStyle.color(Keys.ACCENT));
			String p5Text = "p5 " + units.getDefaultUnit().toString(p5);
			String p95Text = "p95 " + units.getDefaultUnit().toString(p95);
			g2.drawString(p5Text, (int) xOf.applyAsDouble(p5) + px(2), top + fm.getAscent() + px(1));
			g2.drawString(p95Text, (int) xOf.applyAsDouble(p95) - fm.stringWidth(p95Text) - px(2),
					top + fm.getAscent() + px(1));
			// Bars
			double barW = plotW / bins;
			g2.setColor(WorkspaceStyle.color(Keys.INK2));
			int barTop = top + fm.getHeight() + px(2);
			for (int i = 0; i < bins; i++) {
				double bh = (bottom - barTop) * counts[i] / (double) peak;
				g2.fill(new java.awt.geom.Rectangle2D.Double(pad + i * barW + 1, bottom - bh, barW - 2, bh));
			}
			// Mean
			g2.setColor(WorkspaceStyle.color("OR.colors.cp"));
			g2.setStroke(new BasicStroke(px(1.5f)));
			g2.draw(new Line2D.Double(xOf.applyAsDouble(mean), top, xOf.applyAsDouble(mean), bottom));
			// Axis
			g2.setColor(WorkspaceStyle.color(Keys.FAINT));
			g2.setStroke(new BasicStroke(1f));
			g2.drawLine(0, bottom, w, bottom);
			g2.setColor(WorkspaceStyle.color(Keys.MUTED));
			int baseline = bottom + fm.getAscent() + px(3);
			String minText = units.getDefaultUnit().toString(min);
			String meanText = units.getDefaultUnit().toString(mean);
			String maxText = units.toStringUnit(maxValue);
			g2.drawString(minText, pad, baseline);
			g2.drawString(meanText, (int) (xOf.applyAsDouble(mean) - fm.stringWidth(meanText) / 2.0), baseline);
			g2.drawString(maxText, w - pad - fm.stringWidth(maxText), baseline);
			g2.dispose();
		}
	}
}
