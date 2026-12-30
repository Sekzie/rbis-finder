package com.rbis.calc;

import com.bisfinder.calc.Target;

/** A raid part ready to calculate: the scaled monster, and your share of killing it. */
public final class Fight
{
	public final RaidRoom room;
	public final RaidPart part;
	public final Target target;
	/** Health bars you kill yourself: the part's count divided by the team (who are assumed to hit as hard as you). */
	public final double share;

	public Fight(RaidRoom room, RaidPart part, Target.Raid raid)
	{
		this.room = room;
		this.part = part;
		this.target = new Target(part.monster, null, raid);
		this.share = part.count / Math.max(1, raid.partySize);
	}
}
