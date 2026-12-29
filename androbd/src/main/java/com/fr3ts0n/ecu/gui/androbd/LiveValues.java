/*
 * Yaris Monitor - the freshest readings the app already received
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The last value of every PID the recorder saw, with the time it arrived.
 * <p>
 * The cockpit screens only read here. Nothing in this class sends a request,
 * changes a service or touches the connection, so opening, closing or swiping a
 * screen cannot disturb the recording.
 * <p>
 * The times are milliseconds from {@code SystemClock.elapsedRealtime()}, which
 * never goes back, so a clock correction while driving cannot make an old
 * reading look live. The caller passes the time in, so this can be tested
 * without a phone.
 */
public final class LiveValues
{
	/** a fast reading older than this is not shown as live any more */
	public static final long FAST_MAX_AGE_MS = 3000L;
	/** how many request periods a slower reading is allowed to be old */
	public static final double AGE_IN_PERIODS = 2.5;
	/** the PIDs that are requested continuously and are shown as live */
	private static final int[] FAST_PIDS = {0x0C, 0x0D, 0x10, 0x11, 0x47};

	/**
	 * His K5 review, item 11: no car is known until the fingerprint matches or he
	 * answers. Starting with the Yaris made a choice made before that look like the
	 * Yaris's choice.
	 */
	public static final long UNKNOWN_CAR = 0L;

	/** the car the pages are showing, so a reading only one car has is not asked for */
	private static volatile long carId = UNKNOWN_CAR;

	/** @return true once the car of this connection is recognised or answered */
	public static boolean isCarKnown()
	{
		return carId != UNKNOWN_CAR;
	}

	/**
	 * His K5 review, item 11: a new connection knows no car until this one is
	 * recognised or answered, so nothing is remembered for the car before it.
	 */
	public static void forgetCar()
	{
		carId = UNKNOWN_CAR;
	}

	/** @param id the car the pages are showing */
	public static void setCarId(long id)
	{
		carId = id;
	}

	/** @return the car the pages are showing */
	public static long getCarId()
	{
		return carId;
	}

	private static final class Sample
	{
		final double value;
		final long timestampMs;

		Sample(double value, long timestampMs)
		{
			this.value = value;
			this.timestampMs = timestampMs;
		}
	}

	private static final ConcurrentHashMap<Integer, Sample> VALUES =
		new ConcurrentHashMap<Integer, Sample>();

	/**
	 * The one clock of the readings, for every screen: the elapsed clock, the same
	 * one the recorder stamps them with. A screen which used the wall clock read
	 * every reading as years old, so the OBD Data list was always grey and the
	 * gauges stayed empty after the first silence. It can be replaced for a test.
	 */
	private static volatile com.fr3ts0n.ecu.prot.obd.ObdProt.Clock clock;

	/**
	 * @param source the clock the screens use, or null for the elapsed clock
	 */
	public static void setClock(com.fr3ts0n.ecu.prot.obd.ObdProt.Clock source)
	{
		clock = source;
	}

	/**
	 * @return now, on the one clock every reading is stamped with
	 */
	public static long now()
	{
		com.fr3ts0n.ecu.prot.obd.ObdProt.Clock source = clock;
		return source == null ? android.os.SystemClock.elapsedRealtime() : source.now();
	}

	/**
	 * @param pid the PID
	 * @return true when that reading is fresh enough to be shown as live
	 */
	public static boolean isLive(int pid)
	{
		long now = now();
		long at = timestamp(pid, now);
		return at >= 0L && now - at >= 0L && now - at <= limitFor(pid);
	}

	/**
	 * @param pid the PID
	 * @return when it last answered on the clock of the readings, -1 when it never did
	 */
	public static long answerAt(int pid)
	{
		return timestamp(pid, now());
	}

	private LiveValues()
	{
		// static use only
	}

	/**
	 * @param pid the PID
	 * @param value the metric value that just arrived
	 * @param timestampMs when it arrived, from the elapsed clock
	 */
	public static void put(int pid, double value, long timestampMs)
	{
		VALUES.put(Integer.valueOf(pid), new Sample(value, timestampMs));
	}

	/**
	 * @param pid the PID
	 * @param now current elapsed time
	 * @return the value, or NaN when it is missing or too old to be called live
	 */
	public static double value(int pid, long now)
	{
		Sample sample = VALUES.get(Integer.valueOf(pid));
		if (sample == null)
		{
			return Double.NaN;
		}
		long age = now - sample.timestampMs;
		// a time that went back is not evidence of a fresh reading
		if (age < 0L || age > limitFor(pid))
		{
			return Double.NaN;
		}
		return sample.value;
	}

	/**
	 * How old a reading may be and still be shown.
	 * <p>
	 * A fast reading keeps the three seconds. A slower one is requested every so
	 * many seconds, so the limit follows its own request period: two and a half
	 * periods, never less than three seconds. Engine load, coolant and module
	 * voltage are never requested further apart than
	 * {@link PollPlanner#KEEP_MS}, so they stay live.
	 *
	 * @param pid the PID
	 * @return the age limit in milliseconds
	 */
	public static long limitFor(int pid)
	{
		if (isFast(pid))
		{
			return FAST_MAX_AGE_MS;
		}
		long period = PollPlanner.periodOf(pid);
		long limit = (long) Math.ceil(period * AGE_IN_PERIODS);
		return Math.max(FAST_MAX_AGE_MS, limit);
	}

	/**
	 * @param pid a PID code
	 * @return true when this reading is requested continuously
	 */
	public static boolean isFast(int pid)
	{
		// the throttle sensor's second reading is only worth asking for on the car
		// whose difference it belongs to
		if (pid == 0x47 && !CarProfile.hasThrottleSensorDifference(carId))
		{
			return false;
		}
		for (int fast : FAST_PIDS)
		{
			if (fast == pid)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * @param pid the PID
	 * @param now current elapsed time
	 * @return when the value arrived, or -1 when there is none
	 */
	public static long timestamp(int pid, long now)
	{
		Sample sample = VALUES.get(Integer.valueOf(pid));
		return sample == null ? -1L : sample.timestampMs;
	}

	/**
	 * Forget every reading: a new connection, a disconnect, or a change between
	 * demo and real data. Nothing may be shown as live after that.
	 */
	public static void clear()
	{
		VALUES.clear();
	}
}
