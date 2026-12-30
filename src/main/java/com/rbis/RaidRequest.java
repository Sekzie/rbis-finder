package com.rbis;

import com.rbis.calc.P2Warden;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidType;
import java.util.HashSet;
import java.util.Set;

/** Everything chosen in the panel. */
public final class RaidRequest
{
	/** Potions to assume. */
	public enum Boost
	{
		AUTO("Auto for the raid"),
		OVERLOAD("Overload (+)"),
		SALTS("Smelling salts"),
		POTIONS("Super combat, ranging, heart"),
		NONE("None");

		private final String label;

		Boost(String label)
		{
			this.label = label;
		}

		/** What Auto means in this raid: what the raid itself supplies, else your own potions. */
		public Boost resolve(RaidType raid)
		{
			return this != AUTO ? this : raid.cox() ? OVERLOAD : raid == RaidType.TOA ? SALTS : POTIONS;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	public RaidType raid = RaidType.COX;
	public int party = 1;
	public int invocation = 300;
	public int pathLevel;
	public P2Warden warden = P2Warden.ELIDINIS;
	/** The rooms left out, by {@link com.rbis.calc.RaidRoom#heading}. */
	public final Set<String> skippedRooms = new HashSet<>();
	public Boost boost = Boost.AUTO;
	public final RaidPlanner.Options options = new RaidPlanner.Options();
	/** Work out the gear being carried instead of only finding the best plan. */
	public boolean readGear;
}
