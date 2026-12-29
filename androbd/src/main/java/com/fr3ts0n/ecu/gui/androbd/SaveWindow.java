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
 * only, for one minute and at most {@link #MAX_HELD} of them, and are lost when the
 * app is killed. A window which overlaps another one is merged with it, a reading is
 * never written twice, and the readings of a window are written in time order.
 * <p>
 * His review of 1383992a, point 3a: this class held the moments of the readings, so
 * the trip store could not write the readings themselves when a mark came and did not
 * use it at all. It holds the readings now, through {@link Kept}.
 */
final class SaveWindow
{
	/** how far before and after a moment its readings are kept */
	static final long WINDOW_MS = 60000L;

	/** how many readings may be held in memory */
	static final int MAX_HELD = 6000;

	/**
	 * Something which happened at a moment and can be written later: the trip store's
	 * reading is the only one today.
	 */
	interface Kept
	{
		/** @return when it happened */
		long momentMs();
	}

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
	private final List<Kept> held = new ArrayList<Kept>();

	/** the windows which are open */
	private final List<Span> spans = new ArrayList<Span>();

	/**
	 * A reading arrived.
	 *
	 * @param reading the reading
	 * @return true when it is inside an open window, so it is written now; false
	 *         when it is only held in memory
	 */
	boolean offer(Kept reading)
	{
		long tsMs = reading.momentMs();
		if (inside(tsMs))
		{
			// written now: it is not held, so no window can write it a second time
			return true;
		}
		held.add(reading);
		/* His point 3a: at most one minute of readings and at most the cap. A reading
		   which is more than a minute older than this one can never be inside a
		   window which opens later, so it is dropped rather than written. */
		while (held.size() > MAX_HELD)
		{
			held.remove(0);
		}
		while (!held.isEmpty() && held.get(0).momentMs() < tsMs - WINDOW_MS)
		{
			held.remove(0);
		}
		return false;
	}

	/**
	 * A mark or a fault arrived: its window opens, and the readings already held for
	 * it are written now.
	 *
	 * @param tsMs the moment of the mark or the fault
	 * @return the readings to write, in time order, none of them written before
	 */
	Kept[] moment(long tsMs)
	{
		open(tsMs - WINDOW_MS, tsMs + WINDOW_MS);
		List<Kept> out = new ArrayList<Kept>();
		Iterator<Kept> it = held.iterator();
		while (it.hasNext())
		{
			Kept one = it.next();
			if (inside(one.momentMs()))
			{
				out.add(one);
				it.remove();
			}
		}
		return out.toArray(new Kept[out.size()]);
	}

	/**
	 * His point 3a: the readings held for a trip which has ended are not written into
	 * the next one, and a new trip starts with no window of its own.
	 */
	void reset()
	{
		held.clear();
		spans.clear();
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
