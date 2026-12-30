package com.rbis.calc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A raid room: its monsters, ticked on or off as one in the panel. */
public final class RaidRoom
{
	public final String name;
	/** What was assumed about the room, shown as its tooltip. */
	public final String note;
	public final List<RaidPart> parts = new ArrayList<>();
	/**
	 * True when the parts are one health bar whose form changes on a timer (Nylocas Vasilias, Akkha's prayers): you spend
	 * the same time on each form, instead of having to kill each one.
	 */
	public final boolean timeShared;
	/** Rooms with the same place are one fight without a break in between, so the switch limit counts across them. */
	public String place;
	/** What the room is listed under. Rooms with the same heading can't be done without each other: one tick for all. */
	public String heading;
	/** Special attack energy isn't filled up before this room (Chambers of Xeric). */
	public boolean keepsEnergy;

	RaidRoom(String name, String note, boolean timeShared, RaidPart... parts)
	{
		this.name = name;
		this.place = name;
		this.heading = name;
		this.note = note;
		this.timeShared = timeShared;
		this.parts.addAll(Arrays.asList(parts));
	}

	RaidRoom at(String place)
	{
		this.place = place;
		this.heading = place;
		return this;
	}

	RaidRoom under(String heading)
	{
		this.heading = heading;
		return this;
	}
}
