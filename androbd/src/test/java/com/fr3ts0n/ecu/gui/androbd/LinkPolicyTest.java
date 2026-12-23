package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The link decisions the trip service takes: when the adapter is set up, what a
 * reattaching screen is allowed to do, and what demo mode shows and runs.
 */
public class LinkPolicyTest
{
	@Test
	public void aNewConnectionSetsTheAdapterUp()
	{
		assertTrue(LinkPolicy.needsAdapterSetup(false, LinkPolicy.Link.OFFLINE,
			LinkPolicy.Link.CONNECTED));
		assertTrue(LinkPolicy.needsAdapterSetup(false, LinkPolicy.Link.CONNECTING,
			LinkPolicy.Link.CONNECTED));
	}

	@Test
	public void theSameConnectionIsNotSetUpTwice()
	{
		assertFalse(LinkPolicy.needsAdapterSetup(false, LinkPolicy.Link.CONNECTED,
			LinkPolicy.Link.CONNECTED));
	}

	@Test
	public void aLostConnectionDoesNotSetTheAdapterUp()
	{
		assertFalse(LinkPolicy.needsAdapterSetup(false, LinkPolicy.Link.CONNECTED,
			LinkPolicy.Link.OFFLINE));
		assertFalse(LinkPolicy.needsAdapterSetup(false, LinkPolicy.Link.OFFLINE,
			LinkPolicy.Link.CONNECTING));
	}

	/** a screen that comes back only displays: it never resets the adapter */
	@Test
	public void aReattachingScreenNeverResetsTheAdapter()
	{
		assertFalse(LinkPolicy.needsAdapterSetup(true, LinkPolicy.Link.OFFLINE,
			LinkPolicy.Link.CONNECTED));
		assertFalse(LinkPolicy.needsAdapterSetup(true, LinkPolicy.Link.CONNECTED,
			LinkPolicy.Link.CONNECTED));
	}

	/** demo mode has no comm object, but it is running: it must not show offline */
	@Test
	public void demoModeIsShownAsConnected()
	{
		assertEquals(LinkPolicy.Link.CONNECTED,
			LinkPolicy.stateToShow(true, LinkPolicy.Link.OFFLINE));
		assertEquals(LinkPolicy.Link.CONNECTED,
			LinkPolicy.stateToShow(true, LinkPolicy.Link.CONNECTED));
		// a real connection is shown as it is
		assertEquals(LinkPolicy.Link.OFFLINE,
			LinkPolicy.stateToShow(false, LinkPolicy.Link.OFFLINE));
		assertEquals(LinkPolicy.Link.CONNECTING,
			LinkPolicy.stateToShow(false, LinkPolicy.Link.CONNECTING));
	}

	@Test
	public void demoModeNeverReconnects()
	{
		assertFalse(LinkPolicy.reconnectAllowed(true, true, LinkPolicy.Link.OFFLINE));
		assertFalse(LinkPolicy.reconnectAllowed(true, true, LinkPolicy.Link.CONNECTED));
	}

	@Test
	public void aRealTripReconnectsOnlyWhenTheLinkIsDown()
	{
		assertTrue(LinkPolicy.reconnectAllowed(false, true, LinkPolicy.Link.OFFLINE));
		assertFalse(LinkPolicy.reconnectAllowed(false, true, LinkPolicy.Link.CONNECTING));
		assertFalse(LinkPolicy.reconnectAllowed(false, true, LinkPolicy.Link.CONNECTED));
		assertFalse(LinkPolicy.reconnectAllowed(false, false, LinkPolicy.Link.OFFLINE));
	}
}
