package info.openrocket.swing.gui.scalefigure;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.EllipticalFinSet;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.rocketcomponent.InstanceContext;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.Unit;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.Coordinate;
import info.openrocket.core.util.CoordinateIF;
import info.openrocket.core.util.Transformation;
import info.openrocket.swing.gui.figureelements.FigureElement;
import info.openrocket.swing.gui.scalefigure.caliper.CaliperManager;
import info.openrocket.swing.gui.scalefigure.caliper.snap.CaliperSnapRegistry;
import info.openrocket.swing.gui.scalefigure.caliper.snap.CaliperSnapTarget;
import info.openrocket.swing.gui.theme.UITheme;

/**
 * Handles on the part selected in the side or top view. Dragging a handle changes one dimension of the part by
 * exactly the distance dragged, and dragging the part itself moves it along the rocket, each drag being one undoable
 * edit. While dragging, a dashed outline keeps the shape from before the drag and a label shows the new value.
 * <p>
 * Which way a handle moves when its value grows depends on how the part is placed (for example, a longer root
 * chord moves the leading edge of fins measured from the bottom of their tube). Rather than encoding those rules,
 * each handle's movement per meter of its value is measured once on a copy of the rocket.
 */
final class ShapeHandles implements FigureElement {
	private static final Translator trans = Application.getTranslator();

	/** Half the drawn size of a handle, in pixels */
	private static final int HALF = 4;
	/** How close the mouse must be to a handle to grab it, in pixels */
	private static final int REACH = 7;
	/** How far the mouse must move before a press becomes a drag, in pixels */
	private static final int THRESHOLD = 3;
	/** Handles that move less than this much per meter of their value cannot follow the mouse */
	private static final double MIN_SLOPE = 0.05;
	/** Size of the change used to measure how a handle moves, in meters */
	private static final double PROBE = 0.001;
	/** How close an edge must come to a guide to snap to it, in pixels */
	private static final double SNAP = 6;

	enum Axis { X, Y }

	/** Where a handle sits on a part, given the transformation of one of the part's instances in the drawing. */
	interface Locator {
		CoordinateIF locate(RocketComponent component, Transformation transform);
	}

	/**
	 * A handle that a kind of part offers.
	 *
	 * @param property	the bean property it changes, such as "Height"
	 * @param label		l10n key of the property's name
	 * @param axis		the drawing axis along which it moves
	 * @param factor	the shown value per unit of the property, such as 2 for a radius shown as a diameter
	 * @param locator	where it sits
	 */
	record Handle(String property, String label, Axis axis, double factor, Locator locator) { }

	/**
	 * A handle on the selected part with its measured movement.
	 *
	 * @param slope	movement of the handle along its axis in the drawing, in meters per meter of the property
	 */
	record Placed(Handle handle, double slope) { }

	/**
	 * A line an edge can snap to: an edge or point of another part, along the drag's axis.
	 *
	 * @param value	position along the drag's axis, in the drawing's model coordinates
	 * @param name	name of the part it belongs to
	 */
	record Guide(double value, String name) { }

	private static final class Drag {
		final Placed placed;
		final double startValue;
		final Point2D.Double pressModel;
		final Point pressFigure;
		final AffineTransform toModel;
		/** Rounding step of dragged values, in the length unit shown */
		final double step;
		final double metersPerPixel;
		final List<Shape> before;
		/** Where the edges that can snap are at the start, along the drag's axis */
		final List<Double> edges;
		final List<Guide> guides;
		final double startStability;
		final double startApogee;
		double value;
		Guide snapped = null;
		boolean started = false;

		Drag(Placed placed, double startValue, Point2D.Double pressModel, Point pressFigure, AffineTransform toModel,
				List<Shape> before, List<Double> edges, List<Guide> guides, double startStability, double startApogee) {
			this.placed = placed;
			this.startValue = startValue;
			this.value = startValue;
			this.pressModel = pressModel;
			this.pressFigure = pressFigure;
			this.toModel = toModel;
			this.metersPerPixel = Math.hypot(toModel.getScaleX(), toModel.getShearY());
			this.step = stepFor(metersPerPixel);
			this.before = before;
			this.edges = edges;
			this.guides = guides;
			this.startStability = startStability;
			this.startApogee = startApogee;
		}
	}

	private record Point(int x, int y) { }

	private final RocketFigure figure;
	private final OpenRocketDocument document;
	private RocketComponent component = null;
	private List<Placed> placed = List.of();
	private Placed move = null;
	private int instance = 0;
	private Object measuredFor = null;
	private Drag drag = null;
	private double stability = Double.NaN;
	private double apogee = Double.NaN;

	ShapeHandles(RocketFigure figure, OpenRocketDocument document) {
		this.figure = figure;
		this.document = document;
	}

	/** Show handles for this part, or none for null. */
	void setComponent(RocketComponent component) {
		if (component == this.component) {
			return;
		}
		this.component = component;
		this.measuredFor = null;
		this.placed = List.of();
		this.move = null;
	}

	RocketComponent getComponent() {
		return component;
	}

	/** Set the current static margin, in calibers, shown while dragging. */
	void setStability(double stability) {
		this.stability = stability;
	}

	void setApogee(double apogee) {
		this.apogee = apogee;
	}

	/** Returns the handles a kind of part offers, before checking which can follow the mouse. */
	static List<Handle> handlesFor(RocketComponent c) {
		List<Handle> list = new ArrayList<>();
		if (c instanceof TrapezoidFinSet) {
			Class<TrapezoidFinSet> t = TrapezoidFinSet.class;
			list.add(new Handle("Height", "Sensitivity.dim.Height", Axis.Y, 1, fin(t, f ->
					new Coordinate(f.getSweep() + f.getTipChord() / 2, f.getHeight(), 0))));
			list.add(new Handle("Sweep", "Sensitivity.dim.Sweep", Axis.X, 1, fin(t, f ->
					new Coordinate(f.getSweep(), f.getHeight(), 0))));
			list.add(new Handle("TipChord", "Sensitivity.dim.TipChord", Axis.X, 1, fin(t, f ->
					new Coordinate(f.getSweep() + f.getTipChord(), f.getHeight(), 0))));
			list.add(new Handle("RootChord", "Sensitivity.dim.RootChord", Axis.X, 1, fin(t, f ->
					new Coordinate(f.getRootChord(), 0, 0))));
			list.add(new Handle("RootChord", "Sensitivity.dim.RootChord", Axis.X, 1, fin(t, f -> Coordinate.ZERO)));
		} else if (c instanceof EllipticalFinSet) {
			Class<EllipticalFinSet> e = EllipticalFinSet.class;
			list.add(new Handle("Height", "Sensitivity.dim.Height", Axis.Y, 1, fin(e, f ->
					new Coordinate(f.getLength() / 2, f.getHeight(), 0))));
			list.add(new Handle("Length", "Sensitivity.dim.RootChord", Axis.X, 1, fin(e, f ->
					new Coordinate(f.getLength(), 0, 0))));
			list.add(new Handle("Length", "Sensitivity.dim.RootChord", Axis.X, 1, fin(e, f -> Coordinate.ZERO)));
		} else if (c instanceof Transition) {
			list.add(new Handle("Length", "Sensitivity.dim.Length", Axis.X, 1, (t, p) -> p.transform(
					new Coordinate(t.getLength(), ((Transition) t).getAftRadius(), 0))));
			list.add(new Handle("Length", "Sensitivity.dim.Length", Axis.X, 1, (t, p) -> p.transform(
					new Coordinate(0, ((Transition) t).getForeRadius(), 0))));
		} else if (c instanceof BodyTube) {
			list.add(new Handle("Length", "Sensitivity.dim.Length", Axis.X, 1, (t, p) -> p.transform(
					new Coordinate(t.getLength(), ((BodyTube) t).getOuterRadius(), 0))));
			list.add(new Handle("Length", "Sensitivity.dim.Length", Axis.X, 1, (t, p) -> p.transform(
					new Coordinate(0, ((BodyTube) t).getOuterRadius(), 0))));
			list.add(new Handle("OuterRadius", "Sensitivity.dim.Diameter", Axis.Y, 2, (t, p) -> p.transform(
					new Coordinate(t.getLength() / 2, ((BodyTube) t).getOuterRadius(), 0))));
		} else if (c instanceof InnerTube) {
			list.add(new Handle("Length", "Sensitivity.dim.Length", Axis.X, 1, (t, p) -> p.transform(
					new Coordinate(t.getLength(), ((InnerTube) t).getOuterRadius(), 0))));
		}
		return list;
	}

	/** The handle used when the part itself is dragged. */
	static Handle moveHandle(RocketComponent c) {
		Locator origin = c instanceof FinSet ? fin(FinSet.class, f -> Coordinate.ZERO)
				: (t, p) -> p.transform(Coordinate.ZERO);
		return new Handle("AxialOffset", "ShapeHandles.Position", Axis.X, 1, origin);
	}

	/** Fin points are in the fin's own plane, which the drawing also turns by the cant angle. */
	private static <T extends FinSet> Locator fin(Class<T> type, Function<T, CoordinateIF> point) {
		return (c, transform) -> transform.applyTransformation(((FinSet) c).getCantRotation())
				.transform(point.apply(type.cast(c)));
	}

	//// Measuring

	/** Measure the handles again if the design, the part, the view or its rotation changed. */
	private void measureIfNeeded() {
		if (component == null || drag != null) {
			return;
		}
		Rocket rocket = document.getRocket();
		if (component.getRoot() != rocket) {
			setComponent(null);
			return;
		}
		Object key = List.of(component.getID(), rocket.getModID(), rocket.getSelectedConfiguration().getId(),
				figure.getRotation(), figure.getCurrentViewType());
		if (Objects.equals(key, measuredFor)) {
			return;
		}
		measuredFor = key;
		placed = new ArrayList<>();
		move = null;
		if (!isEditableView()) {
			return;
		}
		List<Transformation> live = transformsOf(rocket, component);
		if (live.isEmpty()) {
			return;
		}
		List<Handle> handles = handlesFor(component);
		instance = mostVisibleInstance(handles.isEmpty() ? moveHandle(component) : handles.get(0), live);

		Rocket copy = rocket.copyWithOriginalID();
		copy.setSelectedConfiguration(rocket.getSelectedConfiguration().getId());
		RocketComponent part = copy.findComponent(component.getID());
		if (part == null) {
			return;
		}
		for (Handle handle : handles) {
			double slope = measure(copy, part, handle);
			if (Math.abs(slope) >= MIN_SLOPE) {
				placed.add(new Placed(handle, slope));
			}
		}
		double slope = measure(copy, part, moveHandle(component));
		if (Math.abs(slope) >= MIN_SLOPE) {
			move = new Placed(moveHandle(component), slope);
		}
	}

	private boolean isEditableView() {
		RocketPanel.VIEW_TYPE view = figure.getCurrentViewType();
		return view == RocketPanel.VIEW_TYPE.SideView || view == RocketPanel.VIEW_TYPE.TopView;
	}

	/** Returns how far a handle moves along its axis per meter of its value, measured on a copy of the rocket. */
	private double measure(Rocket copy, RocketComponent part, Handle handle) {
		double value = get(part, handle.property());
		if (Double.isNaN(value)) {
			return 0;
		}
		Point2D.Double before = locate(copy, part, handle);
		if (!set(part, handle.property(), value + PROBE)) {
			return 0;
		}
		double changed = get(part, handle.property()) - value;
		Point2D.Double after = locate(copy, part, handle);
		set(part, handle.property(), value);
		copy.getSelectedConfiguration().update();
		if (before == null || after == null || Math.abs(changed) < PROBE / 2) {
			return 0;
		}
		double moved = handle.axis() == Axis.X ? after.x - before.x : after.y - before.y;
		return moved / changed;
	}

	private Point2D.Double locate(Rocket rocket, RocketComponent part, Handle handle) {
		rocket.getSelectedConfiguration().update();
		List<Transformation> transforms = transformsOf(rocket, part);
		if (instance >= transforms.size()) {
			return null;
		}
		CoordinateIF p = handle.locator().locate(part, transforms.get(instance));
		return new Point2D.Double(p.getX(), p.getY());
	}

	private List<Transformation> transformsOf(Rocket rocket, RocketComponent part) {
		FlightConfiguration config = rocket.getSelectedConfiguration();
		List<InstanceContext> contexts = config.getActiveInstances().getInstanceContexts(part);
		List<Transformation> list = new ArrayList<>();
		if (contexts == null) {
			return list;
		}
		Transformation view = figure.getFigureTransformation();
		for (InstanceContext context : contexts) {
			list.add(view.applyTransformation(context.transform));
		}
		return list;
	}

	/** The instance drawn highest on the screen, which is the one usually seen side on. */
	private int mostVisibleInstance(Handle handle, List<Transformation> transforms) {
		int best = 0;
		double bestY = Double.POSITIVE_INFINITY;
		for (int i = 0; i < transforms.size(); i++) {
			CoordinateIF p = handle.locator().locate(component, transforms.get(i));
			Point2D f = figure.modelToFigure(new Point2D.Double(p.getX(), p.getY()));
			double y = f == null ? -p.getY() : f.getY();
			if (y < bestY) {
				bestY = y;
				best = i;
			}
		}
		return best;
	}

	/** Returns where a handle is drawn now, in figure pixels, or null if it is not drawn. */
	Point2D figurePosition(Placed p) {
		List<Transformation> transforms = transformsOf(document.getRocket(), component);
		if (instance >= transforms.size()) {
			return null;
		}
		CoordinateIF m = p.handle().locator().locate(component, transforms.get(instance));
		return figure.modelToFigure(new Point2D.Double(m.getX(), m.getY()));
	}

	//// Mouse

	/** Returns the handles shown for the selected part, for tests. */
	List<Placed> getPlaced() {
		measureIfNeeded();
		return placed;
	}

	/** Returns the handle used to move the selected part, or null if it cannot be moved by dragging. */
	Placed getMove() {
		measureIfNeeded();
		return move;
	}

	private Placed handleAt(int x, int y) {
		measureIfNeeded();
		Placed nearest = null;
		double best = REACH;
		for (Placed p : placed) {
			Point2D f = figurePosition(p);
			if (f != null) {
				double d = Math.max(Math.abs(f.getX() - x), Math.abs(f.getY() - y));
				if (d <= best) {
					best = d;
					nearest = p;
				}
			}
		}
		return nearest;
	}

	private boolean isOnPart(int x, int y) {
		RocketComponent[] under = figure.getComponentsByPoint(x, y);
		if (under == null) {
			return false;
		}
		for (RocketComponent c : under) {
			if (c == component) {
				return true;
			}
		}
		return false;
	}

	/** Returns the cursor to show at a point of the figure, or null when the handles do not need one. */
	Cursor cursorAt(int x, int y) {
		if (component == null || !isEditableView()) {
			return null;
		}
		Placed p = handleAt(x, y);
		if (p != null) {
			return Cursor.getPredefinedCursor(p.handle().axis() == Axis.X ? Cursor.E_RESIZE_CURSOR
					: Cursor.N_RESIZE_CURSOR);
		}
		if (move != null && isOnPart(x, y)) {
			return Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR);
		}
		return null;
	}

	/**
	 * Start dragging if the press is on a handle or on the selected part.
	 *
	 * @return whether the press belongs to the handles
	 */
	boolean press(int x, int y) {
		if (component == null || !isEditableView()) {
			return false;
		}
		Placed p = handleAt(x, y);
		if (p == null && move != null && isOnPart(x, y)) {
			p = move;
		}
		if (p == null) {
			return false;
		}
		AffineTransform toModel = figure.getFigureToModelTransform();
		if (toModel == null) {
			return false;
		}
		double value = get(component, p.handle().property());
		if (Double.isNaN(value)) {
			return false;
		}
		Point2D.Double pressModel = (Point2D.Double) toModel.transform(new Point2D.Double(x, y), new Point2D.Double());
		drag = new Drag(p, value, pressModel, new Point(x, y), toModel, figure.getDrawnShapes(component),
				edgesOf(p, toModel), guidesFor(p), stability, apogee);
		return true;
	}

	/** Returns where the edges that snap are at the start of a drag: the handle, or both ends of a moved part. */
	private List<Double> edgesOf(Placed p, AffineTransform toModel) {
		List<Double> edges = new ArrayList<>();
		Point2D f = figurePosition(p);
		if (f == null) {
			return edges;
		}
		Point2D m = toModel.transform(f, null);
		double at = p.handle().axis() == Axis.X ? m.getX() : m.getY();
		edges.add(at);
		if (p == move) {
			edges.add(at + component.getLength());
		}
		return edges;
	}

	/**
	 * Returns the guides a drag can snap to: the snap targets the calipers use, of every part the drag does not
	 * itself move or reshape.
	 */
	private List<Guide> guidesFor(Placed p) {
		List<Guide> guides = new ArrayList<>();
		CaliperManager.CaliperMode mode = p.handle().axis() == Axis.X ? CaliperManager.CaliperMode.VERTICAL
				: CaliperManager.CaliperMode.HORIZONTAL;
		RocketPanel.VIEW_TYPE view = figure.getCurrentViewType();
		Set<UUID> changing = changedBy(p.handle());
		CaliperSnapRegistry registry = CaliperSnapRegistry.getInstance();
		for (Map.Entry<RocketComponent, List<Transformation>> entry : figure.getComponentTransformations().entrySet()) {
			RocketComponent c = entry.getKey();
			if (changing.contains(c.getID())) {
				continue;
			}
			for (Transformation transform : entry.getValue()) {
				for (CaliperSnapTarget target : registry.getSnapTargets(c, view, mode, transform)) {
					if (target.isCompatibleWith(mode)) {
						guides.add(new Guide(target.getSnapValue(mode, view), c.getName()));
					}
				}
			}
		}
		return guides;
	}

	/** Returns the parts that move or change shape when a handle's value changes, found on a copy of the rocket. */
	private Set<UUID> changedBy(Handle handle) {
		Set<UUID> changed = new HashSet<>();
		changed.add(component.getID());
		Rocket copy = document.getRocket().copyWithOriginalID();
		copy.setSelectedConfiguration(document.getRocket().getSelectedConfiguration().getId());
		RocketComponent part = copy.findComponent(component.getID());
		double value = part == null ? Double.NaN : get(part, handle.property());
		if (Double.isNaN(value)) {
			return changed;
		}
		List<RocketComponent> all = new ArrayList<>();
		copy.iterator(false).forEachRemaining(all::add);
		List<String> before = new ArrayList<>();
		for (RocketComponent c : all) {
			before.add(shapeKey(c));
		}
		set(part, handle.property(), value + PROBE);
		for (int i = 0; i < all.size(); i++) {
			if (!before.get(i).equals(shapeKey(all.get(i)))) {
				changed.add(all.get(i).getID());
			}
		}
		return changed;
	}

	private static String shapeKey(RocketComponent c) {
		StringBuilder key = new StringBuilder();
		for (CoordinateIF location : c.getComponentLocations()) {
			key.append(location.getX()).append(',').append(location.getY()).append(',').append(location.getZ())
					.append(';');
		}
		key.append(c.getLength());
		if (c instanceof BodyTube tube) {
			key.append(',').append(tube.getOuterRadius());
		} else if (c instanceof Transition transition) {
			key.append(',').append(transition.getForeRadius()).append(',').append(transition.getAftRadius());
		}
		return key.toString();
	}

	boolean isDragging() {
		return drag != null;
	}

	/**
	 * Follow the mouse during a drag. Uses the drawing's scale from the start of the drag, so a drawing that is
	 * refitted to a longer rocket does not feed back into the value.
	 *
	 * @param free	whether to ignore the guides, such as while Alt is held
	 */
	void drag(int x, int y, boolean free) {
		if (drag == null) {
			return;
		}
		if (!drag.started && Math.max(Math.abs(x - drag.pressFigure.x()), Math.abs(y - drag.pressFigure.y()))
				< THRESHOLD) {
			return;
		}
		Point2D m = drag.toModel.transform(new Point2D.Double(x, y), null);
		Handle handle = drag.placed.handle();
		double moved = handle.axis() == Axis.X ? m.getX() - drag.pressModel.x : m.getY() - drag.pressModel.y;
		drag.snapped = null;
		if (!free) {
			double best = SNAP * drag.metersPerPixel;
			double shift = 0;
			for (double edge : drag.edges) {
				for (Guide guide : drag.guides) {
					double d = guide.value() - (edge + moved);
					if (Math.abs(d) <= best) {
						best = Math.abs(d);
						shift = d;
						drag.snapped = guide;
					}
				}
			}
			moved += shift;
		}
		// A snapped value is not rounded, so the edges line up exactly
		double target = valueFor(drag.startValue, moved, drag.placed.slope(), handle.factor(),
				drag.snapped != null ? 0 : drag.step);
		if (drag.started && target == drag.value) {
			figure.repaint();
			return;
		}
		if (!drag.started) {
			drag.started = true;
			figure.holdDragView(true);
			document.startUndo(String.format(trans.get("ShapeHandles.Undo"), trans.get(handle.label())));
		}
		set(component, handle.property(), target);
		drag.value = get(component, handle.property());
		figure.repaint();
	}

	/**
	 * Returns the rounding step for dragged values: the power of ten, in the length unit shown, closest below the
	 * length of one pixel, so a drag can reach every value the zoom can show and no more digits than that.
	 *
	 * @param metersPerPixel	the drawing's scale
	 */
	static double stepFor(double metersPerPixel) {
		Unit unit = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		double perPixel = Math.abs(unit.toUnit(metersPerPixel));
		if (!(perPixel > 0) || Double.isInfinite(perPixel)) {
			return 0;
		}
		return Math.pow(10, Math.floor(Math.log10(perPixel)));
	}

	/**
	 * Returns the value for a drag, rounded to a step of the length unit shown, so a dragged value is one that could
	 * be typed.
	 *
	 * @param moved		distance the mouse moved along the handle's axis, in meters
	 * @param step		rounding step in the length unit shown, or 0 for none
	 */
	static double valueFor(double start, double moved, double slope, double factor, double step) {
		Unit unit = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		double shown = unit.toUnit((start + moved / slope) * factor);
		if (step > 0) {
			// Round through the number of decimals to avoid values such as 6.2300000001
			int decimals = Math.max(0, (int) Math.round(-Math.log10(step)));
			shown = new BigDecimal(Math.rint(shown / step) * step)
					.setScale(decimals, RoundingMode.HALF_UP).doubleValue();
		}
		return unit.fromUnit(shown) / factor;
	}

	/** End a drag. Returns whether the mouse moved far enough to change the part. */
	boolean release() {
		if (drag == null) {
			return false;
		}
		boolean started = drag.started;
		if (started) {
			document.stopUndo();
			figure.holdDragView(false);
		}
		drag = null;
		figure.repaint();
		return started;
	}

	//// Painting

	@Override
	public void paint(Graphics2D g2, double scale) {
		paint(g2, scale, null);
	}

	@Override
	public void paint(Graphics2D g2, double scale, Rectangle visible) {
		if (component == null || !isEditableView()) {
			return;
		}
		measureIfNeeded();
		Graphics2D g = (Graphics2D) g2.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Color line = UITheme.getColor(UITheme.Keys.TEXT_SELECTION_BACKGROUND);
			Color fill = UITheme.getColor(UITheme.Keys.BACKGROUND);
			Color text = UITheme.getColor(UITheme.Keys.TEXT);

			if (drag != null && drag.started) {
				g.setColor(UITheme.getColor(UITheme.Keys.TEXT_DIM));
				g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 3}, 0));
				for (Shape s : drag.before) {
					Shape shown = figure.modelToFigure(s);
					if (shown != null) {
						g.draw(shown);
					}
				}
			}

			g.setStroke(new BasicStroke(1.5f));
			for (Placed p : placed) {
				Point2D f = figurePosition(p);
				if (f == null) {
					continue;
				}
				Rectangle2D box = new Rectangle2D.Double(f.getX() - HALF, f.getY() - HALF, 2 * HALF, 2 * HALF);
				boolean active = drag != null && drag.placed == p;
				g.setColor(active ? line : fill);
				g.fill(box);
				g.setColor(line);
				g.draw(box);
			}

			if (drag != null && drag.started && drag.snapped != null) {
				paintGuide(g, drag.snapped, drag.placed.handle().axis(), visible, line);
			}

			if (drag != null && drag.started) {
				Point2D f = drag.placed == move ? null : figurePosition(drag.placed);
				if (f == null) {
					f = new Point2D.Double(drag.pressFigure.x(), drag.pressFigure.y());
				}
				paintReadout(g, f, visible, text, fill);
			}
		} finally {
			g.dispose();
		}
	}

	private void paintGuide(Graphics2D g, Guide guide, Axis axis, Rectangle visible, Color color) {
		Point2D at = figure.modelToFigure(axis == Axis.X ? new Point2D.Double(guide.value(), 0)
				: new Point2D.Double(0, guide.value()));
		if (at == null || visible == null) {
			return;
		}
		g.setColor(color);
		g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
		String label = String.format(trans.get("ShapeHandles.Snapped"), guide.name());
		FontMetrics fm = g.getFontMetrics();
		if (axis == Axis.X) {
			int x = (int) Math.round(at.getX());
			g.drawLine(x, visible.y, x, visible.y + visible.height);
			g.drawString(label, x + 4, visible.y + fm.getAscent() + 2);
		} else {
			int y = (int) Math.round(at.getY());
			g.drawLine(visible.x, y, visible.x + visible.width, y);
			g.drawString(label, visible.x + 4, y - 3);
		}
	}

	/** Returns the name of the part the drag snapped to, or null if it did not snap. For tests. */
	String snappedTo() {
		return drag == null || drag.snapped == null ? null : drag.snapped.name();
	}

	/** Returns the label shown while dragging, such as "Height 64 mm (-12 mm)". */
	String readout() {
		if (drag == null) {
			return null;
		}
		Handle handle = drag.placed.handle();
		UnitGroup units = UnitGroup.UNITS_LENGTH;
		double delta = (drag.value - drag.startValue) * handle.factor();
		String change = units.toStringUnit(delta);
		if (delta > 0 && !change.startsWith("-")) {
			change = "+" + change;
		}
		return String.format(trans.get("ShapeHandles.Readout"), trans.get(handle.label()),
				units.toStringUnit(drag.value * handle.factor()), change);
	}

	/** Returns the stability line shown while dragging, or null while the margin is unknown. */
	String stabilityReadout() {
		if (drag == null || Double.isNaN(stability)) {
			return null;
		}
		UnitGroup units = UnitGroup.UNITS_STABILITY_CALIBERS;
		String change = Double.isNaN(drag.startStability) ? trans.get("RocketInfo.apogeeValue")
				: signed(units, stability - drag.startStability);
		return String.format(trans.get("ShapeHandles.Stability"), units.toStringUnit(stability), change);
	}

	private static String signed(UnitGroup units, double value) {
		String text = units.toStringUnit(value);
		return value > 0 && !text.startsWith("-") ? "+" + text : text;
	}

	private void paintReadout(Graphics2D g, Point2D at, Rectangle visible, Color background, Color foreground) {
		String label = readout();
		List<String> lines = new ArrayList<>();
		lines.add(label);
		String stabilityLine = stabilityReadout();
		if (stabilityLine != null) {
			lines.add(stabilityLine);
		}
		if (Double.isFinite(apogee) || Double.isFinite(drag.startApogee)) {
			UnitGroup units = UnitGroup.UNITS_DISTANCE;
			String missing = trans.get("RocketInfo.apogeeValue");
			String value = Double.isFinite(apogee) ? units.toStringUnit(apogee) : missing;
			double delta = apogee - drag.startApogee;
			lines.add(String.format(trans.get("ShapeHandles.Apogee"), value,
					Double.isFinite(delta) ? signed(units, delta) : missing));
		}
		FontMetrics fm = g.getFontMetrics();
		int pad = 4;
		int w = lines.stream().mapToInt(fm::stringWidth).max().orElse(0) + 2 * pad;
		int h = fm.getHeight() * lines.size() + 2 * pad;
		double x = at.getX() + 10;
		double y = at.getY() - h - 10;
		if (visible != null) {
			x = Math.max(visible.x + 2, Math.min(x, visible.x + visible.width - w - 2));
			y = Math.max(visible.y + 2, Math.min(y, visible.y + visible.height - h - 2));
		}
		g.setColor(background);
		g.fill(new RoundRectangle2D.Double(x, y, w, h, 6, 6));
		g.setColor(foreground);
		for (int i = 0; i < lines.size(); i++) {
			g.drawString(lines.get(i), (float) (x + pad), (float) (y + pad + i * fm.getHeight() + fm.getAscent()));
		}
	}

	//// Properties

	private static double get(RocketComponent c, String property) {
		try {
			Method getter = c.getClass().getMethod("get" + property);
			return ((Number) getter.invoke(c)).doubleValue();
		} catch (ReflectiveOperationException | ClassCastException e) {
			return Double.NaN;
		}
	}

	private static boolean set(RocketComponent c, String property, double value) {
		try {
			c.getClass().getMethod("set" + property, double.class).invoke(c, value);
			return true;
		} catch (ReflectiveOperationException e) {
			return false;
		}
	}

}
