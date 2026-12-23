package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Demo data and real data live in two files, and the recorder is replaced when
 * the mode changes.
 */
public class YarisStorageTest
{
	@Test
	public void realAndDemoHaveDifferentFiles()
	{
		assertEquals("yaris_monitor.db", YarisStorage.databaseName(false));
		assertEquals("yaris_monitor_demo.db", YarisStorage.databaseName(true));
		assertFalse(YarisStorage.databaseName(false).equals(YarisStorage.databaseName(true)));
	}

	@Test
	public void theRecorderIsReplacedOnEveryModeChange()
	{
		assertTrue(YarisStorage.shouldReplaceRecorder(false, true));
		assertTrue(YarisStorage.shouldReplaceRecorder(true, false));
	}

	@Test
	public void theRecorderIsKeptWhenTheModeIsTheSame()
	{
		assertFalse(YarisStorage.shouldReplaceRecorder(true, true));
		assertFalse(YarisStorage.shouldReplaceRecorder(false, false));
	}
}
