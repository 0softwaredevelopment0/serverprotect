package net.serverprotect.api.result;

/**
 * Common fields shared by typed ServerProtect lookup results.
 */
public interface ServerProtectResult {
    int getActionId();

    String getActionString();

    String getPlayer();

    long getTimestamp();

    int getX();

    int getY();

    int getZ();

    String worldName();
}
