/*
 * Yaris Monitor - what the service does with the link and the screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The decisions the trip service takes around the adapter link, kept in plain
 * Java so they can be tested without a phone or an adapter.
 * <p>
 * Three rules live here:
 * <ul>
 * <li>a new connection needs the adapter set up once, whether or not a screen
 * is open, so a reconnected adapter is never left uninitialised;</li>
 * <li>a screen that reattaches only displays, it never sets the adapter up
 * again, because a reset in the middle of a trip interrupts the readings;</li>
 * <li>Demo mode is running without an adapter: it reports a connected state and
 * never runs the reconnect loop.</li>
 * </ul>
 */
public final class LinkPolicy
{
	/** the link states the decisions need, mirroring CommService.STATE */
	public enum Link
	{
		/** nothing is connected */
		OFFLINE,
		/** a connection attempt is running */
		CONNECTING,
		/** the adapter answers */
		CONNECTED
	}

	private LinkPolicy()
	{
		// static use only
	}

	/**
	 * @param screenReattaching true when this state arrived because a screen
	 *                          came back, not because the link changed
	 * @param previous the link state the service saw before
	 * @param next the link state now
	 * @return true when the adapter has to be set up for a new connection
	 */
	public static boolean needsAdapterSetup(boolean screenReattaching, Link previous, Link next)
	{
		if (screenReattaching)
		{
			// a reattached screen only displays: no setup, no reset
			return false;
		}
		return next == Link.CONNECTED && previous != Link.CONNECTED;
	}

	/**
	 * The state to show on a screen that just attached. Demo mode has no comm
	 * object at all, but it is running and recording, so it must not be shown as
	 * offline: that would stop the demo.
	 *
	 * @param demo true in demo mode
	 * @param link the real link state
	 * @return the state to display
	 */
	public static Link stateToShow(boolean demo, Link link)
	{
		return demo ? Link.CONNECTED : link;
	}

	/**
	 * @param demo true in demo mode
	 * @param tripOpen a trip is open, grace period included
	 * @param link the current link state
	 * @return true when the service may try the adapter again
	 */
	public static boolean reconnectAllowed(boolean demo, boolean tripOpen, Link link)
	{
		if (demo)
		{
			// there is no adapter to reach in demo mode
			return false;
		}
		return tripOpen && link != Link.CONNECTED && link != Link.CONNECTING;
	}
}
