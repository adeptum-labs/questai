package com.adeptum.questai.fortify;

import com.adeptum.questai.villager.StoredLocation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * How far one village has got: which project is active, how much has been
 * donated toward it, and how much of it physically stands.
 */
@Getter
@Setter
public class WorkState {

	/** Index into the tier ladder; equal to the ladder size when finished. */
	private int tier;
	/** How many construction stages of the active project have been placed. */
	private int stage;
	/** When the last stage was placed, so a restart resumes rather than skips. */
	private long stageAt;
	/** Chosen origin of the active project, null until the build begins. */
	private StoredLocation site;
	/** Quarter turns applied to the structure at placement. */
	private int rotation;
	private final Map<String, Integer> tally = new LinkedHashMap<>();
	/** Where each finished tier stands, so later tiers can respect it. */
	private final Map<Integer, BuiltSite> builtSites = new LinkedHashMap<>();
	/** Ring slots built clockwise from the gate; palisade tier only. */
	private int frontForward;
	/** Ring slots built the other way; palisade tier only. */
	private int frontBackward;
	/** Ring indices skipped over water, cliffs or player builds. */
	private final List<Integer> ringGaps = new ArrayList<>();

	/** A completed structure's origin and the quarter turns it was given. */
	public record BuiltSite(StoredLocation origin, int rotation) {
	}
}
