/*
 * Yaris Monitor - deceleration fuel cut
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Detects a deceleration fuel cut from the data itself.
 * <p>
 * A fixed throttle threshold cannot work: on this car a closed throttle reads
 * about 17 to 18 percent on PID 11, not zero. So the closed throttle value is
 * learned from the lowest throttle seen while the car is moving, and a cut
 * needs the current throttle to sit within one percent of it, with the car
 * rolling and the engine turning.
 * <p>
 * The relative throttle (PID 45) is polled slowly, so it is only used when it
 * arrived recently, and then only to veto a cut, never to force one.
 */
public final class FuelCutDetector
{
	/** the car must be moving */
	public static final double MIN_SPEED_KMH = 10.0;
	/** the engine must be turning */
	public static final double MIN_RPM = 1200.0;
	/**
	 * how close to the learned closed throttle counts as closed. The closed
	 * position on this car reads anywhere from about 17.3 to 18.4 percent, so the
	 * band has to be wider than that spread.
	 */
	public static final double CLOSED_MARGIN_PCT = 1.5;
	/** a relative throttle reading older than this is stale */
	public static final long RELATIVE_FRESH_MS = 2000L;
	/** above this the relative throttle says the throttle is open */
	public static final double RELATIVE_OPEN_PCT = 3.0;
	/** samples needed before the learned value is trusted */
	public static final int LEARN_SAMPLES = 3;

	private double closedThrottlePct = Double.NaN;
	private double currentThrottlePct = Double.NaN;
	private double relativeThrottlePct = Double.NaN;
	private long relativeThrottleMs = -1L;
	private int learnSamples;

	/**
	 * report a throttle position reading
	 *
	 * @param throttlePct throttle position A in percent
	 * @param speedKmh speed at that moment
	 */
	public void onThrottle(double throttlePct, double speedKmh)
	{
		currentThrottlePct = throttlePct;
		if (Double.isNaN(throttlePct) || !(speedKmh > MIN_SPEED_KMH))
		{
			return;
		}
		if (Double.isNaN(closedThrottlePct) || throttlePct < closedThrottlePct)
		{
			closedThrottlePct = throttlePct;
		}
		learnSamples++;
	}

	/**
	 * report a relative throttle reading
	 *
	 * @param relativePct relative throttle in percent
	 * @param timestampMs time the reading arrived
	 */
	public void onRelativeThrottle(double relativePct, long timestampMs)
	{
		relativeThrottlePct = relativePct;
		relativeThrottleMs = timestampMs;
	}

	public double getClosedThrottlePct()
	{
		return closedThrottlePct;
	}

	public double getCurrentThrottlePct()
	{
		return currentThrottlePct;
	}

	/**
	 * @param speedKmh current speed
	 * @param rpm current engine speed
	 * @param now current time, used to judge the relative throttle
	 * @return true when the data clearly shows a fuel cut
	 */
	public boolean isFuelCut(double speedKmh, double rpm, long now)
	{
		if (!(speedKmh > MIN_SPEED_KMH) || !(rpm > MIN_RPM))
		{
			return false;
		}
		if (Double.isNaN(currentThrottlePct) || Double.isNaN(closedThrottlePct)
			|| learnSamples < LEARN_SAMPLES)
		{
			return false;
		}
		if (currentThrottlePct > closedThrottlePct + CLOSED_MARGIN_PCT)
		{
			return false;
		}
		boolean relativeIsFresh = relativeThrottleMs > 0L
			&& now - relativeThrottleMs <= RELATIVE_FRESH_MS
			&& !Double.isNaN(relativeThrottlePct);
		if (relativeIsFresh && relativeThrottlePct > RELATIVE_OPEN_PCT)
		{
			return false;
		}
		return true;
	}

	/** forget everything learned, used when a new trip starts */
	public void reset()
	{
		closedThrottlePct = Double.NaN;
		currentThrottlePct = Double.NaN;
		relativeThrottlePct = Double.NaN;
		relativeThrottleMs = -1L;
		learnSamples = 0;
	}
}
