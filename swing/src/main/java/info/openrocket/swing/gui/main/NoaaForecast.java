package info.openrocket.swing.gui.main;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The hourly forecast for a United States position from the National Weather Service (api.weather.gov), for up to
 * seven days ahead: the surface wind, gusts, sky cover and cloud ceiling.
 */
final class NoaaForecast {
	private static final String POINTS = "https://api.weather.gov/points/%.4f,%.4f";
	private static final String USER_AGENT = "BetterOpenRocket";

	/**
	 * One hour of the forecast, in SI units: wind in m/s, the bearing the wind blows from in radians, sky cover as a
	 * fraction and the cloud ceiling in metres above ground. Values the forecast does not give are NaN.
	 */
	record Hour(Instant time, double windSpeed, double windFrom, double gust, double skyCover, double ceiling) {

		/** The turbulence intensity the gusts suggest, taking a gust as about three standard deviations. */
		double turbulence() {
			if (!(windSpeed > 0.1) || !(gust > windSpeed)) {
				return 0.1;
			}
			return Math.min(0.5, (gust - windSpeed) / 3 / windSpeed);
		}
	}

	private NoaaForecast() {
	}

	/** Fetches the forecast; slow, so call it off the event thread. */
	static List<Hour> fetch(double latitude, double longitude) throws IOException {
		JsonObject point = get(String.format(Locale.ROOT, POINTS, latitude, longitude));
		String grid = point.getAsJsonObject("properties").get("forecastGridData").getAsString();
		JsonObject data = get(grid).getAsJsonObject("properties");

		Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
		List<Hour> hours = new ArrayList<>();
		for (int h = 0; h < 7 * 24; h++) {
			Instant t = start.plus(h, ChronoUnit.HOURS);
			double speed = value(data, "windSpeed", t) / 3.6;
			if (Double.isNaN(speed)) {
				continue;
			}
			hours.add(new Hour(t, speed, Math.toRadians(value(data, "windDirection", t)),
					value(data, "windGust", t) / 3.6, value(data, "skyCover", t) / 100, ceiling(value(data, "ceilingHeight", t))));
		}
		return hours;
	}

	/** The forecast marks "no ceiling" with a negative height. */
	private static double ceiling(double metres) {
		return metres > 0 ? metres : Double.NaN;
	}

	/** The value of a forecast layer at a time, or NaN when the layer does not cover it. */
	private static double value(JsonObject data, String layer, Instant time) {
		JsonObject object = data.getAsJsonObject(layer);
		if (object == null) {
			return Double.NaN;
		}
		JsonArray values = object.getAsJsonArray("values");
		for (JsonElement element : values) {
			JsonObject entry = element.getAsJsonObject();
			String[] valid = entry.get("validTime").getAsString().split("/");
			Instant from = OffsetDateTime.parse(valid[0]).toInstant();
			Instant to = from.plus(Duration.parse(valid[1]));
			if (!time.isBefore(from) && time.isBefore(to)) {
				JsonElement value = entry.get("value");
				return value == null || value.isJsonNull() ? Double.NaN : value.getAsDouble();
			}
		}
		return Double.NaN;
	}

	private static JsonObject get(String url) throws IOException {
		HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
		connection.setConnectTimeout(10_000);
		connection.setReadTimeout(30_000);
		connection.setRequestProperty("User-Agent", USER_AGENT);
		connection.setRequestProperty("Accept", "application/geo+json");
		int code = connection.getResponseCode();
		if (code != 200) {
			throw new IOException("HTTP " + code + " from " + URI.create(url).getHost());
		}
		try (InputStream in = connection.getInputStream()) {
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}
}
