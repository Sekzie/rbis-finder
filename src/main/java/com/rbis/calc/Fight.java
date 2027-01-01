package com.rbis.calc;

import com.bisfinder.calc.Target;

/** A raid part ready to calculate: the scaled monster, and your share of killing it. */
public final class Fight
{
	public final RaidRoom room;
	public final RaidPart part;
	public final Target target;
	/** The players in the raid. */
	public final int party;
	/**
	 * How many times you deal the target's HP yourself: the part's count divided by the team (who are assumed to hit as hard
	 * as you). The count is in full health bars, while BIS Finder's target may be a phase with only part of one.
	 */
	public final double share;

	public Fight(RaidRoom room, RaidPart part, Target.Raid raid)
	{
		this.room = room;
		this.part = part;
		this.target = new Target(part.monster, null, raid);
		this.party = Math.max(1, raid.partySize);
		this.share = part.count * target.fullHp / target.hp / party;
	}
}
