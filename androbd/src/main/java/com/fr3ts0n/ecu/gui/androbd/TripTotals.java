/*
 * Yaris Monitor - distance and fuel totals of a trip
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Adds up the trip totals from the readings.
 * <p>
 * Plain Java on purpose: the numbers a trip reports, distance, fuel, the
 * maximums, can be tested without a phone or a database, and the same code
 * produces them in the app.
 */
public final class TripTotals
{
	/** two readings further apart than this are not joined up */
	public static final long MAX_STEP_MS = 10000L;

	private double distanceKm;
	private double fuelLitres;
	private double maxSpeedKmh;
	private double maxRpm;
	private double maxCoolantC;

	/** which of the totals were really measured, not just still zero */
	private boolean speedSeen;
	private boolean mafSeen;
	private boolean rpmSeen;
	private boolean coolantSeen;

	private long lastSpeedTs = -1L;
	private double lastSpeedKmh;
	private long lastMafTs = -1L;
	private double lastLitresPerHour;
	private double lastTp = Double.NaN;
	private double lastRpmValue;

	private final FuelCutDetector fuelCut = new FuelCutDetector();

	/** start a new trip: every total and every last value goes back to the start */
	public void reset()
	{
		distanceKm = 0.0;
		fuelLitres = 0.0;
		maxSpeedKmh = 0.0;
		maxRpm = 0.0;
		maxCoolantC = 0.0;
		lastSpeedTs = -1L;
		lastSpeedKmh = 0.0;
		lastMafTs = -1L;
		lastLitresPerHour = 0.0;
		lastTp = Double.NaN;
		lastRpmValue = 0.0;
		speedSeen = false;
		mafSeen = false;
		rpmSeen = false;
		coolantSeen = false;
		fuelCut.resetForTrip();
	}

	/**
	 * add one reading
	 *
	 * @param timestampMs time the reading arrived
	 * @param pid the PID it came from
	 * @param value the metric value
	 */
	public void add(long timestampMs, int pid, double value)
	{
		switch (pid)
		{
			case TripStore.PID_SPEED:
				speedSeen = true;
				if (lastSpeedTs > 0 && timestampMs > lastSpeedTs
					&& timestampMs - lastSpeedTs < MAX_STEP_MS)
				{
					distanceKm += FuelCalc.integratePerHour(lastSpeedKmh, value,
						timestampMs - lastSpeedTs);
				}
				lastSpeedTs = timestampMs;
				lastSpeedKmh = value;
				fuelCut.onThrottle(lastTp, value, lastRpmValue);
				if (value > maxSpeedKmh)
				{
					maxSpeedKmh = value;
				}
				break;

			case TripStore.PID_MAF:
			{
				mafSeen = true;
				double litresPerHour = FuelCalc.litresPerHour(value);
				if (fuelCut.isFuelCut(lastSpeedKmh, lastRpmValue, timestampMs))
				{
					litresPerHour = 0.0;
				}
				if (lastMafTs > 0 && timestampMs > lastMafTs
					&& timestampMs - lastMafTs < MAX_STEP_MS)
				{
					fuelLitres += FuelCalc.integratePerHour(lastLitresPerHour, litresPerHour,
						timestampMs - lastMafTs);
				}
				lastMafTs = timestampMs;
				lastLitresPerHour = litresPerHour;
				break;
			}

			case TripStore.PID_RPM:
				rpmSeen = true;
				lastRpmValue = value;
				if (value > maxRpm)
				{
					maxRpm = value;
				}
				break;

			case TripStore.PID_COOLANT:
				coolantSeen = true;
				if (value > maxCoolantC)
				{
					maxCoolantC = value;
				}
				break;

			case TripStore.PID_TP:
				lastTp = value;
				fuelCut.onThrottle(value, lastSpeedKmh, lastRpmValue);
				break;

			case TripStore.PID_RELATIVE_TP:
				fuelCut.onRelativeThrottle(value, timestampMs);
				break;

			default:
				break;
		}
	}

	/** @return true when a speed reading arrived, so distance means something */
	public boolean hasDistance()
	{
		return speedSeen;
	}

	/** @return true when a speed reading arrived */
	public boolean hasSpeed()
	{
		return speedSeen;
	}

	/** @return true when an air flow reading arrived, so fuel means something */
	public boolean hasFuel()
	{
		return mafSeen;
	}

	/** @return true when an RPM reading arrived */
	public boolean hasRpm()
	{
		return rpmSeen;
	}

	/** @return true when a coolant reading arrived */
	public boolean hasCoolant()
	{
		return coolantSeen;
	}

	public double getDistanceKm()
	{
		return distanceKm;
	}

	public double getFuelLitres()
	{
		return fuelLitres;
	}

	public double getMaxSpeedKmh()
	{
		return maxSpeedKmh;
	}

	public double getMaxRpm()
	{
		return maxRpm;
	}

	public double getMaxCoolantC()
	{
		return maxCoolantC;
	}

	/** @return the burn rate the last air flow reading gave, NaN when there is none */
	public double getLitresPerHour()
	{
		return mafSeen ? lastLitresPerHour : Double.NaN;
	}

	/** @return the speed of the last speed reading, NaN when there is none */
	public double getLastSpeedKmhOrNaN()
	{
		return speedSeen ? lastSpeedKmh : Double.NaN;
	}

	/** @return the rpm of the last rpm reading, NaN when there is none */
	public double getLastRpmOrNaN()
	{
		return rpmSeen ? lastRpmValue : Double.NaN;
	}

	/**
	 * @param now current time
	 * @return true when a deceleration fuel cut is detected right now
	 */
	public boolean isFuelCut(long now)
	{
		return fuelCut.isFuelCut(lastSpeedKmh, lastRpmValue, now);
	}

	public double getLastSpeedKmh()
	{
		return lastSpeedKmh;
	}

	/** the closed throttle position the detector learned, or NaN */
	public double getClosedThrottlePct()
	{
		return fuelCut.getClosedThrottlePct();
	}

	/** remember a closed throttle position from an earlier trip */
	public void restoreClosedThrottle(double percent)
	{
		fuelCut.restoreClosed(percent);
	}
}
