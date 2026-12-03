package info.openrocket.swing.gui.main;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.ComponentChangeListener;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.main.ComponentInserter.PartType;
import info.openrocket.swing.gui.main.ComponentInserter.Placement;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import net.miginfocom.swing.MigLayout;

/**
 * A short list of the parts that can be added to the selected component, replacing the full grid of component add
 * buttons. It shows the parts that fit inside the selection and, for a selected body component or stage, the body
 * parts or stage that go next to it. Everything else is in the command bar, which a button here opens.
 */
public class AddPartsPanel extends JPanel implements Scrollable {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	private static final int GAP = 6;

	private final OpenRocketDocument document;
	private final TreeSelectionModel selectionModel;

	private final JLabel insideTitle = new JLabel();
	private final JPanel insideButtons = new JPanel();
	private final JLabel nothingInside = new JLabel();
	private final JLabel nextToTitle = new JLabel();
	private final JPanel nextToButtons = new JPanel();

	private final List<JButton> buttons = new ArrayList<>();
	private RocketComponent shownComponent;
	private String shownName;
	private int columns = 0;
	/** Whether this is the outline's compact list: text buttons in three columns and a hint instead of a button */
	private final boolean compact;

	/**
	 * @param openCommandBar opens the command bar, for the parts and commands this list leaves out
	 */
	public AddPartsPanel(OpenRocketDocument document, TreeSelectionModel selectionModel, Runnable openCommandBar) {
		this(document, selectionModel, openCommandBar, false);
	}

	/**
	 * @param openCommandBar opens the command bar, for the parts and commands this list leaves out
	 * @param compact	whether to show the outline's compact list: text buttons in three columns, and a hint that
	 * 					names the command bar's shortcut instead of a button
	 */
	public AddPartsPanel(OpenRocketDocument document, TreeSelectionModel selectionModel, Runnable openCommandBar,
			boolean compact) {
		super(new MigLayout(compact ? "fillx, ins 0, gapy 8, hidemode 3" : "fillx, ins 6 8 8 8, hidemode 3",
				"[grow]"));
		this.document = document;
		this.selectionModel = selectionModel;
		this.compact = compact;
		setOpaque(!compact);

		for (JLabel title : List.of(insideTitle, nextToTitle)) {
			if (compact) {
				title.setFont(WorkspaceStyle.capsFont(10.5f));
				title.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
			} else {
				title.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
				title.setFont(title.getFont().deriveFont(Font.BOLD));
			}
		}
		nothingInside.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
		if (compact) {
			insideButtons.setOpaque(false);
			nextToButtons.setOpaque(false);
			nothingInside.setFont(WorkspaceStyle.ui(11.5f));
			nothingInside.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
		}

		add(insideTitle, "wrap");
		add(insideButtons, "growx, wrap");
		add(nothingInside, "wrap");
		add(nextToTitle, compact ? "gaptop 4, wrap" : "gaptop unrel, wrap");
		add(nextToButtons, "growx, wrap");

		String shortcut = CommandBarModel.getShortcutText(CommandBar.getKeyStroke());
		if (compact) {
			JTextArea hint = new JTextArea(String.format(trans.get("AddParts.hint"), shortcut));
			hint.setEditable(false);
			hint.setFocusable(false);
			hint.setOpaque(false);
			hint.setLineWrap(true);
			hint.setWrapStyleWord(true);
			hint.setFont(WorkspaceStyle.ui(11.5f));
			hint.setForeground(WorkspaceStyle.color(WorkspaceStyle.Keys.MUTED));
			hint.setBorder(null);
			add(hint, "growx, w 10:10:max, wrap");
		} else {
			JButton commandBar = new JButton(String.format(trans.get("AddParts.openCommandBar"), shortcut));
			commandBar.setHorizontalAlignment(SwingConstants.LEFT);
			commandBar.addActionListener(e -> openCommandBar.run());
			add(commandBar, "gaptop unrel, growx, wrap");
		}

		selectionModel.addTreeSelectionListener(e -> update());
		ComponentChangeListener changeListener = e -> update();
		document.getRocket().addComponentChangeListener(changeListener);
		addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				layoutButtons();
			}
		});
		update();
	}

	/**
	 * Returns the component parts are added to: the lead selected component, or the rocket if nothing is selected.
	 */
	private RocketComponent getContext() {
		TreePath path = selectionModel.getSelectionPath();
		if (path != null && path.getLastPathComponent() instanceof RocketComponent c) {
			return c;
		}
		return document.getRocket();
	}

	/**
	 * Returns the parts that go inside the component.
	 */
	static List<PartType> getPartsInside(RocketComponent context) {
		List<PartType> parts = new ArrayList<>();
		for (PartType part : ComponentInserter.PARTS) {
			if (ComponentInserter.fitsInside(part.getComponentClass(), context)) {
				parts.add(part);
			}
		}
		return parts;
	}

	/**
	 * Returns the parts that go next to the component: body parts next to a body component, and a new stage after
	 * a selected stage.
	 */
	static List<PartType> getPartsNextTo(RocketComponent context) {
		List<PartType> parts = new ArrayList<>();
		boolean stageSelected = context instanceof AxialStage && !(context instanceof ParallelStage);
		for (PartType part : ComponentInserter.PARTS) {
			if (!ComponentInserter.isAddable(part, context)
					|| ComponentInserter.fitsInside(part.getComponentClass(), context)) {
				continue;
			}
			if (part.getPlacement() != Placement.STAGE || stageSelected) {
				parts.add(part);
			}
		}
		return parts;
	}

	/** Rebuilds the lists when the selection, its name or what fits in it has changed. */
	void update() {
		RocketComponent context = getContext();
		String name = context.getName();
		if (context == shownComponent && name.equals(shownName)) {
			return;
		}
		shownComponent = context;
		shownName = name;
		List<PartType> inside = getPartsInside(context);
		List<PartType> nextTo = getPartsNextTo(context);
		insideTitle.setText(String.format(trans.get("AddParts.Into"), name).toUpperCase(Locale.getDefault()));
		insideTitle.setVisible(!compact || !inside.isEmpty());
		nothingInside.setText(String.format(trans.get("AddParts.Nothing"), name));
		nothingInside.setVisible(inside.isEmpty());
		nextToTitle.setText(String.format(trans.get("AddParts.NextTo"), name).toUpperCase(Locale.getDefault()));
		nextToTitle.setVisible(!nextTo.isEmpty());
		nextToButtons.setVisible(!nextTo.isEmpty());

		buttons.clear();
		fill(insideButtons, inside);
		fill(nextToButtons, nextTo);
		columns = 0;
		layoutButtons();
		revalidate();
		repaint();
	}

	private void fill(JPanel panel, List<PartType> parts) {
		panel.removeAll();
		panel.setLayout(new MigLayout("ins 0, gap " + gap()));
		for (PartType part : parts) {
			JButton button;
			if (compact) {
				button = WorkspaceStyle.toolButton(new JButton(part.getName()), 11.5f);
			} else {
				button = new JButton(part.getName(), ComponentIcons.getSmallIcon(part.getComponentClass()));
				button.setHorizontalAlignment(SwingConstants.LEFT);
			}
			button.putClientProperty("part", part);
			PartDrop.enableDrag(button, part);
			button.setToolTipText(trans.get("AddParts.dragTip"));
			button.addActionListener(e -> ComponentInserter.insert(document, selectionModel, part, getContext(), button));
			panel.add(button, "growx");
			buttons.add(button);
		}
	}

	private int gap() {
		return compact ? WorkspaceStyle.px(4) : GAP;
	}

	/**
	 * Wraps the buttons into as many equal columns as fit the width; the compact list has at most three, as in the
	 * mockups, and fewer when the outline is too narrow for three whole buttons.
	 */
	private void layoutButtons() {
		int widest = 1;
		for (JButton button : buttons) {
			widest = Math.max(widest, button.getPreferredSize().width);
		}
		int available = getWidth() - (compact ? 0 : 20);
		int fit = available <= 0 ? (compact ? 3 : 2) : Math.max(1, (available + gap()) / (widest + gap()));
		if (compact) {
			fit = Math.min(3, fit);
		}
		if (fit == columns) {
			return;
		}
		columns = fit;
		for (JPanel panel : List.of(insideButtons, nextToButtons)) {
			StringBuilder columnConstraints = new StringBuilder();
			for (int i = 0; i < columns; i++) {
				columnConstraints.append(compact ? "[fill, grow, sizegroup addparts, 10:10:max]"
						: "[fill, sizegroup addparts]");
			}
			((MigLayout) panel.getLayout()).setLayoutConstraints("ins 0, gap " + gap() + ", wrap " + columns
					+ (compact ? ", fillx" : ""));
			((MigLayout) panel.getLayout()).setColumnConstraints(columnConstraints.toString());
			panel.revalidate();
		}
	}

	/** Returns the parts that the buttons add, inside and next to the selection, in display order. */
	List<PartType> getShownParts() {
		List<PartType> parts = new ArrayList<>();
		for (JButton button : buttons) {
			parts.add((PartType) button.getClientProperty("part"));
		}
		return parts;
	}

	/** Returns the button that adds the part, or null if the part is not shown. */
	JButton getButton(PartType part) {
		for (JButton button : buttons) {
			if (button.getClientProperty("part") == part) {
				return button;
			}
		}
		return null;
	}

	/////////  Scrolling functionality

	@Override
	public Dimension getPreferredScrollableViewportSize() {
		return getPreferredSize();
	}

	@Override
	public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
		return 10;
	}

	@Override
	public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
		return orientation == SwingConstants.VERTICAL ? visibleRect.height * 8 / 10 : 10;
	}

	@Override
	public boolean getScrollableTracksViewportWidth() {
		return true;
	}

	@Override
	public boolean getScrollableTracksViewportHeight() {
		return false;
	}
}
