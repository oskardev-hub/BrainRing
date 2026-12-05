package com.quizbuzzer.kolyademo;

import org.json.JSONObject;

/** Read-only observation of the controller authority. Never a grant of managed authority. */
final class ShowAuthorityStatus {
    enum State { UNKNOWN, AUTONOMOUS, LINK_HOLD, RUNNING, STORAGE_FAULT, COMMIT_PENDING, INVALID }
    static State parse(String metadata) {
        try {
            JSONObject obj = new JSONObject(metadata);
            if (!obj.has("showAuthorityState")) return State.UNKNOWN;
            Object value = obj.get("showAuthorityState");
            if (!(value instanceof Integer) && !(value instanceof Long)) return State.INVALID;
            long state = ((Number)value).longValue();
            return fromWire(state);
        } catch (Exception e) {
            return State.INVALID;
        }
    }
    static State fromWire(long state){
        if(state==ManagedRegistry.STATE_AUTONOMOUS)return State.AUTONOMOUS;
        if(state==ManagedRegistry.STATE_LINK_HOLD)return State.LINK_HOLD;
        if(state==ManagedRegistry.STATE_RUNNING)return State.RUNNING;
        if(state==ManagedRegistry.STATE_STORAGE_FAULT)return State.STORAGE_FAULT;
        if(state==ManagedRegistry.STATE_COMMIT_PENDING)return State.COMMIT_PENDING;
        return State.INVALID;
    }
    static boolean legacyBlocked(State state) {
        return state != State.UNKNOWN && state != State.AUTONOMOUS;
    }
    /** Matches the controller's audited legacy observation whitelist. */
    static boolean readOnly(byte[] packet) {
        if (packet == null || packet.length != 20) return false;
        int op = packet[0]&255, action = packet[2]&255;
        switch (op) {
            case 0x60: return action == 5;
            case 0x62: case 0x64: return action == 0;
            case 0x66: return action == 0 || action == 6 || action == 7;
            case 0x6a: return action == 0 || action == 6 || action == 10 || action == 12;
            default: return false;
        }
    }
    private ShowAuthorityStatus() {}
}
