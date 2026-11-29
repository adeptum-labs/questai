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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Verifies the generated pack's structure: parseable JSON, matching
 * legacy and modern item formats, and no dangling model or texture
 * references. Gson is available at test time through the Paper API.
 */
class ResourcePackManagerTest {

	private static final Map<String, byte[]> ENTRIES =
		ResourcePackManager.packEntries();

	/** A download cut off part way still gives its connection back. */
	@Test
	void aFailedDownloadClosesItsExchange() throws IOException {
		final HttpExchange exchange = mock(HttpExchange.class);
		when(exchange.getResponseHeaders()).thenReturn(new Headers());
		doThrow(new IOException("connection reset")).when(exchange)
			.sendResponseHeaders(anyInt(), anyLong());

		assertThrows(IOException.class,
			() -> ResourcePackManager.serve(exchange, new byte[] {1, 2, 3}));

		verify(exchange).close();
	}

	/** The same pack keeps its hash, so a client downloads it only once. */
	@Test
	void twoBuildsOfThePackAreTheSame() throws Exception {
		final byte[] first = ResourcePackManager.zip(ResourcePackManager.packEntries());
		final byte[] second = ResourcePackManager.zip(ResourcePackManager.packEntries());

		assertArrayEquals(first, second);
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(first))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null;
				entry = zip.getNextEntry()) {
				assertEquals(ResourcePackManager.ENTRY_TIME, entry.getTimeLocal(),
					"the build's own time is in no entry");
			}
		}
	}

	/**
	 * One entry of each kind, byte for byte: a client reads them as they
	 * are written, so a change in how they are written must be meant.
	 */
	@Test
	void eachKindOfJsonEntryIsWrittenAsItWas() {
		assertEquals("{\"pack\":{\"pack_format\":34,\"supported_formats\":"
			+ "{\"min_inclusive\":34,\"max_inclusive\":97},\"min_format\":[34,0],"
			+ "\"max_format\":[97,1],\"description\":\"QuestAI dialogue UI, relic"
			+ " and star fragment sprites\"}}", text("pack.mcmeta"));
		assertEquals("{\"model\":{\"type\":\"minecraft:range_dispatch\","
			+ "\"property\":\"minecraft:custom_model_data\",\"entries\":"
			+ "[{\"threshold\":100001,\"model\":{\"type\":\"minecraft:model\","
			+ "\"model\":\"questai:item/btn_trade\"}}],\"fallback\":{\"type\":"
			+ "\"minecraft:model\",\"model\":\"minecraft:item/emerald\"}}}",
			text("assets/minecraft/items/emerald.json"));
		assertEquals("{\"parent\":\"minecraft:item/generated\",\"textures\":"
			+ "{\"layer0\":\"minecraft:item/emerald\"},\"overrides\":"
			+ "[{\"predicate\":{\"custom_model_data\":100001},"
			+ "\"model\":\"questai:item/btn_trade\"}]}",
			text("assets/minecraft/models/item/emerald.json"));
		assertEquals("{\"parent\":\"minecraft:item/generated\",\"textures\":"
			+ "{\"layer0\":\"questai:item/btn_chat\"}}",
			text("assets/questai/models/item/btn_chat.json"));
		assertEquals("{\"providers\":[{\"type\":\"bitmap\",\"file\":"
			+ "\"questai:font/dialogue_banner.png\",\"ascent\":9,\"height\":10,"
			+ "\"chars\":[\"\uE000\"]}]}",
			text("assets/questai/font/dialogue.json"));
		assertEquals("{\"textures\":{\"0\":\"questai:item/pig_wing\","
			+ "\"particle\":\"questai:item/pig_wing\"},\"elements\":["
			+ wingElement("[0,7,6]", "[5,8,12]", "[0,0,5,6]", "[0,8,5,10]") + ","
			+ wingElement("[5,6.5,7]", "[10,7.5,12]", "[5,0,10,5]", "[5,8,10,10]")
			+ "," + wingElement("[10,6,8]", "[14,7,12]", "[10,0,14,4]",
				"[10,8,14,10]") + "]}",
			text("assets/questai/models/item/pig_wing.json"));
	}

	private static String wingElement(final String from, final String to,
		final String northUv, final String edgeUv) {

		final StringBuilder faces = new StringBuilder("{\"north\":{\"uv\":")
			.append(northUv).append(",\"texture\":\"#0\"}");
		for (final String face : List.of("east", "south", "west", "up", "down")) {
			faces.append(",\"").append(face).append("\":{\"uv\":").append(edgeUv)
				.append(",\"texture\":\"#0\"}");
		}
		return "{\"from\":" + from + ",\"to\":" + to + ",\"faces\":" + faces
			+ "}}";
	}

	private static String text(final String key) {
		return new String(ENTRIES.get(key), StandardCharsets.UTF_8);
	}

	private static JsonObject json(final String key) {
		final byte[] bytes = ENTRIES.get(key);
		assertNotNull(bytes, "Missing pack entry: " + key);
		return JsonParser.parseString(
			new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
	}

	@Test
	void allJsonEntriesParse() {
		for (final Map.Entry<String, byte[]> entry : ENTRIES.entrySet()) {
			if (entry.getKey().endsWith(".json")
				|| entry.getKey().endsWith(".mcmeta")) {
				assertDoesNotThrow(() -> json(entry.getKey()),
					"Unparseable JSON in " + entry.getKey());
			}
		}
	}

	@Test
	void packManifestDeclaresTheFullFormatRange() {
		final JsonObject pack = json("pack.mcmeta").getAsJsonObject("pack");

		assertEquals(34, pack.get("pack_format").getAsInt());
		final JsonObject supported =
			pack.getAsJsonObject("supported_formats");
		assertEquals(34, supported.get("min_inclusive").getAsInt());
		assertEquals(97, supported.get("max_inclusive").getAsInt());
		assertEquals(34,
			pack.getAsJsonArray("min_format").get(0).getAsInt());
		assertEquals(97,
			pack.getAsJsonArray("max_format").get(0).getAsInt());
		assertEquals(1,
			pack.getAsJsonArray("max_format").get(1).getAsInt());
	}

	@Test
	void legacyOverridesReferenceExistingModels() {
		for (final String key : ENTRIES.keySet()) {
			if (!key.startsWith("assets/minecraft/models/item/")) {
				continue;
			}
			final JsonArray overrides = json(key).getAsJsonArray("overrides");
			assertFalse(overrides.isEmpty(), "No overrides in " + key);
			for (final var override : overrides) {
				assertModelExists(
					override.getAsJsonObject().get("model").getAsString());
			}
		}
	}

	@Test
	void itemDefinitionsMirrorTheLegacyOverrides() {
		for (final String key : ENTRIES.keySet()) {
			if (!key.startsWith("assets/minecraft/models/item/")) {
				continue;
			}
			final String itemName = key.substring(
				"assets/minecraft/models/item/".length(),
				key.length() - ".json".length());
			assertDefinitionMatches(itemName, json(key));
		}
	}

	/**
	 * Overrides are written into the pack by key, so skinning two custom
	 * items onto one base material would drop the first without a word.
	 */
	@Test
	void everyOverriddenBaseItemKeepsItsOwnEntry() {
		for (final String base : List.of("feather", "rabbit_foot",
			"amethyst_shard", "gold_nugget", "gold_ingot", "echo_shard",
			"rabbit", "cooked_rabbit", "poisonous_potato", "heart_of_the_sea",
			"brick")) {

			assertNotNull(
				ENTRIES.get("assets/minecraft/models/item/" + base + ".json"),
				base + " lost its override to a later registration");
		}
	}

	private void assertDefinitionMatches(final String itemName,
		final JsonObject legacy) {

		final JsonObject model =
			json("assets/minecraft/items/" + itemName + ".json")
				.getAsJsonObject("model");
		assertEquals("minecraft:range_dispatch",
			model.get("type").getAsString());
		assertEquals("minecraft:custom_model_data",
			model.get("property").getAsString());
		assertEquals("minecraft:item/" + itemName,
			model.getAsJsonObject("fallback").get("model").getAsString());

		final JsonArray entries = model.getAsJsonArray("entries");
		final JsonArray overrides = legacy.getAsJsonArray("overrides");
		assertEquals(overrides.size(), entries.size());
		for (int i = 0; i < overrides.size(); i++) {
			final JsonObject override = overrides.get(i).getAsJsonObject();
			final JsonObject entry = entries.get(i).getAsJsonObject();
			assertEquals(override.getAsJsonObject("predicate")
					.get("custom_model_data").getAsInt(),
				entry.get("threshold").getAsInt());
			assertEquals(override.get("model").getAsString(),
				entry.getAsJsonObject("model").get("model").getAsString());
		}
	}

	@Test
	void questaiModelsReferenceExistingTextures() {
		for (final String key : ENTRIES.keySet()) {
			if (!key.startsWith("assets/questai/models/item/")) {
				continue;
			}
			// Sprite models bind layer0; cube-built models bind numbered
			// keys and a particle. Every questai reference must resolve.
			for (final var entry
				: json(key).getAsJsonObject("textures").entrySet()) {
				final String texture = entry.getValue().getAsString();
				final String name =
					texture.substring("questai:item/".length());
				assertTrue(ENTRIES.containsKey(
					"assets/questai/textures/item/" + name + ".png"),
					"Missing texture " + texture + " for " + key);
			}
		}
	}

	@Test
	void dialogueFontReferencesItsBitmap() {
		final JsonObject provider = json("assets/questai/font/dialogue.json")
			.getAsJsonArray("providers").get(0).getAsJsonObject();
		assertEquals("questai:font/dialogue_banner.png",
			provider.get("file").getAsString());
		assertTrue(ENTRIES.containsKey(
			"assets/questai/textures/font/dialogue_banner.png"));
	}

	@Test
	void allPngEntriesDecode() throws Exception {
		for (final Map.Entry<String, byte[]> entry : ENTRIES.entrySet()) {
			if (!entry.getKey().endsWith(".png")) {
				continue;
			}
			final BufferedImage img = ImageIO.read(
				new ByteArrayInputStream(entry.getValue()));
			assertNotNull(img, "Undecodable PNG: " + entry.getKey());
			assertTrue(img.getWidth() > 0 && img.getHeight() > 0);
		}
	}

	private void assertModelExists(final String model) {
		assertTrue(model.startsWith("questai:item/"),
			"Unexpected model namespace: " + model);
		final String name = model.substring("questai:item/".length());
		assertTrue(ENTRIES.containsKey(
			"assets/questai/models/item/" + name + ".json"),
			"Missing model entry for " + model);
	}
}
