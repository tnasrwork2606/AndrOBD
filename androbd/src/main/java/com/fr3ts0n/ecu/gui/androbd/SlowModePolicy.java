/*
 * Yaris Monitor - slow protocol mode with hysteresis
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Decides when the poll groups fall back to slow mode.
 * <p>
 * Below nine answers per second the adapter is treated as slow and the medium
 * and slow groups are stretched. The mode is left again only above twelve, so a
 * rate hovering around the limit cannot flip the setting every second.
 */
public final class SlowModePolicy
{
	/** enter slow mode below this many answers per second */
	public static final double ENTER_BELOW = 9.0;
	/** leave slow mode above this many answers per second */
	public static final double LEAVE_ABOVE = 12.0;

	private boolean slow;

	public boolean isSlow()
	{
		return slow;
	}

	public void reset()
	{
		slow = false;
	}

	/**
	 * @param answersPerSecond measured rate
	 * @return true when slow mode is active
	 */
	public boolean update(double answersPerSecond)
	{
		if (slow)
		{
			if (answersPerSecond > LEAVE_ABOVE)
			{
				slow = false;
			}
		}
		else if (answersPerSecond < ENTER_BELOW)
		{
			slow = true;
		}
		return slow;
	}
}
