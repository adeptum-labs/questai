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

package com.adeptum.questai.utility;

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;

/**
 * Display entities riding a carrier, as a rat's body or a pig's wings ride
 * theirs. Each is taken up as it spawns or its chunk's entities load,
 * rather than every display of every world being looked through for them,
 * and is removed once its carrier is gone: a display outlives the mob it
 * rode. Server thread only.
 */
public final class RiderDisplays {

	private final Predicate<Entity> isRider;
	private final Predicate<Entity> carries;
	private final Set<ItemDisplay> riders = new LinkedHashSet<>();

	/**
	 * @param isRider which displays are these riders
	 * @param carries which entities may carry one; a rider of any other goes
	 */
	public RiderDisplays(final Predicate<Entity> isRider,
		final Predicate<Entity> carries) {

		this.isRider = isRider;
		this.carries = carries;
	}

	public void track(final ItemDisplay rider) {
		riders.add(rider);
	}

	/** Takes up the riders among entities just loaded. */
	public void admit(final Collection<? extends Entity> loaded) {
		for (final Entity entity : loaded) {
			if (entity instanceof ItemDisplay display && isRider.test(display)) {
				riders.add(display);
			}
		}
	}

	/** Takes up the riders already loaded, once, at the start. */
	public void admitLoaded() {
		for (final World world : Bukkit.getWorlds()) {
			admit(world.getEntitiesByClass(ItemDisplay.class));
		}
	}

	/**
	 * Hands each rider still riding over with its carrier. One whose
	 * carrier is gone is removed, and one unloaded is let go: its chunk
	 * brings it back as a new entity.
	 */
	public void forEachRiding(final BiConsumer<ItemDisplay, Entity> action) {
		for (final Iterator<ItemDisplay> each = riders.iterator(); each.hasNext();) {
			final ItemDisplay rider = each.next();
			final Entity carrier = rider.isValid() ? rider.getVehicle() : null;
			if (carrier == null || carrier.isDead() || !carries.test(carrier)) {
				if (rider.isValid()) {
					rider.remove();
				}
				each.remove();
			} else {
				action.accept(rider, carrier);
			}
		}
	}

	/** Removes the riders whose carrier is gone, and lets go of unloaded ones. */
	public void clearStrays() {
		forEachRiding((rider, carrier) -> { });
	}

	/** How many riders are held. */
	/* default */ int size() {
		return riders.size();
	}
}
