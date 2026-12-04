package info.openrocket.swing.gui.main;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import com.google.inject.Guice;
import com.google.inject.Injector;

import info.openrocket.core.database.Databases;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.file.GeneralRocketLoader;
import info.openrocket.core.plugin.PluginModule;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.util.GUIUtil;
import info.openrocket.swing.gui.util.SwingPreferences;
import info.openrocket.swing.startup.GuiModule;

/**
 * Renders each workspace of the main window to a PNG file, for side-by-side comparison with the mockups in
 * {@code artwork/ui-overhaul/mockups}. Also writes a dump of the component tree that marks components cut off by
 * their parent. Not a test; run it with {@code gradlew.bat swing:snapshot -Pork=<file> [-Pout=<dir>]}.
 * <p>
 * Uses a fresh debug preference node ({@code -Dopenrocket.debug.prefs}), so it shows the defaults and leaves the
 * user's own preferences alone.
 */
public final class WorkspaceSnapshot {
	private WorkspaceSnapshot() {
	}

	public static void main(String[] args) {
		int status = 0;
		try {
			run(args);
		} catch (Throwable t) {
			t.printStackTrace();
			status = 1;
		}
		// The window and its timers would keep the program running
		System.exit(status);
	}

	private static void run(String[] args) throws Exception {
		File ork = new File(args[0]);
		File out = new File(args.length > 1 ? args[1] : "build/snapshots");
		int width = args.length > 2 ? Integer.parseInt(args[2]) : 1440;
		int height = args.length > 3 ? Integer.parseInt(args[3]) : 980;
		long settle = args.length > 4 ? Long.parseLong(args[4]) : 8000;
		out.mkdirs();

		GuiModule guiModule = new GuiModule();
		Injector injector = Guice.createInjector(guiModule, new PluginModule());
		Application.setInjector(injector);
		SwingUtilities.invokeAndWait(GUIUtil::applyLAF);
		guiModule.startLoader();
		SwingPreferences preferences = (SwingPreferences) Application.getPreferences();
		preferences.loadDefaultUnits();
		preferences.loadDefaultComponentMaterials();
		Databases.fakeMethod();

		OpenRocketDocument document = new GeneralRocketLoader(ork).load();
		document.setFile(ork);
		document.setSaved(true);
		String dispersion = System.getProperty("snapshot.dispersion");
		if (dispersion != null && !dispersion.isBlank()) {
			// Run a landing dispersion of the selected flight first, so the Dispersion workspace has results to show
			var config = document.getSelectedConfiguration().getId();
			for (var sim : document.getSimulations()) {
				if (sim.getFlightConfigurationId().equals(config)) {
					var defaults = info.openrocket.swing.gui.simulation.LandingDispersionDialog.defaultSettings(4471);
					var builder = info.openrocket.core.simulation.montecarlo.MonteCarloSettings.builder()
							.runCount(Integer.parseInt(dispersion.trim())).seed(defaults.getSeed())
							.threadCount(defaults.getThreadCount());
					defaults.getUncertainties().forEach(builder::uncertainty);
					var result = new info.openrocket.core.simulation.montecarlo.MonteCarloSimulationRunner()
							.run(sim, builder.build());
					info.openrocket.swing.gui.simulation.LandingDispersionAnalysisCache.put(sim, result);
					break;
				}
			}
		}
		BasicFrame[] frame = new BasicFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			frame[0] = new BasicFrame(document);
			frame[0].setLocation(0, 0);
			frame[0].setSize(width, height);
			frame[0].setVisible(true);
		});
		// Make the area below the window's title bar the mockup's size
		SwingUtilities.invokeAndWait(() -> {
			int titleBar = frame[0].getHeight() - frame[0].getContentPane().getHeight();
			frame[0].setSize(width, height + titleBar);
			frame[0].validate();
		});
		String select = System.getProperty("snapshot.select");
		if (select != null && !select.isBlank()) {
			SwingUtilities.invokeAndWait(() -> {
				for (RocketComponent c : document.getRocket()) {
					if (c.getName().equalsIgnoreCase(select.trim())) {
						frame[0].setSelectedComponent(c);
						break;
					}
				}
			});
		}
		Thread.sleep(settle);

		String only = System.getProperty("snapshot.workspaces");
		for (Workspace workspace : Workspace.values()) {
			if (only != null && !only.isBlank() && !only.toUpperCase().contains(workspace.name())) {
				continue;
			}
			SwingUtilities.invokeAndWait(() -> {
				frame[0].showWorkspace(workspace);
				frame[0].validate();
			});
			Thread.sleep(2000);
			String name = workspace.name().toLowerCase();
			SwingUtilities.invokeAndWait(() -> {
				try {
					write(frame[0], new File(out, name + ".png"), new File(out, name + ".txt"));
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
			System.out.println("Wrote " + new File(out, name + ".png").getAbsolutePath());
		}
		if (only != null && only.toUpperCase().contains("PICKER")) {
			// The motor picker of the selected configuration's first mount, once its candidates have flown
			SwingUtilities.invokeAndWait(() -> {
				var config = document.getSelectedConfiguration();
				java.util.List<info.openrocket.core.rocketcomponent.MotorMount> mounts = new java.util.ArrayList<>();
				for (RocketComponent c : config.getActiveComponents()) {
					if (c instanceof info.openrocket.core.rocketcomponent.MotorMount mount && mount.isMotorMount()) {
						mounts.add(mount);
						break;
					}
				}
				frame[0].showMotorPicker(config.getId(), mounts);
				frame[0].validate();
			});
			Thread.sleep(settle + 4000);
			SwingUtilities.invokeAndWait(() -> {
				try {
					write(frame[0], new File(out, "picker.png"), new File(out, "picker.txt"));
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
			System.out.println("Wrote " + new File(out, "picker.png").getAbsolutePath());
		}
		if (only != null && only.toUpperCase().contains("COMMAND")) {
			// The command bar over the Design workspace, with a search typed in
			String query = System.getProperty("snapshot.query", "fin");
			CommandBar[] bar = new CommandBar[1];
			SwingUtilities.invokeAndWait(() -> {
				frame[0].showWorkspace(Workspace.DESIGN);
				frame[0].validate();
				frame[0].openCommandBar();
				bar[0] = CommandBar.getOpenBar();
				bar[0].getSearchField().setText(query);
				bar[0].pack();
				bar[0].validate();
			});
			Thread.sleep(1000);
			SwingUtilities.invokeAndWait(() -> {
				try {
					Container content = bar[0].getRootPane();
					BufferedImage image = new BufferedImage(content.getWidth() + 80, content.getHeight() + 80,
							BufferedImage.TYPE_INT_RGB);
					Graphics2D g = image.createGraphics();
					g.setColor(new java.awt.Color(0x5B616B));
					g.fillRect(0, 0, image.getWidth(), image.getHeight());
					g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
					g.translate(40, 40);
					content.paint(g);
					g.dispose();
					ImageIO.write(image, "png", new File(out, "command.png"));
					try (PrintWriter w = new PrintWriter(new File(out, "command.txt"), StandardCharsets.UTF_8)) {
						dump(w, bar[0].getContentPane(), 0, 0, 0);
					}
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
				bar[0].dispose();
			});
			System.out.println("Wrote " + new File(out, "command.png").getAbsolutePath());
		}
		SwingUtilities.invokeAndWait(() -> frame[0].dispose());
	}

	private static void write(BasicFrame frame, File png, File tree) throws Exception {
		Container root = frame.getRootPane();
		BufferedImage image = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		root.paint(g);
		g.dispose();
		ImageIO.write(image, "png", png);
		try (PrintWriter w = new PrintWriter(tree, StandardCharsets.UTF_8)) {
			dump(w, frame.getContentPane(), 0, 0, 0);
		}
	}

	/** Writes one line per showing component, and marks the ones that do not fit inside their parent. */
	private static void dump(PrintWriter w, Component c, int depth, int x, int y) {
		if (depth > 40) {
			return;
		}
		if (!c.isVisible()) {
			Rectangle h = c.getBounds();
			w.println("  ".repeat(depth) + "(hidden) " + c.getClass().getSimpleName()
					+ String.format(" [%dx%d]", h.width, h.height));
			return;
		}
		Rectangle b = c.getBounds();
		StringBuilder line = new StringBuilder();
		line.append("  ".repeat(depth)).append(c.getClass().getSimpleName().isEmpty()
				? c.getClass().getName() : c.getClass().getSimpleName());
		line.append(String.format(" [%d,%d %dx%d]", x + b.x, y + b.y, b.width, b.height));
		String text = textOf(c);
		if (text != null && !text.isBlank()) {
			line.append(" \"").append(text.length() > 60 ? text.substring(0, 60) + "..." : text).append('"');
		}
		if (c instanceof Container container && container.getLayout() instanceof net.miginfocom.swing.MigLayout mig) {
			line.append(" mig{").append(mig.getLayoutConstraints()).append('}');
		}
		Container parent = c.getParent();
		if (parent != null && !(parent instanceof JViewport) && depth > 0
				&& (b.x < 0 || b.y < 0 || b.x + b.width > parent.getWidth() + 1
				|| b.y + b.height > parent.getHeight() + 1)) {
			line.append("  <-- CUT OFF");
		}
		if (b.width > 0 && b.height > 0 && c.getPreferredSize().width > b.width + 2 && text != null) {
			line.append("  <-- narrower than preferred ").append(c.getPreferredSize().width);
		}
		w.println(line);
		if (c instanceof Container container) {
			for (Component child : container.getComponents()) {
				dump(w, child, depth + 1, depth == 0 ? 0 : x + b.x, depth == 0 ? 0 : y + b.y);
			}
		}
	}

	private static String textOf(Component c) {
		if (c instanceof JLabel l) {
			return l.getText();
		}
		if (c instanceof AbstractButton b) {
			return b.getText();
		}
		if (c instanceof JTextComponent t) {
			return t.getText();
		}
		return null;
	}
}
