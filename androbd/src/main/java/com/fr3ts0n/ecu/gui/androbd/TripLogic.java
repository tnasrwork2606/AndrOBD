/*
 * Yaris Monitor - trip start and end rules
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Decides when a trip starts and when it ends.
 * <p>
 * A trip starts as soon as the engine turns (RPM above zero). It ends when the
 * engine has not turned for two minutes, or when the connection to the adapter
 * has been gone for two minutes. A shorter interruption does not split a trip.
 * <p>
 * Pure Java on purpose: every rule here is unit tested without Android.
 */
public class TripLogic
{
	/** time without engine or connection before a trip is closed */
	public static final long END_GRACE_MS = 2L * 60L * 1000L;

	/** reasons a trip was closed */
	public static final String REASON_RPM_ZERO = "rpm_zero";
	public static final String REASON_CONNECTION_LOST = "connection_lost";
	public static final String REASON_INTERRUPTED = "interrupted";
	public static final String REASON_STOPPED_BY_USER = "stopped_by_user";
	/** the car under the adapter is not the car of the running trip */
	public static final String REASON_CAR_CHANGED = "car_changed";

	/** notified about trip start and end */
	public interface Listener
	{
		/**
		 * @param timestampMs time the trip started
		 */
		void onTripStarted(long timestampMs);

		/**
		 * @param timestampMs time the trip ended
		 * @param reason why the trip ended
		 */
		void onTripEnded(long timestampMs, String reason);
	}

	private enum State
	{
		IDLE,
		RUNNING,
		DISCONNECTED
	}

	private final long graceMs;
	private Listener listener;
	private State state = State.IDLE;
	private long tripStartMs;
	private long lastEngineOnMs;
	private long disconnectedSinceMs;
	private long lastReadingMs;
	private double lastRpm;
	private boolean paused;
	private long pausedSinceMs;

	public TripLogic()
	{
		this(END_GRACE_MS);
	}

	public TripLogic(long graceMs)
	{
		this.graceMs = graceMs;
	}

	public void setListener(Listener newListener)
	{
		listener = newListener;
	}

	public boolean isRecording()
	{
		return state != State.IDLE;
	}

	public long getTripStartMs()
	{
		return tripStartMs;
	}

	public double getLastRpm()
	{
		return lastRpm;
	}

	/**
	 * report a fresh RPM reading
	 *
	 * @param rpm revolutions per minute
	 * @param timestampMs time the reading arrived
	 */
	public void onReading(long timestampMs)
	{
		if (timestampMs > lastReadingMs)
		{
			lastReadingMs = timestampMs;
		}
	}

	public void onRpm(double rpm, long timestampMs)
	{
		lastRpm = rpm;
		onReading(timestampMs);
		if (rpm > 0)
		{
			lastEngineOnMs = timestampMs;
			if (state == State.IDLE)
			{
				tripStartMs = timestampMs;
				state = State.RUNNING;
				disconnectedSinceMs = 0;
				lastReadingMs = timestampMs;
				if (listener != null)
				{
					listener.onTripStarted(timestampMs);
				}
			}
			else if (state == State.DISCONNECTED)
			{
				state = State.RUNNING;
				disconnectedSinceMs = 0;
			}
		}
	}

	/**
	 * report a change of the adapter connection
	 *
	 * @param connected true when connected
	 * @param timestampMs time of the change
	 */
	public void onConnection(boolean connected, long timestampMs)
	{
		if (!connected)
		{
			if (state == State.RUNNING)
			{
				state = State.DISCONNECTED;
				disconnectedSinceMs = timestampMs;
			}
		}
		else if (state == State.DISCONNECTED)
		{
			state = State.RUNNING;
			disconnectedSinceMs = 0;
			lastEngineOnMs = timestampMs;
		}
	}

	/**
	 * Reading another OBD service, such as fault codes, stops the live readings
	 * for a moment. That is a pause, not a lost connection, so the trip must not
	 * end because of it, and the paused time is not counted in the trip.
	 *
	 * @param on true when another service took over the adapter
	 * @param timestampMs time of the change
	 */
	public void setPaused(boolean on, long timestampMs)
	{
		if (on == paused)
		{
			return;
		}
		if (on)
		{
			paused = true;
			pausedSinceMs = timestampMs;
			return;
		}
		// resume: move every deadline forward by the time spent paused
		long pausedFor = Math.max(0L, timestampMs - pausedSinceMs);
		if (lastEngineOnMs > 0L)
		{
			lastEngineOnMs += pausedFor;
		}
		if (disconnectedSinceMs > 0L)
		{
			disconnectedSinceMs += pausedFor;
		}
		if (lastReadingMs > 0L)
		{
			lastReadingMs += pausedFor;
		}
		if (tripStartMs > 0L)
		{
			tripStartMs += pausedFor;
		}
		paused = false;
		pausedSinceMs = 0L;
	}

	/** true while another service is being read */
	public boolean isPaused()
	{
		return paused;
	}

	/**
	 * advance the clock, call about once per second
	 *
	 * @param now current time
	 */
	public void tick(long now)
	{
		if (paused)
		{
			// a lost connection always ends the trip, pause or no pause
			if (state == State.DISCONNECTED && now - disconnectedSinceMs > graceMs)
			{
				long endMs = (lastReadingMs > 0L) ? lastReadingMs : disconnectedSinceMs;
				end(endMs, REASON_CONNECTION_LOST);
				return;
			}
			// and a pause never lasts longer than the grace either
			if (now - pausedSinceMs > graceMs)
			{
				setPaused(false, pausedSinceMs + graceMs);
			}
			else
			{
				// another service is reading: no end rules while it runs
				return;
			}
		}
		if (state == State.RUNNING)
		{
			if (now - lastEngineOnMs > graceMs)
			{
				// the trip ends at the last reading with the engine running, so the
				// two minute wait is never counted in the duration or the average speed
				end(lastEngineOnMs, REASON_RPM_ZERO);
			}
		}
		else if (state == State.DISCONNECTED)
		{
			if (now - disconnectedSinceMs > graceMs)
			{
				long endMs = (lastReadingMs > 0L) ? lastReadingMs : disconnectedSinceMs;
				end(endMs, REASON_CONNECTION_LOST);
			}
		}
	}

	/**
	 * close a running trip now
	 *
	 * @param timestampMs time to close at
	 * @param reason why it is closed
	 */
	public void endNow(long timestampMs, String reason)
	{
		if (state != State.IDLE)
		{
			end(timestampMs, reason);
		}
	}

	/** forget the current trip without reporting it, used when it is closed elsewhere */
	public void reset()
	{
		state = State.IDLE;
		tripStartMs = 0;
		lastEngineOnMs = 0;
		disconnectedSinceMs = 0;
		lastReadingMs = 0;
		paused = false;
		pausedSinceMs = 0L;
	}

	private void end(long timestampMs, String reason)
	{
		state = State.IDLE;
		disconnectedSinceMs = 0;
		if (listener != null)
		{
			listener.onTripEnded(timestampMs, reason);
		}
	}
}
