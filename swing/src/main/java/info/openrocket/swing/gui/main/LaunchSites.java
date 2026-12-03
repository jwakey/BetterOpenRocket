package info.openrocket.swing.gui.main;

import java.util.List;

/**
 * Well-known launch sites the Site workspace can fill in with one click. Positions are in degrees, elevations in
 * metres above sea level from the USGS 3DEP elevation service.
 */
final class LaunchSites {

	record Site(String name, String place, double latitude, double longitude, double elevation) {}

	static final List<Site> US = List.of(
			new Site("SRA", "Palm Bay, Florida", 27.9336, -80.7104, 5.7));

	private LaunchSites() {
	}
}
