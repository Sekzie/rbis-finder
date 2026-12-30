package com.rbis.calc;

/** Which Warden gets powered up for phase 2 of the Wardens; the other one comes back for phase 3. */
public enum P2Warden
{
	/** Blocks melee all along, plus ranged and magic in turn: ranged first, swapping after every down. */
	ELIDINIS("Elidinis"),
	/** Blocks melee and magic. */
	TUMEKEN("Tumeken (You're insane)");

	private final String label;

	P2Warden(String label)
	{
		this.label = label;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
