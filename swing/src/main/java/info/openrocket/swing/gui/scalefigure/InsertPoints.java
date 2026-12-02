package info.openrocket.swing.gui.scalefigure;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.Bulkhead;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.SymmetricComponent;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.CoordinateIF;
import info.openrocket.swing.gui.figureelements.FigureElement;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.main.ComponentIcons;

/**
 * "+" marks above the joints between body parts in the side and top views. Clicking one offers the parts that can
 * be inserted there: a body tube or transition between the two parts, or a bulkhead at the end of the part before.
 */
final class InsertPoints implements FigureElement {
	private static final Translator trans = Application.getTranslator();

	/** Radius of a mark, in pixels */
	private static final int RADIUS = 6;
	/** Gap between the body and a mark, in pixels */
	private static final int GAP = 10;

	/**
	 * A place where body parts meet, or the aft end of the last body part of a stage.
	 *
	 * @param stage		the stage the parts are in
	 * @param index		the child index a new body part gets in the stage
	 * @param before	the body part that ends here
	 * @param station	the axial position of the joint, in the drawing's model coordinates
	 * @param radius	the larger radius of the two parts at the joint
	 */
	record Joint(AxialStage stage, int index, RocketComponent before, double station, double radius, boolean stageEnd) { }

	/** A part type that can be inserted at a joint. */
	record Choice(Class<? extends RocketComponent> type, Supplier<RocketComponent> create) { }

	private final RocketFigure figure;
	private final OpenRocketDocument document;
	private final Consumer<RocketComponent> select;
	private Supplier<Boolean> hidden = () -> false;
	private Joint hovered = null;

	/**
	 * @param select	selects a newly inserted part
	 */
	InsertPoints(RocketFigure figure, OpenRocketDocument document, Consumer<RocketComponent> select) {
		this.figure = figure;
		this.document = document;
		this.select = select;
	}

	/** Hide the marks while this returns true, such as during a drag. */
	void setHidden(Supplier<Boolean> hidden) {
		this.hidden = hidden;
	}

	/** Returns the joints of the body parts of every active axial stage, front to back. */
	static List<Joint> joints(Rocket rocket) {
		List<Joint> joints = new ArrayList<>();
		for (RocketComponent child : rocket.getChildren()) {
			if (!(child instanceof AxialStage stage) || !rocket.getSelectedConfiguration().isStageActive(
					stage.getStageNumber())) {
				continue;
			}
			List<RocketComponent> body = new ArrayList<>();
			for (RocketComponent c : stage.getChildren()) {
				if (c instanceof SymmetricComponent) {
					body.add(c);
				}
			}
			for (int i = 0; i < body.size(); i++) {
				RocketComponent part = body.get(i);
				CoordinateIF[] locations = part.getComponentLocations();
				if (locations.length == 0) {
					continue;
				}
				double radius = ((SymmetricComponent) part).getAftRadius();
				if (i + 1 < body.size()) {
					radius = Math.max(radius, ((SymmetricComponent) body.get(i + 1)).getForeRadius());
				}
				joints.add(new Joint(stage, stage.getChildPosition(part) + 1, part,
						locations[0].getX() + part.getLength(), radius, i == body.size() - 1));
			}
		}
		return joints;
	}

	/** Returns the part types that fit at a joint. */
	static List<Choice> choicesAt(Joint joint) {
		List<Choice> choices = new ArrayList<>();
		if (joint.stage().isCompatible(BodyTube.class)) {
			choices.add(new Choice(BodyTube.class, BodyTube::new));
		}
		if (joint.stage().isCompatible(Transition.class)) {
			choices.add(new Choice(Transition.class, Transition::new));
		}
		if (joint.before().isCompatible(Bulkhead.class)) {
			choices.add(new Choice(Bulkhead.class, Bulkhead::new));
		}
		return choices;
	}

	/** Insert a part at a joint as one undoable edit, and return it. */
	static RocketComponent insert(OpenRocketDocument document, Joint joint, Choice choice) {
		RocketComponent part = choice.create().get();
		document.addUndoPosition(String.format(trans.get("InsertPoints.Undo"), part.getComponentName()));
		if (part instanceof Bulkhead) {
			// At the aft end of the part before the joint
			part.setAxialMethod(AxialMethod.BOTTOM);
			part.setAxialOffset(0);
			joint.before().addChild(part);
		} else {
			joint.stage().addChild(part, Math.min(joint.index(), joint.stage().getChildCount()));
		}
		return part;
	}

	private boolean isShown() {
		RocketPanel.VIEW_TYPE view = figure.getCurrentViewType();
		return (view == RocketPanel.VIEW_TYPE.SideView || view == RocketPanel.VIEW_TYPE.TopView) && !hidden.get();
	}

	/** Returns where a joint's mark is drawn, in figure pixels, or null before the drawing is painted. */
	Point2D markPosition(Joint joint) {
		if (joint.stageEnd()) {
			Point2D end = figure.modelToFigure(new Point2D.Double(joint.station(), 0));
			return end == null ? null : new Point2D.Double(end.getX() + GAP + RADIUS, end.getY());
		}
		Point2D top = figure.modelToFigure(new Point2D.Double(joint.station(), joint.radius()));
		Point2D bottom = figure.modelToFigure(new Point2D.Double(joint.station(), -joint.radius()));
		if (top == null || bottom == null) {
			return null;
		}
		return new Point2D.Double(top.getX(), Math.min(top.getY(), bottom.getY()) - GAP - RADIUS);
	}

	/** Returns the joint whose mark is at a point of the figure, or null. */
	Joint jointAt(int x, int y) {
		if (!isShown()) {
			return null;
		}
		for (Joint joint : joints(document.getRocket())) {
			Point2D p = markPosition(joint);
			if (p != null && p.distance(x, y) <= RADIUS + 2 && !choicesAt(joint).isEmpty()) {
				return joint;
			}
		}
		return null;
	}

	/** Note the mark under the mouse, to highlight it. Returns whether the highlight changed. */
	boolean hover(int x, int y) {
		Joint joint = jointAt(x, y);
		boolean changed = (joint == null) != (hovered == null)
				|| (joint != null && (joint.before() != hovered.before() || joint.index() != hovered.index()));
		hovered = joint;
		return changed;
	}

	/** Returns the menu of parts to insert at a joint. */
	JPopupMenu menuFor(Joint joint) {
		JPopupMenu menu = new JPopupMenu();
		JMenuItem title = new JMenuItem(trans.get("InsertPoints.Title"));
		title.setEnabled(false);
		menu.add(title);
		for (Choice choice : choicesAt(joint)) {
			RocketComponent sample = choice.create().get();
			JMenuItem item = new JMenuItem(sample.getComponentName(), ComponentIcons.getSmallIcon(choice.type()));
			item.addActionListener(e -> select.accept(insert(document, joint, choice)));
			menu.add(item);
		}
		return menu;
	}

	@Override
	public void paint(Graphics2D g2, double scale) {
		paint(g2, scale, null);
	}

	@Override
	public void paint(Graphics2D g2, double scale, Rectangle visible) {
		if (!isShown()) {
			return;
		}
		Graphics2D g = (Graphics2D) g2.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setStroke(new BasicStroke(1.2f));
			Color dim = UITheme.getColor(UITheme.Keys.TEXT_DIM);
			Color active = UITheme.getColor(UITheme.Keys.TEXT_SELECTION_BACKGROUND);
			Color background = UITheme.getColor(UITheme.Keys.BACKGROUND);
			for (Joint joint : joints(document.getRocket())) {
				Point2D p = markPosition(joint);
				if (p == null || choicesAt(joint).isEmpty()) {
					continue;
				}
				boolean isHovered = hovered != null && hovered.before() == joint.before();
				double x = p.getX();
				double y = p.getY();
				g.setColor(background);
				g.fill(new Ellipse2D.Double(x - RADIUS, y - RADIUS, 2 * RADIUS, 2 * RADIUS));
				g.setColor(isHovered ? active : dim);
				g.draw(new Ellipse2D.Double(x - RADIUS, y - RADIUS, 2 * RADIUS, 2 * RADIUS));
				g.draw(new Line2D.Double(x - RADIUS + 3, y, x + RADIUS - 3, y));
				g.draw(new Line2D.Double(x, y - RADIUS + 3, x, y + RADIUS - 3));
			}
		} finally {
			g.dispose();
		}
	}
}
