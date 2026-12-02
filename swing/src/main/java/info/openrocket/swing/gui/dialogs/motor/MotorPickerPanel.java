package info.openrocket.swing.gui.dialogs.motor;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.rocketcomponent.ComponentChangeEvent;
import info.openrocket.core.rocketcomponent.FlightConfigurableComponent;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.dialogs.motor.thrustcurve.ThrustCurveMotorSelectionPanel;

/** Embeds the existing searchable catalogue and thrust-curve details alongside the configuration. */
public class MotorPickerPanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	public MotorPickerPanel(OpenRocketDocument document, FlightConfigurationId id, List<MotorMount> mounts, Runnable close) {
		super(new BorderLayout());
		setMinimumSize(new Dimension(0, 0));
		var selector = new ThrustCurveMotorSelectionPanel(id, mounts.get(0));
		var mountList = new JComboBox<>(mounts.toArray(MotorMount[]::new));
		var tabs = new JTabbedPane();
		tabs.addTab(trans.get("MotorPicker.Catalogue"), selector);
		JPanel comparison = new JPanel(new BorderLayout());
		tabs.addTab(trans.get("MotorPicker.Comparison"), comparison);
		tabs.addChangeListener(event -> {
			if (tabs.getSelectedComponent() == comparison) {
				var mount = (MotorMount) mountList.getSelectedItem();
				comparison.removeAll();
				comparison.add(new MotorCatalogueCharts(document, selector.getSelectedMotor(), mount.getMotorConfig(id).getMotor()));
				comparison.revalidate();
			}
		});
		mountList.addActionListener(event -> {
			tabs.setSelectedIndex(0);
			selector.setMotorMountAndConfig(id, (MotorMount) mountList.getSelectedItem());
		});
		JPanel header = new JPanel(new BorderLayout());
		header.add(new JLabel(trans.get("MotorChooserDialog.title") + " — " + document.getRocket().getFlightConfiguration(id).getName()), BorderLayout.WEST);
		header.add(mounts.size() > 1 ? mountList : new JLabel(mounts.get(0).toString()), BorderLayout.EAST);
		add(header, BorderLayout.NORTH);
		add(tabs, BorderLayout.CENTER);

		var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		JButton apply = new JButton(trans.get("MotorPicker.Apply"));
		JButton duplicate = new JButton(trans.get("MotorPicker.New"));
		JButton cancel = new JButton(trans.get("button.close"));
		for (JButton button : List.of(apply, duplicate)) {
			button.addActionListener(e -> {
				Motor motor = selector.getSelectedMotor();
				if (motor == null) return;
				MotorMount mount = (MotorMount) mountList.getSelectedItem();
				if (document.getRocket().findComponent(mount.getID()) == mount
						&& document.getRocket().containsFlightConfigurationID(id)) {
					apply(document, id, mount, motor, selector.getSelectedDelay(),
							selector.getSelectedNozzleExitDiameter(), button == duplicate);
					selector.selectedMotor(motor);
				}
				close.run();
			});
			actions.add(button);
		}
		selector.setCloseableDialog(ok -> {
			if (ok) apply.doClick();
			else close.run();
		});
		cancel.addActionListener(event -> close.run());
		actions.add(cancel);
		add(actions, BorderLayout.SOUTH);
	}

	static void apply(OpenRocketDocument document, FlightConfigurationId sourceId, MotorMount mount,
			Motor motor, double delay, double nozzleDiameter, boolean duplicate) {
		var rocket = document.getRocket();
		document.startUndo(trans.get(duplicate ? "MotorPicker.New" : "MotorPicker.Apply"));
		try {
			FlightConfigurationId id = sourceId;
			if (duplicate) {
				var configuration = rocket.getFlightConfiguration(sourceId).copy(null);
				id = configuration.getId();
				for (var component : rocket) {
					if (component instanceof FlightConfigurableComponent configurable) {
						configurable.copyFlightConfiguration(sourceId, id);
					}
				}
				rocket.setFlightConfiguration(id, configuration);
				rocket.setSelectedConfiguration(id);
				var simulation = document.getSimulations().stream().filter(sim -> sourceId.equals(sim.getId()))
						.findFirst().map(Simulation::copy).orElseGet(() -> new Simulation(document, rocket));
				simulation.setFlightConfigurationId(id);
				simulation.setName(document.getNextSimulationName());
				document.addSimulation(simulation);
			}
			var settings = new MotorConfiguration(mount, id, mount.getMotorConfig(id));
			settings.setMotor(motor);
			settings.setEjectionDelay(delay);
			settings.setNozzleExitDiameter(nozzleDiameter);
			mount.setMotorConfig(settings, id);
			rocket.fireComponentChangeEvent(ComponentChangeEvent.MOTOR_CHANGE, id);
		} finally {
			document.stopUndo();
		}
	}
}
