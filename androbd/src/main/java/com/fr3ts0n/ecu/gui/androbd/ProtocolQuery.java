package com.fr3ts0n.ecu.gui.androbd;

/**
 * When the adapter is asked which protocol it speaks.
 * <p>
 * The answer is the adapter's own text, not a reading, so it is asked for once
 * the adapter has finished setting up and not before: the service used to ask
 * three seconds after the connection opened, which on a slow link landed in the
 * middle of the setup. The answer then went through the data path, the status
 * became connected, the ECUs were never queried and no live data arrived.
 * <p>
 * One question per connection: a new connection resets it.
 */
final class ProtocolQuery
{
	/** true once the question has been asked for this connection */
	private boolean asked;

	/** a new connection may ask once more */
	void reset()
	{
		asked = false;
	}

	/**
	 * @param adapterSetUp the adapter has finished setting up and found the ECU
	 * @return true when the question should be sent now, once
	 */
	boolean take(boolean adapterSetUp)
	{
		if (asked || !adapterSetUp)
		{
			return false;
		}
		asked = true;
		return true;
	}

	/** @return true when this connection has asked already */
	boolean isAsked()
	{
		return asked;
	}
}
