package info.openrocket.swing.gui.configdialog;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import info.openrocket.core.aerodynamics.BarrowmanCalculator;
import info.openrocket.core.aerodynamics.FlightConditions;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.logging.WarningSet;
import info.openrocket.core.masscalc.MassCalculator;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.EllipticalFinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfigurationId;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.rocketcomponent.TubeFinSet;
import info.openrocket.core.simulation.exception.SimulationException;
import info.openrocket.core.unit.CaliberUnit;
import info.openrocket.core.util.CoordinateIF;

/**
 * How much the static stability margin and the apogee change when one of a part's main dimensions grows by a
 * small step, found by repeating the calculation on a copy of the rocket.
 */
final class Sensitivity {

	/** The size of the change, in meters. */
	static final double STEP = 0.001;

	/**
	 * A dimension that can grow by {@link #STEP}.
	 *
	 * @param property	the bean property, such as "RootChord"
	 * @param label		the l10n key of its name
	 * @param factor	how much the property changes per meter of the dimension, such as 0.5 for a radius
	 * 					when the dimension is a diameter
	 */
	record Dimension(String property, String label, double factor) { }

	/**
	 * The effect of growing one dimension.
	 *
	 * @param dimension	the dimension
	 * @param stability	change of the static margin, in calibers
	 * @param apogee	change of the apogee, in meters, or NaN without a simulation of the flight
	 */
	record Effect(Dimension dimension, double stability, double apogee) { }

	/**
	 * Copies of the rocket made on the event dispatch thread, ready to evaluate on a worker thread.
	 */
	static final class Job {
		final Rocket base;
		final List<Dimension> dimensions = new ArrayList<>();
		final List<Rocket> changed = new ArrayList<>();
		/** Simulations of the base and of each changed rocket, or null without a simulation of the flight */
		final Simulation baseSimulation;
		final List<Simulation> changedSimulations = new ArrayList<>();
		final FlightConfigurationId config;
		final double mach;
		final double aoa;

		private Job(Rocket base, Simulation baseSimulation, FlightConfigurationId config, double mach, double aoa) {
			this.base = base;
			this.baseSimulation = baseSimulation;
			this.config = config;
			this.mach = mach;
			this.aoa = aoa;
		}
	}

	private Sensitivity() {
	}

	/** Returns the main dimensions of a part, or an empty list for parts without any. */
	static List<Dimension> dimensionsOf(RocketComponent component) {
		List<Dimension> result = new ArrayList<>();
		if (component instanceof TrapezoidFinSet) {
			result.add(new Dimension("RootChord", "Sensitivity.dim.RootChord", 1));
			result.add(new Dimension("TipChord", "Sensitivity.dim.TipChord", 1));
			result.add(new Dimension("Height", "Sensitivity.dim.Height", 1));
			result.add(new Dimension("Sweep", "Sensitivity.dim.Sweep", 1));
		} else if (component instanceof EllipticalFinSet) {
			result.add(new Dimension("Length", "Sensitivity.dim.RootChord", 1));
			result.add(new Dimension("Height", "Sensitivity.dim.Height", 1));
		} else if (component instanceof TubeFinSet || component instanceof Transition) {
			result.add(new Dimension("Length", "Sensitivity.dim.Length", 1));
		} else if (component instanceof BodyTube) {
			result.add(new Dimension("Length", "Sensitivity.dim.Length", 1));
			result.add(new Dimension("OuterRadius", "Sensitivity.dim.Diameter", 0.5));
		}
		return result;
	}

	/**
	 * Prepare the copies to evaluate. Call on the event dispatch thread.
	 *
	 * @return the job, or null if the part has no dimensions to vary
	 */
	static Job prepare(OpenRocketDocument document, RocketComponent component, double mach, double aoa) {
		List<Dimension> dimensions = dimensionsOf(component);
		if (dimensions.isEmpty()) {
			return null;
		}
		Rocket rocket = document.getRocket();
		FlightConfigurationId config = rocket.getSelectedConfiguration().getId();
		Simulation simulation = null;
		for (Simulation sim : document.getSimulations()) {
			if (config.equals(sim.getFlightConfigurationId())) {
				simulation = sim;
				break;
			}
		}
		// Independent copies, not attached to the document, so running them neither marks the design as changed
		// nor sends events from the worker thread
		Simulation baseSimulation = simulation == null ? null : simulation.duplicateForIndependentSimulation();
		Rocket base = baseSimulation == null ? rocket.copyWithOriginalID() : baseSimulation.getRocket();
		Job job = new Job(base, baseSimulation, config, mach, aoa);
		for (Dimension dimension : dimensions) {
			Simulation changedSimulation = simulation == null ? null : simulation.duplicateForIndependentSimulation();
			Rocket copy = changedSimulation == null ? rocket.copyWithOriginalID() : changedSimulation.getRocket();
			RocketComponent part = copy.findComponent(component.getID());
			if (part == null || !grow(part, dimension)) {
				continue;
			}
			job.dimensions.add(dimension);
			job.changed.add(copy);
			job.changedSimulations.add(changedSimulation);
		}
		return job;
	}

	/**
	 * Evaluate a job. Safe to call on a worker thread, since it only touches the job's copies.
	 *
	 * @param cancelled	checked between calculations; when it returns true the evaluation stops and returns null
	 */
	static List<Effect> evaluate(Job job, BooleanSupplier cancelled) {
		double baseMargin = margin(job, job.base);
		double baseApogee = apogee(job.baseSimulation);
		List<Effect> effects = new ArrayList<>();
		for (int i = 0; i < job.dimensions.size(); i++) {
			if (cancelled.getAsBoolean()) {
				return null;
			}
			Rocket copy = job.changed.get(i);
			effects.add(new Effect(job.dimensions.get(i), margin(job, copy) - baseMargin,
					apogee(job.changedSimulations.get(i)) - baseApogee));
		}
		return cancelled.getAsBoolean() ? null : effects;
	}

	private static boolean grow(RocketComponent part, Dimension dimension) {
		try {
			Method getter = part.getClass().getMethod("get" + dimension.property());
			Method setter = part.getClass().getMethod("set" + dimension.property(), double.class);
			double value = (Double) getter.invoke(part);
			setter.invoke(part, value + STEP * dimension.factor());
			return true;
		} catch (ReflectiveOperationException | ClassCastException e) {
			return false;
		}
	}

	private static double margin(Job job, Rocket rocket) {
		rocket.setSelectedConfiguration(job.config);
		FlightConfiguration config = rocket.getSelectedConfiguration();
		FlightConditions conditions = new FlightConditions(config);
		conditions.setMach(job.mach);
		conditions.setAOA(job.aoa);
		CoordinateIF cp = new BarrowmanCalculator().getCP(config, conditions, new WarningSet());
		CoordinateIF cg = MassCalculator.calculateLaunch(config).getCM();
		double caliber = CaliberUnit.calculateCaliber(config);
		return caliber > 0 ? (cp.getX() - cg.getX()) / caliber : Double.NaN;
	}

	private static double apogee(Simulation sim) {
		if (sim == null) {
			return Double.NaN;
		}
		try {
			sim.simulate();
			return sim.getSimulatedData() == null ? Double.NaN : sim.getSimulatedData().getMaxAltitude();
		} catch (SimulationException | RuntimeException e) {
			return Double.NaN;
		}
	}
}
