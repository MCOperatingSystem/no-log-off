package net.kinggregv.nologoff;

import net.minecraft.network.chat.Component;

/** On every connection of a player who is in the world or joining it. */
public interface ServerDisconnect {
	/** The reason the server gave when it closed the connection, or null if the server didn't close it. */
	Component nologoff$reason();
}
