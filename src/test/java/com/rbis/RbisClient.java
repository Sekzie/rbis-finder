package com.rbis;

import com.bisfinder.BisFinderPlugin;
import java.io.File;
import java.lang.reflect.Method;
import javax.swing.SwingUtilities;
import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;
import net.runelite.client.ui.ClientUI;

/** Launches RuneLite with BIS Finder and RBIS loaded. */
public class RbisClient
{
	/** Creating this file closes the client without RuneLite asking whether you're sure, so it can be started again. */
	private static final File CLOSE = new File(System.getProperty("user.home"), ".rbis/close");

	@SuppressWarnings("unchecked") // loadBuiltin takes a generic varargs array of plugin classes
	public static void main(String[] args) throws Exception
	{
		CLOSE.delete(); // left over from a client that was already gone
		Thread t = new Thread(RbisClient::waitForClose, "RBIS close request");
		t.setDaemon(true);
		t.start();
		ExternalPluginManager.loadBuiltin(BisFinderPlugin.class, RbisPlugin.class);
		RuneLite.main(args);
	}

	private static void waitForClose()
	{
		try
		{
			while (!CLOSE.exists() || RuneLite.getInjector() == null)
			{
				Thread.sleep(500);
			}
			CLOSE.delete();
			// what the window's close button does once you've confirmed: saves the settings, then exits
			ClientUI ui = RuneLite.getInjector().getInstance(ClientUI.class);
			Method shutdown = ClientUI.class.getDeclaredMethod("shutdownClient");
			shutdown.setAccessible(true);
			SwingUtilities.invokeAndWait(() ->
			{
				try
				{
					shutdown.invoke(ui);
				}
				catch (ReflectiveOperationException e)
				{
					throw new IllegalStateException(e);
				}
			});
		}
		catch (Exception e)
		{
			System.err.println("RBIS couldn't close the client: " + e);
		}
	}
}
