/*
 * Yaris Monitor - the one demo thread
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

/**
 * Demo mode is played by a thread inside the protocol, and only one of them may
 * run: every extra thread answers the same PIDs again, which showed up as 59
 * answers per second on the phone instead of the 19.5 one thread gives.
 * <p>
 * The screen can be created again (a rotation, a return from another screen),
 * and it then only connects to the demo that is already running. Starting while
 * it runs does nothing, and stopping really ends the thread before a new one can
 * start, so a stopped demo can never leave a thread behind.
 */
public final class DemoRunner
{
	/** how long a stop waits for the thread to finish its last answer */
	private static final long STOP_TIMEOUT_MS = 3000L;

	private static final Object LOCK = new Object();
	private static Thread thread;

	private DemoRunner()
	{
		// static use only
	}

	/** @return true while the demo thread is running */
	public static boolean isRunning()
	{
		synchronized (LOCK)
		{
			return isAlive();
		}
	}

	/**
	 * Start the demo for the app protocol, unless it is already running.
	 *
	 * @return true when this call started it, false when it was already running
	 */
	public static boolean start()
	{
		return start(CommService.elm);
	}

	/**
	 * Start a demo thread for a protocol, unless one is already running.
	 *
	 * @param prot the protocol the demo answers for
	 * @return true when this call started it, false when it was already running
	 */
	public static boolean start(ElmProt prot)
	{
		synchronized (LOCK)
		{
			if (isAlive())
			{
				return false;
			}
			// a thread which is still finishing is ended before a new one starts
			stopLocked();
			ElmProt.runDemo = true;
			// the demo does not inherit the line of a connection which was open
			// before it, and the next connection must not inherit the demo's
			com.fr3ts0n.ecu.prot.obd.ObdProt.resetLinkState();
			Thread started = new Thread(prot, "obd-demo");
			// only this thread plays demo answers
			ElmProt.demoOwner = started;
			started.setDaemon(true);
			thread = started;
			started.start();
			return true;
		}
	}

	/** stop the demo and wait until the thread has really ended */
	public static void stop()
	{
		synchronized (LOCK)
		{
			stopLocked();
		}
	}

	/**
	 * Stop the demo and report whether the thread has really ended. A thread which
	 * will not end is written to the log, and the session number it was started with
	 * makes its answers harmless even then.
	 *
	 * @return true when no demo thread is running any more
	 */
	public static boolean stopAndReport()
	{
		synchronized (LOCK)
		{
			stopLocked();
			Thread running = thread;
			boolean ended = running == null || !running.isAlive();
			if (!ended)
			{
				// it happens: a demo thread which will not end. Its answers are already
				// harmless, because only the thread which owns the current demo run may
				// play one, and this stop took that away.
				android.util.Log.w("YarisMonitor", "the demo thread did not end after the stop");
			}
			return ended;
		}
	}

	private static void stopLocked()
	{
		ElmProt.runDemo = false;
		// the run is over before the thread is joined: an answer it is still playing
		// cannot reach the protocol any more
		ElmProt.demoOwner = null;
		Thread running = thread;
		thread = null;
		if (running != null && running != Thread.currentThread())
		{
			try
			{
				// the thread is interrupted at once, so it leaves its sleep and ends:
				// waiting for the sleep to run out made every stop half a second long
				running.interrupt();
				running.join(STOP_TIMEOUT_MS);
				if (running.isAlive())
				{
					// a thread which started after the stop set the flag again: the
					// flag is cleared once more, now that the thread is really running
					ElmProt.runDemo = false;
					running.interrupt();
					running.join(STOP_TIMEOUT_MS);
				}
			}
			catch (InterruptedException ex)
			{
				Thread.currentThread().interrupt();
			}
		}
		// the demo left a command on the line and answers which are not a car's:
		// the next connection starts with a clean line. This is cleared only after
		// the demo thread has really ended, or its last answer would set the live
		// data flag again after the reset.
		com.fr3ts0n.ecu.prot.obd.ObdProt.resetLinkState();
	}

	private static boolean isAlive()
	{
		return thread != null && thread.isAlive() && ElmProt.runDemo;
	}
}
