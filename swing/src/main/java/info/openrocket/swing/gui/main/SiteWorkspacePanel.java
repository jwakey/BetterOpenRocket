package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.simulation.LandingDispersionDialog;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import net.miginfocom.swing.MigLayout;

/**
 * The Site and dispersion workspace: the launch site of the selected flight and its landing dispersion.
 */
class SiteWorkspacePanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final OpenRocketDocument document;
	private final JLabel flight = WorkspaceStyle.text("", 15, Keys.INK);
	private final JLabel site = WorkspaceStyle.number("", 12, Keys.MUTED);
	private final JButton run = WorkspaceStyle.toolButton(trans.get("SiteWorkspace.run"));

	SiteWorkspacePanel(BasicFrame frame, OpenRocketDocument document) {
		super(new BorderLayout());
		this.document = document;
		setBackground(WorkspaceStyle.color(Keys.PANEL));
		JPanel content = new JPanel(new MigLayout("ins 0, gapy " + WorkspaceStyle.px(8), "[grow]"));
		content.setOpaque(false);
		content.setBorder(WorkspaceStyle.pad(16, 16, 16, 16));
		flight.setFont(WorkspaceStyle.ui(15, WorkspaceStyle.Weight.BOLD));
		content.add(WorkspaceStyle.caps(trans.get("SiteWorkspace.title")), "wrap");
		content.add(flight, "wrap");
		content.add(site, "wrap");
		JLabel about = WorkspaceStyle.text(trans.get("SiteWorkspace.about"), 12.5f, Keys.INK2);
		content.add(about, "wrap");
		content.add(run, "gaptop 8, wrap");
		add(content, BorderLayout.NORTH);
		run.addActionListener(e -> {
			Simulation simulation = simulation();
			if (simulation != null) {
				new LandingDispersionDialog(frame, simulation).setVisible(true);
			}
		});
		document.getRocket().addComponentChangeListener(e -> update());
		document.addDocumentChangeListener(e -> update());
		update();
	}

	private Simulation simulation() {
		FlightConfiguration config = document.getSelectedConfiguration();
		for (Simulation sim : document.getSimulations()) {
			if (config.getId().equals(sim.getFlightConfigurationId())) {
				return sim;
			}
		}
		return null;
	}

	private void update() {
		FlightConfiguration config = document.getSelectedConfiguration();
		flight.setText(config.getName());
		String where = WorkspaceHeader.siteOf(document, config);
		site.setText(where.isEmpty() ? trans.get("SiteWorkspace.noSimulation") : where);
		run.setEnabled(simulation() != null);
	}
}
