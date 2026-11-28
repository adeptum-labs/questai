/*
 * Copyright (C) 2026 Adeptum AB, org nr. 559494-1824
 *
 * This file is part of QuestAI.
 *
 * QuestAI is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation, either version 3 of
 * the License, or (at your option) any later version.
 *
 * QuestAI is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with QuestAI. If not, see
 * <https://www.gnu.org/licenses/>.
 */

package com.adeptum.questai.resourcepack;

import com.adeptum.questai.craft.CraftsmansWhetstone;
import com.adeptum.questai.mob.RatMeat;
import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.star.StarFragment;
import com.adeptum.questai.teleport.VillageTeleportStone;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Builds the QuestAI resource pack at runtime, serves it over HTTP,
 * and sends it to players on join.
 */
public class ResourcePackManager {

	/** CustomModelData value applied to all QuestAI GUI items. */
	public static final int CMD = 100001;

	/** CustomModelData dispatching to the 3D rat body model. */
	public static final int RAT_BODY_CMD = 100022;

	/** CustomModelData dispatching to a flying pig's wing model. */
	public static final int PIG_WING_CMD = 100025;

	/**
	 * Private-use-area codepoint rendered via the custom font provider as a
	 * themed banner glyph. Prepended to the dialogue inventory title so the
	 * title bar stops looking like the vanilla chest UI.
	 */
	public static final String DIALOGUE_BANNER_GLYPH = "\uE000";

	private static final int PACK_FORMAT = 34; // MC 1.21-1.21.1 baseline
	private static final int PACK_FORMAT_MAX = 88; // MC 26.2

	/**
	 * Every entry's time: the build's own would change the pack's hash on
	 * every start, and clients download a pack whose hash changed again.
	 */
	/* default */ static final LocalDateTime ENTRY_TIME =
		LocalDateTime.of(2026, 1, 1, 0, 0);

	private byte[] packBytes;
	private byte[] packHash;
	private HttpServer server;
	private int port;
	private String configuredHostname;
	private final Set<UUID> loggedRecipients =
		Collections.synchronizedSet(new HashSet<>());

	public void initialize(final JavaPlugin plugin) {
		final var config = plugin.getConfig();
		final boolean enabled = config.getBoolean("resourcepack.enabled", true);
		if (!enabled) {
			plugin.getLogger().info("[ResourcePack] Disabled in config.");
			return;
		}

		port = config.getInt("resourcepack.port", 8163);
		configuredHostname = config.getString("resourcepack.hostname", "");

		packBytes = buildPack(plugin.getLogger());
		packHash = sha1(packBytes);

		// Save a copy for debugging / manual hosting
		try {
			final var packFile = new java.io.File(
				plugin.getDataFolder(), "questai-pack.zip");
			java.nio.file.Files.write(packFile.toPath(), packBytes);
			plugin.getLogger().info("[ResourcePack] Saved pack to "
				+ packFile.getAbsolutePath());
		} catch (final IOException e) {
			plugin.getLogger().log(Level.WARNING,
				"[ResourcePack] Could not save pack to disk", e);
		}

		try {
			server = HttpServer.create(new InetSocketAddress(port), 0);
			server.createContext("/questai-pack.zip", exchange -> {
				exchange.getResponseHeaders().set("Content-Type", "application/zip");
				exchange.sendResponseHeaders(200, packBytes.length);
				exchange.getResponseBody().write(packBytes);
				exchange.getResponseBody().close();
			});
			server.setExecutor(null);
			server.start();
			plugin.getLogger().info("[ResourcePack] HTTP server started on port "
				+ port + " (" + packBytes.length / 1024 + " KB, hash="
				+ HexFormat.of().formatHex(packHash) + ")");
		} catch (final IOException e) {
			plugin.getLogger().log(Level.SEVERE,
				"[ResourcePack] Failed to start HTTP server on port " + port, e);
		}

		if (configuredHostname == null || configuredHostname.isBlank()) {
			plugin.getLogger().warning("[ResourcePack] resourcepack.hostname is"
				+ " empty. Auto-detection works for direct LAN/localhost but"
				+ " will usually fail for players connecting from the internet"
				+ " or through a proxy. Set resourcepack.hostname in config.yml"
				+ " to the public IP or DNS name where port " + port
				+ " is reachable.");
		}
	}

	/**
	 * Sends the resource pack to a player. The download URL is built using
	 * the configured hostname, or if not set, the address the player
	 * connected to (works for direct connections and most setups).
	 */
	public void sendToPlayer(final Player player) {
		if (packBytes == null || server == null) {
			return;
		}

		final String host = resolveHostname(player);
		final String url = "http://" + host + ":" + port + "/questai-pack.zip";
		if (loggedRecipients.add(player.getUniqueId())) {
			player.getServer().getLogger().info("[ResourcePack] Sending pack to "
				+ player.getName() + " at " + url);
		}
		player.setResourcePack(url, packHash,
			Component.text(
				"\u00a76QuestAI requires a resource pack for the best experience."),
			false);
	}

	private String resolveHostname(final Player player) {
		if (configuredHostname != null && !configuredHostname.isBlank()) {
			return configuredHostname;
		}
		// Use the address the player connected to — works for direct
		// connections and most reverse-proxy setups.
		final var virtualHost = player.getVirtualHost();
		if (virtualHost != null) {
			return virtualHost.getHostString();
		}
		// Last resort: server bind address
		final String serverIp = server.getAddress().getAddress().getHostAddress();
		return "0.0.0.0".equals(serverIp) ? "127.0.0.1" : serverIp;
	}

	public boolean isEnabled() {
		return packBytes != null && server != null;
	}

	public void shutdown() {
		if (server != null) {
			server.stop(0);
		}
	}

	private byte[] buildPack(final Logger logger) {
		final Map<String, byte[]> files = packEntries();
		logger.info("[ResourcePack] Built pack with " + files.size() + " entries.");
		return zip(files);
	}

	/* default */ static Map<String, byte[]> packEntries() {
		final Map<String, byte[]> files = new LinkedHashMap<>();

		// pack_format serves pre-1.20.2 clients, supported_formats covers
		// 1.20.2-1.21.8, and min/max_format covers 1.21.9 onward
		files.put("pack.mcmeta", utf8(
			"{\"pack\":{\"pack_format\":" + PACK_FORMAT
				+ ",\"supported_formats\":{\"min_inclusive\":" + PACK_FORMAT
				+ ",\"max_inclusive\":" + PACK_FORMAT_MAX + "}"
				+ ",\"min_format\":[" + PACK_FORMAT + ",0]"
				+ ",\"max_format\":[" + PACK_FORMAT_MAX + ",0]"
				+ ",\"description\":\"QuestAI dialogue UI, relic and star"
				+ " fragment sprites\"}}"));

		// Every skinned item is emitted in both formats — legacy predicate
		// overrides for pre-1.21.4 clients and item definitions for newer
		// ones. Texture paths must match the real vanilla texture location
		// (block/ for blocks, item/ for items).
		overriddenItem(files, "yellow_dye", "item/yellow_dye",
			CMD, "questai:item/btn_chat");
		overriddenItem(files, "green_dye", "item/green_dye",
			CMD, "questai:item/btn_help",
			CMD + 1, "questai:item/btn_continue");
		overriddenItem(files, "red_dye", "item/red_dye",
			CMD, "questai:item/btn_goodbye");
		overriddenItem(files, "emerald", "item/emerald",
			CMD, "questai:item/btn_trade");
		overriddenItem(files, "green_wool", "block/green_wool",
			CMD, "questai:item/btn_accept");
		overriddenItem(files, "red_wool", "block/red_wool",
			CMD, "questai:item/btn_reject");
		overriddenItem(files, "clock", "item/clock_00",
			CMD, "questai:item/btn_wait");
		overriddenItem(files, "gray_stained_glass_pane",
			"block/gray_stained_glass_pane_top",
			CMD, "questai:item/filler_pane");
		overriddenItem(files, "paper", "item/paper",
			CMD, "questai:item/dialogue_paper");

		// Custom models + textures
		customItem(files, "btn_chat", TextureGenerator.chatButton());
		customItem(files, "btn_help", TextureGenerator.helpButton());
		customItem(files, "btn_continue", TextureGenerator.continueButton());
		customItem(files, "btn_goodbye", TextureGenerator.goodbyeButton());
		customItem(files, "btn_trade", TextureGenerator.tradeButton());
		customItem(files, "btn_accept", TextureGenerator.acceptButton());
		customItem(files, "btn_reject", TextureGenerator.rejectButton());
		customItem(files, "btn_wait", TextureGenerator.waitButton());
		customItem(files, "filler_pane", TextureGenerator.fillerPane());
		customItem(files, "dialogue_paper", TextureGenerator.dialoguePaper());

		registerRelics(files);

		overriddenItem(files, "echo_shard", "item/echo_shard",
			StarFragment.CMD, "questai:item/star_fragment");
		customItem(files, "star_fragment", TextureGenerator.starFragment());

		overriddenItem(files, "rabbit", "item/rabbit",
			RatMeat.CMD, "questai:item/rat_meat");
		customItem(files, "rat_meat", TextureGenerator.ratMeat());
		overriddenItem(files, "cooked_rabbit", "item/cooked_rabbit",
			RatMeat.COOKED_CMD, "questai:item/rat_meat_cooked");
		customItem(files, "rat_meat_cooked", TextureGenerator.ratMeatCooked());

		// The rat's body: a cube-built 3D model shown on a display entity,
		// not a sprite, hence hand-rolled elements instead of customItem
		overriddenItem(files, "poisonous_potato", "item/poisonous_potato",
			RAT_BODY_CMD, "questai:item/rat_body");
		ratBodyModel(files);

		// One wing, worn by a display entity either side of a flying pig
		overriddenItem(files, "phantom_membrane", "item/phantom_membrane",
			PIG_WING_CMD, "questai:item/pig_wing");
		pigWingModel(files);

		overriddenItem(files, "heart_of_the_sea", "item/heart_of_the_sea",
			VillageTeleportStone.CMD, "questai:item/teleport_stone");
		customItem(files, "teleport_stone", TextureGenerator.teleportStone());

		overriddenItem(files, "brick", "item/brick",
			CraftsmansWhetstone.CMD, "questai:item/whetstone");
		customItem(files, "whetstone", TextureGenerator.whetstone());

		// Custom font: maps the banner glyph to a scroll emblem shown at the
		// start of the dialogue inventory title, overriding vanilla rendering.
		registerDialogueFont(files);

		return files;
	}

	private static void registerRelics(final Map<String, byte[]> files) {
		relicItem(files, QuestRelic.ELDERS_QUILL, TextureGenerator.relicQuill());
		relicItem(files, QuestRelic.PROSPECTORS_CHARM, TextureGenerator.relicCharm());
		relicItem(files, QuestRelic.WAYFARERS_COMPASS,
			TextureGenerator.relicCompass());
		relicItem(files, QuestRelic.WHISPERING_LOCKET,
			TextureGenerator.relicLocket());
		relicItem(files, QuestRelic.PEDDLERS_BELL, TextureGenerator.relicBell());
	}

	private static void relicItem(final Map<String, byte[]> files,
		final QuestRelic relic, final byte[] texture) {

		final String itemName = relic.getMaterial().name().toLowerCase(Locale.ROOT);
		overriddenItem(files, itemName, "item/" + itemName,
			relic.getCustomModelData(), "questai:item/relic_" + relic.getId());
		customItem(files, "relic_" + relic.getId(), texture);
	}

	/**
	 * Registers a skinned vanilla item in both formats: legacy predicate
	 * overrides for pre-1.21.4 clients and an item definition for newer
	 * clients, which ignore predicates entirely.
	 */
	private static void overriddenItem(final Map<String, byte[]> files,
		final String itemName, final String vanillaTexture,
		final Object... cmdModelPairs) {

		vanillaOverride(files, itemName, vanillaTexture, cmdModelPairs);
		itemDefinition(files, itemName, cmdModelPairs);
	}

	/**
	 * Writes the 1.21.4+ item definition: a range dispatch over the custom
	 * model data component falling back to the vanilla item model.
	 */
	private static void itemDefinition(final Map<String, byte[]> files,
		final String itemName, final Object... cmdModelPairs) {

		final StringBuilder sb = new StringBuilder(256);
		sb.append("{\"model\":{\"type\":\"minecraft:range_dispatch\",")
			.append("\"property\":\"minecraft:custom_model_data\",")
			.append("\"entries\":[");
		for (int i = 0; i < cmdModelPairs.length; i += 2) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append("{\"threshold\":").append(cmdModelPairs[i])
				.append(",\"model\":{\"type\":\"minecraft:model\",")
				.append("\"model\":\"").append(cmdModelPairs[i + 1])
				.append("\"}}");
		}
		sb.append("],\"fallback\":{\"type\":\"minecraft:model\",")
			.append("\"model\":\"minecraft:item/").append(itemName)
			.append("\"}}}");

		files.put("assets/minecraft/items/" + itemName + ".json",
			utf8(sb.toString()));
	}

	private static void registerDialogueFont(final Map<String, byte[]> files) {
		files.put("assets/questai/textures/font/dialogue_banner.png",
			TextureGenerator.dialogueBanner());

		// Custom namespace keeps vanilla text rendering untouched; only the
		// banner glyph rendered with font(questai:dialogue) uses the bitmap.
		final String provider = "{\"providers\":[{"
			+ "\"type\":\"bitmap\","
			+ "\"file\":\"questai:font/dialogue_banner.png\","
			+ "\"ascent\":9,"
			+ "\"height\":10,"
			+ "\"chars\":[\"" + DIALOGUE_BANNER_GLYPH + "\"]"
			+ "}]}";
		files.put("assets/questai/font/dialogue.json", utf8(provider));
	}

	private static void vanillaOverride(final Map<String, byte[]> files,
		final String itemName, final String vanillaTexture,
		final Object... cmdModelPairs) {

		final StringBuilder sb = new StringBuilder();
		sb.append("{\"parent\":\"minecraft:item/generated\",");
		sb.append("\"textures\":{\"layer0\":\"minecraft:")
			.append(vanillaTexture).append("\"},");
		sb.append("\"overrides\":[");
		for (int i = 0; i < cmdModelPairs.length; i += 2) {
			if (i > 0) {
				sb.append(",");
			}
			sb.append("{\"predicate\":{\"custom_model_data\":")
				.append(cmdModelPairs[i])
				.append("},\"model\":\"")
				.append(cmdModelPairs[i + 1])
				.append("\"}");
		}
		sb.append("]}");

		files.put("assets/minecraft/models/item/" + itemName + ".json",
			utf8(sb.toString()));
	}

	/**
	 * The rat as five textured cubes: body, head, two ears and a tail,
	 * nose pointing north. Vanilla clients cannot be given new entity
	 * geometry, but item models may be built from arbitrary cubes, and a
	 * display entity puts one in the world.
	 */
	private static void ratBodyModel(final Map<String, byte[]> files) {
		final String model = "{"
			+ "\"textures\":{\"0\":\"questai:item/rat_body\","
			+ "\"particle\":\"questai:item/rat_body\"},"
			+ "\"elements\":["
			+ cube(new double[] {5, 0, 4}, new double[] {11, 4, 13},
				"[0,0,9,4]", "[0,9,9,11]")
			+ ","
			+ cube(new double[] {6, 0, 1}, new double[] {10, 3, 4},
				"[0,12,4,15]", "[0,0,4,3]")
			+ ","
			+ cube(new double[] {6, 3, 1}, new double[] {7, 4, 2},
				"[9,13,10,14]", "[9,13,10,14]")
			+ ","
			+ cube(new double[] {9, 3, 1}, new double[] {10, 4, 2},
				"[9,13,10,14]", "[9,13,10,14]")
			+ ","
			+ cube(new double[] {7.5, 0, 13}, new double[] {8.5, 1, 16},
				"[10,13,13,14]", "[10,13,13,14]")
			+ "]}";
		files.put("assets/questai/models/item/rat_body.json", utf8(model));
		files.put("assets/questai/textures/item/rat_body.png",
			TextureGenerator.ratBody());
	}

	/**
	 * One wing as three cubes stepping outward and down from the shoulder,
	 * so the silhouette tapers instead of ending in a slab. Drawn along
	 * positive x from a hinge at the model's origin corner, which is what
	 * lets the same model serve both sides: the display on the far side is
	 * simply turned through half a circle.
	 */
	private static void pigWingModel(final Map<String, byte[]> files) {
		final String model = "{"
			+ "\"textures\":{\"0\":\"questai:item/pig_wing\","
			+ "\"particle\":\"questai:item/pig_wing\"},"
			+ "\"elements\":["
			+ cube(new double[] {0, 7, 6}, new double[] {5, 8, 12},
				"[0,0,5,6]", "[0,8,5,10]")
			+ ","
			+ cube(new double[] {5, 6.5, 7}, new double[] {10, 7.5, 12},
				"[5,0,10,5]", "[5,8,10,10]")
			+ ","
			+ cube(new double[] {10, 6, 8}, new double[] {14, 7, 12},
				"[10,0,14,4]", "[10,8,14,10]")
			+ "]}";
		files.put("assets/questai/models/item/pig_wing.json", utf8(model));
		files.put("assets/questai/textures/item/pig_wing.png",
			TextureGenerator.pigWing());
	}

	/** One model element: the north face gets its own uv, the rest share. */
	private static String cube(final double[] from, final double[] to,
		final String northUv, final String otherUv) {

		final StringBuilder sb = new StringBuilder(256);
		sb.append("{\"from\":").append(coords(from))
			.append(",\"to\":").append(coords(to)).append(",\"faces\":{");
		final String[] sides = {"north", "east", "south", "west", "up", "down"};
		for (int i = 0; i < sides.length; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append('"').append(sides[i]).append("\":{\"uv\":")
				.append(i == 0 ? northUv : otherUv)
				.append(",\"texture\":\"#0\"}");
		}
		return sb.append("}}").toString();
	}

	private static String coords(final double... point) {
		// Integral values print as integers to keep the JSON tidy
		final StringBuilder sb = new StringBuilder(32).append('[');
		for (int i = 0; i < point.length; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(point[i] == Math.floor(point[i])
				? String.valueOf((long) point[i]) : String.valueOf(point[i]));
		}
		return sb.append(']').toString();
	}

	private static void customItem(final Map<String, byte[]> files,
		final String name, final byte[] texture) {

		final String model = "{\"parent\":\"minecraft:item/generated\","
			+ "\"textures\":{\"layer0\":\"questai:item/" + name + "\"}}";
		files.put("assets/questai/models/item/" + name + ".json", utf8(model));
		files.put("assets/questai/textures/item/" + name + ".png", texture);
	}

	private static byte[] utf8(final String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	/* default */ static byte[] zip(final Map<String, byte[]> files) {
		try {
			final ByteArrayOutputStream bos = new ByteArrayOutputStream();
			try (ZipOutputStream zos = new ZipOutputStream(bos)) {
				for (final var entry : files.entrySet()) {
					final ZipEntry zipEntry = new ZipEntry(entry.getKey());
					zipEntry.setTimeLocal(ENTRY_TIME);
					zos.putNextEntry(zipEntry);
					zos.write(entry.getValue());
					zos.closeEntry();
				}
			}
			return bos.toByteArray();
		} catch (final IOException e) {
			throw new IllegalStateException("Failed to build resource pack ZIP", e);
		}
	}

	private static byte[] sha1(final byte[] data) {
		try {
			return MessageDigest.getInstance("SHA-1").digest(data);
		} catch (final NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-1 not available", e);
		}
	}
}
