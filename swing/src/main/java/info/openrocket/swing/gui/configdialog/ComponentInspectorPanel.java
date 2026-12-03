package info.openrocket.swing.gui.configdialog;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JViewport;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.ComponentChangeEvent;
import info.openrocket.core.rocketcomponent.ComponentChangeListener;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.scalefigure.RocketPanel;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.main.componenttree.ComponentTreeModel;
import info.openrocket.swing.gui.util.GUIUtil;
import info.openrocket.swing.gui.util.SwingPreferences;

/**
 * Edits the selected components in a panel docked in the main window, as an alternative to
 * {@link ComponentConfigDialog}. It hosts the same {@link RocketComponentConfig} panels, with their tabs shown as
 * collapsible sections in one column and without OK or Cancel: edits apply immediately, and each visit to a field
 * becomes one undo step.
 * <p>
 * Selecting several components of the same type edits them together, like a multi-component edit in the dialog.
 * The other selected components are attached to the first as config listeners, which repeat every change made to it.
 * Unlike the dialog, the inspector is always open, so it attaches them only while the user works in the inspector
 * (or in a dialog opened from it). Otherwise, an action applied to each selected component, such as hiding them,
 * would reach the other components twice.
 */
public class ComponentInspectorPanel extends JPanel implements ComponentChangeListener, TreeSelectionListener {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	/** Below this width the inspector counts as collapsed, and is reopened when the user asks to edit a component */
	public static final int MIN_VISIBLE_WIDTH = 100;
	/** The default share of the window width given to the inspector */
	private static final double DEFAULT_WIDTH_FRACTION = 0.38;
	/** The narrowest the inspector is made to fit a window, so its fields and labels stay readable */
	private static final int MIN_FIT_WIDTH = 320;
	/** The widest the inspector is made by default, as in the mockups */
	private static final int MAX_DEFAULT_WIDTH = 480;
	/** The largest share of the window the inspector takes, so the drawing keeps room */
	private static final double MAX_WIDTH_FRACTION = 0.4;

	private final OpenRocketDocument document;
	private final TreeSelectionModel selectionModel;
	private final PropertyChangeListener focusListener = this::focusOwnerChanged;
	private final AWTEventListener mouseListener = this::mouseEventDispatched;
	private final ChangeListener menuListener = this::menuSelectionChanged;
	private final ScrollableHolder holder;
	private final JLabel noSelectionLabel;

	private RocketComponentConfig configurator = null;
	/** Whether to use the look of the main window's workspace shell */
	private boolean workspaceLook = false;
	private RocketPanel contributionSource = null;
	private PartEffectPanel effectPanel = null;
	private final Runnable contributionListener = this::updateEffect;
	/** The component the configurator edits */
	private RocketComponent component = null;
	/** The other selected components, edited together with the component through its config listeners */
	private List<RocketComponent> otherComponents = new ArrayList<>();
	private boolean configListenersAttached = false;
	private List<UUID> shownIDs = new ArrayList<>();

	private boolean rebuildScheduled = false;
	private boolean structureChanged = false;
	private boolean ignoreSelectionEvents = false;
	/** A newly added component for which the parts library should be opened once it is shown */
	private RocketComponent openPartsLibraryFor = null;

	public ComponentInspectorPanel(OpenRocketDocument document, TreeSelectionModel selectionModel) {
		super(new BorderLayout());
		this.document = document;
		this.selectionModel = selectionModel;

		holder = new ScrollableHolder();
		JScrollPane scrollPane = new JScrollPane(holder);
		scrollPane.setBorder(null);
		scrollPane.getVerticalScrollBar().setUnitIncrement(16);
		scrollPane.getHorizontalScrollBar().setUnitIncrement(16);
		add(scrollPane, BorderLayout.CENTER);

		noSelectionLabel = new JLabel("<html><div style='text-align: center'>" +
				trans.get("ComponentInspector.lbl.NoSelection") + "</div></html>", SwingConstants.CENTER);

		selectionModel.addTreeSelectionListener(this);
		document.getRocket().addComponentChangeListener(this);
		KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.addPropertyChangeListener("permanentFocusOwner", focusListener);
		Toolkit.getDefaultToolkit().addAWTEventListener(mouseListener, AWTEvent.MOUSE_EVENT_MASK);
		MenuSelectionManager.defaultManager().addChangeListener(menuListener);

		rebuild();
	}

	/**
	 * Stop listening to the document, the selection, the focus and the mouse. Call this when the window closes.
	 */
	public void dispose() {
		selectionModel.removeTreeSelectionListener(this);
		document.getRocket().removeComponentChangeListener(this);
		KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.removePropertyChangeListener("permanentFocusOwner", focusListener);
		Toolkit.getDefaultToolkit().removeAWTEventListener(mouseListener);
		MenuSelectionManager.defaultManager().removeChangeListener(menuListener);
		if (contributionSource != null) {
			contributionSource.removeContributionListener(contributionListener);
		}
		removeConfigurator();
	}

	/**
	 * Show, for each part, what it does to the flight, using the contributions that this drawing calculates.
	 */
	public void setContributionSource(RocketPanel source) {
		if (contributionSource != null) {
			contributionSource.removeContributionListener(contributionListener);
		}
		contributionSource = source;
		if (source != null) {
			source.addContributionListener(contributionListener);
		}
		rebuild();
	}

	/** Use the look of the main window's workspace shell for the panels shown from now on. */
	public void setWorkspaceLook(boolean workspaceLook) {
		this.workspaceLook = workspaceLook;
		holder.fitWidth = workspaceLook;
		if (workspaceLook) {
			holder.setBackground(info.openrocket.swing.gui.theme.WorkspaceStyle.color(
					info.openrocket.swing.gui.theme.WorkspaceStyle.Keys.PANEL));
		}
		rebuild();
	}

	private void updateEffect() {
		if (effectPanel != null && component != null && contributionSource != null) {
			effectPanel.update(component, contributionSource.getContributionData());
			effectPanel.requestSensitivity(document, component, contributionSource.getContributionData());
		}
	}

	PartEffectPanel getEffectPanel() {
		return effectPanel;
	}

	/**
	 * Show a component the user asked to edit, selecting it if it is not selected yet.
	 *
	 * @param c					the component to show.
	 * @param isNewComponent	whether the component was just added; if so, the parts library may open for it.
	 */
	public void showComponent(RocketComponent c, boolean isNewComponent) {
		if (isNewComponent) {
			openPartsLibraryFor = c;
		}
		ensureVisible();
		if (!getSelectedComponents().contains(c)) {
			selectionModel.setSelectionPath(ComponentTreeModel.makeTreePath(c));
		} else if (rebuildScheduled || c != component) {
			scheduleRebuild();
		} else {
			openPartsLibraryIfRequested();
		}
	}

	/**
	 * Returns the configuration panel currently shown, or null if nothing is selected.
	 */
	RocketComponentConfig getConfigurator() {
		return configurator;
	}

	/**
	 * Returns the component the shown configuration panel edits, or null if nothing is selected.
	 */
	RocketComponent getComponent() {
		return component;
	}

	@Override
	public void valueChanged(TreeSelectionEvent e) {
		if (!ignoreSelectionEvents) {
			scheduleRebuild();
		}
	}

	@Override
	public void componentChanged(ComponentChangeEvent e) {
		if (e.isTreeChange() || e.isUndoChange()) {
			// The component may have been removed or, after an undo, replaced by a copy with the same ID
			structureChanged = true;
			scheduleRebuild();
		} else if (configurator != null) {
			configurator.updateFields();
		}
	}

	/**
	 * Rebuild later, once the current change or selection is complete. Several requests are merged into one rebuild.
	 */
	private void scheduleRebuild() {
		if (rebuildScheduled) {
			return;
		}
		rebuildScheduled = true;
		SwingUtilities.invokeLater(this::rebuild);
	}

	/**
	 * Show the configuration panel for the current selection.
	 */
	void rebuild() {
		rebuildScheduled = false;
		boolean restoreSelection = structureChanged;
		structureChanged = false;

		List<RocketComponent> selected = getSelectedComponents();
		if (selected.isEmpty() && restoreSelection) {
			// A structure change clears the tree selection; keep showing the same components if they still exist
			selected = findShownComponents();
			if (!selected.isEmpty()) {
				selectWithoutRebuild(selected);
			}
		}

		if (!restoreSelection && configurator != null && isShowing(selected)) {
			openPartsLibraryIfRequested();
			return;
		}

		removeConfigurator();

		if (selected.isEmpty()) {
			shownIDs = new ArrayList<>();
			holder.add(noSelectionLabel, BorderLayout.CENTER);
		} else {
			component = selected.get(0);
			otherComponents = new ArrayList<>(selected.subList(1, selected.size()));
			component.clearConfigListeners();

			// The panel decides from the config listeners which fields to show, so attach them while building it
			attachConfigListeners();
			configurator = ComponentConfigDialog.createConfigPanel(document, component, null);
			configurator.showTabsAsSections();
			if (workspaceLook) {
				configurator.useWorkspaceLook();
			}
			if (contributionSource != null) {
				effectPanel = new PartEffectPanel();
				configurator.addInspectorSection(trans.get("ComponentInspector.section.Effect"), effectPanel, true);
				updateEffect();
			}
			configurator.updateFields();
			if (!isInside(KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner())) {
				detachConfigListeners();
			}
			holder.add(configurator, BorderLayout.CENTER);

			shownIDs = new ArrayList<>();
			for (RocketComponent c : selected) {
				shownIDs.add(c.getID());
			}
		}

		holder.revalidate();
		holder.repaint();
		openPartsLibraryIfRequested();
	}

	/**
	 * Returns whether the current configuration panel edits exactly these components, in this order.
	 */
	private boolean isShowing(List<RocketComponent> selected) {
		return !selected.isEmpty() && selected.get(0) == component &&
				otherComponents.equals(selected.subList(1, selected.size()));
	}

	private void removeConfigurator() {
		effectPanel = null;
		if (configurator != null) {
			configurator.clearConfigListeners();
			configurator.invalidateMe();
			GUIUtil.setNullModels(configurator);
			configurator = null;
		}
		detachConfigListeners();
		if (component != null) {
			component.clearConfigListeners();
			component = null;
		}
		otherComponents = new ArrayList<>();
		holder.removeAll();
	}

	/**
	 * Returns the selected components that are still part of the rocket, in selection order.
	 */
	private List<RocketComponent> getSelectedComponents() {
		List<RocketComponent> result = new ArrayList<>();
		TreePath[] paths = selectionModel.getSelectionPaths();
		if (paths == null) {
			return result;
		}
		Rocket rocket = document.getRocket();
		for (TreePath path : paths) {
			if (path.getLastPathComponent() instanceof RocketComponent c && rocket.findComponent(c.getID()) == c) {
				result.add(c);
			}
		}
		return result;
	}

	/**
	 * Returns the rocket's current components with the IDs of the components shown last.
	 */
	private List<RocketComponent> findShownComponents() {
		List<RocketComponent> result = new ArrayList<>();
		Rocket rocket = document.getRocket();
		for (UUID id : shownIDs) {
			RocketComponent c = rocket.findComponent(id);
			if (c != null) {
				result.add(c);
			}
		}
		return result;
	}

	private void selectWithoutRebuild(List<RocketComponent> components) {
		TreePath[] paths = new TreePath[components.size()];
		for (int i = 0; i < paths.length; i++) {
			paths[i] = ComponentTreeModel.makeTreePath(components.get(i));
		}
		ignoreSelectionEvents = true;
		try {
			selectionModel.setSelectionPaths(paths);
		} finally {
			ignoreSelectionEvents = false;
		}
	}

	private void openPartsLibraryIfRequested() {
		RocketComponent c = openPartsLibraryFor;
		if (c == null || c != component || configurator == null) {
			return;
		}
		openPartsLibraryFor = null;

		SwingPreferences preferences = (SwingPreferences) Application.getPreferences();
		if (c.getPresetType() != null &&
				preferences.getBoolean(c.getComponentName() + "AlwaysOpenPreset", true) &&
				preferences.isAutoOpenPartsLibrary() &&
				otherComponents.isEmpty()) {
			configurator.selectPreset();
		}
	}

	/**
	 * Reopen the inspector if the user collapsed it with the split pane divider.
	 */
	private void ensureVisible() {
		if (getParent() instanceof JSplitPane split && getWidth() < MIN_VISIBLE_WIDTH) {
			split.setDividerLocation(split.getWidth() - getDefaultWidth(split.getWidth()) - split.getDividerSize());
		}
	}

	/**
	 * Returns the default width of the inspector in a window of the given width.
	 */
	public static int getDefaultWidth(int windowWidth) {
		return fitWidth(-1, windowWidth);
	}

	/**
	 * Returns the width to give the inspector in a window of the given width: the width the user chose, or the
	 * default if there is none, kept between a readable minimum and a share of the window that leaves room for the
	 * drawing.
	 *
	 * @param preferred	the width the user chose, or a negative value for the default
	 */
	public static int fitWidth(int preferred, int windowWidth) {
		int min = WorkspaceStyle.px(MIN_FIT_WIDTH);
		int max = Math.max(min, (int) (windowWidth * MAX_WIDTH_FRACTION));
		int width = preferred >= 0 ? preferred
				: Math.min(WorkspaceStyle.px(MAX_DEFAULT_WIDTH), (int) (windowWidth * DEFAULT_WIDTH_FRACTION));
		return Math.max(min, Math.min(width, max));
	}

	/**
	 * When focus moves to a field of the configuration panel, start a new undo step, so that undo reverts the edits
	 * of one field at a time.
	 */
	private void focusOwnerChanged(PropertyChangeEvent e) {
		if (!(e.getNewValue() instanceof Component c)) {
			return;
		}
		if (configurator != null && SwingUtilities.isDescendingFrom(c, configurator)) {
			// Run after any edit that the previous field commits when it loses focus (formatted text fields commit
			// later in the event queue), so that edit stays in the previous field's undo step.
			SwingUtilities.invokeLater(() -> {
				attachConfigListeners();
				markUndoBoundary();
			});
		} else if (isInOwnWindow(c)) {
			// Also run after that commit, so that the previous field's edit still reaches all selected components
			SwingUtilities.invokeLater(this::detachConfigListeners);
		}
	}

	/**
	 * A mouse press in the inspector starts working in it; a press elsewhere in the window, e.g. on a toolbar button,
	 * may start an action on the selected components.
	 */
	private void mouseEventDispatched(AWTEvent e) {
		if (e.getID() != MouseEvent.MOUSE_PRESSED || !(e.getSource() instanceof Component c)) {
			return;
		}
		if (isInside(c)) {
			attachConfigListeners();
		} else if (isInOwnWindow(c)) {
			detachConfigListeners();
		}
	}

	/**
	 * Opening the window's menus may start an action on the selected components. Popups of the inspector's own
	 * fields, such as combo box lists, are part of working in the inspector.
	 */
	private void menuSelectionChanged(ChangeEvent e) {
		MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
		if (path.length == 0) {
			return;
		}
		Component root = path[0].getComponent();
		Component invoker = root instanceof JPopupMenu popup ? popup.getInvoker() : root;
		if (!isInside(invoker) && isInOwnWindow(invoker)) {
			detachConfigListeners();
		}
	}

	private boolean isInside(Component c) {
		return c != null && SwingUtilities.isDescendingFrom(c, this);
	}

	/**
	 * Returns whether the component is in the inspector's window, rather than in another window such as a dialog
	 * opened from the inspector.
	 */
	private boolean isInOwnWindow(Component c) {
		Window window = SwingUtilities.getWindowAncestor(this);
		return c != null && window != null && (c == window || SwingUtilities.getWindowAncestor(c) == window);
	}

	/**
	 * Let edits to the shown component reach the other selected components.
	 */
	private void attachConfigListeners() {
		if (configListenersAttached || component == null || otherComponents.isEmpty()) {
			return;
		}
		for (RocketComponent c : otherComponents) {
			c.clearConfigListeners();
			component.addConfigListener(c);
		}
		configListenersAttached = true;
		if (configurator != null) {
			configurator.updateFields();
		}
	}

	private void detachConfigListeners() {
		if (!configListenersAttached) {
			return;
		}
		if (component != null) {
			component.clearConfigListeners();
		}
		configListenersAttached = false;
	}

	/**
	 * Returns whether edits to the shown component currently reach the other selected components.
	 */
	boolean isConfigListenersAttached() {
		return configListenersAttached;
	}

	/**
	 * End the current undo step and start a new one for edits to the shown component.
	 */
	void markUndoBoundary() {
		if (component == null) {
			return;
		}
		if (otherComponents.isEmpty()) {
			document.addUndoPosition(trans.get("ComponentCfgDlg.Modify") + " " + component.getComponentName());
		} else {
			document.addUndoPosition(trans.get("ComponentCfgDlg.ModifyComponents"));
		}
	}

	/**
	 * Holds the configuration panel in the scroll pane. The panel fills the viewport when there is room for it, and
	 * scrolls when the viewport is smaller than the panel's preferred size.
	 */
	private static class ScrollableHolder extends JPanel implements Scrollable {
		private static final long serialVersionUID = 1L;

		ScrollableHolder() {
			super(new BorderLayout());
		}

		@Override
		public Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
			return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
		}

		/** Whether the panel always fits the viewport's width, as one column that only scrolls down */
		boolean fitWidth = false;

		@Override
		public boolean getScrollableTracksViewportWidth() {
			return fitWidth
					|| getParent() instanceof JViewport viewport && viewport.getWidth() >= getPreferredSize().width;
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return getParent() instanceof JViewport viewport && viewport.getHeight() >= getPreferredSize().height;
		}
	}
}
