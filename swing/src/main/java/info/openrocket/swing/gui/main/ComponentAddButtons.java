package info.openrocket.swing.gui.main;


import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreeSelectionModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.Bulkhead;
import info.openrocket.core.rocketcomponent.CenteringRing;
import info.openrocket.core.rocketcomponent.EllipticalFinSet;
import info.openrocket.core.rocketcomponent.EngineBlock;
import info.openrocket.core.rocketcomponent.FreeformFinSet;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.rocketcomponent.LaunchLug;
import info.openrocket.core.rocketcomponent.MassComponent;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.PodSet;
import info.openrocket.core.rocketcomponent.RailButton;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.ShockCord;
import info.openrocket.core.rocketcomponent.Streamer;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.rocketcomponent.TubeCoupler;
import info.openrocket.core.rocketcomponent.TubeFinSet;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.Pair;

import net.miginfocom.swing.MigLayout;

/**
 * A component that contains addition buttons to add different types of rocket components
 * to a rocket.  It enables and disables buttons according to the current selection of a 
 * TreeSelectionModel. 
 * 
 * @author Sampo Niskanen <sampo.niskanen@iki.fi>
 */

public class ComponentAddButtons extends JPanel implements Scrollable {
	private static final long serialVersionUID = 4315680855765544950L;
	
	private static final Translator trans = Application.getTranslator();
	
	private static final int ROWS = 4;

	private final ComponentButton[][] buttons;
	
	private final OpenRocketDocument document;
	private final TreeSelectionModel selectionModel;
	private final JViewport viewport;
	private final MigLayout layout;

	private static final int BUTTON_GAP = 9;  // Space between buttons
	private static final int BUTTON_PADDING = 6;  // Internal padding within buttons

	
	public ComponentAddButtons(OpenRocketDocument document, TreeSelectionModel model,
			JViewport viewport) {
		
		super();

		// With this more flexible configuration:
		layout = new MigLayout("wrap", // Layout constraints - enable wrapping
				"[]", // Column constraints - don't grow
				"[]"); // Row constraints
		setLayout(layout);
		this.document = document;
		this.selectionModel = model;
		this.viewport = viewport;

		buttons = new ComponentButton[ROWS][];
		for (int rowCur = 0; rowCur < ROWS; rowCur++) {
			buttons[rowCur] = null;
		}
		int row = 0;

		////////////////////////////////////////////
		add(new JLabel(trans.get("compaddbuttons.ComponentAssembly")), "span, gaptop 0, wrap");

		//// Component Assembly Components:
		addButtonGroup(row,
				new StageButton(AxialStage.class, trans.get("compaddbuttons.AxialStage")),
				new ComponentButton(document, selectionModel, ParallelStage.class, trans.get("compaddbuttons.ParallelStage")),
				new ComponentButton(document, selectionModel, PodSet.class, trans.get("compaddbuttons.Pods")));
		row++;

		////////////////////////////////////////////
		
		//// Body components and fin sets
		add(new JLabel(trans.get("compaddbuttons.Bodycompandfinsets")), "span, gaptop unrel, wrap");
		addButtonGroup(row, 
				//// Nose cone
				new BodyComponentButton(NoseCone.class, trans.get("compaddbuttons.Nosecone")),
				//// Body tube
				new BodyComponentButton(BodyTube.class, trans.get("compaddbuttons.Bodytube")),
				//// Transition
				new BodyComponentButton(Transition.class, trans.get("compaddbuttons.Transition")),
				//// Trapezoidal
				new ComponentButton(document, selectionModel, TrapezoidFinSet.class, trans.get("compaddbuttons.Trapezoidal")), // TODO: MEDIUM: freer fin placing
				//// Elliptical
				new ComponentButton(document, selectionModel, EllipticalFinSet.class, trans.get("compaddbuttons.Elliptical")),
				//// Freeform
				new ComponentButton(document, selectionModel, FreeformFinSet.class, trans.get("compaddbuttons.Freeform")),
				//// Freeform
				new ComponentButton(document, selectionModel, TubeFinSet.class, trans.get("compaddbuttons.Tubefin")),
				//// Rail Button
				new ComponentButton(document, selectionModel, RailButton.class, trans.get("compaddbuttons.RailButton")),
				//// Launch lug
				new ComponentButton(document, selectionModel, LaunchLug.class, trans.get("compaddbuttons.Launchlug")));
		row++;
		
		/////////////////////////////////////////////
		
		//// Inner component
		add(new JLabel(trans.get("compaddbuttons.InnerComponent")), "span, gaptop unrel, wrap");
		addButtonGroup(row, 
				//// Inner tube
				new ComponentButton(document, selectionModel, InnerTube.class, trans.get("compaddbuttons.Innertube")),
				//// Coupler
				new ComponentButton(document, selectionModel, TubeCoupler.class, trans.get("compaddbuttons.Coupler")),
				//// Centering\nring
				new ComponentButton(document, selectionModel, CenteringRing.class, trans.get("compaddbuttons.Centeringring")),
				//// Bulkhead
				new ComponentButton(document, selectionModel, Bulkhead.class, trans.get("compaddbuttons.Bulkhead")),
				//// Engine\nblock
				new ComponentButton(document, selectionModel, EngineBlock.class, trans.get("compaddbuttons.Engineblock")));
		
		row++;

		////////////////////////////////////////////
		add(new JLabel(trans.get("compaddbuttons.MassComponents")), "span, gaptop unrel, wrap");

		//// Mass objects
		// NOTE: These are on the same line as the assemblies above
		addButtonGroup(row, 
				//// Parachute
				new ComponentButton(document, selectionModel, Parachute.class, trans.get("compaddbuttons.Parachute")),
				//// Streamer
				new ComponentButton(document, selectionModel, Streamer.class, trans.get("compaddbuttons.Streamer")),
				//// Shock cord
				new ComponentButton(document, selectionModel, ShockCord.class, trans.get("compaddbuttons.Shockcord")),
				//				new ComponentButton("Motor clip"),
				//				new ComponentButton("Payload"),
				//// Mass component
				new ComponentButton(document, selectionModel, MassComponent.class, trans.get("compaddbuttons.MassComponent")));

		// Align the buttons
		if (viewport != null) {
			viewport.addComponentListener(new ComponentAdapter() {
				@Override
				public void componentResized(ComponentEvent e) {
					flowButtons();
				}
			});
		}

		flowButtons();

		add(new JPanel(), "grow");

		//SwingUtilities.invokeLater(this::flowButtons);
	}
	
	
	/**
	 * Adds a buttons to the panel in a row.  Assumes.
	 *
	 * @param row    Row number
	 * @param b      List of ComponentButtons to place on the row
	 */
	private void addButtonGroup(int row, ComponentButton... b) {
		// Create a panel for this group of buttons with specific gaps
		JPanel groupPanel = new JPanel(new MigLayout("ins 0",
				"[]" + BUTTON_GAP + "[]",
				"[]"));

		int oldLen = 0;
		if (null == buttons[row]) {
			buttons[row] = new ComponentButton[b.length];
		} else {
			ComponentButton[] oldArr = buttons[row];
			oldLen = oldArr.length;
			ComponentButton[] newArr = new ComponentButton[oldLen + b.length];
			System.arraycopy(oldArr, 0, newArr, 0, oldLen);
			buttons[row] = newArr;
		}

		int dstCol = oldLen;
		int srcCol = 0;
		while (srcCol < b.length) {
			ComponentButton button = b[srcCol];
			buttons[row][dstCol] = button;

			// Set button padding
			button.setMargin(new Insets(BUTTON_PADDING, BUTTON_PADDING, BUTTON_PADDING, BUTTON_PADDING));

			groupPanel.add(button, "top, gapright " + BUTTON_GAP);
			dstCol++;
			srcCol++;
		}

		// Add the group panel to the main panel
		add(groupPanel, "wrap");
	}

	/**
	 * Calculate and apply uniform size to all buttons
	 */
	private void uniformButtonSizes() {
		int maxWidth = 0;
		int maxHeight = 0;

		// First pass: find maximum dimensions and ensure buttons have rendered
		for (ComponentButton[] buttonRow : buttons) {
			if (buttonRow == null) continue;
			for (ComponentButton button : buttonRow) {
				if (button == null) continue;
				// Force the button to calculate its preferred size
				button.setSize(button.getPreferredSize());
				Dimension prefSize = button.getPreferredSize();
				maxWidth = Math.max(maxWidth, prefSize.width);
				maxHeight = Math.max(maxHeight, prefSize.height);
			}
		}

		// Second pass: apply uniform size
		Dimension uniformSize = new Dimension(maxWidth, maxHeight);
		for (ComponentButton[] buttonRow : buttons) {
			if (buttonRow == null) continue;
			for (ComponentButton button : buttonRow) {
				if (button == null) continue;
				button.setPreferredSize(uniformSize);
				button.setMinimumSize(uniformSize);
				button.setMaximumSize(uniformSize);
			}
		}
	}
	
	
	/**
	 * Flows the buttons in all rows of the panel.
	 */
	private void flowButtons() {
		if (viewport == null)
			return;

		uniformButtonSizes();

		int availableWidth = viewport.getWidth() - 35;	// Add extra margin
		boolean anyLayoutChanged = false;

		// For each group panel
		for (Component comp : getComponents()) {
			if (comp instanceof JPanel) {
				JPanel groupPanel = (JPanel) comp;
				Component[] groupButtons = groupPanel.getComponents();

				if (groupButtons.length > 0) {
					int totalButtonWidth = groupButtons[0].getPreferredSize().width + BUTTON_GAP;
					int buttonsPerRow = Math.max(1, (availableWidth - BUTTON_GAP) / totalButtonWidth);

					MigLayout layout = (MigLayout)groupPanel.getLayout();
					String newConstraints = "ins 0, wrap " + buttonsPerRow;

					// Only update if constraints actually changed
					if (!newConstraints.equals(layout.getLayoutConstraints())) {
						layout.setLayoutConstraints(newConstraints);
						anyLayoutChanged = true;

						// Force the group panel to re-layout
						groupPanel.invalidate();
					}
				}
			}
		}

		if (anyLayoutChanged) {
			// Force complete re-layout of the entire component hierarchy
			Container parent = getParent();
			while (parent != null) {
				parent.invalidate();
				parent = parent.getParent();
			}

			// Request validation of the entire hierarchy
			SwingUtilities.invokeLater(() -> {
				Container top = getTopLevelAncestor();
				if (top != null) {
					top.validate();
					top.repaint();
				}
			});
		}
	}

	/**
	 * A button for body components. They go inside the selection when it accepts them, or next to a selected body
	 * component, as {@link ComponentInserter.Placement#BODY} describes.
	 */
	private class BodyComponentButton extends ComponentButton {
		private static final long serialVersionUID = 1574998068156786363L;

		public BodyComponentButton(Class<? extends RocketComponent> c, String text) {
			super(document, selectionModel, c, text);
		}

		@Override
		public boolean isAddable(RocketComponent selectedComponent) {
			return ComponentInserter.isAddable(componentClass, ComponentInserter.Placement.BODY, selectedComponent);
		}

		@Override
		public Pair<RocketComponent, Integer> getAdditionPosition(RocketComponent c) {
			return ComponentInserter.getAdditionPosition(document, componentClass, ComponentInserter.Placement.BODY, c);
		}
	}

	/**
	 * A button for the Stage component, which can always be added, as {@link ComponentInserter.Placement#STAGE}
	 * describes.
	 */
	private class StageButton extends ComponentButton {

		public StageButton(Class<? extends RocketComponent> c, String text) {
			super(document, selectionModel, c, text);
		}

		@Override
		public boolean isAddable(RocketComponent c) {
			return ComponentInserter.isAddable(componentClass, ComponentInserter.Placement.STAGE, c);
		}

		@Override
		public Pair<RocketComponent, Integer> getAdditionPosition(RocketComponent c) {
			return ComponentInserter.getAdditionPosition(document, componentClass, ComponentInserter.Placement.STAGE, c);
		}
	}

	/////////  Scrolling functionality
	
	@Override
	public Dimension getPreferredScrollableViewportSize() {
		return getPreferredSize();
	}
	
	
	@Override
	public int getScrollableBlockIncrement(Rectangle visibleRect,
			int orientation, int direction) {
		if (orientation == SwingConstants.VERTICAL)
			return visibleRect.height * 8 / 10;
		return 10;
	}
	
	
	@Override
	public boolean getScrollableTracksViewportHeight() {
		return false;
	}
	
	
	@Override
	public boolean getScrollableTracksViewportWidth() {
		return true;
	}
	
	
	@Override
	public int getScrollableUnitIncrement(Rectangle visibleRect,
			int orientation, int direction) {
		return 10;
	}
	
}
