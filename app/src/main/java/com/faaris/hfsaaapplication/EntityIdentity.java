package com.faaris.hfsaaapplication;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Stable hash key for persisting per-listing data (ratings, favorites) for a {@link CertifiedEntity}. */
final class EntityIdentity {

    private EntityIdentity() {}

    static String stableStorageKey(CertifiedEntity entity) {
        String stable = entity.getDetailsUrl();
        if (stable == null || stable.trim().isEmpty()) {
            stable = entity.getName() + "|" + entity.getAddress();
        }
        return md5Hex(stable);
    }

    private static String md5Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
