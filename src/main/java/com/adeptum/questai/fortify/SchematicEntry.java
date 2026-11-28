package com.adeptum.questai.fortify;

/**
 * One block of a structure in local coordinates, with the block state suffix
 * it needs and the stage that places it.
 */
public record SchematicEntry(int x, int y, int z, PaletteRole role,
	String state, BuildStage stage) {

	/**
	 * Whether this block comes down once the build is finished, as the
	 * survey stakes and the scaffolding do: where it stood is not the
	 * standing works.
	 */
	public boolean temporary() {
		return role == PaletteRole.SCAFFOLDING || stage == BuildStage.SURVEY;
	}
}
