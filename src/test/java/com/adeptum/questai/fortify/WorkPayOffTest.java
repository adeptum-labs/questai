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

package com.adeptum.questai.fortify;

import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.VillagerProfileStore;
import com.gmail.nossr50.api.ExperienceAPI;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A finished project moves the village up its ladder whatever paying its
 * witnesses does: a reward that fails for one player costs no one else.
 */
class WorkPayOffTest {

	private static final String ROW = "village";

	private ServerMock server;
	private WorldMock world;
	private VillageWorksStore works;
	private VillageFortification fortification;
	private MockedStatic<ExperienceAPI> xp;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		works = new VillageWorksStore(plugin);
		works.donate(ROW, "logs", 1);
		fortification = fortification(plugin, new VillagerProfileStore(plugin));
		xp = mockStatic(ExperienceAPI.class);
	}

	private VillageFortification fortification(final PluginMock plugin,
		final VillagerProfileStore profiles) {

		final MobForge forge = mock(MobForge.class);
		when(forge.buildGear(any())).thenReturn(new ItemStack(Material.IRON_SWORD));
		return new VillageFortification(plugin, mock(VillageRegistry.class),
			works, profiles, forge);
	}

	@AfterEach
	void tearDown() {
		xp.close();
		MockBukkit.unmock();
	}

	@Test
	void aRewardThatFailsStillRaisesTheVillageAndPaysTheOthers() {
		final Location site = new Location(world, 0, 64, 0);
		final Player first = server.addPlayer();
		final Player second = server.addPlayer();
		first.teleport(site);
		second.teleport(site);
		xp.when(() -> ExperienceAPI.addXP(eq(first), anyString(), anyInt(),
			anyString())).thenThrow(new IllegalStateException("no profile yet"));

		fortification.payOff(ROW, VillageWork.byTier(0), site);

		assertEquals(1, works.get(ROW).getTier());
		xp.verify(() -> ExperienceAPI.addXP(eq(second), anyString(), anyInt(),
			anyString()));
	}

	@Test
	void aMemoryThatFailsStillPaysTheWitnesses() {
		final Location site = new Location(world, 0, 64, 0);
		final Player witness = server.addPlayer();
		witness.teleport(site);
		final VillagerProfileStore profiles = mock(VillagerProfileStore.class);
		doThrow(new IllegalStateException("disk gone")).when(profiles)
			.recordWitnessed(anyList(), anyList(), any(), anyString());

		fortification(MockBukkit.createMockPlugin(), profiles)
			.payOff(ROW, VillageWork.byTier(0), site);

		assertEquals(1, works.get(ROW).getTier());
		xp.verify(() -> ExperienceAPI.addXP(eq(witness), anyString(), anyInt(),
			anyString()));
	}
}
