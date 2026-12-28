/*
 * Yaris Monitor - which car is this
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.List;

/**
 * What to do when a car connects: take the one car which matches, or ask.
 * <p>
 * Recording starts at once either way; the answer is only used to write the car
 * on the trip, and he can change it afterwards.
 */
public final class CarChoice
{
	/** the one car which matched */
	public static final int CHOSEN = 0;
	/** nothing matched: a car which was never seen before */
	public static final int ASK_UNKNOWN = 1;
	/** more than one car matched */
	public static final int ASK_AMBIGUOUS = 2;

	public final int kind;
	public final long carId;

	private CarChoice(int kind, long carId)
	{
		this.kind = kind;
		this.carId = carId;
	}

	/**
	 * @param matching the cars whose remembered fingerprint equals this one
	 * @return the decision
	 */
	public static CarChoice of(List<Long> matching)
	{
		if (matching == null || matching.isEmpty())
		{
			return new CarChoice(ASK_UNKNOWN, 0L);
		}
		if (matching.size() > 1)
		{
			return new CarChoice(ASK_AMBIGUOUS, 0L);
		}
		return new CarChoice(CHOSEN, matching.get(0).longValue());
	}

	/** @return true when he has to answer before the trip knows its car */
	public boolean asks()
	{
		return kind != CHOSEN;
	}

	/**
	 * @param chosen the car he picked
	 * @param selected the car the pages were showing
	 * @return true when the pages should switch to the chosen car
	 */
	public static boolean switchesPages(boolean chosen, long chosenId, long selected)
	{
		return chosen && chosenId > 0 && chosenId != selected;
	}
}
