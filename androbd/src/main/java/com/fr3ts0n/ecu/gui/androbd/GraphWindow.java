package com.fr3ts0n.ecu.gui.androbd;

/**
 * The window of a trip graph and the limits it may be moved within.
 * <p>
 * The two are not the same thing: the limits are the whole trip and are set once,
 * when the trip is loaded, while the window is what the driver has zoomed and
 * dragged to. Changing the variables of the graph puts new data on it and moves
 * the window with it, and that must not take the limits with it: after a zoom and
 * a change of variables the whole trip still has to be reachable.
 */
public final class GraphWindow
{
	private long fromMs;
	private long toMs;
	private long tripFromMs;
	private long tripToMs;

	/**
	 * New data for the graph. The window follows it; the limits are only taken from
	 * it when no trip limits are known yet.
	 *
	 * @param fromMs the first moment of the new data
	 * @param toMs the last moment of the new data
	 */
	public void setData(long fromMs, long toMs)
	{
		this.fromMs = fromMs;
		this.toMs = toMs;
		if (tripToMs <= tripFromMs)
		{
			tripFromMs = fromMs;
			tripToMs = toMs;
		}
	}

	/**
	 * The whole trip, which is what the window may be zoomed and dragged within.
	 *
	 * @param fromMs the first moment of the trip
	 * @param toMs the last moment of the trip
	 */
	public void setTripLimits(long fromMs, long toMs)
	{
		tripFromMs = fromMs;
		tripToMs = toMs;
	}

	/** put the window somewhere, without touching the limits */
	public void setWindow(long fromMs, long toMs)
	{
		this.fromMs = fromMs;
		this.toMs = toMs;
	}

	public long fromMs()
	{
		return fromMs;
	}

	public long toMs()
	{
		return toMs;
	}

	public long tripFromMs()
	{
		return tripFromMs;
	}

	public long tripToMs()
	{
		return tripToMs;
	}
}
