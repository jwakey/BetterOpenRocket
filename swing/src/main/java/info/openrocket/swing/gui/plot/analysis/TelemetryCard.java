package info.openrocket.swing.gui.plot.analysis;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Locale;

import javax.swing.JPanel;

import info.openrocket.swing.gui.theme.WorkspaceStyle;

/**
 * One figure of a played-back flight: its name, its value now with a fixed number of decimals, and a sparkline of
 * the last few seconds of flight with the part flown so far drawn in the accent colour and a dot at the moment shown.
 */
final class TelemetryCard extends JPanel {
	/** Most points kept for the sparkline: plenty for its width */
	private static final int POINTS = 1500;
	/** How many seconds of flight the sparkline shows */
	private static final double WINDOW = 20;

	private final String name;
	private final double[] times;
	private final double[] values;
	private final double low;
	private final double high;
	private String value = "";
	private String unit = "";
	private double time = Double.NaN;

	/**
	 * @param name   the figure's name
	 * @param times  the recorded times, in seconds
	 * @param series the recorded values, at those times, in SI units
	 */
	TelemetryCard(String name, List<Double> times, List<Double> series) {
		this.name = name;
		int count = times == null || series == null ? 0 : Math.min(times.size(), series.size());
		int stride = Math.max(1, (count + POINTS - 1) / POINTS);
		int kept = count == 0 ? 0 : (count - 1) / stride + 1;
		this.times = new double[kept];
		this.values = new double[kept];
		double min = Double.POSITIVE_INFINITY;
		double max = Double.NEGATIVE_INFINITY;
		for (int i = 0, k = 0; k < kept; i += stride, k++) {
			this.times[k] = times.get(i);
			this.values[k] = series.get(i);
			if (Double.isFinite(this.values[k])) {
				min = Math.min(min, this.values[k]);
				max = Math.max(max, this.values[k]);
			}
		}
		low = Double.isFinite(min) ? min : 0;
		high = Double.isFinite(max) && max > low ? max : low + 1;
		setOpaque(false);
		getAccessibleContext().setAccessibleName(name);
	}

	/** Shows the value, already formatted, and its unit at the time, in seconds. */
	void show(String value, String unit, double time) {
		this.value = value;
		this.unit = unit;
		this.time = time;
		getAccessibleContext().setAccessibleDescription(value + " " + unit);
		repaint();
	}

	@Override
	public Dimension getPreferredSize() {
		return new Dimension(WorkspaceStyle.px(120), WorkspaceStyle.px(72));
	}

	@Override
	public Dimension getMinimumSize() {
		return new Dimension(WorkspaceStyle.px(90), WorkspaceStyle.px(72));
	}

	@Override
	protected void paintComponent(Graphics graphics) {
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			int w = getWidth();
			int h = getHeight();
			int arc = WorkspaceStyle.px(8);
			g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.SECTION));
			g.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);
			g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.LINE));
			g.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);

			int pad = WorkspaceStyle.px(9);
			g.setFont(WorkspaceStyle.capsFont(9.5f));
			FontMetrics caps = g.getFontMetrics();
			g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
			int y = pad + caps.getAscent();
			g.drawString(name.toUpperCase(Locale.ROOT), pad, y);

			g.setFont(WorkspaceStyle.mono(15, WorkspaceStyle.Weight.BOLD));
			FontMetrics number = g.getFontMetrics();
			y += WorkspaceStyle.px(4) + number.getAscent();
			g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.INK));
			g.drawString(value, pad, y);
			if (!unit.isEmpty()) {
				int x = pad + number.stringWidth(value) + WorkspaceStyle.px(3);
				g.setFont(WorkspaceStyle.mono(10.5f));
				g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
				g.drawString(unit, x, y);
			}

			int top = y + WorkspaceStyle.px(6);
			int bottom = h - pad;
			if (bottom - top >= WorkspaceStyle.px(8) && times.length > 1) {
				paintSparkline(g, pad, top, w - 2 * pad, bottom - top);
			}
		} finally {
			g.dispose();
		}
	}

	private void paintSparkline(Graphics2D g, int x, int y, int w, int h) {
		// A window that follows the moment shown, so the part of the flight being watched has room
		double first = times[0];
		double last = times[times.length - 1];
		double span = Math.max(1e-9, Math.min(WINDOW, last - first));
		double now = Double.isFinite(time) ? time : first;
		double start = Math.max(first, Math.min(now - 0.75 * span, last - span));
		Path2D.Double all = new Path2D.Double();
		Path2D.Double flown = new Path2D.Double();
		boolean open = false;
		boolean openFlown = false;
		double dotX = Double.NaN;
		double dotY = Double.NaN;
		for (int i = 0; i < times.length; i++) {
			if (!Double.isFinite(values[i])) {
				open = false;
				openFlown = false;
				continue;
			}
			if (times[i] < start - 1 || times[i] > start + span + 1) {
				open = false;
				openFlown = false;
				continue;
			}
			double px = x + (times[i] - start) / span * w;
			double py = y + h - (values[i] - low) / (high - low) * h;
			if (open) all.lineTo(px, py);
			else all.moveTo(px, py);
			open = true;
			if (times[i] <= time) {
				if (openFlown) flown.lineTo(px, py);
				else flown.moveTo(px, py);
				openFlown = true;
				dotX = px;
				dotY = py;
			}
		}
		Color accent = WorkspaceStyle.color(WorkspaceStyle.Keys.ACCENT);
		g.clipRect(x, y - WorkspaceStyle.px(4), w + WorkspaceStyle.px(4), h + WorkspaceStyle.px(8));
		g.setStroke(new BasicStroke(WorkspaceStyle.px(1.2f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.FAINT));
		g.draw(all);
		g.setStroke(new BasicStroke(WorkspaceStyle.px(1.6f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(accent);
		g.draw(flown);
		if (Double.isFinite(dotX)) {
			int r = WorkspaceStyle.px(3);
			g.fillOval((int) Math.round(dotX) - r, (int) Math.round(dotY) - r, 2 * r, 2 * r);
		}
	}
}
