package md.mud.notificari.service.app;

/** Normalizarea textului venit din formulare, comuna serviciilor din {@code service.app}. */
final class AppText {

    private AppText() {}

    static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    static String required(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " este obligatoriu.");
        }
        return value.trim();
    }
}
