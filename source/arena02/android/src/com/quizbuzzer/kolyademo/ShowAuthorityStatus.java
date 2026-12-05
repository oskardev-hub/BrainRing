package com.quizbuzzer.kolyademo;

import org.json.JSONObject;

/** Read-only observation of the controller authority. Never a grant of managed authority. */
final class ShowAuthorityStatus {
    enum State { UNKNOWN, AUTONOMOUS, LINK_HOLD, RUNNING, STORAGE_FAULT, INVALID }
    static State parse(String metadata) {
        try {
            JSONObject obj = new JSONObject(metadata);
            if (!obj.has("showAuthorityState")) return State.UNKNOWN;
            Object value = obj.get("showAuthorityState");
            if (!(value instanceof Integer) && !(value instanceof Long)) return State.INVALID;
            long state = ((Number)value).longValue();
            if (state == 0) return State.AUTONOMOUS;
            if (state == 1) return State.LINK_HOLD;
            if (state == 2) return State.RUNNING;
            if (state == 3) return State.STORAGE_FAULT;
            return State.INVALID;
        } catch (Exception e) {
            return State.INVALID;
        }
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
