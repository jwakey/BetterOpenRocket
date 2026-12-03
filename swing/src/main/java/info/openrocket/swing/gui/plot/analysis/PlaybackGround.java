package info.openrocket.swing.gui.plot.analysis;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import info.openrocket.swing.gui.figure3d.constants.RenderingConstants;
import info.openrocket.swing.gui.figure3d.geometry.IntList;
import info.openrocket.swing.gui.figure3d.geometry.Mesh;
import info.openrocket.swing.gui.figure3d.geometry.Vertex;
import info.openrocket.swing.gui.figure3d.materials.Appearance3D;
import info.openrocket.swing.gui.figure3d.materials.Texture;
import info.openrocket.swing.gui.figure3d.scene.graph.Scene;
import info.openrocket.swing.gui.figure3d.scene.graph.SceneObject;
import info.openrocket.swing.gui.main.SiteImagery;

/**
 * The ground under a played-back flight: aerial imagery of the launch site from the USGS, sharp around the pad and
 * coarser out to the edge of the haze, and a plain ground beyond that in the imagery's average colour, so the photo
 * does not look like a tile floating in the sky. The ground is drawn unlit, since the photo already has the real
 * sunlight in it.
 */
final class PlaybackGround {
	private static final Logger log = LoggerFactory.getLogger(PlaybackGround.class);
	/** Image size in pixels: the most the USGS service gives in one request */
	private static final int IMAGE_SIZE = 4096;
	/** Half the width of the coarse imagery, in metres: about 8 m a pixel, out to where the haze is thick */
	private static final double WIDE = 16_384;
	/** How far the plain ground reaches, in metres: past where the haze hides it */
	static final float HORIZON = 30_000;
	private static final Vector3f PLAIN = new Vector3f(0.52f, 0.55f, 0.45f);

	/** Half the width of the sharp imagery square, in metres */
	private final double half;
	private final AtomicReference<byte[]> sharp = new AtomicReference<>();
	private final AtomicReference<byte[]> wide = new AtomicReference<>();
	private final List<SceneObject> objects = new ArrayList<>();
	private SceneObject sharpObject;
	private SceneObject wideObject;
	private SceneObject plainObject;

	/**
	 * @param latitude  the pad's latitude in degrees, or NaN for no imagery
	 * @param longitude the pad's longitude in degrees, or NaN for no imagery
	 * @param reach     how far from the pad the flight goes, in metres
	 */
	PlaybackGround(double latitude, double longitude, double reach) {
		// A power of two metres across that covers the flight with room to spare, at about 0.25 to 2 m a pixel
		this.half = Math.min(4096, Math.max(512, Math.pow(2, Math.ceil(Math.log(reach * 1.5) / Math.log(2)))));
		if (Double.isFinite(latitude) && Double.isFinite(longitude) && SiteImagery.covers(latitude, longitude)) {
			Thread loader = new Thread(() -> {
				try {
					sharp.set(SiteImagery.fetchJpeg(latitude, longitude, half, IMAGE_SIZE));
					wide.set(SiteImagery.fetchJpeg(latitude, longitude, WIDE, IMAGE_SIZE));
				} catch (Exception e) {
					log.info("No playback ground imagery: {}", e.toString());
				}
			}, "Playback ground imagery");
			loader.setDaemon(true);
			loader.start();
		}
	}

	/**
	 * Keeps the ground in the scene: builds what is ready, on the OpenGL thread, and puts it back if the scene was
	 * rebuilt.
	 */
	void update(Scene scene) {
		if (plainObject == null) {
			// Until the imagery arrives there is plain ground everywhere
			plainObject = plain(frame(0, HORIZON, HORIZON), PLAIN);
			objects.add(plainObject);
		}
		byte[] sharpJpeg = sharp.getAndSet(null);
		if (sharpJpeg != null && sharpObject == null) {
			sharpObject = textured(sharpJpeg, frame(0, half, half));
			if (sharpObject != null) {
				// The plain ground now starts where the sharp imagery ends
				replace(scene, plainObject, plainObject = plain(frame(half, HORIZON, HORIZON), average(sharpJpeg)));
				objects.add(sharpObject);
			}
		}
		byte[] wideJpeg = wide.getAndSet(null);
		if (wideJpeg != null && wideObject == null && sharpObject != null) {
			wideObject = textured(wideJpeg, frame(half, WIDE, WIDE));
			if (wideObject != null) {
				replace(scene, plainObject, plainObject = plain(frame(WIDE, HORIZON, HORIZON), average(wideJpeg)));
				objects.add(wideObject);
			}
		}
		for (SceneObject object : objects) {
			if (!scene.getObjects().contains(object)) {
				scene.addObject(object);
			}
		}
	}

	private void replace(Scene scene, SceneObject old, SceneObject now) {
		scene.removeObject(old);
		objects.remove(old);
		objects.add(now);
	}

	private static SceneObject textured(byte[] jpeg, Mesh mesh) {
		try {
			ByteBuffer buffer = MemoryUtil.memAlloc(jpeg.length).put(jpeg).flip();
			Texture texture;
			try {
				texture = new Texture(buffer);
			} finally {
				MemoryUtil.memFree(buffer);
			}
			Appearance3D look = new Appearance3D(texture, Appearance3D.RenderStyle.TEXTURED);
			look.setUnlit(true);
			return object(mesh, look);
		} catch (RuntimeException e) {
			log.info("Could not show the playback ground imagery: {}", e.toString());
			return null;
		}
	}

	/** The colour of the ground beyond the imagery: the photo's average, so the two meet without a seam. */
	private static Vector3f average(byte[] jpeg) {
		try {
			java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
			long r = 0, g = 0, b = 0, n = 0;
			for (int y = 0; y < image.getHeight(); y += 16) {
				for (int x = 0; x < image.getWidth(); x += 16) {
					int rgb = image.getRGB(x, y);
					r += (rgb >> 16) & 0xff;
					g += (rgb >> 8) & 0xff;
					b += rgb & 0xff;
					n++;
				}
			}
			return new Vector3f(r / (255f * n), g / (255f * n), b / (255f * n));
		} catch (Exception e) {
			return new Vector3f(PLAIN);
		}
	}

	private static SceneObject plain(Mesh mesh, Vector3f srgb) {
		Appearance3D look = new Appearance3D(srgb);
		look.setUnlit(true);
		return object(mesh, look);
	}

	private static SceneObject object(Mesh mesh, Appearance3D look) {
		SceneObject object = new SceneObject(null, mesh, new Vector3f(), look);
		object.setSelectable(false);
		return object;
	}

	/**
	 * A flat square frame around the pad from the inner half width out to the outer one, in metres, or a full
	 * square when the inner is 0. Texture coordinates cover a north-up image of the given half width, in world
	 * units with Y up and north along -Z.
	 */
	private static Mesh frame(double innerHalf, double outerHalf, double imageHalf) {
		float s = RenderingConstants.WORLD_SCALE;
		float in = (float) innerHalf * s;
		float out = (float) outerHalf * s;
		float image = (float) imageHalf * s;
		List<Vertex> vertices = new ArrayList<>();
		IntList indices = new IntList();
		Vector3f up = new Vector3f(0, 1, 0);
		float[][] quads = innerHalf <= 0 ? new float[][] { { -out, -out, out, out } }
				: new float[][] { { -out, -out, out, -in }, { -out, in, out, out }, { -out, -in, -in, in },
						{ in, -in, out, in } };
		for (float[] q : quads) {
			int base = vertices.size();
			float[][] corners = { { q[0], q[1] }, { q[2], q[1] }, { q[2], q[3] }, { q[0], q[3] } };
			for (float[] c : corners) {
				// Texture rows are flipped on load, so v = 1 is the image's top edge: north
				vertices.add(new Vertex(new Vector3f(c[0], 0, c[1]), up,
						new Vector2f((c[0] / image + 1) / 2, (1 - c[1] / image) / 2), 0));
			}
			// Wound so the face points up
			indices.addTriangle(base, base + 2, base + 1);
			indices.addTriangle(base, base + 3, base + 2);
		}
		return new Mesh(vertices, indices);
	}
}
