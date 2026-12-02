package info.openrocket.swing.gui.scalefigure;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import info.openrocket.core.aerodynamics.AerodynamicCalculator;
import info.openrocket.core.aerodynamics.AerodynamicForces;
import info.openrocket.core.aerodynamics.FlightConditions;
import info.openrocket.core.logging.WarningSet;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.rocketcomponent.ComponentAssembly;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.InstanceContext;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.util.CoordinateIF;

/**
 * What each part contributes to the rocket along its length: mass, normal force coefficient slope (CNα) and drag,
 * for the contribution strip under the side view. Positions are stations from the tip of the rocket, in meters.
 */
public final class ContributionData {

	/**
	 * One part's contribution. The span covers all of the part's instances; its mass is spread evenly over it.
	 *
	 * @param component	the part, or for a motor the mount that holds it
	 * @param name		the part's or motor's name
	 * @param motor		whether this is a motor rather than a part of the rocket
	 * @param start		station of the part's front
	 * @param end		station of the part's aft end
	 * @param mass		mass of all instances, in kg
	 * @param cna		normal force coefficient slope of all instances
	 * @param cp		station of the part's own center of pressure, or NaN if it has no normal force
	 * @param cd		drag coefficient of all instances
	 */
	public record Part(RocketComponent component, String name, boolean motor, double start, double end,
			double mass, double cna, double cp, double cd) {
		double length() {
			return end - start;
		}
	}

	static final ContributionData EMPTY = new ContributionData(List.of(), Double.NaN, Double.NaN, Double.NaN,
			Double.NaN);

	final List<Part> parts;
	final double cg;
	final double cp;
	final double start;
	final double end;
	final double totalMass;
	final double totalCna;
	final double totalCd;
	final double mach;
	final double aoa;

	ContributionData(List<Part> parts, double cg, double cp, double mach, double aoa) {
		this.parts = Collections.unmodifiableList(new ArrayList<>(parts));
		this.cg = cg;
		this.cp = cp;
		this.mach = mach;
		this.aoa = aoa;
		double first = Double.POSITIVE_INFINITY;
		double last = Double.NEGATIVE_INFINITY;
		double mass = 0;
		double cna = 0;
		double cd = 0;
		for (Part part : parts) {
			first = Math.min(first, part.start);
			last = Math.max(last, part.end);
			mass += part.mass;
			cna += part.cna;
			cd += Math.max(0, part.cd);
		}
		this.start = parts.isEmpty() ? Double.NaN : first;
		this.end = parts.isEmpty() ? Double.NaN : last;
		this.totalMass = mass;
		this.totalCna = cna;
		this.totalCd = cd;
	}

	/**
	 * Gather each active part's contribution under the given flight conditions.
	 *
	 * @param config		the flight configuration shown
	 * @param conditions	the conditions shown in the drawing toolbar
	 * @param calculator	the calculator the drawing uses for its CP
	 * @param cg			station of the rocket's CG, or NaN
	 * @param cp			station of the rocket's CP, or NaN
	 */
	public static ContributionData compute(FlightConfiguration config, FlightConditions conditions,
			AerodynamicCalculator calculator, double cg, double cp) {
		Map<RocketComponent, AerodynamicForces> forces =
				calculator.getForceAnalysis(config, conditions, new WarningSet());
		List<Part> parts = new ArrayList<>();
		for (RocketComponent component : config.getActiveComponents()) {
			if (component instanceof ComponentAssembly) {
				continue;
			}
			List<InstanceContext> instances = config.getActiveInstances().getInstanceContexts(component);
			if (instances == null || instances.isEmpty()) {
				continue;
			}
			double first = Double.POSITIVE_INFINITY;
			double last = Double.NEGATIVE_INFINITY;
			for (InstanceContext instance : instances) {
				double x = instance.getLocation().getX();
				first = Math.min(first, x);
				last = Math.max(last, x + component.getLength());
			}
			// A part's own mass covers its own instances, such as every fin of a fin set; pods and boosters repeat it
			int copies = Math.max(1, instances.size() / Math.max(1, component.getInstanceCount()));
			double mass = isMassHiddenByOverride(component) ? 0 : component.getMass() * copies;
			AerodynamicForces f = forces.get(component);
			CoordinateIF partCp = f == null ? null : f.getCP();
			double cna = partCp == null ? 0 : partCp.getWeight();
			double ownCp = cna != 0 ? partCp.getX() : Double.NaN;
			double cd = f == null || Double.isNaN(f.getCD()) ? 0 : f.getCD();
			if (mass <= 0 && cna == 0 && cd == 0) {
				continue;
			}
			parts.add(new Part(component, component.getName(), false, first, last, mass, cna, ownCp, cd));
		}

		for (MotorConfiguration motor : config.getActiveMotors()) {
			RocketComponent mount = (RocketComponent) motor.getMount();
			List<InstanceContext> instances = config.getActiveInstances().getInstanceContexts(mount);
			if (motor.getMotor() == null || instances == null || instances.isEmpty()) {
				continue;
			}
			double first = Double.POSITIVE_INFINITY;
			double last = Double.NEGATIVE_INFINITY;
			for (InstanceContext instance : instances) {
				double x = instance.getLocation().getX() + motor.getX();
				first = Math.min(first, x);
				last = Math.max(last, x + motor.getMotor().getLength());
			}
			// One motor per mount instance, clusters included
			parts.add(new Part(mount, motor.getMotor().getDesignation(), true, first, last,
					motor.getMotor().getLaunchMass() * instances.size(), 0, Double.NaN, 0));
		}
		return new ContributionData(parts, cg, cp, conditions.getMach(), conditions.getAOA());
	}

	/** Whether an ancestor's mass override, applied to its subcomponents, already includes this part's mass. */
	private static boolean isMassHiddenByOverride(RocketComponent component) {
		for (RocketComponent c = component.getParent(); c != null; c = c.getParent()) {
			if (c.isMassOverridden() && c.isSubcomponentsOverriddenMass()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Mass per unit length along the rocket, in kg/m, sampled in equal steps from {@link #start} to {@link #end}.
	 */
	double[] massPerLength(int samples) {
		double[] density = new double[samples];
		if (parts.isEmpty() || !(end > start) || samples <= 0) {
			return density;
		}
		double step = (end - start) / samples;
		for (Part part : parts) {
			if (part.mass <= 0) {
				continue;
			}
			if (part.length() <= 0) {
				// A part without length puts its mass into one step
				int i = Math.min(samples - 1, Math.max(0, (int) ((part.start - start) / step)));
				density[i] += part.mass / step;
				continue;
			}
			double perLength = part.mass / part.length();
			for (int i = 0; i < samples; i++) {
				double from = start + i * step;
				double to = from + step;
				double overlap = Math.min(to, part.end) - Math.max(from, part.start);
				if (overlap > 0) {
					density[i] += perLength * overlap / step;
				}
			}
		}
		return density;
	}

	/** Returns the contribution of a part of the rocket, not counting its motor, or null if it has none. */
	public Part find(RocketComponent component) {
		for (Part part : parts) {
			if (!part.motor && part.component == component) {
				return part;
			}
		}
		return null;
	}

	/** Returns the rocket's total mass, motors included, in kg. */
	public double getTotalMass() {
		return totalMass;
	}

	/** Returns the sum of the parts' normal force coefficient slopes. */
	public double getTotalCna() {
		return totalCna;
	}

	/** Returns the sum of the parts' positive drag coefficients. */
	public double getTotalCd() {
		return totalCd;
	}

	/** Returns the Mach number of the conditions the data was calculated at. */
	public double getMach() {
		return mach;
	}

	/** Returns the angle of attack of the conditions the data was calculated at, in radians. */
	public double getAoa() {
		return aoa;
	}

	/** Returns the parts whose span covers the station, in the order they were gathered. */
	List<Part> partsAt(double station) {
		List<Part> result = new ArrayList<>();
		for (Part part : parts) {
			if (station >= part.start && station <= part.end) {
				result.add(part);
			}
		}
		return result;
	}
}
