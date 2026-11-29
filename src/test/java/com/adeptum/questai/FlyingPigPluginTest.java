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


package com.adeptum.questai;

import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Pig;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Flying pigs are taken up as they spawn or their chunk's entities load,
 * and only those taken up are flown.
 */
class FlyingPigPluginTest {

	private ServerMock server;
	private AsyncChunkWorldMock world;
	private FlyingPigPlugin pigs;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		world = new AsyncChunkWorldMock("sky");
		server.addWorld(world);
		pigs = new FlyingPigPlugin(MockBukkit.createMockPlugin());
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Pig flyingPig() {
		final Pig pig = world.spawn(new Location(world, 0, 80, 0), Pig.class);
		pig.customName(Component.text("Flying Pig"));
		return pig;
	}

	private boolean flown(final Pig pig) {
		server.getScheduler().performTicks(4);
		return !pig.getPassengers().isEmpty();
	}

	@Test
	void aFlyingPigLoadedAtTheStartIsFlown() {
		final Pig pig = flyingPig();

		pigs.onEnable();

		assertTrue(flown(pig));
	}

	@Test
	void aFlyingPigWhoseChunkLoadsIsFlown() {
		pigs.onEnable();
		final Pig pig = flyingPig();

		pigs.onEntitiesLoad(new EntitiesLoadEvent(pig.getLocation().getChunk(),
			List.of(pig)));

		assertTrue(flown(pig));
	}

	@Test
	void aFlyingPigNeverTakenUpIsNotFlown() {
		pigs.onEnable();

		assertFalse(flown(flyingPig()));
	}

	@Test
	void aFlyingPigJoiningTheWorldIsFlown() {
		pigs.onEnable();
		final Pig pig = flyingPig();

		pigs.onEntityAddToWorld(new EntityAddToWorldEvent(pig, world));

		assertTrue(flown(pig));
	}

	@Test
	void aPigNameTaggedAFlyingPigIsFlown() {
		pigs.onEnable();
		final Pig pig = world.spawn(new Location(world, 0, 80, 0), Pig.class);
		final PlayerMock player = server.addPlayer();
		player.getInventory().setItemInMainHand(new ItemStack(Material.NAME_TAG));

		pigs.onNameTagged(new PlayerInteractEntityEvent(player, pig));
		pig.customName(Component.text("Flying Pig"));

		assertTrue(flown(pig));
	}

	@Test
	void aFlyingPigDeadOrRenamedIsLetGo() {
		final Pig dead = flyingPig();
		final Pig renamed = flyingPig();
		pigs.onEnable();
		assertEquals(2, pigs.flyingPigCount());

		dead.remove();
		renamed.customName(Component.text("Porky"));
		server.getScheduler().performTicks(4);

		assertEquals(0, pigs.flyingPigCount());
	}
}
