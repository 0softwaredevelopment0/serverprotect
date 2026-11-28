package net.serverprotect.api;

import net.serverprotect.model.action.LookupActions;

/**
 * ServerProtect action identifiers used by lookup filters.
 */
public enum ServerProtectAction {
    BLOCK_BREAK(LookupActions.BLOCK_BREAK),
    BLOCK_PLACE(LookupActions.BLOCK_PLACE),
    INTERACTION(LookupActions.INTERACTION),
    ENTITY_KILL(LookupActions.ENTITY_KILL),
    CONTAINER(LookupActions.CONTAINER),
    CHAT(LookupActions.CHAT),
    COMMAND(LookupActions.COMMAND),
    SESSION(LookupActions.SESSION),
    USERNAME(LookupActions.USERNAME),
    SIGN(LookupActions.SIGN),
    ITEM(LookupActions.ITEM),
    UNKNOWN(-1),
    ENTITY_SPAWN(LookupActions.ENTITY_SPAWN);

    private final int id;

    ServerProtectAction(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public String actionString() {
        return LookupActions.getActionString(id);
    }

    public static ServerProtectAction fromId(int id) {
        for (ServerProtectAction action : values()) {
            if (action.id == id) {
                return action;
            }
        }

        return UNKNOWN;
    }
}
