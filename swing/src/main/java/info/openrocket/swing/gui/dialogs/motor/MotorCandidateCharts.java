package info.openrocket.swing.gui.dialogs.motor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.List;

import javax.swing.JComponent;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.ThrustCurveMotor;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/** The charts of the motor picker: the trade space of the candidates, and a thrust curve against the current one. */
final class MotorCandidateCharts {
	private static final Translator trans = Application.getTranslator();

	private MotorCandidateCharts() {
	}

	/** Returns a round step of about the given size: 1, 2 or 5 times a power of ten. */
	static double niceStep(double rough) {
		if (!(rough > 0) || !Double.isFinite(rough)) {
			return 1;
		}
		double power = Math.pow(10, Math.floor(Math.log10(rough)));
		double fraction = rough / power;
		return (fraction < 1.5 ? 1 : fraction < 3.5 ? 2 : fraction < 7.5 ? 5 : 10) * power;
	}

	private static Graphics2D smooth(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		return g2;
	}

	private static void ticks(Graphics2D g2, double min, double max, boolean horizontal, int from, int to, int at,
			UnitGroup units) {
		g2.setFont(WorkspaceStyle.mono(8.5f));
		FontMetrics fm = g2.getFontMetrics();
		g2.setColor(WorkspaceStyle.color(Keys.MUTED));
		double step = niceStep((units.getDefaultUnit().toUnit(max) - units.getDefaultUnit().toUnit(min)) / 4);
		double first = Math.ceil(units.getDefaultUnit().toUnit(min) / step) * step;
		for (double shown = first; shown <= units.getDefaultUnit().toUnit(max) + 1e-9; shown += step) {
			double value = units.getDefaultUnit().fromUnit(shown);
			double f = (value - min) / (max - min);
			String text = units.getDefaultUnit().toString(value);
			if (horizontal) {
				int x = (int) (from + f * (to - from));
				g2.drawString(text, x - fm.stringWidth(text) / 2, at + fm.getAscent() + px(3));
			} else {
				int y = (int) (from - f * (from - to));
				g2.drawString(text, at - fm.stringWidth(text) - px(4), y + fm.getAscent() / 2);
			}
		}
	}

	/** One point of the trade space */
	record Point(String label, double apogee, double railExit, boolean current, boolean selected, boolean broken) {}

	/** Apogee against rail exit speed for every candidate, with the rail exit limit as a line. */
	static final class TradeSpace extends JComponent {
		private List<Point> points = List.of();
		private double railLimit;

		TradeSpace() {
			setPreferredSize(new Dimension(px(420), px(200)));
		}

		void setPoints(List<Point> points, double railLimit) {
			this.points = List.copyOf(points);
			this.railLimit = railLimit;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = smooth(g);
			int left = px(40), right = getWidth() - px(16), top = px(10), bottom = getHeight() - px(22);
			g2.setColor(WorkspaceStyle.color(Keys.FAINT));
			g2.drawLine(left, top, left, bottom);
			g2.drawLine(left, bottom, right, bottom);
			if (points.isEmpty()) {
				g2.dispose();
				return;
			}
			double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (Point p : points) {
				minX = Math.min(minX, p.apogee);
				maxX = Math.max(maxX, p.apogee);
				minY = Math.min(minY, p.railExit);
				maxY = Math.max(maxY, p.railExit);
			}
			if (railLimit > 0) {
				minY = Math.min(minY, railLimit);
				maxY = Math.max(maxY, railLimit);
			}
			double padX = Math.max((maxX - minX) * 0.1, 10), padY = Math.max((maxY - minY) * 0.15, 1);
			minX -= padX;
			maxX += padX;
			minY -= padY;
			maxY += padY;
			ticks(g2, minX, maxX, true, left, right, bottom, UnitGroup.UNITS_DISTANCE);
			ticks(g2, minY, maxY, false, bottom, top, left, UnitGroup.UNITS_VELOCITY);
			double sx = (right - left) / (maxX - minX), sy = (bottom - top) / (maxY - minY);
			double fx = minX, fy = minY;
			if (railLimit > 0) {
				int y = (int) (bottom - (railLimit - fy) * sy);
				g2.setColor(WorkspaceStyle.color(Keys.BAD));
				g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
						new float[] { px(4), px(3) }, 0f));
				g2.drawLine(left, y, right, y);
				g2.setFont(WorkspaceStyle.ui(9));
				String text = String.format(trans.get("MotorPicker.railLimit"),
						UnitGroup.UNITS_VELOCITY.toStringUnit(railLimit));
				g2.drawString(text, right - g2.getFontMetrics().stringWidth(text), y + g2.getFontMetrics().getAscent() + px(1));
			}
			g2.setStroke(new BasicStroke(px(1.5f)));
			g2.setFont(WorkspaceStyle.mono(9));
			FontMetrics fm = g2.getFontMetrics();
			double r = px(4);
			// Label the current and previewed motors first, then any others that have room
			List<Point> order = new java.util.ArrayList<>(points);
			order.sort(java.util.Comparator.comparingInt((Point p) -> p.current || p.selected ? 0 : 1));
			List<java.awt.Rectangle> taken = new java.util.ArrayList<>();
			if (railLimit > 0) {
				int y = (int) (bottom - (railLimit - fy) * sy);
				taken.add(new java.awt.Rectangle(right - px(150), y, px(150), px(14)));
			}
			for (Point p : order) {
				double x = left + (p.apogee - fx) * sx, y = bottom - (p.railExit - fy) * sy;
				taken.add(new java.awt.Rectangle((int) (x - r), (int) (y - r), (int) (2 * r), (int) (2 * r)));
			}
			java.util.Set<Point> labelled = new java.util.HashSet<>();
			for (Point p : order) {
				double x = left + (p.apogee - fx) * sx, y = bottom - (p.railExit - fy) * sy;
				java.awt.Rectangle box = labelBox(p, x, y, r, fm, right);
				if (p.current || p.selected || taken.stream().noneMatch(box::intersects)) {
					taken.add(box);
					labelled.add(p);
				}
			}
			for (Point p : order) {
				double x = left + (p.apogee - fx) * sx, y = bottom - (p.railExit - fy) * sy;
				Color color = p.selected ? WorkspaceStyle.color(Keys.ACCENT)
						: p.broken ? WorkspaceStyle.color(Keys.WARN) : WorkspaceStyle.color(Keys.INK);
				g2.setColor(color);
				Ellipse2D dot = new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r);
				if (p.current) {
					g2.setColor(WorkspaceStyle.color(Keys.PANEL));
					g2.fill(dot);
					g2.setColor(color);
					g2.draw(dot);
				} else if (p.broken) {
					Path2D triangle = new Path2D.Double();
					triangle.moveTo(x, y - r - 1);
					triangle.lineTo(x - r - 1, y + r);
					triangle.lineTo(x + r + 1, y + r);
					triangle.closePath();
					g2.fill(triangle);
				} else {
					g2.fill(dot);
				}
				if (labelled.contains(p)) {
					java.awt.Rectangle box = labelBox(p, x, y, r, fm, right);
					g2.drawString(labelOf(p), box.x, box.y + box.height);
				}
			}
			g2.dispose();
		}
	}

	private static String labelOf(Point p) {
		return p.current ? String.format(trans.get("MotorPicker.currentTag"), p.label) : p.label;
	}

	/** Where a point's label goes: right of the dot, or left of it near the right edge */
	private static java.awt.Rectangle labelBox(Point p, double x, double y, double r, FontMetrics fm, int right) {
		int w = fm.stringWidth(labelOf(p));
		int lx = (int) (x + r + px(3));
		if (lx + w > right) {
			lx = (int) (x - r - px(3) - w);
		}
		return new java.awt.Rectangle(lx, (int) (y - fm.getAscent() / 2.0), w, fm.getAscent());
	}

	/** The thrust curve of the selected motor against the current one */
	static final class ThrustCurve extends JComponent {
		private ThrustCurveMotor selected;
		private ThrustCurveMotor current;

		ThrustCurve() {
			setPreferredSize(new Dimension(px(360), px(200)));
		}

		void setMotors(ThrustCurveMotor selected, ThrustCurveMotor current) {
			this.selected = selected;
			this.current = current;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = smooth(g);
			int left = px(36), right = getWidth() - px(12), top = px(10), bottom = getHeight() - px(22);
			g2.setColor(WorkspaceStyle.color(Keys.FAINT));
			g2.drawLine(left, top, left, bottom);
			g2.drawLine(left, bottom, right, bottom);
			double maxT = 0, maxF = 0;
			for (ThrustCurveMotor m : new ThrustCurveMotor[] { selected, current }) {
				if (m == null) {
					continue;
				}
				double[] t = m.getTimePoints(), f = m.getThrustPoints();
				maxT = Math.max(maxT, t[t.length - 1]);
				for (double v : f) {
					maxF = Math.max(maxF, v);
				}
			}
			if (maxT <= 0 || maxF <= 0) {
				g2.dispose();
				return;
			}
			maxT *= 1.08;
			maxF *= 1.15;
			ticks(g2, 0, maxT, true, left, right, bottom, UnitGroup.UNITS_SHORT_TIME);
			ticks(g2, 0, maxF, false, bottom, top, left, UnitGroup.UNITS_FORCE);
			g2.setFont(WorkspaceStyle.mono(8.5f));
			paintCurve(g2, current, WorkspaceStyle.color(Keys.INK), left, right, top, bottom, maxT, maxF);
			if (selected != current) {
				paintCurve(g2, selected, WorkspaceStyle.color(Keys.ACCENT), left, right, top, bottom, maxT, maxF);
			}
			g2.dispose();
		}

		private static void paintCurve(Graphics2D g2, ThrustCurveMotor motor, Color color, int left, int right, int top,
				int bottom, double maxT, double maxF) {
			if (motor == null) {
				return;
			}
			double[] t = motor.getTimePoints(), f = motor.getThrustPoints();
			Path2D path = new Path2D.Double();
			double peakX = left, peakY = bottom;
			for (int i = 0; i < t.length; i++) {
				double x = left + t[i] / maxT * (right - left), y = bottom - f[i] / maxF * (bottom - top);
				if (i == 0) {
					path.moveTo(x, y);
				} else {
					path.lineTo(x, y);
				}
				if (y < peakY) {
					peakX = x;
					peakY = y;
				}
			}
			g2.setColor(color);
			g2.setStroke(new BasicStroke(px(1.5f)));
			g2.draw(path);
			String label = motor.getDesignation() + " " + Math.round(motor.getTotalImpulseEstimate()) + " "
					+ trans.get("MotorPicker.ns");
			g2.drawString(label, (float) Math.min(peakX + px(6), right - g2.getFontMetrics().stringWidth(label)),
					(float) peakY - px(4));
		}
	}
}
