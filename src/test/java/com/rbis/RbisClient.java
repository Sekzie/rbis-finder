package com.rbis;

import com.bisfinder.BisFinderPlugin;
import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Launches RuneLite with BIS Finder and RBIS loaded. */
public class RbisClient
{
	@SuppressWarnings("unchecked") // loadBuiltin takes a generic varargs array of plugin classes
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(BisFinderPlugin.class, RbisPlugin.class);
		RuneLite.main(args);
	}
}
