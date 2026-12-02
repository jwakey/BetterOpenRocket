package info.openrocket.swing.gui.main;

import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DragSource;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.io.IOException;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.tree.TreeSelectionModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.rocketcomponent.BodyComponent;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.swing.gui.main.ComponentInserter.PartType;
import info.openrocket.swing.gui.main.ComponentInserter.Placement;
import info.openrocket.swing.gui.scalefigure.RocketFigure;
import info.openrocket.swing.gui.scalefigure.RocketPanel;

/** Drops part types from the add list onto the side or top drawing. */
final class PartDrop extends TransferHandler {
	private static final DataFlavor FLAVOR = new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType +
			";class=" + PartType.class.getName(), "OpenRocket part type");

	private final OpenRocketDocument document;
	private final TreeSelectionModel selection;

	PartDrop(OpenRocketDocument document, TreeSelectionModel selection) {
		this.document = document;
		this.selection = selection;
	}

	private record DraggedPart(PartType part) implements Transferable {
		@Override
		public DataFlavor[] getTransferDataFlavors() {
			return new DataFlavor[] { FLAVOR };
		}

		@Override
		public boolean isDataFlavorSupported(DataFlavor flavor) {
			return FLAVOR.equals(flavor);
		}

		@Override
		public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
			if (!isDataFlavorSupported(flavor)) {
				throw new UnsupportedFlavorException(flavor);
			}
			return part;
		}
	}

	static void enableDrag(JButton button, PartType part) {
		button.setTransferHandler(new TransferHandler() {
			@Override
			public int getSourceActions(JComponent source) {
				return COPY;
			}

			@Override
			protected Transferable createTransferable(JComponent source) {
				return new DraggedPart(part);
			}
		});
		MouseAdapter gesture = new MouseAdapter() {
			private Point press;

			@Override
			public void mousePressed(MouseEvent event) {
				press = SwingUtilities.isLeftMouseButton(event) ? event.getPoint() : null;
			}

			@Override
			public void mouseDragged(MouseEvent event) {
				if (press != null && press.distance(event.getPoint()) >= DragSource.getDragThreshold()) {
					press = null;
					button.getModel().setArmed(false);
					button.getModel().setPressed(false);
					button.getTransferHandler().exportAsDrag(button, event, COPY);
				}
			}
		};
		button.addMouseListener(gesture);
		button.addMouseMotionListener(gesture);
	}

	record Target(PartType part, RocketComponent parent, Integer index, double station) {
		RocketComponent insert(OpenRocketDocument document) {
			RocketComponent added = ComponentInserter.addComponent(document, part.getComponentClass(), parent, index);
			if (part.getPlacement() == Placement.INSIDE) {
				// Keep the part's usual placement reference while moving its front to the drop station.
				added.setAxialOffset(added.getAxialOffset() + station - added.getAxialOffset(AxialMethod.ABSOLUTE));
			}
			return added;
		}
	}

	static Target targetAt(PartType part, double station, RocketComponent[] hits) {
		for (RocketComponent hit : hits) {
			for (RocketComponent c = hit; c != null; c = c.getParent()) {
				RocketComponent parent = c.getParent();
				if ((part.getPlacement() == Placement.BODY && c instanceof BodyComponent)
						|| (part.getPlacement() == Placement.STAGE && parent instanceof Rocket)) {
					// Inline parts join at the nearer end of the part or stage under the pointer.
					int index = parent.getChildPosition(c);
					if (station >= c.getAxialOffset(AxialMethod.ABSOLUTE) + c.getLength() / 2) {
						index++;
					}
					return new Target(part, parent, index, station);
				}
				if (ComponentInserter.fitsInside(part.getComponentClass(), c)) {
					return new Target(part, c, null, station);
				}
			}
		}
		return null;
	}

	private Target target(TransferSupport support) {
		if (!support.isDrop() || !support.isDataFlavorSupported(FLAVOR)) {
			return null;
		}
		RocketFigure figure = (RocketFigure) support.getComponent();
		if (figure.getCurrentViewType() == RocketPanel.VIEW_TYPE.BackView) {
			return null;
		}
		Point point = support.getDropLocation().getDropPoint();
		Point2D model = figure.screenToModel(point.x, point.y);
		if (model == null) {
			return null;
		}
		try {
			PartType part = (PartType) support.getTransferable().getTransferData(FLAVOR);
			return targetAt(part, model.getX(), figure.getComponentsByPoint(point.x, point.y));
		} catch (UnsupportedFlavorException | IOException e) {
			return null;
		}
	}

	@Override
	public boolean canImport(TransferSupport support) {
		return target(support) != null;
	}

	@Override
	public boolean importData(TransferSupport support) {
		Target target = target(support);
		if (target == null) {
			return false;
		}
		RocketComponent added = target.insert(document);
		ComponentInserter.selectAndEdit(document, selection, added, support.getComponent());
		return true;
	}
}
