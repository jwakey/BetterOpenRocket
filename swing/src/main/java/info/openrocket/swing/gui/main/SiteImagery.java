package info.openrocket.swing.gui.main;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Aerial imagery around a launch site from the USGS National Map (public domain, United States only). Each request
 * is a square image centred on the pad; images are kept for the session so moving between workspaces does not
 * fetch them again.
 */
public final class SiteImagery {
	private static final Logger log = LoggerFactory.getLogger(SiteImagery.class);
	private static final String EXPORT = "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/"
			+ "MapServer/export?bbox=%.7f,%.7f,%.7f,%.7f&bboxSR=4326&imageSR=4326&size=%d,%d&format=jpg&f=image";
	private static final int SIZE = 1024;
	private static final double METRES_PER_DEGREE = 111_320;

	private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Site imagery");
		t.setDaemon(true);
		return t;
	});
	private static final Map<String, BufferedImage> cache = new HashMap<>();
	private static final Set<String> pending = new HashSet<>();
	private static final Set<String> failed = new HashSet<>();

	private SiteImagery() {
	}

	/** Whether USGS imagery can cover the position: the 50 states and nearby territories. */
	public static boolean covers(double latitude, double longitude) {
		return latitude > 17 && latitude < 72 && longitude > -180 && longitude < -64;
	}

	/**
	 * The image of the square of the given half width, in metres, around the position, if it has been fetched.
	 * Otherwise starts fetching it and calls back on the event thread once it is there.
	 */
	static BufferedImage get(double latitude, double longitude, double half, Runnable fetched) {
		String key = String.format(Locale.ROOT, "%.6f,%.6f,%.0f", latitude, longitude, half);
		synchronized (cache) {
			BufferedImage image = cache.get(key);
			if (image != null || failed.contains(key) || !pending.add(key)) {
				return image;
			}
		}
		worker.execute(() -> {
			BufferedImage image = null;
			try {
				image = fetch(latitude, longitude, half);
			} catch (IOException | RuntimeException e) {
				log.info("Could not load site imagery: {}", e.toString());
			}
			synchronized (cache) {
				pending.remove(key);
				if (image != null) {
					cache.put(key, image);
				} else {
					failed.add(key);
				}
			}
			if (image != null) {
				SwingUtilities.invokeLater(fetched);
			}
		});
		return null;
	}

	private static BufferedImage fetch(double latitude, double longitude, double half) throws IOException {
		return ImageIO.read(new java.io.ByteArrayInputStream(fetchJpeg(latitude, longitude, half, SIZE)));
	}

	/**
	 * The JPEG image of the square of the given half width, in metres, around the position, north up, at the given
	 * size in pixels (at most 4096). Slow, so call it off the event thread.
	 */
	public static byte[] fetchJpeg(double latitude, double longitude, double half, int size) throws IOException {
		double dLat = half / METRES_PER_DEGREE;
		double dLon = half / (METRES_PER_DEGREE * Math.cos(Math.toRadians(latitude)));
		String url = String.format(Locale.ROOT, EXPORT, longitude - dLon, latitude - dLat, longitude + dLon,
				latitude + dLat, size, size);
		HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
		connection.setConnectTimeout(10_000);
		connection.setReadTimeout(60_000);
		try (InputStream in = connection.getInputStream()) {
			if (connection.getResponseCode() != 200) {
				throw new IOException("HTTP " + connection.getResponseCode());
			}
			return in.readAllBytes();
		}
	}

}
