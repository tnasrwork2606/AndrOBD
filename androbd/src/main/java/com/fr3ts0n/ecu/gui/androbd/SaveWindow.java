/*
 * Yaris Monitor - which readings are kept, and when
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * His last item: stop writing every reading of a fast link to the database, and
 * keep the readings which matter.
 * <p>
 * A mark or a fault opens a window of one minute before and one minute after the
 * moment. The readings of that window are written; the rest are held in memory
 * only, at most {@link #MAX_HELD} of them, and are lost when the app is killed.
 * A window which overlaps another one is merged with it, a reading is never
 * written twice, and the readings of a window are written in time order.
 */
final class SaveWindow
{
	/** how far before and after a moment its readings are kept */
	static final long WINDOW_MS = 60000L;

	/** how many readings may be held in memory */
	static final int MAX_HELD = 6000;

	/** one open window, both ends inclusive */
	private static final class Span
	{
		final long from;
		long to;

		Span(long from, long to)
		{
			this.from = from;
			this.to = to;
		}
	}

	/** the readings which are held in memory, oldest first */
	private final List<Long> held = new ArrayList<Long>();

	/** the windows which are open */
	private final List<Span> spans = new ArrayList<Span>();

	/**
	 * A reading arrived.
	 *
	 * @param tsMs when it was read
	 * @return true when it is inside an open window, so it is written now; false
	 *         when it is only held in memory
	 */
	boolean offer(long tsMs)
	{
		if (inside(tsMs))
		{
			// written now: it is not held, so no window can write it a second time
			return true;
		}
		held.add(Long.valueOf(tsMs));
		while (held.size() > MAX_HELD)
		{
			held.remove(0);
		}
		return false;
	}

	/**
	 * A mark or a fault arrived: its window opens, and the readings already held
	 * for it are written now.
	 *
	 * @param tsMs the moment of the mark or the fault
	 * @return the readings to write, in time order, none of them written before
	 */
	long[] moment(long tsMs)
	{
		open(tsMs - WINDOW_MS, tsMs + WINDOW_MS);
		List<Long> out = new ArrayList<Long>();
		Iterator<Long> it = held.iterator();
		while (it.hasNext())
		{
			long ts = it.next().longValue();
			if (inside(ts))
			{
				out.add(Long.valueOf(ts));
				it.remove();
			}
		}
		long[] result = new long[out.size()];
		for (int i = 0; i < result.length; i++)
		{
			result[i] = out.get(i).longValue();
		}
		return result;
	}

	/**
	 * @param from the start of the new window
	 * @param to its end
	 */
	private void open(long from, long to)
	{
		Span fresh = new Span(from, to);
		Iterator<Span> it = spans.iterator();
		while (it.hasNext())
		{
			Span span = it.next();
			if (span.to < fresh.from || span.from > fresh.to)
			{
				continue;
			}
			// the two windows overlap or touch: they are one
			fresh = new Span(Math.min(span.from, fresh.from), Math.max(span.to, fresh.to));
			it.remove();
		}
		spans.add(fresh);
		// a window which ended before this one began is no window any more
		Iterator<Span> old = spans.iterator();
		while (old.hasNext())
		{
			if (old.next().to < fresh.from)
			{
				old.remove();
			}
		}
	}

	/** @param tsMs a reading's moment @return true when it is inside an open window */
	private boolean inside(long tsMs)
	{
		for (Span span : spans)
		{
			if (tsMs >= span.from && tsMs <= span.to)
			{
				return true;
			}
		}
		return false;
	}

	/** @return how many readings are held in memory now */
	int heldCount()
	{
		return held.size();
	}

	/** @return how many windows are open now */
	int windowCount()
	{
		return spans.size();
	}
}
