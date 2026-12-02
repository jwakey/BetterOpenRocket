package info.openrocket.swing.gui.scalefigure;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.util.Set;
import java.util.function.Consumer;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.theme.WorkspaceStyle;

/**
 * Three lanes under the side view, on the drawing's station axis: mass per length, each part's normal force
 * coefficient slope (CNα) and each part's share of the drag, with the rocket's CG and CP as vertical lines.
 * The strip reads the drawing's current zoom and scroll position on every paint, so it stays aligned with it.
 */
class ContributionStrip extends JComponent {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	private static final int LANE_HEIGHT = 24;
	private static final int GAP = 3;
	private static final int SAMPLES = 240;

	private final RocketFigure figure;
	private ContributionData data = ContributionData.EMPTY;
	private Set<RocketComponent> selection = Set.of();
	private Consumer<RocketComponent> selectAction = component -> { };

	ContributionStrip(RocketFigure figure) {
		this.figure = figure;
		setOpaque(true);
		ToolTipManager.sharedInstance().registerComponent(this);
		addMouseListener(new java.awt.event.MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				ContributionData.Part part = partAt(e.getX(), e.getY());
				if (part != null) {
					selectAction.accept(part.component());
				}
			}
		});
	}

	/** Whether to draw in the look of the main window's workspace shell: grey bars, the selection in the accent */
	private boolean workspaceLook = false;

	void setWorkspaceLook(boolean workspaceLook) {
		this.workspaceLook = workspaceLook;
		if (workspaceLook) {
			setBackground(WorkspaceStyle.color(WorkspaceStyle.Keys.PANEL));
			setBorder(javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0,
					WorkspaceStyle.color(WorkspaceStyle.Keys.LINE)));
		}
		repaint();
	}

	void setData(ContributionData data) {
		this.data = data;
		repaint();
	}

	void setSelection(Set<RocketComponent> selection) {
		this.selection = selection;
		repaint();
	}

	/** Set what happens when the user clicks a part's bar. */
	void setSelectAction(Consumer<RocketComponent> action) {
		this.selectAction = action;
	}

	ContributionData getData() {
		return data;
	}

	@Override
	public Dimension getPreferredSize() {
		return new Dimension(100, 3 * LANE_HEIGHT + 4 * GAP);
	}

	/** Returns this strip's x coordinate for a station, following the drawing's zoom and scroll. */
	double stationToX(double station) {
		double figureX = figure.stationToFigureX(station);
		if (Double.isNaN(figureX) || !figure.isShowing() || !isShowing()) {
			return Double.NaN;
		}
		Point p = SwingUtilities.convertPoint(figure, (int) Math.round(figureX), 0, this);
		return p.x + (figureX - Math.round(figureX));
	}

	private double xToStation(int x) {
		double x0 = stationToX(0);
		double x1 = stationToX(1);
		if (Double.isNaN(x0) || Double.isNaN(x1) || x1 == x0) {
			return Double.NaN;
		}
		return (x - x0) / (x1 - x0);
	}

	@Override
	protected void paintComponent(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setColor(getBackground() != null ? getBackground() : UIManager.getColor("Panel.background"));
			g2.fillRect(0, 0, getWidth(), getHeight());
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

			// Only draw where the drawing's viewport shows the rocket, so the strip scrolls with it
			Rectangle clip = visibleFigureColumns();
			if (clip == null || data.parts.isEmpty()) {
				return;
			}
			g2.clipRect(clip.x, 0, clip.width, getHeight());

			Color text = UITheme.getColor(UITheme.Keys.TEXT);
			Color dim = UITheme.getColor(UITheme.Keys.TEXT_DIM);
			Color cgColor = UITheme.getColor(UITheme.Keys.CG);
			Color cpColor = UITheme.getColor(UITheme.Keys.CP);

			if (workspaceLook) {
				Color bars = WorkspaceStyle.color(WorkspaceStyle.Keys.FAINT);
				paintMass(g2, laneTop(0), bars);
				paintCna(g2, laneTop(1), bars, WorkspaceStyle.color(WorkspaceStyle.Keys.LINE));
				paintDrag(g2, laneTop(2), bars);
				Stroke dashed = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10,
						new float[] { 3, 3 }, 0);
				paintLine(g2, data.cg, cgColor, dashed, trans.get("ContributionStrip.CG"));
				paintLine(g2, data.cp, cpColor, dashed, trans.get("ContributionStrip.CP"));
				text = WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED);
			} else {
				paintMass(g2, laneTop(0), cgColor);
				paintCna(g2, laneTop(1), cpColor, dim);
				paintDrag(g2, laneTop(2), dim);

				paintLine(g2, data.cg, cgColor, new BasicStroke(1.5f), trans.get("ContributionStrip.CG"));
				paintLine(g2, data.cp, cpColor, new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
						10, new float[] { 5, 3 }, 0), trans.get("ContributionStrip.CP"));
			}

			// Lane names at the left edge of the visible drawing
			g2.setFont(workspaceLook ? WorkspaceStyle.capsFont(9.5f)
					: getFont().deriveFont(Font.PLAIN, getFont().getSize2D() - 1));
			FontMetrics metrics = g2.getFontMetrics();
			String[] names = { trans.get("ContributionStrip.Mass"), trans.get("ContributionStrip.CNa"),
					trans.get("ContributionStrip.Drag") };
			if (workspaceLook) {
				// Caps, except for symbols such as the alpha in CNa
				names[0] = names[0].toUpperCase(java.util.Locale.ROOT);
				names[2] = names[2].toUpperCase(java.util.Locale.ROOT);
			}
			Color background = getBackground() != null ? getBackground() : UIManager.getColor("Panel.background");
			for (int lane = 0; lane < names.length; lane++) {
				g2.setColor(withAlpha(background, 220));
				g2.fillRect(clip.x + 2, laneTop(lane), metrics.stringWidth(names[lane]) + 4, metrics.getHeight());
				g2.setColor(text);
				g2.drawString(names[lane], clip.x + 4, laneTop(lane) + metrics.getAscent());
			}
		} finally {
			g2.dispose();
		}
	}

	private int laneTop(int lane) {
		return GAP + lane * (LANE_HEIGHT + GAP);
	}

	private Rectangle visibleFigureColumns() {
		if (!(figure.getParent() instanceof javax.swing.JViewport viewport) || !figure.isShowing() || !isShowing()) {
			return null;
		}
		Rectangle view = viewport.getViewRect();
		Point left = SwingUtilities.convertPoint(figure, view.x, 0, this);
		return new Rectangle(left.x, 0, view.width, getHeight());
	}

	private void paintMass(Graphics2D g2, int top, Color color) {
		double[] density = data.massPerLength(SAMPLES);
		double max = 0;
		for (double d : density) {
			max = Math.max(max, d);
		}
		if (max <= 0) {
			return;
		}
		double step = (data.end - data.start) / SAMPLES;
		int bottom = top + LANE_HEIGHT;
		java.awt.geom.Path2D.Double area = new java.awt.geom.Path2D.Double();
		area.moveTo(stationToX(data.start), bottom);
		for (int i = 0; i < SAMPLES; i++) {
			double y = bottom - density[i] / max * (LANE_HEIGHT - 2);
			area.lineTo(stationToX(data.start + i * step), y);
			area.lineTo(stationToX(data.start + (i + 1) * step), y);
		}
		area.lineTo(stationToX(data.end), bottom);
		area.closePath();
		g2.setColor(withAlpha(color, workspaceLook ? 110 : 70));
		g2.fill(area);
		g2.setColor(color);
		g2.draw(area);
	}

	private void paintCna(Graphics2D g2, int top, Color color, Color baseline) {
		double max = 0;
		for (ContributionData.Part part : data.parts) {
			max = Math.max(max, Math.abs(part.cna()));
		}
		if (max <= 0) {
			return;
		}
		int middle = top + LANE_HEIGHT / 2;
		g2.setColor(baseline);
		g2.drawLine((int) stationToX(data.start), middle, (int) stationToX(data.end), middle);
		for (ContributionData.Part part : data.parts) {
			if (part.cna() == 0) {
				continue;
			}
			int height = (int) Math.max(1, Math.round(Math.abs(part.cna()) / max * (LANE_HEIGHT / 2 - 1)));
			int y = part.cna() > 0 ? middle - height : middle;
			paintBar(g2, part, y, height, color);
		}
	}

	private void paintDrag(Graphics2D g2, int top, Color color) {
		if (data.totalCd <= 0) {
			return;
		}
		double max = 0;
		for (ContributionData.Part part : data.parts) {
			max = Math.max(max, part.cd());
		}
		int bottom = top + LANE_HEIGHT;
		for (ContributionData.Part part : data.parts) {
			if (part.cd() <= 0) {
				continue;
			}
			int height = (int) Math.max(1, Math.round(part.cd() / max * (LANE_HEIGHT - 2)));
			paintBar(g2, part, bottom - height, height, color);
		}
	}

	private void paintBar(Graphics2D g2, ContributionData.Part part, int y, int height, Color color) {
		int x0 = (int) Math.round(stationToX(part.start()));
		int x1 = (int) Math.round(stationToX(part.end()));
		int width = Math.max(2, x1 - x0);
		boolean selected = selection.contains(part.component());
		if (workspaceLook && selected) {
			color = WorkspaceStyle.color(WorkspaceStyle.Keys.ACCENT);
		}
		g2.setColor(withAlpha(color, selected ? 200 : 110));
		g2.fillRect(x0, y, width, height);
		g2.setColor(color);
		Stroke old = g2.getStroke();
		g2.setStroke(new BasicStroke(selected ? 2f : 1f));
		g2.drawRect(x0, y, width, height);
		g2.setStroke(old);
	}

	private void paintLine(Graphics2D g2, double station, Color color, Stroke stroke, String label) {
		double x = stationToX(station);
		if (Double.isNaN(x)) {
			return;
		}
		Stroke old = g2.getStroke();
		g2.setColor(color);
		g2.setStroke(stroke);
		g2.drawLine((int) Math.round(x), 0, (int) Math.round(x), getHeight());
		g2.setStroke(old);
		g2.setFont(workspaceLook ? WorkspaceStyle.mono(9.5f, WorkspaceStyle.Weight.BOLD)
				: getFont().deriveFont(Font.BOLD, getFont().getSize2D() - 1));
		g2.drawString(label, (int) Math.round(x) + 3, getHeight() - 3);
	}

	private ContributionData.Part partAt(int x, int y) {
		double station = xToStation(x);
		if (Double.isNaN(station)) {
			return null;
		}
		int lane = (y - GAP) / (LANE_HEIGHT + GAP);
		ContributionData.Part best = null;
		for (ContributionData.Part part : data.partsAt(station)) {
			double weight = laneWeight(part, lane);
			if (weight > 0 && (best == null || weight > laneWeight(best, lane))) {
				best = part;
			}
		}
		return best;
	}

	/** How much of the lane's quantity a part has, used to pick the part under the mouse. */
	private static double laneWeight(ContributionData.Part part, int lane) {
		return switch (lane) {
			case 1 -> Math.abs(part.cna());
			case 2 -> part.cd();
			default -> part.mass() / Math.max(1e-9, part.length());
		};
	}

	@Override
	public String getToolTipText(MouseEvent event) {
		double station = xToStation(event.getX());
		if (Double.isNaN(station)) {
			return null;
		}
		StringBuilder html = new StringBuilder("<html>");
		html.append(String.format(trans.get("ContributionStrip.ttip.Station"),
				UnitGroup.UNITS_LENGTH.toStringUnit(station)));
		for (ContributionData.Part part : data.partsAt(station)) {
			html.append("<br><b>").append(escape(part.name())).append("</b>: ");
			html.append(String.format(trans.get("ContributionStrip.ttip.Part"),
					UnitGroup.UNITS_MASS.toStringUnit(part.mass()),
					share(part.mass(), data.totalMass),
					UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(part.cna()),
					share(Math.max(0, part.cd()), data.totalCd)));
		}
		return html.append("</html>").toString();
	}

	private static String share(double value, double total) {
		return total > 0 ? UnitGroup.UNITS_RELATIVE.toStringUnit(value / total) : "";
	}

	private static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static Color withAlpha(Color color, int alpha) {
		return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
	}
}
