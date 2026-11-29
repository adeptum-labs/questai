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

import com.adeptum.questai.SubPlugin;
import com.adeptum.questai.caravan.CaravanRun.Stage;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.quest.CaravanEscort;
import com.adeptum.questai.quest.CollectCounter;
import com.adeptum.questai.quest.PlacedEntityStore;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.quest.QuestProgress;
import com.adeptum.questai.quest.QuestRewards;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.quest.TreasureLoot;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.utility.GroundSearch;
import com.adeptum.questai.utility.Nearby;
import com.adeptum.questai.utility.SpawnGround;
import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.EntityUnleashEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * Sends out and sees home the caravans of escort quests. A caravan appears
 * behind its escort, walks up to them and sets out on the road, stopping
 * whenever they fall behind; once there it pays out, lingers a while and
 * fades away. Nothing of it is saved: a caravan is out only while its
 * escort is on the server.
 */
public class CaravanManager implements SubPlugin, CaravanEscort {

	private static final long PERIOD_TICKS = 20L;
	private static final long STEP_MILLIS = 1_000L;
	private static final double SPAWN_MIN = 18;
	private static final double SPAWN_MAX = 24;
	private static final int SPAWN_TRIES = 8;
	/** Tries out of sight before any side will do. */
	private static final int BEHIND_TRIES = 5;
	private static final int LLAMAS = 2;
	private static final double JOINED_DISTANCE = 6;
	private static final long JOIN_MILLIS = 20_000L;
	/** How near a player must be for a caravan to bother being seen. */
	private static final double WATCHED_RADIUS = 32;
	private static final long LINGER_MILLIS = 30_000L;
	private static final long FLEE_MILLIS = 5_000L;
	private static final long FADE_MILLIS = 2_000L;
	private static final double FLEE_DISTANCE = 16;
	private static final double LEASH_REACH = 10;
	private static final double FOLLOW_RANGE = 64;
	private static final int LOOT_SIZE = 27;
	private static final Particle.Spell FADE_COLOUR =
		new Particle.Spell(Color.fromRGB(0xF6F6F6), 1.0f);
	private static final Material[] CARPETS = {Material.RED_CARPET,
		Material.BLUE_CARPET, Material.YELLOW_CARPET, Material.GREEN_CARPET,
		Material.PURPLE_CARPET, Material.ORANGE_CARPET};

	private final JavaPlugin plugin;
	private final VillageRegistry registry;
	private final Standings standings;
	private final VillagerProfileStore profiles;
	private final QuestManager questManager;
	private final QuestRewards rewards;
	private final PlacedEntityStore placed;
	private final CaravanAmbush ambush;
	private final CaravanMover mover;
	private final RandomGenerator random;
	private final int ambushes;

	/** The caravans on the road, by the quest each serves. */
	private final Map<UUID, CaravanRun> runs = new LinkedHashMap<>();
	/** Caravans done with their quest, on their way out of the world. */
	private final List<CaravanRun> departing = new ArrayList<>();
	private long now;
	private BukkitTask task;

	public CaravanManager(final JavaPlugin plugin, final VillageRegistry registry,
		final Standings standings, final VillagerProfileStore profiles,
		final MobForge forge, final QuestSystem quests) {

		this(plugin, registry, standings, profiles, forge, quests,
			new PathfinderCaravanMover(), ThreadLocalRandom.current());
	}

	/* default */ CaravanManager(final JavaPlugin plugin,
		final VillageRegistry registry, final Standings standings,
		final VillagerProfileStore profiles, final MobForge forge,
		final QuestSystem quests, final CaravanMover mover,
		final RandomGenerator random) {

		this.plugin = plugin;
		this.registry = registry;
		this.standings = standings;
		this.profiles = profiles;
		this.questManager = quests.manager();
		this.rewards = quests.rewards();
		this.placed = quests.placed();
		this.ambush = new CaravanAmbush(plugin, forge, random);
		this.mover = mover;
		this.random = random;
		this.ambushes = plugin.getConfig().getInt("villages.caravan.ambushes", 2);
	}

	@Override
	public void onEnable() {
		task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick,
			PERIOD_TICKS, PERIOD_TICKS);
	}

	/** A stop is seen by nobody: every caravan simply goes. */
	@Override
	public void onDisable() {
		if (task != null) {
			task.cancel();
		}
		Stream.concat(runs.values().stream(), departing.stream())
			.forEach(this::removeQuietly);
		runs.clear();
		departing.clear();
	}

	/** Looks for ground behind the escort, out of view, to appear on. */
	@Override
	public void start(final Player player, final Quest quest) {
		final CaravanRun run = new CaravanRun(player.getUniqueId(), quest);
		runs.put(quest.getId(), run);
		final Location from = player.getLocation();
		final int[] tries = {0};
		GroundSearch.find(plugin,
			() -> spawnCandidate(from, tries[0]++ < BEHIND_TRIES), SPAWN_TRIES,
			spot -> SpawnGround.findSurface(spot.getWorld(), spot.getBlockX(),
				spot.getBlockZ()),
			spot -> appear(run, spot), () -> loseTheWay(run));
	}

	/**
	 * Takes a caravan off the road when its quest ends undone: abandoned or
	 * run out of time, it drinks its potion and is gone.
	 */
	@Override
	public void end(final Player player, final Quest quest) {
		final CaravanRun run = runs.remove(quest.getId());
		if (run != null) {
			run.enter(Stage.LEAVING, now - LINGER_MILLIS);
			departing.add(run);
		}
	}

	/** True while the quest's caravan is on the road. */
	/* default */ boolean onTheRoad(final UUID questId) {
		final CaravanRun run = runs.get(questId);
		return run != null && run.stage() == Stage.ROAD;
	}

	/** How many caravans are out in the world, on the road or leaving. */
	/* default */ int caravansOut() {
		return runs.size() + departing.size();
	}

	private Location spawnCandidate(final Location from, final boolean behind) {
		final double angle = random.nextDouble() * 2 * Math.PI;
		final Vector side = new Vector(Math.cos(angle), 0, Math.sin(angle));
		final Vector look = from.getDirection().setY(0);
		if (behind && side.dot(look) >= 0) {
			side.multiply(-1);
		}
		final double distance = SPAWN_MIN
			+ random.nextDouble() * (SPAWN_MAX - SPAWN_MIN);
		return from.clone().add(side.multiply(distance));
	}

	private void appear(final CaravanRun run, final Location spot) {
		final Player player = Bukkit.getPlayer(run.playerId());
		if (runs.get(run.quest().getId()) != run || player == null) {
			return;
		}
		final World world = spot.getWorld();
		final WanderingTrader trader = world.spawn(spot, WanderingTrader.class,
			spawned -> dressTrader(spawned, run));
		final List<Llama> llamas = new ArrayList<>();
		for (int i = 0; i < LLAMAS; i++) {
			final Llama llama = world.spawn(beside(spot, i), Llama.class,
				this::dressLlama);
			llama.setLeashHolder(trader);
			llamas.add(llama);
		}
		run.joined(trader, llamas);
		run.members().forEach(member -> placed.recordCaravan(
			member.getLocation(), member.getUniqueId()));
		run.enter(Stage.JOINING, now);

		world.playSound(spot, Sound.ENTITY_WANDERING_TRADER_REAPPEARED, 1.0f, 1.0f);
		world.playSound(spot, Sound.ENTITY_LLAMA_AMBIENT, 1.0f, 1.0f);
		run.members().forEach(CaravanManager::puff);
		player.sendMessage("§6A caravan of " + originName(run)
			+ " draws up behind you.");
	}

	private void dressTrader(final WanderingTrader trader, final CaravanRun run) {
		trader.customName(Component.text(originName(run) + " caravan",
			NamedTextColor.GOLD));
		trader.setCustomNameVisible(true);
		trader.setPersistent(false);
		trader.setCanDrinkPotion(false);
		trader.setCanDrinkMilk(false);
		// Waypoints lie further ahead than a trader looks for a path
		final AttributeInstance range = trader.getAttribute(Attribute.FOLLOW_RANGE);
		if (range != null) {
			range.setBaseValue(FOLLOW_RANGE);
		}
		trader.setRemoveWhenFarAway(false);
	}

	private void dressLlama(final Llama llama) {
		llama.setPersistent(false);
		llama.setCarryingChest(true);
		llama.getInventory().setDecor(
			new ItemStack(CARPETS[random.nextInt(CARPETS.length)]));
		llama.setRemoveWhenFarAway(false);
	}

	private static Location beside(final Location spot, final int index) {
		final Location ground = SpawnGround.findNear(spot.getWorld(),
			spot.getBlockX() + (index == 0 ? 2 : -2), spot.getBlockY(),
			spot.getBlockZ() + 1);
		return ground == null ? spot : ground;
	}

	private static void puff(final Entity entity) {
		entity.getWorld().spawnParticle(Particle.CLOUD,
			entity.getLocation().add(0, 1, 0), 20, 0.4, 0.6, 0.4, 0.02);
	}

	/** Nowhere to appear: the quest is off, through no fault of the escort. */
	private void loseTheWay(final CaravanRun run) {
		if (runs.remove(run.quest().getId()) != run) {
			return;
		}
		final Player player = Bukkit.getPlayer(run.playerId());
		final QuestProgress progress = progressOf(run, player);
		if (progress != null && questManager.withdrawQuest(player, progress)) {
			QuestTags.removeFrom(player.getInventory(), run.quest());
			player.sendMessage("§cThe caravan could not find its way to you.");
		}
	}

	private QuestProgress progressOf(final CaravanRun run, final Player player) {
		return player == null ? null
			: questManager.findQuest(player, run.quest().getId());
	}

	/* default */ void tick() {
		now += STEP_MILLIS;
		for (final CaravanRun run : List.copyOf(runs.values())) {
			advance(run);
		}
		departing.removeIf(this::depart);
	}

	private void advance(final CaravanRun run) {
		final Player player = Bukkit.getPlayer(run.playerId());
		final QuestProgress progress = progressOf(run, player);
		if (progress == null) {
			runs.remove(run.quest().getId());
			removeQuietly(run);
			return;
		}
		switch (run.stage()) {
			case JOINING -> join(run, player, progress);
			case ROAD -> travel(run, player, progress);
			case APPEARING, LEAVING, FLEEING -> {
				// Still looking for ground, or no longer on the road
			}
		}
	}

	private void join(final CaravanRun run, final Player player,
		final QuestProgress progress) {

		final NamedVillage destination = destinationOf(run, player, progress);
		if (destination == null) {
			return;
		}
		final Mob trader = run.trader();
		if (trader == null) {
			fail(run, player);
			return;
		}
		final Location at = trader.getLocation();
		if (at.getWorld() == player.getWorld()
			&& at.distance(player.getLocation()) <= JOINED_DISTANCE
			|| run.inStage(now) >= JOIN_MILLIS) {
			run.setOut(new Caravan(new CaravanRoute(at.getX(), at.getZ(),
				destination.centre().x(), destination.centre().z(), ambushes),
				now), now);
			player.sendMessage("§6The caravan sets out for "
				+ destination.name() + ". Keep it close.");
		} else {
			mover.moveTo(trader, player.getLocation().getX(),
				player.getLocation().getZ());
		}
	}

	private void travel(final CaravanRun run, final Player player,
		final QuestProgress progress) {

		if (destinationOf(run, player, progress) == null) {
			return;
		}
		keepLeashed(run);
		final Caravan caravan = run.caravan();
		final Caravan.Outcome outcome = caravan.step(now, new View(run, player));
		progress.setCurrent(caravan.progressPercent());
		switch (outcome) {
			case WAITING -> player.sendActionBar(
				Component.text("The caravan waits for you.", NamedTextColor.YELLOW));
			case ARRIVED -> arrive(run, player, progress);
			case FAILED -> fail(run, player);
			case MOVING, FIGHTING -> {
				// The road goes on
			}
		}
	}

	/**
	 * The village the caravan is bound for, followed through a merge, or
	 * null when it is gone and the quest with it.
	 */
	private NamedVillage destinationOf(final CaravanRun run, final Player player,
		final QuestProgress progress) {

		final Quest quest = run.quest();
		final NamedVillage destination =
			registry.byRowId(quest.getDestinationVillageId());
		if (destination == null) {
			runs.remove(quest.getId());
			if (questManager.withdrawQuest(player, progress)) {
				QuestTags.removeFrom(player.getInventory(), quest);
				player.sendMessage("§cThe village your caravan was bound for"
					+ " is no more.");
			}
			removeQuietly(run);
			return null;
		}
		if (!destination.id().equals(quest.getDestinationVillageId())) {
			quest.setDestinationVillageId(destination.id());
			quest.getObjective().setTarget(destination.name());
			quest.setDestination(destination.centre().toLocation());
			if (run.caravan() != null) {
				run.caravan().retarget(destination.centre().x(),
					destination.centre().z());
			}
		}
		return destination;
	}

	/** Takes back a llama whose lead broke, wherever it strayed to. */
	private void keepLeashed(final CaravanRun run) {
		final Mob trader = run.trader();
		if (trader == null) {
			return;
		}
		for (final Llama llama : run.llamas()) {
			if (llama.isLeashed()) {
				continue;
			}
			if (llama.getWorld() != trader.getWorld() || llama.getLocation()
				.distance(trader.getLocation()) > LEASH_REACH) {
				llama.teleport(trader.getLocation());
			}
			llama.setLeashHolder(trader);
		}
	}

	private void arrive(final CaravanRun run, final Player player,
		final QuestProgress progress) {

		runs.remove(run.quest().getId());
		final Quest quest = run.quest();
		final NamedVillage origin = registry.byRowId(quest.getOriginVillageId());
		final NamedVillage destination =
			registry.byRowId(quest.getDestinationVillageId());
		final Mob trader = run.trader();
		rewards.complete(player, progress, "§aThe caravan has reached "
			+ destination.name() + " safely.");

		final int deed = Reputation.CARAVAN_ARRIVED
			+ run.caravan().llamasAtArrival() * Reputation.CARAVAN_LLAMA;
		standings.change(player, origin, deed);
		if (origin == null || !origin.id().equals(destination.id())) {
			standings.change(player, destination, deed);
		}
		remember(player, trader.getLocation(), origin, destination);
		unloadCargo(run, player, trader);
		run.enter(Stage.LEAVING, now);
		departing.add(run);
	}

	/** The villagers at either end recall who brought the caravan through. */
	private void remember(final Player player, final Location arrival,
		final NamedVillage origin, final NamedVillage destination) {

		final Set<UUID> witnesses = new LinkedHashSet<>(profiledNear(arrival));
		if (origin != null && origin.centre().toLocation() != null) {
			witnesses.addAll(profiledNear(origin.centre().toLocation()));
		}
		profiles.recordWitnessed(witnesses, List.of(player.getUniqueId()),
			MemoryEvent.Type.CARAVAN_ESCORTED, "the caravan from "
				+ (origin == null ? "afar" : origin.name()) + " to "
				+ destination.name());
	}

	private List<UUID> profiledNear(final Location location) {
		return Nearby.villagers(location, StoredLocation.NEIGHBOURHOOD_RADIUS)
			.stream().map(Villager::getUniqueId)
			.filter(profiles::hasProfile).toList();
	}

	/** Each llama still with the caravan pays out a treasure's worth. */
	private void unloadCargo(final CaravanRun run, final Player player,
		final Mob trader) {

		final Location at = trader.getLocation();
		for (final Llama llama : run.llamas()) {
			final Inventory cargo = Bukkit.createInventory(null, LOOT_SIZE);
			TreasureLoot.fill(cargo,
				RelicItems.ownedRelics(player.getInventory().getContents()));
			for (final ItemStack item : cargo.getContents()) {
				if (item != null) {
					// Cargo is a find like a treasure chest's, not a gathering
					at.getWorld().dropItemNaturally(at, item,
						CollectCounter::markSpilled);
				}
			}
			llama.getWorld().playSound(llama.getLocation(),
				Sound.ENTITY_LLAMA_CHEST, 1.0f, 1.0f);
		}
	}

	/**
	 * The trader fell: the quest is failed and its chain broken, the giver's
	 * village counts the loss, and the llamas left bolt.
	 */
	private void fail(final CaravanRun run, final Player player) {
		final Quest quest = run.quest();
		runs.remove(quest.getId());
		standings.change(player, registry.byRowId(quest.getOriginVillageId()),
			Reputation.CARAVAN_LOST);
		questManager.abandonQuest(player, quest.getId());
		player.sendMessage("§cThe caravan's trader has fallen. Its goods are"
			+ " lost on the road.");
		run.enter(Stage.FLEEING, now);
		departing.add(run);
	}

	/**
	 * Plays one more second of a caravan's way out.
	 *
	 * @return true once it is gone
	 */
	private boolean depart(final CaravanRun run) {
		final List<LivingEntity> members = run.members();
		if (members.isEmpty() || !watched(members.getFirst())) {
			removeQuietly(run);
			return true;
		}
		final long fadeAt = run.stage() == Stage.LEAVING ? LINGER_MILLIS
			: FLEE_MILLIS;
		final long elapsed = run.inStage(now);
		if (elapsed >= fadeAt + FADE_MILLIS) {
			vanish(run);
			return true;
		}
		if (elapsed >= fadeAt && run.startFading()) {
			fade(run, members);
		} else if (elapsed < fadeAt && run.stage() == Stage.FLEEING) {
			members.forEach(member -> bolt(member, run));
		}
		return false;
	}

	private static boolean watched(final Entity entity) {
		return !Nearby.players(entity.getLocation(), WATCHED_RADIUS).isEmpty();
	}

	private void bolt(final LivingEntity llama, final CaravanRun run) {
		final Player escort = Bukkit.getPlayer(run.playerId());
		if (!(llama instanceof Mob mob) || escort == null
			|| escort.getWorld() != llama.getWorld()) {
			return;
		}
		final Vector away = llama.getLocation().toVector()
			.subtract(escort.getLocation().toVector()).setY(0);
		if (away.lengthSquared() == 0) {
			away.setX(1);
		}
		final Location to = llama.getLocation()
			.add(away.normalize().multiply(FLEE_DISTANCE));
		mover.moveTo(mob, to.getX(), to.getZ());
	}

	private static void fade(final CaravanRun run,
		final List<LivingEntity> members) {

		final Mob trader = run.trader();
		if (trader != null) {
			trader.getWorld().playSound(trader.getLocation(),
				Sound.ENTITY_WANDERING_TRADER_DRINK_POTION, 1.0f, 1.0f);
		}
		for (final LivingEntity member : members) {
			member.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,
				(int) (FADE_MILLIS / 50) + 20, 0));
			member.getWorld().spawnParticle(Particle.EFFECT,
				member.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0.05,
				FADE_COLOUR);
		}
	}

	private void vanish(final CaravanRun run) {
		for (final LivingEntity member : run.members()) {
			member.getWorld().playSound(member.getLocation(),
				Sound.ENTITY_WANDERING_TRADER_DISAPPEARED, 1.0f, 1.0f);
			puff(member);
		}
		removeQuietly(run);
	}

	private void removeQuietly(final CaravanRun run) {
		Stream.concat(run.memberIds().stream(), run.raiders().stream())
			.map(Bukkit::getEntity).filter(Objects::nonNull)
			.forEach(Entity::remove);
		run.memberIds().forEach(placed::forgetCaravan);
	}

	private Stream<CaravanRun> allRuns() {
		return Stream.concat(runs.values().stream(), departing.stream());
	}

	private String originName(final CaravanRun run) {
		final NamedVillage origin =
			registry.byRowId(run.quest().getOriginVillageId());
		return origin == null ? "A distant village" : origin.name();
	}

	/** Leaving takes the escort's caravans along at once, unseen. */
	@EventHandler(priority = EventPriority.LOW)
	public void onPlayerQuit(final PlayerQuitEvent event) {
		final UUID playerId = event.getPlayer().getUniqueId();
		runs.values().removeIf(run -> leaveWith(run, playerId));
		departing.removeIf(run -> leaveWith(run, playerId));
	}

	private boolean leaveWith(final CaravanRun run, final UUID playerId) {
		if (!run.playerId().equals(playerId)) {
			return false;
		}
		removeQuietly(run);
		return true;
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityDeath(final EntityDeathEvent event) {
		final UUID id = event.getEntity().getUniqueId();
		allRuns().forEach(run -> {
			run.raiderGone(id);
			if (run.isMember(id)) {
				placed.forgetCaravan(id);
			}
		});
	}

	/**
	 * A caravan is never saved, so one whose trader's chunk unloads is gone:
	 * its escort left it far behind, and the run is off with no blame.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntityRemove(final EntityRemoveEvent event) {
		final UUID id = event.getEntity().getUniqueId();
		allRuns().forEach(run -> run.raiderGone(id));
		final CaravanRun lost = runs.values().stream()
			.filter(run -> run.isTrader(id)).findFirst().orElse(null);
		if (lost != null && event.getCause() == EntityRemoveEvent.Cause.UNLOAD) {
			runs.remove(lost.quest().getId());
			removeQuietly(lost);
			turnBack(lost);
		}
		if (allRuns().anyMatch(run -> run.isMember(id)) || lost != null) {
			placed.forgetCaravan(id);
		}
	}

	private void turnBack(final CaravanRun run) {
		final Player player = Bukkit.getPlayer(run.playerId());
		final QuestProgress progress = progressOf(run, player);
		if (progress != null && questManager.withdrawQuest(player, progress)) {
			QuestTags.removeFrom(player.getInventory(), run.quest());
			player.sendMessage("§eLeft far behind, the caravan turned back.");
		}
	}

	/** A raider that drowns comes back as a drowned, still a raider. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityTransform(final EntityTransformEvent event) {
		final UUID from = event.getEntity().getUniqueId();
		final UUID into = event.getTransformedEntity().getUniqueId();
		allRuns().forEach(run -> run.raiderTransformed(from, into));
	}

	/** The caravan trades with no one and carries no rider. */
	@EventHandler(ignoreCancelled = true)
	public void onInteract(final PlayerInteractEntityEvent event) {
		if (isCaravan(event.getRightClicked())) {
			event.setCancelled(true);
		}
	}

	/**
	 * A llama keeps its lead: no player takes it off, and one that snaps
	 * drops no lead to be had for free.
	 */
	@EventHandler(ignoreCancelled = true)
	public void onUnleash(final EntityUnleashEvent event) {
		if (!isCaravan(event.getEntity())) {
			return;
		}
		if (event instanceof PlayerUnleashEntityEvent) {
			event.setCancelled(true);
		} else {
			event.setDropLeash(false);
		}
	}

	@EventHandler(ignoreCancelled = true)
	public void onLeash(final PlayerLeashEntityEvent event) {
		if (isCaravan(event.getEntity())) {
			event.setCancelled(true);
		}
	}

	private boolean isCaravan(final Entity entity) {
		final UUID id = entity.getUniqueId();
		return allRuns().anyMatch(run -> run.isMember(id));
	}

	/** The world as one caravan's run sees it, for one step. */
	private final class View implements CaravanWorld {

		private final CaravanRun run;
		private final Player escort;

		View(final CaravanRun run, final Player escort) {
			this.run = run;
			this.escort = escort;
		}

		@Override
		public boolean traderAlive() {
			return run.trader() != null;
		}

		@Override
		public int llamasAlive() {
			return run.llamas().size();
		}

		@Override
		public double escortDistance() {
			final Location at = run.trader().getLocation();
			return escort.getWorld() == at.getWorld()
				? escort.getLocation().distance(at) : Double.POSITIVE_INFINITY;
		}

		@Override
		public double traderX() {
			return run.trader().getLocation().getX();
		}

		@Override
		public double traderZ() {
			return run.trader().getLocation().getZ();
		}

		@Override
		public int ambushersAlive() {
			return run.raidersLeft();
		}

		@Override
		public void moveTo(final double x, final double z) {
			mover.moveTo(run.trader(), x, z);
		}

		@Override
		public void hop(final double x, final double z) {
			final Mob trader = run.trader();
			if (mover.hop(trader, x, z)) {
				for (final Llama llama : run.llamas()) {
					llama.teleport(trader.getLocation());
					llama.setLeashHolder(trader);
				}
			}
		}

		@Override
		public void halt() {
			final Mob trader = run.trader();
			if (trader != null) {
				mover.halt(trader);
			}
		}

		@Override
		public void spawnAmbush() {
			run.raidersSent(ambush.raise(run.trader().getLocation(),
				run::members, run::raiderJoined, run::raiderSettled));
			escort.sendMessage("§4Raiders fall upon the caravan!");
			escort.playSound(escort.getLocation(), Sound.EVENT_RAID_HORN,
				1.0f, 1.0f);
		}
	}
}
