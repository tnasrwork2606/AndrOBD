package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

import org.junit.After;
import org.junit.Test;

/**
 * A stop which lands between the start and the thread's first line.
 * <p>
 * The thread used to take the run for itself on its first line: it set the flag
 * again and took the ownership, so a stop that had already finished was undone and
 * the demo came back. Now the starter takes both before the thread exists, and the
 * thread only checks them, so a stopped run stays stopped.
 */
public class DemoRestartRaceTest
{
	@After
	public void clear()
	{
		ElmProt.runDemo = false;
		ElmProt.demoOwner = null;
	}

	@Test
	public void aStopBeforeTheFirstLineKeepsTheDemoStopped() throws Exception
	{
		ElmProt prot = new ElmProt();
		prot.reset();
		ElmProt.STAT before = prot.getStatus();

		// what start() does, in its order: the flag, then the owner, then the thread
		Thread thread = new Thread(prot, "obd-demo-race");
		ElmProt.runDemo = true;
		ElmProt.demoOwner = thread;

		// and here a stop() runs to its end, before the thread has run a line
		ElmProt.runDemo = false;
		ElmProt.demoOwner = null;

		thread.start();
		thread.join(3000L);

		assertFalse("the thread ends instead of playing", thread.isAlive());
		assertFalse("and the demo does not come back", ElmProt.runDemo);
		assertEquals("nothing was played", before, prot.getStatus());
	}

	@Test
	public void aThreadWithoutTheOwnershipPlaysNothing() throws Exception
	{
		ElmProt prot = new ElmProt();
		prot.reset();
		ElmProt.STAT before = prot.getStatus();

		// a thread started without being given the run, as an old start path could
		ElmProt.runDemo = true;
		ElmProt.demoOwner = new Thread();
		Thread thread = new Thread(prot, "obd-demo-not-owner");
		thread.start();
		thread.join(3000L);

		assertFalse("it ends at once", thread.isAlive());
		assertEquals("and plays nothing", before, prot.getStatus());
		assertTrue("the run it did not own is untouched", ElmProt.runDemo);
	}
}
