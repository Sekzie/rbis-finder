package com.rbis;

import com.bisfinder.calc.Gear;

/** Lets tests in other packages look up gear. */
public final class TestGearAccess
{
	private TestGearAccess()
	{
	}

	public static Gear gear(String name)
	{
		return TestGear.gear(name);
	}
}
