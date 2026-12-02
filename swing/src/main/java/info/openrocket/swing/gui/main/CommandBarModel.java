package info.openrocket.swing.gui.main;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.main.ComponentInserter.PartType;
import info.openrocket.swing.gui.main.ComponentInserter.Placement;
import info.openrocket.swing.gui.main.componenttree.ComponentTreeModel;

/**
 * The entries of the command bar for a search text: parts to insert into or next to the selection, parts that do
 * not fit with the reason and an alternative, components to select, and commands of the window's menus.
 */
public class CommandBarModel {
	private static final Translator trans = Application.getTranslator();

	public enum Kind {
		/** A section title; never runs. */
		HEADER,
		/** Inserts a part into or next to the selection. */
		INSERT,
		/** A part that does not fit the selection, with the reason and, if any, an alternative that runs. */
		NOT_HERE,
		/** Selects a component. */
		FIND,
		/** Runs a menu command. */
		ACTION
	}

	/** One line of the command bar. */
	public static final class Item {
		private final Kind kind;
		private final String title;
		private final String detail;
		private final String hint;
		private final Icon icon;
		private final Runnable action;

		Item(Kind kind, String title, String detail, String hint, Icon icon, Runnable action) {
			this.kind = kind;
			this.title = title;
			this.detail = detail;
			this.hint = hint;
			this.icon = icon;
			this.action = action;
		}

		public Kind getKind() {
			return kind;
		}

		/** The main text: a section title, part, component or command name, or for NOT_HERE the part and target. */
		public String getTitle() {
			return title;
		}

		/** Secondary text, or null: for NOT_HERE the reason, for FIND the type and parent. */
		public String getDetail() {
			return detail;
		}

		/** Text for the right edge, such as a keyboard shortcut, or null. For NOT_HERE, the alternative's label. */
		public String getHint() {
			return hint;
		}

		public Icon getIcon() {
			return icon;
		}

		/** Whether the entry can be chosen. Headers and parts without an alternative cannot. */
		public boolean isRunnable() {
			return action != null;
		}

		public void run() {
			if (action != null) {
				action.run();
			}
		}

		@Override
		public String toString() {
			return kind + " " + title;
		}
	}

	/** A command from the window's menus. */
	public record Command(String name, String path, KeyStroke accelerator, Runnable action) {
	}

	private final OpenRocketDocument document;
	private final TreeSelectionModel selectionModel;
	private final Component invoker;
	private final Supplier<List<Command>> commands;

	/**
	 * @param invoker	the component that owns any editor or question that inserting a part opens
	 * @param commands	the commands to offer; asked again for each search
	 */
	public CommandBarModel(OpenRocketDocument document, TreeSelectionModel selectionModel, Component invoker,
						   Supplier<List<Command>> commands) {
		this.document = document;
		this.selectionModel = selectionModel;
		this.invoker = invoker;
		this.commands = commands;
	}

	/**
	 * Returns the component that parts are inserted into or next to: the lead selected component, or the rocket if
	 * nothing is selected.
	 */
	public RocketComponent getContext() {
		TreePath path = selectionModel.getSelectionPath();
		if (path != null && path.getLastPathComponent() instanceof RocketComponent c) {
			return c;
		}
		return document.getRocket();
	}

	/**
	 * Returns the entries that match the search text. Each word of the search must appear in an entry. An empty
	 * search lists what can be inserted and all commands.
	 */
	public List<Item> getItems(String query) {
		String[] words = query == null ? new String[0] : query.trim().toLowerCase(Locale.ROOT).split("\\s+");
		if (words.length == 1 && words[0].isEmpty()) {
			words = new String[0];
		}
		boolean searching = words.length > 0;
		RocketComponent context = getContext();
		String contextName = context.getName();

		List<Item> inside = new ArrayList<>();
		List<Item> nextTo = new ArrayList<>();
		List<Item> notHere = new ArrayList<>();
		for (PartType part : ComponentInserter.PARTS) {
			if (!matches(words, part.getName(), trans.get(part.getButtonKey()))) {
				continue;
			}
			Icon icon = ComponentIcons.getSmallIcon(part.getComponentClass());
			if (ComponentInserter.isAddable(part, context)) {
				Runnable insert = () -> ComponentInserter.insert(document, selectionModel, part, context, invoker);
				if (ComponentInserter.fitsInside(part.getComponentClass(), context)) {
					inside.add(new Item(Kind.INSERT, part.getName(), null, null, icon, insert));
				} else {
					String detail = null;
					if (part.getPlacement() == Placement.STAGE && !(context instanceof Rocket)) {
						AxialStage stage = context instanceof AxialStage s ? s : context.getStage();
						detail = stage == null ? null :
								String.format(trans.get("CommandBar.detail.AfterStage"), stage.getName());
					}
					nextTo.add(new Item(Kind.INSERT, part.getName(), detail, null, icon, insert));
				}
			} else if (searching) {
				InsertionAdvice.Alternative alternative = InsertionAdvice.findAlternative(part, context);
				Runnable run = alternative == null ? null : () -> ComponentInserter.insert(document, selectionModel,
						alternative.part(), alternative.target(), invoker);
				String title = String.format(trans.get("CommandBar.NotHere"), part.getName(), contextName);
				notHere.add(new Item(Kind.NOT_HERE, title, InsertionAdvice.getReason(part, context),
						alternative == null ? null : alternative.getLabel(), icon, run));
			}
		}

		List<Item> found = new ArrayList<>();
		if (searching) {
			Iterator<RocketComponent> iterator = document.getRocket().iterator(false);
			while (iterator.hasNext()) {
				RocketComponent c = iterator.next();
				if (!matches(words, c.getName(), c.getComponentName())) {
					continue;
				}
				RocketComponent parent = c.getParent();
				String detail = parent == null || parent instanceof Rocket ? c.getComponentName() :
						String.format(trans.get("CommandBar.detail.Found"), c.getComponentName(), parent.getName());
				found.add(new Item(Kind.FIND, c.getName(), detail, trans.get("CommandBar.hint.Select"),
						ComponentIcons.getSmallIcon(c),
						() -> selectionModel.setSelectionPath(ComponentTreeModel.makeTreePath(c))));
			}
		}

		List<Item> actions = new ArrayList<>();
		for (Command command : commands.get()) {
			if (matches(words, command.name(), command.path())) {
				actions.add(new Item(Kind.ACTION, command.name(), command.path(), getShortcutText(command.accelerator()),
						null, command.action()));
			}
		}

		List<Item> items = new ArrayList<>();
		addSection(items, String.format(trans.get("CommandBar.section.InsertInto"), contextName), inside);
		addSection(items, String.format(trans.get("CommandBar.section.InsertNextTo"), contextName), nextTo);
		addSection(items, trans.get("CommandBar.section.NotHere"), notHere);
		addSection(items, trans.get("CommandBar.section.Find"), found);
		addSection(items, trans.get("CommandBar.section.Actions"), actions);
		return items;
	}

	private static void addSection(List<Item> items, String title, List<Item> entries) {
		if (entries.isEmpty()) {
			return;
		}
		items.add(new Item(Kind.HEADER, title, null, null, null, null));
		items.addAll(entries);
	}

	/**
	 * Whether every word appears in at least one of the texts, ignoring case.
	 */
	static boolean matches(String[] words, String... texts) {
		StringBuilder all = new StringBuilder();
		for (String text : texts) {
			if (text != null) {
				all.append(text.replace('\n', ' ')).append(' ');
			}
		}
		String haystack = all.toString().toLowerCase(Locale.ROOT);
		for (String word : words) {
			if (!haystack.contains(word)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Returns a keyboard shortcut as text, such as "Ctrl+Z", or null for no shortcut.
	 */
	public static String getShortcutText(KeyStroke keyStroke) {
		if (keyStroke == null) {
			return null;
		}
		String modifiers = InputEvent.getModifiersExText(keyStroke.getModifiers());
		String key = KeyEvent.getKeyText(keyStroke.getKeyCode());
		return modifiers.isEmpty() ? key : modifiers + "+" + key;
	}

	/**
	 * Returns the enabled, visible commands of a menu bar, each with its menu path, such as "Edit / Select".
	 *
	 * @param exclude a menu item to leave out, such as the one that opens the command bar
	 */
	public static List<Command> getMenuCommands(JMenuBar menuBar, JMenuItem exclude) {
		if (menuBar == null) {
			return Collections.emptyList();
		}
		List<Command> commands = new ArrayList<>();
		for (MenuElement element : menuBar.getSubElements()) {
			if (element instanceof JMenu menu) {
				collectCommands(menu, menu.getText(), exclude, commands);
			}
		}
		return commands;
	}

	private static void collectCommands(JMenu menu, String path, JMenuItem exclude, List<Command> commands) {
		for (Component c : menu.getMenuComponents()) {
			if (!(c instanceof JMenuItem item) || item == exclude || !item.isVisible() || !item.isEnabled()) {
				continue;
			}
			if (item instanceof JMenu submenu) {
				collectCommands(submenu, path + " / " + submenu.getText(), exclude, commands);
			} else if (item.getText() != null && !item.getText().isBlank()) {
				commands.add(new Command(item.getText(), path, item.getAccelerator(), () -> click(item)));
			}
		}
	}

	private static void click(AbstractButton item) {
		if (item.isEnabled()) {
			item.doClick(0);
		}
	}
}
