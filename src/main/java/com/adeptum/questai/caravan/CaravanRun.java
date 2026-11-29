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

package com.adeptum.questai.caravan;

import com.adeptum.questai.model.world.quest.Quest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;

/**
 * One caravan out in the world: the quest it serves, the trader and llamas
 * that make it up, the raiders after it and how far along its showing is.
 * The road itself is the {@link Caravan}'s.
 */
final class CaravanRun {

	/** Where the caravan is between appearing and fading away. */
	enum Stage {APPEARING, JOINING, ROAD, LEAVING, FLEEING}

	private final UUID playerId;
	private final Quest quest;
	private final List<UUID> llamaIds = new ArrayList<>();
	private final Set<UUID> raiders = new HashSet<>();
	private UUID traderId;
	private int raidersOnTheWay;
	private Caravan caravan;
	private Stage stage = Stage.APPEARING;
	private long stageSince;
	private boolean fading;

	CaravanRun(final UUID playerId, final Quest quest) {
		this.playerId = playerId;
		this.quest = quest;
	}

	UUID playerId() {
		return playerId;
	}

	Quest quest() {
		return quest;
	}

	Caravan caravan() {
		return caravan;
	}

	void setOut(final Caravan road, final long now) {
		caravan = road;
		enter(Stage.ROAD, now);
	}

	Stage stage() {
		return stage;
	}

	void enter(final Stage next, final long now) {
		stage = next;
		stageSince = now;
		fading = false;
	}

	long inStage(final long now) {
		return now - stageSince;
	}

	/** True the first time it is asked, once the caravan begins to fade. */
	boolean startFading() {
		final boolean first = !fading;
		fading = true;
		return first;
	}

	void joined(final Mob trader, final List<Llama> llamas) {
		traderId = trader.getUniqueId();
		llamas.forEach(llama -> llamaIds.add(llama.getUniqueId()));
	}

	/** The trader while it lives, or null. */
	Mob trader() {
		return traderId != null && Bukkit.getEntity(traderId) instanceof Mob mob
			&& alive(mob) ? mob : null;
	}

	List<Llama> llamas() {
		return llamaIds.stream().map(Bukkit::getEntity)
			.filter(Llama.class::isInstance).map(Llama.class::cast)
			.filter(CaravanRun::alive).toList();
	}

	/** The trader and llamas still standing, as raiders see them. */
	List<LivingEntity> members() {
		final Mob trader = trader();
		return Stream.concat(Stream.ofNullable(trader), llamas().stream())
			.map(LivingEntity.class::cast).toList();
	}

	boolean isTrader(final UUID id) {
		return id.equals(traderId);
	}

	boolean isMember(final UUID id) {
		return isTrader(id) || llamaIds.contains(id);
	}

	List<UUID> memberIds() {
		return Stream.concat(Stream.ofNullable(traderId), llamaIds.stream())
			.toList();
	}

	void raidersSent(final int count) {
		raidersOnTheWay += count;
	}

	/**
	 * One raider sent found its footing or none. A search can settle before
	 * the sending is counted, so the count dips below zero meanwhile.
	 */
	void raiderSettled() {
		raidersOnTheWay--;
	}

	void raiderJoined(final LivingEntity raider) {
		raiders.add(raider.getUniqueId());
	}

	void raiderGone(final UUID id) {
		raiders.remove(id);
	}

	void raiderTransformed(final UUID from, final UUID into) {
		if (raiders.remove(from)) {
			raiders.add(into);
		}
	}

	/** The raiders standing or still on their way, the vanished dropped. */
	int raidersLeft() {
		raiders.removeIf(id -> !(Bukkit.getEntity(id) instanceof Entity raider)
			|| raider.isDead());
		return raiders.size() + raidersOnTheWay;
	}

	Set<UUID> raiders() {
		return Set.copyOf(raiders);
	}

	private static boolean alive(final Entity entity) {
		return entity.isValid() && !entity.isDead();
	}
}
