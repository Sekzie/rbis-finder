package com.rbis.calc;

/** The raids (and their modes) RBIS knows. */
public enum RaidType
{
	COX("Chambers of Xeric", 1, 100, "Normal raids shuffle the rooms. This is the Challenge Mode and full layout order."),
	COX_CM("Chambers of Xeric (CM)", 1, 100, ""),
	TOB_ENTRY("Theatre of Blood (Entry)", 1, 5, ""),
	TOB("Theatre of Blood", 1, 5, ""),
	TOB_HARD("Theatre of Blood (Hard)", 1, 5, ""),
	TOA("Tombs of Amascut", 1, 8, "The four paths can be done in any order.");

	public final String label;
	public final int minParty;
	public final int maxParty;
	/** What to know about the order the rooms are listed in; empty when it's always the same. */
	public final String orderNote;

	RaidType(String label, int minParty, int maxParty, String orderNote)
	{
		this.orderNote = orderNote;
		this.label = label;
		this.minParty = minParty;
		this.maxParty = maxParty;
	}

	public boolean cox()
	{
		return this == COX || this == COX_CM;
	}

	public boolean tob()
	{
		return this == TOB || this == TOB_ENTRY || this == TOB_HARD;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
