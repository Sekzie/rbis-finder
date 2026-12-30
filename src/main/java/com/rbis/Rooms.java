package com.rbis;

import net.runelite.api.coords.WorldPoint;

/**
 * Tells which room something is in. The Chambers of Xeric are built from rooms of 32 by 32 tiles right next to each other,
 * copied from fixed places on the map (see RuneLite's InstanceTemplates): the place a tile is copied from gives its room.
 */
final class Rooms
{
	/** How close a monster has to be where rooms aren't told apart: about as far as you can see. */
	static final int NEAR = 20;
	private static final int SIZE = 32;
	private static final int WEST = 3264;
	private static final int EAST = WEST + 3 * SIZE;
	private static final int SOUTH = 5152;
	private static final int NORTH = 5472;

	private Rooms()
	{
	}

	/**
	 * The Chambers room a tile belongs to, or 0 anywhere else: Olm's room, and the other raids, where every room is a place
	 * of its own.
	 *
	 * @param p the tile on the map the instance is copied from
	 */
	static int room(WorldPoint p)
	{
		if (p.getX() < WEST || p.getX() >= EAST || p.getY() < SOUTH || p.getY() >= NORTH)
		{
			return 0;
		}
		return 1 + (p.getX() - WEST) / SIZE + 3 * ((p.getY() - SOUTH) / SIZE) + 100 * p.getPlane();
	}

	/** Whether a monster belongs to the room you're in, however close one next door may be. */
	static boolean here(WorldPoint me, WorldPoint monster, int distance)
	{
		int room = room(me);
		return room == room(monster) && (room != 0 || distance <= NEAR);
	}
}
