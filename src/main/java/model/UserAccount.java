package model;

/**
 * One person who can sign in, on any of the three platforms.
 * The password hash is deliberately not part of this record, so a user object
 * can be passed around and printed without leaking credentials.
 */
public record UserAccount(String username, String fullName, Role role, boolean active) {

    public enum Role {
        /** Can do everything, including creating and disabling other users. */
        ADMIN,
        /** Can run every warehouse operation, but cannot manage users. */
        STAFF;

        public static Role fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return STAFF;
            }
            String v = raw.trim().toUpperCase();
            for (Role r : values()) {
                if (r.name().equals(v)) {
                    return r;
                }
            }
            throw new IllegalArgumentException("Unknown role: " + raw);
        }
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    /** What shows up in the stock ledger as the operator. */
    public String displayName() {
        return fullName == null || fullName.isBlank() ? username : fullName;
    }
}
