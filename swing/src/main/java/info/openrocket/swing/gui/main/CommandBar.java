package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.IllegalComponentStateException;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.icons.FlatSearchIcon;
import com.formdev.flatlaf.ui.FlatLineBorder;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.main.CommandBarModel.Item;
import info.openrocket.swing.gui.main.CommandBarModel.Kind;
import info.openrocket.swing.gui.theme.UITheme;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import info.openrocket.swing.gui.util.GUIUtil;
import net.miginfocom.swing.MigLayout;

/**
 * A searchable list, opened with Ctrl+K (Cmd+K on macOS), that inserts parts into the selection, finds components and
 * runs menu commands. Parts that do not fit the selection are listed with the reason and an alternative.
 * The arrow keys move through the list, Enter runs the highlighted entry, and Escape or clicking elsewhere closes it.
 */
public class CommandBar extends JDialog {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	private static final int MAX_WIDTH = 720;
	private static final int LIST_HEIGHT = 420;
	private static final int TOP_OFFSET = 60;

	private static CommandBar openBar = null;

	private final CommandBarModel model;
	private final JTextField search;
	private final JLabel selectionLabel;
	private final JList<Item> list;
	private final DefaultListModel<Item> listModel = new DefaultListModel<>();
	private final int textWidth;
	/** Whether the bar has the redesigned window's look */
	private final boolean look;
	private JScrollPane listScroll;

	/**
	 * Returns the shortcut that opens the command bar: Ctrl+K, or Cmd+K on macOS.
	 */
	public static KeyStroke getKeyStroke() {
		return KeyStroke.getKeyStroke(KeyEvent.VK_K, GUIUtil.getMenuShortcutKeyMask());
	}

	/**
	 * Opens the command bar over the window, closing any other open command bar first.
	 */
	public static CommandBar open(Window owner, CommandBarModel model) {
		if (openBar != null) {
			openBar.dispose();
		}
		CommandBar bar = new CommandBar(owner, model);
		openBar = bar;
		bar.setVisible(true);
		bar.search.requestFocusInWindow();
		return bar;
	}

	CommandBar(Window owner, CommandBarModel model) {
		super(owner, ModalityType.MODELESS);
		this.model = model;
		this.look = owner instanceof BasicFrame frame && frame.isWorkspaceShell();
		setUndecorated(true);

		int width = Math.min(MAX_WIDTH, Math.max(400, owner.getWidth() - 80));
		// Swing draws HTML pixel widths about a third wider than screen pixels at the larger workspace font
		textWidth = look ? (width - 140) * 3 / 4 : width - 120;

		JPanel content = new JPanel(new BorderLayout());
		content.setBorder(BorderFactory.createLineBorder(UITheme.getColor(UITheme.Keys.BORDER)));

		// Search field and the selection the parts go into
		JPanel top = new JPanel(new MigLayout("fillx, ins 10 12 8 12", "[grow][]"));
		search = new JTextField();
		search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, trans.get("CommandBar.placeholder"));
		search.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, new FlatSearchIcon());
		search.getAccessibleContext().setAccessibleName(trans.get("CommandBar.placeholder"));
		search.setFont(search.getFont().deriveFont(search.getFont().getSize2D() * 1.25f));
		top.add(search, "growx");
		selectionLabel = new JLabel();
		selectionLabel.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
		top.add(selectionLabel, "wmax " + (width / 3));
		content.add(top, BorderLayout.NORTH);

		// Entries
		list = new JList<>(listModel);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setFocusable(false);
		list.setCellRenderer(new ItemRenderer());
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				int index = list.locationToIndex(e.getPoint());
				if (index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())
						&& listModel.get(index).isRunnable()) {
					list.setSelectedIndex(index);
					runSelected();
				}
			}
		});
		JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UITheme.getColor(UITheme.Keys.BORDER)));
		scroll.setPreferredSize(new Dimension(width, LIST_HEIGHT));
		content.add(scroll, BorderLayout.CENTER);

		JLabel footer = new JLabel(trans.get("CommandBar.footer"));
		footer.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
		footer.setFont(footer.getFont().deriveFont(footer.getFont().getSize2D() * 0.9f));
		footer.setBorder(BorderFactory.createEmptyBorder(4, 12, 6, 12));
		content.add(footer, BorderLayout.SOUTH);
		setContentPane(content);
		if (look) {
			styleWorkspace(content, top, scroll, footer);
		}

		search.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				refresh();
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				refresh();
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				refresh();
			}
		});
		bindKey(KeyEvent.VK_ESCAPE, "close", this::dispose);
		bindKey(KeyEvent.VK_ENTER, "run", this::runSelected);
		bindKey(KeyEvent.VK_DOWN, "next", () -> moveSelection(1));
		bindKey(KeyEvent.VK_UP, "previous", () -> moveSelection(-1));
		bindKey(KeyEvent.VK_PAGE_DOWN, "nextPage", () -> moveSelection(8));
		bindKey(KeyEvent.VK_PAGE_UP, "previousPage", () -> moveSelection(-8));

		// Close when the user clicks elsewhere
		addWindowListener(new WindowAdapter() {
			@Override
			public void windowDeactivated(WindowEvent e) {
				dispose();
			}
		});

		refresh();
		pack();
		if (look) {
			roundCorners();
		}
		Rectangle bounds = owner.getBounds();
		setLocation(bounds.x + (bounds.width - getWidth()) / 2, bounds.y + TOP_OFFSET);
		GUIUtil.getUITheme().applyThemeToRootPane(getRootPane());
	}

	/** Gives the bar the look of the redesigned window: one white card, a large search line and quiet sections. */
	private void styleWorkspace(JPanel content, JPanel top, JScrollPane scroll, JLabel footer) {
		java.awt.Color panel = WorkspaceStyle.color(Keys.PANEL);
		java.awt.Color line = WorkspaceStyle.color(Keys.LINE);
		content.setBackground(panel);
		content.setBorder(new FlatLineBorder(new java.awt.Insets(0, 0, 0, 0), WorkspaceStyle.color(Keys.INPUT_LINE),
				1, WorkspaceStyle.px(16)));
		top.setBackground(panel);
		top.setLayout(new MigLayout("fillx, ins 8 8 8 16", "[grow][]"));
		search.setFont(WorkspaceStyle.ui(17));
		search.putClientProperty(FlatClientProperties.STYLE, "borderWidth: 0; focusWidth: 0; innerFocusWidth: 0;"
				+ " innerOutlineWidth: 0; focusedBorderColor: $OR.ws.panel; borderColor: $OR.ws.panel;"
				+ " background: $OR.ws.panel; foreground: $OR.ws.ink; placeholderForeground: $OR.ws.faint");
		search.updateUI();
		search.setFont(WorkspaceStyle.ui(17));
		selectionLabel.setFont(WorkspaceStyle.mono(11.5f));
		selectionLabel.setForeground(WorkspaceStyle.color(Keys.MUTED));
		list.setBackground(panel);
		scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, line));
		listScroll = scroll;
		scroll.getViewport().setBackground(panel);
		footer.setVisible(false);
	}

	/** Rounds the corners of the card where the platform allows shaped windows. */
	private void roundCorners() {
		try {
			float arc = WorkspaceStyle.px(16f);
			setShape(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
		} catch (UnsupportedOperationException | IllegalComponentStateException e) {
			// Square corners
		}
	}

	/** The open command bar, or null */
	static CommandBar getOpenBar() {
		return openBar;
	}

	@Override
	public void dispose() {
		if (openBar == this) {
			openBar = null;
		}
		super.dispose();
	}

	private void bindKey(int keyCode, String name, Runnable action) {
		search.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), name);
		search.getActionMap().put(name, new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(ActionEvent e) {
				action.run();
			}
		});
	}

	/** Rebuilds the entries for the current search text and highlights the first one that runs. */
	void refresh() {
		selectionLabel.setText(String.format(trans.get("CommandBar.Selection"), model.getContext().getName()));
		List<Item> items = model.getItems(search.getText());
		listModel.clear();
		for (Item item : items) {
			listModel.addElement(item);
		}
		list.clearSelection();
		moveSelection(1);
		if (list.getSelectedIndex() >= 0) {
			// Show the section header above the first entry too
			list.ensureIndexIsVisible(0);
		}
		if (look && listScroll != null) {
			// The card grows and shrinks with its entries, up to the usual height
			int height = Math.min(LIST_HEIGHT, list.getPreferredSize().height + WorkspaceStyle.px(6));
			listScroll.setPreferredSize(new Dimension(listScroll.getPreferredSize().width, height));
			if (isDisplayable()) {
				pack();
				roundCorners();
			}
		}
	}

	/** Moves the highlight by the given number of runnable entries, skipping headers and entries that cannot run. */
	void moveSelection(int steps) {
		int index = list.getSelectedIndex();
		int direction = steps > 0 ? 1 : -1;
		for (int remaining = Math.abs(steps); remaining > 0; remaining--) {
			int next = index + direction;
			while (next >= 0 && next < listModel.size() && !listModel.get(next).isRunnable()) {
				next += direction;
			}
			if (next < 0 || next >= listModel.size()) {
				break;
			}
			index = next;
		}
		if (index >= 0 && index < listModel.size() && listModel.get(index).isRunnable()) {
			list.setSelectedIndex(index);
			list.ensureIndexIsVisible(index);
		}
	}

	/** Closes the command bar, then runs the highlighted entry. */
	void runSelected() {
		Item item = list.getSelectedValue();
		if (item == null || !item.isRunnable()) {
			return;
		}
		dispose();
		SwingUtilities.invokeLater(item::run);
	}

	JTextField getSearchField() {
		return search;
	}

	JList<Item> getList() {
		return list;
	}

	private static String escape(String text) {
		return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String toHex(Color color) {
		return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
	}

	/**
	 * Draws a section header, or an entry with icon, text, secondary text and a hint on the right. The highlighted
	 * entry has a bar on its left edge and the Enter hint, so it does not rely on colour alone.
	 */
	private class ItemRenderer implements ListCellRenderer<Item> {
		private final JPanel panel = new JPanel(new MigLayout("fillx, ins 5 12 5 12, hidemode 3", "[][grow][]"));
		private final JLabel icon = new JLabel();
		private final JLabel text = new JLabel();
		private final JLabel hint = new JLabel();

		ItemRenderer() {
			panel.add(icon, "aligny top");
			panel.add(text, "growx, wmin 0");
			panel.add(hint, "aligny top");
		}

		@Override
		public Component getListCellRendererComponent(JList<? extends Item> list, Item item, int index,
													  boolean selected, boolean focused) {
			if (look) {
				return workspaceCell(item, index, selected);
			}
			Color background = selected ? UITheme.getColor(UITheme.Keys.TEXT_SELECTION_BACKGROUND) : list.getBackground();
			Color foreground = selected ? UITheme.getColor(UITheme.Keys.TEXT_SELECTION_FOREGROUND) : list.getForeground();
			Color dim = selected ? foreground : UITheme.getColor(UITheme.Keys.TEXT_DIM);
			panel.setBackground(background);
			panel.setBorder(selected ? BorderFactory.createMatteBorder(0, 4, 0, 0, foreground)
					: BorderFactory.createEmptyBorder(0, 4, 0, 0));
			text.setForeground(foreground);
			hint.setForeground(dim);
			Font font = list.getFont();
			text.setFont(font);

			if (item.getKind() == Kind.HEADER) {
				icon.setVisible(false);
				hint.setVisible(false);
				text.setText(item.getTitle().toUpperCase(Locale.getDefault()));
				text.setForeground(UITheme.getColor(UITheme.Keys.TEXT_DIM));
				text.setFont(font.deriveFont(Font.BOLD, font.getSize2D() * 0.85f));
				panel.setBorder(BorderFactory.createEmptyBorder(index == 0 ? 2 : 8, 4, 0, 0));
				return panel;
			}

			icon.setIcon(item.getIcon());
			icon.setVisible(item.getIcon() != null);
			String dimHex = toHex(dim);
			if (item.getKind() == Kind.NOT_HERE) {
				// Title and reason wrap; the alternative is underlined like a link
				Color textColor = item.isRunnable() ? foreground : UITheme.getColor(UITheme.Keys.TEXT_DIM);
				StringBuilder html = new StringBuilder("<html><div style='width:").append(textWidth).append("px'>")
						.append("<span style='color:").append(toHex(textColor)).append("'>")
						.append(escape(item.getTitle())).append(": ").append(escape(item.getDetail()))
						.append("</span>");
				if (item.getHint() != null) {
					Color link = selected ? foreground : UIManager.getColor("Component.linkColor");
					html.append(" <u style='color:").append(toHex(link != null ? link : foreground)).append("'>")
							.append(escape(item.getHint())).append("</u>");
				}
				text.setText(html.append("</div></html>").toString());
				hint.setVisible(selected);
				hint.setText(trans.get("CommandBar.hint.Enter"));
				return panel;
			}

			String detail = item.getDetail() == null ? "" :
					"&nbsp;&nbsp;<span style='color:" + dimHex + "'>" + escape(item.getDetail()) + "</span>";
			text.setText("<html>" + escape(item.getTitle()) + detail + "</html>");
			String hintText = selected ? trans.get("CommandBar.hint.Enter") : item.getHint();
			if (selected && item.getHint() != null) {
				hintText = item.getHint() + "  " + hintText;
			}
			hint.setText(hintText);
			hint.setVisible(hintText != null);
			return panel;
		}

		/** A row in the redesigned look: caps section titles with a rule above, keycap hints, a soft highlight. */
		private Component workspaceCell(Item item, int index, boolean selected) {
			Color panelColor = WorkspaceStyle.color(Keys.PANEL);
			Color ink = WorkspaceStyle.color(Keys.INK);
			Color muted = WorkspaceStyle.color(Keys.MUTED);
			Color line = WorkspaceStyle.color(Keys.LINE);
			icon.setIcon(null);
			icon.setVisible(true);
			hint.setFont(WorkspaceStyle.mono(11));
			hint.setForeground(WorkspaceStyle.color(Keys.INK2));
			hint.setBorder(new FlatLineBorder(new java.awt.Insets(1, 6, 1, 6), WorkspaceStyle.color(Keys.INPUT_LINE),
					1, WorkspaceStyle.px(6)));
			panel.setBackground(selected ? WorkspaceStyle.color(Keys.ACCENT_SOFT) : panelColor);
			if (item.getKind() == Kind.HEADER) {
				hint.setVisible(false);
				text.setText(item.getTitle().toUpperCase(Locale.getDefault()));
				text.setForeground(muted);
				text.setFont(WorkspaceStyle.capsFont(10.5f));
				panel.setBorder(BorderFactory.createCompoundBorder(
						BorderFactory.createMatteBorder(index == 0 ? 0 : 1, 0, 0, 0, line),
						BorderFactory.createEmptyBorder(WorkspaceStyle.px(index == 0 ? 4 : 6), WorkspaceStyle.px(2),
								0, 0)));
				return panel;
			}
			int bar = WorkspaceStyle.px(3);
			panel.setBorder(BorderFactory.createCompoundBorder(selected
					? BorderFactory.createMatteBorder(0, bar, 0, 0, WorkspaceStyle.color(Keys.ACCENT))
					: BorderFactory.createEmptyBorder(0, bar, 0, 0),
					BorderFactory.createEmptyBorder(WorkspaceStyle.px(3), 0, WorkspaceStyle.px(3), 0)));
			text.setFont(WorkspaceStyle.ui(13.5f));
			text.setForeground(ink);
			String mutedHex = toHex(muted);
			if (item.getKind() == Kind.NOT_HERE) {
				Color textColor = item.isRunnable() ? ink : muted;
				StringBuilder html = new StringBuilder("<html><div style='width:").append(textWidth).append("px'>")
						.append("<span style='color:").append(toHex(textColor)).append("'>")
						.append(escape(item.getTitle())).append(": ").append(escape(item.getDetail()))
						.append("</span>");
				if (item.getHint() != null) {
					html.append(" <u style='color:").append(toHex(WorkspaceStyle.color(Keys.ACCENT))).append("'>")
							.append(escape(item.getHint())).append("</u>");
				}
				text.setText(html.append("</div></html>").toString());
				hint.setVisible(selected);
				hint.setText(trans.get("CommandBar.hint.Enter"));
				return panel;
			}
			String title = selected ? "<b>" + escape(item.getTitle()) + "</b>" : escape(item.getTitle());
			String detail = item.getDetail() == null ? "" :
					" <span style='color:" + mutedHex + "'>" + escape(item.getDetail()) + "</span>";
			text.setText("<html>" + title + detail + "</html>");
			String hintText = selected ? trans.get("CommandBar.hint.Enter") : item.getHint();
			hint.setText(hintText);
			hint.setVisible(hintText != null);
			return panel;
		}
	}
}
