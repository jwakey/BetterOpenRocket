package info.openrocket.swing.gui.main;

import java.util.List;
import java.util.Objects;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.IgnitionEvent;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.ComponentChangeEvent;
import info.openrocket.core.rocketcomponent.DeploymentConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.MotorMount;
import info.openrocket.core.rocketcomponent.RecoveryDevice;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.StageSeparationConfiguration;
import info.openrocket.core.simulation.SimulationOptions;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.simulation.SimulationConditionsPanel;
import net.miginfocom.swing.MigLayout;

class MatrixEditor extends JPanel {
	private static final Translator trans = Application.getTranslator();
	private final OpenRocketDocument document;
	private final FlightConfigurationId id;
	private final JPanel fields = new JPanel(new MigLayout("fillx, wrap 3", "[][grow,fill][]"));
	private final Runnable changed;

	MatrixEditor(OpenRocketDocument document, FlightConfigurationId id, int column, Runnable changed) {
		this(document, id, column, null, changed);
	}

	/**
	 * @param part	the part to edit, or null to offer a choice of the parts the column covers
	 */
	MatrixEditor(OpenRocketDocument document, FlightConfigurationId id, int column, RocketComponent part,
			Runnable changed) {
		super(new MigLayout("fillx, wrap 1", "[grow,fill]"));
		this.document = document;
		this.id = id;
		this.changed = changed;
		if (column == 6) {
			site();
			return;
		}
		JComboBox<RocketComponent> parts = new JComboBox<>();
		for (var candidate : document.getRocket().getFlightConfiguration(id).getActiveComponents()) {
			if (((column == 2 || column == 3) && candidate instanceof MotorMount m && m.isMotorMount())
					|| (column == 4 && candidate instanceof RecoveryDevice)
					|| (column == 5 && candidate instanceof AxialStage stage && stage.getStageNumber() > 0)) {
				parts.addItem(candidate);
			}
		}
		if (part != null) {
			parts.setSelectedItem(part);
			parts.setVisible(false);
		}
		add(parts, "hidemode 3");
		add(fields);
		parts.addActionListener(e -> partEditor((RocketComponent) parts.getSelectedItem(), column));
		partEditor((RocketComponent) parts.getSelectedItem(), column);
	}

	private void partEditor(RocketComponent part, int column) {
		fields.removeAll();
		if (part instanceof MotorMount mount) {
			MotorConfiguration source = mount.getMotorConfig(id);
			MotorConfiguration draft = new MotorConfiguration(mount, id, source);
			if (column == 2) {
				JComboBox<Motor> motors = new JComboBox<>();
				motors.addItem(null);
				for (var set : Application.getThrustCurveMotorSetDatabase().getMotorSets()) {
					for (var motor : set.getMotors()) {
						if (motor.getDiameter() <= mount.getMotorMountDiameter() + 0.00001) motors.addItem(motor);
					}
				}
				if (source.getMotor() != null && ((javax.swing.DefaultComboBoxModel<Motor>) motors.getModel())
						.getIndexOf(source.getMotor()) < 0) motors.addItem(source.getMotor());
				motors.setSelectedItem(source.getMotor());
				fields.add(motors, "span, growx");
				boolean plugged = !Double.isFinite(source.getEjectionDelay());
				var delay = number("Matrix.ejectionDelay", plugged ? 0 : source.getEjectionDelay(), UnitGroup.UNITS_SHORT_TIME);
				var pluggedBox = new javax.swing.JCheckBox(trans.get("Matrix.plugged"), plugged);
				fields.add(pluggedBox, "span");
				apply(() -> {
					draft.setMotor((Motor) motors.getSelectedItem());
					draft.setEjectionDelay(pluggedBox.isSelected() ? Motor.PLUGGED_DELAY : delay.getValue());
					mount.setMotorConfig(draft.getMotor() == null ? null : draft, id);
				});
			} else {
				var event = choice(IgnitionEvent.values(), source.getIgnitionEvent());
				var delay = number("Matrix.delay", source.getIgnitionDelay(), UnitGroup.UNITS_SHORT_TIME);
				apply(() -> {
					draft.setIgnitionEvent((IgnitionEvent) event.getSelectedItem());
					draft.setIgnitionDelay(delay.getValue());
					mount.setMotorConfig(draft, id);
				});
			}
		} else if (part instanceof RecoveryDevice device) {
			var draft = device.getDeploymentConfigurations().get(id).clone();
			var event = choice(DeploymentConfiguration.DeployEvent.values(), draft.getDeployEvent());
			if (device.getStageNumber() + 1 == document.getRocket().getStageCount()) {
				event.removeItem(DeploymentConfiguration.DeployEvent.LOWER_STAGE_SEPARATION);
			}
			var delay = number("Matrix.delay", draft.getDeployDelay(), UnitGroup.UNITS_SHORT_TIME);
			var altitude = number("ParachuteCfg.lbl.Altitude", draft.getDeployAltitude(), UnitGroup.UNITS_DISTANCE);
			apply(() -> {
				draft.setDeployEvent((DeploymentConfiguration.DeployEvent) event.getSelectedItem());
				draft.setDeployDelay(delay.getValue());
				draft.setDeployAltitude(altitude.getValue());
				device.getDeploymentConfigurations().set(id, draft);
			});
		} else if (part instanceof AxialStage stage) {
			var draft = stage.getSeparationConfigurations().get(id).clone();
			var event = choice(StageSeparationConfiguration.SeparationEvent.values(), draft.getSeparationEvent());
			var delay = number("Matrix.delay", draft.getSeparationDelay(), UnitGroup.UNITS_SHORT_TIME);
			var altitude = number("ParachuteCfg.lbl.Altitude", draft.getSeparationAltitude(), UnitGroup.UNITS_DISTANCE);
			apply(() -> {
				draft.setSeparationEvent((StageSeparationConfiguration.SeparationEvent) event.getSelectedItem());
				draft.setSeparationDelay(delay.getValue());
				draft.setSeparationAltitude(altitude.getValue());
				stage.getSeparationConfigurations().set(id, draft);
			});
		}
		fields.revalidate();
		fields.repaint();
	}

	private <T> JComboBox<T> choice(T[] choices, T selected) {
		var box = new JComboBox<>(choices);
		box.setSelectedItem(selected);
		fields.add(box, "span, growx");
		return box;
	}

	private DoubleModel number(String key, double value, UnitGroup units) {
		DoubleModel model = new DoubleModel(value, units, 0);
		JSpinner spinner = new JSpinner(model.getSpinnerModel());
		spinner.setEditor(new SpinnerEditor(spinner));
		fields.add(new JLabel(trans.get(key)));
		fields.add(spinner);
		fields.add(new UnitSelector(model));
		return model;
	}

	private void apply(Runnable edit) {
		JButton apply = new JButton(trans.get("dlg.but.apply"));
		fields.add(apply, "span");
		apply.addActionListener(e -> {
			document.startUndo(trans.get("Matrix.editFlight"));
			try {
				edit.run();
				document.getRocket().fireComponentChangeEvent(ComponentChangeEvent.MOTOR_CHANGE, id);
			} finally {
				document.stopUndo();
			}
			changed.run();
		});
	}

	private void site() {
		List<Simulation> simulations = document.getSimulations();
		Simulation target = simulations.stream().filter(s -> s.getId().equals(id)).findFirst().orElse(null);
		JComboBox<String> names = new JComboBox<>();
		names.setEditable(true);
		names.addItem("");
		simulations.stream().map(Simulation::getLaunchSiteName).filter(s -> !s.isEmpty()).distinct().forEach(names::addItem);
		names.setSelectedItem(target == null ? "" : target.getLaunchSiteName());
		add(names);
		JPanel conditions = new JPanel(new MigLayout("fillx"));
		add(conditions);
		var draft = target == null ? new SimulationOptions() : target.getOptions().clone();
		SimulationConditionsPanel.addSimulationConditionsPanel(conditions, draft, true);
		names.addActionListener(e -> {
			String name = Objects.toString(names.getSelectedItem(), "").strip();
			if (!name.isEmpty()) simulations.stream().filter(s -> s.getLaunchSiteName().equals(name)).findFirst()
					.ifPresent(s -> draft.copyLaunchSiteFrom(s.getOptions()));
		});
		JButton apply = new JButton(trans.get("dlg.but.apply"));
		add(apply);
		apply.addActionListener(e -> {
			String name = Objects.toString(names.getEditor().getItem(), "").strip();
			document.startUndo(trans.get("Matrix.editSite"));
			try {
				applySite(document, id, name, draft);
			} finally {
				document.stopUndo();
			}
			changed.run();
		});
	}

	static void applySite(OpenRocketDocument doc, FlightConfigurationId id, String name, SimulationOptions draft) {
		Simulation target = doc.getSimulations().stream().filter(sim -> sim.getId().equals(id)).findFirst().orElse(null);
		if (target == null) {
			target = new Simulation(doc, doc.getRocket());
			target.setFlightConfigurationId(id);
			target.setName(doc.getNextSimulationName());
			doc.addSimulation(target);
		}
		for (Simulation sim : doc.getSimulations()) {
			if (sim == target || (!name.isEmpty() && name.equals(sim.getLaunchSiteName()))) {
				sim.setLaunchSiteName(name);
				sim.getOptions().copyLaunchSiteFrom(draft);
			}
		}
	}
}
