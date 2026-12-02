package info.openrocket.swing.gui.scalefigure;


import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.PodSet;
import info.openrocket.core.util.ORColor;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.InstanceContext;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.core.rocketcomponent.MassObject;
import info.openrocket.core.rocketcomponent.InternalComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.BoundingBox;
import info.openrocket.core.util.BugException;
import info.openrocket.core.util.CoordinateIF;
import info.openrocket.core.util.LineStyle;
import info.openrocket.core.util.MathUtil;
import info.openrocket.core.util.Transformation;

import info.openrocket.swing.gui.rocketfigure.RocketComponentShapeProvider;
import info.openrocket.swing.gui.util.GUIUtil;
import info.openrocket.swing.gui.theme.UITheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import info.openrocket.swing.gui.figureelements.FigureElement;
import info.openrocket.swing.gui.rocketfigure.RocketComponentShapes;
import info.openrocket.swing.gui.util.ColorConversion;
import info.openrocket.swing.gui.util.SwingPreferences;

/**
 * A <code>ScaleFigure</code> that draws a complete rocket.  Extra information can
 * be added to the figure by the methods {@link #addRelativeExtra(FigureElement)},
 * {@link #clearRelativeExtra()}.
 * 
 * @author Sampo Niskanen <sampo.niskanen@iki.fi>
 */
@SuppressWarnings("serial")
public class RocketFigure extends AbstractScaleFigure {
	private Runnable paintListener = null;
	private boolean holdingDragView;
	private final List<FigureElement> overlays = new ArrayList<>();


    private final static Logger log = LoggerFactory.getLogger(FinPointFigure.class);
	protected final SwingPreferences preferences = (SwingPreferences) Application.getPreferences();
	
	private static final String ROCKET_FIGURE_PACKAGE = "info.openrocket.swing.gui.rocketfigure";
	private static final String ROCKET_FIGURE_SUFFIX = "Shapes";

	public static final int VIEW_TOP = 0;
	public static final int VIEW_SIDE = 1;
	public static final int VIEW_BACK = 2;
	
	// Width for drawing normal and selected components
	public static final double NORMAL_WIDTH = 1.0;
	public static final double SELECTED_WIDTH = 2.0;
	

	final private Rocket rocket;
	
	private RocketComponent[] selection = new RocketComponent[0];

	/** Whether to draw in the look of the workspace shell: a grid, dark outlines, a filled selection */
	private boolean workspaceLook = false;
	/** Whether to draw part names, a station axis and the selected part's sizes (workspace look only) */
	private boolean drawDimensions = true;
	/** Whether to draw the parts inside the body */
	private boolean drawInternals = true;
	private final DimensionsOverlay dimensions = new DimensionsOverlay(this);
	
	private RocketPanel.VIEW_TYPE currentViewType = RocketPanel.VIEW_TYPE.SideView;
	
	private double rotation;
	private Transformation axialRotation;

	private boolean drawCarets = true;
    
	/**
	 * The shapes to be drawn are stored in this Priority Queue, where the first shape to be drawn is the one with
	 * the highest priority, namely being the one where the corresponding RocketComponent has the highest displayOrder
	 * (declared in RocketComponent, can be overridden in separate components).
	 */
	private final PriorityQueue<RocketComponentShapes> figureShapes_side = new PriorityQueue<>(
			Comparator.comparingInt(o -> -o.component.getDisplayOrder_side()));
	private final PriorityQueue<RocketComponentShapes> figureShapes_back = new PriorityQueue<>(
			Comparator.comparingInt(o -> -o.component.getDisplayOrder_back()));
	
	
	private final ArrayList<FigureElement> relativeExtra = new ArrayList<>();
	private final ArrayList<FigureElement> absoluteExtra = new ArrayList<>();
	/** Elements painted last, on top of everything (including absoluteExtra), using the rocket transform. */
	private final ArrayList<FigureElement> relativeTopExtra = new ArrayList<>();

	private static Color motorFillColor;
	private static Color motorBorderColor;

	static {
		initColors();
	}
	
	
	/**
	 * Creates a new rocket figure.
	 */
	public RocketFigure(Rocket _rkt) {
		super();
		this.rocket = _rkt;
		
		this.rotation = 0.0;
		this.axialRotation = Transformation.rotate_x(0.0);

		updateFigure();
	}

	private static void initColors() {
		updateColors();
		UITheme.Theme.addUIThemeChangeListener(RocketFigure::updateColors);
	}

	public static void updateColors() {
		motorFillColor = UITheme.getColor(UITheme.Keys.MOTOR_FILL);
		motorBorderColor = UITheme.getColor(UITheme.Keys.MOTOR_BORDER);
	}

	/** Keep sizing and drawing against the press-time bounds until a shape drag ends. */
	void holdDragView(boolean hold) {
		holdingDragView = hold;
		if (!hold) {
			updateFigure();
			fireChangeEvent();
		}
	}

	@Override
	public boolean scaleTo(double newScale, java.awt.Dimension viewBounds) {
		return !holdingDragView && super.scaleTo(newScale, viewBounds);
	}

	public Point getAutoZoomPoint(){
		return new Point( Math.max(0, originLocation_px.x - borderThickness_px.width),
						  Math.max(0, - borderThickness_px.height));
	}

	public RocketComponent[] getSelection() {
		return selection;
	}
	
	/**
	 * Draw in the look of the main window's workspace shell: a light grid behind the rocket, parts without an
	 * own color in dark and grey outlines, and the selected parts filled with the accent color.
	 */
	public void setWorkspaceLook(boolean workspaceLook) {
		this.workspaceLook = workspaceLook;
		repaint();
	}

	public boolean isWorkspaceLook() {
		return workspaceLook;
	}

	public boolean isDrawDimensions() {
		return drawDimensions;
	}

	/** Draw part names, a station axis and the selected part's sizes, in the workspace look. */
	public void setDrawDimensions(boolean drawDimensions) {
		this.drawDimensions = drawDimensions;
		repaint();
	}

	public boolean isDrawInternals() {
		return drawInternals;
	}

	/** Draw the parts inside the body, or only the outside of the rocket. */
	public void setDrawInternals(boolean drawInternals) {
		this.drawInternals = drawInternals;
		repaint();
	}

	public void setSelection(RocketComponent[] selection) {
		if (selection == null) {
			this.selection = new RocketComponent[0];
		} else {
			this.selection = selection;
		}
		updateFigure();
        fireChangeEvent();
	}

	public double getRotation(boolean applyTopViewOffset) {
		if (applyTopViewOffset && currentViewType == RocketPanel.VIEW_TYPE.TopView) {
			return this.rotation - Math.PI/2;
		} else {
			return this.rotation;
		}
	}
	
	public double getRotation() {
		return getRotation(false);
	}
	
	public void setRotation(double rot) {
		if (MathUtil.equals(rotation, rot))
			return;
		this.rotation = rot;
		this.axialRotation = Transformation.rotate_x(rotation);
		updateFigure();
        fireChangeEvent();
	}

	/** Returns the rotation the drawing applies to the rocket before projecting it, including the top view's turn. */
	public Transformation getFigureTransformation() {
		return getFigureRotation();
	}

	private Transformation getFigureRotation() {
		if (currentViewType == RocketPanel.VIEW_TYPE.TopView) {
			return this.axialRotation.applyTransformation(Transformation.rotate_x(-Math.PI/2));
		} else {
			return this.axialRotation;
		}
	}
	
	
	public RocketPanel.VIEW_TYPE getCurrentViewType() {
		return currentViewType;
	}
	
	public void setType(final RocketPanel.VIEW_TYPE type) {
		if (type != RocketPanel.VIEW_TYPE.BackView && type != RocketPanel.VIEW_TYPE.SideView && type != RocketPanel.VIEW_TYPE.TopView) {
			throw new IllegalArgumentException("Illegal type: " + type);
		}
		if (this.currentViewType == type)
			return;
		this.currentViewType = type;
		updateFigure();
        fireChangeEvent();
		
		// Trigger a repaint after view type change is complete to ensure getVisibleRect() returns correct values
		// This fixes issues where paint() is called before the visible rectangle is properly updated
		SwingUtilities.invokeLater(this::repaint);
	}
		
	
	public void addRelativeExtra(FigureElement p) {
		relativeExtra.add(p);
	}
	
	public void removeRelativeExtra(FigureElement p) {
		relativeExtra.remove(p);
	}
	
	public void clearRelativeExtra() {
		relativeExtra.clear();
	}
	
	
	public void addAbsoluteExtra(FigureElement p) {
		absoluteExtra.add(p);
	}
	
	public void removeAbsoluteExtra(FigureElement p) {
		absoluteExtra.remove(p);
	}
	
	public void clearAbsoluteExtra() {
		absoluteExtra.clear();
	}


	public void addRelativeTopExtra(FigureElement p) {
		relativeTopExtra.add(p);
	}

	public void removeRelativeTopExtra(FigureElement p) {
		relativeTopExtra.remove(p);
	}

	public void clearRelativeTopExtra() {
		relativeTopExtra.clear();
	}
	
	
	/**
	 * Paints the rocket on to the Graphics element.
	 * <p>
	 * Warning:  If paintComponent is used outside the normal Swing usage, some Swing
	 * dependent parameters may be left wrong (mainly transformation).  If it is used,
	 * the RocketFigure should be repainted immediately afterwards.
	 */
	@Override
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		Graphics2D g2 = (Graphics2D) g;
		if (workspaceLook) {
			paintGrid(g2);
		}
		
		AffineTransform baseTransform = g2.getTransform();

		PriorityQueue<RocketComponentShapes> figureShapes;
		if (currentViewType == RocketPanel.VIEW_TYPE.SideView || currentViewType == RocketPanel.VIEW_TYPE.TopView)
			figureShapes = figureShapes_side;
		else if (currentViewType == RocketPanel.VIEW_TYPE.BackView)
			figureShapes = figureShapes_back;
		else {
			log.warn("Unknown view type for paintComponent");
			return;
		}
		
		updateSubjectDimensions();
		updateCanvasOrigin();
        updateCanvasSize();
        updateTransform();
        
        updateShapes(figureShapes);

		g2.transform(projection);
		AffineTransform rocketTransform = g2.getTransform();

		// Set rendering hints appropriately
		g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
				RenderingHints.VALUE_STROKE_NORMALIZE);
		g2.setRenderingHint(RenderingHints.KEY_RENDERING,
				RenderingHints.VALUE_RENDER_QUALITY);
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
				RenderingHints.VALUE_ANTIALIAS_ON);

		// Draw all shapes
		PriorityQueue<RocketComponentShapes> figureShapesCopy = new PriorityQueue<>(figureShapes);
		while (!figureShapesCopy.isEmpty()) {
			RocketComponentShapes rcs = figureShapesCopy.poll();
			RocketComponent c = rcs.getComponent();

			if (!c.isVisible()) {
				continue;
			}
			if (!drawInternals && isInside(c)) {
				continue;
			}
			boolean selected = false;
			
			// Check if component is in the selection
			for (RocketComponent rocketComponent : selection) {
				if (c == rocketComponent) {
					selected = true;
					break;
				}
			}
			
			// Set component color and line style
			ORColor color = rcs.color;
			if (workspaceLook && color == null) {
				g2.setColor(workspaceColor(c));
			} else {
				if (color == null) {
					color = ((SwingPreferences) Application.getPreferences()).getDefaultColor(c.getClass());
				}
				g2.setColor(ColorConversion.toAwtColor(color));
			}
			if (workspaceLook && selected) {
				java.awt.Color outline = g2.getColor();
				g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.ACCENT_SOFT));
				if (rcs.shape instanceof java.awt.geom.Path2D || rcs.shape instanceof java.awt.geom.RectangularShape
						|| rcs.shape instanceof java.awt.geom.Area) {
					g2.fill(rcs.shape);
				}
				g2.setColor(rcs.color == null ? WorkspaceStyle.color(WorkspaceStyle.Keys.ACCENT) : outline);
			}
			
			LineStyle style = rcs.lineStyle;
			if (style == null)
				style = UITheme.getDefaultLineStyle(c.getClass());
			
			float[] dashes = style.getDashes();
			for (int j = 0; j < dashes.length; j++) {
				dashes[j] *= 1.0 / scale;
			}
			
			if (selected) {
				g2.setStroke(new BasicStroke((float) (SELECTED_WIDTH / scale),
						BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, dashes, 0));
				g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
						RenderingHints.VALUE_STROKE_PURE);
			} else {
				g2.setStroke(new BasicStroke((float) (NORMAL_WIDTH / scale),
						BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, dashes, 0));
				g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
						RenderingHints.VALUE_STROKE_NORMALIZE);
			}
			g2.draw(rcs.shape);
		}
		
		g2.setStroke(new BasicStroke((float) (NORMAL_WIDTH / scale),
				BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL));
		g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
				RenderingHints.VALUE_STROKE_NORMALIZE);
	
		// Draw motors
		drawMotors(g2);


		// Draw relative extras
		// Get visible rectangle for out-of-view indicators
		Rectangle visibleRect = this.getVisibleRect();
		if (drawCarets) {
			for (FigureElement e : relativeExtra) {
				e.paint(g2, scale, visibleRect);
			}
		}

		
		// Draw absolute extras
		g2.setTransform(baseTransform);
		Rectangle rect = this.getVisibleRect();

		for (FigureElement e : absoluteExtra) {
			e.paint(g2, 1.0, rect);
		}

		// Draw relative top extras (on top of everything, using the rocket transform)
		if (drawCarets && !relativeTopExtra.isEmpty()) {
			g2.setTransform(rocketTransform);
			for (FigureElement e : relativeTopExtra) {
				e.paint(g2, scale, visibleRect);
			}
		}

		// Draw the overlays last, in figure pixels
		g2.setTransform(baseTransform);
		if (workspaceLook && drawDimensions) {
			dimensions.paint(g2, 1.0, visibleRect);
		}
		for (FigureElement overlay : overlays) {
			overlay.paint(g2, 1.0, visibleRect);
		}

		if (paintListener != null) {
			paintListener.run();
		}
	}

	/** Whether a part sits inside the body: internal structure, recovery and masses */
	static boolean isInside(RocketComponent c) {
		return c instanceof InternalComponent;
	}

	/** The outline color of a part without an own color, in the workspace look */
	private static java.awt.Color workspaceColor(RocketComponent c) {
		if (c instanceof MassObject) {
			return WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED);
		}
		if (c instanceof InternalComponent) {
			return WorkspaceStyle.color(WorkspaceStyle.Keys.FAINT);
		}
		return WorkspaceStyle.color(WorkspaceStyle.Keys.INK);
	}

	/** Fill the visible area with the canvas color and a grid, as behind the mockups' drawing */
	private void paintGrid(Graphics2D g2) {
		Rectangle visible = getVisibleRect();
		g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.CANVAS));
		g2.fill(visible);
		g2.setColor(WorkspaceStyle.color(WorkspaceStyle.Keys.GRID));
		int step = WorkspaceStyle.px(24);
		for (int x = visible.x - Math.floorMod(visible.x, step); x < visible.x + visible.width; x += step) {
			g2.drawLine(x, visible.y, x, visible.y + visible.height);
		}
		for (int y = visible.y - Math.floorMod(visible.y, step); y < visible.y + visible.height; y += step) {
			g2.drawLine(visible.x, y, visible.x + visible.width, y);
		}
	}

	/** Returns the rocket drawn, for overlays. */
	Rocket getRocketForOverlays() {
		return rocket;
	}

	/** Returns the parts drawn, with their shapes in model coordinates, for overlays. */
	java.util.List<RocketComponentShapes> getSideShapes() {
		return new java.util.ArrayList<>(figureShapes_side);
	}

	/** Add something to draw over everything else, in figure pixels, such as handles on the selected part. */
	public void addOverlay(FigureElement overlay) {
		overlays.add(overlay);
		repaint();
	}

	/** Returns where a point of the drawing's model is drawn, in figure pixels, or null before the first paint. */
	public Point2D modelToFigure(Point2D model) {
		return projection == null ? null : projection.transform(model, null);
	}

	/** Returns a shape of the drawing's model as drawn, in figure pixels, or null before the first paint. */
	public Shape modelToFigure(Shape model) {
		return projection == null ? null : projection.createTransformedShape(model);
	}

	/** Returns a copy of the transformation from figure pixels to the drawing's model, or null if there is none. */
	public AffineTransform getFigureToModelTransform() {
		try {
			return projection == null ? null : projection.createInverse();
		} catch (NoninvertibleTransformException e) {
			return null;
		}
	}

	/** Returns the shapes drawn for a component in the current view, in the drawing's model coordinates. */
	public List<Shape> getDrawnShapes(RocketComponent component) {
		PriorityQueue<RocketComponentShapes> shapes = currentViewType == RocketPanel.VIEW_TYPE.BackView
				? figureShapes_back : figureShapes_side;
		List<Shape> result = new ArrayList<>();
		for (RocketComponentShapes rcs : shapes) {
			if (rcs.getComponent() == component) {
				result.add(rcs.shape);
			}
		}
		return result;
	}

	private void drawMotors(Graphics2D g2) {
		Color fillColor = motorFillColor;
		Color borderColor = motorBorderColor;

		FlightConfiguration config = rocket.getSelectedConfiguration();
		for (MotorConfiguration curInstance : config.getActiveMotors()) {
			MotorMount mount = curInstance.getMount();
			if (!((RocketComponent) mount).isVisible()) {
				continue;
			}

			Motor motor = curInstance.getMotor();
			double motorLength = motor.getLength();
			double motorRadius = motor.getDiameter() / 2;

			// <component>.getComponentLocations() will return all the parent instances of this owning component,  AND all of its own instances as well.
			// so, just draw a motor once for each Coordinate returned...
			CoordinateIF[] mountLocations = mount.getComponentLocations();

			CoordinateIF motorPosition = mount.getMotorPosition(config.getId());
			for (CoordinateIF curMountLocation : mountLocations) {
				CoordinateIF curMotorLocation = curMountLocation.add(motorPosition);

				// rotate by figure's axial rotation:
				curMotorLocation = getFigureRotation().transform(curMotorLocation);

				{
					Shape s;
					if (currentViewType == RocketPanel.VIEW_TYPE.SideView || currentViewType == RocketPanel.VIEW_TYPE.TopView) {
						s = new Rectangle2D.Double(curMotorLocation.getX(),
								(curMotorLocation.getY() - motorRadius),
								motorLength,
								2 * motorRadius);
					} else {
						s = new Ellipse2D.Double((curMotorLocation.getZ() - motorRadius),
								(curMotorLocation.getY() - motorRadius),
								2 * motorRadius,
								2 * motorRadius);
					}
					g2.setColor(fillColor);
					g2.fill(s);
					g2.setColor(borderColor);
					g2.draw(s);
				}
			}
		}
	}

	public RocketComponent[] getComponentsByPoint(double x, double y) {
		// Calculate point in shapes' coordinates
		Point2D.Double p = new Point2D.Double(x, y);
		try {
			projection.inverseTransform(p, p);
		} catch (NoninvertibleTransformException e) {
			return new RocketComponent[0];
		}
		
		LinkedHashSet<RocketComponent> l = new LinkedHashSet<>();

		PriorityQueue<RocketComponentShapes> figureShapes;
		if (currentViewType == RocketPanel.VIEW_TYPE.SideView || currentViewType == RocketPanel.VIEW_TYPE.TopView)
			figureShapes = figureShapes_side;
		else if (currentViewType == RocketPanel.VIEW_TYPE.BackView)
			figureShapes = figureShapes_back;
		else {
			log.warn("Unknown view type for getComponentsByPoint");
			return null;
		}

		PriorityQueue<RocketComponentShapes> figureShapesCopy = new PriorityQueue<>(figureShapes);
		while (!figureShapesCopy.isEmpty()) {
			RocketComponentShapes rcs = figureShapesCopy.poll();
			if (rcs.shape.contains(p))
				l.add(rcs.component);
		}
		return l.toArray(new RocketComponent[0]);
	}
	
	/**
	 * Returns the x coordinate in this figure where an axial station is drawn in the side or top view, as of the
	 * last paint, or NaN in the back view or before the first paint.
	 *
	 * @param station distance from the tip of the rocket, in meters
	 */
	/** Set something to run after each paint, such as repainting a strip aligned with this figure. */
	public void setPaintListener(Runnable listener) {
		this.paintListener = listener;
	}

	public double stationToFigureX(double station) {
		if (projection == null || currentViewType == RocketPanel.VIEW_TYPE.BackView) {
			return Double.NaN;
		}
		return projection.transform(new Point2D.Double(station, 0), null).getX();
	}

	/**
	 * Convert screen coordinates to model coordinates.
	 * 
	 * @param screenX the x coordinate in screen pixels
	 * @param screenY the y coordinate in screen pixels
	 * @return the point in model coordinates, or null if transformation fails
	 */
	public Point2D.Double screenToModel(double screenX, double screenY) {
		Point2D.Double p = new Point2D.Double(screenX, screenY);
		try {
			if (projection != null) {
				projection.inverseTransform(p, p);
				return p;
			}
		} catch (NoninvertibleTransformException e) {
			// Ignore
		}
		return null;
	}
	
	private void updateShapes(PriorityQueue<RocketComponentShapes> allShapes) {
		// source input
		final FlightConfiguration config = rocket.getSelectedConfiguration();

		// allShapes is an output buffer -- it stores all the generated shapes
		allShapes.clear();

		addShapesFromInstanceEntries(allShapes, config.getActiveInstances().entrySet());
		addShapesFromInstanceEntries(allShapes, config.getExtraRenderInstances().entrySet());
	}

	private void addShapesFromInstanceEntries(PriorityQueue<RocketComponentShapes> allShapes, Set<Entry<RocketComponent, ArrayList<InstanceContext>>> entries) {
		for (Entry<RocketComponent, ArrayList<InstanceContext>> entry : entries) {
			final RocketComponent comp = entry.getKey();

			// Only draw pod sets and boosters when they are selected
			if (preferences.isShowMarkers() && (comp instanceof PodSet || comp instanceof ParallelStage)) {
				boolean selected = false;

				// Check if component is in the selection
				for (RocketComponent component : selection) {
					if (comp == component) {
						selected = true;
						break;
					}
				}
				if (!selected) continue;
			}

			final ArrayList<InstanceContext> contextList = entry.getValue();

			for (InstanceContext context : contextList) {
				final Transformation currentTransform = getFigureRotation().applyTransformation(context.transform);
				allShapes = addThisShape(allShapes, this.currentViewType, comp, currentTransform);
			}
		}
	}

	/**
	 * Get component transformations for all visible components.
	 * Used for calculating snap targets.
	 *
	 * @return map of component to list of transformations (one per instance)
	 */
	public Map<RocketComponent, List<Transformation>> getComponentTransformations() {
		Map<RocketComponent, List<Transformation>> result = new java.util.HashMap<>();
		final FlightConfiguration config = rocket.getSelectedConfiguration();
		
		Consumer<Set<Entry<RocketComponent, ArrayList<InstanceContext>>>> addTransforms = entries -> {
			for (Entry<RocketComponent, ArrayList<InstanceContext>> entry : entries) {
				final RocketComponent comp = entry.getKey();
				if (!comp.isVisible()) {
					continue;
				}
				
				// Only include pod sets and boosters when they are selected
				if (preferences.isShowMarkers() && (comp instanceof PodSet || comp instanceof ParallelStage)) {
					boolean selected = false;
					for (RocketComponent component : selection) {
						if (comp == component) {
							selected = true;
							break;
						}
					}
					if (!selected) continue;
				}
				
				final ArrayList<InstanceContext> contextList = entry.getValue();
				List<Transformation> transforms = new ArrayList<>();
				for (InstanceContext context : contextList) {
					final Transformation currentTransform = getFigureRotation().applyTransformation(context.transform);
					transforms.add(currentTransform);
				}
				if (!transforms.isEmpty()) {
					result.put(comp, transforms);
				}
			}
		};
		
		addTransforms.accept(config.getActiveInstances().entrySet());
		addTransforms.accept(config.getExtraRenderInstances().entrySet());
		
		return result;
	}

	/**
	 * Gets the shapes required to draw the component.
	 *
	 * @param allShapes output buffer for the shapes to add to
	 * @param viewType the view type to draw the component in
	 * @param component component to draw and add to <allShapes>
	 * @param transformation transformation to apply to the component before drawing it
	 * @param color color to draw the component in
	 *
	 * @return the <code>ArrayList</code> containing all the shapes to draw.
	 */
	private static PriorityQueue<RocketComponentShapes> addThisShape(
			PriorityQueue<RocketComponentShapes> allShapes,  // this is the output parameter
			final RocketPanel.VIEW_TYPE viewType,
			final RocketComponent component,
			final Transformation transformation,
			final ORColor color) {
		if ((component instanceof Rocket) || (component instanceof AxialStage && !(component instanceof ParallelStage))){
			// no-op; no shapes here
			return allShapes;
		}
		
		// Get the shapes
		RocketComponentShapes[] returnValue = switch (viewType) {
			case SideView, TopView -> RocketComponentShapeProvider.getShapesSide(component, transformation);
			case BackView -> RocketComponentShapeProvider.getShapesBack(component, transformation);
			default -> throw new BugException("Unknown figure type = " + viewType);
		};

		if (color != null) {
			for (RocketComponentShapes rcs : returnValue) {
				if (rcs.getColor() == ORColor.INVISIBLE) continue;	// don't change the color of invisible (often selection) components
				rcs.setColor(color);
			}
		}

		allShapes.addAll(Arrays.asList(returnValue));
		return allShapes;
	}

	/**
	 * Gets the shapes required to draw the component.
	 *
	 * @param allShapes output buffer for the shapes to add to
	 * @param viewType the view type to draw the component in
	 * @param component component to draw and add to <allShapes>
	 * @param transformation transformation to apply to the component before drawing it
	 *
	 * @return the <code>ArrayList</code> containing all the shapes to draw.
	 */
	private static PriorityQueue<RocketComponentShapes> addThisShape(
			PriorityQueue<RocketComponentShapes> allShapes,  // this is the output parameter
			final RocketPanel.VIEW_TYPE viewType,
			final RocketComponent component,
			final Transformation transformation) {
		return addThisShape(allShapes, viewType, component, transformation, null);
	}
	

	/**
	 * Gets the bounds of the drawn subject in Model-Space
	 *
	 *  i.e. the maximum extents in the selected dimensions.
	 * The bounds are stored in the variables minX, maxX and maxR.
	 *
	 * @return
	 */
	@Override
	protected void updateSubjectDimensions() {
		if (holdingDragView) {
			return;
		}
		// calculate bounds, and store in class variables
		
		final BoundingBox bounds = rocket.getSelectedConfiguration().getBoundingBox();
		
		final double maxR = Math.max( Math.hypot(bounds.min.getY(), bounds.min.getZ()),
									  Math.hypot(bounds.max.getY(), bounds.max.getZ()));

		switch (currentViewType) {
			case SideView:
			case TopView:
				subjectBounds_m = new Rectangle2D.Double(bounds.min.getX(), -maxR, bounds.span().getX(), 2 * maxR);
				break;
			case BackView:
				subjectBounds_m = new Rectangle2D.Double(-maxR, -maxR, 2 * maxR, 2 * maxR);
				break;
			default:
				throw new BugException("Illegal figure type = " + currentViewType);
		}
		// for a rocket, these are the same
		contentBounds_m = subjectBounds_m;
	}

	/**
	 * Calculates the necessary size of the figure and set the PreferredSize 
	 * property accordingly.
	 */
	@Override
	protected void updateCanvasOrigin() {
		if (holdingDragView) {
			return;
		}
		final int subjectWidth = (int)(subjectBounds_m.getWidth()*scale);
		final int subjectHeight = (int)(subjectBounds_m.getHeight()*scale);
		final int mid_x = (Math.max(getWidth(), subjectWidth) / 2);
		
		if (currentViewType == RocketPanel.VIEW_TYPE.BackView){
			final int newOriginX = mid_x;
			final int newOriginY = borderThickness_px.height + getHeight() / 2;
			originLocation_px = new Point(newOriginX, newOriginY);
		} else if (currentViewType == RocketPanel.VIEW_TYPE.SideView || currentViewType == RocketPanel.VIEW_TYPE.TopView) {
			final int newOriginX = mid_x - (subjectWidth / 2) - (int)(subjectBounds_m.getMinX() * scale);
			final int newOriginY = Math.max(getHeight(), subjectHeight + 2*borderThickness_px.height )/ 2;
			originLocation_px = new Point(newOriginX, newOriginY);
		}
	}

	public boolean isDrawCarets() {
		return drawCarets;
	}

	public void setDrawCarets(boolean drawCarets) {
		this.drawCarets = drawCarets;
	}

}
