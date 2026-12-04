package info.openrocket.core.simulation.montecarlo;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.List;

/** Scalar outputs and status for one flight-data branch in one trajectory. */
public record MonteCarloBranchResult(String branchId, int branchIndex, String branchName,
		Map<MonteCarloMetric, Double> metrics, String failureMessage, List<GroundPoint> groundTrack) {
	/** A recorded position: metres east and north of the pad, and metres above it (NaN when not recorded). */
	public record GroundPoint(double east, double north, double altitude) {
		public GroundPoint(double east, double north) {
			this(east, north, Double.NaN);
		}
	}

	public MonteCarloBranchResult(String branchId, int branchIndex, String branchName,
			Map<MonteCarloMetric, Double> metrics, String failureMessage) {
		this(branchId, branchIndex, branchName, metrics, failureMessage, List.of());
	}

	public MonteCarloBranchResult {
		groundTrack = List.copyOf(groundTrack);
		EnumMap<MonteCarloMetric, Double> copy = new EnumMap<>(MonteCarloMetric.class);
		copy.putAll(metrics);
		metrics = Collections.unmodifiableMap(copy);
	}

	public double getMetric(MonteCarloMetric metric) {
		return metrics.getOrDefault(metric, Double.NaN);
	}
}
