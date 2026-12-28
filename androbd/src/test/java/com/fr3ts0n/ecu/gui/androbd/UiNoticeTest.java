package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A database which cannot be opened must not close the page: the work is skipped
 * and the message is the page's answer.
 */
public class UiNoticeTest
{
	@Test
	public void aDatabaseFailureIsCaughtAndThePageStaysOpen()
	{
		boolean ran = UiNotice.guard(null, new Runnable()
		{
			@Override
			public void run()
			{
				throw new TripStore.Unavailable("the old data is kept", null);
			}
		});
		assertFalse("the work did not run", ran);
	}

	@Test
	public void workWhichRunsIsReportedAsRun()
	{
		assertTrue(UiNotice.guard(null, new Runnable()
		{
			@Override
			public void run()
			{
				// nothing to do
			}
		}));
	}

	@Test
	public void anotherFailureIsNotSwallowed()
	{
		try
		{
			UiNotice.guard(null, new Runnable()
			{
				@Override
				public void run()
				{
					throw new IllegalStateException("something else");
				}
			});
			assertTrue("another failure must not be swallowed", false);
		}
		catch (IllegalStateException expected)
		{
			assertTrue(true);
		}
	}
}
