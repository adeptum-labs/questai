package com.adeptum.questai.fortify;

import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

class BiomePaletteTest {

	@BeforeEach
	void setUp() {
		MockBukkit.mock();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private static Material stripped(final Biome biome) {
		return BiomePalette.forBiome(biome)
			.resolve(PaletteRole.STRIPPED_LOG, null).getMaterial();
	}

	@Test
	void aVillageStripsTheLogsItBuildsWith() {
		assertEquals(Material.STRIPPED_OAK_LOG, stripped(Biome.PLAINS));
		assertEquals(Material.STRIPPED_SPRUCE_LOG, stripped(Biome.TAIGA));
		assertEquals(Material.STRIPPED_ACACIA_LOG, stripped(Biome.SAVANNA));
		assertEquals(Material.STRIPPED_JUNGLE_LOG, stripped(Biome.DESERT));
	}

	/** Caught at the start, not halfway up a wall, every stage after. */
	@Test
	void aDrawingWithAStateNoBlockHasIsFoundUnwritable() {
		final Optional<String> fault = BiomePalette.unwritable(
			WorkSchematic.load("structures/unwritable-post.txt"));

		assertTrue(fault.orElseThrow().contains("colour=red"));
	}
}
