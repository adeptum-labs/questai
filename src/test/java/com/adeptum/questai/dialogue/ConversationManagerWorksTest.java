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


package com.adeptum.questai.dialogue;

import com.adeptum.questai.fortify.VillageWork;
import com.adeptum.questai.fortify.VillageWorksStore;
import com.adeptum.questai.fortify.WorkState;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A villager asks for materials only toward works that can be built. */
class ConversationManagerWorksTest {

	private static final String ROW_ID = "world_10_20";

	private ServerMock server;
	private VillageWorksStore worksStore;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		worksStore = mock(VillageWorksStore.class);
		when(worksStore.tierOf(ROW_ID)).thenReturn(VillageWork.WATCHTOWER.ordinal());
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private boolean worksOffered(final Predicate<VillageWork> buildable) {
		final ConversationManager manager = new ConversationManager(null, null,
			mock(VillagerProfileStore.class),
			new QuestGiving(mock(QuestManager.class), null, (who, quest) -> { }),
			mock(Standings.class), new DialogueFeatures(
				new DialogueFeatures.Works(worksStore, buildable,
					(who, rowId) -> { }), null, null));
		final ConversationState state = ConversationState.builder()
			.phase(ConversationPhase.OPTIONS)
			.build();
		state.setVillageRowId(ROW_ID);
		return manager.hasOpenWorks(server.addPlayer(), state);
	}

	@Test
	void worksThatCanBeBuiltAreOffered() {
		assertTrue(worksOffered(work -> true));
	}

	@Test
	void worksAlreadyGoingUpAreNotOffered() {
		final WorkState building = new WorkState();
		building.setSite(new StoredLocation(UUID.randomUUID(), 0, 64, 0));
		when(worksStore.get(ROW_ID)).thenReturn(building);

		assertFalse(worksOffered(work -> true),
			"nothing more can be taken toward works being built");
	}

	@Test
	void worksSetAsideAreNotOffered() {
		assertFalse(worksOffered(work -> work != VillageWork.WATCHTOWER));
	}
}
