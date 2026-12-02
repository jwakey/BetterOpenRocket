package info.openrocket.swing.gui.scalefigure;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.startup.Application;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.SymmetricComponent;
import info.openrocket.core.unit.Unit;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.CoordinateIF;
import info.openrocket.swing.gui.figureelements.FigureElement;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;

/**
 * Annotations of the side and top views in the workspace look: the name of each body part under it, a station
 * axis below the rocket, and the main sizes of the selected part.
 */
final class DimensionsOverlay implements FigureElement {
	private static final Translator trans = Application.getTranslator();
	/** Gap between the body and the part names, in mockup pixels */
	private static final int LABEL_GAP = 12;
	/** Gap between the part names and the station axis, in mockup pixels */
	private static final int AXIS_GAP = 14;
	/** Distance of a dimension line from the part, in mockup pixels */
	private static final int DIMENSION_GAP = 16;
	/** Smallest spacing of station axis ticks, in pixels */
	private static final int MIN_TICK_SPACING = 70;

	private final RocketFigure figure;

	DimensionsOverlay(RocketFigure figure) {
		this.figure = figure;
	}

	@Override
	public void paint(Graphics2D g2, double scale) {
		paint(g2, scale, null);
	}

	@Override
	public void paint(Graphics2D g2, double scale, Rectangle visible) {
		RocketPanel.VIEW_TYPE view = figure.getCurrentViewType();
		if (view != RocketPanel.VIEW_TYPE.SideView && view != RocketPanel.VIEW_TYPE.TopView) {
			return;
		}
		List<RocketComponent> body = bodyParts();
		if (body.isEmpty()) {
			return;
		}
		Graphics2D g = (Graphics2D) g2.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			double maxRadius = 0;
			double start = Double.POSITIVE_INFINITY;
			double end = Double.NEGATIVE_INFINITY;
			for (RocketComponent c : body) {
				CoordinateIF[] locations = c.getComponentLocations();
				SymmetricComponent sc = (SymmetricComponent) c;
				maxRadius = Math.max(maxRadius, Math.max(sc.getForeRadius(), sc.getAftRadius()));
				start = Math.min(start, locations[0].getX());
				end = Math.max(end, locations[0].getX() + c.getLength());
			}
			Point2D bottomLeft = figure.modelToFigure(new Point2D.Double(start, -maxRadius));
			Point2D topLeft = figure.modelToFigure(new Point2D.Double(start, maxRadius));
			if (bottomLeft == null || topLeft == null) {
				return;
			}
			double bodyBottom = Math.max(bottomLeft.getY(), topLeft.getY());

			Font labelFont = WorkspaceStyle.ui(11);
			g.setFont(labelFont);
			FontMetrics fm = g.getFontMetrics();
			double labelY = bodyBottom + WorkspaceStyle.px(LABEL_GAP) + fm.getAscent();
			g.setColor(WorkspaceStyle.color(Keys.MUTED));
			for (RocketComponent c : body) {
				CoordinateIF[] locations = c.getComponentLocations();
				Point2D from = figure.modelToFigure(new Point2D.Double(locations[0].getX(), 0));
				Point2D to = figure.modelToFigure(new Point2D.Double(locations[0].getX() + c.getLength(), 0));
				double width = Math.abs(to.getX() - from.getX());
				String name = fit(c.getName(), fm, width - WorkspaceStyle.px(6));
				if (name.isEmpty()) {
					continue;
				}
				double middle = (from.getX() + to.getX()) / 2;
				g.drawString(name, (float) (middle - fm.stringWidth(name) / 2.0), (float) labelY);
			}

			drawAxis(g, start, end, labelY + WorkspaceStyle.px(AXIS_GAP));
			drawSelected(g, bodyBottom);
		} finally {
			g.dispose();
		}
	}

	/** Returns the body parts of the active axial stages, front to back. */
	private List<RocketComponent> bodyParts() {
		List<RocketComponent> parts = new ArrayList<>();
		RocketComponent[] selection = figure.getSelection();
		Rocket rocket = selection.length > 0 ? selection[0].getRocket() : null;
		if (rocket == null) {
			rocket = figure.getRocketForOverlays();
		}
		if (rocket == null) {
			return parts;
		}
		FlightConfiguration config = rocket.getSelectedConfiguration();
		for (RocketComponent child : rocket.getChildren()) {
			if (!(child instanceof AxialStage stage) || !config.isStageActive(stage.getStageNumber())) {
				continue;
			}
			for (RocketComponent c : stage.getChildren()) {
				if (c instanceof SymmetricComponent && c.getComponentLocations().length > 0 && c.isVisible()) {
					parts.add(c);
				}
			}
		}
		return parts;
	}

	/** Draws the station axis: a line under the rocket with ticks at round numbers of the length unit. */
	private void drawAxis(Graphics2D g, double start, double end, double y) {
		Point2D a = figure.modelToFigure(new Point2D.Double(start, 0));
		Point2D b = figure.modelToFigure(new Point2D.Double(end, 0));
		double pixelsPerMeter = Math.abs(b.getX() - a.getX()) / Math.max(end - start, 1e-9);
		if (!(pixelsPerMeter > 0)) {
			return;
		}
		Unit unit = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		double step = niceStep(unit, MIN_TICK_SPACING / pixelsPerMeter);
		g.setColor(WorkspaceStyle.color(Keys.FAINT));
		g.setStroke(new BasicStroke(1f));
		g.draw(new Line2D.Double(a.getX(), y, b.getX(), y));
		g.setFont(WorkspaceStyle.mono(10));
		FontMetrics fm = g.getFontMetrics();
		double first = Math.ceil(unit.toUnit(start) / unit.toUnit(step)) * step;
		for (double station = first; station <= end + 1e-9; station += step) {
			Point2D p = figure.modelToFigure(new Point2D.Double(station, 0));
			g.draw(new Line2D.Double(p.getX(), y - 3, p.getX(), y + 3));
			String text = unit.toString(station);
			g.drawString(text, (float) (p.getX() - fm.stringWidth(text) / 2.0), (float) (y + 4 + fm.getAscent()));
		}
		String unitText = unit.getUnit();
		g.drawString(unitText, (float) (b.getX() + WorkspaceStyle.px(6)), (float) (y + 4 + fm.getAscent()));
	}

	/**
	 * Returns a step between axis ticks of 1, 2 or 5 times a power of ten in the length unit, at least the given
	 * length.
	 */
	static double niceStep(Unit unit, double minimum) {
		double inUnit = unit.toUnit(minimum);
		double power = Math.pow(10, Math.floor(Math.log10(inUnit)));
		for (double factor : new double[] { 1, 2, 5, 10 }) {
			if (factor * power >= inUnit) {
				return unit.fromUnit(factor * power);
			}
		}
		return unit.fromUnit(10 * power);
	}

	/** Draws the length of the selected body part above it, or the root chord and height of a fin set. */
	private void drawSelected(Graphics2D g, double bodyBottom) {
		RocketComponent[] selection = figure.getSelection();
		if (selection.length != 1) {
			return;
		}
		RocketComponent c = selection[0];
		CoordinateIF[] locations = c.getComponentLocations();
		if (locations.length == 0) {
			return;
		}
		Unit unit = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		g.setStroke(new BasicStroke(1f));
		g.setFont(WorkspaceStyle.mono(11));
		if (c instanceof SymmetricComponent sc) {
			double x0 = locations[0].getX();
			double radius = Math.max(sc.getForeRadius(), sc.getAftRadius());
			Point2D from = figure.modelToFigure(new Point2D.Double(x0, radius));
			Point2D to = figure.modelToFigure(new Point2D.Double(x0 + c.getLength(), radius));
			double y = Math.min(from.getY(), to.getY()) - WorkspaceStyle.px(DIMENSION_GAP);
			horizontal(g, from.getX(), to.getX(), y, unit.toStringUnit(c.getLength()));
			Point2D top = figure.modelToFigure(new Point2D.Double(x0 + c.getLength(), radius));
			Point2D bottom = figure.modelToFigure(new Point2D.Double(x0 + c.getLength(), -radius));
			vertical(g, top.getX() + WorkspaceStyle.px(DIMENSION_GAP), top.getY(), bottom.getY(),
					"⌀ " + unit.toStringUnit(2 * radius));
		} else if (c instanceof FinSet fins) {
			double x0 = locations[0].getX();
			double root = fins.getLength();
			double bodyRadius = fins.getBodyRadius();
			double span = fins.getSpan();
			Point2D rootFrom = figure.modelToFigure(new Point2D.Double(x0, -bodyRadius));
			Point2D rootTo = figure.modelToFigure(new Point2D.Double(x0 + root, -bodyRadius));
			double y = Math.max(bodyBottom, Math.max(rootFrom.getY(), rootTo.getY())) + WorkspaceStyle.px(4);
			Point2D tip = figure.modelToFigure(new Point2D.Double(x0 + root, bodyRadius + span));
			Point2D base = figure.modelToFigure(new Point2D.Double(x0 + root, bodyRadius));
			vertical(g, Math.max(tip.getX(), rootTo.getX()) + WorkspaceStyle.px(DIMENSION_GAP), tip.getY(),
					base.getY(), unit.toStringUnit(span));
			double above = Math.min(tip.getY(), base.getY()) - WorkspaceStyle.px(DIMENSION_GAP);
			horizontal(g, rootFrom.getX(), rootTo.getX(), above,
					String.format(trans.get("Dimensions.root"), unit.toStringUnit(root)));
		}
	}

	private void horizontal(Graphics2D g, double x1, double x2, double y, String text) {
		g.setColor(WorkspaceStyle.color(Keys.INK2));
		g.draw(new Line2D.Double(x1, y, x2, y));
		g.draw(new Line2D.Double(x1, y - 4, x1, y + 4));
		g.draw(new Line2D.Double(x2, y - 4, x2, y + 4));
		FontMetrics fm = g.getFontMetrics();
		g.setColor(WorkspaceStyle.color(Keys.INK));
		g.drawString(text, (float) ((x1 + x2) / 2 - fm.stringWidth(text) / 2.0), (float) (y - 4));
	}

	private void vertical(Graphics2D g, double x, double y1, double y2, String text) {
		g.setColor(WorkspaceStyle.color(Keys.INK2));
		g.draw(new Line2D.Double(x, y1, x, y2));
		g.draw(new Line2D.Double(x - 4, y1, x + 4, y1));
		g.draw(new Line2D.Double(x - 4, y2, x + 4, y2));
		FontMetrics fm = g.getFontMetrics();
		g.setColor(WorkspaceStyle.color(Keys.INK));
		g.drawString(text, (float) (x + 6), (float) ((y1 + y2) / 2 + fm.getAscent() / 2.0 - 1));
	}

	/** Returns the text, shortened with an ellipsis to fit the width, or empty if not even that fits. */
	static String fit(String text, FontMetrics fm, double width) {
		if (fm.stringWidth(text) <= width) {
			return text;
		}
		String ellipsis = "…";
		for (int n = text.length() - 1; n > 2; n--) {
			String shorter = text.substring(0, n).strip() + ellipsis;
			if (fm.stringWidth(shorter) <= width) {
				return shorter;
			}
		}
		return "";
	}
}
