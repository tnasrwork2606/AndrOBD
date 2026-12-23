/*
 * Yaris Monitor - deceleration fuel cut
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Detects a deceleration fuel cut from the data itself.
 * <p>
 * A fixed throttle threshold cannot work: on this car a closed throttle reads
 * about 17 to 18 percent on PID 11, not zero. So the closed throttle position is
 * learned from the data: at idle, with the engine running and the car standing
 * still, the pedal is released and the reading is the closed position. While
 * moving, a reading can only ever lower that value, never raise it, so a steady
 * cruise at 24.7 percent cannot be mistaken for a closed throttle.
 * <p>
 * No fuel cut is ever reported before a closed position has been learned, and
 * the learned position survives a trip change: it is restored when the recorder
 * opens again.
 * <p>
 * The relative throttle (PID 45) is polled slowly, so it is only used when it
 * arrived recently, and then only to veto a cut, never to force one.
 */
public final class FuelCutDetector
{
	/** the car must be moving */
	public static final double MIN_SPEED_KMH = 10.0;
	/** the engine must be turning, and pulling */
	public static final double MIN_RPM = 1200.0;
	/** below this the car counts as standing still */
	public static final double IDLE_MAX_SPEED_KMH = 2.0;
	/** above this the engine is running, so a standstill reading is the pedal released */
	public static final double MIN_ENGINE_RPM = 400.0;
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
	/** standstill samples needed before the learned value is trusted */
	public static final int LEARN_SAMPLES = 1;

	private double closedThrottlePct = Double.NaN;
	private double currentThrottlePct = Double.NaN;
	private double relativeThrottlePct = Double.NaN;
	private long relativeThrottleMs = -1L;
	private int learnSamples;
	private boolean closedKnown;

	/**
	 * report a throttle position reading
	 *
	 * @param throttlePct throttle position A in percent
	 * @param speedKmh speed at that moment
	 * @param rpm engine speed at that moment
	 */
	public void onThrottle(double throttlePct, double speedKmh, double rpm)
	{
		currentThrottlePct = throttlePct;
		if (Double.isNaN(throttlePct) || Double.isNaN(rpm) || !(rpm > MIN_ENGINE_RPM))
		{
			return;
		}
		boolean standingStill = !(speedKmh > IDLE_MAX_SPEED_KMH);
		if (standingStill)
		{
			// pedal released at idle: this is the closed position
			if (!closedKnown || throttlePct < closedThrottlePct)
			{
				closedThrottlePct = throttlePct;
			}
			closedKnown = true;
			learnSamples++;
			return;
		}
		// while moving the value can only go down, never up: a cruise position
		// must not become the closed position
		if (closedKnown && throttlePct < closedThrottlePct)
		{
			closedThrottlePct = throttlePct;
		}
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

	/** true once a closed position has been learned from the data */
	public boolean hasClosedValue()
	{
		return closedKnown && !Double.isNaN(closedThrottlePct) && learnSamples >= LEARN_SAMPLES;
	}

	/**
	 * take back a closed position learned on an earlier trip, so it does not have
	 * to be learned again from scratch
	 *
	 * @param closedPct the stored closed position, NaN when there is none
	 */
	public void restoreClosed(double closedPct)
	{
		if (Double.isNaN(closedPct))
		{
			return;
		}
		closedThrottlePct = closedPct;
		closedKnown = true;
		learnSamples = Math.max(learnSamples, LEARN_SAMPLES);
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
		if (!hasClosedValue() || Double.isNaN(currentThrottlePct))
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

	/**
	 * forget the readings of the trip that just ended but keep the learned closed
	 * position, which belongs to the car and not to the trip
	 */
	public void resetForTrip()
	{
		currentThrottlePct = Double.NaN;
		relativeThrottlePct = Double.NaN;
		relativeThrottleMs = -1L;
	}

	/** forget everything learned */
	public void reset()
	{
		closedThrottlePct = Double.NaN;
		currentThrottlePct = Double.NaN;
		relativeThrottlePct = Double.NaN;
		relativeThrottleMs = -1L;
		learnSamples = 0;
		closedKnown = false;
	}
}
